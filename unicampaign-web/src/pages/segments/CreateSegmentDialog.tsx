import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Calculator, Code, FileDown, FileSpreadsheet, Filter, UploadCloud } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { Segment, SegmentCondition } from '@/api/types'
import {
  downloadSegmentTemplate,
  useCreateSegment,
  useEstimateSegment,
  useImportSegment,
  useSegmentAttributes,
} from '@/features/campaign/api'
import { ConditionRows, SqlPreview } from '@/components/common/ConditionEditor'
import { isComplete } from '@/lib/conditions'
import { notifyFail, notifyOk } from '@/lib/notify'
import { Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/misc'
import { fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'

export function CreateSegmentDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const { t } = useTranslation()
  const attrs = useSegmentAttributes()
  const estimate = useEstimateSegment()
  const create = useCreateSegment()
  const importFile = useImportSegment()
  const [tab, setTab] = React.useState<'QUERY' | 'FILE'>('QUERY')
  const [name, setName] = React.useState('')
  const [desc, setDesc] = React.useState('')
  const [conds, setConds] = React.useState<SegmentCondition[]>([{ field: 'act_status', operator: 'EQ', value: '00', join: 'AND' }])
  const [file, setFile] = React.useState<File | null>(null)
  const [drag, setDrag] = React.useState(false)
  const [err, setErr] = React.useState<string | null>(null)
  const [downloading, setDownloading] = React.useState(false)
  const [showSql, setShowSql] = React.useState(false)
  // State form được làm mới mỗi lần mở: SegmentsPage chỉ mount dialog khi open=true

  const pickFile = (f: File | undefined) => {
    if (!f) return
    if (!/\.(xlsx|xls|csv)$/i.test(f.name)) return setErr(t('segment.fileType'))
    if (f.size > 10 * 1024 * 1024) return setErr(t('segment.fileSize'))
    setErr(null)
    setFile(f)
    if (!name) setName(f.name.replace(/\.[^.]+$/, ''))
  }

  const submit = () => {
    if (!name.trim()) return setErr(t('segment.nameRequired'))
    if (tab === 'QUERY' && !conds.every(isComplete)) return setErr(t('segment.condInvalid'))
    if (tab === 'FILE' && !file) return setErr(t('segment.fileRequired'))
    const action = tab === 'QUERY' ? t('notify.action.segmentCreate') : t('notify.action.segmentImport')
    const handlers = {
      onSuccess: (seg: Segment) => {
        // Import tệp FILE: kèm thống kê hợp lệ / trùng / lỗi (yêu cầu bổ sung 18/12/2026, mục 16)
        const st = seg.importStats
        notifyOk(
          action,
          st
            ? t('segment.importSummary', { name: seg.name, total: fmtNumber(st.totalRows), valid: fmtNumber(st.valid), duplicate: fmtNumber(st.duplicate), invalid: fmtNumber(st.invalid) })
            : t('segment.created', { name: name.trim() }),
        )
        onOpenChange(false)
      },
      onError: (e: unknown) => {
        setErr(errorMessage(e))
        notifyFail(action, e)
      },
    }
    if (tab === 'QUERY') create.mutate({ name: name.trim(), description: desc, type: 'QUERY', conditions: conds }, handlers)
    else importFile.mutate({ name: name.trim(), description: desc, file: file! }, handlers)
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-3xl">
        <DialogHeader>
          <DialogTitle>{t('segment.create')}</DialogTitle>
          <DialogDescription>{t('segment.createDesc')}</DialogDescription>
        </DialogHeader>
        <div className="grid gap-4 md:grid-cols-2">
          <Field label={t('segment.name')} required>
            <Input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} />
          </Field>
          <Field label={t('segment.description')}>
            <Input value={desc} onChange={(e) => setDesc(e.target.value)} />
          </Field>
        </div>
        <Tabs value={tab} onValueChange={(v) => setTab(v as 'QUERY' | 'FILE')}>
          <TabsList>
            <TabsTrigger value="QUERY">
              <Filter />
              {t('segment.fromAttributes')}
            </TabsTrigger>
            <TabsTrigger value="FILE">
              <FileSpreadsheet />
              {t('segment.fromFile')}
            </TabsTrigger>
          </TabsList>
          <TabsContent value="QUERY" className="mt-4">
            <div className="rounded-xl border bg-muted/30 p-3">
              <div className="mb-2 px-1 text-xs text-muted-foreground">{t('segment.sourceNote')}</div>
              <ConditionRows
                conditions={conds}
                onChange={(c) => {
                  setConds(c)
                  estimate.reset()
                }}
                attributes={attrs.data}
                addDefault={{ field: 'g_volume', operator: 'GT', value: '', join: 'AND' }}
                toolbar={
                  <>
                    {estimate.data && (
                      <span className="text-sm">
                        {t('segment.estimated')}: <b className="tabular">{fmtNumber(estimate.data.estimatedCount)}</b>
                      </span>
                    )}
                    <Button variant={showSql ? 'soft' : 'ghost'} size="sm" aria-pressed={showSql} aria-controls="segment-sql" onClick={() => setShowSql((v) => !v)}>
                      <Code />
                      {t('segment.viewSql')}
                    </Button>
                    <Button variant="outline" size="sm" loading={estimate.isPending} onClick={() => estimate.mutate(conds)}>
                      <Calculator />
                      {t('segment.estimate')}
                    </Button>
                  </>
                }
              />
            </div>
            {showSql && <SqlPreview id="segment-sql" scope="segment" conditions={conds} />}
          </TabsContent>
          <TabsContent value="FILE" className="mt-4">
            <label
              onDragOver={(e) => {
                e.preventDefault()
                setDrag(true)
              }}
              onDragLeave={() => setDrag(false)}
              onDrop={(e) => {
                e.preventDefault()
                setDrag(false)
                pickFile(e.dataTransfer.files[0])
              }}
              className={cn('flex cursor-pointer flex-col items-center justify-center gap-2 rounded-xl border-2 border-dashed px-6 py-10 text-center transition', drag ? 'border-brand-500 bg-accent' : 'hover:border-brand-300 hover:bg-muted/40')}
            >
              <UploadCloud className="size-8 text-brand-500" />
              <span className="text-sm font-medium">{file ? file.name : t('segment.dropFile')}</span>
              <span className="text-xs text-muted-foreground">{t('segment.fileRule')}</span>
              <input type="file" accept=".xlsx,.xls,.csv" className="sr-only" onChange={(e) => pickFile(e.target.files?.[0])} />
            </label>
            {/* SRS 3.5.1.1.1 TH1 + BR4 (QA DEV-013) */}
            <div className="mt-2 flex justify-end">
              <Button
                type="button"
                variant="ghost"
                size="sm"
                loading={downloading}
                onClick={async () => {
                  setDownloading(true)
                  try {
                    await downloadSegmentTemplate()
                  } catch (e) {
                    notifyFail(t('notify.action.templateDownload'), e)
                  } finally {
                    setDownloading(false)
                  }
                }}
              >
                <FileDown />
                {t('segment.downloadTemplate')}
              </Button>
            </div>
          </TabsContent>
        </Tabs>
        {err && <p className="rounded-lg border border-danger/20 bg-danger-soft px-3 py-2 text-sm text-danger">{err}</p>}
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            {t('common.cancel')}
          </Button>
          <Button onClick={submit} loading={create.isPending || importFile.isPending}>
            {t('segment.createBtn')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
