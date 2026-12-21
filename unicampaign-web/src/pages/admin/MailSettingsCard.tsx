import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { BellRing, CheckCircle2, CircleDashed, Info, Mail, MailCheck, PlugZap, Save, Send, XCircle } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { MailKind, MailLanguage, MailOutboxItem, MailSecurity, MailSettings, MailSettingsInput, MailStatus } from '@/api/types'
import { MAIL_SECURITIES, MAIL_STATUSES } from '@/api/types'
import { useMailOutbox, useMailSettings, useSaveMailSettings, useSendTestMail, useTestMailConnection } from '@/features/mail/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { Field, FormDialog } from '@/components/common/dialogs'
import { Flag } from '@/components/common/Flag'
import { Badge, StatusDot, type BadgeVariant } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Skeleton, Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'

/** Form giữ số dạng chuỗi để ô nhập trống được. */
interface Form {
  host: string
  port: string
  security: MailSecurity
  username: string
  password: string
  fromAddress: string
  fromName: string
  appUrl: string
  language: MailLanguage
  timeoutSeconds: string
  enabled: boolean
  alertFailure: boolean
  alertCompleted: boolean
  failureIntervalMinutes: string
}

/** Cổng thường dùng của từng kiểu bảo mật — đổi kiểu thì đổi cổng theo, nếu cổng đang là cổng mặc định của kiểu cũ. */
const DEFAULT_PORT: Record<MailSecurity, number> = { STARTTLS: 587, SSL: 465, NONE: 25 }
const LANGUAGES: MailLanguage[] = ['VI', 'EN', 'LO']

const fromServer = (s: MailSettings): Form => ({
  host: s.host ?? '',
  port: s.port == null ? '' : String(s.port),
  security: s.security,
  username: s.username ?? '',
  password: '',
  fromAddress: s.fromAddress ?? '',
  fromName: s.fromName ?? '',
  appUrl: s.appUrl ?? '',
  language: s.language,
  timeoutSeconds: String(s.timeoutSeconds),
  enabled: s.enabled,
  alertFailure: s.alertFailure,
  alertCompleted: s.alertCompleted,
  failureIntervalMinutes: String(s.failureIntervalMinutes),
})

const numOrNull = (s: string) => (s.trim() === '' ? null : Number(s))

const toInput = (f: Form): MailSettingsInput => ({
  host: f.host.trim(),
  port: numOrNull(f.port),
  security: f.security,
  username: f.username.trim(),
  password: f.password,
  clearPassword: false,
  fromAddress: f.fromAddress.trim(),
  fromName: f.fromName.trim(),
  appUrl: f.appUrl.trim(),
  language: f.language,
  timeoutSeconds: numOrNull(f.timeoutSeconds),
  enabled: f.enabled,
  alertFailure: f.alertFailure,
  alertCompleted: f.alertCompleted,
  failureIntervalMinutes: numOrNull(f.failureIntervalMinutes),
})

const fieldErrors = (e: unknown) => (e instanceof ApiError && e.errors.length ? Object.fromEntries(e.errors.map((x) => [x.field, x.message])) : {})

const STATUS_TONE: Record<MailStatus, BadgeVariant> = { PENDING: 'info', SENT: 'success', FAILED: 'danger', SKIPPED: 'neutral' }
const KIND_TONE: Record<MailKind, BadgeVariant> = { CAMPAIGN_SEND_FAILED: 'warning', CAMPAIGN_COMPLETED: 'brand' }

/**
 * Tab "Email cảnh báo" (yêu cầu 21/12/2026, mục 4): máy chủ SMTP gửi thư cho người tạo và người duyệt chiến dịch khi có
 * tin gửi lỗi (gom theo khoảng) hoặc chiến dịch hết thời gian chạy; kiểm tra kết nối, gửi thư thử, nhật ký thư.
 */
