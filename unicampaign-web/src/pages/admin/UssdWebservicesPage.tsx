import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { AlertTriangle, Pencil, Plus, Power, Settings2, Webhook } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { UssdWebservice, UssdWebserviceInput, UssdWsCredentials, UssdWsResponseType, UssdWsType } from '@/api/types'
import { USSD_WS_RESPONSE_TYPES, USSD_WS_TYPES } from '@/api/types'
import { useSaveUssdWebservice, useSetUssdWebserviceStatus, useUssdGateway, useUssdWebservices } from '@/features/ussd/api'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/EmptyState'
import { ConfirmDialog, Field, FormDialog } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input, Textarea } from '@/components/ui/input'
import { RadioCard, RadioGroup, Skeleton, Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { notifyFail, notifyOk } from '@/lib/notify'
import { fmtNumber } from '@/lib/format'

/** Header USSD cho phép khai báo (API 07). */
const USSD_WS_HEADERS = ['Accept', 'Accept-Charset', 'Accept-Language', 'Authorization', 'Content-Type', 'SOAPAction']
/** Biến dùng được trong template / header / url. */
const VARIABLES = ['msisdn', 'isdn', 'input', 'request_id', 'transaction_id', 'campaign_id', 'username', 'password'] as const
const CREDENTIAL_VAR = /#(username|password)#/

/** Danh mục Webservice của USSD Push (API 06/07/08): dịch vụ đăng ký gói mà bước "Gọi Webservice" của kịch bản gọi tới. */
export default function UssdWebservicesPage() {
  const { t } = useTranslation()
  const gateway = useUssdGateway()
  const configured = gateway.data?.configured ?? false
  const list = useUssdWebservices(configured)
  const [keyword, setKeyword] = React.useState('')
  const [status, setStatus] = React.useState('')
  const [editing, setEditing] = React.useState<UssdWebservice | 'new' | null>(null)
  const [toggle, setToggle] = React.useState<UssdWebservice | null>(null)
  const setWsStatus = useSetUssdWebserviceStatus()
  const notConfigured = (gateway.data && !configured) || (list.error instanceof ApiError && list.error.statusCode === 'USSD_NOT_CONFIGURED')

  const kw = keyword.trim().toLowerCase()
  const rows = (list.data ?? [])
    .filter((w) => (status === '' || String(w.status) === status) && (!kw || w.name.toLowerCase().includes(kw) || w.url.toLowerCase().includes(kw) || String(w.webserviceId) === kw))
    .sort((a, b) => b.webserviceId - a.webserviceId)

  const columns: Column<UssdWebservice>[] = [
    { key: 'id', header: t('ussd.ws.id'), width: '80px', cell: (w) => <span className="font-mono tabular">{w.webserviceId}</span> },
    {
      key: 'name',
      header: t('ussd.ws.name'),
      cell: (w) => (
        <span className="block truncate font-medium" title={w.name}>
          {w.name}
        </span>
      ),
    },
    {
      key: 'type',
      header: t('ussd.ws.type'),
      width: '120px',
      cell: (w) => (
        <Badge variant="outline">
          {t(`ussd.ws.wsType.${w.webserviceType}`)}
          {w.responseType != null && ` · ${t(`ussd.ws.responseType.${w.responseType}`)}`}
        </Badge>
      ),
    },
    {
      key: 'url',
      header: t('ussd.ws.url'),
      cell: (w) => (
        <span className="block truncate font-mono text-xs" title={w.url}>
          {w.url}
        </span>
      ),
    },
    { key: 'timeout', header: t('ussd.ws.timeout'), width: '110px', align: 'right', cell: (w) => <span className="tabular">{fmtNumber(w.timeout)} ms</span> },
    { key: 'status', header: t('common.status'), width: '96px', cell: (w) => <Badge variant={w.status === 1 ? 'success' : 'neutral'}>{t(`ussd.status.${w.status}`)}</Badge> },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      width: '92px',
      cell: (w) => (
        <div className="flex gap-1" onClick={(e) => e.stopPropagation()}>
          <Button variant="ghost" size="icon-sm" aria-label={t('common.edit')} title={t('common.edit')} onClick={() => setEditing(w)}>
            <Pencil />
          </Button>
          <Button variant="ghost" size="icon-sm" aria-label={w.status === 1 ? t('ussd.scripts.disable') : t('ussd.scripts.enable')} title={w.status === 1 ? t('ussd.scripts.disable') : t('ussd.scripts.enable')} onClick={() => setToggle(w)}>
            <Power className={w.status === 1 ? 'text-danger' : 'text-success'} />
          </Button>
        </div>
      ),
    },
  ]

  const toggleAction = toggle?.status === 1 ? t('notify.action.ussdWsDisable') : t('notify.action.ussdWsEnable')
  return (
    <>
      <PageHeader
        icon={<Webhook />}
        title={t('nav.adminUssdWebservices')}
        description={t('ussd.ws.desc')}
        crumbs={[{ label: t('nav.adminUssdScripts'), to: '/admin/ussd-scripts' }, { label: t('nav.adminUssdWebservices') }]}
        actions={
          configured && (
            <Button onClick={() => setEditing('new')}>
              <Plus /> {t('ussd.ws.add')}
            </Button>
          )
        }
      />
      {gateway.isLoading ? (
        <Skeleton className="h-80" />
      ) : notConfigured ? (
        <Card>
          <EmptyState
            icon={<Settings2 />}
            title={t('ussd.scripts.notConfigured')}
            description={t('ussd.ws.notConfiguredDesc')}
            action={
              <Button asChild>
                <Link to="/admin/sending?tab=ussd">{t('ussd.scripts.goConfigure')}</Link>
              </Button>
            }
          />
        </Card>
      ) : (
        <DataTable
          fixed
          minWidth="860px"
          toolbar={
            <>
              <SearchInput value={keyword} onChange={setKeyword} placeholder={t('ussd.ws.searchPh')} />
              <Select className="ml-auto w-40" value={status} onValueChange={setStatus} allLabel={t('common.allStatus')} options={[1, 0].map((n) => ({ value: String(n), label: t(`ussd.status.${n}`) }))} />
            </>
          }
          columns={columns}
          rows={list.data ? rows : undefined}
          rowKey={(w) => w.webserviceId}
          loading={list.isLoading}
          error={list.isError ? errorMessage(list.error) : undefined}
          empty={<EmptyState icon={<Webhook />} title={t('ussd.ws.empty')} />}
          onRowClick={(w) => setEditing(w)}
        />
      )}
      {editing != null && <WebserviceDialog key={editing === 'new' ? 'new' : editing.webserviceId} ws={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
      <ConfirmDialog
        open={toggle != null}
        onOpenChange={(o) => !o && setToggle(null)}
        destructive={toggle?.status === 1}
        title={toggle ? (toggle.status === 1 ? t('ussd.ws.disableTitle', { name: toggle.name }) : t('ussd.ws.enableTitle', { name: toggle.name })) : ''}
        description={toggle?.status === 1 ? t('ussd.ws.disableDesc') : t('ussd.ws.enableDesc')}
        confirmLabel={toggle?.status === 1 ? t('ussd.scripts.disable') : t('ussd.scripts.enable')}
        loading={setWsStatus.isPending}
        onConfirm={() => {
          if (!toggle) return
          setWsStatus.mutate(
            { id: toggle.webserviceId, status: toggle.status === 1 ? 0 : 1 },
            {
              onSuccess: () => {
                notifyOk(toggleAction, toggle.name)
                setToggle(null)
              },
              onError: (e) => notifyFail(toggleAction, e),
            },
          )
        }}
      />
    </>
  )
}

interface WsForm {
  name: string
  status: 0 | 1
  url: string
  webserviceType: UssdWsType
  responseType: UssdWsResponseType
  errorCodeTag: string
  timeout: string
  template: string
  header: string
  credentials: UssdWsCredentials
  username: string
  password: string
}

function formOf(w: UssdWebservice | null): WsForm {
  return {
    name: w?.name ?? '',
    status: w?.status ?? 1,
    url: w?.url ?? '',
    webserviceType: w?.webserviceType ?? 1,
    responseType: w?.responseType ?? 1,
    errorCodeTag: w?.errorCodeTag ?? '',
    timeout: String(w?.timeout ?? 5000),
    template: w?.template ?? '',
    header: w?.header ?? '',
    credentials: 'KEEP',
    username: '',
    password: '',
  }
}

const bytes = (s: string) => new TextEncoder().encode(s).length

/** Lỗi phía FE theo tên trường của USSD (name, url, timeout, header…), dùng chung chỗ hiện với lỗi USSD trả về. */
function validate(f: WsForm, t: (k: string, o?: Record<string, unknown>) => string): Record<string, string> {
  const e: Record<string, string> = {}
  const req = t('ussd.editor.err.required')
  if (!f.name.trim()) e.name = req
  else if (f.name.trim().length > 255) e.name = t('ussd.editor.err.maxLength', { max: 255 })
  if (!f.url.trim()) e.url = req
  else if (!/^https?:\/\/\S+$/i.test(f.url.trim()) || bytes(f.url.trim()) > 1000) e.url = t('ussd.ws.err.url')
  else if (/^https?:\/\/[^/]*@/i.test(f.url.trim())) e.url = t('ussd.ws.err.urlCredentials')
  const needTag = f.webserviceType === 1 || f.responseType === 1
  if (needTag && !f.errorCodeTag.trim()) e.errorCodeTag = req
  else if (bytes(f.errorCodeTag.trim()) > 100) e.errorCodeTag = t('ussd.editor.err.inputBytes', { max: 100 })
  const ms = Number(f.timeout)
  if (!Number.isInteger(ms) || ms < 1 || ms > 120000) e.timeout = t('ussd.ws.err.timeout')
  const header = f.header.trim()
  if (header && !header.startsWith('{')) {
    const seen = new Set<string>()
    for (const line of header.split(/\r?\n/).filter((l) => l.trim())) {
      const i = line.indexOf(':')
      const name = i > 0 ? line.slice(0, i).trim() : ''
      if (!name || !line.slice(i + 1).trim()) {
        e.header = t('ussd.ws.err.headerFormat')
        break
      }
      const known = USSD_WS_HEADERS.find((h) => h.toLowerCase() === name.toLowerCase())
      if (!known) {
        e.header = t('ussd.ws.err.headerNotAllowed', { name })
        break
      }
      if (seen.has(known)) {
        e.header = t('ussd.ws.err.headerTwice', { name: known })
        break
      }
      seen.add(known)
    }
  } else if (header) {
    try {
      const o = JSON.parse(header)
      if (o == null || typeof o !== 'object' || Array.isArray(o) || Object.values(o).some((v) => typeof v !== 'string')) e.header = t('ussd.ws.err.headerJson')
    } catch {
      e.header = t('ussd.ws.err.headerJson')
    }
  }
  if (f.credentials === 'SET') {
    if (!f.username.trim()) e.username = req
    else if (bytes(f.username.trim()) > 500) e.username = t('ussd.editor.err.inputBytes', { max: 500 })
    if (!f.password.trim()) e.password = req
    else if (bytes(f.password.trim()) > 500) e.password = t('ussd.editor.err.inputBytes', { max: 500 })
  }
  return e
}

function WebserviceDialog({ ws, onClose }: { ws: UssdWebservice | null; onClose: () => void }) {
  const { t } = useTranslation()
  const [f, setF] = React.useState<WsForm>(() => formOf(ws))
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [other, setOther] = React.useState<string[]>([])
  const save = useSaveUssdWebservice()
  const creating = ws == null
  const action = creating ? t('notify.action.ussdWsCreate') : t('notify.action.ussdWsUpdate')
  const patch = (p: Partial<WsForm>) => setF((x) => ({ ...x, ...p }))
  const rest = f.webserviceType === 2
  const usesCredentials = CREDENTIAL_VAR.test(`${f.template}\n${f.header}\n${f.url}`)
  const noCredentials = usesCredentials && ((creating && f.credentials !== 'SET') || f.credentials === 'CLEAR')
  const KNOWN = ['name', 'status', 'url', 'webserviceType', 'responseType', 'errorCodeTag', 'timeout', 'template', 'header', 'username', 'password']

  const submit = () => {
    const e = validate(f, t)
    setErrors(e)
    setOther([])
    if (Object.keys(e).length) {
      notifyFail(action, t('ussd.editor.fixErrors'))
      return
    }
    const body: UssdWebserviceInput = {
      name: f.name.trim(),
      status: f.status,
      url: f.url.trim(),
      webserviceType: f.webserviceType,
      responseType: rest ? f.responseType : null,
      errorCodeTag: rest && f.responseType === 2 ? null : f.errorCodeTag.trim() || null,
      timeout: Number(f.timeout),
      template: f.template.trim() ? f.template : null,
      header: f.header.trim() || null,
      credentials: f.credentials,
      username: f.credentials === 'SET' ? f.username.trim() : null,
      password: f.credentials === 'SET' ? f.password.trim() : null,
    }
    save.mutate(
      { id: ws?.webserviceId ?? null, body },
      {
        onSuccess: (r) => {
          notifyOk(action, `${body.name} (#${r.webserviceId})`)
          onClose()
        },
        onError: (err) => {
          if (err instanceof ApiError && err.errors.length) {
            setErrors(Object.fromEntries(err.errors.map((x) => [x.field, x.message])))
            setOther(err.errors.filter((x) => !KNOWN.includes(x.field)).map((x) => (x.field ? `${x.field}: ${x.message}` : x.message)))
          }
          notifyFail(action, err)
        },
      },
    )
  }

  return (
    <FormDialog
      open
      onOpenChange={(o) => !o && onClose()}
      className="max-w-3xl"
      title={creating ? t('ussd.ws.addTitle') : t('ussd.ws.editTitle', { id: ws.webserviceId })}
      description={creating ? t('ussd.ws.addDesc') : t('ussd.ws.editDesc')}
      submitLabel={creating ? t('ussd.ws.add') : t('common.saveChanges')}
      loading={save.isPending}
      onSubmit={submit}
    >
      <div className="grid max-h-[65vh] gap-4 overflow-y-auto pr-1 scrollbar-thin">
        {other.length > 0 && (
          <ul role="alert" className="list-disc rounded-lg bg-danger-soft p-3 pl-7 text-xs text-danger">
            {other.map((m, i) => (
              <li key={i}>{m}</li>
            ))}
          </ul>
        )}
        <div className="grid items-start gap-4 sm:grid-cols-[1fr_auto]">
          <Field label={t('ussd.ws.name')} required htmlFor="ws-name" error={errors.name}>
            <Input id="ws-name" value={f.name} maxLength={255} onChange={(e) => patch({ name: e.target.value })} aria-invalid={!!errors.name} />
          </Field>
          <Field label={t('common.status')} error={errors.status}>
            <label className="flex h-9 items-center gap-2 text-sm">
              <Switch checked={f.status === 1} onCheckedChange={(c) => patch({ status: c ? 1 : 0 })} />
              {t(`ussd.status.${f.status}`)}
            </label>
          </Field>
        </div>
        <Field label={t('ussd.ws.type')} required error={errors.webserviceType}>
          <RadioGroup value={String(f.webserviceType)} onValueChange={(v) => patch({ webserviceType: Number(v) as UssdWsType })} className="grid gap-2 sm:grid-cols-2">
            {USSD_WS_TYPES.map((n) => (
              <RadioCard key={n} value={String(n)} className="p-3" title={t(`ussd.ws.wsType.${n}`)} description={t(`ussd.ws.wsTypeDesc.${n}`)} />
            ))}
          </RadioGroup>
        </Field>
        <Field label={t('ussd.ws.url')} required htmlFor="ws-url" error={errors.url} hint={t('ussd.ws.urlHint')}>
          <Input id="ws-url" className="font-mono" value={f.url} placeholder="https://vas.example.org/register" onChange={(e) => patch({ url: e.target.value })} aria-invalid={!!errors.url} />
        </Field>
        <div className="grid items-start gap-4 sm:grid-cols-3">
          {rest && (
            <Field label={t('ussd.ws.responseTypeLabel')} required error={errors.responseType}>
              <Select value={String(f.responseType)} onValueChange={(v) => patch({ responseType: Number(v) as UssdWsResponseType })} options={USSD_WS_RESPONSE_TYPES.map((n) => ({ value: String(n), label: t(`ussd.ws.responseType.${n}`) }))} />
            </Field>
          )}
          {!(rest && f.responseType === 2) && (
            <Field label={t('ussd.ws.errorCodeTag')} required htmlFor="ws-tag" error={errors.errorCodeTag} hint={rest ? t('ussd.ws.errorCodeTagJsonHint') : t('ussd.ws.errorCodeTagSoapHint')}>
              <Input id="ws-tag" className="font-mono" value={f.errorCodeTag} placeholder={rest ? 'result.code' : 'responseCode'} onChange={(e) => patch({ errorCodeTag: e.target.value })} aria-invalid={!!errors.errorCodeTag} />
            </Field>
          )}
          <Field label={t('ussd.ws.timeoutMs')} required htmlFor="ws-timeout" error={errors.timeout} hint={t('ussd.ws.timeoutHint')}>
            <Input id="ws-timeout" type="number" min={1} max={120000} className="tabular" value={f.timeout} onChange={(e) => patch({ timeout: e.target.value })} aria-invalid={!!errors.timeout} />
          </Field>
        </div>
        <p className="text-xs text-muted-foreground">{t('ussd.ws.resultCodeNote')}</p>
        <Field label={t('ussd.ws.template')} htmlFor="ws-template" error={errors.template}>
          <Textarea id="ws-template" rows={5} className="font-mono text-xs" value={f.template} onChange={(e) => patch({ template: e.target.value })} aria-invalid={!!errors.template} />
        </Field>
        <div className="rounded-lg border bg-muted/40 p-3">
          <p className="mb-2 text-xs font-medium">{t('ussd.ws.variables')}</p>
          <dl className="grid gap-x-4 gap-y-1 text-xs sm:grid-cols-2">
            {VARIABLES.map((v) => (
              <div key={v} className="flex gap-2">
                <dt className="font-mono text-brand-600">#{v}#</dt>
                <dd className="text-muted-foreground">{t(`ussd.ws.var.${v}`)}</dd>
              </div>
            ))}
          </dl>
        </div>
        <Field label={t('ussd.ws.header')} htmlFor="ws-header" error={errors.header} hint={t('ussd.ws.headerHint', { list: USSD_WS_HEADERS.join(', ') })}>
          <Textarea id="ws-header" rows={2} className="font-mono text-xs" value={f.header} placeholder="Content-Type: application/json" onChange={(e) => patch({ header: e.target.value })} aria-invalid={!!errors.header} />
        </Field>

        <section className="grid gap-3 rounded-lg border p-4">
          <div>
            <h4 className="text-sm font-semibold">{t('ussd.ws.credentials')}</h4>
            <p className="text-xs text-muted-foreground">{t('ussd.ws.credentialsDesc')}</p>
          </div>
          <RadioGroup value={f.credentials} onValueChange={(v) => patch({ credentials: v as UssdWsCredentials })} className="grid gap-2 sm:grid-cols-3">
            {(creating ? (['KEEP', 'SET'] as UssdWsCredentials[]) : (['KEEP', 'SET', 'CLEAR'] as UssdWsCredentials[])).map((c) => (
              <RadioCard key={c} value={c} className="p-3" title={creating && c === 'KEEP' ? t('ussd.ws.cred.NONE') : t(`ussd.ws.cred.${c}`)} />
            ))}
          </RadioGroup>
          {f.credentials === 'SET' && (
            <>
              <p className="flex items-start gap-2 rounded-lg bg-warning-soft p-3 text-xs text-warning">
                <AlertTriangle className="mt-0.5 size-3.5 shrink-0" />
                {t('ussd.ws.encryptedNote')}
              </p>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('ussd.ws.encUsername')} required htmlFor="ws-user" error={errors.username}>
                  <Input id="ws-user" className="font-mono text-xs" autoComplete="off" value={f.username} onChange={(e) => patch({ username: e.target.value })} aria-invalid={!!errors.username} />
                </Field>
                <Field label={t('ussd.ws.encPassword')} required htmlFor="ws-pass" error={errors.password}>
                  <Input id="ws-pass" className="font-mono text-xs" autoComplete="off" value={f.password} onChange={(e) => patch({ password: e.target.value })} aria-invalid={!!errors.password} />
                </Field>
              </div>
            </>
          )}
          {noCredentials && (
            <p className="flex items-start gap-2 rounded-lg bg-warning-soft p-3 text-xs text-warning">
              <AlertTriangle className="mt-0.5 size-3.5 shrink-0" />
              {t('ussd.ws.needCredentials')}
            </p>
          )}
        </section>
        {!creating && <p className="text-xs text-muted-foreground">{t('ussd.ws.inUseNote')}</p>}
      </div>
    </FormDialog>
  )
}
