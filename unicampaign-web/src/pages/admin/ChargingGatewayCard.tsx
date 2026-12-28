import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, CheckCircle2, CircleDashed, Coins, Info, PlugZap, Save, XCircle } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { ChargingGateway, ChargingGatewayInput, ChargingTestChargeResult } from '@/api/types'
import { TELECOM_ACTIONS } from '@/api/types'
import { useChargingGateway, useSaveChargingGateway, useTestCharge, useTestChargingConnection } from '@/features/campaign/api'
import { ConfirmDialog, Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Skeleton, Switch } from '@/components/ui/misc'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { cggwError, cggwResultCode } from './cggwErrors'
import { actionIcon, AMOUNT_UNIT, CGGW_BAL_TYPE } from '@/pages/campaigns/wizard/actionMeta'

/**
 * Loại tài khoản OCS (BalTypeID) theo danh sách Unitel gửi; 1 là giá trị trong request mẫu (chưa rõ tên);
 * 20 = UPOINT theo tài liệu tích hợp CGGW (13 = DATA đang dùng production).
 */
/** AddDays mặc định theo tài liệu tích hợp CGGW (trùng mặc định phía BE). */
const DEFAULT_ADD_DAYS = 7

const BAL_TYPES = ['1', '8', '10', '11', '12', '13', '14', '15', '17', '19', '20', '24', '28']

/** Form giữ số dạng chuỗi để ô nhập trống được. */
interface Form {
  url: string
  username: string
  password: string
  providerId: string
  serviceId: string
  cmd: string
  connectTimeoutSeconds: string
  readTimeoutSeconds: string
  enabled: boolean
}

const fromServer = (g: ChargingGateway): Form => ({
  url: g.url ?? '',
  username: g.username ?? '',
  password: '',
  providerId: g.providerId ?? '',
  serviceId: g.serviceId ?? '',
  cmd: g.cmd,
  connectTimeoutSeconds: String(g.connectTimeoutSeconds),
  readTimeoutSeconds: String(g.readTimeoutSeconds),
  enabled: g.enabled,
})

const numOrNull = (s: string) => (s.trim() === '' ? null : Number(s))

const toInput = (f: Form): ChargingGatewayInput => ({
  url: f.url.trim(),
  username: f.username.trim(),
  password: f.password,
  providerId: f.providerId.trim(),
  serviceId: f.serviceId.trim(),
  cmd: f.cmd.trim(),
  connectTimeoutSeconds: numOrNull(f.connectTimeoutSeconds),
  readTimeoutSeconds: numOrNull(f.readTimeoutSeconds),
  enabled: f.enabled,
})

const fieldErrors = (e: unknown) => (e instanceof ApiError && e.errors.length ? Object.fromEntries(e.errors.map((x) => [x.field, x.message])) : {})

