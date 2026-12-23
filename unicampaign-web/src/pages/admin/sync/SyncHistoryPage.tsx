import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { DatabaseZap, Download, FilterX, RotateCw } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncHistoryQuery, SyncRun, SyncRunStatus } from '@/api/types'
import { SYNC_RUN_STATUSES } from '@/api/types'
import { exportSyncHistory, useSyncHistory, useSyncProcesses } from '@/features/sync/api'
import { RunDialog, RunStatusBadge, SyncTabs, type RunTarget } from '@/features/sync/components'
import { fmtDuration } from '@/features/sync/meta'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { DateRangeFilter } from '@/components/common/DateRangeFilter'
import { Button } from '@/components/ui/button'
import { Select } from '@/components/ui/select'
import { fmtDate, fmtNumber, fmtTime } from '@/lib/format'
import { notifyFail } from '@/lib/notify'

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
  // Không cuộn ngang: khung bảng (@container) hẹp dần thì ẩn lần lượt Ngày dữ liệu → Thời lượng → Chạy bởi → Số dòng → Bắt đầu
  // (mở chi tiết lần chạy để xem đủ). Bảng fixed, chữ dài cắt "…" (di chuột xem đủ). Ngưỡng = tổng bề rộng các cột còn hiện, tính dư
  // cho mã 5 chữ số, số dòng 8 chữ số, thời lượng "23 giờ 59 phút": STT 56 · Lần chạy 96 · Tiến trình ≥176 · Trạng thái 144 ·
  // nút 48 (= 520) · Bắt đầu 112 · Số dòng 108 · Chạy bởi 128 · Thời lượng 128 · Ngày dữ liệu 112. Bắt đầu / Chạy bởi xếp hai dòng,
  // "↻ #…" xuống dòng riêng.
  const SHOW = {
    snapshot: 'hidden @min-[1108px]:table-cell',
    duration: 'hidden @min-[996px]:table-cell',
    by: 'hidden @min-[868px]:table-cell',
    rows: 'hidden @min-[740px]:table-cell',
    started: 'hidden @min-[632px]:table-cell',
  }
  const columns: Column<SyncRun>[] = [
    {
      key: 'run',
      header: t('sync.history.col.run'),
      width: '96px',
      cell: (r) => (
        <span className="inline-flex flex-wrap gap-x-1.5 font-mono text-xs">
          <span>#{r.id}</span>
          {r.retryOf && (
            <span className="whitespace-nowrap text-muted-foreground" title={t('sync.history.retryOfShort', { id: r.retryOf })}>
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
        <Link to={`/admin/sync/processes/${r.processId}`} onClick={stop} className="block truncate font-medium text-link hover:underline" title={r.processName ?? undefined}>
          {r.processName ?? `#${r.processId}`}
        </Link>
      ),
    },
    {
      key: 'status',
      header: t('common.status'),
      width: '144px',
      cell: (r) => {
        // Lý do lỗi / bị chặn ngay dưới trạng thái — bảng không cần thêm cột
        const msg = r.status === 'FAILED' ? r.errorMessage : r.status === 'BLOCKED' ? r.blockedReason : null
        return (
          <div className="grid min-w-0 justify-items-start gap-1">
            <RunStatusBadge status={r.status} />
            {msg && (
              <span className={`max-w-full truncate text-xs ${r.status === 'FAILED' ? 'text-danger' : 'text-warning'}`} title={msg}>
                {msg}
              </span>
            )}
          </div>
        )
      },
    },
    {
      key: 'started',
      header: t('sync.history.col.started'),
      headerClassName: SHOW.started,
      className: SHOW.started,
      width: '112px',
      cell: (r) => (
        <div className="text-[13px] whitespace-nowrap tabular">
          {fmtDate(r.startedAt)}
          <div className="text-xs text-muted-foreground">{fmtTime(r.startedAt)}</div>
        </div>
      ),
    },
    { key: 'duration', header: t('sync.history.col.duration'), align: 'right', headerClassName: SHOW.duration, className: SHOW.duration, width: '128px', cell: (r) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDuration(r.durationSec, t)}</span> },
    { key: 'rows', header: t('sync.history.col.rows'), align: 'right', headerClassName: SHOW.rows, className: SHOW.rows, width: '108px', cell: (r) => <span className="tabular">{r.rows != null ? fmtNumber(r.rows) : '—'}</span> },
    { key: 'snapshot', header: t('sync.history.col.snapshot'), headerClassName: `${SHOW.snapshot} whitespace-normal`, className: SHOW.snapshot, width: '112px', cell: (r) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDate(r.snapshotDate)}</span> },
    {
      key: 'by',
      header: t('sync.history.col.runBy'),
      headerClassName: SHOW.by,
      className: SHOW.by,
      width: '128px',
      cell: (r) => (
        <div className="min-w-0 text-[13px] whitespace-nowrap">
          <div className="truncate">{t(`sync.runBy.${r.runBy}`)}</div>
          {r.runByUser && (
            <div className="truncate text-xs text-muted-foreground" title={r.runByUser}>
              {r.runByUser}
            </div>
          )}
        </div>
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
            onClick={async () => {
              setExporting(true)
              try {
                await exportSyncHistory(query)
              } catch (e) {
                notifyFail(t('notify.action.export'), e)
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
        className="@container"
        fixed
        minWidth="520px"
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
            <DateRangeFilter clearable className="sm:ml-auto" value={{ from: f.from, to: f.to }} onChange={(r) => set(r)} />
            {filtered && (
              <Button size="sm" variant="ghost" onClick={() => set({ processId: '', status: '', from: '', to: '' })}>
                <FilterX />
                {t('sync.history.clearFilters')}
              </Button>
            )}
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
