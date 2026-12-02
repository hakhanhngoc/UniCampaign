import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, NavLink } from 'react-router-dom'
import { toast } from 'sonner'
import { Archive, Check, CheckCircle2, Copy, Database, History, Loader2, Play, RotateCw, Workflow, X, XCircle, Zap, Ban } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { SyncLoadStrategy, SyncRun, SyncRunStatus, SyncSourceType } from '@/api/types'
import { Badge, StatusDot } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Progress } from '@/components/ui/misc'
import { fmtDate, fmtDateTime, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { useRunSyncProcess, useSyncRun } from './api'
import { fmtDuration, RUN_TONE } from './meta'

// ───────────── Nhãn trạng thái ─────────────
export function RunStatusBadge({ status, className }: { status: SyncRunStatus | null | undefined; className?: string }) {
  const { t } = useTranslation()
  if (!status) return <span className={cn('text-xs text-muted-foreground', className)}>{t('sync.neverRun')}</span>
  if (status === 'RUNNING')
    return (
      <Badge variant="info" className={className}>
        <Loader2 className="animate-spin" />
        {t('sync.runStatus.RUNNING')}
      </Badge>
    )
  return (
    <StatusDot variant={RUN_TONE[status]} className={className}>
      {t(`sync.runStatus.${status}`)}
    </StatusDot>
  )
}

export function SourceTypeBadge({ type }: { type: SyncSourceType | null | undefined }) {
  const { t } = useTranslation()
  if (!type) return null
  return (
    <Badge variant="outline" className="font-mono text-[11px]">
      {t(`sync.sourceType.${type}`)}
    </Badge>
  )
}

export function StrategyBadge({ strategy }: { strategy: SyncLoadStrategy }) {
  const { t } = useTranslation()
  return <Badge variant={strategy === 'TRUNCATE_LOAD' ? 'brand' : 'neutral'}>{t(`sync.strategy.${strategy}`)}</Badge>
}

export function ArchivedBadge() {
  const { t } = useTranslation()
  return (
    <Badge variant="warning">
      <Archive />
      {t('sync.archived')}
    </Badge>
  )
}

// ───────────── Điều hướng giữa 3 màn ─────────────
const TABS = [
  { to: '/admin/sync/processes', key: 'processes', icon: Workflow },
  { to: '/admin/sync/databases', key: 'databases', icon: Database },
  { to: '/admin/sync/history', key: 'history', icon: History },
] as const

export function SyncTabs({ className }: { className?: string }) {
  const { t } = useTranslation()
  return (
    <nav aria-label={t('nav.sync')} className={cn('mb-5 inline-flex max-w-full items-center gap-1 overflow-x-auto rounded-xl bg-muted p-1 scrollbar-thin', className)}>
      {TABS.map((tab) => (
        <NavLink
          key={tab.key}
          to={tab.to}
          className={({ isActive }) =>
            cn(
              'inline-flex h-8 shrink-0 items-center gap-1.5 rounded-lg px-3 text-sm font-medium whitespace-nowrap text-muted-foreground outline-none transition hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring [&_svg]:size-4',
              isActive && 'bg-card text-foreground shadow-sm',
            )
          }
        >
          {React.createElement(tab.icon)}
          {t(`sync.tabs.${tab.key}`)}
        </NavLink>
      ))}
    </nav>
  )
}

// ───────────── Khối SQL có nút sao chép ─────────────
export function SqlBlock({ title, sql, className, maxHeight = 'max-h-64' }: { title?: React.ReactNode; sql: string | null | undefined; className?: string; maxHeight?: string }) {
  const { t } = useTranslation()
  const [copied, setCopied] = React.useState(false)
  if (!sql) return null
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(sql)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      toast.error(t('sync.copyFailed'))
    }
  }
  const button = (
    <Button type="button" size="sm" variant="ghost" className={cn('h-7 px-2', title ? 'ml-auto' : 'absolute top-1.5 right-1.5 bg-card/80 backdrop-blur')} onClick={copy} aria-label={t('sync.copy')}>
      {copied ? <Check className="text-success" /> : <Copy />}
      {copied ? t('sync.copied') : t('sync.copy')}
    </Button>
  )
  return (
    <div className={cn('relative grid gap-1.5', className)}>
      {title && (
        <div className="flex items-center gap-2">
          <span className="text-xs font-medium text-muted-foreground">{title}</span>
          {button}
        </div>
      )}
      <pre className={cn('overflow-auto rounded-lg border bg-muted/50 p-3 font-mono text-xs leading-relaxed whitespace-pre-wrap break-all scrollbar-thin', !title && 'pr-28', maxHeight)}>{sql}</pre>
      {!title && button}
    </div>
  )
}