/** Tab "Dịch vụ viễn thông": kết nối CGGW (SOAP processCharging) — cấu hình, kiểm tra kết nối, cộng thử. */
export function ChargingGatewayCard() {
  const { t } = useTranslation()
  const query = useChargingGateway()
  const save = useSaveChargingGateway()
  const test = useTestChargingConnection()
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
  const testHint = !data.configured ? t('charging.testHintNotConfigured') : dirty ? t('charging.testHintDirty') : null
  const last = data.lastTest

  const onSave = (e: React.FormEvent) => {
    e.preventDefault()
    setErrors({})
    save.mutate(toInput(form), {
      onSuccess: () => {
        setEdit(null)
        notifyOk(t('notify.action.chargingSave'))
      },
      onError: (e) => {
        setErrors(fieldErrors(e))
        notifyFail(t('notify.action.chargingSave'), e)
      },
    })
  }

  const onTest = () =>
    test.mutate(undefined, {
      onSuccess: (r) =>
        r.ok
          ? notifyOk(t('notify.action.testConnection'), t('sending.test.OK'))
          : notifyFail(t('notify.action.testConnection'), `${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`),
      onError: (e) => notifyFail(t('notify.action.testConnection'), e),
    })

  return (
    <div className="grid max-w-3xl gap-5">
      <Card>
        <CardHeader>
          <div>
            <CardTitle>{t('charging.title')}</CardTitle>
            <CardDescription>{t('charging.desc')}</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form className="grid gap-5" onSubmit={onSave}>
            <Field label={t('charging.url')} required error={err('url')} hint={t('charging.urlHint')}>
              <Input type="url" value={form.url} onChange={(e) => set({ url: e.target.value })} placeholder="http://cggw.example:8888/vcgw?wsdl" className="font-mono" maxLength={1000} />
            </Field>
            <div className="grid items-start gap-4 sm:grid-cols-2">
              <Field label={t('charging.username')} required error={err('username')}>
                <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={128} autoComplete="off" />
              </Field>
              <Field label={t('charging.password')} required={!data.hasPassword} error={err('password')} hint={data.hasPassword ? t('charging.passwordKeep') : undefined}>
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
            {/* Các phần tử của processCharging, đúng tên như request CGGW */}
            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('charging.params')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-3">
                <Field label={t('charging.providerId')} required error={err('providerId')}>
                  <Input value={form.providerId} onChange={(e) => set({ providerId: e.target.value })} className="font-mono" maxLength={64} autoComplete="off" />
                </Field>
                <Field label={t('charging.serviceId')} required error={err('serviceId')}>
                  <Input value={form.serviceId} onChange={(e) => set({ serviceId: e.target.value })} className="font-mono" maxLength={64} autoComplete="off" />
                </Field>
                <Field label={t('charging.cmd')} error={err('cmd')} hint={t('charging.cmdHint')}>
                  <Input value={form.cmd} onChange={(e) => set({ cmd: e.target.value })} placeholder="ModifyBalReturnAllBal" className="font-mono" maxLength={64} autoComplete="off" />
                </Field>
              </div>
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
                {t('charging.enabled')}
                <span className="block text-xs text-muted-foreground">{t('charging.enabledHint')}</span>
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
                  <span>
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
          <p className="text-xs text-muted-foreground">{testHint ?? t('charging.testDesc')}</p>
        </CardContent>
      </Card>

      <GiftMappingCard />

      <TestChargeCard canCharge={canTest} hint={testHint} />
    </div>
  )
}

