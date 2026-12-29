import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { Ban, Coins, FlaskConical, Hash, Mail, MessageCircle, MessageSquareText, MoonStar, Pencil, Plus, RefreshCcw, Send, Smartphone, Tag, Trash2, Wallet } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { NotificationSettings, SenderChannel, SenderNumber } from '@/api/types'
import { SENDER_CHANNELS } from '@/api/types'
import {
  useDeleteSender,
  useNotificationSettings,
  useSaveNotificationSettings,
  useSenderNumbers,
  useToggleSender,
} from '@/features/campaign/api'
import { useAdminWorkspaces } from '@/features/workspace/api'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { ConfirmDialog, Field } from '@/components/common/dialogs'
import { LangLabel } from '@/components/common/Flag'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Progress, Skeleton, Switch, Tabs, TabsContent, TabsList, TabsTrigger, Tooltip } from '@/components/ui/misc'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { ChargingGatewayCard } from './ChargingGatewayCard'
import { SenderSheet } from './SenderSheet'
import { TestWhitelistCard } from './TestWhitelistCard'
import { ContactPolicyTab } from './ContactPolicyTab'
import { UMoneyGatewayCard } from './UMoneyGatewayCard'
import { UssdGatewayCard } from './UssdGatewayCard'
import { GoalCategoryCard } from './GoalCategoryCard'
import { MailSettingsCard } from './MailSettingsCard'
import { hasConnection, hasCustomPolicy } from './senderForm'

const CHANNEL_ICON = { SMS: MessageSquareText, USSD: Smartphone, WHATSAPP: MessageCircle } as const

const TAB_KEYS = ['senders', 'policy', 'contact', 'charging', 'umoney', 'ussd', 'mail']

export default function SendingSettingsPage() {
  const { t } = useTranslation()
  // ?tab=ussd mở thẳng một tab (vd từ màn Kịch bản USSD khi chưa cấu hình kết nối)
  const [params] = useSearchParams()
  const initialTab = TAB_KEYS.includes(params.get('tab') ?? '') ? (params.get('tab') as string) : 'senders'
  return (
    <>
      <PageHeader icon={<Send />} title={t('nav.adminSending')} description={t('sending.desc')} />
      <Tabs defaultValue={initialTab}>
        <TabsList className="mb-5 max-w-full overflow-x-auto scrollbar-thin">
          <TabsTrigger value="senders">
            <Hash />
            {t('sending.tabs.senders')}
          </TabsTrigger>
          <TabsTrigger value="policy">
            <RefreshCcw />
            {t('sending.tabs.policy')}
          </TabsTrigger>
          <TabsTrigger value="contact">
            <Ban />
            {t('sending.tabs.contact')}
          </TabsTrigger>
          <TabsTrigger value="charging">
            <Coins />
            {t('sending.tabs.charging')}
          </TabsTrigger>
          <TabsTrigger value="umoney">
            <Wallet />
            {t('sending.tabs.umoney')}
          </TabsTrigger>
          <TabsTrigger value="ussd">
            <Smartphone />
            {t('sending.tabs.ussd')}
          </TabsTrigger>
          <TabsTrigger value="mail">
            <Mail />
            {t('sending.tabs.mail')}
          </TabsTrigger>
        </TabsList>
        <TabsContent value="senders">
          <SendersTab />
        </TabsContent>
        <TabsContent value="policy">
          <div className="grid gap-6">
            <GlobalPolicyCard />
            <TestWhitelistCard />
            <GoalCategoryCard />
          </div>
        </TabsContent>
        <TabsContent value="contact">
          <ContactPolicyTab />
        </TabsContent>
        <TabsContent value="charging">
          <ChargingGatewayCard />
        </TabsContent>
        <TabsContent value="umoney">
          <UMoneyGatewayCard />
        </TabsContent>
        <TabsContent value="ussd">
          <UssdGatewayCard />
        </TabsContent>
        <TabsContent value="mail">
          <MailSettingsCard />
        </TabsContent>
      </Tabs>
    </>
  )
}

