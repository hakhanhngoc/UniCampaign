import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { toast } from 'sonner'
import { DatabaseZap, Download, FilterX, RotateCw } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncHistoryQuery, SyncRun, SyncRunStatus } from '@/api/types'
import { SYNC_RUN_STATUSES } from '@/api/types'
import { exportSyncHistory, useSyncHistory, useSyncProcesses } from '@/features/sync/api'
import { RunDialog, RunStatusBadge, SyncTabs, type RunTarget } from '@/features/sync/components'
import { fmtDuration } from '@/features/sync/meta'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { fmtDate, fmtDateTime, fmtNumber } from '@/lib/format'

interface Filters {
  processId: string
  status: string
  from: string
  to: string
}

export default function SyncHistoryPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  // Mở từ trang tiến trình: ?processId=… (đọc một lần khi vào trang)
  const [f, setF] = React.useState<Filters>(() => ({ processId: params.get('processId') ?? '', status: params.get('status') ?? '', from: '', to: '' }))
  const [page, setPage] = React.useState(0)
  const [size, setSize] = React.useState(20)
  const set = (patch: Partial<Filters>) => {
    setF((x) => ({ ...x, ...patch }))
    setPage(0)
  }
  const badRange = !!f.from && !!f.to && f.from > f.to
  const query: SyncHistoryQuery = {
    processId: f.processId ? Number(f.processId) : '',
    status: f.status as SyncRunStatus | '',
    from: f.from,
    to: f.to,
  }
  const list = useSyncHistory({ ...query, page, size })
  const processes = useSyncProcesses(true)
  const byId = React.useMemo(() => new Map((processes.data ?? []).map((p) => [p.id, p])), [processes.data])
  const [exporting, setExporting] = React.useState(false)
  const filtered = !!(f.processId || f.status || f.from || f.to)

  const [runTarget, setRunTarget] = React.useState<RunTarget | null>(null)
  const [runOpen, setRunOpen] = React.useState(false)
  const askRetry = (r: SyncRun) => {
    const p = byId.get(r.processId)
    if (!p) return
    setRunTarget({ mode: 'retry', process: p, retry: { id: r.id, snapshotDate: r.snapshotDate } })
    setRunOpen(true)
  }

  const stop = (e: React.SyntheticEvent) => e.stopPropagation()
  const columns: Column<SyncRun>[] = [
    {
      key: 'run',
      header: t('sync.history.col.run'),
      cell: (r) => (
        <span className="font-mono text-xs whitespace-nowrap">
          #{r.id}
          {r.retryOf && (
            <span className="ml-1.5 text-muted-foreground" title={t('sync.history.retryOfShort', { id: r.retryOf })}>
              ↻ #{r.retryOf}
            </span>
          )}
        </span>
      ),
    },
    {
      key: 'process',
      header: t('sync.history.col.process'),
      cell: (r) => (
        <Link to={`/admin/sync/processes/${r.processId}`} onClick={stop} className="block max-w-64 min-w-40 truncate font-medium text-link hover:underline" title={r.processName ?? undefined}>
          {r.processName ?? `#${r.processId}`}
        </Link>
      ),
    },
    {
      key: 'status',
      header: t('common.status'),
      cell: (r) => {
        // Lý do lỗi / bị chặn ngay dưới trạng thái — bảng không cần thêm cột
        const msg = r.status === 'FAILED' ? r.errorMessage : r.status === 'BLOCKED' ? r.blockedReason : null
        return (
          <div className="grid max-w-72 min-w-32 justify-items-start gap-1">
            <RunStatusBadge status={r.status} />
            {msg && (
              <span className={`line-clamp-1 text-xs ${r.status === 'FAILED' ? 'text-danger' : 'text-warning'}`} title={msg}>
                {msg}
              </span>
            )}
          </div>
        )
      },
    },
    { key: 'started', header: t('sync.history.col.started'), cell: (r) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDateTime(r.startedAt)}</span> },
    { key: 'duration', header: t('sync.history.col.duration'), align: 'right', cell: (r) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDuration(r.durationSec, t)}</span> },
    { key: 'rows', header: t('sync.history.col.rows'), align: 'right', cell: (r) => <span className="tabular">{r.rows != null ? fmtNumber(r.rows) : '—'}</span> },
    { key: 'snapshot', header: t('sync.history.col.snapshot'), cell: (r) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDate(r.snapshotDate)}</span> },
    {
      key: 'by',
      header: t('sync.history.col.runBy'),
      cell: (r) => (
        <span className="text-[13px] whitespace-nowrap">
          {t(`sync.runBy.${r.runBy}`)}
          {r.runByUser && <span className="text-muted-foreground"> · {r.runByUser}</span>}
        </span>
      ),
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '48px',
      cell: (r) =>
        (r.status === 'FAILED' || r.status === 'BLOCKED') && byId.get(r.processId) && !byId.get(r.processId)?.archived ? (
          <span onClick={stop} onKeyDown={stop}>
            <Button size="icon-sm" variant="ghost" onClick={() => askRetry(r)} title={t('sync.run.retryTitle')} aria-label={`${t('sync.run.confirm.retry')} #${r.id}`}>
              <RotateCw />
            </Button>
          </span>
        ) : null,
    },
  ]

  return (
    <>
      <PageHeader
        icon={<DatabaseZap />}
        title={t('nav.sync')}
        description={t('sync.desc')}
        actions={
          <Button
            variant="outline"
            loading={exporting}
            disabled={badRange}
            onClick={async () => {
              setExporting(true)
              try {
                await exportSyncHistory(query)
              } catch (e) {
                toast.error(errorMessage(e))
              } finally {
                setExporting(false)
              }
            }}
          >
            <Download />
            {t('common.exportExcel')}
          </Button>
        }
      />
      <SyncTabs />
      <DataTable
        dense
        toolbar={
          <>
            <Select
              className="w-full sm:w-60"
              value={f.processId}
              onValueChange={(v) => set({ processId: v })}
              allLabel={t('sync.history.allProcesses')}
              aria-label={t('sync.history.col.process')}
              options={(processes.data ?? []).map((p) => ({ value: String(p.id), label: p.archived ? `${p.name} (${t('sync.archived').toLowerCase()})` : p.name }))}
            />
            <Select
              className="w-40"
              value={f.status}
              onValueChange={(v) => set({ status: v })}
              allLabel={t('common.allStatus')}
              aria-label={t('common.status')}
              options={SYNC_RUN_STATUSES.map((s) => ({ value: s, label: t(`sync.runStatus.${s}`) }))}
            />
            <div className="flex items-center gap-2 text-sm text-muted-foreground sm:ml-auto">
              <Input type="date" className="w-40" value={f.from} max={f.to || undefined} onChange={(e) => set({ from: e.target.value })} aria-label={t('common.from')} aria-invalid={badRange || undefined} />
              →
              <Input type="date" className="w-40" value={f.to} min={f.from || undefined} onChange={(e) => set({ to: e.target.value })} aria-label={t('common.to')} aria-invalid={badRange || undefined} />
            </div>
            {filtered && (
              <Button size="sm" variant="ghost" onClick={() => set({ processId: '', status: '', from: '', to: '' })}>
                <FilterX />
                {t('sync.history.clearFilters')}
              </Button>
            )}
            {badRange && <p className="w-full text-xs text-danger">{t('sync.history.badRange')}</p>}
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(r) => r.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        meta={list.data?.meta}
        onPageChange={setPage}
        onPageSizeChange={(s) => {
          setSize(s)
          setPage(0)
        }}
        onRowClick={(r) => navigate(`/admin/sync/history/${r.id}`)}
      />
      <p className="mt-3 text-xs text-muted-foreground">{t('sync.history.note')}</p>
      <RunDialog target={runTarget} open={runOpen} onOpenChange={setRunOpen} onStarted={(r) => navigate(`/admin/sync/history/${r.id}`)} />
    </>
  )
}
