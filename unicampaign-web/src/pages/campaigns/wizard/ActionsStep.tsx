import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowDown, ChevronDown, Code, Filter, GripVertical, Plus, Trash2 } from 'lucide-react'
import type { ActionGroup, ActionType, CampaignAction, SenderChannel } from '@/api/types'
import { NOTIFICATION_ACTIONS, TELECOM_ACTIONS } from '@/api/types'
import { useAvailableSenders, useJourneyAttributes, type AvailableSenderCodes } from '@/features/campaign/api'
import { ConditionRows, SqlPreview } from '@/components/common/ConditionEditor'
import { isComplete } from '@/lib/conditions'
import { Button } from '@/components/ui/button'
import { Input, Textarea } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Switch } from '@/components/ui/misc'
import { Badge } from '@/components/ui/badge'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Field } from '@/components/common/dialogs'
import { cn } from '@/lib/utils'
import { actionIcon, AMOUNT_UNIT, matchSender, MAX_VALIDITY_DAYS, NEEDS_AMOUNT, NEEDS_CONTENT, SENDER_CHANNEL_OF, SMS_PARAMS, VALIDITY_TYPES, WA_TEMPLATES } from './actionMeta'

const uid = () => Math.random().toString(36).slice(2, 9)

/** `smsSender`: đầu số SMS mặc định (đầu tiên workspace được dùng); null = để trống, wizard tự điền khi kiểm tra / lưu. */
export function newAction(type: ActionType, smsSender: string | null = null): CampaignAction {
  return { id: uid(), type, delayMinutes: 0, senderId: type === 'NOTIFICATION_SMS' ? smsSender : null, subject: null, content: '', templateId: type === 'NOTIFICATION_WHATSAPP' ? WA_TEMPLATES[0] : null, amount: NEEDS_AMOUNT.includes(type) ? 0 : null, packageCode: null, validityDays: null, sendConditions: [] }
}
export function newGroup(name: string, allocationPercent: number, isControl = false, smsSender: string | null = null): ActionGroup {
  return { id: uid(), name, allocationPercent, isControl, mode: 'SEQUENTIAL', actions: isControl ? [] : [newAction('NOTIFICATION_SMS', smsSender)] }
}

/**
 * Kiểm tra cấu hình hành động; trả về key lỗi i18n hoặc null.
 * `available`: mã đầu số workspace được dùng theo kênh — kênh chưa tải xong thì chỉ kiểm "đã chọn"; BE vẫn đối chiếu
 * (tồn tại, đang bật, trong phạm vi workspace, hỗ trợ kênh) khi gửi duyệt (QA DEV-014).
 */
export function validateActions(groups: ActionGroup[], available: AvailableSenderCodes = {}): string | null {
  const total = groups.reduce((s, g) => s + (Number(g.allocationPercent) || 0), 0)
  if (total !== 100) return 'campaign.wizard.err.allocation'
  if (!groups.some((g) => !g.isControl && g.actions.length)) return 'campaign.wizard.err.noAction'
  for (const g of groups)
    for (const a of g.actions) {
      const channel = SENDER_CHANNEL_OF[a.type]
      if (!g.isControl && channel) {
        // QA F1: đầu số không còn trong danh sách được dùng của kênh (tắt, xoá, ngoài phạm vi) coi như chưa chọn
        const id = a.senderId?.trim()
        const list = available[channel]
        const ok = !!id && (list == null || matchSender(list, id) != null)
        // QA DEV-014: SMS bắt buộc chọn đầu số; USSD / WhatsApp không bắt buộc nhưng đã chọn thì phải còn dùng được
        if (channel === 'SMS' && !ok) return 'campaign.wizard.err.sender'
        if (channel !== 'SMS' && id && !ok) return 'campaign.wizard.err.senderUnavailable'
      }
      if (NEEDS_CONTENT.includes(a.type) && !a.content?.trim()) return 'campaign.wizard.err.content'
      if (a.type === 'NOTIFICATION_SMS' && (a.content?.length ?? 0) > 459) return 'campaign.wizard.err.smsLong'
      if (a.type === 'NOTIFICATION_EMAIL' && !a.subject?.trim()) return 'campaign.wizard.err.subject'
      if (NEEDS_AMOUNT.includes(a.type) && !(Number(a.amount) > 0)) return 'campaign.wizard.err.amount'
      if (VALIDITY_TYPES.includes(a.type) && a.validityDays != null && !validValidity(a.validityDays)) return 'campaign.wizard.err.validityDays'
      if (!g.isControl && a.sendConditions?.length && !a.sendConditions.every(isComplete)) return 'campaign.wizard.err.condition'
    }
  return null
}