// ───────────── Tab Đầu số: 3 tab con SMS / USSD / WhatsApp (mỗi bản ghi một kênh, V19) + drawer ─────────────
function SendersTab() {
  const { t } = useTranslation()
  const senders = useSenderNumbers()
  const toggle = useToggleSender()
  const del = useDeleteSender()
  const workspaces = useAdminWorkspaces({ page: 0, size: 200 })
  const wsName = React.useMemo(() => new Map((workspaces.data?.items ?? []).map((w) => [w.id, w.code])), [workspaces.data])

  const [channel, setChannel] = React.useState<SenderChannel>('SMS')
  const [query, setQuery] = React.useState('')
  const [kind, setKind] = React.useState('')
  const [status, setStatus] = React.useState('')

  // Drawer: target giữ lại khi đóng để nội dung không biến mất giữa animation; seq đổi mỗi lần mở để form khởi tạo lại
  const [sheetOpen, setSheetOpen] = React.useState(false)
  const [target, setTarget] = React.useState<SenderNumber | 'new' | null>(null)
  const [seq, setSeq] = React.useState(0)
  const openSheet = (s: SenderNumber | 'new') => {
    setTarget(s)
    setSeq((n) => n + 1)
    setSheetOpen(true)
  }

  const [toDelete, setToDelete] = React.useState<SenderNumber | null>(null)
  const [deleteOpen, setDeleteOpen] = React.useState(false)
  const askDelete = (s: SenderNumber) => {
    setToDelete(s)
    setDeleteOpen(true)
  }

  const counts = React.useMemo(() => {
    const out: Record<SenderChannel, number> = { SMS: 0, USSD: 0, WHATSAPP: 0 }
    for (const s of senders.data ?? []) out[s.channel] += 1
    return out
  }, [senders.data])
  const q = query.trim().toLowerCase()
  const rows = (senders.data ?? []).filter(
    (s) =>
      s.channel === channel &&
      (!q || s.code.toLowerCase().includes(q) || (s.description ?? '').toLowerCase().includes(q)) &&
      // chỉ SMS có hai loại; USSD luôn đầu số ngắn, WhatsApp luôn brand
      (channel !== 'SMS' || !kind || s.kind === kind) &&
      (!status || (status === 'ENABLED') === s.enabled),
  )
  const copy = {
    SMS: { desc: t('sending.sub.smsDesc'), add: t('sending.addSms') },
    USSD: { desc: t('sending.sub.ussdDesc'), add: t('sending.addUssd') },
    WHATSAPP: { desc: t('sending.sub.whatsappDesc'), add: t('sending.addWhatsapp') },
  }[channel]

  const stop = (e: React.SyntheticEvent) => e.stopPropagation()
  const columns: Column<SenderNumber>[] = [
    {
      key: 'code',
      header: t('sending.col.code'),
      width: '176px',
      cell: (s) => (
        <div className="flex min-w-0 items-center gap-3">
          <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground">
            {s.channel === 'WHATSAPP' ? <MessageCircle className="size-4" /> : s.kind === 'SHORTCODE' ? <Hash className="size-4" /> : <Tag className="size-4" />}
          </span>
          <div className="min-w-0">
            <div className="truncate font-mono text-sm font-semibold" title={s.code}>{s.code}</div>
            <div className="truncate text-xs text-muted-foreground">{t(`sending.kind.${s.kind}`)}</div>
          </div>
        </div>
      ),
    },
    {
      key: 'description',
      header: t('sending.col.description'),
      cell: (s) => (
        <div className="truncate text-sm text-muted-foreground" title={s.description ?? undefined}>
          {s.description ?? '—'}
        </div>
      ),
    },
    // USSD chưa có kết nối → không có cột Kết nối
    ...(hasConnection(channel) ? [{ key: 'connection', header: t('sending.col.connection'), width: '208px', cell: (s: SenderNumber) => <ConnectionCell sender={s} /> }] : []),
    {
      key: 'scope',
      header: t('sending.col.scope'),
      width: '144px',
      cell: (s) => {
        if (s.allWorkspaces) return <div className="truncate text-sm">{t('sending.scope.allShort')}</div>
        const names = s.workspaceIds.map((id) => wsName.get(id) ?? `#${id}`)
        return (
          <Tooltip content={names.join(', ')}>
            <span className="block truncate text-sm underline decoration-dotted underline-offset-4">{t('sending.scope.count', { count: s.workspaceIds.length })}</span>
          </Tooltip>
        )
      },
    },
    {
      key: 'today',
      header: t('sending.col.today'),
      align: 'right',
      width: '128px', // thanh tiến độ w-24 (96px) + px-4 hai bên
      cell: (s) => (
        <div className="ml-auto grid w-24 gap-1 text-right">
          <span className="text-sm tabular">
            {fmtNumber(s.sentToday)}
            <span className="text-muted-foreground"> / {s.policy.dailyLimit != null ? fmtNumber(s.policy.dailyLimit) : '∞'}</span>
          </span>
          {s.policy.dailyLimit != null && (
            <Progress
              value={(s.sentToday / s.policy.dailyLimit) * 100}
              indicatorClassName={s.sentToday >= s.policy.dailyLimit ? 'bg-danger' : undefined}
            />
          )}
        </div>
      ),
    },
    {
      key: 'policy',
      header: t('sending.col.policy'),
      width: '104px',
      headerClassName: 'whitespace-normal',
      cell: (s) =>
        hasCustomPolicy(s.policy) ? <Badge variant="brand">{t('sending.policyCustom')}</Badge> : <Badge variant="neutral">{t('sending.policyDefault')}</Badge>,
    },
    {
      key: 'enabled',
      header: t('sending.col.enabled'),
      align: 'center',
      width: '80px',
      cell: (s) => (
        <span onClick={stop} onKeyDown={stop} className="inline-flex">
          <Switch
            checked={s.enabled}
            disabled={toggle.isPending && toggle.variables?.id === s.id}
            onCheckedChange={(v) =>
              toggle.mutate(
                { id: s.id, enabled: v },
                {
                  onSuccess: (r) => notifyOk(r.enabled ? t('notify.action.senderEnable') : t('notify.action.senderDisable'), r.code),
                  onError: (e) => notifyFail(v ? t('notify.action.senderEnable') : t('notify.action.senderDisable'), e),
                },
              )
            }
            aria-label={`${t('sending.enabled')} ${s.code}`}
          />
        </span>
      ),
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '88px',
      cell: (s) => (
        <div className="flex justify-end gap-1" onClick={stop} onKeyDown={stop}>
          <Button size="icon-sm" variant="ghost" onClick={() => openSheet(s)} aria-label={`${t('common.edit')} ${s.code}`} title={t('common.edit')}>
            <Pencil />
          </Button>
          <Button
            size="icon-sm"
            variant="ghost"
            className="text-muted-foreground hover:text-danger"
            onClick={() => askDelete(s)}
            aria-label={`${t('sending.deleteSender')} ${s.code}`}
            title={t('sending.deleteSender')}
          >
            <Trash2 />
          </Button>
        </div>
      ),
    },
  ]

  return (
    <>
      <Tabs value={channel} onValueChange={(v) => setChannel(v as SenderChannel)} className="mb-3">
        <TabsList variant="underline" className="overflow-x-auto scrollbar-thin" aria-label={t('sending.col.channels')}>
          {SENDER_CHANNELS.map((c) => (
            <TabsTrigger key={c} value={c} data-testid={`sender-sub-${c}`}>
              {React.createElement(CHANNEL_ICON[c], { className: 'size-4' })}
              {t(`channel.${c}`)}
              <Badge variant="neutral" className="tabular">
                {senders.isLoading ? '…' : fmtNumber(counts[c])}
              </Badge>
            </TabsTrigger>
          ))}
        </TabsList>
      </Tabs>
      <p className="mb-4 text-sm text-muted-foreground">{copy.desc}</p>
      <DataTable
        fixed
        minWidth="1108px"
        toolbar={
          <>
            <SearchInput value={query} onChange={setQuery} placeholder={t('sending.searchPh')} className="w-full sm:w-64" />
            <div className="flex flex-wrap gap-2 sm:ml-auto">
              {channel === 'SMS' && (
                <Select className="w-36" value={kind} onValueChange={setKind} allLabel={t('sending.allKinds')} options={(['SHORTCODE', 'BRANDNAME'] as const).map((k) => ({ value: k, label: t(`sending.kind.${k}`) }))} />
              )}
              <Select className="w-36" value={status} onValueChange={setStatus} allLabel={t('common.allStatus')} options={(['ENABLED', 'DISABLED'] as const).map((v) => ({ value: v, label: t(`sending.status.${v === 'ENABLED' ? 'enabled' : 'disabled'}`) }))} />
              <Button onClick={() => openSheet('new')}>
                <Plus />
                {copy.add}
              </Button>
            </div>
          </>
        }
        columns={columns}
        rows={rows}
        rowKey={(s) => s.id}
        loading={senders.isLoading}
        error={senders.isError ? errorMessage(senders.error) : undefined}
        onRowClick={openSheet}
      />
      <p className="mt-3 text-xs text-muted-foreground">{t('sending.sendersDesc')}</p>

      <SenderSheet
        open={sheetOpen}
        onOpenChange={setSheetOpen}
        target={target}
        channel={channel}
        seq={seq}
        onCreated={(s) => openSheet(s)}
        onDelete={askDelete}
      />

      <ConfirmDialog
        open={deleteOpen}
        onOpenChange={setDeleteOpen}
        destructive
        title={t('sending.deleteTitle', { code: toDelete?.code ?? '' })}
        description={t('sending.deleteDesc')}
        confirmLabel={t('common.delete')}
        loading={del.isPending}
        onConfirm={() =>
          toDelete &&
          del.mutate(toDelete.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.senderDelete'), toDelete.code)
              setDeleteOpen(false)
              setSheetOpen(false)
            },
            onError: (e) => {
              notifyFail(t('notify.action.senderDelete'), e)
              setDeleteOpen(false)
            },
          })
        }
      />
    </>
  )
}

