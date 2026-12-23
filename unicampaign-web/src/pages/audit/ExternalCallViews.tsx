import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Check, ChevronDown, ChevronRight, Copy, Eye } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { ExternalCall, ExternalCallSource, ExternalCallSummary, ExternalSystem } from '@/api/types'
import { useExternalCall, useExternalCalls } from '@/features/admin/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { DateRangeFilter } from '@/components/common/DateRangeFilter'
import { Button } from '@/components/ui/button'
import { Badge, StatusDot } from '@/components/ui/badge'
import { Select } from '@/components/ui/select'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Skeleton } from '@/components/ui/misc'
import { fmtDateTime } from '@/lib/format'

const EXT_SYSTEMS: ExternalSystem[] = ['SMS_SOAP', 'SMPP', 'SMS_HTTP', 'CGGW', 'UMONEY', 'ADA_WHATSAPP', 'BCCS3', 'SMTP', 'VSA']
const EXT_SOURCES: ExternalCallSource[] = ['USER', 'ENGINE', 'INBOUND']

/** Lỗi mạng hoặc HTTP ≥ 400 là thất bại — khớp bộ lọc failed của BE. */
function isFailed(c: ExternalCallSummary) {
  return c.error != null || (c.responseStatus != null && c.responseStatus >= 400)
}

/** Kết quả một lần gọi: mã HTTP, hoặc "Lỗi" khi không có phản hồi, hoặc "Có phản hồi" (SMPP / SMTP). */
export function CallOutcome({ call }: { call: ExternalCallSummary }) {
  const { t } = useTranslation()
  const failed = isFailed(call)
  const label = call.responseStatus != null ? `HTTP ${call.responseStatus}` : call.error ? t('audit.ext.noResponse') : t('audit.ext.responded')
  return <StatusDot variant={failed ? 'danger' : 'success'}>{label}</StatusDot>
}

/** Khối nội dung nguyên văn: giữ đúng từng ký tự (whitespace-pre-wrap), có nút chép. */
function RawBlock({ label, text, length }: { label: string; text: string | null; length?: number | null }) {
  const { t } = useTranslation()
  const [copied, setCopied] = React.useState(false)
  const truncated = text != null && length != null && length > text.length
  return (
    <div className="min-w-0">
      <div className="mb-1 flex items-center gap-2 text-xs text-muted-foreground">
        <span>{label}</span>
        {truncated && <Badge variant="warning">{t('audit.ext.truncated', { shown: text.length, total: length })}</Badge>}
        {text != null && text !== '' && (
          <Button
            variant="ghost"
            size="icon-sm"
            className="ml-auto"
            aria-label={t('audit.ext.copy')}
            title={t('audit.ext.copy')}
            onClick={async () => {
              if (window.isSecureContext && navigator.clipboard) {
                await navigator.clipboard.writeText(text)
                setCopied(true)
                window.setTimeout(() => setCopied(false), 1500)
              }
            }}
          >
            {copied ? <Check /> : <Copy />}
          </Button>
        )}
      </div>
      {text == null || text === '' ? (
        <div className="rounded-lg border border-dashed px-3 py-2 text-xs text-muted-foreground">{t('audit.ext.empty')}</div>
      ) : (
        <pre className="max-h-80 overflow-auto rounded-lg border bg-muted/50 p-3 font-mono text-xs whitespace-pre-wrap break-all scrollbar-thin">{text}</pre>
      )}
    </div>
  )
}

/** Một lần gọi đầy đủ: request (dòng lệnh, header, thân) rồi response (mã, header, thân) hoặc lỗi. */
export function ExternalCallBody({ call }: { call: ExternalCall }) {
  const { t } = useTranslation()
  return (
    <div className="grid gap-3" data-testid="external-call-body">
      <div className="grid gap-2">
        <div className="text-xs font-semibold tracking-wide text-muted-foreground uppercase">{t('audit.ext.request')}</div>
        <div className="font-mono text-xs break-all">
          <span className="font-semibold">{call.method ?? '—'}</span> {call.url ?? '—'}
        </div>
        <RawBlock label={t('audit.ext.headers')} text={call.requestHeaders} />
        <RawBlock label={t('audit.ext.body')} text={call.requestBody} length={call.requestLength} />
      </div>
      <div className="grid gap-2">
        <div className="text-xs font-semibold tracking-wide text-muted-foreground uppercase">{t('audit.ext.response')}</div>
        {call.error && (
          <pre className="overflow-auto rounded-lg border border-danger/40 bg-danger-soft p-3 font-mono text-xs whitespace-pre-wrap break-all text-danger">{call.error}</pre>
        )}
        {(call.responseStatus != null || call.responseHeaders || call.responseBody || !call.error) && (
          <>
            <div className="font-mono text-xs">{call.responseStatus != null ? `HTTP ${call.responseStatus}` : '—'}</div>
            <RawBlock label={t('audit.ext.headers')} text={call.responseHeaders} />
            <RawBlock label={t('audit.ext.body')} text={call.responseBody} length={call.responseLength} />
          </>
        )}
      </div>
    </div>
  )
}

