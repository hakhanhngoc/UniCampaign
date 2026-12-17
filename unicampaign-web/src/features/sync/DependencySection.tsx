import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ArrowDownToLine, ArrowUpFromLine, Check, GitBranch, Pencil, Plus, Trash2, X } from 'lucide-react'
import type { SyncDependency, SyncProcess } from '@/api/types'
import { ConfirmDialog } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { fmtRelative } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'
import { useSyncDependencyMutations, useSyncProcesses } from './api'
import { RunStatusBadge } from './components'

/** Phụ thuộc giữ tạm khi tạo tiến trình — gửi kèm POST /processes. */
export interface LocalDependency {
  dependsOnId: number
  name: string
  lookbackHours: number
}

const DEFAULT_LOOKBACK = 24
const clampHours = (v: string) => {
  const n = Math.trunc(Number(v))
  return Number.isFinite(n) && v !== '' ? Math.min(720, Math.max(1, n)) : NaN
}

/**
 * Phụ thuộc giữa các tiến trình (chuyển từ DependencySection của BOC).
 * - live: sửa thẳng qua API (trang chi tiết / sửa), kèm danh sách tiến trình đang phụ thuộc tiến trình này.
 * - local: khi tạo mới, giữ trong state rồi gửi cùng lúc tạo.
 */
export function DependencySection(
  props:
    | { mode: 'live'; processId: number; dependencies: SyncDependency[]; dependents: SyncDependency[]; readOnly?: boolean }
    | { mode: 'local'; value: LocalDependency[]; onChange: (v: LocalDependency[]) => void },
) {
  const { t } = useTranslation()
  const processes = useSyncProcesses(false)
  const byId = React.useMemo(() => new Map((processes.data ?? []).map((p) => [p.id, p])), [processes.data])
  return (
    <Card>
      <CardHeader>
        <div className="flex items-start gap-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground">
            <GitBranch className="size-4" />
          </span>
          <div>
            <CardTitle>{t('sync.dep.title')}</CardTitle>
            <CardDescription>{t('sync.dep.desc')}</CardDescription>
          </div>
        </div>
      </CardHeader>
      <CardContent className="pt-4">
        {props.mode === 'live' ? (
          <div className="grid gap-6 lg:grid-cols-2">
            <LiveUpstream processId={props.processId} deps={props.dependencies} byId={byId} candidates={processes.data ?? []} readOnly={props.readOnly} />
            <section className="grid content-start gap-2">
              <h4 className="flex min-h-8 items-center gap-2 text-sm font-semibold">
                <ArrowDownToLine className="size-4 text-muted-foreground" />
                {t('sync.dep.dependents')}
              </h4>
              {props.dependents.length === 0 ? (
                <p className="text-[13px] text-muted-foreground">{t('sync.dep.noDependents')}</p>
              ) : (
                <ul className="grid gap-1.5">
                  {props.dependents.map((d) => (
                    <DepRow key={d.id} id={d.processId} name={d.processName} hours={d.lookbackHours} upstream={byId.get(d.processId)} />
                  ))}
                </ul>
              )}
            </section>
          </div>
        ) : (
          <LocalUpstream value={props.value} onChange={props.onChange} candidates={processes.data ?? []} />
        )}
      </CardContent>
    </Card>
  )
}

function DepRow({ id, name, hours, upstream, actions, link = true }: { id: number; name: string | null; hours: number; upstream?: SyncProcess; actions?: React.ReactNode; link?: boolean }) {
  const { t } = useTranslation()
  return (
    <li className="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-lg border px-3 py-2">
      <div className="min-w-0 flex-1">
        {link ? (
          <Link to={`/admin/sync/processes/${id}`} className="block truncate text-sm font-medium text-link hover:underline">
            {name ?? `#${id}`}
          </Link>
        ) : (
          <span className="block truncate text-sm font-medium">{name ?? `#${id}`}</span>
        )}
        {upstream && (
          <span className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
            <RunStatusBadge status={upstream.lastStatus} />
            {upstream.lastRunAt && fmtRelative(upstream.lastRunAt)}
          </span>
        )}
      </div>
      <span className="text-xs whitespace-nowrap text-muted-foreground tabular" title={t('sync.dep.lookbackTitle')}>
        {t('sync.dep.lookbackShort', { n: hours })}
      </span>
      {actions}
    </li>
  )
}

