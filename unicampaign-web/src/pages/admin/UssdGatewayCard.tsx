import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { toast } from 'sonner'
import { CheckCircle2, CircleDashed, Info, ListTree, PlugZap, Save, ShieldCheck, XCircle } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { UssdGateway, UssdGatewayInput } from '@/api/types'
import { USSD_PERMISSIONS } from '@/api/types'
import { useSaveUssdGateway, useTestUssdConnection, useUssdGateway } from '@/features/ussd/api'
import { Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton, Switch } from '@/components/ui/misc'
import { fmtDateTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'

/** Form giữ số dạng chuỗi để ô nhập trống được. */
interface Form {
  baseUrl: string
  username: string
  password: string
  timeoutSeconds: string
  enabled: boolean
}

const fromServer = (g: UssdGateway): Form => ({
  baseUrl: g.baseUrl ?? '',
  username: g.username ?? '',
  password: '',
  timeoutSeconds: String(g.timeoutSeconds),
  enabled: g.enabled,
})

const toInput = (f: Form): UssdGatewayInput => ({
  baseUrl: f.baseUrl.trim(),
  username: f.username,
  password: f.password,
  timeoutSeconds: f.timeoutSeconds.trim() === '' ? null : Number(f.timeoutSeconds),
  enabled: f.enabled,
})

const fieldErrors = (e: unknown) => (e instanceof ApiError && e.errors.length ? Object.fromEntries(e.errors.map((x) => [x.field, x.message])) : {})

/**
 * Tab "USSD Push": kết nối API USSD Push (đặc tả v1.2) — Basic Auth, BE UniCampaign gọi thay trình duyệt.
 * Kiểm tra kết nối gọi thử danh sách kịch bản và danh mục Webservice để biết tài khoản có quyền gì.
 */
export function UssdGatewayCard() {
  const { t } = useTranslation()
  const query = useUssdGateway()
  const save = useSaveUssdGateway()
  const test = useTestUssdConnection()
  // Bản chỉnh sửa cục bộ; null = đang hiển thị đúng dữ liệu server
  const [edit, setEdit] = React.useState<Form | null>(null)
  const [errors, setErrors] = React.useState<Record<string, string>>({})

  const data = query.data
  if (!data) {
    return (
      <Card className="max-w-3xl">
        <CardContent className="pt-6">
          <Skeleton className="h-80" />
        </CardContent>
      </Card>
    )
  }

  const form = edit ?? fromServer(data)
  const set = (patch: Partial<Form>) => setEdit({ ...form, ...patch })
  const dirty = edit !== null
  const err = (f: string) => errors[f] ?? null
  const canTest = data.configured && !dirty
  const testHint = !data.configured ? t('ussd.gateway.testHintNotConfigured') : dirty ? t('ussd.gateway.testHintDirty') : null
  const last = data.lastTest

  const onSave = (e: React.FormEvent) => {
    e.preventDefault()
    setErrors({})
    save.mutate(toInput(form), {
      onSuccess: () => {
        setEdit(null)
        notifyOk(t('notify.action.ussdSave'))
      },
      onError: (e) => {
        setErrors(fieldErrors(e))
        notifyFail(t('notify.action.ussdSave'), e)
      },
    })
  }

  const onTest = () =>
    test.mutate(undefined, {
      onSuccess: (r) => (r.ok ? toast.success(t('sending.test.OK')) : toast.error(`${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`)),
      onError: (e) => notifyFail(t('notify.action.testConnection'), e),
    })

  return (
    <div className="grid max-w-3xl gap-5">
      <Card>
        <CardHeader>
          <div>
            <CardTitle>{t('ussd.gateway.title')}</CardTitle>
            <CardDescription>{t('ussd.gateway.desc')}</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form className="grid gap-5" onSubmit={onSave}>
            <Field label={t('ussd.gateway.baseUrl')} required error={err('baseUrl')} hint={t('ussd.gateway.baseUrlHint')}>
              <Input
                type="url"
                value={form.baseUrl}
                onChange={(e) => set({ baseUrl: e.target.value })}
                placeholder="http://ussd.example:8081/ussd-push-api"
                className="font-mono"
                maxLength={1000}
              />
            </Field>
            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('ussd.gateway.account')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('ussd.gateway.username')} required error={err('username')} hint={t('ussd.gateway.caseHint')}>
                  <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={128} autoComplete="off" />
                </Field>
                <Field label={t('ussd.gateway.password')} required={!data.hasPassword} error={err('password')} hint={data.hasPassword ? t('umoney.secretKeep') : undefined}>
                  <Input
                    type="password"
                    autoComplete="new-password"
                    value={form.password}
                    maxLength={256}
                    placeholder={data.hasPassword ? t('sending.conn.passwordSaved') : undefined}
                    onChange={(e) => set({ password: e.target.value })}
                  />
                </Field>
              </div>
            </fieldset>
            <Field label={t('ussd.gateway.timeout')} error={err('timeoutSeconds')} hint={t('charging.timeoutHint')} className="sm:max-w-xs">
              <Input type="number" inputMode="numeric" min={1} max={120} value={form.timeoutSeconds} onChange={(e) => set({ timeoutSeconds: e.target.value })} placeholder="15" className="tabular" />
            </Field>
            <label className="flex items-start gap-3 text-sm">
              <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
              <span>
                {t('ussd.gateway.enabled')}
                <span className="block text-xs text-muted-foreground">{t('ussd.gateway.enabledHint')}</span>
              </span>
            </label>
            <div className="flex flex-wrap items-center gap-3 border-t pt-5">
              <Button type="submit" loading={save.isPending} disabled={!dirty && data.configured}>
                <Save />
                {t('common.save')}
              </Button>
              {dirty && (
                <Button
                  type="button"
                  variant="ghost"
                  onClick={() => {
                    setEdit(null)
                    setErrors({})
                  }}
                >
                  {t('common.cancel')}
                </Button>
              )}
              {data.updatedAt && <span className="text-xs text-muted-foreground tabular">{t('charging.updated', { at: fmtDateTime(data.updatedAt), by: data.updatedBy ?? '—' })}</span>}
            </div>
          </form>
        </CardContent>
      </Card>

      <Card>
        <CardContent className="grid gap-3 pt-6">
          <div className="flex flex-wrap items-center gap-3">
            <div className="min-w-0 flex-1 basis-64">
              <h4 className="text-sm font-semibold">{t('sending.conn.lastTest')}</h4>
              {last ? (
                <p className={cn('mt-1 flex items-start gap-1.5 text-sm', last.ok ? 'text-success' : 'text-danger')}>
                  {last.ok ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" /> : <XCircle className="mt-0.5 size-4 shrink-0" />}
                  <span className="min-w-0 break-words">
                    {t(`sending.test.${last.code}`)}
                    {last.detail && <span className="text-muted-foreground"> — {last.detail}</span>}
                    <span className="block text-xs text-muted-foreground tabular">
                      {fmtDateTime(last.testedAt)}
                      {last.latencyMs != null && ` · ${t('sending.conn.latency', { ms: last.latencyMs })}`}
                    </span>
                  </span>
                </p>
              ) : (
                <p className="mt-1 flex items-center gap-1.5 text-sm text-muted-foreground">
                  <CircleDashed className="size-4" />
                  {t('sending.conn.neverTested')}
                </p>
              )}
            </div>
            <Button type="button" variant="outline" size="sm" onClick={onTest} disabled={!canTest} loading={test.isPending}>
              <PlugZap />
              {t('sending.conn.test')}
            </Button>
          </div>
          {last && (
            <div className="flex flex-wrap items-center gap-2" data-testid="ussd-permissions">
              <span className="flex items-center gap-1 text-xs text-muted-foreground">
                <ShieldCheck className="size-3.5" />
                {t('ussd.gateway.permissions')}
              </span>
              {USSD_PERMISSIONS.map((p) => {
                const has = data.permissions.includes(p)
                return (
                  <Badge key={p} variant={has ? 'success' : 'outline'} className={cn(!has && 'text-muted-foreground line-through')}>
                    {t(`ussd.perm.${p}`)}
                  </Badge>
                )
              })}
            </div>
          )}
          <p className="text-xs text-muted-foreground">{testHint ?? t('ussd.gateway.testDesc')}</p>
        </CardContent>
      </Card>

      <div className="grid gap-2 text-xs text-muted-foreground">
        <p className="flex items-start gap-2">
          <Info className="mt-0.5 size-3.5 shrink-0" />
          {t('ussd.gateway.ipNote')}
        </p>
        <p className="flex items-start gap-2">
          <ListTree className="mt-0.5 size-3.5 shrink-0" />
          <span>
            {t('ussd.gateway.scriptsNote')}{' '}
            <Link to="/admin/ussd-scripts" className="font-medium text-brand-600 hover:underline">
              {t('nav.adminUssdScripts')}
            </Link>
          </span>
        </p>
      </div>
    </div>
  )
}
