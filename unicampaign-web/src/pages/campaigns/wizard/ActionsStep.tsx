import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { AlignLeft, ArrowDown, ArrowRight, ChevronDown, Code, Filter, GripVertical, Info, Link2, Pencil, Plus, Trash2, X } from 'lucide-react'
import type { ActionGroup, ActionType, CampaignAction, CampaignMode, SenderChannel, TrackingLink } from '@/api/types'
import { NOTIFICATION_ACTIONS, TELECOM_ACTIONS } from '@/api/types'
import { useAvailableSenders, useJourneyAttributes, type AvailableSenderCodes } from '@/features/campaign/api'
import { ConditionRows, SqlPreview } from '@/components/common/ConditionEditor'
import { isComplete } from '@/lib/conditions'
import { Button } from '@/components/ui/button'
import { Input, Textarea } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Popover, PopoverContent, PopoverTrigger, Switch } from '@/components/ui/misc'
import { Badge } from '@/components/ui/badge'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Field } from '@/components/common/dialogs'
import { cn } from '@/lib/utils'
import {
  actionIcon,
  AMOUNT_UNIT,
  CGGW_BAL_TYPE,
  CGGW_MAX_AMOUNT,
  DELAY_FACTOR,
  DELAY_UNITS,
  type DelayUnit,
  displayText,
  invalidLinks,
  isHttpUrl,
  linksOf,
  linkToken,
  looksLikeUrl,
  matchSender,
  MAX_LINK_TEXT,
  MAX_LINKS,
  MAX_VALIDITY_DAYS,
  NEEDS_AMOUNT,
  NEEDS_CONTENT,
  normalizeUrl,
  replaceUrl,
  SENDER_CHANNEL_OF,
  splitDelay,
  TRACK_LINK_ACTIONS,
  unknownTokens,
  unlinkText,
  usedLinkTexts,
  validGiftAmount,
  validLinkText,
  VALIDITY_TYPES,
} from './actionMeta'
import { WhatsAppAction } from './WhatsAppAction'
import { UssdScriptPicker } from './UssdScriptPicker'
import { ussdProgramId } from '@/features/ussd/api'
import { waMessageError } from '@/features/campaign/whatsapp'

const uid = () => Math.random().toString(36).slice(2, 9)

/** `smsSender`: đầu số SMS mặc định (đầu tiên workspace được dùng); null = để trống, wizard tự điền khi kiểm tra / lưu. */
export function newAction(type: ActionType, smsSender: string | null = null): CampaignAction {
  return { id: uid(), type, delayMinutes: 0, senderId: type === 'NOTIFICATION_SMS' ? smsSender : null, subject: null, content: '', templateId: null, amount: NEEDS_AMOUNT.includes(type) ? 0 : null, packageCode: null, validityDays: null, sendConditions: [], trackingLinks: [], whatsapp: type === 'NOTIFICATION_WHATSAPP' ? { templateLang: null, params: [], headerType: null, header: null, buttonParams: [] } : null }
}
export function newGroup(name: string, allocationPercent: number, isControl = false, smsSender: string | null = null): ActionGroup {
  return { id: uid(), name, allocationPercent, isControl, mode: 'SEQUENTIAL', actions: isControl ? [] : [newAction('NOTIFICATION_SMS', smsSender)] }
}

/**
 * Kiểm tra cấu hình hành động; trả về key lỗi i18n hoặc null.
 * `available`: mã đầu số workspace được dùng theo kênh — kênh chưa tải xong thì chỉ kiểm "đã chọn"; BE vẫn đối chiếu
 * (tồn tại, đang bật, trong phạm vi workspace, hỗ trợ kênh) khi gửi duyệt (QA DEV-014).
 * Nội dung / tiêu đề chỉ được có mã `{{văn bản}}` của link tracking đã gắn; SMS đếm ký tự theo văn bản hiển thị
 * (BE kiểm lại khi gửi duyệt).
 */
