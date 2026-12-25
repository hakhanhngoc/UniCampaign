import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { AlertTriangle, Ban, CheckCircle2, CircleDashed, FileCode, Globe, Hash, Info, LayoutGrid, ListChecks, MessageCircle, PlugZap, Send, Server, Tag, Trash2, XCircle } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { ConnectionTestResult, NotificationSettings, SenderChannel, SenderNumber, SenderTestSendResult } from '@/api/types'
import { useNotificationSettings, useSaveSender, useSenderNumber, useTestSendSender, useTestSenderConnection } from '@/features/campaign/api'
import { useAdminWorkspaces } from '@/features/workspace/api'
import { Field } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogDescription, DialogTitle, SheetContent } from '@/components/ui/dialog'
import { Input, Textarea } from '@/components/ui/input'
import { Checkbox, RadioCard, RadioGroup, Skeleton, Switch, Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { WhatsAppTemplatesSection, WhatsAppTestSendSection, WhatsAppWebhookSection } from './WhatsAppTools'
import { formFromSender, formToInput, hasConnection, PROTOCOLS, SILENT_MODES, tabOfField, WA_API_URL_DEFAULT, type SenderForm, type SenderTab, type SilentMode } from './senderForm'

const TABS: SenderTab[] = ['info', 'connection', 'scope', 'policy']

/**
 * Drawer thêm / sửa một đầu số: Thông tin · Kết nối · Phạm vi · Chính sách. Mỗi bản ghi một kênh (V19): SMS có kết nối
 * gateway, WhatsApp có kết nối ADA WhatsApp Business API, USSD không có tab Kết nối.
 * `target` = 'new' khi tạo mới (kênh = `channel`, tab con đang mở). Nội dung chỉ mount khi có target; `seq` đổi mỗi lần
 * mở để form khởi tạo lại.
 */
export function SenderSheet({
  open,
  onOpenChange,
  target,
  channel,
  seq,
  onCreated,
  onDelete,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  target: SenderNumber | 'new' | null
  channel: SenderChannel
  seq: number
  onCreated: (s: SenderNumber) => void
  onDelete: (s: SenderNumber) => void
}) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <SheetContent className="max-w-2xl">
        {target && (
          <SenderEditor
            key={`${seq}-${target === 'new' ? 'new' : target.id}`}
            initial={target === 'new' ? null : target}
            channel={channel}
            onClose={() => onOpenChange(false)}
            onCreated={onCreated}
            onDelete={onDelete}
          />
        )}
      </SheetContent>
    </Dialog>
  )
}

