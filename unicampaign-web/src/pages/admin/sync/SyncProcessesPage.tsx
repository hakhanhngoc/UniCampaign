import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { ArchiveRestore, DatabaseZap, MoreHorizontal, Pencil, Play, Plus, RefreshCw, Trash2, Workflow, Zap } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncProcess } from '@/api/types'
import { SYNC_RUN_STATUSES } from '@/api/types'
import { useArchiveSyncProcess, useCronPreview, useSyncProcesses } from '@/features/sync/api'
import { ArchivedBadge, RunDialog, RunProgressCard, RunStatusBadge, SourceTypeBadge, StrategyBadge, SyncTabs, type RunTarget } from '@/features/sync/components'
import { describeCron } from '@/features/sync/meta'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { ConfirmDialog } from '@/components/common/dialogs'
import { EmptyState } from '@/components/common/EmptyState'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { fmtDateTime, fmtNumber, fmtRelative } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'

export default function SyncProcessesPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [showArchived, setShowArchived] = React.useState(false)
  const list = useSyncProcesses(showArchived)
  const archive = useArchiveSyncProcess()
  const [query, setQuery] = React.useState('')
  const [status, setStatus] = React.useState('')

  // Hộp xác nhận chạy: target giữ lại khi đóng để nội dung không biến mất giữa animation
  const [runTarget, setRunTarget] = React.useState<RunTarget | null>(null)
  const [runOpen, setRunOpen] = React.useState(false)
  const askRun = (p: SyncProcess, mode: 'run' | 'force') => {
    setRunTarget({ mode, process: p })
    setRunOpen(true)
  }
  // Các lần chạy vừa bấm từ màn này — mỗi lần một thẻ theo dõi
  const [watching, setWatching] = React.useState<number[]>([])

  const [toArchive, setToArchive] = React.useState<SyncProcess | null>(null)
  const [archiveOpen, setArchiveOpen] = React.useState(false)

  const q = query.trim().toLowerCase()
  const rows = (list.data ?? []).filter(
    (p) =>
      (!q || p.name.toLowerCase().includes(q) || p.targetTable.toLowerCase().includes(q) || (p.databaseName ?? '').toLowerCase().includes(q)) &&
      (!status || (status === 'NEVER' ? p.lastStatus == null : p.lastStatus === status)),
  )
  const running = (list.data ?? []).filter((p) => p.lastStatus === 'RUNNING').length

  const unarchive = (p: SyncProcess) =>
    archive.mutate(
      { id: p.id, archive: false },
      {
        onSuccess: () => notifyOk(t('notify.action.syncProcUnarchive'), t('sync.process.unarchived', { name: p.name })),
        onError: (e) => notifyFail(t('notify.action.syncProcUnarchive'), e),
      },
    )

  const stop = (e: React.SyntheticEvent) => e.stopPropagation()
  const columns: Column<SyncProcess>[] = [
    {
      key: 'name',
      header: t('sync.process.col.name'),
      cell: (p) => (
        <div className={cn('min-w-0', p.archived && 'opacity-70')}>
          <div className="flex min-w-0 items-center gap-2">
            <span className="truncate font-medium" title={p.name}>
              {p.name}
            </span>
            {p.archived && <ArchivedBadge />}
          </div>
          <div className="mt-1 flex min-w-0 items-center gap-1.5 text-xs text-muted-foreground">
            <SourceTypeBadge type={p.sourceType} />
            <span className="min-w-0 truncate" title={p.databaseName ?? undefined}>
              {p.databaseName ?? t('sync.process.noDatabase')}
            </span>
          </div>
        </div>
      ),
    },
    {
      key: 'target',
      header: t('sync.process.col.target'),
      width: '200px',
      cell: (p) => (
        <div className="grid min-w-0 justify-items-start gap-1">
          <code className="max-w-full truncate font-mono text-[13px]" title={p.targetTable}>
            {p.targetTable}
          </code>
          <StrategyBadge strategy={p.loadStrategy} />
        </div>
      ),
    },
    { key: 'schedule', header: t('sync.process.col.schedule'), width: '192px', cell: (p) => <ScheduleCell process={p} /> },
    {
      key: 'enabled',
      header: t('sync.process.col.enabled'),
      width: '112px',
      cell: (p) => <Badge variant={p.enabled ? 'success' : 'neutral'}>{t(p.enabled ? 'sync.on' : 'sync.off')}</Badge>,
    },
    {
      key: 'last',
      header: t('sync.process.col.lastRun'),
      width: '136px',
      headerClassName: 'whitespace-normal',
      cell: (p) => (
        <div className="grid justify-items-start gap-1">
          <RunStatusBadge status={p.lastStatus} />
          {p.lastRunAt && (
            <span className="text-xs text-muted-foreground tabular" title={fmtDateTime(p.lastRunAt)}>
              {fmtRelative(p.lastRunAt)}
            </span>
          )}
        </div>
      ),
    },
    {
      key: 'rows',
      header: t('sync.process.col.rows'),
      align: 'right',
      width: '104px',
      cell: (p) => <span className="tabular">{p.rowsLast != null ? fmtNumber(p.rowsLast) : '—'}</span>,
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '136px',
      cell: (p) => (
        <div className="flex justify-end gap-1" onClick={stop} onKeyDown={stop}>
          {p.archived ? (
            <Button size="sm" variant="outline" onClick={() => unarchive(p)} disabled={archive.isPending}>
              <ArchiveRestore />
              {t('sync.unarchive')}
            </Button>
          ) : (
            <>
              <Button
                size="icon-sm"
                variant="ghost"
                className="text-brand-600"
                onClick={() => askRun(p, 'run')}
                disabled={p.lastStatus === 'RUNNING'}
                aria-label={`${t('sync.run.confirm.run')} ${p.name}`}
                title={p.lastStatus === 'RUNNING' ? t('sync.run.isRunning') : t('sync.run.confirm.run')}
              >
                <Play />
              </Button>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button size="icon-sm" variant="ghost" aria-label={`${t('common.actions')} ${p.name}`}>
                    <MoreHorizontal />
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem onSelect={() => askRun(p, 'force')}>
                    <Zap />
                    {t('sync.run.confirm.force')}
                  </DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => navigate(`/admin/sync/processes/${p.id}/edit`)}>
                    <Pencil />
                    {t('common.edit')}
                  </DropdownMenuItem>
                  <DropdownMenuSeparator />
                  <DropdownMenuItem
                    variant="destructive"
                    onSelect={() => {
                      setToArchive(p)
                      setArchiveOpen(true)
                    }}
                  >
                    <Trash2 />
                    {t('sync.archive')}
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </>
          )}
        </div>
      ),
    },
  ]

  const empty = !list.isLoading && (list.data ?? []).length === 0
  return (
    <>
      <PageHeader
        icon={<DatabaseZap />}
        title={t('nav.sync')}
        description={t('sync.desc')}
        actions={
          <Button onClick={() => navigate('/admin/sync/processes/new')}>
            <Plus />
            {t('sync.process.add')}
          </Button>
        }
      />
      <SyncTabs />

      {watching.length > 0 && (
        <div className="mb-4 grid gap-3">
          {watching.map((id) => (
            <RunProgressCard key={id} runId={id} onDismiss={() => setWatching((w) => w.filter((x) => x !== id))} />
          ))}
        </div>
      )}

      <DataTable
        fixed
        minWidth="1116px"
        toolbar={
          <>
            <SearchInput value={query} onChange={setQuery} placeholder={t('sync.process.searchPh')} className="w-full sm:w-64" />
            <Select
              className="w-44"
              value={status}
              onValueChange={setStatus}
              allLabel={t('sync.allLastStatus')}
              aria-label={t('sync.process.col.lastRun')}
              options={[...SYNC_RUN_STATUSES.map((s) => ({ value: s, label: t(`sync.runStatus.${s}`) })), { value: 'NEVER', label: t('sync.neverRun') }]}
            />
            <div className="flex flex-wrap items-center gap-3 sm:ml-auto">
              {running > 0 && (
                <span className="inline-flex items-center gap-1.5 text-xs text-info">
                  <RefreshCw className="size-3.5 animate-spin" />
                  {t('sync.process.runningCount', { count: running })}
                </span>
              )}
              <label className="flex cursor-pointer items-center gap-2 text-sm text-muted-foreground select-none">
                <Switch checked={showArchived} onCheckedChange={setShowArchived} />
                {t('sync.showArchived')}
              </label>
              <Button size="icon-sm" variant="ghost" onClick={() => list.refetch()} disabled={list.isFetching} aria-label={t('sync.refresh')} title={t('sync.refresh')}>
                <RefreshCw className={cn(list.isFetching && 'animate-spin')} />
              </Button>
            </div>
          </>
        }
        columns={columns}
        rows={rows}
        rowKey={(p) => p.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        onRowClick={(p) => navigate(`/admin/sync/processes/${p.id}`)}
        empty={
          empty ? (
            <EmptyState
              icon={<Workflow />}
              title={t('sync.process.emptyTitle')}
              description={t('sync.process.emptyDesc')}
              action={
                <Button onClick={() => navigate('/admin/sync/processes/new')}>
                  <Plus />
                  {t('sync.process.add')}
                </Button>
              }
              className="py-6"
            />
          ) : undefined
        }
      />
      <p className="mt-3 text-xs text-muted-foreground">{t('sync.process.listNote')}</p>

      <RunDialog target={runTarget} open={runOpen} onOpenChange={setRunOpen} onStarted={(r) => setWatching((w) => [r.id, ...w.filter((x) => x !== r.id)])} />

      <ConfirmDialog
        open={archiveOpen}
        onOpenChange={setArchiveOpen}
        destructive
        title={t('sync.process.archiveTitle', { name: toArchive?.name ?? '' })}
        description={t('sync.process.archiveDesc')}
        confirmLabel={t('sync.archive')}
        loading={archive.isPending}
        onConfirm={() =>
          toArchive &&
          archive.mutate(
            { id: toArchive.id, archive: true },
            {
              onSuccess: () => {
                notifyOk(t('notify.action.syncProcArchive'), toArchive.name)
                setArchiveOpen(false)
              },
              onError: (e) => {
                notifyFail(t('notify.action.syncProcArchive'), e)
                setArchiveOpen(false)
              },
            },
          )
        }
      />
    </>
  )
}

/** Lịch: mô tả dễ đọc + lần chạy tới (gọi /cron/preview, cache theo biểu thức nên các tiến trình cùng lịch dùng chung). */
function ScheduleCell({ process: p }: { process: SyncProcess }) {
  const { t } = useTranslation()
  const expr = p.scheduleCron ?? ''
  const next = useCronPreview(p.scheduled ? expr : '', 1)
  if (!expr) return <span className="text-sm text-muted-foreground">{t('sync.cron.manualOnly')}</span>
  const text = describeCron(expr, t)
  return (
    <div className="grid min-w-0 gap-0.5">
      <span className="truncate text-sm" title={text ?? expr}>
        {text ?? <code className="font-mono text-xs">{expr}</code>}
      </span>
      {text && <code className="truncate font-mono text-[11px] text-muted-foreground">{expr}</code>}
      <span className="truncate text-xs text-muted-foreground tabular">
        {!p.scheduled
          ? t('sync.cron.notScheduled')
          : next.data?.nextRuns[0]
            ? t('sync.cron.nextAt', { time: fmtDateTime(next.data.nextRuns[0]) })
            : next.isLoading
              ? '…'
              : '—'}
      </span>
    </div>
  )
}