const validValidity = (n: number) => Number.isInteger(n) && n >= 1 && n <= MAX_VALIDITY_DAYS

/** Chọn đầu số cho hành động SMS (bắt buộc) / USSD, brand WhatsApp (không bắt buộc) — chỉ đầu số workspace được dùng. */
function SenderSelect({ a, channel, defaultSms, onChange }: { a: CampaignAction; channel: SenderChannel; defaultSms: string | null; onChange: (a: CampaignAction) => void }) {
  const { t } = useTranslation()
  const list = useAvailableSenders(channel)
  const required = channel === 'SMS'
  const brand = channel === 'WHATSAPP'
  const stored = a.senderId?.trim() || null
  const available = (list.data ?? []).map((s) => ({ value: s.code, label: `${s.code} — ${s.description ?? t(`sending.kind.${s.kind}`)}` }))
  const matched = stored ? matchSender(available.map((o) => o.value), stored) : null
  // Đầu số đã lưu nhưng không còn dùng được (bị tắt, xoá, ra khỏi phạm vi) — vẫn hiện để người dùng thấy và đổi
  const unavailable = !!stored && !!list.data && !matched
  const options =
    stored && !matched ? [{ value: stored, label: unavailable ? `${stored} (${t('campaign.wizard.senderUnavailable')})` : stored }, ...available] : available
  return (
    <Field
      label={brand ? t('campaign.wizard.brand') : t('campaign.wizard.sender')}
      required={required}
      error={unavailable ? t('campaign.wizard.senderUnavailableHint') : null}
      hint={list.data && !list.data.length ? t(brand ? 'campaign.wizard.noBrand' : 'campaign.wizard.noSender') : undefined}
    >
      <Select
        value={matched ?? stored ?? (required ? defaultSms : null) ?? ''}
        onValueChange={(v) => onChange({ ...a, senderId: v || null })}
        options={options}
        allLabel={required ? undefined : t(brand ? 'campaign.wizard.brandDefault' : 'campaign.wizard.senderNone')}
        placeholder={t('campaign.wizard.senderPh')}
      />
    </Field>
  )
}

