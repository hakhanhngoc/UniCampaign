import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Archive, CalendarDays, CalendarRange, Info, Layers, RefreshCcw, Workflow } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { SyncLoadStrategy, SyncProcessDetail, SyncProcessInput } from '@/api/types'
import { SYNC_LOAD_STRATEGIES } from '@/api/types'
import { useSaveSyncProcess, useSyncDatabases, useSyncProcess } from '@/features/sync/api'
import { CronField } from '@/features/sync/CronField'
import { DependencySection, type LocalDependency } from '@/features/sync/DependencySection'
import { SUBSCRIBER_SNAPSHOT_TABLE } from '@/features/sync/meta'
import { PageHeader } from '@/components/common/PageHeader'
import { Field } from '@/components/common/dialogs'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input, Textarea } from '@/components/ui/input'
import { RadioCard, RadioGroup, Skeleton, Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { notifyFail, notifyOk } from '@/lib/notify'

const STRATEGY_ICON: Record<SyncLoadStrategy, React.ComponentType<{ className?: string }>> = {
  TRUNCATE_LOAD: RefreshCcw,
  APPEND_SNAPSHOT: CalendarDays,
  APPEND_ALL: Layers,
  DAY_PARTITION: CalendarRange,
}

interface Form {
  name: string
  databaseId: string
  sqlCommand: string
  targetTable: string
  scheduleCron: string
  loadStrategy: SyncLoadStrategy
  enabled: boolean
}

function formFrom(p: SyncProcessDetail | null): Form {
  return {
    name: p?.name ?? '',
    databaseId: p ? String(p.databaseId) : '',
    sqlCommand: p?.sqlCommand ?? '',
    targetTable: p?.targetTable ?? '',
    scheduleCron: p ? (p.scheduleCron ?? '') : '0 0 2 * * ?',
    loadStrategy: p?.loadStrategy ?? 'TRUNCATE_LOAD',
    enabled: p?.enabled ?? true,
  }
}

export default function SyncProcessFormPage() {
  const { t } = useTranslation()
  const { id } = useParams()
  const editing = id != null
  const pid = Number(id)
  const q = useSyncProcess(editing && Number.isFinite(pid) ? pid : null)
  if (!editing) return <ProcessForm initial={null} />
  if (q.isLoading) return <Skeleton className="h-96 rounded-xl" />
  if (!q.data)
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
  // Mount sau khi có dữ liệu → state form khởi tạo đúng một lần (không đồng bộ bằng effect)
  return <ProcessForm key={q.data.id} initial={q.data} />
}

function ProcessForm({ initial }: { initial: SyncProcessDetail | null }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const creating = initial == null
  const databases = useSyncDatabases(false)
  const save = useSaveSyncProcess()
  const [form, setForm] = React.useState<Form>(() => formFrom(initial))
  const [deps, setDeps] = React.useState<LocalDependency[]>([])
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }))
  const err = (field: string) => errors[field] ?? null
  const back = creating ? '/admin/sync/processes' : `/admin/sync/processes/${initial.id}`

  const dbOptions = (databases.data ?? []).map((d) => ({
    value: String(d.id),
    label: `${d.name} · ${t(`sync.sourceType.${d.sourceType}`)}${d.enabled ? '' : ` (${t('sync.off').toLowerCase()})`}`,
  }))
  // CSDL đã lưu trữ không có trong danh sách nhưng tiến trình cũ vẫn giữ được (BE chỉ chặn khi gắn mới)
  if (initial && !dbOptions.some((o) => o.value === String(initial.databaseId))) {
    dbOptions.unshift({ value: String(initial.databaseId), label: `${initial.databaseName ?? `#${initial.databaseId}`} (${t('sync.archived').toLowerCase()})` })
  }

  const submit = () => {
    const errs: Record<string, string> = {}
    const required = t('sync.form.required')
    if (!form.name.trim()) errs.name = required
    if (!form.databaseId) errs.databaseId = required
    if (!form.sqlCommand.trim()) errs.sqlCommand = required
    if (!form.targetTable.trim()) errs.targetTable = required
    setErrors(errs)
    const action = creating ? t('notify.action.syncProcCreate') : t('notify.action.syncProcUpdate')
    if (Object.keys(errs).length) {
      notifyFail(action, t('sync.form.fixErrors'))
      return
    }
    const body: SyncProcessInput = {
      name: form.name.trim(),
      databaseId: Number(form.databaseId),
      sqlCommand: form.sqlCommand,
      targetTable: form.targetTable.trim(),
      scheduleCron: form.scheduleCron.trim() || null,
      loadStrategy: strategy,
      enabled: form.enabled,
      ...(creating ? { dependencies: deps.map((d) => ({ dependsOnId: d.dependsOnId, lookbackHours: d.lookbackHours })) } : {}),
    }
    save.mutate(
      { id: initial?.id, body },
      {
        onSuccess: (p) => {
          notifyOk(action, creating ? `${p.name} — ${t('sync.process.createdHint')}` : p.name)
          navigate(`/admin/sync/processes/${p.id}`)
        },
        onError: (e) => {
          if (e instanceof ApiError && e.errors.length) setErrors(Object.fromEntries(e.errors.map((x) => [x.field, x.message])))
          else if (e instanceof ApiError && e.statusCode === 'SYNC_NAME_DUPLICATE') setErrors({ name: e.message })
          else if (e instanceof ApiError && e.statusCode === 'SYNC_TARGET_INVALID') setErrors({ targetTable: e.message })
          notifyFail(action, e)
        },
      },
    )
  }

  // Bảng ảnh chụp thuê bao chỉ nạp bằng DAY_PARTITION; bảng khác không dùng được DAY_PARTITION (BE kiểm tra lại)
  const isSnapshot = form.targetTable.trim().toLowerCase() === SUBSCRIBER_SNAPSHOT_TABLE
  const strategy: SyncLoadStrategy = isSnapshot ? 'DAY_PARTITION' : form.loadStrategy === 'DAY_PARTITION' ? 'TRUNCATE_LOAD' : form.loadStrategy

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault()
        submit()
      }}
      noValidate
    >
      <PageHeader
        crumbs={[
          { label: t('nav.sync'), to: '/admin/sync/processes' },
          { label: t('sync.tabs.processes'), to: '/admin/sync/processes' },
          ...(initial ? [{ label: initial.name, to: back }] : []),
          { label: creating ? t('sync.process.newTitle') : t('common.edit') },
        ]}
        icon={<Workflow />}
        title={creating ? t('sync.process.newTitle') : t('sync.process.editTitle', { name: initial.name })}
        description={creating ? t('sync.process.newDesc') : undefined}
      />

      <div className="grid max-w-4xl gap-5">
        {initial?.archived && (
          <p className="flex items-start gap-2 rounded-xl border border-warning/30 bg-warning-soft p-4 text-sm text-warning">
            <Archive className="mt-0.5 size-4 shrink-0" />
            {t('sync.process.archivedEditBanner')}
          </p>
        )}

        <Card>
          <CardHeader>
            <CardTitle>{t('sync.form.general')}</CardTitle>
          </CardHeader>
          <CardContent className="grid items-start gap-4 sm:grid-cols-2">
            <Field label={t('sync.process.name')} required error={err('name')} htmlFor="sp-name">
              <Input id="sp-name" value={form.name} onChange={(e) => set({ name: e.target.value })} maxLength={255} placeholder={t('sync.process.namePh')} autoFocus={creating} />
            </Field>
            <Field
              label={t('sync.process.database')}
              required
              error={err('databaseId')}
              hint={
                !databases.isLoading && dbOptions.length === 0 ? (
                  <>
                    {t('sync.process.noDatabases')}{' '}
                    <Link to="/admin/sync/databases" className="text-link hover:underline">
                      {t('sync.process.manageDatabases')}
                    </Link>
                  </>
                ) : (
                  t('sync.process.databaseHint')
                )
              }
            >
              <Select value={form.databaseId} onValueChange={(v) => set({ databaseId: v })} placeholder={t('common.choose')} options={dbOptions} aria-label={t('sync.process.database')} />
            </Field>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('sync.process.sqlCommand')}</CardTitle>
              <CardDescription>{t('sync.process.sqlHint')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="grid gap-2">
            <Textarea
              value={form.sqlCommand}
              onChange={(e) => set({ sqlCommand: e.target.value })}
              rows={10}
              spellCheck={false}
              className="font-mono text-xs leading-relaxed"
              placeholder={'SELECT isdn,\n       act_status,\n       g_volume\nFROM all_report_stl_new'}
              aria-label={t('sync.process.sqlCommand')}
              aria-invalid={!!err('sqlCommand') || undefined}
            />
            {err('sqlCommand') && <p className="text-xs text-danger">{err('sqlCommand')}</p>}
            {!creating && <p className="text-xs text-muted-foreground">{t('sync.process.previewAfterSave')}</p>}
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>{t('sync.form.target')}</CardTitle>
          </CardHeader>
          <CardContent className="grid gap-5">
            <Field label={t('sync.process.targetTable')} required error={err('targetTable')} htmlFor="sp-target" hint={t('sync.process.targetHint')}>
              <div className="flex flex-wrap items-center gap-2">
                <Input
                  id="sp-target"
                  value={form.targetTable}
                  onChange={(e) => set({ targetTable: e.target.value })}
                  onBlur={() => set({ targetTable: form.targetTable.trim().toLowerCase() })}
                  maxLength={63}
                  spellCheck={false}
                  placeholder="stg_ocs_daily"
                  className="font-mono sm:max-w-80"
                />
                {!isSnapshot && (
                  <Button type="button" size="sm" variant="soft" onClick={() => set({ targetTable: SUBSCRIBER_SNAPSHOT_TABLE, loadStrategy: 'DAY_PARTITION' })}>
                    {t('sync.process.useSnapshotTable')}
                  </Button>
                )}
              </div>
            </Field>
            {isSnapshot && (
              <div className="grid gap-1.5 rounded-xl bg-info-soft p-4 text-sm text-info">
                <span className="flex items-start gap-2 font-medium">
                  <Info className="mt-0.5 size-4 shrink-0" />
                  {t('sync.process.snapshotTableNote')}
                </span>
                <code className="font-mono text-xs break-words text-foreground/80">SELECT * FROM all_report_stl_new WHERE day = 20260729</code>
                <Link to="/admin/subscriber-data" className="text-xs text-link hover:underline">
                  {t('sync.process.snapshotDaysLink')}
                </Link>
              </div>
            )}
            <Field label={t('sync.process.strategy')}>
              {isSnapshot ? (
                <RadioGroup value="DAY_PARTITION" onValueChange={() => {}} className="grid gap-3">
                  <RadioCard value="DAY_PARTITION" className="p-3" icon={React.createElement(STRATEGY_ICON.DAY_PARTITION, { className: 'size-5' })} title={t('sync.strategy.DAY_PARTITION')} description={t('sync.strategy.DAY_PARTITION_desc')} />
                </RadioGroup>
              ) : (
                <RadioGroup value={strategy} onValueChange={(v) => set({ loadStrategy: v as SyncLoadStrategy })} className="grid gap-3 md:grid-cols-3">
                  {SYNC_LOAD_STRATEGIES.map((s) => (
                    <RadioCard key={s} value={s} className="p-3" icon={React.createElement(STRATEGY_ICON[s], { className: 'size-5' })} title={t(`sync.strategy.${s}`)} description={t(`sync.strategy.${s}_desc`)} />
                  ))}
                </RadioGroup>
              )}
            </Field>
            {strategy === 'APPEND_SNAPSHOT' && <p className="-mt-2 text-xs text-warning">{t('sync.process.snapshotNeedsColumn')}</p>}
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('sync.process.schedule')}</CardTitle>
              <CardDescription>{t('sync.cron.help')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="grid gap-5">
            <CronField value={form.scheduleCron} onChange={(v) => set({ scheduleCron: v })} error={err('scheduleCron')} />
            <label className="flex items-start gap-3 rounded-xl border p-4">
              <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
              <span className="grid gap-1">
                <span className="text-sm font-medium">{t('sync.process.enabledLabel')}</span>
                <span className="text-xs text-muted-foreground">{t('sync.process.enabledHint')}</span>
              </span>
            </label>
          </CardContent>
        </Card>

        {creating ? (
          <DependencySection mode="local" value={deps} onChange={setDeps} />
        ) : (
          <div className="grid gap-2">
            <p className="flex items-start gap-2 text-xs text-muted-foreground">
              <Info className="mt-0.5 size-3.5 shrink-0" />
              {t('sync.dep.liveNote')}
            </p>
            <DependencySection mode="live" processId={initial.id} dependencies={initial.dependencies} dependents={initial.dependents} readOnly={initial.archived} />
          </div>
        )}

        <div className="sticky bottom-0 z-10 -mx-1 flex flex-wrap items-center justify-end gap-2 border-t bg-background/90 px-1 py-4 backdrop-blur">
          <Button type="button" variant="outline" onClick={() => navigate(back)} disabled={save.isPending}>
            {t('common.cancel')}
          </Button>
          <Button type="submit" loading={save.isPending} disabled={initial?.archived}>
            {creating ? t('sync.process.add') : t('common.saveChanges')}
          </Button>
        </div>
      </div>
    </form>
  )
}
