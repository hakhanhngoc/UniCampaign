import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { AlertTriangle, ArrowRight, ListTree, Plus, Power, Settings2, Trash2 } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { UssdPushType, UssdScriptDetail, UssdStateInput, UssdStateType, UssdWebservice } from '@/api/types'
import { USSD_PUSH_TYPES } from '@/api/types'
import { useCreateUssdScript, useSetUssdScriptStatus, useUpdateUssdScript, useUssdGateway, useUssdScript, useUssdWebservices } from '@/features/ussd/api'
import { UssdPhoneMock } from '@/features/ussd/components'
import {
  USSD_CONTENT_MAX,
  USSD_NAME_MAX,
  emptyForm,
  formFrom,
  hasNext,
  needsContent,
  nextTempId,
  removeState,
  stateLabel,
  toInput,
  validateScript,
  type ScriptForm,
} from '@/features/ussd/editor'
import { PageHeader } from '@/components/common/PageHeader'
import { ConfirmDialog, Field } from '@/components/common/dialogs'
import { EmptyState } from '@/components/common/EmptyState'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input, Textarea } from '@/components/ui/input'
import { Skeleton, Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { notifyFail, notifyOk } from '@/lib/notify'
import { cn } from '@/lib/utils'

const STATE_TYPES: UssdStateType[] = [0, 2, 3, 1]
const LIST = '/admin/ussd-scripts'

/**
 * Thêm (/admin/ussd-scripts/new, ?from=<id> = nhân bản) hoặc sửa toàn bộ (/admin/ussd-scripts/:id/edit) một kịch bản
 * USSD qua API 03 / 04. USSD chỉ cho sửa kịch bản đang tắt.
 */
export default function UssdScriptEditorPage() {
  const { t } = useTranslation()
  const params = useParams()
  const [search] = useSearchParams()
  const editId = params.id ? Number(params.id) : null
  const fromId = editId == null && search.get('from') ? Number(search.get('from')) : null
  const sourceId = editId ?? fromId
  const gateway = useUssdGateway()
  const configured = gateway.data?.configured ?? false
  const source = useUssdScript(configured ? sourceId : null)
  const title = editId != null ? t('ussd.editor.editTitle', { id: editId }) : fromId != null ? t('ussd.editor.cloneTitle') : t('ussd.editor.newTitle')

  let body: React.ReactNode
  if (gateway.isLoading || (sourceId != null && configured && source.isLoading)) {
    body = <Skeleton className="h-96" />
  } else if (!configured) {
    body = (
      <Card>
        <EmptyState
          icon={<Settings2 />}
          title={t('ussd.scripts.notConfigured')}
          description={t('ussd.scripts.notConfiguredDesc')}
          action={
            <Button asChild>
              <Link to="/admin/sending?tab=ussd">{t('ussd.scripts.goConfigure')}</Link>
            </Button>
          }
        />
      </Card>
    )
  } else if (sourceId != null && source.isError) {
    body = (
      <Card>
        <EmptyState icon={<ListTree />} title={t('ussd.editor.loadFailed')} description={errorMessage(source.error)} />
      </Card>
    )
  } else if (source.data && source.data.states.length === 0) {
    // tài khoản chỉ có CAMPAIGN_RUN: API 02 trả bản xem trước, không có bước để sửa
    body = (
      <Card>
        <EmptyState icon={<ListTree />} title={t('ussd.editor.noAdmin')} description={t('ussd.editor.noAdminDesc')} />
      </Card>
    )
  } else if (editId != null && source.data?.status === 1) {
    body = <MustDisable s={source.data} />
  } else {
    const initial = source.data ? formFrom(source.data, fromId != null ? { suffix: t('ussd.editor.copySuffix') } : undefined) : emptyForm()
    body = <Editor key={`${sourceId ?? 'new'}-${source.dataUpdatedAt}`} initial={initial} editId={editId} />
  }

  return (
    <>
      <PageHeader icon={<ListTree />} title={title} crumbs={[{ label: t('nav.adminUssdScripts'), to: LIST }, { label: title }]} description={t('ussd.editor.desc')} />
      {body}
    </>
  )
}

/** Kịch bản đang bật: phải tắt trước khi sửa (tắt bỏ mọi thuê bao đang chờ gửi). */
function MustDisable({ s }: { s: UssdScriptDetail }) {
  const { t } = useTranslation()
  const [confirm, setConfirm] = React.useState(false)
  const setStatus = useSetUssdScriptStatus()
  const action = t('notify.action.ussdScriptDisable')
  return (
    <Card>
      <EmptyState
        icon={<Power />}
        title={t('ussd.editor.mustDisable', { name: s.name })}
        description={t('ussd.editor.mustDisableDesc')}
        action={
          <Button variant="destructive" onClick={() => setConfirm(true)}>
            <Power /> {t('ussd.scripts.disable')}
          </Button>
        }
      />
      <ConfirmDialog
        open={confirm}
        onOpenChange={setConfirm}
        destructive
        title={t('ussd.scripts.disableTitle', { name: s.name })}
        description={t('ussd.scripts.disableDesc')}
        confirmLabel={t('ussd.scripts.disable')}
        loading={setStatus.isPending}
        onConfirm={() =>
          setStatus.mutate(
            { id: s.programId, status: 0 },
            {
              onSuccess: (r) => {
                notifyOk(action, t('ussd.scripts.skipped', { count: r.skippedCount }))
                setConfirm(false)
              },
              onError: (e) => notifyFail(action, e),
            },
          )
        }
      />
    </Card>
  )
}

function Editor({ initial, editId }: { initial: ScriptForm; editId: number | null }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [f, setF] = React.useState<ScriptForm>(initial)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [serverErrors, setServerErrors] = React.useState<{ field: string; message: string }[]>([])
  const [selected, setSelected] = React.useState<number | null>(() => initial.states.find((s) => s.type === 0)?.stateId ?? null)
  const webservices = useUssdWebservices()
  const create = useCreateUssdScript()
  const update = useUpdateUssdScript()
  const saving = create.isPending || update.isPending
  const action = editId != null ? t('notify.action.ussdScriptUpdate') : t('notify.action.ussdScriptCreate')
  const err = (path: string) => errors[path] ?? null

  const patch = (p: Partial<ScriptForm>) => setF((x) => ({ ...x, ...p }))
  const patchState = (i: number, p: Partial<UssdStateInput>) => setF((x) => ({ ...x, states: x.states.map((s, k) => (k === i ? { ...s, ...p } : s)) }))

  const stepFallback = t('ussd.editor.unnamedStep')
  const stateOptions = f.states.map((s, i) => ({ value: String(s.stateId), label: `${i + 1}. ${stateLabel(s, stepFallback)}` }))
  const preview = f.states.find((s) => s.stateId === selected) ?? f.states.find((s) => s.type === 0)

  const save = () => {
    const e = validateScript(f, t)
    setErrors(e)
    setServerErrors([])
    if (Object.keys(e).length) {
      notifyFail(action, t('ussd.editor.fixErrors'))
      return
    }
    const body = toInput(f)
    const onError = (e: unknown) => {
      if (e instanceof ApiError && e.errors.length) {
        setServerErrors(e.errors)
        setErrors(Object.fromEntries(e.errors.map((x) => [x.field, x.message])))
      }
      notifyFail(action, e)
    }
    const onSuccess = (r: { programId: number }) => {
      notifyOk(action, `${body.name} (#${r.programId})`)
      navigate(LIST)
    }
    if (editId != null) update.mutate({ id: editId, body }, { onSuccess, onError })
    else create.mutate(body, { onSuccess, onError })
  }

  return (
    <form
      className="grid gap-5"
      onSubmit={(e) => {
        e.preventDefault()
        save()
      }}
    >
      {serverErrors.length > 0 && (
        <div role="alert" className="rounded-xl border border-danger/30 bg-danger-soft p-4 text-sm text-danger" data-testid="ussd-server-errors">
          <p className="mb-1.5 flex items-center gap-2 font-semibold">
            <AlertTriangle className="size-4" /> {t('ussd.editor.serverErrors')}
          </p>
          <ul className="list-disc space-y-0.5 pl-6 [overflow-wrap:anywhere]">
            {serverErrors.map((x, i) => (
              <li key={i}>
                {x.field && <span className="font-mono">{x.field}: </span>}
                {x.message}
              </li>
            ))}
          </ul>
        </div>
      )}

      <Card>
        <CardHeader>
          <CardTitle>{t('ussd.editor.general')}</CardTitle>
        </CardHeader>
        <CardContent className="grid items-start gap-4 sm:grid-cols-[2fr_1fr_1fr]">
          <Field label={t('ussd.script.name')} required htmlFor="ussd-name" error={err('name')}>
            <Input id="ussd-name" value={f.name} maxLength={USSD_NAME_MAX} onChange={(e) => patch({ name: e.target.value })} aria-invalid={!!err('name')} />
          </Field>
          <Field label={t('ussd.script.type')} required error={err('pushType')} hint={t(`ussd.editor.pushTypeHint.${f.pushType}`)}>
            <Select
              value={String(f.pushType)}
              onValueChange={(v) => patch({ pushType: Number(v) as UssdPushType })}
              options={USSD_PUSH_TYPES.map((n) => ({ value: String(n), label: t(`ussd.pushType.${n}`) }))}
            />
          </Field>
          <Field label={t('ussd.editor.statusAfterSave')} required error={err('status')}>
            <Select value={String(f.status)} onValueChange={(v) => patch({ status: Number(v) as 0 | 1 })} options={[0, 1].map((n) => ({ value: String(n), label: t(`ussd.status.${n}`) }))} />
          </Field>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <div>
            <CardTitle>{t('ussd.script.windows')}</CardTitle>
            <CardDescription>{t('ussd.editor.windowsHint')}</CardDescription>
          </div>
        </CardHeader>
        <CardContent className="grid gap-3">
          {err('windows') && <p className="text-xs text-danger">{err('windows')}</p>}
          {f.windows.map((w, i) => (
            <div key={i} className="grid gap-1" data-testid="ussd-window-row">
              <div className="flex flex-wrap items-center gap-2">
                <Input type="time" step={60} className="w-32" value={w.from} aria-label={t('common.from')} aria-invalid={!!err(`windows[${i}].from`)} onChange={(e) => patch({ windows: f.windows.map((x, k) => (k === i ? { ...x, from: e.target.value } : x)) })} />
                <span className="text-muted-foreground">–</span>
                <Input type="time" step={60} className="w-32" value={w.to} aria-label={t('common.to')} aria-invalid={!!err(`windows[${i}].to`)} onChange={(e) => patch({ windows: f.windows.map((x, k) => (k === i ? { ...x, to: e.target.value } : x)) })} />
                <label className="ml-2 flex items-center gap-2 text-sm">
                  <Switch checked={w.status === 1} onCheckedChange={(c) => patch({ windows: f.windows.map((x, k) => (k === i ? { ...x, status: c ? 1 : 0 } : x)) })} />
                  {t(`ussd.status.${w.status}`)}
                </label>
                <Button type="button" variant="ghost" size="icon-sm" className="ml-auto" aria-label={t('common.delete')} onClick={() => patch({ windows: f.windows.filter((_, k) => k !== i) })}>
                  <Trash2 />
                </Button>
              </div>
              {(err(`windows[${i}]`) || err(`windows[${i}].from`) || err(`windows[${i}].to`)) && (
                <p className="text-xs text-danger">{err(`windows[${i}]`) ?? err(`windows[${i}].from`) ?? err(`windows[${i}].to`)}</p>
              )}
            </div>
          ))}
          <div>
            <Button type="button" variant="outline" size="sm" onClick={() => patch({ windows: [...f.windows, { from: '08:00', to: '20:00', status: 1 }] })}>
              <Plus /> {t('ussd.editor.addWindow')}
            </Button>
          </div>
        </CardContent>
      </Card>

      <div className="grid items-start gap-5 lg:grid-cols-[1fr_280px]">
        <Card>
          <CardHeader>
            <div>
              <CardTitle>
                {t('ussd.script.states')} <span className="font-normal text-muted-foreground tabular">({f.states.length})</span>
              </CardTitle>
              <CardDescription>{t('ussd.editor.statesHint')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="grid gap-3">
            {err('states') && <p className="text-xs text-danger">{err('states')}</p>}
            {f.states.map((s, i) => (
              <StateRow
                key={s.stateId}
                index={i}
                s={s}
                pushType={f.pushType}
                active={preview?.stateId === s.stateId}
                onFocus={() => setSelected(s.stateId)}
                onChange={(p) => patchState(i, p)}
                onRemove={() => setF((x) => removeState(x, s.stateId))}
                stateOptions={stateOptions.filter((o) => o.value !== String(s.stateId))}
                webservices={webservices.data}
                webservicesError={webservices.isError ? errorMessage(webservices.error) : null}
                err={err}
              />
            ))}
            <div>
              <Button
                type="button"
                variant="outline"
                size="sm"
                disabled={f.pushType === 1 && f.states.length >= 1}
                onClick={() => {
                  const id = nextTempId(f.states)
                  const type: UssdStateType = f.states.some((x) => x.type === 0) ? 1 : 0
                  patch({ states: [...f.states, { stateId: id, name: '', type, charSet: 2, content: '', webserviceId: null, defaultNextStep: null }] })
                  setSelected(id)
                }}
              >
                <Plus /> {t('ussd.editor.addState')}
              </Button>
            </div>
          </CardContent>
        </Card>
        <div className="lg:sticky lg:top-20">
          <h4 className="mb-2 text-sm font-semibold">{t('ussd.editor.preview')}</h4>
          {preview && preview.type === 3 ? (
            <p className="rounded-xl border bg-muted/50 p-4 text-sm text-muted-foreground">{t('ussd.editor.previewWs')}</p>
          ) : (
            <UssdPhoneMock content={preview?.content} />
          )}
          {preview && <p className="mt-2 text-center text-xs text-muted-foreground">{stateLabel(preview, stepFallback)}</p>}
        </div>
      </div>

      {f.pushType === 2 && (
        <Card>
          <CardHeader>
            <div>
              <CardTitle>
                {t('ussd.script.transitions')} <span className="font-normal text-muted-foreground tabular">({f.transitions.length})</span>
              </CardTitle>
              <CardDescription>{t('ussd.editor.transitionsHint')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="grid gap-3">
            {err('transitions') && <p className="text-xs text-danger">{err('transitions')}</p>}
            {f.transitions.map((tr, i) => {
              const from = f.states.find((s) => s.stateId === tr.fromStateId)
              const rowErr = err(`transitions[${i}]`) ?? err(`transitions[${i}].fromStateId`) ?? err(`transitions[${i}].input`) ?? err(`transitions[${i}].toStateId`)
              const setTr = (p: Partial<typeof tr>) => patch({ transitions: f.transitions.map((x, k) => (k === i ? { ...x, ...p } : x)) })
              return (
                <div key={i} className="grid gap-1" data-testid="ussd-transition-row">
                  <div className="grid grid-cols-[1fr_auto_8rem_auto_1fr_auto] items-center gap-2">
                    <Select value={String(tr.fromStateId)} onValueChange={(v) => setTr({ fromStateId: Number(v) })} options={stateOptions.filter((o) => hasNext(f.states.find((s) => String(s.stateId) === o.value)?.type ?? 1))} aria-label={t('ussd.script.fromStep')} />
                    <span className="text-xs text-muted-foreground">{from?.type === 3 ? t('ussd.editor.whenCode') : t('ussd.editor.whenKey')}</span>
                    <Input value={tr.input} className="font-mono" placeholder={from?.type === 3 ? '0' : '1'} aria-label={t('ussd.script.input')} aria-invalid={!!err(`transitions[${i}].input`)} onChange={(e) => setTr({ input: e.target.value })} />
                    <ArrowRight className="size-4 text-muted-foreground" />
                    <Select value={String(tr.toStateId)} onValueChange={(v) => setTr({ toStateId: Number(v) })} options={stateOptions} aria-label={t('ussd.script.toStep')} />
                    <Button type="button" variant="ghost" size="icon-sm" aria-label={t('common.delete')} onClick={() => patch({ transitions: f.transitions.filter((_, k) => k !== i) })}>
                      <Trash2 />
                    </Button>
                  </div>
                  {rowErr && <p className="text-xs text-danger">{rowErr}</p>}
                </div>
              )
            })}
            <div>
              <Button
                type="button"
                variant="outline"
                size="sm"
                disabled={f.states.length < 2}
                onClick={() => {
                  const from = f.states.find((s) => s.stateId === selected && hasNext(s.type)) ?? f.states.find((s) => hasNext(s.type)) ?? f.states[0]
                  const to = f.states.find((s) => s.stateId !== from.stateId) ?? f.states[0]
                  patch({ transitions: [...f.transitions, { fromStateId: from.stateId, input: '', toStateId: to.stateId }] })
                }}
              >
                <Plus /> {t('ussd.editor.addTransition')}
              </Button>
            </div>
          </CardContent>
        </Card>
      )}

      <div className="sticky bottom-0 z-10 -mx-1 flex flex-wrap items-center justify-end gap-2 border-t bg-background/90 px-1 py-4 backdrop-blur">
        <Button type="button" variant="outline" onClick={() => navigate(LIST)} disabled={saving}>
          {t('common.cancel')}
        </Button>
        <Button type="submit" loading={saving}>
          {editId != null ? t('common.saveChanges') : t('ussd.editor.create')}
        </Button>
      </div>
    </form>
  )
}

function StateRow({
  index,
  s,
  pushType,
  active,
  onFocus,
  onChange,
  onRemove,
  stateOptions,
  webservices,
  webservicesError,
  err,
}: {
  index: number
  s: UssdStateInput
  pushType: UssdPushType
  active: boolean
  onFocus: () => void
  onChange: (p: Partial<UssdStateInput>) => void
  onRemove: () => void
  stateOptions: { value: string; label: string }[]
  webservices: UssdWebservice[] | undefined
  webservicesError: string | null
  err: (path: string) => string | null
}) {
  const { t } = useTranslation()
  const p = `states[${index}]`
  const types = pushType === 1 ? ([0] as UssdStateType[]) : STATE_TYPES
  // Webservice đang bật, cộng Webservice đã chọn (kể cả đang tắt — để thấy vì sao USSD từ chối)
  const wsOptions = (webservices ?? [])
    .filter((w) => w.status === 1 || w.webserviceId === s.webserviceId)
    .map((w) => ({ value: String(w.webserviceId), label: `${w.name} (#${w.webserviceId})${w.status === 1 ? '' : ` — ${t('ussd.status.0')}`}` }))
  if (s.webserviceId != null && !wsOptions.some((o) => o.value === String(s.webserviceId))) wsOptions.push({ value: String(s.webserviceId), label: `#${s.webserviceId}` })
  const rowErr = err(p) ?? err(`${p}.stateId`)
  return (
    <div
      className={cn('grid gap-3 rounded-xl border p-4 transition', active ? 'border-brand-500 ring-[3px] ring-ring' : 'hover:border-foreground/20')}
      onFocusCapture={onFocus}
      onClick={onFocus}
      data-testid="ussd-state-row"
    >
      <div className="flex flex-wrap items-center gap-2">
        <span className="grid size-6 place-items-center rounded-full bg-muted text-xs font-semibold tabular">{index + 1}</span>
        <Badge variant={s.stateId > 0 ? 'outline' : 'brand'} className="font-mono">
          {s.stateId > 0 ? `#${s.stateId}` : t('ussd.editor.newState')}
        </Badge>
        <Select
          size="sm"
          className="w-44"
          value={String(s.type)}
          onValueChange={(v) => {
            const type = Number(v) as UssdStateType
            onChange({ type, webserviceId: type === 3 ? s.webserviceId : null, content: type === 3 ? null : (s.content ?? ''), defaultNextStep: type === 1 ? null : s.defaultNextStep })
          }}
          options={types.map((n) => ({ value: String(n), label: t(`ussd.stateType.${n}`) }))}
          aria-label={t('ussd.script.stepType')}
        />
        <Button type="button" variant="ghost" size="icon-sm" className="ml-auto" aria-label={t('common.delete')} onClick={onRemove}>
          <Trash2 />
        </Button>
      </div>
      {rowErr && <p className="text-xs text-danger">{rowErr}</p>}
      <div className="grid items-start gap-3 sm:grid-cols-2">
        <Field label={t('ussd.script.stepName')} required error={err(`${p}.name`)}>
          <Input value={s.name} maxLength={USSD_NAME_MAX} onChange={(e) => onChange({ name: e.target.value })} aria-invalid={!!err(`${p}.name`)} />
        </Field>
        {s.type === 3 ? (
          <Field label={t('ussd.editor.webservice')} required error={err(`${p}.webserviceId`) ?? webservicesError} hint={t('ussd.editor.webserviceHint')}>
            <Select value={s.webserviceId == null ? '' : String(s.webserviceId)} onValueChange={(v) => onChange({ webserviceId: v ? Number(v) : null })} options={wsOptions} placeholder={t('ussd.editor.webservicePh')} />
          </Field>
        ) : (
          <Field label={t('ussd.editor.charSet')} error={err(`${p}.charSet`)} hint={t('ussd.editor.charSetHint')}>
            <Select value={String(s.charSet ?? 2)} onValueChange={(v) => onChange({ charSet: Number(v) as 1 | 2 })} options={[2, 1].map((n) => ({ value: String(n), label: t(`ussd.editor.charSetN.${n}`) }))} />
          </Field>
        )}
      </div>
      {needsContent(s.type) && (
        <Field
          label={t('ussd.script.stepContent')}
          required
          error={err(`${p}.content`)}
          hint={
            <span className="flex justify-between gap-2">
              <span>{s.type === 1 ? t('ussd.editor.contentEndHint') : t('ussd.editor.contentMenuHint')}</span>
              <span className="tabular">
                {(s.content ?? '').length}/{USSD_CONTENT_MAX}
              </span>
            </span>
          }
        >
          <Textarea rows={3} className="font-mono text-[13px]" value={s.content ?? ''} maxLength={USSD_CONTENT_MAX} onChange={(e) => onChange({ content: e.target.value })} aria-invalid={!!err(`${p}.content`)} />
        </Field>
      )}
      {pushType === 2 && hasNext(s.type) && (
        <Field label={t('ussd.script.defaultNext')} error={err(`${p}.defaultNextStep`)} hint={s.type === 3 ? t('ussd.editor.defaultNextWsHint') : t('ussd.editor.defaultNextHint')}>
          <Select
            value={s.defaultNextStep == null ? '' : String(s.defaultNextStep)}
            onValueChange={(v) => onChange({ defaultNextStep: v ? Number(v) : null })}
            allLabel={t('ussd.editor.noDefault')}
            options={stateOptions}
          />
        </Field>
      )}
    </div>
  )
}