function ActionEditor({
  a,
  index,
  sequential,
  defaultSms,
  onChange,
  onRemove,
}: {
  a: CampaignAction
  index: number
  sequential: boolean
  defaultSms: string | null
  onChange: (a: CampaignAction) => void
  onRemove: () => void
}) {
  const { t } = useTranslation()
  const senderChannel = SENDER_CHANNEL_OF[a.type]
  const smsLen = a.content?.length ?? 0
  const segments = smsLen <= 160 ? 1 : Math.ceil(smsLen / 153)
  const insert = (p: string) => onChange({ ...a, content: `${a.content ?? ''}${a.content && !a.content.endsWith(' ') ? ' ' : ''}${p}` })
  return (
    <div className="rounded-xl border bg-card">
      <div className="flex items-center gap-3 border-b px-4 py-2.5">
        <GripVertical className="size-4 text-muted-foreground/60" />
        <span className="grid size-7 place-items-center rounded-md bg-accent text-brand-600">
          {React.createElement(actionIcon(a.type), { className: 'size-4' })}
        </span>
        <span className="text-sm font-semibold">
          {index + 1}. {t(`actionType.${a.type}`)}
        </span>
        {sequential && index > 0 && (
          <span className="ml-2 flex items-center gap-1.5 text-xs text-muted-foreground">
            {t('campaign.wizard.waitAfter')}
            <Input type="number" min={0} step="any" className="h-7 w-16 px-2 text-xs" value={Math.round(a.delayMinutes / 60)} onChange={(e) => onChange({ ...a, delayMinutes: Math.max(0, Number(e.target.value) || 0) * 60 })} />
            {t('campaign.wizard.hours')}
          </span>
        )}
        <Button variant="ghost" size="icon-sm" className="ml-auto text-muted-foreground hover:text-danger" onClick={onRemove} aria-label={t('common.delete')}>
          <Trash2 />
        </Button>
      </div>
      <div className="grid gap-4 p-4">
        {senderChannel && <SenderSelect a={a} channel={senderChannel} defaultSms={defaultSms} onChange={onChange} />}
        {a.type === 'NOTIFICATION_EMAIL' && (
          <Field label={t('campaign.wizard.subject')} required>
            <Input value={a.subject ?? ''} onChange={(e) => onChange({ ...a, subject: e.target.value })} />
          </Field>
        )}
        {a.type === 'NOTIFICATION_WHATSAPP' && (
          <Field label={t('campaign.wizard.waTemplate')} required hint={t('campaign.wizard.waHint')}>
            <Select value={a.templateId ?? ''} onValueChange={(v) => onChange({ ...a, templateId: v })} options={WA_TEMPLATES.map((w) => ({ value: w, label: w }))} />
          </Field>
        )}
        {NEEDS_CONTENT.includes(a.type) && (
          <Field
            label={t('campaign.wizard.content')}
            required
            hint={
              a.type === 'NOTIFICATION_SMS' ? (
                <span className={cn('tabular', smsLen > 459 && 'text-danger')}>{t('campaign.wizard.smsCounter', { n: smsLen, seg: segments })}</span>
              ) : undefined
            }
          >
            <Textarea rows={a.type === 'NOTIFICATION_EMAIL' ? 6 : 3} value={a.content ?? ''} onChange={(e) => onChange({ ...a, content: e.target.value })} placeholder={t('campaign.wizard.contentPh')} />
            <div className="flex flex-wrap gap-1.5">
              {SMS_PARAMS.map((p) => (
                <button key={p} type="button" onClick={() => insert(p)} className="cursor-pointer rounded-md border border-dashed px-2 py-0.5 font-mono text-[11px] text-muted-foreground transition hover:border-brand-300 hover:text-brand-600">
                  + {p}
                </button>
              ))}
            </div>
          </Field>
        )}
        {NEEDS_AMOUNT.includes(a.type) && (
          <div className="flex flex-wrap items-start gap-4">
            <Field label={`${t('campaign.wizard.amount')} (${AMOUNT_UNIT[a.type]})`} required className="w-48">
              <Input type="number" min={0} step="any" value={a.amount ?? 0} onChange={(e) => onChange({ ...a, amount: Number(e.target.value) })} />
            </Field>
            {VALIDITY_TYPES.includes(a.type) && (
              <Field
                label={t('campaign.wizard.validityDays')}
                hint={t('campaign.wizard.validityDaysHint')}
                error={a.validityDays != null && !validValidity(a.validityDays) ? t('campaign.wizard.err.validityDays') : null}
                className="w-48"
              >
                <Input
                  type="number"
                  min={1}
                  max={MAX_VALIDITY_DAYS}
                  step={1}
                  value={a.validityDays ?? ''}
                  placeholder={t('campaign.wizard.validityDaysPh')}
                  onChange={(e) => onChange({ ...a, validityDays: e.target.value === '' ? null : Number(e.target.value) })}
                />
              </Field>
            )}
          </div>
        )}
        {(a.type === 'ADD_PACKAGE' || a.type === 'REGISTER_CRBT' || a.type === 'REGISTER_LAOTV') && (
          <Field label={t('campaign.wizard.packageCode')}>
            <Input value={a.packageCode ?? ''} onChange={(e) => onChange({ ...a, packageCode: e.target.value })} className="max-w-60 font-mono" placeholder="M50" />
          </Field>
        )}
        <SendConditions a={a} onChange={onChange} />
      </div>
    </div>
  )
}

