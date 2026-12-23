import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { AlertTriangle, CheckCircle2, CircleDashed, Info, PlugZap, Save, Wallet, XCircle } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { UMoneyGateway, UMoneyGatewayInput, UMoneyTestCreditResult } from '@/api/types'
import { useSaveUMoneyGateway, useTestUMoneyConnection, useUMoneyGateway, useUMoneyTestCredit } from '@/features/campaign/api'
import { ConfirmDialog, Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton, Switch } from '@/components/ui/misc'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk, notifyPartial } from '@/lib/notify'

/** Cộng thử tối đa 100.000 Kip một lần (trùng giới hạn phía BE). */
const TEST_CREDIT_MAX = 100_000

/** Form giữ số dạng chuỗi để ô nhập trống được. */
interface Form {
  baseUrl: string
  tokenPath: string
  creditPath: string
  clientId: string
  clientSecret: string
  username: string
  password: string
  merchantService: string
  connectTimeoutSeconds: string
  readTimeoutSeconds: string
  enabled: boolean
}

const fromServer = (g: UMoneyGateway): Form => ({
  baseUrl: g.baseUrl ?? '',
  tokenPath: g.tokenPath,
  creditPath: g.creditPath,
  clientId: g.clientId ?? '',
  clientSecret: '',
  username: g.username ?? '',
  password: '',
  merchantService: g.merchantService ?? '',
  connectTimeoutSeconds: String(g.connectTimeoutSeconds),
  readTimeoutSeconds: String(g.readTimeoutSeconds),
  enabled: g.enabled,
})

const numOrNull = (s: string) => (s.trim() === '' ? null : Number(s))

const toInput = (f: Form): UMoneyGatewayInput => ({
  baseUrl: f.baseUrl.trim(),
  tokenPath: f.tokenPath.trim(),
  creditPath: f.creditPath.trim(),
  clientId: f.clientId.trim(),
  clientSecret: f.clientSecret,
  username: f.username.trim(),
  password: f.password,
  merchantService: f.merchantService.trim(),
  connectTimeoutSeconds: numOrNull(f.connectTimeoutSeconds),
  readTimeoutSeconds: numOrNull(f.readTimeoutSeconds),
  enabled: f.enabled,
})

const fieldErrors = (e: unknown) => (e instanceof ApiError && e.errors.length ? Object.fromEntries(e.errors.map((x) => [x.field, x.message])) : {})

