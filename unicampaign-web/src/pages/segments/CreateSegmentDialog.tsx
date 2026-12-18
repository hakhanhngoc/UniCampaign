import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Calculator, Code, FileDown, FileSpreadsheet, Filter, SquareMinus, UploadCloud } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { Segment, SegmentCondition } from '@/api/types'
import {
  downloadSegmentTemplate,
  useCreateSegment,
  useCreateSubtractSegment,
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
import { SEGMENT_NAME_MAX } from '@/lib/validation'
import { cn } from '@/lib/utils'
import { SubtractSegmentPanel, type SegRef } from './SubtractSegmentPanel'

export function CreateSegmentDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const { t } = useTranslation()
  const attrs = useSegmentAttributes()
  const estimate = useEstimateSegment()
  const create = useCreateSegment()
  const importFile = useImportSegment()
  const createSubtract = useCreateSubtractSegment()
  const [tab, setTab] = React.useState<'QUERY' | 'FILE' | 'SUBTRACT'>('QUERY')
  const [base, setBase] = React.useState<SegRef | null>(null)
  const [excludes, setExcludes] = React.useState<SegRef[]>([])
  const [name, setName] = React.useState('')
  const [desc, setDesc] = React.useState('')
  const [conds, setConds] = React.useState<SegmentCondition[]>([{ field: 'act_status', operator: 'EQ', value: '00', join: 'AND' }])
  const [file, setFile] = React.useState<File | null>(null)
  const [drag, setDrag] = React.useState(false)
  const [err, setErr] = React.useState<string | null>(null)
  const [nameErr, setNameErr] = React.useState<string | null>(null)
  const [downloading, setDownloading] = React.useState(false)
  const [showSql, setShowSql] = React.useState(false)
  // State form được làm mới mỗi lần mở: SegmentsPage chỉ mount dialog khi open=true

  const pickFile = (f: File | undefined) => {
    if (!f) return
    if (!/\.(xlsx|xls|csv)$/i.test(f.name)) return setErr(t('segment.fileType'))
    if (f.size > 10 * 1024 * 1024) return setErr(t('segment.fileSize'))
    setErr(null)
    setFile(f)
    // Tự điền theo tên file (bỏ đuôi), cắt cho vừa giới hạn tên tệp (SRS UC-11)
    if (!name) setName(f.name.replace(/\.[^.]+$/, '').slice(0, SEGMENT_NAME_MAX))
  }

  const submit = () => {
    if (!name.trim()) return setNameErr(t('segment.nameRequired'))
    if (tab === 'QUERY' && !conds.every(isComplete)) return setErr(t('segment.condInvalid'))
    if (tab === 'FILE' && !file) return setErr(t('segment.fileRequired'))
    if (tab === 'SUBTRACT' && (!base || excludes.length === 0)) return setErr(t('segment.subtract.required'))
    const action = tab === 'FILE' ? t('notify.action.segmentImport') : t('notify.action.segmentCreate')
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
        // Tên trùng / sai hiện ngay dưới ô Tên, lỗi khác ở cuối hộp thoại
        const fieldMsg = e instanceof ApiError ? e.errors.find((x) => x.field === 'name')?.message : undefined
        if (e instanceof ApiError && e.statusCode === 'SEGMENT_NAME_DUPLICATE') setNameErr(e.message)
        else if (fieldMsg) setNameErr(fieldMsg)
        else setErr(errorMessage(e))
        notifyFail(action, e)
      },
    }
    if (tab === 'QUERY') create.mutate({ name: name.trim(), description: desc, type: 'QUERY', conditions: conds }, handlers)
    else if (tab === 'SUBTRACT') createSubtract.mutate({ name: name.trim(), description: desc, baseSegmentId: base!.id, excludeSegmentIds: excludes.map((x) => x.id) }, handlers)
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
          <Field label={t('segment.name')} required error={nameErr}>
            <Input
              value={name}
              onChange={(e) => {
                setName(e.target.value)
                setNameErr(null)
              }}
              maxLength={SEGMENT_NAME_MAX}
              aria-invalid={!!nameErr}
            />
          </Field>
          <Field label={t('segment.description')}>
            <Input value={desc} onChange={(e) => setDesc(e.target.value)} maxLength={1000} />
          </Field>
        </div>
        <Tabs
          value={tab}
          onValueChange={(v) => {
            setTab(v as typeof tab)
            setErr(null)
          }}
        >
          <TabsList>
            <TabsTrigger value="QUERY">
              <Filter />
              {t('segment.fromAttributes')}
            </TabsTrigger>
            <TabsTrigger value="FILE">
              <FileSpreadsheet />
              {t('segment.fromFile')}
            </TabsTrigger>
            <TabsTrigger value="SUBTRACT">
              <SquareMinus />
              {t('segment.fromSubtract')}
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
          <TabsContent value="SUBTRACT" className="mt-4">
            <SubtractSegmentPanel
              base={base}
              excludes={excludes}
              onChange={(a, b) => {
                setBase(a)
                setExcludes(b)
                setErr(null)
              }}
            />
          </TabsContent>
        </Tabs>
        {err && <p className="rounded-lg border border-danger/20 bg-danger-soft px-3 py-2 text-sm text-danger">{err}</p>}
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            {t('common.cancel')}
          </Button>
          <Button onClick={submit} loading={create.isPending || importFile.isPending || createSubtract.isPending}>
            {t('segment.createBtn')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