// ───────────── Thời gian đã chạy (tự tăng mỗi giây khi đang chạy) ─────────────
export function Elapsed({ from }: { from: string }) {
  const { t } = useTranslation()
  const [now, setNow] = React.useState(() => Date.now())
  React.useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(id)
  }, [])
  return <>{fmtDuration((now - new Date(from).getTime()) / 1000, t)}</>
}

// ───────────── Hộp xác nhận chạy / chạy ép buộc / chạy lại ─────────────
export type RunMode = 'run' | 'force' | 'retry'
export interface RunTarget {
  mode: RunMode
  process: { id: number; name: string; targetTable: string; loadStrategy: SyncLoadStrategy }
  /** lần chạy FAILED / BLOCKED cần chạy lại */
  retry?: { id: number; snapshotDate: string | null }
}

/**
 * Xác nhận trước khi nạp: nói rõ cách nạp sẽ làm gì với bảng đích. Chạy ép buộc (bỏ qua phụ thuộc, thay lần chạy treo)
 * phải gõ lại tên tiến trình như BOC. `onStarted` nhận lần chạy vừa mở (RUNNING hoặc BLOCKED).
 */
export function RunDialog({ target, open, onOpenChange, onStarted }: { target: RunTarget | null; open: boolean; onOpenChange: (o: boolean) => void; onStarted: (run: SyncRun) => void }) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md" hideClose>
        {target && <RunDialogBody key={`${target.mode}-${target.process.id}-${target.retry?.id ?? ''}`} target={target} onClose={() => onOpenChange(false)} onStarted={onStarted} />}
      </DialogContent>
    </Dialog>
  )
}

function RunDialogBody({ target, onClose, onStarted }: { target: RunTarget; onClose: () => void; onStarted: (run: SyncRun) => void }) {
  const { t } = useTranslation()
  const run = useRunSyncProcess()
  const [typed, setTyped] = React.useState('')
  const { mode, process: p, retry } = target
  const needsName = mode === 'force'
  const ok = !needsName || typed.trim() === p.name.trim()
  const Icon = mode === 'force' ? Zap : mode === 'retry' ? RotateCw : Play

  const confirm = () => {
    if (!ok) return
    run.mutate(
      { id: p.id, retryOf: retry?.id, force: mode === 'force' },
      {
        onSuccess: (r) => {
          if (r.status === 'BLOCKED') toast.warning(t('sync.run.blockedToast', { name: p.name }), { description: r.blockedReason ?? undefined })
          else toast.info(t('sync.run.startedToast', { name: p.name }), { description: t('sync.run.startedDesc') })
          onStarted(r)
          onClose()
        },
        onError: (e) => {
          toast.error(e instanceof ApiError && e.statusCode === 'SYNC_ALREADY_RUNNING' ? t('sync.run.alreadyRunning') : t('sync.run.failedToStart'), { description: errorMessage(e) })
        },
      },
    )
  }

  return (
    <form
      className="grid gap-4"
      onSubmit={(e) => {
        e.preventDefault()
        confirm()
      }}
    >
      <div className="flex gap-4">
        <span className={cn('grid size-10 shrink-0 place-items-center rounded-full', mode === 'force' ? 'bg-warning-soft text-warning' : 'bg-accent text-brand-600')}>
          <Icon className="size-5" />
        </span>
        <DialogHeader className="pr-0">
          <DialogTitle>{t(`sync.run.title.${mode}`)}</DialogTitle>
          <DialogDescription>{mode === 'retry' && retry ? t('sync.run.retryDesc', { id: retry.id, name: p.name, date: fmtDate(retry.snapshotDate) }) : t('sync.run.desc', { name: p.name })}</DialogDescription>
        </DialogHeader>
      </div>
      <p className="rounded-xl bg-muted/60 p-3 text-[13px] leading-relaxed">
        {t(`sync.run.effect.${p.loadStrategy}`, { table: p.targetTable })}
      </p>
      {mode === 'force' && <p className="rounded-xl bg-warning-soft p-3 text-[13px] leading-relaxed text-warning">{t('sync.run.forceWarn')}</p>}
      {needsName && (
        <div className="grid gap-1.5">
          <label htmlFor="sync-run-confirm-name" className="text-sm">
            {t('sync.run.typeName')} <code className="rounded bg-muted px-1.5 py-0.5 font-mono text-xs">{p.name}</code>
          </label>
          <Input id="sync-run-confirm-name" autoFocus autoComplete="off" value={typed} onChange={(e) => setTyped(e.target.value)} />
        </div>
      )}
      <DialogFooter>
        <Button type="button" variant="outline" onClick={onClose} disabled={run.isPending}>
          {t('common.cancel')}
        </Button>
        <Button type="submit" loading={run.isPending} disabled={!ok}>
          <Icon />
          {t(`sync.run.confirm.${mode}`)}
        </Button>
      </DialogFooter>
    </form>
  )
}