/** Tab "Ví U-Money": kết nối API ví U-Money (REST, OAuth2) — cấu hình, kiểm tra kết nối (lấy token) và cộng thử tiền vào ví. */
export function UMoneyGatewayCard() {
  const { t } = useTranslation()
  const query = useUMoneyGateway()
  const save = useSaveUMoneyGateway()
  const test = useTestUMoneyConnection()
  // Bản chỉnh sửa cục bộ; null = đang hiển thị đúng dữ liệu server
  const [edit, setEdit] = React.useState<Form | null>(null)
  const [errors, setErrors] = React.useState<Record<string, string>>({})

  const data = query.data
  if (!data) {
    return (
      <Card className="max-w-3xl">
        <CardContent className="pt-6">
          <Skeleton className="h-96" />
        </CardContent>
      </Card>
    )
  }

  const form = edit ?? fromServer(data)
  const set = (patch: Partial<Form>) => setEdit({ ...form, ...patch })
  const dirty = edit !== null
  const err = (f: string) => errors[f] ?? null
  const canTest = data.configured && !dirty
  const testHint = !data.configured ? t('umoney.testHintNotConfigured') : dirty ? t('umoney.testHintDirty') : null
  const last = data.lastTest

  const onSave = (e: React.FormEvent) => {
    e.preventDefault()
    setErrors({})
    save.mutate(toInput(form), {
      onSuccess: () => {
        setEdit(null)
        notifyOk(t('notify.action.umoneySave'))
      },
      onError: (e) => {
        setErrors(fieldErrors(e))
        notifyFail(t('notify.action.umoneySave'), e)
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
            <CardTitle>{t('umoney.title')}</CardTitle>
            <CardDescription>{t('umoney.desc')}</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form className="grid gap-5" onSubmit={onSave}>
            <Field label={t('umoney.baseUrl')} required error={err('baseUrl')} hint={t('umoney.baseUrlHint')}>
              <Input type="url" value={form.baseUrl} onChange={(e) => set({ baseUrl: e.target.value })} placeholder="http://umoney.example:8087" className="font-mono" maxLength={1000} />
            </Field>
            {/* OAuth2 client — gửi bằng HTTP Basic khi lấy token */}
            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('umoney.client')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('umoney.clientId')} required error={err('clientId')}>
                  <Input value={form.clientId} onChange={(e) => set({ clientId: e.target.value })} className="font-mono" maxLength={128} autoComplete="off" />
                </Field>
                <Field label={t('umoney.clientSecret')} required={!data.hasClientSecret} error={err('clientSecret')} hint={data.hasClientSecret ? t('umoney.secretKeep') : undefined}>
                  <Input
                    type="password"
                    autoComplete="new-password"
                    value={form.clientSecret}
                    maxLength={256}
                    placeholder={data.hasClientSecret ? t('sending.conn.passwordSaved') : undefined}
                    onChange={(e) => set({ clientSecret: e.target.value })}
                  />
                </Field>
              </div>
            </fieldset>
            {/* Tài khoản đối tác — grant_type=password */}
            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('umoney.partner')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('umoney.username')} required error={err('username')}>
                  <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={128} autoComplete="off" />
                </Field>
                <Field label={t('umoney.password')} required={!data.hasPassword} error={err('password')} hint={data.hasPassword ? t('umoney.secretKeep') : undefined}>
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
            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('umoney.api')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('umoney.tokenPath')} error={err('tokenPath')} hint={t('umoney.tokenPathHint')}>
                  <Input value={form.tokenPath} onChange={(e) => set({ tokenPath: e.target.value })} placeholder="/ewallet/token" className="font-mono" maxLength={200} autoComplete="off" />
                </Field>
                <Field label={t('umoney.creditPath')} error={err('creditPath')} hint={t('umoney.creditPathHint')}>
                  <Input value={form.creditPath} onChange={(e) => set({ creditPath: e.target.value })} placeholder="/api/v1.0/partner/creditAccount" className="font-mono" maxLength={200} autoComplete="off" />
                </Field>
              </div>
              <Field label={t('umoney.merchantService')} required error={err('merchantService')} hint={t('umoney.merchantServiceHint')} className="sm:max-w-sm">
                <Input value={form.merchantService} onChange={(e) => set({ merchantService: e.target.value })} className="font-mono" maxLength={64} autoComplete="off" />
              </Field>
            </fieldset>
            <div className="grid items-start gap-4 sm:grid-cols-2">
              <Field label={t('charging.connectTimeout')} error={err('connectTimeoutSeconds')} hint={t('charging.timeoutHint')}>
                <Input type="number" inputMode="numeric" min={1} max={120} value={form.connectTimeoutSeconds} onChange={(e) => set({ connectTimeoutSeconds: e.target.value })} placeholder="10" className="tabular" />
              </Field>
              <Field label={t('charging.readTimeout')} error={err('readTimeoutSeconds')} hint={t('charging.timeoutHint')}>
                <Input type="number" inputMode="numeric" min={1} max={120} value={form.readTimeoutSeconds} onChange={(e) => set({ readTimeoutSeconds: e.target.value })} placeholder="10" className="tabular" />
              </Field>
            </div>
            <label className="flex items-start gap-3 text-sm">
              <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
              <span>
                {t('umoney.enabled')}
                <span className="block text-xs text-muted-foreground">{t('umoney.enabledHint')}</span>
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
          <p className="text-xs text-muted-foreground">{testHint ?? t('umoney.testDesc')}</p>
        </CardContent>
      </Card>

      <TestCreditCard canCredit={canTest} hint={testHint} merchantService={data.merchantService} />

      <p className="flex items-start gap-2 text-xs text-muted-foreground">
        <Info className="mt-0.5 size-3.5 shrink-0" />
        {t('umoney.creditNote')}
      </p>
    </div>
  )
}