/** Dòng gập / mở của một lần gọi (trong popup chi tiết nhật ký). */
export function ExternalCallItem({ call, index, defaultOpen }: { call: ExternalCall; index: number; defaultOpen: boolean }) {
  const { t } = useTranslation()
  const [open, setOpen] = React.useState(defaultOpen)
  return (
    <div className="rounded-lg border">
      <button type="button" className="flex w-full items-center gap-2 px-3 py-2 text-left text-sm hover:bg-muted/50" onClick={() => setOpen((o) => !o)} aria-expanded={open}>
        {open ? <ChevronDown className="size-4 shrink-0" /> : <ChevronRight className="size-4 shrink-0" />}
        <span className="text-xs text-muted-foreground tabular">#{index + 1}</span>
        <Badge variant="info">{t(`extSystem.${call.system}`)}</Badge>
        <span className="min-w-0 truncate font-mono text-xs">{call.operation}</span>
        <span className="ml-auto flex shrink-0 items-center gap-3">
          <CallOutcome call={call} />
          <span className="text-xs text-muted-foreground tabular">{call.durationMs ?? '—'} ms</span>
        </span>
      </button>
      {open && (
        <div className="border-t p-3">
          <ExternalCallBody call={call} />
        </div>
      )}
    </div>
  )
}