// ───────────── Thẻ theo dõi một lần chạy ─────────────
/** Hỏi lại lần chạy 2 giây/lần khi RUNNING, hiện số dòng đã nạp; khi xong báo kết quả (toast) và giữ thẻ đến khi đóng. */
export function RunProgressCard({ runId, onDismiss, showProcess = true, className }: { runId: number; onDismiss?: () => void; showProcess?: boolean; className?: string }) {
  const { t } = useTranslation()
  const q = useSyncRun(runId)
  const run = q.data
  const status = run?.status

  // Báo kết quả đúng một lần khi chuyển RUNNING → trạng thái cuối (chỉ gọi toast, không setState)
  const prev = React.useRef<SyncRunStatus | undefined>(undefined)
  React.useEffect(() => {
    if (prev.current === 'RUNNING' && run && run.status !== 'RUNNING') {
      const name = run.processName ?? `#${run.processId}`
      if (run.status === 'SUCCESS') toast.success(t('sync.run.doneToast', { name }), { description: t('sync.run.doneDesc', { rows: fmtNumber(run.rows ?? 0), duration: fmtDuration(run.durationSec, t) }) })
      else if (run.status === 'FAILED') toast.error(t('sync.run.failedToast', { name }), { description: run.errorMessage ?? undefined })
      else toast.warning(t('sync.run.blockedToast', { name }), { description: run.blockedReason ?? undefined })
    }
    prev.current = run?.status
  }, [run, t])

  const tone = status === 'SUCCESS' ? 'border-success/40' : status === 'FAILED' ? 'border-danger/40' : status === 'BLOCKED' ? 'border-warning/40' : 'border-info/40'
  const StatusIcon = status === 'SUCCESS' ? CheckCircle2 : status === 'FAILED' ? XCircle : status === 'BLOCKED' ? Ban : Loader2

  return (
    <section aria-live="polite" className={cn('rounded-xl border bg-card p-4 shadow-card', tone, className)}>
      <div className="flex items-start gap-3">
        <StatusIcon
          className={cn(
            'mt-0.5 size-5 shrink-0',
            status === 'SUCCESS' ? 'text-success' : status === 'FAILED' ? 'text-danger' : status === 'BLOCKED' ? 'text-warning' : 'animate-spin text-info',
          )}
        />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <span className="text-sm font-semibold">
              {showProcess && run?.processName ? `${run.processName} · ` : ''}
              <Link to={`/admin/sync/history/${runId}`} className="text-link hover:underline">
                {t('sync.run.runNo', { id: runId })}
              </Link>
            </span>
            <RunStatusBadge status={status} />
            {run?.retryOf && <Badge variant="outline">{t('sync.history.retryOfShort', { id: run.retryOf })}</Badge>}
          </div>
          {!run ? (
            <p className="mt-1 text-sm text-muted-foreground">{q.isError ? errorMessage(q.error) : t('sync.loading')}</p>
          ) : run.status === 'RUNNING' ? (
            <div className="mt-2 grid gap-2">
              <Progress value={100} className="h-1.5" indicatorClassName="animate-pulse bg-info" />
              <p className="text-[13px] text-muted-foreground tabular">
                {t('sync.run.progress', { rows: fmtNumber(run.rows ?? 0) })} · <Elapsed from={run.startedAt} />
              </p>
              <p className="text-xs text-muted-foreground">{t('sync.run.progressHint')}</p>
            </div>
          ) : run.status === 'SUCCESS' ? (
            <p className="mt-1 text-[13px] text-muted-foreground tabular">{t('sync.run.doneDesc', { rows: fmtNumber(run.rows ?? 0), duration: fmtDuration(run.durationSec, t) })} · {fmtDateTime(run.endedAt)}</p>
          ) : (
            <p className={cn('mt-1 text-[13px] break-words whitespace-pre-wrap', run.status === 'FAILED' ? 'text-danger' : 'text-warning')}>
              {run.status === 'FAILED' ? run.errorMessage : run.blockedReason}
            </p>
          )}
        </div>
        {onDismiss && status !== 'RUNNING' && (
          <Button size="icon-sm" variant="ghost" onClick={onDismiss} aria-label={t('common.close')} title={t('common.close')}>
            <X />
          </Button>
        )}
      </div>
    </section>
  )
}