/**
 * "Điều kiện gửi" của một hành động: chỉ thực hiện bước này cho thuê bao thoả điều kiện lúc tới lượt (vd. vòng 2
 * chỉ gửi cho thuê bao chưa phát sinh data). Trống = mọi thuê bao của nhóm. Mặc định thu gọn khi chưa có điều kiện.
 */
function SendConditions({ a, onChange }: { a: CampaignAction; onChange: (a: CampaignAction) => void }) {
  const { t } = useTranslation()
  const conds = a.sendConditions ?? []
  const [open, setOpen] = React.useState(conds.length > 0)
  const [showSql, setShowSql] = React.useState(false)
  const attrs = useJourneyAttributes()
  const panelId = `send-cond-${a.id}`
  return (
    <div className="rounded-lg border border-dashed">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen((v) => !v)}
        className="flex w-full cursor-pointer items-center gap-2 px-3 py-2 text-left text-sm hover:bg-muted/40"
      >
        <Filter className="size-4 text-muted-foreground" />
        <span className="font-medium">{t('campaign.wizard.sendCondition')}</span>
        <span className="text-xs text-muted-foreground">{conds.length ? t('campaign.wizard.conditionCount', { count: conds.length }) : t('campaign.wizard.sendConditionNone')}</span>
        <ChevronDown className={cn('ml-auto size-4 text-muted-foreground transition', open && 'rotate-180')} />
      </button>
      {open && (
        <div id={panelId} className="border-t px-3 pt-2 pb-3">
          <p className="mb-3 text-xs text-muted-foreground">{t('campaign.wizard.sendConditionHint')}</p>
          <ConditionRows
            conditions={conds}
            onChange={(c) => onChange({ ...a, sendConditions: c })}
            attributes={attrs.data}
            minRows={0}
            addDefault={{ field: 'g_volume', operator: 'EQ', value: '', join: 'AND' }}
            toolbar={
              conds.length > 0 && (
                <Button variant={showSql ? 'soft' : 'ghost'} size="sm" aria-pressed={showSql} aria-controls={`${panelId}-sql`} onClick={() => setShowSql((v) => !v)}>
                  <Code />
                  {t('segment.viewSql')}
                </Button>
              )
            }
          />
          {showSql && conds.length > 0 && <SqlPreview id={`${panelId}-sql`} scope="journey" conditions={conds} />}
        </div>
      )}
    </div>
  )
}