/** "Cộng thử tiền": gọi creditAccount thật cho một số trong whitelist bắn thử — trừ ví merchant, cộng ví thuê bao. */
function TestCreditCard({ canCredit, hint, merchantService }: { canCredit: boolean; hint: string | null; merchantService: string | null }) {
  const { t } = useTranslation()
  const credit = useUMoneyTestCredit()
  const [phone, setPhone] = React.useState('')
  const [amount, setAmount] = React.useState('')
  const [content, setContent] = React.useState('UniCampaign test')
  const [confirming, setConfirming] = React.useState(false)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [result, setResult] = React.useState<UMoneyTestCreditResult | null>(null)

  const ready = canCredit && phone.trim() !== '' && amount.trim() !== '' && content.trim() !== ''
  const action = t('notify.action.umoneyTestCredit')

  const run = () => {
    setErrors({})
    credit.mutate(
      { phoneNumber: phone.trim(), amount: Number(amount), content: content.trim() },
      {
        onSuccess: (r) => {
          setResult(r)
          setConfirming(false)
          const reason = r.detail ?? r.message ?? r.status
          if (r.status === 'SUCCESS') notifyOk(action, t('umoney.credit.done', { amount: fmtNumber(r.amount), phone: r.phoneNumber }))
          else if (r.status === 'UNKNOWN') notifyPartial(action, reason)
          else notifyFail(action, reason)
        },
        onError: (e) => {
          setConfirming(false)
          setErrors(fieldErrors(e))
          notifyFail(action, e)
        },
      },
    )
  }

  return (
    <Card data-testid="umoney-test-credit">
      <CardContent className="grid gap-4 pt-6">
        <div>
          <h4 className="flex items-center gap-2 text-sm font-semibold">
            <Wallet className="size-4 text-brand-600" />
            {t('umoney.credit.title')}
          </h4>
          <p className="mt-1 text-xs text-muted-foreground">{t('umoney.credit.desc')}</p>
        </div>
        <div className="grid items-start gap-4 sm:grid-cols-2">
          <Field label={t('umoney.credit.phone')} required error={errors.phoneNumber ?? null} hint={t('umoney.credit.phoneHint')}>
            <Input value={phone} onChange={(e) => setPhone(e.target.value)} inputMode="tel" className="font-mono" maxLength={32} autoComplete="off" disabled={!canCredit} />
          </Field>
          <Field label={t('umoney.credit.amount')} required error={errors.amount ?? null} hint={t('umoney.credit.amountHint', { max: fmtNumber(TEST_CREDIT_MAX) })}>
            <Input type="number" inputMode="numeric" min={1} max={TEST_CREDIT_MAX} value={amount} onChange={(e) => setAmount(e.target.value)} className="tabular" disabled={!canCredit} />
          </Field>
        </div>
        <Field label={t('umoney.credit.content')} required error={errors.content ?? null} hint={t('umoney.credit.contentHint')}>
          <Input value={content} onChange={(e) => setContent(e.target.value)} maxLength={200} disabled={!canCredit} />
        </Field>
        <p className="flex items-start gap-2 rounded-lg bg-warning-soft p-3 text-xs text-warning">
          <AlertTriangle className="mt-0.5 size-3.5 shrink-0" />
          {t('umoney.credit.warn', { merchant: merchantService ?? '—' })}
        </p>
        <div className="flex flex-wrap items-center gap-3">
          <Button type="button" variant="outline" size="sm" onClick={() => setConfirming(true)} disabled={!ready}>
            <Wallet />
            {t('umoney.credit.run')}
          </Button>
          {!canCredit && hint && <span className="text-xs text-muted-foreground">{hint}</span>}
        </div>
        {result && <CreditResultLine r={result} />}
      </CardContent>
      <ConfirmDialog
        open={confirming}
        onOpenChange={(o) => !credit.isPending && setConfirming(o)}
        title={t('umoney.credit.confirmTitle')}
        description={t('umoney.credit.confirmDesc', { amount: amount ? fmtNumber(Number(amount)) : '', phone: phone.trim(), merchant: merchantService ?? '—' })}
        confirmLabel={t('umoney.credit.confirm')}
        destructive
        loading={credit.isPending}
        onConfirm={run}
      />
    </Card>
  )
}

function CreditResultLine({ r }: { r: UMoneyTestCreditResult }) {
  const { t } = useTranslation()
  const tone = r.status === 'SUCCESS' ? 'text-success' : r.status === 'UNKNOWN' ? 'text-warning' : 'text-danger'
  const Icon = r.status === 'SUCCESS' ? CheckCircle2 : r.status === 'UNKNOWN' ? AlertTriangle : XCircle
  return (
    <div className={cn('flex items-start gap-1.5 text-sm', tone)} data-testid="umoney-credit-result">
      <Icon className="mt-0.5 size-4 shrink-0" />
      <div className="min-w-0">
        {t(`umoney.credit.status.${r.status}`)}
        {r.detail && <span className="text-muted-foreground"> — {r.detail}</span>}
        <dl className="mt-1 grid grid-cols-[auto_1fr] gap-x-3 gap-y-0.5 text-xs text-muted-foreground">
          <dt>{t('umoney.credit.at')}</dt>
          <dd className="tabular">
            {fmtDateTime(r.at)}
            {r.latencyMs != null && ` · ${t('sending.conn.latency', { ms: r.latencyMs })}`}
          </dd>
          <dt>{t('umoney.credit.phone')}</dt>
          <dd className="font-mono">{r.phoneNumber}</dd>
          <dt>{t('umoney.credit.amount')}</dt>
          <dd className="tabular">{fmtNumber(r.amount)} Kip</dd>
          <dt>merchantTransId</dt>
          <dd className="font-mono break-all">{r.merchantTransId}</dd>
          {r.responseCode && (
            <>
              <dt>responseCode</dt>
              <dd className="font-mono">{r.responseCode}</dd>
            </>
          )}
          {r.transId && (
            <>
              <dt>transId</dt>
              <dd className="font-mono break-all">{r.transId}</dd>
            </>
          )}
          {r.firstAttempt && (
            <>
              <dt className="col-span-2 mt-1 text-foreground">{t('umoney.credit.firstAttempt')}</dt>
              <dt>merchantTransId</dt>
              <dd className="font-mono break-all">{r.firstAttempt.merchantTransId}</dd>
              {r.firstAttempt.responseCode && (
                <>
                  <dt>responseCode</dt>
                  <dd className="font-mono">
                    {r.firstAttempt.responseCode}
                    {r.firstAttempt.message && <span className="font-sans"> — {r.firstAttempt.message}</span>}
                  </dd>
                </>
              )}
            </>
          )}
        </dl>
      </div>
    </div>
  )
}
