import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { Archive, ArchiveRestore, CheckCircle2, CircleDashed, Database, PlugZap, Trash2, XCircle } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { SyncDatabase, SyncDatabaseInput, SyncSourceType } from '@/api/types'
import { SYNC_SOURCE_TYPES } from '@/api/types'
import { useSaveSyncDatabase, useSyncDatabases, useTestSyncDatabase } from '@/features/sync/api'
import { ArchivedBadge } from '@/features/sync/components'
import { URL_PREFIXES, URL_TEMPLATE, urlMatchesType } from '@/features/sync/meta'
import { Field } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogDescription, DialogTitle, SheetContent } from '@/components/ui/dialog'
import { Input, Textarea } from '@/components/ui/input'
import { Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { fmtDateTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'

interface Form {
  name: string
  sourceType: SyncSourceType
  connectionUrl: string
  username: string
  password: string
  clearPassword: boolean
  description: string
  enabled: boolean
}
const formFrom = (d: SyncDatabase | null): Form => ({
  name: d?.name ?? '',
  sourceType: d?.sourceType ?? 'ORACLE',
  connectionUrl: d?.connectionUrl ?? '',
  username: d?.username ?? '',
  password: '',
  clearPassword: false,
  description: d?.description ?? '',
  enabled: d?.enabled ?? true,
})

/**
 * Drawer thêm / sửa CSDL nguồn. `target` = 'new' khi tạo mới; nội dung chỉ mount khi có target, `seq` đổi mỗi lần mở
 * để form khởi tạo lại (như SenderSheet).
 */
export function SyncDatabaseSheet({
  open,
  onOpenChange,
  target,
  seq,
  onCreated,
  onArchive,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  target: SyncDatabase | 'new' | null
  seq: number
  onCreated: (d: SyncDatabase) => void
  onArchive: (d: SyncDatabase) => void
}) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <SheetContent className="max-w-xl">
        {target && (
          <Editor
            key={`${seq}-${target === 'new' ? 'new' : target.id}`}
            initial={target === 'new' ? null : target}
            onClose={() => onOpenChange(false)}
            onCreated={onCreated}
            onArchive={onArchive}
          />
        )}
      </SheetContent>
    </Dialog>
  )
}

