import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Ban, FileCode2, History, ListChecks, RotateCw, Workflow, XCircle } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncRun } from '@/api/types'
import { useSyncProcess, useSyncRun } from '@/features/sync/api'
import { Elapsed, RunDialog, RunProgressCard, RunStatusBadge, SqlBlock, type RunTarget } from '@/features/sync/components'
import { fmtDuration } from '@/features/sync/meta'
import { PageHeader } from '@/components/common/PageHeader'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/misc'
import { fmtDate, fmtDateTime, fmtNumber } from '@/lib/format'

export default function SyncRunDetailPage() {
  const { t } = useTranslation()
  const { runId } = useParams()
  const rid = Number(runId)
  const q = useSyncRun(Number.isFinite(rid) ? rid : null)
  if (q.isLoading) return <Skeleton className="h-96 rounded-xl" />
  if (!q.data)
    return (
      <EmptyState
        icon={<History />}
        title={t('sync.history.notFound')}
        description={q.isError ? errorMessage(q.error) : undefined}
        action={
          <Button asChild variant="outline">
            <Link to="/admin/sync/history">{t('common.back')}</Link>
          </Button>
        }
      />
    )
  return <RunView key={q.data.id} run={q.data} />
}

function RunView({ run: r }: { run: SyncRun }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const proc = useSyncProcess(r.processId).data
  const [target, setTarget] = React.useState<RunTarget | null>(null)
  const [open, setOpen] = React.useState(false)
  const canRetry = (r.status === 'FAILED' || r.status === 'BLOCKED') && proc != null && !proc.archived

  const rows: [string, React.ReactNode][] = [
    [t('common.status'), <RunStatusBadge status={r.status} />],
    [
      t('sync.history.col.process'),
      <Link to={`/admin/sync/processes/${r.processId}`} className="font-medium text-link hover:underline">
        {r.processName ?? `#${r.processId}`}
      </Link>,
    ],
    [t('sync.history.col.started'), fmtDateTime(r.startedAt)],
    [t('sync.history.col.ended'), r.status === 'RUNNING' ? t('sync.runStatus.RUNNING') : fmtDateTime(r.endedAt)],
    [t('sync.history.col.duration'), r.status === 'RUNNING' ? <Elapsed from={r.startedAt} /> : fmtDuration(r.durationSec, t)],
    [t('sync.history.col.rows'), r.rows != null ? fmtNumber(r.rows) : '—'],
    [t('sync.history.col.runBy'), `${t(`sync.runBy.${r.runBy}`)}${r.runByUser ? ` · ${r.runByUser}` : ''}`],
    [t('sync.history.col.snapshot'), fmtDate(r.snapshotDate)],
    [
      t('sync.history.retryOf'),
      r.retryOf ? (
        <Link to={`/admin/sync/history/${r.retryOf}`} className="font-mono text-link hover:underline">
          #{r.retryOf}
        </Link>
      ) : (
        '—'
      ),
    ],
  ]

  return (
    <>
      <PageHeader
        crumbs={[
          { label: t('nav.sync'), to: '/admin/sync/processes' },
          { label: t('sync.tabs.history'), to: '/admin/sync/history' },
          { label: t('sync.run.runNo', { id: r.id }) },
        ]}
        icon={<History />}
        title={t('sync.run.runNo', { id: r.id })}
        description={
          <span className="flex flex-wrap items-center gap-2">
            <RunStatusBadge status={r.status} />
            <span>{r.processName}</span>
          </span>
        }
        actions={
          <>
            {canRetry && (
              <Button
                onClick={() => {
                  setTarget({ mode: 'retry', process: proc, retry: { id: r.id, snapshotDate: r.snapshotDate } })
                  setOpen(true)
                }}
              >
                <RotateCw />
                {t('sync.run.confirm.retry')}
              </Button>
            )}
            <Button asChild variant="outline">
              <Link to={`/admin/sync/processes/${r.processId}`}>
                <Workflow />
                {t('sync.history.openProcess')}
              </Link>
            </Button>
          </>
        }
      />

      <div className="grid gap-5">
        {r.status === 'RUNNING' && <RunProgressCard runId={r.id} showProcess={false} />}
        {r.status === 'FAILED' && r.errorMessage && (
          <div className="grid gap-2 rounded-xl border border-danger/30 bg-danger-soft p-4 text-sm text-danger">
            <span className="flex items-center gap-2 font-medium">
              <XCircle className="size-4" />
              {t('sync.history.errorTitle')}
            </span>
            <pre className="max-h-72 overflow-auto font-mono text-xs whitespace-pre-wrap break-words scrollbar-thin">{r.errorMessage}</pre>
          </div>
        )}
        {r.status === 'BLOCKED' && (
          <div className="grid gap-2 rounded-xl border border-warning/30 bg-warning-soft p-4 text-sm text-warning">
            <span className="flex items-center gap-2 font-medium">
              <Ban className="size-4" />
              {t('sync.history.blockedTitle')}
            </span>
            <span className="whitespace-pre-wrap">{r.blockedReason ?? '—'}</span>
            <span className="text-xs">{t('sync.history.blockedHint')}</span>
          </div>
        )}

        <Card>
          <CardHeader>
            <CardTitle className="flex items-center gap-2">
              <ListChecks className="size-4 text-muted-foreground" />
              {t('sync.history.overview')}
            </CardTitle>
          </CardHeader>
          <CardContent>
            <dl className="grid gap-x-6 gap-y-4 sm:grid-cols-2 lg:grid-cols-3">
              {rows.map(([k, v]) => (
                <div key={k} className="min-w-0">
                  <dt className="text-xs text-muted-foreground">{k}</dt>
                  <dd className="mt-0.5 text-sm break-words tabular">{v}</dd>
                </div>
              ))}
            </dl>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <div>
              <CardTitle className="flex items-center gap-2">
                <FileCode2 className="size-4 text-muted-foreground" />
                {t('sync.history.sqlTitle')}
              </CardTitle>
              <p className="mt-1 text-[13px] text-muted-foreground">{t('sync.history.sqlDesc')}</p>
            </div>
          </CardHeader>
          <CardContent className="grid gap-4">
            {r.cleanupSql || r.insertSql ? (
              <>
                <SqlBlock title={t('sync.preview.cleanupSql')} sql={r.cleanupSql} />
                <SqlBlock title={t('sync.preview.insertSql')} sql={r.insertSql} />
              </>
            ) : (
              <p className="text-[13px] text-muted-foreground">{t('sync.history.noSql')}</p>
            )}
          </CardContent>
        </Card>
      </div>

      <RunDialog target={target} open={open} onOpenChange={setOpen} onStarted={(nr) => navigate(`/admin/sync/history/${nr.id}`)} />
    </>
  )
}
