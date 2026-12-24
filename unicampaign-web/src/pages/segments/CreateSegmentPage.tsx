import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { Calculator, Code, DatabaseZap, FileDown, FileSpreadsheet, Filter, SquareMinus, UploadCloud, UsersRound, X } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { AudienceVerifyResult, Segment, SegmentCondition } from '@/api/types'
import {
  downloadSegmentTemplate,
  useAudienceColumns,
  useCreateAudienceSegment,
  useCreateSegment,
  useCreateSubtractSegment,
  useEstimateSegment,
  useImportSegment,
  useSegmentAttributes,
  useVerifyAudience,
} from '@/features/campaign/api'
import { type AudienceDraft, EMPTY_DRAFT, toAudienceRequest, validateAudience } from '@/features/segment/audience'
import { PageHeader } from '@/components/common/PageHeader'
import { ConditionRows, SqlPreview } from '@/components/common/ConditionEditor'
import { Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { RadioCard, RadioGroup } from '@/components/ui/misc'
import { isComplete } from '@/lib/conditions'
import { fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'
import { SEGMENT_NAME_MAX } from '@/lib/validation'
import { cn } from '@/lib/utils'
import { AudienceBuilder } from './AudienceBuilder'
import { SnapshotSourceNote } from './SnapshotSourceNote'
import { SubtractSegmentPanel, type SegRef } from './SubtractSegmentPanel'

type Source = 'QUERY' | 'FILE' | 'SUBTRACT' | 'AUDIENCE'
const SOURCES: Source[] = ['QUERY', 'FILE', 'SUBTRACT', 'AUDIENCE']
const SOURCE_ICON = { QUERY: Filter, FILE: FileSpreadsheet, SUBTRACT: SquareMinus, AUDIENCE: DatabaseZap }

/**
 * Trang "Tạo tệp khách hàng" (/segments/new) — thay cho hộp thoại cũ (yêu cầu 21/12/2026): thông tin tệp, chọn nguồn bằng 4 thẻ
 * (thuộc tính thuê bao / file Excel / phép trừ tệp / BCCS3 Audience API), nội dung theo nguồn, thanh Huỷ / Tạo tệp dính đáy. Tạo
 * xong mở trang chi tiết tệp để theo dõi trạng thái dựng. `?source=FILE|SUBTRACT|AUDIENCE` chọn sẵn nguồn.
 */
export default function CreateSegmentPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [sp] = useSearchParams()
  const attrs = useSegmentAttributes()
  const estimate = useEstimateSegment()
  const create = useCreateSegment()
  const importFile = useImportSegment()
  const createSubtract = useCreateSubtractSegment()
  const createAudience = useCreateAudienceSegment()
  const verifyAudience = useVerifyAudience()
  const initial = sp.get('source')
  const [source, setSource] = React.useState<Source>(SOURCES.includes(initial as Source) ? (initial as Source) : 'QUERY')
  const [base, setBase] = React.useState<SegRef | null>(null)
  const [excludes, setExcludes] = React.useState<SegRef[]>([])
  const [name, setName] = React.useState('')
  const [desc, setDesc] = React.useState('')
  const [conds, setConds] = React.useState<SegmentCondition[]>([{ field: 'act_status', operator: 'EQ', value: '00', join: 'AND' }])
  const [file, setFile] = React.useState<File | null>(null)
  const [draft, setDraft] = React.useState<AudienceDraft>(EMPTY_DRAFT)
  const [audErrors, setAudErrors] = React.useState<Record<string, string>>({})
  const [verifyResult, setVerifyResult] = React.useState<AudienceVerifyResult | null>(null)
  const audColumns = useAudienceColumns(source === 'AUDIENCE' ? draft.table : null)
  const [drag, setDrag] = React.useState(false)
  const [err, setErr] = React.useState<string | null>(null)
  const [nameErr, setNameErr] = React.useState<string | null>(null)
  const [downloading, setDownloading] = React.useState(false)
  const [showSql, setShowSql] = React.useState(false)
  const nameRef = React.useRef<HTMLInputElement>(null)
  const sourceLabel: Record<Source, string> = {
    QUERY: t('segment.fromAttributes'),
    FILE: t('segment.fromFile'),
    SUBTRACT: t('segment.fromSubtract'),
    AUDIENCE: t('segment.fromAudience'),
  }
  const pending = create.isPending || importFile.isPending || createSubtract.isPending || createAudience.isPending

  /** Request BCCS3 + lỗi kiểm tra cục bộ (đã dịch, theo field path của BE); có lỗi thì hiện ngay dưới từng phần. */
  const audienceRequest = () => {
    const req = toAudienceRequest(draft, audColumns.data)
    const local = validateAudience(req)
    const msgs = Object.fromEntries(Object.entries(local).map(([k, code]) => [k, t(`segment.aud.err.${code}`)]))
    setAudErrors(msgs)
    return Object.keys(msgs).length ? null : req
  }
  /** Lỗi 400 của BE (request.*) hiện dưới đúng phần của builder. */
  const audienceFieldErrors = (e: unknown) => {
    if (!(e instanceof ApiError)) return false
    const fields = e.errors.filter((x) => x.field === 'request' || x.field.startsWith('request.'))
    if (!fields.length) return false
    setAudErrors(Object.fromEntries(fields.map((x) => [x.field, x.message])))
    return true
  }
  const changeDraft = (d: AudienceDraft) => {
    setDraft(d)
    setAudErrors({})
    setVerifyResult(null)
    setErr(null)
  }
  const runVerify = () => {
    const req = audienceRequest()
    if (!req) return
    verifyAudience.mutate(req, {
      onSuccess: setVerifyResult,
      onError: (e) => {
        setVerifyResult(null)
        if (!audienceFieldErrors(e)) setErr(errorMessage(e))
      },
    })
  }

  const pickFile = (f: File | undefined) => {
    if (!f) return
    if (!/\.(xlsx|xls|csv)$/i.test(f.name)) return setErr(t('segment.fileType'))
    if (f.size > 10 * 1024 * 1024) return setErr(t('segment.fileSize'))
    setErr(null)
    setFile(f)
    // Tự điền theo tên file (bỏ đuôi), cắt cho vừa giới hạn tên tệp (SRS UC-11)
    if (!name) setName(f.name.replace(/\.[^.]+$/, '').slice(0, SEGMENT_NAME_MAX))
  }

  const submit = (e: React.FormEvent) => {
    e.preventDefault()
    if (!name.trim()) {
      setNameErr(t('segment.nameRequired'))
      nameRef.current?.focus()
      return
    }
    if (source === 'QUERY' && !conds.every(isComplete)) return setErr(t('segment.condInvalid'))
    if (source === 'FILE' && !file) return setErr(t('segment.fileRequired'))
    if (source === 'SUBTRACT' && (!base || excludes.length === 0)) return setErr(t('segment.subtract.required'))
    const audReq = source === 'AUDIENCE' ? audienceRequest() : null
    if (source === 'AUDIENCE' && !audReq) return setErr(t('segment.aud.fix'))
    const action = source === 'FILE' ? t('notify.action.segmentImport') : t('notify.action.segmentCreate')
    const handlers = {
      onSuccess: (seg: Segment) => {
        // Import tệp FILE: kèm thống kê hợp lệ / trùng / lỗi (yêu cầu bổ sung 18/12/2026, mục 16)
        const st = seg.importStats
        notifyOk(
          action,
          st
            ? t('segment.importSummary', { name: seg.name, total: fmtNumber(st.totalRows), valid: fmtNumber(st.valid), duplicate: fmtNumber(st.duplicate), invalid: fmtNumber(st.invalid), filtered: fmtNumber(st.filtered ?? 0) })
            : t('segment.created', { name: name.trim() }),
        )
        navigate(`/segments/${seg.id}`, { replace: true })
      },
      onError: (e: unknown) => {
        // Tên trùng / sai hiện ngay dưới ô Tên, lỗi khác ngay trên thanh nút
        const fieldMsg = e instanceof ApiError ? e.errors.find((x) => x.field === 'name')?.message : undefined
        if (e instanceof ApiError && e.statusCode === 'SEGMENT_NAME_DUPLICATE') setNameErr(e.message)
        else if (fieldMsg) setNameErr(fieldMsg)
        else if (source === 'AUDIENCE' && audienceFieldErrors(e)) setErr(t('segment.aud.fix'))
        else setErr(errorMessage(e))
        notifyFail(action, e)
      },
    }
    if (source === 'QUERY') create.mutate({ name: name.trim(), description: desc, type: 'QUERY', conditions: conds }, handlers)
    else if (source === 'AUDIENCE') createAudience.mutate({ name: name.trim(), description: desc, request: audReq! }, handlers)
    else if (source === 'SUBTRACT') createSubtract.mutate({ name: name.trim(), description: desc, baseSegmentId: base!.id, excludeSegmentIds: excludes.map((x) => x.id) }, handlers)
    else importFile.mutate({ name: name.trim(), description: desc, file: file! }, handlers)
  }

  return (
    <form onSubmit={submit} noValidate>
      <PageHeader
        crumbs={[{ label: t('nav.segments'), to: '/segments' }, { label: t('segment.create') }]}
        icon={<UsersRound />}
        title={t('segment.create')}
        description={t('segment.createDesc')}
      />
      <div className="grid max-w-5xl gap-5">
        <Card>
          <CardHeader>
            <CardTitle>{t('segment.info')}</CardTitle>
          </CardHeader>
          <CardContent className="grid items-start gap-4 md:grid-cols-2">
            <Field label={t('segment.name')} required error={nameErr}>
              <Input
                ref={nameRef}
                value={name}
                onChange={(e) => {
                  setName(e.target.value)
                  setNameErr(null)
                }}
                maxLength={SEGMENT_NAME_MAX}
                aria-invalid={!!nameErr}
                autoFocus
              />
            </Field>
            <Field label={t('segment.description')}>
              <Input value={desc} onChange={(e) => setDesc(e.target.value)} maxLength={1000} />
            </Field>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('segment.source')}</CardTitle>
              <CardDescription>{t('segment.sourcePick')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="grid gap-5">
            <RadioGroup
              value={source}
              onValueChange={(v) => {
                setSource(v as Source)
                setErr(null)
              }}
              className="grid gap-3 md:grid-cols-2 xl:grid-cols-4"
              aria-label={t('segment.source')}
            >
              {SOURCES.map((s) => (
                <RadioCard key={s} value={s} icon={React.createElement(SOURCE_ICON[s], { className: 'size-5' })} title={sourceLabel[s]} description={t(`segment.sourceDesc.${s}`)} />
              ))}
            </RadioGroup>

            {source === 'QUERY' && (
              <div className="grid gap-3">
                <div className="rounded-xl border bg-muted/30 p-3">
                  <SnapshotSourceNote />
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
                        <Button type="button" variant={showSql ? 'soft' : 'ghost'} size="sm" aria-pressed={showSql} aria-controls="segment-sql" onClick={() => setShowSql((v) => !v)}>
                          <Code />
                          {t('segment.viewSql')}
                        </Button>
                        <Button type="button" variant="outline" size="sm" loading={estimate.isPending} onClick={() => estimate.mutate(conds)}>
                          <Calculator />
                          {t('segment.estimate')}
                        </Button>
                      </>
                    }
                  />
                </div>
                {showSql && <SqlPreview id="segment-sql" scope="segment" conditions={conds} />}
              </div>
            )}

            {source === 'FILE' && (
              <div className="grid gap-2">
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
                  className={cn('flex cursor-pointer flex-col items-center justify-center gap-2 rounded-xl border-2 border-dashed px-6 py-12 text-center transition', drag ? 'border-brand-500 bg-accent' : 'hover:border-brand-300 hover:bg-muted/40')}
                >
                  <UploadCloud className="size-8 text-brand-500" />
                  <span className="text-sm font-medium">{t('segment.dropFile')}</span>
                  <span className="text-xs text-muted-foreground">{t('segment.fileRule')}</span>
                  <input type="file" accept=".xlsx,.xls,.csv" className="sr-only" onChange={(e) => pickFile(e.target.files?.[0])} />
                </label>
                {file && (
                  <div className="flex items-center gap-3 rounded-lg border bg-card px-3 py-2">
                    <FileSpreadsheet className="size-4 shrink-0 text-brand-600" />
                    <span className="min-w-0 flex-1 truncate text-sm font-medium" title={file.name}>
                      {file.name}
                    </span>
                    <span className="shrink-0 text-xs text-muted-foreground tabular">{fmtNumber(Math.max(1, Math.round(file.size / 1024)))} KB</span>
                    <Button type="button" variant="ghost" size="icon-sm" aria-label={t('segment.removeFile')} onClick={() => setFile(null)}>
                      <X />
                    </Button>
                  </div>
                )}
                {/* SRS 3.5.1.1.1 TH1 + BR4 (QA DEV-013) */}
                <div className="flex justify-end">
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
              </div>
            )}

            {source === 'AUDIENCE' && (
              <AudienceBuilder
                draft={draft}
                onChange={changeDraft}
                errors={audErrors}
                verifyResult={verifyResult}
                verifying={verifyAudience.isPending}
                onVerify={runVerify}
              />
            )}

            {source === 'SUBTRACT' && (
              <SubtractSegmentPanel
                base={base}
                excludes={excludes}
                onChange={(a, b) => {
                  setBase(a)
                  setExcludes(b)
                  setErr(null)
                }}
              />
            )}
          </CardContent>
        </Card>

        {err && (
          <p role="alert" className="rounded-lg border border-danger/20 bg-danger-soft px-3 py-2 text-sm text-danger">
            {err}
          </p>
        )}

        <div className="sticky bottom-0 z-10 -mx-1 flex flex-wrap items-center justify-end gap-2 border-t bg-background/90 px-1 py-4 backdrop-blur">
          <Button type="button" variant="outline" onClick={() => navigate('/segments')} disabled={pending}>
            {t('common.cancel')}
          </Button>
          <Button type="submit" loading={pending}>
            {t('segment.createBtn')}
          </Button>
        </div>
      </div>
    </form>
  )
}