export function MailSettingsCard() {
  const { t } = useTranslation()
  const query = useMailSettings()
  const save = useSaveMailSettings()
  const test = useTestMailConnection()
  // Bản chỉnh sửa cục bộ; null = đang hiển thị đúng dữ liệu server
  const [edit, setEdit] = React.useState<Form | null>(null)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [testMailOpen, setTestMailOpen] = React.useState(false)
  const [testMailSeq, setTestMailSeq] = React.useState(0)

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
  const testHint = !data.configured ? t('mail.testHintNotConfigured') : dirty ? t('mail.testHintDirty') : null
  const last = data.lastTest

  const setSecurity = (security: MailSecurity) => {
    const port = form.port.trim() === '' || Number(form.port) === DEFAULT_PORT[form.security] ? String(DEFAULT_PORT[security]) : form.port
    set({ security, port })
  }

  const onSave = (e: React.FormEvent) => {
    e.preventDefault()
    setErrors({})
    save.mutate(toInput(form), {
      onSuccess: () => {
        setEdit(null)
        notifyOk(t('notify.action.mailSave'))
      },
      onError: (e) => {
        setErrors(fieldErrors(e))
        notifyFail(t('notify.action.mailSave'), e)
      },
    })
  }

  const onTest = () =>
    test.mutate(undefined, {
      onSuccess: (r) => (r.ok ? toast.success(t('sending.test.OK')) : toast.error(`${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`)),
      onError: (e) => notifyFail(t('notify.action.testConnection'), e),
    })

  return (
    <div className="grid gap-5">
      <Card className="max-w-3xl">
        <CardHeader>
          <div>
            <CardTitle>{t('mail.title')}</CardTitle>
            <CardDescription>{t('mail.desc')}</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form className="grid gap-5" onSubmit={onSave}>
            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('mail.server')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-[minmax(0,1fr)_6.5rem_minmax(0,13rem)]">
                <Field label={t('mail.host')} required error={err('host')}>
                  <Input value={form.host} onChange={(e) => set({ host: e.target.value })} placeholder="smtp.unitel.com.la" className="font-mono" maxLength={255} autoComplete="off" />
                </Field>
                <Field label={t('mail.port')} required error={err('port')}>
                  <Input type="number" inputMode="numeric" min={1} max={65535} value={form.port} onChange={(e) => set({ port: e.target.value })} className="tabular" />
                </Field>
                <Field label={t('mail.security')} error={err('security')}>
                  <Select className="w-full" value={form.security} onValueChange={(v) => setSecurity(v as MailSecurity)} options={MAIL_SECURITIES.map((s) => ({ value: s, label: t(`mail.securityOpt.${s}`) }))} aria-label={t('mail.security')} />
                </Field>
              </div>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('mail.username')} error={err('username')} hint={t('mail.usernameHint')}>
                  <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={255} autoComplete="off" />
                </Field>
                <Field
                  label={t('mail.password')}
                  required={form.username.trim() !== '' && !data.hasPassword}
                  error={err('password')}
                  hint={data.hasPassword && form.username.trim() !== '' ? t('mail.passwordKeep') : undefined}
                >
                  <Input
                    type="password"
                    autoComplete="new-password"
                    value={form.password}
                    maxLength={256}
                    disabled={form.username.trim() === ''}
                    placeholder={data.hasPassword && form.username.trim() !== '' ? t('sending.conn.passwordSaved') : undefined}
                    onChange={(e) => set({ password: e.target.value })}
                  />
                </Field>
              </div>
              <Field label={t('charging.connectTimeout')} error={err('timeoutSeconds')} hint={t('mail.timeoutHint')} className="sm:max-w-sm">
                <Input type="number" inputMode="numeric" min={1} max={120} value={form.timeoutSeconds} onChange={(e) => set({ timeoutSeconds: e.target.value })} placeholder="10" className="tabular" />
              </Field>
            </fieldset>

            <fieldset className="grid gap-3 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('mail.content')}</legend>
              <div className="grid items-start gap-4 sm:grid-cols-2">
                <Field label={t('mail.fromAddress')} required error={err('fromAddress')}>
                  <Input type="email" value={form.fromAddress} onChange={(e) => set({ fromAddress: e.target.value })} placeholder="unicampaign@unitel.com.la" maxLength={255} autoComplete="off" />
                </Field>
                <Field label={t('mail.fromName')} error={err('fromName')}>
                  <Input value={form.fromName} onChange={(e) => set({ fromName: e.target.value })} placeholder="UniCampaign" maxLength={100} />
                </Field>
              </div>
              <div className="grid items-start gap-4 sm:grid-cols-[minmax(0,1fr)_12rem]">
                <Field label={t('mail.appUrl')} error={err('appUrl')} hint={t('mail.appUrlHint')}>
                  <Input type="url" value={form.appUrl} onChange={(e) => set({ appUrl: e.target.value })} placeholder="http://unicampaign.unitel.com.la" className="font-mono" maxLength={500} />
                </Field>
                <Field label={t('mail.language')} error={err('language')}>
                  <Select
                    value={form.language}
                    onValueChange={(v) => set({ language: v as MailLanguage })}
                    options={LANGUAGES.map((l) => ({
                      value: l,
                      label: (
                        <span className="inline-flex items-center gap-2">
                          <Flag lang={l.toLowerCase()} />
                          {t(`langName.${l}`)}
                        </span>
                      ),
                    }))}
                    aria-label={t('mail.language')}
                  />
                </Field>
              </div>
            </fieldset>

            <fieldset className="grid gap-4 rounded-xl border p-4">
              <legend className="px-1 text-xs font-medium text-muted-foreground">{t('mail.alerts')}</legend>
              <label className="flex items-start gap-3 text-sm">
                <Switch checked={form.alertFailure} onCheckedChange={(v) => set({ alertFailure: v })} className="mt-0.5" />
                <span className="min-w-0 flex-1">
                  {t('mail.alertFailure')}
                  <span className="block text-xs text-muted-foreground">{t('mail.alertFailureHint')}</span>
                </span>
              </label>
              <Field label={t('mail.interval')} error={err('failureIntervalMinutes')} hint={t('mail.intervalHint')} className="pl-12 sm:max-w-80">
                <Input
                  type="number"
                  inputMode="numeric"
                  min={5}
                  max={1440}
                  value={form.failureIntervalMinutes}
                  disabled={!form.alertFailure}
                  onChange={(e) => set({ failureIntervalMinutes: e.target.value })}
                  placeholder="60"
                  className="tabular"
                />
              </Field>
              <label className="flex items-start gap-3 text-sm">
                <Switch checked={form.alertCompleted} onCheckedChange={(v) => set({ alertCompleted: v })} className="mt-0.5" />
                <span>
                  {t('mail.alertCompleted')}
                  <span className="block text-xs text-muted-foreground">{t('mail.alertCompletedHint')}</span>
                </span>
              </label>
              <p className="flex items-start gap-2 text-xs text-muted-foreground">
                <Info className="mt-0.5 size-3.5 shrink-0" />
                {t('mail.recipientsNote')}
              </p>
            </fieldset>

            <label className="flex items-start gap-3 text-sm">
              <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
              <span>
                {t('mail.enabled')}
                <span className="block text-xs text-muted-foreground">{t('mail.enabledHint')}</span>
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

      <Card className="max-w-3xl">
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
            <div className="flex flex-wrap gap-2">
              <Button type="button" variant="outline" size="sm" onClick={onTest} disabled={!canTest} loading={test.isPending}>
                <PlugZap />
                {t('sending.conn.test')}
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                disabled={!canTest}
                onClick={() => {
                  setTestMailSeq((n) => n + 1)
                  setTestMailOpen(true)
                }}
              >
                <Send />
                {t('mail.sendTest')}
              </Button>
            </div>
          </div>
          <p className="text-xs text-muted-foreground">{testHint ?? t('mail.testDesc')}</p>
        </CardContent>
      </Card>

      <TestMailDialog key={testMailSeq} open={testMailOpen} onOpenChange={setTestMailOpen} />

      <MailOutboxTable />
    </div>
  )
}