function AddForm({ candidates, onAdd, onCancel, loading }: { candidates: SyncProcess[]; onAdd: (p: SyncProcess, hours: number) => void; onCancel: () => void; loading?: boolean }) {
  const { t } = useTranslation()
  const [picked, setPicked] = React.useState('')
  const [hours, setHours] = React.useState(String(DEFAULT_LOOKBACK))
  const h = clampHours(hours)
  const proc = candidates.find((p) => String(p.id) === picked)
  return (
    // Enter trong ô số giờ không được submit form tiến trình bao ngoài
    <div className="grid gap-3 rounded-xl border bg-muted/40 p-3" onKeyDown={(e) => e.key === 'Enter' && e.target instanceof HTMLInputElement && e.preventDefault()}>
      {candidates.length === 0 ? (
        <p className="text-[13px] text-muted-foreground">{t('sync.dep.noCandidates')}</p>
      ) : (
        <Select value={picked} onValueChange={setPicked} placeholder={t('sync.dep.pickUpstream')} aria-label={t('sync.dep.pickUpstream')} options={candidates.map((p) => ({ value: String(p.id), label: p.name }))} />
      )}
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <label htmlFor="sync-dep-hours" className="text-muted-foreground">
          {t('sync.dep.lookbackLabel')}
        </label>
        <Input id="sync-dep-hours" type="number" min={1} max={720} value={hours} onChange={(e) => setHours(e.target.value)} className="w-24 tabular" aria-invalid={Number.isNaN(h) || undefined} />
        <span className="text-muted-foreground">{t('sync.dep.hoursUnit')}</span>
      </div>
      <p className="text-xs text-muted-foreground">{t('sync.dep.lookbackHint')}</p>
      <div className="flex justify-end gap-2">
        <Button type="button" size="sm" variant="outline" onClick={onCancel} disabled={loading}>
          {t('common.cancel')}
        </Button>
        <Button type="button" size="sm" disabled={!proc || Number.isNaN(h)} loading={loading} onClick={() => proc && onAdd(proc, h)}>
          <Plus />
          {t('sync.dep.add')}
        </Button>
      </div>
    </div>
  )
}

function UpstreamHeader({ onAdd, adding, disabled }: { onAdd: () => void; adding: boolean; disabled?: boolean }) {
  const { t } = useTranslation()
  return (
    <div className="flex items-center justify-between gap-2">
      <h4 className="flex items-center gap-2 text-sm font-semibold">
        <ArrowUpFromLine className="size-4 text-muted-foreground" />
        {t('sync.dep.upstream')}
      </h4>
      {!adding && !disabled && (
        <Button type="button" size="sm" variant="ghost" onClick={onAdd}>
          <Plus />
          {t('sync.dep.add')}
        </Button>
      )}
    </div>
  )
}