export function validateActions(groups: ActionGroup[], available: AvailableSenderCodes = {}): string | null {
  const total = groups.reduce((s, g) => s + (Number(g.allocationPercent) || 0), 0)
  // Chính thức chưa có nhóm nào (chưa thêm hành động) → báo thiếu hành động, không báo phân bổ
  if (groups.length && total !== 100) return 'campaign.wizard.err.allocation'
  if (!groups.some((g) => !g.isControl && g.actions.length)) return 'campaign.wizard.err.noAction'
  for (const g of groups)
    for (const a of g.actions) {
      const channel = SENDER_CHANNEL_OF[a.type]
      if (!g.isControl && channel) {
        // QA F1: đầu số không còn trong danh sách được dùng của kênh (tắt, xoá, ngoài phạm vi) coi như chưa chọn
        const id = a.senderId?.trim()
        const list = available[channel]
        const ok = !!id && (list == null || matchSender(list, id) != null)
        // QA DEV-014: SMS bắt buộc chọn đầu số; WhatsApp bắt buộc brand (gửi qua ADA của brand — 23/12/2026);
        if (channel === 'SMS' && !ok) return 'campaign.wizard.err.sender'
        if (channel === 'WHATSAPP' && !id) return 'campaign.wizard.err.brand'
        if (channel !== 'SMS' && id && !ok) return 'campaign.wizard.err.senderUnavailable'
      }
      // USSD Push: bắt buộc chọn kịch bản (programId trong templateId) — BE kiểm lại kịch bản còn bật khi gửi duyệt
      if (!g.isControl && a.type === 'NOTIFICATION_USSD' && ussdProgramId(a.templateId) == null) return 'campaign.wizard.err.ussdScript'
      if (!g.isControl && a.type === 'NOTIFICATION_WHATSAPP') {
        const waErr = waMessageError(a.templateId, a.whatsapp)
        if (waErr) return waErr
      }
      if (NEEDS_CONTENT.includes(a.type) && !a.content?.trim()) return 'campaign.wizard.err.content'
      const links = linksOf(a)
      if (!g.isControl && unknownTokens(a.content, links).length) return 'campaign.wizard.err.unknownParam'
      if (!g.isControl && (invalidLinks(links).length || links.length > MAX_LINKS)) return 'campaign.wizard.err.trackingLink'
      if (a.type === 'NOTIFICATION_SMS' && displayText(a.content, links).length > 459) return 'campaign.wizard.err.smsLong'
      if (NEEDS_AMOUNT.includes(a.type) && !(Number(a.amount) > 0)) return 'campaign.wizard.err.amount'
      if (CGGW_BAL_TYPE[a.type] != null && !validGiftAmount(a.amount)) return 'campaign.wizard.err.giftAmount'
      if (VALIDITY_TYPES.includes(a.type) && a.validityDays != null && !validValidity(a.validityDays)) return 'campaign.wizard.err.validityDays'
      if (!g.isControl && a.sendConditions?.length && !a.sendConditions.every(isComplete)) return 'campaign.wizard.err.condition'
    }
  return null
}

const validValidity = (n: number) => Number.isInteger(n) && n >= 1 && n <= MAX_VALIDITY_DAYS

/** Chọn đầu số cho hành động SMS (bắt buộc), brand WhatsApp (bắt buộc) — chỉ đầu số workspace được dùng. */
function SenderSelect({ a, channel, defaultSms, onChange }: { a: CampaignAction; channel: SenderChannel; defaultSms: string | null; onChange: (a: CampaignAction) => void }) {
  const { t } = useTranslation()
  const list = useAvailableSenders(channel)
  const brand = channel === 'WHATSAPP'
  const required = channel === 'SMS' || brand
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
        value={matched ?? stored ?? (channel === 'SMS' ? defaultSms : null) ?? ''}
        onValueChange={(v) => onChange({ ...a, senderId: v || null })}
        options={options}
        allLabel={required ? undefined : t(brand ? 'campaign.wizard.brandDefault' : 'campaign.wizard.senderNone')}
        placeholder={t('campaign.wizard.senderPh')}
      />
    </Field>
  )
}

/** Giá trị mở popover: chữ bôi đen / link đang sửa; `edit` = chỉ đổi URL của link đã có, không đụng nội dung. */
type LinkSeed = { text: string; url: string; edit: boolean }

/**
 * Nội dung popover "Chèn link tracking" (kiểu chèn link của Google Docs): văn bản hiển thị + URL gốc, nút Áp dụng.
 * Văn bản hiển thị cũng là mã trong nội dung (`{{văn bản}}`); URL thiếu http(s):// được thêm https://.
 * Chỉ mount khi popover mở nên mỗi lần mở là trạng thái mới.
 */