function Editor({ initial, onClose, onCreated, onArchive }: { initial: SyncDatabase | null; onClose: () => void; onCreated: (d: SyncDatabase) => void; onArchive: (d: SyncDatabase) => void }) {
  const { t } = useTranslation()
  const creating = initial == null
  // Bản mới nhất từ danh sách (kết quả kiểm tra, số tiến trình dùng…) — form vẫn giữ bản đang sửa
  const all = useSyncDatabases(true)
  const live = (initial && all.data?.find((d) => d.id === initial.id)) || initial
  const save = useSaveSyncDatabase()
  const test = useTestSyncDatabase()
  const [base, setBase] = React.useState<Form>(() => formFrom(initial))
  const [form, setForm] = React.useState<Form>(base)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const dirty = JSON.stringify(form) !== JSON.stringify(base)
  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }))
  const err = (f: string) => errors[f] ?? null
  const urlMismatch = form.connectionUrl.trim() !== '' && !urlMatchesType(form.sourceType, form.connectionUrl)
  const archived = !!live?.archived

  const submit = () => {
    const errs: Record<string, string> = {}
    if (!form.name.trim()) errs.name = t('sync.form.required')
    if (!form.connectionUrl.trim()) errs.connectionUrl = t('sync.form.required')
    else if (urlMismatch) errs.connectionUrl = t('sync.db.urlMismatch', { prefix: URL_PREFIXES[form.sourceType].join(' · ') })
    setErrors(errs)
    if (Object.keys(errs).length) return
    const body: SyncDatabaseInput = {
      name: form.name.trim(),
      sourceType: form.sourceType,
      connectionUrl: form.connectionUrl.trim(),
      username: form.username.trim() || null,
      password: form.password || null,
      clearPassword: form.clearPassword || undefined,
      description: form.description.trim() || null,
      enabled: form.enabled,
    }
    save.mutate(
      { id: initial?.id, body },
      {
        onSuccess: (d) => {
          notifyOk(creating ? t('notify.action.syncDbCreate') : t('notify.action.syncDbUpdate'), d.name)
          setErrors({})
          if (creating) {
            onCreated(d)
            return
          }
          const next = formFrom(d)
          setBase(next)
          setForm(next)
        },
        onError: (e) => {
          if (e instanceof ApiError && e.errors.length) setErrors(Object.fromEntries(e.errors.map((x) => [x.field, x.message])))
          else if (e instanceof ApiError && e.statusCode === 'SYNC_NAME_DUPLICATE') setErrors({ name: e.message })
          notifyFail(creating ? t('notify.action.syncDbCreate') : t('notify.action.syncDbUpdate'), e)
        },
      },
    )
  }

  const runTest = () =>
    live &&
    test.mutate(live.id, {
      onSuccess: (r) => (r.ok ? toast.success(t('sync.db.testOk'), { description: r.message ?? undefined }) : toast.error(t('sync.db.testFailed'), { description: r.message ?? undefined })),
      onError: (e) => notifyFail(t('notify.action.testConnection'), e),
    })

  return (
    <form
      className="flex h-full min-h-0 flex-col"
      onSubmit={(e) => {
        e.preventDefault()
        submit()
      }}
      noValidate
    >
      <header className="flex items-center gap-3 border-b px-6 py-5 pr-14">
        <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-accent text-accent-foreground">
          <Database className="size-5" />
        </span>
        <div className="min-w-0 flex-1">
          <DialogTitle className="truncate">{creating ? t('sync.db.newTitle') : live?.name}</DialogTitle>
          <DialogDescription className="truncate">{creating ? t('sync.db.newDesc') : t(`sync.sourceType.${live?.sourceType ?? 'ORACLE'}`)}</DialogDescription>
        </div>
        {!creating && live && (archived ? <ArchivedBadge /> : <Badge variant={live.enabled ? 'success' : 'neutral'}>{t(live.enabled ? 'sync.on' : 'sync.off')}</Badge>)}
      </header>

      <div className="grid min-h-0 flex-1 content-start gap-5 overflow-y-auto px-6 py-5 scrollbar-thin">
        {archived && (
          <p className="flex items-start gap-2 rounded-xl border border-warning/30 bg-warning-soft p-3 text-sm text-warning">
            <Archive className="mt-0.5 size-4 shrink-0" />
            {t('sync.db.archivedBanner')}
          </p>
        )}
        <div className="grid items-start gap-4 sm:grid-cols-[1fr_11rem]">
          <Field label={t('sync.db.name')} required error={err('name')} htmlFor="db-name">
            <Input id="db-name" value={form.name} onChange={(e) => set({ name: e.target.value })} maxLength={255} placeholder="OCS Unitel" autoFocus={creating} />
          </Field>
          <Field label={t('sync.db.sourceType')} error={err('sourceType')}>
            <Select
              aria-label={t('sync.db.sourceType')}
              value={form.sourceType}
              onValueChange={(v) => set({ sourceType: v as SyncSourceType })}
              options={SYNC_SOURCE_TYPES.map((s) => ({ value: s, label: t(`sync.sourceType.${s}`) }))}
            />
          </Field>
        </div>
        <Field
          label={t('sync.db.url')}
          required
          htmlFor="db-url"
          error={err('connectionUrl') ?? (urlMismatch ? t('sync.db.urlMismatch', { prefix: URL_PREFIXES[form.sourceType].join(' · ') }) : null)}
          hint={
            <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
              {t('sync.db.urlTemplate')} <code className="font-mono">{URL_TEMPLATE[form.sourceType]}</code>
              <button type="button" className="cursor-pointer font-medium text-link hover:underline" onClick={() => set({ connectionUrl: URL_TEMPLATE[form.sourceType] })}>
                {t('sync.db.useTemplate')}
              </button>
            </span>
          }
        >
          <Input
            id="db-url"
            value={form.connectionUrl}
            onChange={(e) => set({ connectionUrl: e.target.value })}
            maxLength={2000}
            spellCheck={false}
            placeholder={URL_TEMPLATE[form.sourceType]}
            className="font-mono text-[13px]"
            aria-invalid={urlMismatch || !!err('connectionUrl') || undefined}
          />
        </Field>
        {form.sourceType === 'MYSQL' && <p className="-mt-3 text-xs text-muted-foreground">{t('sync.db.mysqlNote')}</p>}
        {form.sourceType === 'HIVE' && <p className="-mt-3 text-xs text-muted-foreground">{t('sync.db.hiveNote')}</p>}
        <div className="grid items-start gap-4 sm:grid-cols-2">
          <Field label={t('sync.db.username')} error={err('username')} htmlFor="db-user">
            <Input id="db-user" value={form.username} onChange={(e) => set({ username: e.target.value })} maxLength={255} autoComplete="off" spellCheck={false} className="font-mono" />
          </Field>
          <Field label={t('sync.db.password')} error={err('password')} htmlFor="db-pw">
            <Input
              id="db-pw"
              type="password"
              autoComplete="new-password"
              value={form.password}
              disabled={form.clearPassword}
              placeholder={live?.hasPassword && !form.clearPassword ? t('sync.db.passwordSaved') : undefined}
              onChange={(e) => set({ password: e.target.value })}
            />
            {live?.hasPassword && (
              <span className="text-xs">
                {form.clearPassword ? (
                  <>
                    <span className="text-warning">{t('sync.db.passwordWillClear')}</span>{' '}
                    <button type="button" className="cursor-pointer font-medium text-link hover:underline" onClick={() => set({ clearPassword: false })}>
                      {t('sync.db.undo')}
                    </button>
                  </>
                ) : (
                  <button type="button" className="cursor-pointer font-medium text-danger hover:underline" onClick={() => set({ clearPassword: true, password: '' })}>
                    {t('sync.db.clearPassword')}
                  </button>
                )}
              </span>
            )}
          </Field>
        </div>
        <Field label={t('sync.db.description')} error={err('description')} htmlFor="db-desc">
          <Textarea id="db-desc" rows={2} value={form.description} onChange={(e) => set({ description: e.target.value })} maxLength={1000} placeholder={t('sync.db.descriptionPh')} />
        </Field>
        <label className="flex items-start gap-3 rounded-xl border p-4">
          <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
          <span className="grid gap-1">
            <span className="text-sm font-medium">{t('sync.db.enabledLabel')}</span>
            <span className="text-xs text-muted-foreground">{t('sync.db.enabledHint')}</span>
          </span>
        </label>

        {/* Kiểm tra kết nối — dùng cấu hình đã lưu */}
        <section className="grid gap-3 rounded-xl border p-4">
          <div className="flex flex-wrap items-center gap-3">
            <div className="min-w-0 flex-1">
              <h4 className="text-sm font-semibold">{t('sync.db.lastTest')}</h4>
              {live?.lastTestAt ? (
                <p className={cn('mt-1 flex items-start gap-1.5 text-sm', live.lastTestStatus === 'OK' ? 'text-success' : 'text-danger')}>
                  {live.lastTestStatus === 'OK' ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" /> : <XCircle className="mt-0.5 size-4 shrink-0" />}
                  <span className="min-w-0 break-words">
                    {live.lastTestMessage ?? t(live.lastTestStatus === 'OK' ? 'sync.db.testOk' : 'sync.db.testFailed')}
                    <span className="block text-xs text-muted-foreground tabular">{fmtDateTime(live.lastTestAt)}</span>
                  </span>
                </p>
              ) : (
                <p className="mt-1 flex items-center gap-1.5 text-sm text-muted-foreground">
                  <CircleDashed className="size-4" />
                  {t('sync.db.neverTested')}
                </p>
              )}
            </div>
            <Button type="button" variant="outline" size="sm" onClick={runTest} disabled={creating || dirty} loading={test.isPending}>
              <PlugZap />
              {t('sync.db.test')}
            </Button>
          </div>
          {(creating || dirty) && <p className="text-xs text-muted-foreground">{creating ? t('sync.db.testCreateFirst') : t('sync.db.testSaveFirst')}</p>}
        </section>

        {live && (
          <dl className="grid grid-cols-[9rem_1fr] gap-x-4 gap-y-2.5 rounded-xl bg-muted/50 p-4 text-sm">
            <dt className="text-muted-foreground">{t('sync.db.usedBy')}</dt>
            <dd>{t('sync.db.usedByValue', { active: live.activeUsedByProcesses, total: live.usedByProcesses })}</dd>
            <dt className="text-muted-foreground">{t('common.createdAt')}</dt>
            <dd className="tabular">
              {fmtDateTime(live.createdAt)}
              {live.createdBy && <span className="text-muted-foreground"> · {live.createdBy}</span>}
            </dd>
            <dt className="text-muted-foreground">{t('common.updatedAt')}</dt>
            <dd className="tabular">
              {live.updatedAt ? fmtDateTime(live.updatedAt) : '—'}
              {live.updatedBy && <span className="text-muted-foreground"> · {live.updatedBy}</span>}
            </dd>
            {live.archived && (
              <>
                <dt className="text-muted-foreground">{t('sync.archived')}</dt>
                <dd className="tabular">
                  {fmtDateTime(live.archivedAt)}
                  {live.archivedBy && <span className="text-muted-foreground"> · {live.archivedBy}</span>}
                </dd>
              </>
            )}
          </dl>
        )}
      </div>

      <footer className="flex flex-wrap items-center gap-2 border-t px-6 py-4">
        {!creating && live && (
          <Button type="button" variant="ghost" className={archived ? undefined : 'text-danger hover:bg-danger-soft hover:text-danger'} onClick={() => onArchive(live)}>
            {archived ? <ArchiveRestore /> : <Trash2 />}
            {archived ? t('sync.unarchive') : t('sync.archive')}
          </Button>
        )}
        {!creating && dirty && <span className="text-xs text-muted-foreground">{t('sync.form.unsaved')}</span>}
        <div className="ml-auto flex gap-2">
          <Button type="button" variant="outline" onClick={onClose} disabled={save.isPending}>
            {t('common.cancel')}
          </Button>
          <Button type="submit" loading={save.isPending} disabled={archived || (!creating && !dirty)}>
            {creating ? t('sync.db.add') : t('common.save')}
          </Button>
        </div>
      </footer>
    </form>
  )
}