/** SMS: giao thức + địa chỉ gateway; WhatsApp: ADA + số gửi đi; kèm chấm trạng thái lần kiểm tra cuối. */
function ConnectionCell({ sender }: { sender: SenderNumber }) {
  const { t } = useTranslation()
  const g = sender.gateway
  const wa = sender.whatsapp
  const configured = sender.channel === 'WHATSAPP' ? !!wa?.email : !!g && g.protocol !== 'NONE'
  if (!configured) return <span className="text-sm text-muted-foreground">{t('sending.notConfigured')}</span>
  const last = (sender.channel === 'WHATSAPP' ? wa?.lastTest : g?.lastTest) ?? null
  const tip = last ? `${t(`sending.test.${last.code}`)}${last.detail ? ` — ${last.detail}` : ''} · ${fmtDateTime(last.testedAt)}` : t('sending.conn.neverTested')
  const label = sender.channel === 'WHATSAPP' ? t('sending.wa.provider') : t(`sending.protocol.${g?.protocol ?? 'NONE'}`)
  const target = sender.channel === 'WHATSAPP' ? wa?.fromNumber : g?.protocol === 'SMPP' ? `${g.host ?? ''}:${g.port ?? ''}` : g?.url
  return (
    <Tooltip content={tip}>
      <span className="flex max-w-full min-w-0 items-center gap-2 text-sm">
        <span className={cn('size-2 shrink-0 rounded-full', !last ? 'bg-muted-foreground/40' : last.ok ? 'bg-success' : 'bg-danger')} aria-hidden />
        <span className="shrink-0 font-medium">{label}</span>
        <span className="min-w-0 truncate font-mono text-xs text-muted-foreground">{target}</span>
      </span>
    </Tooltip>
  )
}