function SenderEditor({
  initial,
  channel,
  onClose,
  onCreated,
  onDelete,
}: {
  initial: SenderNumber | null
  channel: SenderChannel
  onClose: () => void
  onCreated: (s: SenderNumber) => void
  onDelete: (s: SenderNumber) => void
}) {
  const { t } = useTranslation()
  const creating = initial == null
  // Dữ liệu mới nhất (kết quả kiểm tra, đã gửi hôm nay…) — form vẫn giữ bản đang sửa
  const live = useSenderNumber(initial?.id).data ?? initial
  const global = useNotificationSettings().data
  const save = useSaveSender()
  const test = useTestSenderConnection()
  const [base, setBase] = React.useState<SenderForm>(() => formFromSender(initial, channel))
  const [form, setForm] = React.useState<SenderForm>(base)
  const [tab, setTab] = React.useState<SenderTab>('info')
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const dirty = JSON.stringify(form) !== JSON.stringify(base)
  const set = (patch: Partial<SenderForm>) => setForm((f) => ({ ...f, ...patch }))
  const err = (field: string) => errors[field] ?? null
  const tabHasError = (tb: SenderTab) => Object.keys(errors).some((f) => tabOfField(f) === tb)
  const tabs = hasConnection(form.channel) ? TABS : TABS.filter((tb) => tb !== 'connection')
  const wa = live?.whatsapp
  const configured = form.channel === 'WHATSAPP' ? !!wa?.email && wa.hasPassword : !!live?.gateway && live.gateway.protocol !== 'NONE'
  const newTitle = { SMS: t('sending.sheet.newTitleSms'), USSD: t('sending.sheet.newTitleUssd'), WHATSAPP: t('sending.sheet.newTitleWhatsapp') }[form.channel]

  const submit = () =>
    save.mutate(
      { id: initial?.id, body: formToInput(form) },
      {
        onSuccess: (s) => {
          notifyOk(creating ? t('notify.action.senderCreate') : t('notify.action.senderUpdate'), s.code)
          setErrors({})
          if (creating) {
            onCreated(s)
            return
          }
          const next = formFromSender(s, s.channel)
          setBase(next)
          setForm(next)
        },
        onError: (e) => {
          if (e instanceof ApiError && e.errors.length) {
            setErrors(Object.fromEntries(e.errors.map((x) => [x.field, x.message])))
            setTab(tabOfField(e.errors[0].field))
          }
          notifyFail(creating ? t('notify.action.senderCreate') : t('notify.action.senderUpdate'), e)
        },
      },
    )

  return (
    <form
      className="flex h-full min-h-0 flex-col"
      onSubmit={(e) => {
        e.preventDefault()
        submit()
      }}
    >
      <header className="flex items-center gap-3 border-b px-6 py-5 pr-14">
        <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-accent text-accent-foreground">
          {form.channel === 'WHATSAPP' ? <MessageCircle className="size-5" /> : form.kind === 'BRANDNAME' ? <Tag className="size-5" /> : <Hash className="size-5" />}
        </span>
        <div className="min-w-0 flex-1">
          <DialogTitle className={cn('truncate', !creating && 'font-mono')}>{creating ? newTitle : live?.code}</DialogTitle>
          <DialogDescription className="truncate">
            {creating ? t('sending.sheet.newDesc') : live?.description || t(`sending.kind.${live?.kind ?? 'SHORTCODE'}`)}
          </DialogDescription>
        </div>
        <Badge variant="outline" data-testid="sender-channel">
          {t(`channel.${form.channel}`)}
        </Badge>
        {!creating && live && <Badge variant={live.enabled ? 'success' : 'neutral'}>{t(live.enabled ? 'sending.status.enabled' : 'sending.status.disabled')}</Badge>}
      </header>

      <Tabs value={tab} onValueChange={(v) => setTab(v as SenderTab)} className="flex min-h-0 flex-1 flex-col">
        <div className="px-6 pt-3">
          <TabsList variant="underline" className="overflow-x-auto scrollbar-thin">
            {tabs.map((tb) => (
              <TabsTrigger key={tb} value={tb}>
                {t(`sending.sheet.tab.${tb}`)}
                {tabHasError(tb) && <span className="size-1.5 rounded-full bg-danger" aria-hidden />}
              </TabsTrigger>
            ))}
          </TabsList>
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto px-6 py-5 scrollbar-thin">
          <TabsContent value="info" className="grid gap-5">
            <InfoTab form={form} set={set} err={err} live={live} />
          </TabsContent>
          {hasConnection(form.channel) && (
            <TabsContent value="connection" className="grid gap-5">
              <ConnectionTab
                form={form}
                set={set}
                err={err}
                live={live}
                canTest={!creating && !dirty && configured}
                testHint={
                  creating
                    ? t('sending.conn.testCreateFirst')
                    : dirty
                      ? t('sending.conn.testSaveFirst')
                      : !configured && form.channel === 'WHATSAPP'
                        ? t('sending.wa.testNeedConfig')
                        : null
                }
                testing={test.isPending}
                onTest={() =>
                  live &&
                  test.mutate(live.id, {
                    onSuccess: (r) => {
                      const msg = `${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`
                      if (r.ok) toast.success(msg)
                      else toast.error(msg)
                    },
                    onError: (e) => notifyFail(t('notify.action.testConnection'), e),
                  })
                }
              />
            </TabsContent>
          )}
          <TabsContent value="scope" className="grid gap-5">
            <ScopeTab form={form} set={set} err={err} />
          </TabsContent>
          <TabsContent value="policy" className="grid gap-5">
            <PolicyTab form={form} set={set} err={err} global={global} />
          </TabsContent>
        </div>
      </Tabs>

      <footer className="flex flex-wrap items-center gap-2 border-t px-6 py-4">
        {!creating && live && (
          <Button type="button" variant="ghost" className="text-danger hover:bg-danger-soft hover:text-danger" onClick={() => onDelete(live)}>
            <Trash2 />
            {t('common.delete')}
          </Button>
        )}
        {!creating && dirty && <span className="text-xs text-muted-foreground">{t('sending.sheet.unsaved')}</span>}
        <div className="ml-auto flex gap-2">
          <Button type="button" variant="outline" onClick={onClose} disabled={save.isPending}>
            {t('common.cancel')}
          </Button>
          <Button type="submit" loading={save.isPending} disabled={!creating && !dirty}>
            {creating ? newTitle : t('common.save')}
          </Button>
        </div>
      </footer>
    </form>
  )
}

type TabProps = { form: SenderForm; set: (p: Partial<SenderForm>) => void; err: (field: string) => string | null }