/** Hành động chiến dịch nào cộng qua CGGW với BalTypeID nào — khớp CggwGift (BE); bộ máy gửi dùng đúng bảng này. */
function GiftMappingCard() {
  const { t } = useTranslation()
  const rows = TELECOM_ACTIONS.filter((a) => CGGW_BAL_TYPE[a] != null)
  return (
    <Card>
      <CardHeader>
        <div>
          <CardTitle>{t('charging.map.title')}</CardTitle>
          <CardDescription>{t('charging.map.desc')}</CardDescription>
        </div>
      </CardHeader>
      <CardContent className="grid gap-3 px-0">
        <table className="w-full text-sm">
          <thead>
            <tr className="border-y bg-muted/50 text-xs text-muted-foreground uppercase">
              <th className="px-5 py-2 text-left font-medium">{t('charging.map.action')}</th>
              <th className="px-3 py-2 text-left font-medium">{t('charging.map.balType')}</th>
              <th className="px-5 py-2 text-left font-medium">{t('charging.map.unit')}</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((a) => {
              const id = CGGW_BAL_TYPE[a] as number
              return (
                <tr key={a} className="border-b last:border-0">
                  <td className="px-5 py-2.5">
                    <span className="flex items-center gap-2">
                      {React.createElement(actionIcon(a), { className: 'size-4 text-brand-600' })}
                      {t(`actionType.${a}`)}
                    </span>
                  </td>
                  <td className="px-3 py-2.5">
                    <span className="font-mono tabular">{id}</span>
                    <span className="text-muted-foreground"> — {t(`charging.balType.${id}`)}</span>
                  </td>
                  <td className="px-5 py-2.5 text-muted-foreground">{AMOUNT_UNIT[a]}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
        <p className="flex items-start gap-2 px-5 text-xs text-muted-foreground">
          <Info className="mt-0.5 size-3.5 shrink-0" />
          {t('charging.engineNote')}
        </p>
      </CardContent>
    </Card>
  )
}

function TestChargeCard({ canCharge, hint }: { canCharge: boolean; hint: string | null }) {
  const { t } = useTranslation()
  const charge = useTestCharge()
  const [isdn, setIsdn] = React.useState('')
  const [balType, setBalType] = React.useState('')
  const [customBal, setCustomBal] = React.useState('')
  const [amount, setAmount] = React.useState('')
  const [addDays, setAddDays] = React.useState(String(DEFAULT_ADD_DAYS))
  const [contents, setContents] = React.useState('')
  const [confirming, setConfirming] = React.useState(false)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [result, setResult] = React.useState<ChargingTestChargeResult | null>(null)

  const balTypeId = balType === 'other' ? customBal.trim() : balType
  const ready = canCharge && isdn.trim() !== '' && balTypeId !== '' && amount.trim() !== ''
  const balLabel = balType === 'other' ? balTypeId : `${balType} — ${t(`charging.balType.${balType}`)}`
  const options = [
    ...BAL_TYPES.map((id) => ({ value: id, label: `${id} — ${t(`charging.balType.${id}`)}` })),
    { value: 'other', label: t('charging.test.balOther') },
  ]

  const run = () => {
    setErrors({})
    charge.mutate(
      { isdn: isdn.trim(), balTypeId: Number(balTypeId), amount: Number(amount), addDays: Number(addDays || DEFAULT_ADD_DAYS), contents: contents.trim() },
      {
        onSuccess: (r) => {
          setResult(r)
          setConfirming(false)
          const err = cggwError(cggwResultCode(r))
          if (r.ok) notifyOk(t('notify.action.testCharge'), t('charging.test.done', { receiver: r.receiver }))
          else notifyFail(t('notify.action.testCharge'), err ? t('charging.errLabel', { code: err.code, message: t(err.key) }) : `${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`)
        },
        onError: (e) => {
          setConfirming(false)
          setErrors(fieldErrors(e))
          notifyFail(t('notify.action.testCharge'), e)
        },
      },
    )
  }

  return (
    <Card>
      <CardContent className="grid gap-4 pt-6">
        <div>
          <h4 className="flex items-center gap-2 text-sm font-semibold">
            <Coins className="size-4 text-brand-600" />
            {t('charging.test.title')}
          </h4>
          <p className="mt-1 text-xs text-muted-foreground">{t('charging.test.desc')}</p>
        </div>
        <div className="grid items-start gap-4 sm:grid-cols-2">
          <Field label={t('charging.test.isdn')} required error={errors.isdn ?? null} hint={t('charging.test.isdnHint')}>
            <Input value={isdn} onChange={(e) => setIsdn(e.target.value)} inputMode="tel" className="font-mono" maxLength={32} autoComplete="off" disabled={!canCharge} />
          </Field>
          <Field label={t('charging.test.balType')} required error={errors.balTypeId ?? null}>
            <Select value={balType} onValueChange={setBalType} options={options} placeholder={t('charging.test.balPick')} disabled={!canCharge} />
          </Field>
        </div>
        {balType === 'other' && (
          <Field label={t('charging.test.balCustom')} required error={errors.balTypeId ?? null} className="sm:max-w-60">
            <Input type="number" inputMode="numeric" min={1} max={9999} value={customBal} onChange={(e) => setCustomBal(e.target.value)} className="tabular" disabled={!canCharge} />
          </Field>
        )}
        <div className="grid items-start gap-4 sm:grid-cols-[1fr_12rem]">
          <Field label={t('charging.test.amount')} required error={errors.amount ?? null} hint={t('charging.test.amountHint')}>
            <Input type="number" inputMode="numeric" min={1} value={amount} onChange={(e) => setAmount(e.target.value)} className="tabular" disabled={!canCharge} />
          </Field>
          <Field label={t('charging.test.addDays')} error={errors.addDays ?? null}>
            <Input type="number" inputMode="numeric" min={0} max={3650} value={addDays} onChange={(e) => setAddDays(e.target.value)} className="tabular" disabled={!canCharge} />
          </Field>
        </div>
        <Field label={t('charging.test.contents')} error={errors.contents ?? null}>
          <Input value={contents} onChange={(e) => setContents(e.target.value)} placeholder="UniCampaign test" maxLength={200} disabled={!canCharge} />
        </Field>
        <p className="flex items-start gap-2 rounded-lg bg-warning-soft p-3 text-xs text-warning">
          <AlertTriangle className="mt-0.5 size-3.5 shrink-0" />
          {t('charging.test.warn')}
        </p>
        <div className="flex flex-wrap items-center gap-3">
          <Button type="button" variant="outline" size="sm" onClick={() => setConfirming(true)} disabled={!ready}>
            <Coins />
            {t('charging.test.run')}
          </Button>
          {!canCharge && hint && <span className="text-xs text-muted-foreground">{hint}</span>}
        </div>
        {result && <ChargeResult result={result} />}
      </CardContent>
      <ConfirmDialog
        open={confirming}
        onOpenChange={(o) => !charge.isPending && setConfirming(o)}
        title={t('charging.test.confirmTitle')}
        description={t('charging.test.confirmDesc', {
          amount: amount ? fmtNumber(Number(amount)) : '',
          bal: balLabel,
          isdn: isdn.trim(),
          days: Number(addDays || DEFAULT_ADD_DAYS),
        })}
        confirmLabel={t('charging.test.confirm')}
        destructive
        loading={charge.isPending}
        onConfirm={run}
      />
    </Card>
  )
}

/**
 * Kết quả "Cộng thử". CGGW trả ErrorCode khác 0 → dòng chính là nghĩa của mã theo tài liệu VCGW (kèm gợi ý xử lý nếu
 * có); phản hồi nguyên văn của CGGW vẫn hiện bên dưới để đối chiếu với đội VCGW.
 */
function ChargeResult({ result }: { result: ChargingTestChargeResult }) {
  const { t } = useTranslation()
  const err = result.ok ? null : cggwError(cggwResultCode(result))
  return (
    <div className={cn('flex items-start gap-1.5 text-sm', result.ok ? 'text-success' : 'text-danger')}>
      {result.ok ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" /> : <XCircle className="mt-0.5 size-4 shrink-0" />}
      <div className="grid min-w-0 gap-1">
        {err ? (
          <>
            <p className="font-medium">{t('charging.errLabel', { code: err.code, message: t(err.key) })}</p>
            {err.hintKey && <p className="text-xs whitespace-pre-line text-foreground">{t(err.hintKey)}</p>}
            <p className="text-xs break-all text-muted-foreground">
              {t('charging.rawResponse')}: {result.detail ?? `return=${result.returnValue}, ErrorCode=${result.errorCode}`}
            </p>
          </>
        ) : (
          <p>
            {result.ok ? t('charging.test.ok') : t(`sending.test.${result.code}`)}
            {result.detail && <span className="text-muted-foreground"> — {result.detail}</span>}
          </p>
        )}
        <p className="text-xs break-all text-muted-foreground tabular">
          {fmtDateTime(result.chargedAt)} · <span className="font-mono">{result.receiver}</span> · {t('charging.test.requestId')}{' '}
          <span className="font-mono">{result.requestId}</span>
          {result.latencyMs != null && ` · ${t('sending.conn.latency', { ms: result.latencyMs })}`}
        </p>
      </div>
    </div>
  )
}