function ExternalCallDialog({ id, onClose }: { id: number | null; onClose: () => void }) {
  const { t } = useTranslation()
  const q = useExternalCall(id)
  const c = q.data
  return (
    <Dialog open={id != null} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-w-4xl" aria-describedby={undefined}>
        <DialogHeader>
          <DialogTitle>{t('audit.ext.callTitle')}</DialogTitle>
        </DialogHeader>
        {q.isLoading && <Skeleton className="h-40" />}
        {q.isError && <div className="text-sm text-danger">{errorMessage(q.error)}</div>}
        {c && (
          <div className="grid max-h-[70vh] gap-4 overflow-auto text-sm scrollbar-thin">
            <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-3">
              <div>
                <dt className="text-xs text-muted-foreground">{t('audit.ext.system')}</dt>
                <dd className="mt-0.5 font-medium">{t(`extSystem.${c.system}`)}</dd>
              </div>
              <div>
                <dt className="text-xs text-muted-foreground">{t('audit.ext.operation')}</dt>
                <dd className="mt-0.5 font-mono text-xs">{c.operation}</dd>
              </div>
              <div>
                <dt className="text-xs text-muted-foreground">{t('audit.time')}</dt>
                <dd className="mt-0.5">{fmtDateTime(c.startedAt)}</dd>
              </div>
              <div>
                <dt className="text-xs text-muted-foreground">{t('audit.ext.source')}</dt>
                <dd className="mt-0.5">{t(`extSource.${c.source}`)}</dd>
              </div>
              <div>
                <dt className="text-xs text-muted-foreground">{t('audit.ext.result')}</dt>
                <dd className="mt-0.5"><CallOutcome call={c} /></dd>
              </div>
              <div>
                <dt className="text-xs text-muted-foreground">{t('audit.ext.duration')}</dt>
                <dd className="mt-0.5 tabular">{c.durationMs ?? '—'} ms</dd>
              </div>
              {c.requestId && (
                <div className="sm:col-span-3">
                  <dt className="text-xs text-muted-foreground">Request ID</dt>
                  <dd className="mt-0.5 font-mono text-xs break-all">{c.requestId}</dd>
                </div>
              )}
            </dl>
            <ExternalCallBody call={c} />
          </div>
        )}
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>
            {t('common.close')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

/** Tab "Gọi hệ thống ngoài" — mọi lần gọi, cả bộ máy chạy nền (SUPER_ADMIN, chế độ DEV). */
export function ExternalCallsTab() {
  const { t } = useTranslation()
  const [page, setPage] = React.useState(0)
  const [f, setF] = React.useState({ system: '', source: '', failed: '', q: '', from: '', to: '' })
  const set = (k: keyof typeof f, v: string) => {
    setF((x) => ({ ...x, [k]: v }))
    setPage(0)
  }
  const list = useExternalCalls({ page, size: 20, ...f }, true)
  const [viewing, setViewing] = React.useState<number | null>(null)

  const columns: Column<ExternalCallSummary>[] = [
    { key: 'time', header: t('audit.time'), width: '160px', cell: (c) => <div className="truncate text-[13px] tabular">{fmtDateTime(c.startedAt)}</div> },
    {
      key: 'system',
      header: t('audit.ext.system'),
      width: '136px',
      cell: (c) => (
        <Badge variant="info" className="max-w-full" title={t(`extSystem.${c.system}`)}>
          <span className="truncate">{t(`extSystem.${c.system}`)}</span>
        </Badge>
      ),
    },
    { key: 'operation', header: t('audit.ext.operation'), width: '152px', cell: (c) => <div className="truncate font-mono text-xs" title={c.operation}>{c.operation}</div> },
    { key: 'url', header: 'URL', cell: (c) => <div className="truncate font-mono text-xs text-muted-foreground" title={c.url ?? undefined}>{c.url}</div> },
    { key: 'result', header: t('audit.ext.result'), width: '160px', // "Không có phản hồi" + chấm ≈ 122px cell: (c) => <CallOutcome call={c} /> },
    { key: 'duration', header: t('audit.ext.duration'), align: 'right', width: '96px', headerClassName: 'whitespace-normal',  cell: (c) => <span className="text-xs whitespace-nowrap tabular">{c.durationMs ?? '—'} ms</span> },
    { key: 'source', header: t('audit.ext.source'), width: '120px', cell: (c) => <div className="truncate text-[13px] text-muted-foreground" title={t(`extSource.${c.source}`)}>{t(`extSource.${c.source}`)}</div> },
    {
      key: 'view',
      header: '',
      width: '48px',
      cell: (c) => (
        <Button variant="ghost" size="icon-sm" aria-label={t('audit.view')} title={t('audit.view')} onClick={() => setViewing(c.id)}>
          <Eye />
        </Button>
      ),
    },
  ]

  return (
    <>
      <DataTable
        fixed
        minWidth="1128px"
        dense
        toolbar={
          <>
            <SearchInput value={f.q} onChange={(v) => set('q', v)} placeholder={t('audit.ext.searchPh')} className="sm:w-56" />
            <Select className="w-40" value={f.system} onValueChange={(v) => set('system', v)} allLabel={t('audit.ext.allSystems')} options={EXT_SYSTEMS.map((s) => ({ value: s, label: t(`extSystem.${s}`) }))} aria-label={t('audit.ext.system')} />
            <Select className="w-40" value={f.source} onValueChange={(v) => set('source', v)} allLabel={t('audit.ext.allSources')} options={EXT_SOURCES.map((s) => ({ value: s, label: t(`extSource.${s}`) }))} aria-label={t('audit.ext.source')} />
            <Select
              className="w-36"
              value={f.failed}
              onValueChange={(v) => set('failed', v)}
              allLabel={t('audit.ext.allResults')}
              options={[
                { value: 'false', label: t('audit.ext.ok') },
                { value: 'true', label: t('audit.ext.failed') },
              ]}
              aria-label={t('audit.ext.result')}
            />
            <DateRangeFilter
              clearable
              maxDays={90}
              className="ml-auto"
              value={{ from: f.from, to: f.to }}
              onChange={(r) => {
                setF((x) => ({ ...x, ...r }))
                setPage(0)
              }}
            />
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(c) => c.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        meta={list.data?.meta}
        onPageChange={setPage}
      />
      <ExternalCallDialog id={viewing} onClose={() => setViewing(null)} />
    </>
  )
}