// ───────────── Thông tin ─────────────
function InfoTab({ form, set, err, live }: TabProps & { live: SenderNumber | null }) {
  const { t } = useTranslation()
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t('sending.code')} required error={err('code')} hint={t('sending.codeHint')}>
          <Input value={form.code} onChange={(e) => set({ code: e.target.value })} className="font-mono" maxLength={32} required autoFocus={!live} />
        </Field>
        {form.channel === 'SMS' ? (
          <Field label={t('sending.kindLabel')} error={err('kind')}>
            <Select
              value={form.kind}
              onValueChange={(v) => set({ kind: v as SenderForm['kind'] })}
              options={(['SHORTCODE', 'BRANDNAME'] as const).map((k) => ({ value: k, label: t(`sending.kind.${k}`) }))}
            />
          </Field>
        ) : (
          <Field label={t('sending.kindLabel')} hint={form.channel === 'USSD' ? t('sending.kindFixedUssd') : t('sending.kindFixedWhatsapp')}>
            <Input value={t(`sending.kind.${form.kind}`)} readOnly disabled data-testid="sender-kind-fixed" />
          </Field>
        )}
      </div>
      <Field label={t('sending.description')} error={err('description')}>
        <Input value={form.description} onChange={(e) => set({ description: e.target.value })} maxLength={255} />
      </Field>
      <Field label={t('sending.channelLabel')} error={err('channel')} hint={t('sending.channelFixedHint')}>
        <Input value={t(`channel.${form.channel}`)} readOnly disabled className="sm:max-w-60" />
      </Field>
      {form.channel === 'USSD' && (
        <p className="flex items-start gap-2 rounded-xl bg-muted/50 p-4 text-sm text-muted-foreground" data-testid="ussd-no-connection">
          <Info className="mt-0.5 size-4 shrink-0" />
          {t('sending.ussdNoConn')}
        </p>
      )}
      <label className="flex items-start gap-3 rounded-xl border p-4">
        <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
        <span className="grid gap-1">
          <span className="text-sm font-medium">{t('sending.enabledLabel')}</span>
          <span className="text-xs text-muted-foreground">{t('sending.enabledHint')}</span>
        </span>
      </label>
      {live && (
        <dl className="grid grid-cols-[9rem_1fr] gap-x-4 gap-y-2.5 rounded-xl bg-muted/50 p-4 text-sm">
          <dt className="text-muted-foreground">{t('sending.sentToday')}</dt>
          <dd className="tabular">
            {fmtNumber(live.sentToday)} / {live.policy.dailyLimit != null ? fmtNumber(live.policy.dailyLimit) : t('sending.unlimited')}
          </dd>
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
        </dl>
      )}
    </>
  )
}

// ───────────── Kết nối ─────────────
const PROTOCOL_ICON = { NONE: Ban, SMPP: Server, HTTP: Globe, SOAP: FileCode } as const
/** Chuẩn SMPP 3.4: mật khẩu ≤ 8 ký tự. BE nhận tới 64 vì SMSC Unitel cấp mật khẩu dài hơn — chỉ cảnh báo. */
const SMPP_SPEC_PASSWORD = 8

