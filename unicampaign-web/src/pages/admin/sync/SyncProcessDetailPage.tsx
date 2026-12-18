import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Archive, ArchiveRestore, CalendarClock, Database, History, MoreHorizontal, Pencil, Play, RotateCw, Settings2, Trash2, Workflow, XCircle, Zap } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncProcessDetail, SyncRun } from '@/api/types'
import { useArchiveSyncProcess, useCronPreview, useSyncProcess } from '@/features/sync/api'
import { ArchivedBadge, RunDialog, RunProgressCard, RunStatusBadge, SourceTypeBadge, SqlBlock, StrategyBadge, type RunTarget } from '@/features/sync/components'
import { DependencySection } from '@/features/sync/DependencySection'
import { SqlPreviewPanel } from '@/features/sync/SqlPreviewPanel'
import { describeCron, fmtDuration, SUBSCRIBER_SNAPSHOT_TABLE } from '@/features/sync/meta'
import { PageHeader } from '@/components/common/PageHeader'
import { ConfirmDialog } from '@/components/common/dialogs'
import { EmptyState } from '@/components/common/EmptyState'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Skeleton } from '@/components/ui/misc'
import { fmtDate, fmtDateTime, fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'

export default function SyncProcessDetailPage() {
  const { t } = useTranslation()
  const { id } = useParams()
  const pid = Number(id)
  const q = useSyncProcess(Number.isFinite(pid) ? pid : null)
  const p = q.data

  if (q.isLoading) return <Skeleton className="h-96 rounded-xl" />
  if (!p)
    return (
      <EmptyState
        icon={<Workflow />}
        title={t('sync.process.notFound')}
        description={q.isError ? errorMessage(q.error) : undefined}
        action={
          <Button asChild variant="outline">
            <Link to="/admin/sync/processes">{t('common.back')}</Link>
          </Button>
        }
      />
    )
  // key theo id: sang tiến trình khác (link phụ thuộc) thì state theo dõi / hộp thoại làm lại từ đầu
  return <ProcessView key={p.id} p={p} />
}

function ProcessView({ p }: { p: SyncProcessDetail }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const archive = useArchiveSyncProcess()

  const [runTarget, setRunTarget] = React.useState<RunTarget | null>(null)
  const [runOpen, setRunOpen] = React.useState(false)
  const askRun = (mode: RunTarget['mode'], retry?: SyncRun) => {
    setRunTarget({ mode, process: p, retry: retry ? { id: retry.id, snapshotDate: retry.snapshotDate } : undefined })
    setRunOpen(true)
  }
  // Lần chạy đang theo dõi: lần vừa bấm, nếu không thì lần đang RUNNING (vd chạy theo lịch)
  const [started, setStarted] = React.useState<number | null>(null)
  const [dismissed, setDismissed] = React.useState<number[]>([])
  const runningRun = p.recentRuns.find((r) => r.status === 'RUNNING')
  const watchId = [started, runningRun?.id].find((x): x is number => x != null && !dismissed.includes(x)) ?? null
  const showWatch = watchId != null

  const [archiveOpen, setArchiveOpen] = React.useState(false)
  const isRunning = p.lastStatus === 'RUNNING'
  const lastFailed = p.lastStatus === 'FAILED' ? p.recentRuns.find((r) => r.status === 'FAILED') : undefined

  return (
    <>
      <PageHeader
        crumbs={[
          { label: t('nav.sync'), to: '/admin/sync/processes' },
          { label: t('sync.tabs.processes'), to: '/admin/sync/processes' },
          { label: p.name },
        ]}
        icon={<Workflow />}
        title={p.name}
        description={
          <span className="flex flex-wrap items-center gap-2">
            <RunStatusBadge status={p.lastStatus} />
            <Badge variant={p.enabled ? 'success' : 'neutral'}>{t(p.enabled ? 'sync.on' : 'sync.off')}</Badge>
            {p.archived && <ArchivedBadge />}
            <span>
              {p.databaseName ?? '—'} → <code className="font-mono">{p.targetTable}</code>
            </span>
          </span>
        }
        actions={
          p.archived ? (
            <Button
              onClick={() =>
                archive.mutate(
                  { id: p.id, archive: false },
                  {
                    onSuccess: () => notifyOk(t('notify.action.syncProcUnarchive'), t('sync.process.unarchived', { name: p.name })),
                    onError: (e) => notifyFail(t('notify.action.syncProcUnarchive'), e),
                  },
                )
              }
              loading={archive.isPending}
            >
              <ArchiveRestore />
              {t('sync.unarchive')}
            </Button>
          ) : (
            <>
              <Button onClick={() => askRun('run')} disabled={isRunning} title={isRunning ? t('sync.run.isRunning') : undefined}>
                <Play />
                {t('sync.run.confirm.run')}
              </Button>
              <Button variant="outline" onClick={() => askRun('force')} title={t('sync.run.forceTitle')}>
                <Zap />
                {t('sync.run.confirm.force')}
              </Button>
              <Button variant="outline" onClick={() => navigate(`/admin/sync/processes/${p.id}/edit`)}>
                <Pencil />
                {t('common.edit')}
              </Button>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button variant="outline" size="icon" aria-label={t('common.actions')}>
                    <MoreHorizontal />
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem onSelect={() => navigate(`/admin/sync/history?processId=${p.id}`)}>
                    <History />
                    {t('sync.process.viewHistory')}
                  </DropdownMenuItem>
                  <DropdownMenuItem variant="destructive" onSelect={() => setArchiveOpen(true)}>
                    <Trash2 />
                    {t('sync.archive')}
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </>
          )
        }
      />

      <div className="grid gap-5">
        {p.archived && (
          <p className="flex items-start gap-2 rounded-xl border border-warning/30 bg-warning-soft p-4 text-sm text-warning">
            <Archive className="mt-0.5 size-4 shrink-0" />
            <span>
              {t('sync.process.archivedBanner')}
              {p.archivedAt && <span className="block text-xs">{t('sync.archivedAt', { time: fmtDateTime(p.archivedAt) })}</span>}
            </span>
          </p>
        )}
        {showWatch && <RunProgressCard runId={watchId} showProcess={false} onDismiss={() => setDismissed((d) => [...d, watchId])} />}
        {lastFailed && !showWatch && (
          <div className="grid gap-2 rounded-xl border border-danger/30 bg-danger-soft p-4 text-sm text-danger">
            <div className="flex flex-wrap items-center gap-2 font-medium">
              <XCircle className="size-4" />
              {t('sync.process.lastError')}
              <Link to={`/admin/sync/history/${lastFailed.id}`} className="text-xs font-normal underline underline-offset-2">
                {t('sync.run.runNo', { id: lastFailed.id })} · {fmtDateTime(lastFailed.startedAt)}
              </Link>
              <Button size="sm" variant="outline" className="ml-auto" onClick={() => askRun('retry', lastFailed)}>
                <RotateCw />
                {t('sync.run.confirm.retry')}
              </Button>
            </div>
            <pre className="max-h-48 overflow-auto font-mono text-xs whitespace-pre-wrap break-words scrollbar-thin">{lastFailed.errorMessage}</pre>
          </div>
        )}

        <div className="grid gap-5 lg:grid-cols-2">
          <Card>
            <CardHeader>
              <CardTitle className="flex items-center gap-2">
                <Database className="size-4 text-muted-foreground" />
                {t('sync.process.sourceCard')}
              </CardTitle>
              <Button asChild size="sm" variant="ghost">
                <Link to="/admin/sync/databases">{t('sync.process.manageDatabases')}</Link>
              </Button>
            </CardHeader>
            <CardContent>
              <dl className="grid grid-cols-[8.5rem_1fr] gap-x-4 gap-y-2.5 text-sm">
                <dt className="text-muted-foreground">{t('sync.db.name')}</dt>
                <dd className="flex flex-wrap items-center gap-2">
                  <span className="font-medium">{p.databaseName ?? '—'}</span>
                  <SourceTypeBadge type={p.sourceType} />
                  {p.databaseArchived && <ArchivedBadge />}
                </dd>
                <dt className="text-muted-foreground">{t('sync.db.url')}</dt>
                <dd className="min-w-0 font-mono text-xs break-all">{p.connectionUrl ?? '—'}</dd>
                <dt className="text-muted-foreground">{t('sync.db.username')}</dt>
                <dd className="font-mono text-xs">{p.username ?? '—'}</dd>
              </dl>
            </CardContent>
          </Card>
          <Card>
            <CardHeader>
              <CardTitle className="flex items-center gap-2">
                <Settings2 className="size-4 text-muted-foreground" />
                {t('sync.process.configCard')}
              </CardTitle>
            </CardHeader>
            <CardContent>
              <dl className="grid grid-cols-[8.5rem_1fr] gap-x-4 gap-y-2.5 text-sm">
                <dt className="text-muted-foreground">{t('sync.process.targetTable')}</dt>
                <dd className="flex flex-wrap items-center gap-2">
                  <code className="font-mono text-[13px]">{p.targetTable}</code>
                  {p.targetTable === SUBSCRIBER_SNAPSHOT_TABLE && <Badge variant="info">{t('sync.process.snapshotTable')}</Badge>}
                </dd>
                <dt className="text-muted-foreground">{t('sync.process.strategy')}</dt>
                <dd className="grid justify-items-start gap-1">
                  <StrategyBadge strategy={p.loadStrategy} />
                  <span className="text-xs text-muted-foreground">{t(`sync.strategy.${p.loadStrategy}_desc`)}</span>
                </dd>
                <dt className="text-muted-foreground">{t('sync.process.schedule')}</dt>
                <dd>
                  <ScheduleInfo p={p} />
                </dd>
                <dt className="text-muted-foreground">{t('sync.process.rowsLast')}</dt>
                <dd className="tabular">{p.rowsLast != null ? fmtNumber(p.rowsLast) : '—'}</dd>
                <dt className="text-muted-foreground">{t('common.createdAt')}</dt>
                <dd className="tabular">
                  {fmtDateTime(p.createdAt)}
                  {p.createdBy && <span className="text-muted-foreground"> · {p.createdBy}</span>}
                </dd>
                <dt className="text-muted-foreground">{t('common.updatedAt')}</dt>
                <dd className="tabular">
                  {p.updatedAt ? fmtDateTime(p.updatedAt) : '—'}
                  {p.updatedBy && <span className="text-muted-foreground"> · {p.updatedBy}</span>}
                </dd>
              </dl>
            </CardContent>
          </Card>
        </div>

        <Card>
          <CardHeader>
            <CardTitle>{t('sync.process.sqlCommand')}</CardTitle>
          </CardHeader>
          <CardContent className="pt-3">
            <SqlBlock sql={p.sqlCommand} maxHeight="max-h-80" />
          </CardContent>
        </Card>

        <SqlPreviewPanel processId={p.id} targetTable={p.targetTable} disabled={p.archived} disabledReason={t('sync.preview.archivedHint')} />

        <DependencySection mode="live" processId={p.id} dependencies={p.dependencies} dependents={p.dependents} readOnly={p.archived} />

        <RecentRuns p={p} onRetry={(r) => askRun('retry', r)} />
      </div>

      <RunDialog
        target={runTarget}
        open={runOpen}
        onOpenChange={setRunOpen}
        onStarted={(r) => setStarted(r.id)}
      />
      <ConfirmDialog
        open={archiveOpen}
        onOpenChange={setArchiveOpen}
        destructive
        title={t('sync.process.archiveTitle', { name: p.name })}
        description={t('sync.process.archiveDesc')}
        confirmLabel={t('sync.archive')}
        loading={archive.isPending}
        onConfirm={() =>
          archive.mutate(
            { id: p.id, archive: true },
            {
              onSuccess: () => {
                notifyOk(t('notify.action.syncProcArchive'), p.name)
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

function ScheduleInfo({ p }: { p: SyncProcessDetail }) {
  const { t } = useTranslation()
  const expr = p.scheduleCron ?? ''
  const next = useCronPreview(p.scheduled ? expr : '', 3)
  if (!expr) return <span className="text-muted-foreground">{t('sync.cron.manualOnly')}</span>
  const text = describeCron(expr, t)
  return (
    <div className="grid gap-1">
      <span className="flex flex-wrap items-center gap-2">
        <CalendarClock className="size-4 text-brand-600" />
        {text && <span>{text}</span>}
        <code className="rounded bg-muted px-1.5 py-0.5 font-mono text-xs">{expr}</code>
      </span>
      {!p.scheduled ? (
        <span className="text-xs text-muted-foreground">{t('sync.cron.notScheduled')}</span>
      ) : next.data?.nextRuns.length ? (
        <span className="text-xs text-muted-foreground tabular">{t('sync.cron.nextList', { list: next.data.nextRuns.map((r) => fmtDateTime(r)).join(' · ') })}</span>
      ) : null}
    </div>
  )
}

function RecentRuns({ p, onRetry }: { p: SyncProcessDetail; onRetry: (r: SyncRun) => void }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <History className="size-4 text-muted-foreground" />
          {t('sync.process.recentRuns')}
        </CardTitle>
        <Button asChild size="sm" variant="ghost">
          <Link to={`/admin/sync/history?processId=${p.id}`}>{t('common.viewAll')}</Link>
        </Button>
      </CardHeader>
      <CardContent className="px-0 pb-2">
        {p.recentRuns.length === 0 ? (
          <p className="px-5 pb-3 text-[13px] text-muted-foreground">{t('sync.process.noRuns')}</p>
        ) : (
          <div className="overflow-x-auto scrollbar-thin">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-y bg-muted/50 text-xs text-muted-foreground">
                  <th className="w-14 px-2 py-2 text-center font-medium">{t('table.no')}</th>
                  <th className="px-3 py-2 text-left font-medium">{t('sync.history.col.run')}</th>
                  <th className="px-3 py-2 text-left font-medium">{t('common.status')}</th>
                  <th className="px-3 py-2 text-left font-medium">{t('sync.history.col.started')}</th>
                  <th className="px-3 py-2 text-right font-medium">{t('sync.history.col.duration')}</th>
                  <th className="px-3 py-2 text-right font-medium">{t('sync.history.col.rows')}</th>
                  <th className="px-3 py-2 text-left font-medium">{t('sync.history.col.snapshot')}</th>
                  <th className="px-3 py-2 text-left font-medium">{t('sync.history.col.runBy')}</th>
                  <th className="px-5 py-2">
                    <span className="sr-only">{t('common.actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {p.recentRuns.map((r, i) => (
                  <tr key={r.id} className="cursor-pointer border-b transition-colors last:border-0 hover:bg-muted/40" onClick={() => navigate(`/admin/sync/history/${r.id}`)}>
                    <td className="px-2 py-2.5 text-center text-[13px] tabular text-muted-foreground">{i + 1}</td>
                    <td className="px-3 py-2.5 font-mono text-xs">
                      #{r.id}
                      {r.retryOf && <span className="ml-1.5 text-muted-foreground">↻ #{r.retryOf}</span>}
                    </td>
                    <td className="px-3 py-2.5">
                      <RunStatusBadge status={r.status} />
                    </td>
                    <td className="px-3 py-2.5 text-[13px] whitespace-nowrap tabular">{fmtDateTime(r.startedAt)}</td>
                    <td className="px-3 py-2.5 text-right text-[13px] whitespace-nowrap tabular">{fmtDuration(r.durationSec, t)}</td>
                    <td className="px-3 py-2.5 text-right tabular">{r.rows != null ? fmtNumber(r.rows) : '—'}</td>
                    <td className="px-3 py-2.5 text-[13px] tabular">{fmtDate(r.snapshotDate)}</td>
                    <td className="px-3 py-2.5 text-[13px]">
                      {t(`sync.runBy.${r.runBy}`)}
                      {r.runByUser && <span className="text-muted-foreground"> · {r.runByUser}</span>}
                    </td>
                    <td className="px-5 py-2.5 text-right" onClick={(e) => e.stopPropagation()}>
                      {(r.status === 'FAILED' || r.status === 'BLOCKED') && !p.archived && (
                        <Button size="sm" variant="ghost" onClick={() => onRetry(r)} title={t('sync.run.retryTitle')}>
                          <RotateCw />
                          {t('sync.run.confirm.retry')}
                        </Button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </CardContent>
    </Card>
  )
}