function TrackLinkForm({ seed, links, onApply }: { seed: LinkSeed; links: TrackingLink[]; onApply: (link: TrackingLink, typedUrl: string) => void }) {
  const { t } = useTranslation()
  const [text, setText] = React.useState(seed.text)
  const [url, setUrl] = React.useState(seed.url)
  const [touched, setTouched] = React.useState(false)
  const label = text.trim()
  const href = normalizeUrl(url)
  const urlOk = isHttpUrl(href)
  const existing = links.find((l) => l.text.trim() === label)
  const full = !existing && links.length >= MAX_LINKS
  const ok = validLinkText(label) && urlOk && !full
  const showError = touched && !!url.trim() && !urlOk
  const errorId = React.useId()
  const token = linkToken(label)
  const note = full
    ? t('campaign.wizard.trackLink.max', { n: MAX_LINKS })
    : existing && !seed.edit && existing.url !== href
      ? t('campaign.wizard.trackLink.replace', { token, url: existing.url })
      : ok
        ? t('campaign.wizard.trackLink.preview', { token, text: label })
        : null
  return (
    <form
      className="grid gap-2.5"
      onSubmit={(e) => {
        e.preventDefault()
        if (ok) onApply({ text: label, url: href }, url.trim())
      }}
    >
      <div className="relative mr-[5.5rem]">
        <AlignLeft className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" />
        <Input
          aria-label={t('campaign.wizard.trackLink.text')}
          value={text}
          maxLength={MAX_LINK_TEXT}
          readOnly={seed.edit}
          autoFocus={!seed.edit && !seed.text}
          // Ngoặc nhọn / xuống dòng làm hỏng mã {{…}} nên bỏ ngay khi gõ
          onChange={(e) => setText(e.target.value.replace(/[{}\r\n]/g, ''))}
          placeholder={t('campaign.wizard.trackLink.textPh')}
          className="pl-9"
        />
      </div>
      <div className="flex items-center gap-2">
        <div className="relative flex-1">
          <Link2 className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input
            aria-label={t('campaign.wizard.trackLink.url')}
            inputMode="url"
            autoFocus={seed.edit || !!seed.text}
            value={url}
            onChange={(e) => setUrl(e.target.value)}
            onBlur={() => setTouched(true)}
            placeholder={t('campaign.wizard.trackLink.urlPh')}
            className="pl-9"
            aria-invalid={showError || undefined}
            aria-describedby={showError ? errorId : undefined}
          />
        </div>
        <Button type="submit" variant="ghost" size="sm" className="w-20 font-semibold text-brand-600 hover:text-brand-700" disabled={!ok}>
          {t('campaign.wizard.trackLink.apply')}
        </Button>
      </div>
      {showError && (
        <p id={errorId} className="text-xs text-danger">
          {t('campaign.wizard.trackLink.urlInvalid')}
        </p>
      )}
      {note && <p className={cn('text-xs', full ? 'text-danger' : 'text-muted-foreground')}>{note}</p>}
    </form>
  )
}