function ConnectionTab({
  form,
  set,
  err,
  live,
  canTest,
  testHint,
  testing,
  onTest,
}: TabProps & { live: SenderNumber | null; canTest: boolean; testHint: string | null; testing: boolean; onTest: () => void }) {
  const { t } = useTranslation()
  if (form.channel === 'WHATSAPP') {
    return <WhatsAppConnection form={form} set={set} err={err} live={live} canTest={canTest} testHint={testHint} testing={testing} onTest={onTest} />
  }
  const hasPassword = !!live?.gateway?.hasPassword
  const last = live?.gateway?.lastTest ?? null
  return (
    <>
      <RadioGroup value={form.protocol} onValueChange={(v) => set({ protocol: v as SenderForm['protocol'] })} className="grid gap-3 sm:grid-cols-2">
        {PROTOCOLS.map((p) => (
          <RadioCard key={p} value={p} icon={React.createElement(PROTOCOL_ICON[p], { className: 'size-5' })} title={t(`sending.protocol.${p}`)} description={t(`sending.protocol.${p}_desc`)} className="p-3" />
        ))}
      </RadioGroup>
      {err('gateway.protocol') && <p className="text-xs text-danger">{err('gateway.protocol')}</p>}

      {form.protocol === 'SMPP' && (
        <div className="grid gap-4 sm:grid-cols-[1fr_8rem]">
          <Field label={t('sending.conn.host')} required error={err('gateway.host')}>
            <Input value={form.host} onChange={(e) => set({ host: e.target.value })} placeholder="smsc.unitel.com.la" className="font-mono" maxLength={255} />
          </Field>
          <Field label={t('sending.conn.port')} required error={err('gateway.port')}>
            <Input type="number" inputMode="numeric" min={1} max={65535} value={form.port} onChange={(e) => set({ port: e.target.value })} className="tabular" />
          </Field>
          <Field label={t('sending.conn.systemId')} required error={err('gateway.username')} hint={t('sending.conn.systemIdHint')}>
            <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={15} autoComplete="off" />
          </Field>
          <Field label={t('sending.conn.systemType')} error={err('gateway.systemType')}>
            <Input value={form.systemType} onChange={(e) => set({ systemType: e.target.value })} className="font-mono" maxLength={12} />
          </Field>
          <PasswordField
            form={form}
            set={set}
            err={err}
            hasPassword={hasPassword}
            label={t('sending.conn.password')}
            hint={form.password.length > SMPP_SPEC_PASSWORD ? <span className="text-warning">{t('sending.conn.smppPasswordLong')}</span> : t('sending.conn.smppPasswordHint')}
            maxLength={64}
          />
          <TpsField form={form} set={set} err={err} />
        </div>
      )}
      {form.protocol === 'HTTP' && (
        <div className="grid gap-4 sm:grid-cols-[1fr_8rem]">
          <Field label={t('sending.conn.url')} required error={err('gateway.url')} className="sm:col-span-2">
            <Input type="url" value={form.url} onChange={(e) => set({ url: e.target.value })} placeholder="https://sms-api.example.com/send" className="font-mono" maxLength={1000} />
          </Field>
          <Field label={t('sending.conn.username')} error={err('gateway.username')} className="sm:col-span-2">
            <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={128} autoComplete="off" />
          </Field>
          <PasswordField form={form} set={set} err={err} hasPassword={hasPassword} label={t('sending.conn.token')} maxLength={256} />
          <TpsField form={form} set={set} err={err} />
        </div>
      )}
      {form.protocol === 'SOAP' && (
        <div className="grid gap-4">
          <Field label={t('sending.conn.soapUrl')} required error={err('gateway.url')} hint={t('sending.conn.soapUrlHint')}>
            <Input type="url" value={form.url} onChange={(e) => set({ url: e.target.value })} placeholder="http://smsgw.example.com/vasp/Service.asmx" className="font-mono" maxLength={1000} />
          </Field>
          <div className="grid items-start gap-4 sm:grid-cols-2">
            <Field label={t('sending.conn.username')} required error={err('gateway.username')}>
              <Input value={form.username} onChange={(e) => set({ username: e.target.value })} className="font-mono" maxLength={128} autoComplete="off" />
            </Field>
            <PasswordField form={form} set={set} err={err} hasPassword={hasPassword} label={t('sending.conn.password')} maxLength={256} />
          </div>
          {/* Các phần tử của sendMT, đúng tên như request gateway */}
          <fieldset className="grid gap-3 rounded-xl border p-4">
            <legend className="px-1 text-xs font-medium text-muted-foreground">{t('sending.conn.sendMtParams')}</legend>
            <div className="grid items-start gap-4 sm:grid-cols-[7rem_1fr_7rem]">
              <Field label={t('sending.conn.sessionId')} error={err('gateway.sessionId')} hint={t('sending.conn.sessionIdHint')}>
                <Input value={form.sessionId} onChange={(e) => set({ sessionId: e.target.value })} inputMode="numeric" placeholder="0" className="font-mono tabular" maxLength={19} autoComplete="off" />
              </Field>
              <Field label={t('sending.conn.serviceId')} required error={err('gateway.serviceId')} hint={t('sending.conn.serviceIdHint')}>
                <Input value={form.serviceId} onChange={(e) => set({ serviceId: e.target.value })} className="font-mono" maxLength={64} autoComplete="off" />
              </Field>
              <Field label={t('sending.conn.mtStatus')} error={err('gateway.mtStatus')} hint={t('sending.conn.mtStatusHint')}>
                <Input value={form.mtStatus} onChange={(e) => set({ mtStatus: e.target.value })} inputMode="numeric" placeholder="1" className="font-mono tabular" maxLength={9} autoComplete="off" />
              </Field>
            </div>
            <p className="text-xs text-muted-foreground">{t('sending.conn.contentTypeNote')}</p>
          </fieldset>
          <div className="sm:max-w-60">
            <TpsField form={form} set={set} err={err} />
          </div>
        </div>
      )}
      {form.protocol === 'NONE' && (
        <p className="rounded-xl bg-muted/50 p-4 text-sm text-muted-foreground">{t('sending.conn.noneNote')}</p>
      )}

      {(form.protocol !== 'NONE' || last) && <LastTestSection last={last} canTest={canTest} testHint={testHint} testing={testing} onTest={onTest} />}
      {form.protocol === 'SOAP' && <TestSendSection live={live} canSend={canTest && live?.gateway?.protocol === 'SOAP'} hint={testHint} />}
      <p className="flex items-start gap-2 text-xs text-muted-foreground">
        <Info className="mt-0.5 size-3.5 shrink-0" />
        {t('sending.conn.simulatedNote')}
      </p>
    </>
  )
}