/** Gửi một thư thật tới địa chỉ nhập vào, theo cấu hình đã lưu. */
function TestMailDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const { t } = useTranslation()
  const send = useSendTestMail()
  const [to, setTo] = React.useState('')
  const [error, setError] = React.useState<string | null>(null)

  const submit = () => {
    const addr = to.trim()
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(addr)) {
      setError(t('mail.toInvalid'))
      return
    }
    setError(null)
    send.mutate(addr, {
      onSuccess: (r) => {
        if (r.ok) {
          toast.success(t('mail.testSent', { to: addr }))
          onOpenChange(false)
        } else {
          toast.error(`${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`)
        }
      },
      onError: (e) => {
        const fe = fieldErrors(e)
        if (fe.to) setError(fe.to)
        notifyFail(t('notify.action.mailTest'), e)
      },
    })
  }

  return (
    <FormDialog open={open} onOpenChange={onOpenChange} title={t('mail.sendTestTitle')} description={t('mail.sendTestDesc')} submitLabel={t('mail.sendTestSubmit')} loading={send.isPending} onSubmit={submit}>
      <Field label={t('mail.to')} required error={error}>
        <Input type="email" value={to} onChange={(e) => setTo(e.target.value)} placeholder="ten@unitel.com.la" maxLength={255} autoFocus />
      </Field>
    </FormDialog>
  )
}