/** Thay [start, end) của `text` bằng `snippet`, thêm khoảng trắng ngăn cách nếu cần; trả nội dung mới và vị trí con trỏ sau snippet. */
function splice(text: string, start: number, end: number, snippet: string) {
  const before = text.slice(0, start)
  const after = text.slice(end)
  const head = `${before}${before && !/\s$/.test(before) ? ' ' : ''}${snippet}`
  return { text: `${head}${after && !/^\s/.test(after) ? ' ' : ''}${after}`, caret: head.length }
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
  const links = linksOf(a)
  // SMS đếm theo chữ người nhận đọc: {{mtung}} tính là "mtung"
  const smsLen = displayText(a.content, links).length
  const segments = smsLen <= 160 ? 1 : Math.ceil(smsLen / 153)
  const [linkSeed, setLinkSeed] = React.useState<LinkSeed | null>(null)
  // Đơn vị đang chọn của thời gian chờ (Ngày / Giờ / Phút); khởi tạo theo số phút đã lưu
  const [delayUnit, setDelayUnit] = React.useState<DelayUnit>(() => splitDelay(a.delayMinutes).unit)
  const delayValue = a.delayMinutes / DELAY_FACTOR[delayUnit]
  // Vùng chọn khi rời ô nội dung (bấm nút chèn): chữ đang bôi đen bị thay bằng mã link; chưa vào ô lần nào → chèn vào cuối
  const sel = React.useRef<{ start: number; end: number } | null>(null)
  const range = () => {
    const len = (a.content ?? '').length
    const r = sel.current ?? { start: len, end: len }
    return { start: Math.min(r.start, len), end: Math.min(r.end, len) }
  }
  const openLink = (open: boolean) => {
    if (!open) return setLinkSeed(null)
    const { start, end } = range()
    const selected = (a.content ?? '').slice(start, end).trim()
    // Bôi đen "abc.com" → điền ô URL; bôi đen chữ khác (kể cả {{mã}}) → điền ô văn bản hiển thị
    setLinkSeed(
      looksLikeUrl(selected)
        ? { text: '', url: selected, edit: false }
        : { text: selected.replace(/[{}\r\n]+/g, ' ').trim().slice(0, MAX_LINK_TEXT), url: '', edit: false },
    )
  }
  /**
   * Áp dụng: lưu/đổi link rồi đặt `{{văn bản}}` vào nội dung — thay chữ đang bôi đen; không bôi đen thì thay URL đó nếu
   * đã gõ sẵn trong nội dung; nếu không thì chèn tại con trỏ (trừ khi chỉ đổi URL của mã đã có trong nội dung).
   */
  const applyLink = (link: TrackingLink, typedUrl: string, edit: boolean) => {
    const at = links.findIndex((l) => l.text.trim() === link.text)
    const nextLinks = at >= 0 ? links.map((l, i) => (i === at ? link : l)) : [...links, link]
    let content = a.content ?? ''
    if (!edit) {
      const token = linkToken(link.text)
      const { start, end } = range()
      const replaced = start < end ? null : replaceUrl(content, [link.url, typedUrl], token)
      if (replaced != null && replaced !== content) content = replaced
      else if (start < end || !(at >= 0 && usedLinkTexts(content).has(link.text))) {
        const r = splice(content, start, end, token)
        content = r.text
        sel.current = { start: r.caret, end: r.caret }
      }
    }
    onChange({ ...a, content, trackingLinks: nextLinks })
    setLinkSeed(null)
  }
  /** Bỏ link: mã trong nội dung trở lại thành chữ thường. */
  const removeLink = (link: TrackingLink) =>
    onChange({ ...a, trackingLinks: links.filter((l) => l !== link), content: unlinkText(a.content, link.text) })
  const usedTexts = usedLinkTexts(a.content)
  const contentUnknown = unknownTokens(a.content, links)
  const badLinks = invalidLinks(links)
  const contentError = [
    ...(contentUnknown.length ? [t('campaign.wizard.unknownParams', { list: contentUnknown.join(', ') })] : []),
    ...(badLinks.length ? [t('campaign.wizard.trackLink.invalid', { list: badLinks.map((l) => linkToken(l.text ?? '')).join(', ') })] : []),
  ]
  const balTypeId = CGGW_BAL_TYPE[a.type]
  const giftAmountError = balTypeId != null && a.amount != null && Number(a.amount) !== 0 && !validGiftAmount(a.amount) ? t('campaign.wizard.err.giftAmount') : null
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
            <Input type="number" min={0} step={1} className="h-7 w-16 px-2 text-xs" aria-label={t('campaign.wizard.waitAfter')} value={Number.isInteger(delayValue) ? delayValue : +delayValue.toFixed(2)} onChange={(e) => onChange({ ...a, delayMinutes: Math.round(Math.max(0, Number(e.target.value) || 0) * DELAY_FACTOR[delayUnit]) })} />
            <Select
              size="sm"
              className="h-7 w-[84px] px-2 text-xs"
              aria-label={t('campaign.wizard.delayUnitLabel')}
              value={delayUnit}
              onValueChange={(v) => {
                const u = v as DelayUnit
                setDelayUnit(u)
                onChange({ ...a, delayMinutes: Math.round(delayValue * DELAY_FACTOR[u]) })
              }}
              options={DELAY_UNITS.map((u) => ({ value: u, label: t(`campaign.wizard.delayUnit.${u}`) }))}
            />
          </span>
        )}
        <Button variant="ghost" size="icon-sm" className="ml-auto text-muted-foreground hover:text-danger" onClick={onRemove} aria-label={t('common.delete')}>
          <Trash2 />
        </Button>
      </div>
      <div className="grid gap-4 p-4">
        {senderChannel && <SenderSelect a={a} channel={senderChannel} defaultSms={defaultSms} onChange={onChange} />}
        {a.type === 'NOTIFICATION_WHATSAPP' && <WhatsAppAction a={a} onChange={onChange} />}
        {a.type === 'NOTIFICATION_USSD' && <UssdScriptPicker a={a} onChange={onChange} />}
        {NEEDS_CONTENT.includes(a.type) && (
          <Field label={t('campaign.wizard.content')} required>
            <Textarea
              rows={3}
              value={a.content ?? ''}
              onChange={(e) => onChange({ ...a, content: e.target.value })}
              onBlur={(e) => (sel.current = { start: e.currentTarget.selectionStart, end: e.currentTarget.selectionEnd })}
              placeholder={t('campaign.wizard.contentPh')}
              aria-invalid={contentError.length > 0 || undefined}
            />
            {a.type === 'NOTIFICATION_SMS' && (
              <span className={cn('justify-self-end text-xs text-muted-foreground tabular', smsLen > 459 && 'text-danger')}>{t('campaign.wizard.smsCounter', { n: smsLen, seg: segments })}</span>
            )}
            {contentError.map((msg) => (
              <p key={msg} className="text-xs text-danger">
                {msg}
              </p>
            ))}
            {TRACK_LINK_ACTIONS.includes(a.type) && (
              <div className="grid justify-items-start gap-2 pt-1">
                <Popover open={linkSeed != null} onOpenChange={openLink}>
                  <PopoverTrigger asChild>
                    <Button type="button" variant="soft" size="sm" className="border border-brand-200">
                      <Link2 />
                      {t('campaign.wizard.trackLink.button')}
                    </Button>
                  </PopoverTrigger>
                  <PopoverContent align="start" className="w-[28rem] max-w-[calc(100vw-2rem)]" aria-label={t('campaign.wizard.trackLink.button')} onOpenAutoFocus={(e) => e.preventDefault()}>
                    {linkSeed && (
                      <TrackLinkForm
                        key={`${linkSeed.edit}|${linkSeed.text}|${linkSeed.url}`}
                        seed={linkSeed}
                        links={links}
                        onApply={(link, typedUrl) => applyLink(link, typedUrl, linkSeed.edit)}
                      />
                    )}
                  </PopoverContent>
                </Popover>
                <p className="flex gap-1.5 text-xs text-muted-foreground">
                  <Info className="mt-px size-3.5 shrink-0" />
                  {t('campaign.wizard.trackLink.hint')}
                </p>
                {links.length > 0 && (
                  <ul className="grid w-full gap-1.5" aria-label={t('campaign.wizard.trackLink.list')}>
                    {links.map((l, i) => {
                      const token = linkToken(l.text ?? '')
                      return (
                        <li key={`${i}|${l.text}`} className="flex min-w-0 items-center gap-2 rounded-lg border bg-muted/40 py-1 pr-1 pl-2.5 text-xs">
                          <Link2 className="size-3.5 shrink-0 text-brand-600" />
                          <span className="shrink-0 font-semibold">{token}</span>
                          <ArrowRight className="size-3 shrink-0 text-muted-foreground" />
                          <a href={l.url} target="_blank" rel="noreferrer noopener" title={l.url} className="min-w-0 truncate text-muted-foreground hover:text-foreground hover:underline">
                            {l.url}
                          </a>
                          {!usedTexts.has((l.text ?? '').trim()) && (
                            <Badge variant="warning" className="shrink-0">
                              {t('campaign.wizard.trackLink.unused')}
                            </Badge>
                          )}
                          <span className="ml-auto flex shrink-0">
                            <Button
                              type="button"
                              variant="ghost"
                              size="icon-sm"
                              className="text-muted-foreground"
                              onClick={() => setLinkSeed({ text: l.text, url: l.url, edit: true })}
                              aria-label={t('campaign.wizard.trackLink.edit', { token })}
                              title={t('campaign.wizard.trackLink.edit', { token })}
                            >
                              <Pencil />
                            </Button>
                            <Button
                              type="button"
                              variant="ghost"
                              size="icon-sm"
                              className="text-muted-foreground hover:text-danger"
                              onClick={() => removeLink(l)}
                              aria-label={t('campaign.wizard.trackLink.remove', { token })}
                              title={t('campaign.wizard.trackLink.remove', { token })}
                            >
                              <X />
                            </Button>
                          </span>
                        </li>
                      )
                    })}
                  </ul>
                )}
              </div>
            )}
          </Field>
        )}
        {NEEDS_AMOUNT.includes(a.type) && (
          <div className="flex flex-wrap items-start gap-4">
            <Field
              label={`${t('campaign.wizard.amount')} (${AMOUNT_UNIT[a.type]})`}
              required
              hint={balTypeId != null ? t('campaign.wizard.cggwBal', { id: balTypeId, name: t(`charging.balType.${balTypeId}`) }) : undefined}
              error={giftAmountError}
              className="w-48"
            >
              <Input
                type="number"
                min={0}
                max={balTypeId != null ? CGGW_MAX_AMOUNT : undefined}
                step={balTypeId != null ? 1 : 'any'}
                value={a.amount ?? 0}
                onChange={(e) => onChange({ ...a, amount: Number(e.target.value) })}
                aria-invalid={!!giftAmountError || undefined}
              />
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

/** Các thẻ hành động của một nhóm, nối bằng mũi tên, và nút "Thêm hành động". */
function ActionList({ group, defaultSms, onChange }: { group: ActionGroup; defaultSms: string | null; onChange: (patch: Partial<ActionGroup>) => void }) {
  return (
    <div className="grid gap-2">
      {group.actions.map((a, i) => (
        <div key={a.id}>
          {i > 0 && (
            <div className="flex justify-center py-1 text-muted-foreground">
              <ArrowDown className="size-4" />
            </div>
          )}
          <ActionEditor
            a={a}
            index={i}
            sequential={group.mode === 'SEQUENTIAL'}
            defaultSms={defaultSms}
            onChange={(na) => onChange({ actions: group.actions.map((x) => (x.id === a.id ? na : x)) })}
            onRemove={() => onChange({ actions: group.actions.filter((x) => x.id !== a.id) })}
          />
        </div>
      ))}
      <div className="pt-2">
        <AddActionMenu onAdd={(type) => onChange({ actions: [...group.actions, newAction(type, defaultSms)] })} />
      </div>
    </div>
  )
}

type StepProps = { groups: ActionGroup[]; defaultSms: string | null; onChange: (g: ActionGroup[]) => void }

/** Bước 3 · Hành động: Thử nghiệm chia nhóm A/B + nhóm đối chứng; Chính thức chỉ có một danh sách hành động. */
export function ActionsStep({ mode, ...props }: StepProps & { mode: CampaignMode }) {
  return mode === 'TEST' ? <AbTestGroups {...props} /> : <OfficialActions {...props} />
}

/**
 * Chính thức: không chia nhóm khách hàng, mọi khách hàng của tệp nhận cùng chuỗi hành động. Chỉ sửa nhóm không đối chứng
 * đầu tiên (`groupsForMode`); bản nháp đổi từ Thử nghiệm sang, hoặc chiến dịch cũ, còn nhóm khác thì báo các nhóm đó bị bỏ
 * khi lưu.
 */
function OfficialActions({ groups, defaultSms, onChange }: StepProps) {
  const { t } = useTranslation()
  const main = groups.find((g) => !g.isControl)
  const dropped = groups.filter((g) => g !== main)
  const group: ActionGroup = main ?? { id: '', name: `${t('campaign.wizard.group')} A`, allocationPercent: 100, isControl: false, mode: 'SEQUENTIAL', actions: [] }
  // Chưa có nhóm nhận tin (bản nháp Thử nghiệm đã xoá hết, chỉ còn đối chứng): thao tác đầu tiên tạo nhóm
  const update = (patch: Partial<ActionGroup>) =>
    onChange(main ? groups.map((g) => (g.id === main.id ? { ...g, ...patch } : g)) : [...groups, { ...group, id: uid(), ...patch }])

  return (
    <div className="grid gap-5">
      {dropped.length > 0 && (
        <p role="status" className="flex gap-2 rounded-xl border border-warning/25 bg-warning-soft/70 px-4 py-3 text-sm">
          <Info className="mt-0.5 size-4 shrink-0 text-warning" />
          <span>{t('campaign.wizard.officialDropped', { list: dropped.map((g) => g.name).join(', ') })}</span>
        </p>
      )}
      <Field label={t('campaign.wizard.execMode')} className="w-44">
        <Select value={group.mode} onValueChange={(v) => update({ mode: v as ActionGroup['mode'] })} options={(['SEQUENTIAL', 'PARALLEL'] as const).map((m) => ({ value: m, label: t(`campaign.wizard.mode.${m}`) }))} />
      </Field>
      <ActionList group={group} defaultSms={defaultSms} onChange={update} />
    </div>
  )
}

/** Thử nghiệm: các nhóm A/B (tên, phân bổ, cách thực hiện) và công tắc nhóm đối chứng; tổng phân bổ phải đủ 100%. */
function AbTestGroups({ groups, defaultSms, onChange }: StepProps) {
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
            <ActionList group={g} defaultSms={defaultSms} onChange={(patch) => update(g.id, patch)} />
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