/** Kết quả kiểm tra kết nối gần nhất + nút kiểm tra (SMS gateway và WhatsApp ADA dùng chung). */
function LastTestSection({
  last,
  canTest,
  testHint,
  testing,
  onTest,
}: {
  last: ConnectionTestResult | null
  canTest: boolean
  testHint: string | null
  testing: boolean
  onTest: () => void
}) {
  const { t } = useTranslation()
  return (
    <section className="grid gap-3 rounded-xl border p-4">
      <div className="flex flex-wrap items-center gap-3">
        <div className="min-w-0 flex-1">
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
        <Button type="button" variant="outline" size="sm" onClick={onTest} disabled={!canTest} loading={testing}>
          <PlugZap />
          {t('sending.conn.test')}
        </Button>
      </div>
      {testHint && <p className="text-xs text-muted-foreground">{testHint}</p>}
    </section>
  )
}

/** ADA WhatsApp Business API: địa chỉ API, email + mật khẩu đăng nhập ADA (lưu mã hoá), số gửi đi, WABA ID. */
function WhatsAppConnection({
  form,
  set,
  err,
  live,
  canTest,
  testHint,
  testing,
  onTest,
}: TabProps & { live: SenderNumber | null; canTest: boolean; testHint: string | null; testing: boolean; onTest: () => void }) {
  const { t } = useTranslation()
  const wa = live?.whatsapp ?? null
  return (
    <>
      <p className="flex items-start gap-2 rounded-xl bg-info-soft p-4 text-sm text-info">
        <MessageCircle className="mt-0.5 size-4 shrink-0" />
        {t('sending.wa.intro')}
      </p>
      <div className="grid items-start gap-4 sm:grid-cols-2">
        <Field label={t('sending.wa.apiUrl')} error={err('whatsapp.apiUrl')} hint={t('sending.wa.apiUrlHint')} className="sm:col-span-2">
          <Input value={form.waApiUrl} onChange={(e) => set({ waApiUrl: e.target.value })} placeholder={WA_API_URL_DEFAULT} className="font-mono" maxLength={500} autoComplete="off" />
        </Field>
        <Field label={t('sending.wa.email')} error={err('whatsapp.email')}>
          <Input type="email" value={form.waEmail} onChange={(e) => set({ waEmail: e.target.value })} maxLength={254} autoComplete="off" />
        </Field>
        <SecretField
          label={t('sending.wa.password')}
          hint={t('sending.wa.passwordHint')}
          error={err('whatsapp.password')}
          value={form.waPassword}
          onChange={(v) => set({ waPassword: v })}
          saved={!!wa?.hasPassword}
          clearing={form.waClearPassword}
          onClearing={(v) => set({ waClearPassword: v, waPassword: v ? '' : form.waPassword })}
          clearLabel={t('sending.wa.clearPassword')}
          willClearLabel={t('sending.wa.passwordWillClear')}
          maxLength={256}
        />
        <Field label={t('sending.wa.fromNumber')} error={err('whatsapp.fromNumber')} hint={t('sending.wa.fromNumberHint')}>
          <Input value={form.waFromNumber} onChange={(e) => set({ waFromNumber: e.target.value })} inputMode="numeric" className="font-mono tabular" maxLength={15} autoComplete="off" />
        </Field>
        <Field label={t('sending.wa.businessAccountId')} error={err('whatsapp.businessAccountId')} hint={t('sending.wa.businessAccountIdHint')}>
          <Input value={form.waBusinessAccountId} onChange={(e) => set({ waBusinessAccountId: e.target.value })} inputMode="numeric" className="font-mono tabular" maxLength={32} autoComplete="off" />
        </Field>
      </div>
      <p className="text-xs text-muted-foreground">{t('sending.wa.notConfiguredNote')}</p>
      <LastTestSection last={wa?.lastTest ?? null} canTest={canTest} testHint={testHint} testing={testing} onTest={onTest} />
      <p className="flex items-start gap-2 text-xs text-muted-foreground">
        <Info className="mt-0.5 size-3.5 shrink-0" />
        {t('sending.wa.testNote')}
      </p>
      <WhatsAppTestSendSection live={live} canUse={canTest} hint={testHint} />
      <WhatsAppWebhookSection token={wa?.webhookToken} />
      <WhatsAppTemplatesSection live={live} canUse={canTest} hint={testHint} />
    </>
  )
}