// ───── live: gọi API ngay ─────
function LiveUpstream({ processId, deps, byId, candidates, readOnly }: { processId: number; deps: SyncDependency[]; byId: Map<number, SyncProcess>; candidates: SyncProcess[]; readOnly?: boolean }) {
  const { t } = useTranslation()
  const { add, update, remove } = useSyncDependencyMutations(processId)
  const [adding, setAdding] = React.useState(false)
  const [editing, setEditing] = React.useState<{ id: number; hours: string } | null>(null)
  const [toRemove, setToRemove] = React.useState<SyncDependency | null>(null)
  const [removeOpen, setRemoveOpen] = React.useState(false)
  const free = candidates.filter((p) => p.id !== processId && !deps.some((d) => d.dependsOnId === p.id))

  return (
    <section className="grid content-start gap-2">
      <UpstreamHeader onAdd={() => setAdding(true)} adding={adding} disabled={readOnly} />
      {adding && (
        <AddForm
          candidates={free}
          loading={add.isPending}
          onCancel={() => setAdding(false)}
          onAdd={(p, hours) =>
            add.mutate(
              { dependsOnId: p.id, lookbackHours: hours },
              {
                onSuccess: () => {
                  notifyOk(t('notify.action.depAdd'), p.name)
                  setAdding(false)
                },
                onError: (e) => notifyFail(t('notify.action.depAdd'), e),
              },
            )
          }
        />
      )}
      {deps.length === 0 ? (
        <p className="text-[13px] text-muted-foreground">{t('sync.dep.noUpstream')}</p>
      ) : (
        <ul className="grid gap-1.5">
          {deps.map((d) =>
            editing?.id === d.id ? (
              <li key={d.id} className="flex flex-wrap items-center gap-2 rounded-lg border border-brand-500 px-3 py-2">
                <span className="min-w-0 flex-1 truncate text-sm font-medium">{d.dependsOnName}</span>
                <Input
                  type="number"
                  min={1}
                  max={720}
                  autoFocus
                  value={editing.hours}
                  onChange={(e) => setEditing({ id: d.id, hours: e.target.value })}
                  onKeyDown={(e) => e.key === 'Enter' && e.preventDefault()}
                  className="h-8 w-20 tabular"
                  aria-label={t('sync.dep.lookbackLabel')}
                />
                <span className="text-xs text-muted-foreground">{t('sync.dep.hoursUnit')}</span>
                <Button
                  type="button"
                  size="icon-sm"
                  variant="ghost"
                  aria-label={t('common.save')}
                  title={t('common.save')}
                  disabled={Number.isNaN(clampHours(editing.hours))}
                  loading={update.isPending}
                  onClick={() =>
                    update.mutate(
                      { depId: d.id, dependsOnId: d.dependsOnId, lookbackHours: clampHours(editing.hours) },
                      {
                        onSuccess: () => {
                          notifyOk(t('notify.action.depUpdate'), d.dependsOnName)
                          setEditing(null)
                        },
                        onError: (e) => notifyFail(t('notify.action.depUpdate'), e),
                      },
                    )
                  }
                >
                  <Check />
                </Button>
                <Button type="button" size="icon-sm" variant="ghost" aria-label={t('common.cancel')} title={t('common.cancel')} onClick={() => setEditing(null)}>
                  <X />
                </Button>
              </li>
            ) : (
              <DepRow
                key={d.id}
                id={d.dependsOnId}
                name={d.dependsOnName}
                hours={d.lookbackHours}
                upstream={byId.get(d.dependsOnId)}
                actions={
                  !readOnly && (
                    <span className="flex gap-0.5">
                      <Button type="button" size="icon-sm" variant="ghost" aria-label={t('sync.dep.editLookback')} title={t('sync.dep.editLookback')} onClick={() => setEditing({ id: d.id, hours: String(d.lookbackHours) })}>
                        <Pencil />
                      </Button>
                      <Button
                        type="button"
                        size="icon-sm"
                        variant="ghost"
                        className="text-muted-foreground hover:text-danger"
                        aria-label={t('sync.dep.remove')}
                        title={t('sync.dep.remove')}
                        onClick={() => {
                          setToRemove(d)
                          setRemoveOpen(true)
                        }}
                      >
                        <Trash2 />
                      </Button>
                    </span>
                  )
                }
              />
            ),
          )}
        </ul>
      )}
      <ConfirmDialog
        open={removeOpen}
        onOpenChange={setRemoveOpen}
        destructive
        title={t('sync.dep.removeTitle')}
        description={t('sync.dep.removeDesc', { name: toRemove?.dependsOnName ?? '' })}
        confirmLabel={t('sync.dep.remove')}
        loading={remove.isPending}
        onConfirm={() =>
          toRemove &&
          remove.mutate(toRemove.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.depRemove'), toRemove.dependsOnName)
              setRemoveOpen(false)
            },
            onError: (e) => {
              notifyFail(t('notify.action.depRemove'), e)
              setRemoveOpen(false)
            },
          })
        }
      />
    </section>
  )
}

// ───── local: chỉ state, gửi khi tạo ─────
function LocalUpstream({ value, onChange, candidates }: { value: LocalDependency[]; onChange: (v: LocalDependency[]) => void; candidates: SyncProcess[] }) {
  const { t } = useTranslation()
  const [adding, setAdding] = React.useState(false)
  const free = candidates.filter((p) => !value.some((d) => d.dependsOnId === p.id))
  const byId = new Map(candidates.map((p) => [p.id, p]))
  return (
    <section className="grid content-start gap-2">
      <UpstreamHeader onAdd={() => setAdding(true)} adding={adding} />
      {adding && (
        <AddForm
          candidates={free}
          onCancel={() => setAdding(false)}
          onAdd={(p, hours) => {
            onChange([...value, { dependsOnId: p.id, name: p.name, lookbackHours: hours }])
            setAdding(false)
          }}
        />
      )}
      {value.length === 0 ? (
        <p className="text-[13px] text-muted-foreground">{t('sync.dep.noUpstreamLocal')}</p>
      ) : (
        <ul className="grid gap-1.5">
          {value.map((d) => (
            <DepRow
              key={d.dependsOnId}
              id={d.dependsOnId}
              name={d.name}
              hours={d.lookbackHours}
              upstream={byId.get(d.dependsOnId)}
              link={false}
              actions={
                <Button
                  type="button"
                  size="icon-sm"
                  variant="ghost"
                  className="text-muted-foreground hover:text-danger"
                  aria-label={t('sync.dep.remove')}
                  title={t('sync.dep.remove')}
                  onClick={() => onChange(value.filter((x) => x.dependsOnId !== d.dependsOnId))}
                >
                  <X />
                </Button>
              }
            />
          ))}
        </ul>
      )}
      <p className="text-xs text-muted-foreground">{t('sync.dep.localNote')}</p>
    </section>
  )
}