// ───────────── Tab Chính sách gửi chung ─────────────
function GlobalPolicyCard() {
  const { t } = useTranslation()
  const settings = useNotificationSettings()
  const saveSettings = useSaveNotificationSettings()
  // Bản chỉnh sửa cục bộ; null = đang hiển thị đúng dữ liệu server
  const [edit, setForm] = React.useState<NotificationSettings | null>(null)
  const form = edit ?? settings.data ?? null
  return (
    <Card className="max-w-3xl">
      <CardHeader>
        <div>
          <CardTitle>{t('sending.policy')}</CardTitle>
          <CardDescription>{t('sending.policyDesc')}</CardDescription>
        </div>
      </CardHeader>
      <CardContent>
        {!form ? (
          <Skeleton className="h-64" />
        ) : (
          <form
            className="grid gap-6"
            onSubmit={(e) => {
              e.preventDefault()
              saveSettings.mutate(form, {
                onSuccess: () => {
                  setForm(null)
                  notifyOk(t('notify.action.notificationSave'))
                },
                onError: (e) => notifyFail(t('notify.action.notificationSave'), e),
              })
            }}
          >
            <section className="grid gap-4">
              <h4 className="flex items-center gap-2 text-sm font-semibold">
                <RefreshCcw className="size-4 text-brand-600" />
                {t('sending.retry')}
              </h4>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label={t('sending.retryMax')}>
                  <Input type="number" min={0} max={10} step="any" value={form.retryMaxAttempts} onChange={(e) => setForm({ ...form, retryMaxAttempts: Number(e.target.value) })} />
                </Field>
                <Field label={t('sending.retryInterval')}>
                  <Input type="number" min={1} step="any" value={form.retryIntervalMinutes} onChange={(e) => setForm({ ...form, retryIntervalMinutes: Number(e.target.value) })} />
                </Field>
              </div>
              <label className="flex items-center gap-3 text-sm">
                <Switch checked={form.refundOnFailure} onCheckedChange={(v) => setForm({ ...form, refundOnFailure: v })} />
                {t('sending.refund')}
              </label>
            </section>
            <section className="grid gap-4 border-t pt-5">
              <h4 className="flex items-center gap-2 text-sm font-semibold">
                <MoonStar className="size-4 text-brand-600" />
                {t('campaign.wizard.silent')}
              </h4>
              <label className="flex items-center gap-3 text-sm">
                <Switch checked={form.silentHoursEnabled} onCheckedChange={(v) => setForm({ ...form, silentHoursEnabled: v })} />
                {t('sending.silentDefault')}
              </label>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label={t('common.from')}>
                  <Input type="time" value={form.silentFrom} disabled={!form.silentHoursEnabled} onChange={(e) => setForm({ ...form, silentFrom: e.target.value })} />
                </Field>
                <Field label={t('common.to')}>
                  <Input type="time" value={form.silentTo} disabled={!form.silentHoursEnabled} onChange={(e) => setForm({ ...form, silentTo: e.target.value })} />
                </Field>
              </div>
            </section>
            <section className="grid gap-4 border-t pt-5">
              <h4 className="flex items-center gap-2 text-sm font-semibold">
                <FlaskConical className="size-4 text-brand-600" />
                {t('sending.testMode')}
              </h4>
              <Field label={t('sending.testModeMax')} hint={t('sending.testModeMaxHint')} className="sm:max-w-[calc(50%-0.5rem)]">
                <Input type="number" min={1} max={1000000} step={1} value={form.testModeMaxCustomers} onChange={(e) => setForm({ ...form, testModeMaxCustomers: Number(e.target.value) })} />
              </Field>
            </section>
            <section className="grid gap-4 border-t pt-5">
              <Field label={t('sending.defaultLang')}>
                <Select value={form.defaultLanguage} onValueChange={(v) => setForm({ ...form, defaultLanguage: v as NotificationSettings['defaultLanguage'] })} options={(['LO', 'EN', 'VI'] as const).map((l) => ({ value: l, label: <LangLabel lang={l}>{t(`langName.${l}`)}</LangLabel> }))} />
              </Field>
            </section>
            <p className="text-xs text-muted-foreground">{t('sending.policyOverrideNote')}</p>
            <div>
              <Button type="submit" loading={saveSettings.isPending}>
                {t('common.saveChanges')}
              </Button>
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  )
}