/** Độ dài tối đa nội dung tin thử — khớp `SenderNumberService.TEST_SEND_MAX` (3 tin SMS ghép). */
const TEST_SEND_MAX = 459

/** Gửi một tin thật qua sendMT để kiểm tra tài khoản / ServiceId / brandname — WSDL không kiểm tra được những thứ đó. */
function TestSendSection({ live, canSend, hint }: { live: SenderNumber | null; canSend: boolean; hint: string | null }) {
  const { t } = useTranslation()
  const send = useTestSendSender()
  const [isdn, setIsdn] = React.useState('')
  const [content, setContent] = React.useState('')
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [result, setResult] = React.useState<SenderTestSendResult | null>(null)
  const ready = canSend && isdn.trim() !== '' && content.trim() !== '' && content.length <= TEST_SEND_MAX

  const submit = () => {
    if (!live || !ready) return
    setErrors({})
    send.mutate(
      { id: live.id, isdn: isdn.trim(), content },
      {
        onSuccess: (r) => {
          setResult(r)
          const msg = `${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`
          if (r.ok) toast.success(t('sending.testSend.sent', { receiver: r.receiver }))
          else toast.error(msg)
        },
        onError: (e) => {
          if (e instanceof ApiError && e.errors.length) setErrors(Object.fromEntries(e.errors.map((x) => [x.field, x.message])))
          notifyFail(t('notify.action.testSend'), e)
        },
      },
    )
  }

  return (
    <section className="grid gap-4 rounded-xl border p-4">
      <div>
        <h4 className="text-sm font-semibold">{t('sending.testSend.title')}</h4>
        <p className="mt-1 text-xs text-muted-foreground">{t('sending.testSend.desc')}</p>
      </div>
      <Field label={t('sending.testSend.isdn')} required error={errors.isdn ?? null} hint={t('sending.testSend.isdnHint')}>
        <Input value={isdn} onChange={(e) => setIsdn(e.target.value)} inputMode="tel" className="font-mono sm:max-w-60" maxLength={32} autoComplete="off" disabled={!canSend} />
      </Field>
      <Field
        label={
          <span className="flex w-full items-center justify-between gap-2">
            {/* dấu * đặt cạnh nhãn — `required` của Field sẽ đặt nó sau bộ đếm */}
            <span className="flex items-center gap-1.5">
              {t('sending.testSend.content')}
              <span className="text-brand-600">*</span>
            </span>
            <span className={cn('text-xs font-normal tabular', content.length > TEST_SEND_MAX ? 'text-danger' : 'text-muted-foreground')}>
              {content.length}/{TEST_SEND_MAX}
            </span>
          </span>
        }
        error={errors.content ?? null}
      >
        <Textarea value={content} onChange={(e) => setContent(e.target.value)} rows={3} disabled={!canSend} />
      </Field>
      {errors['gateway.protocol'] && <p className="text-xs text-danger">{errors['gateway.protocol']}</p>}
      <p className="flex items-start gap-2 rounded-lg bg-warning-soft p-3 text-xs text-warning">
        <AlertTriangle className="mt-0.5 size-3.5 shrink-0" />
        {t('sending.testSend.warn')}
      </p>
      <div className="flex flex-wrap items-center gap-3">
        <Button type="button" variant="outline" size="sm" onClick={submit} disabled={!ready} loading={send.isPending}>
          <Send />
          {t('sending.testSend.send')}
        </Button>
        {!canSend && hint && <span className="text-xs text-muted-foreground">{hint}</span>}
      </div>
      {result && (
        <p className={cn('flex items-start gap-1.5 text-sm', result.ok ? 'text-success' : 'text-danger')}>
          {result.ok ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" /> : <XCircle className="mt-0.5 size-4 shrink-0" />}
          <span>
            {t(`sending.test.${result.code}`)}
            {result.detail && <span className="text-muted-foreground"> — {result.detail}</span>}
            <span className="block text-xs text-muted-foreground tabular">
              {fmtDateTime(result.sentAt)} · <span className="font-mono">{result.receiver}</span>
              {result.latencyMs != null && ` · ${t('sending.conn.latency', { ms: result.latencyMs })}`}
            </span>
          </span>
        </p>
      )}
    </section>
  )
}

function PasswordField({
  form,
  set,
  err,
  hasPassword,
  label,
  hint,
  maxLength,
}: TabProps & { hasPassword: boolean; label: string; hint?: React.ReactNode; maxLength: number }) {
  const { t } = useTranslation()
  return (
    <SecretField
      label={label}
      hint={hint}
      error={err('gateway.password')}
      value={form.password}
      onChange={(v) => set({ password: v })}
      saved={hasPassword}
      clearing={form.clearPassword}
      onClearing={(v) => set({ clearPassword: v, password: v ? '' : form.password })}
      clearLabel={t('sending.conn.clearPassword')}
      willClearLabel={t('sending.conn.passwordWillClear')}
      maxLength={maxLength}
    />
  )
}

/** Ô bí mật không bao giờ hiện lại: bỏ trống = giữ giá trị đã lưu; có nút xoá / hoàn tác khi đã lưu. */
function SecretField({
  label,
  hint,
  error,
  value,
  onChange,
  saved,
  clearing,
  onClearing,
  clearLabel,
  willClearLabel,
  maxLength,
}: {
  label: string
  hint?: React.ReactNode
  error: string | null
  value: string
  onChange: (v: string) => void
  saved: boolean
  clearing: boolean
  onClearing: (v: boolean) => void
  clearLabel: string
  willClearLabel: string
  maxLength: number
}) {
  const { t } = useTranslation()
  return (
    <Field label={label} error={error} hint={hint}>
      <Input
        type="password"
        autoComplete="new-password"
        value={value}
        maxLength={maxLength}
        disabled={clearing}
        placeholder={saved && !clearing ? t('sending.conn.passwordSaved') : undefined}
        onChange={(e) => onChange(e.target.value)}
      />
      {saved && (
        <span className="text-xs">
          {clearing ? (
            <>
              <span className="text-warning">{willClearLabel}</span>{' '}
              <button type="button" className="font-medium text-brand-600 hover:underline" onClick={() => onClearing(false)}>
                {t('sending.conn.undo')}
              </button>
            </>
          ) : (
            <button type="button" className="font-medium text-danger hover:underline" onClick={() => onClearing(true)}>
              {clearLabel}
            </button>
          )}
        </span>
      )}
    </Field>
  )
}

function TpsField({ form, set, err }: TabProps) {
  const { t } = useTranslation()
  return (
    <Field label={t('sending.conn.tps')} error={err('gateway.tps')} hint={t('sending.conn.tpsHint')}>
      <Input type="number" inputMode="numeric" min={1} max={10000} value={form.tps} onChange={(e) => set({ tps: e.target.value })} placeholder="∞" className="tabular" />
    </Field>
  )
}

// ───────────── Phạm vi ─────────────
function ScopeTab({ form, set, err }: TabProps) {
  const { t } = useTranslation()
  const workspaces = useAdminWorkspaces({ page: 0, size: 200 })
  const items = workspaces.data?.items ?? []
  return (
    <>
      <RadioGroup value={form.allWorkspaces ? 'all' : 'selected'} onValueChange={(v) => set({ allWorkspaces: v === 'all' })} className="grid gap-3 sm:grid-cols-2">
        <RadioCard value="all" icon={<LayoutGrid className="size-5" />} title={t('sending.scope.all')} description={t('sending.scope.all_desc')} />
        <RadioCard value="selected" icon={<ListChecks className="size-5" />} title={t('sending.scope.selected')} description={t('sending.scope.selected_desc')} />
      </RadioGroup>
      {!form.allWorkspaces && (
        <Field
          label={
            <span className="flex w-full items-center justify-between gap-2">
              {t('sending.scope.pick')}
              <span className="text-xs font-normal text-muted-foreground">{t('sending.scope.selectedCount', { count: form.workspaceIds.length })}</span>
            </span>
          }
          error={err('workspaceIds')}
        >
          {workspaces.isLoading ? (
            <Skeleton className="h-40" />
          ) : items.length === 0 ? (
            <p className="rounded-xl border p-4 text-sm text-muted-foreground">{t('sending.scope.empty')}</p>
          ) : (
            <ul className="max-h-80 divide-y overflow-y-auto rounded-xl border scrollbar-thin">
              {items.map((w) => (
                <li key={w.id}>
                  <label className="flex cursor-pointer items-center gap-3 px-4 py-2.5 hover:bg-muted/50">
                    <Checkbox
                      checked={form.workspaceIds.includes(w.id)}
                      onCheckedChange={(v) => set({ workspaceIds: v ? [...form.workspaceIds, w.id] : form.workspaceIds.filter((x) => x !== w.id) })}
                    />
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-medium">{w.name}</span>
                      <span className="block font-mono text-xs text-muted-foreground">{w.code}</span>
                    </span>
                    {w.status !== 'ACTIVE' && <Badge variant="warning">{t(`activeStatus.${w.status}`)}</Badge>}
                  </label>
                </li>
              ))}
            </ul>
          )}
        </Field>
      )}
    </>
  )
}

// ───────────── Chính sách ─────────────
function PolicyTab({ form, set, err, global }: TabProps & { global: NotificationSettings | undefined }) {
  const { t } = useTranslation()
  const globalSilent = !global ? '…' : global.silentHoursEnabled ? `${global.silentFrom}–${global.silentTo}` : t('sending.pol.globalSilentOff')
  return (
    <>
      <p className="flex items-start gap-2 rounded-xl bg-info-soft p-4 text-sm text-info">
        <Info className="mt-0.5 size-4 shrink-0" />
        {t('sending.pol.note')}
      </p>
      <div className="grid gap-4 sm:grid-cols-2">
        <OverrideNumber
          label={t('sending.retryMax')}
          on={form.retryOn}
          onToggle={(v) => set({ retryOn: v, retryMax: v && form.retryMax === '' ? String(global?.retryMaxAttempts ?? 3) : form.retryMax })}
          value={form.retryMax}
          onChange={(v) => set({ retryMax: v })}
          inherited={global?.retryMaxAttempts}
          min={0}
          max={10}
          error={err('policy.retryMaxAttempts')}
        />
        <OverrideNumber
          label={t('sending.retryInterval')}
          on={form.intervalOn}
          onToggle={(v) => set({ intervalOn: v, retryInterval: v && form.retryInterval === '' ? String(global?.retryIntervalMinutes ?? 30) : form.retryInterval })}
          value={form.retryInterval}
          onChange={(v) => set({ retryInterval: v })}
          inherited={global?.retryIntervalMinutes}
          min={1}
          max={1440}
          error={err('policy.retryIntervalMinutes')}
        />
      </div>
      <section className="grid gap-4 border-t pt-5">
        <Field label={t('campaign.wizard.silent')}>
          <Select
            value={form.silentMode}
            onValueChange={(v) => set({ silentMode: v as SilentMode })}
            options={SILENT_MODES.map((m) => ({ value: m, label: m === 'INHERIT' ? `${t('sending.pol.silentMode.INHERIT')} (${globalSilent})` : t(`sending.pol.silentMode.${m}`) }))}
          />
        </Field>
        {form.silentMode === 'CUSTOM' && (
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label={t('common.from')} error={err('policy.silentFrom')}>
              <Input type="time" value={form.silentFrom} onChange={(e) => set({ silentFrom: e.target.value })} />
            </Field>
            <Field label={t('common.to')} error={err('policy.silentTo')}>
              <Input type="time" value={form.silentTo} onChange={(e) => set({ silentTo: e.target.value })} />
            </Field>
          </div>
        )}
        {form.silentMode === 'OFF' && <p className="text-xs text-warning">{t('sending.pol.silentOffWarn')}</p>}
      </section>
      <section className="grid gap-4 border-t pt-5">
        <Field label={t('sending.pol.dailyLimit')} error={err('policy.dailyLimit')} hint={t('sending.pol.dailyLimitHint')}>
          <Input
            type="number"
            inputMode="numeric"
            min={1}
            value={form.dailyLimit}
            onChange={(e) => set({ dailyLimit: e.target.value })}
            placeholder={t('sending.unlimited')}
            className="tabular sm:max-w-60"
          />
        </Field>
      </section>
    </>
  )
}

function OverrideNumber({
  label,
  on,
  onToggle,
  value,
  onChange,
  inherited,
  min,
  max,
  error,
}: {
  label: string
  on: boolean
  onToggle: (v: boolean) => void
  value: string
  onChange: (v: string) => void
  inherited: number | undefined
  min: number
  max: number
  error: string | null
}) {
  const { t } = useTranslation()
  return (
    <Field label={label} error={error} hint={on ? null : t('sending.pol.inherit', { value: inherited ?? '…' })}>
      <div className="flex items-center gap-3">
        <label className="flex shrink-0 items-center gap-2 text-sm">
          <Switch checked={on} onCheckedChange={onToggle} />
          {t('sending.pol.custom')}
        </label>
        <Input
          type="number"
          inputMode="numeric"
          min={min}
          max={max}
          disabled={!on}
          value={on ? value : ''}
          placeholder={inherited != null ? String(inherited) : undefined}
          onChange={(e) => onChange(e.target.value)}
          className="tabular"
        />
      </div>
    </Field>
  )
}