/** Nhật ký thư cảnh báo: mới nhất trước, lọc theo trạng thái; bấm một dòng để xem nội dung thư. */
function MailOutboxTable() {
  const { t } = useTranslation()
  const [status, setStatus] = React.useState<MailStatus | ''>('')
  const [page, setPage] = React.useState(0)
  const [size, setSize] = React.useState(10)
  const list = useMailOutbox({ status, page, size })
  const [open, setOpen] = React.useState(false)
  const [shown, setShown] = React.useState<MailOutboxItem | null>(null)

  const columns: Column<MailOutboxItem>[] = [
    { key: 'createdAt', header: t('mail.col.createdAt'), width: '9.5rem', cell: (m) => <span className="text-sm tabular">{fmtDateTime(m.createdAt)}</span> },
    {
      key: 'kind',
      header: t('mail.col.kind'),
      width: '11rem',
      cell: (m) => (
        <Badge variant={KIND_TONE[m.kind]}>
          {m.kind === 'CAMPAIGN_SEND_FAILED' ? <BellRing /> : <MailCheck />}
          {t(`mail.kind.${m.kind}`)}
        </Badge>
      ),
    },
    {
      key: 'subject',
      header: t('mail.col.subject'),
      cell: (m) => (
        <div className="min-w-0">
          <p className="truncate text-sm font-medium" title={m.subject}>
            {m.subject}
          </p>
          <p className="truncate text-xs text-muted-foreground" title={m.recipients.join(', ')}>
            {m.recipients.length ? m.recipients.join(', ') : t('mail.noRecipients')}
          </p>
        </div>
      ),
    },
    {
      key: 'status',
      header: t('common.status'),
      width: '13rem',
      cell: (m) => (
        <div className="grid justify-items-start gap-0.5">
          <StatusDot variant={STATUS_TONE[m.status]}>{t(`mail.status.${m.status}`)}</StatusDot>
          {m.status === 'SENT' && m.sentAt && <span className="text-xs text-muted-foreground tabular">{fmtDateTime(m.sentAt)}</span>}
          {m.status === 'PENDING' && m.attempts > 0 && m.nextAt && <span className="text-xs text-muted-foreground tabular">{t('mail.retryAt', { n: m.attempts, at: fmtDateTime(m.nextAt) })}</span>}
          {m.lastError && m.status !== 'SENT' && (
            <span className="line-clamp-2 text-xs text-danger" title={m.lastError}>
              {m.lastError}
            </span>
          )}
        </div>
      ),
    },
  ]

  return (
    <>
      <DataTable
        className="max-w-5xl"
        fixed
        toolbar={
          <>
            <div className="flex min-w-0 flex-1 items-start gap-3">
              <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-600 dark:bg-brand-500/15">
                <Mail className="size-4" />
              </span>
              <div className="min-w-0">
                <h3 className="font-semibold">{t('mail.outbox')}</h3>
                <p className="text-sm text-muted-foreground">{t('mail.outboxDesc')}</p>
              </div>
            </div>
            <Select
              className="w-40"
              value={status}
              onValueChange={(v) => {
                setStatus(v as MailStatus | '')
                setPage(0)
              }}
              allLabel={t('common.allStatus')}
              options={MAIL_STATUSES.map((s) => ({ value: s, label: t(`mail.status.${s}`) }))}
              aria-label={t('common.status')}
            />
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(m) => m.id}
        loading={list.isLoading}
        error={list.error ? errorMessage(list.error) : undefined}
        empty={t('mail.outboxEmpty')}
        meta={list.data?.meta}
        onPageChange={setPage}
        onPageSizeChange={(s) => {
          setSize(s)
          setPage(0)
        }}
        onRowClick={(m) => {
          setShown(m)
          setOpen(true)
        }}
      />
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="max-w-2xl">
          {shown && (
            <>
              <DialogHeader>
                <DialogTitle className="break-words">{shown.subject}</DialogTitle>
                <DialogDescription className="break-words">
                  {t('mail.toLine', { to: shown.recipients.join(', ') || '—' })}
                  {shown.failedCount != null && ` · ${t('mail.failedCount', { n: fmtNumber(shown.failedCount) })}`}
                </DialogDescription>
              </DialogHeader>
              <pre className="max-h-[60vh] overflow-auto rounded-lg bg-muted p-4 font-sans text-sm whitespace-pre-wrap">{shown.body}</pre>
            </>
          )}
        </DialogContent>
      </Dialog>
    </>
  )
}