function AddActionMenu({ onAdd }: { onAdd: (t: ActionType) => void }) {
  const { t } = useTranslation()
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="outline" className="w-full border-dashed">
          <Plus />
          {t('campaign.wizard.addAction')}
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="center" className="w-64">
        <DropdownMenuLabel>{t('campaign.wizard.notifyActions')}</DropdownMenuLabel>
        {NOTIFICATION_ACTIONS.map((a) => {
          const I = actionIcon(a)
          return (
            <DropdownMenuItem key={a} onSelect={() => onAdd(a)}>
              <I />
              {t(`actionType.${a}`)}
              {a === 'NOTIFICATION_USSD' && <Badge variant="brand" className="ml-auto">{t('common.new')}</Badge>}
            </DropdownMenuItem>
          )
        })}
        <DropdownMenuSeparator />
        <DropdownMenuLabel>{t('campaign.wizard.telecomActions')}</DropdownMenuLabel>
        {TELECOM_ACTIONS.map((a) => {
          const I = actionIcon(a)
          return (
            <DropdownMenuItem key={a} onSelect={() => onAdd(a)}>
              <I />
              {t(`actionType.${a}`)}
            </DropdownMenuItem>
          )
        })}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

export function ActionsStep({ groups, defaultSms, onChange }: { groups: ActionGroup[]; defaultSms: string | null; onChange: (g: ActionGroup[]) => void }) {
  const { t } = useTranslation()
  const total = groups.reduce((s, g) => s + (Number(g.allocationPercent) || 0), 0)
  const update = (id: string, patch: Partial<ActionGroup>) => onChange(groups.map((g) => (g.id === id ? { ...g, ...patch } : g)))
  const hasControl = groups.some((g) => g.isControl)

  return (
    <div className="grid gap-5">
      <div className={cn('flex items-center justify-between rounded-xl border px-4 py-3 text-sm', total === 100 ? 'bg-success-soft/60 border-success/20' : 'bg-warning-soft/70 border-warning/25')}>
        <span>{t('campaign.wizard.allocationHint')}</span>
        <span className="font-semibold tabular">{t('campaign.wizard.allocationTotal', { n: total })}</span>
      </div>

      {groups.map((g, gi) => (
        <section key={g.id} className={cn('rounded-2xl border p-4', g.isControl ? 'bg-muted/40' : 'bg-background')}>
          <div className="mb-4 flex flex-wrap items-end gap-3">
            <Field label={t('campaign.wizard.groupName')} className="min-w-48 flex-1">
              <Input value={g.name} onChange={(e) => update(g.id, { name: e.target.value })} />
            </Field>
            <Field label={t('campaign.wizard.allocation')} className="w-32">
              <div className="relative">
                <Input type="number" min={0} max={100} step="any" value={g.allocationPercent} onChange={(e) => update(g.id, { allocationPercent: Number(e.target.value) })} className="pr-7" />
                <span className="absolute top-1/2 right-3 -translate-y-1/2 text-sm text-muted-foreground">%</span>
              </div>
            </Field>
            {!g.isControl && (
              <Field label={t('campaign.wizard.execMode')} className="w-44">
                <Select value={g.mode} onValueChange={(v) => update(g.id, { mode: v as ActionGroup['mode'] })} options={(['SEQUENTIAL', 'PARALLEL'] as const).map((m) => ({ value: m, label: t(`campaign.wizard.mode.${m}`) }))} />
              </Field>
            )}
            {groups.length > 1 && (
              <Button variant="ghost" size="icon" className="text-muted-foreground hover:text-danger" onClick={() => onChange(groups.filter((x) => x.id !== g.id))} aria-label={t('common.delete')}>
                <Trash2 />
              </Button>
            )}
          </div>
          {g.isControl ? (
            <p className="text-sm text-muted-foreground">{t('campaign.wizard.controlNote')}</p>
          ) : (
            <div className="grid gap-2">
              {g.actions.map((a, i) => (
                <div key={a.id}>
                  {i > 0 && (
                    <div className="flex justify-center py-1 text-muted-foreground">
                      <ArrowDown className="size-4" />
                    </div>
                  )}
                  <ActionEditor
                    a={a}
                    index={i}
                    sequential={g.mode === 'SEQUENTIAL'}
                    defaultSms={defaultSms}
                    onChange={(na) => update(g.id, { actions: g.actions.map((x) => (x.id === a.id ? na : x)) })}
                    onRemove={() => update(g.id, { actions: g.actions.filter((x) => x.id !== a.id) })}
                  />
                </div>
              ))}
              <div className="pt-2">
                <AddActionMenu onAdd={(type) => update(g.id, { actions: [...g.actions, newAction(type, defaultSms)] })} />
              </div>
            </div>
          )}
          {gi === 0 && null}
        </section>
      ))}

      <div className="flex flex-wrap gap-2">
        <Button variant="soft" onClick={() => onChange([...groups, newGroup(`${t('campaign.wizard.group')} ${String.fromCharCode(65 + groups.filter((x) => !x.isControl).length)}`, 0, false, defaultSms)])}>
          <Plus />
          {t('campaign.wizard.addGroup')}
        </Button>
        <label className="ml-auto flex items-center gap-2 text-sm">
          <Switch
            checked={hasControl}
            onCheckedChange={(on) => (on ? onChange([...groups, newGroup(t('campaign.wizard.control'), 0, true)]) : onChange(groups.filter((g) => !g.isControl)))}
          />
          {t('campaign.wizard.useControl')}
        </label>
      </div>
    </div>
  )
}
