import {
  CircleDollarSign,
  Coins,
  Gift,
  MessageCircle,
  MessageSquareText,
  Phone,
  PhoneCall,
  Wallet,
  Wifi,
  type LucideIcon,
} from 'lucide-react'
import type { ActionGroup, ActionType, CampaignAction, CampaignMode, Channel, EventTemplate, SenderChannel, TrackingLink } from '@/api/types'

/**
 * Kênh đầu số của hành động: SMS chọn đầu số, WhatsApp chọn brand. USSD không chọn đầu số / nội dung — gửi theo kịch bản
 * của hệ thống USSD Push (programId lưu trong templateId).
 */
export const SENDER_CHANNEL_OF: Partial<Record<ActionType, SenderChannel>> = { NOTIFICATION_SMS: 'SMS', NOTIFICATION_WHATSAPP: 'WHATSAPP' }

/** Mã trong danh sách khớp `id` — không phân biệt hoa thường, như BE đối chiếu khi gửi duyệt; null nếu không có. */
export function matchSender(codes: string[], id: string | null | undefined): string | null {
  const key = id?.trim().toUpperCase()
  return (key && codes.find((c) => c.toUpperCase() === key)) || null
}

/** Hành động SMS chưa chọn đầu số → đầu số SMS mặc định (đầu số đầu tiên workspace được dùng). */
export function withDefaultSender(groups: ActionGroup[], defaultSms: string | null): ActionGroup[] {
  if (!defaultSms) return groups
  return groups.map((g) => ({ ...g, actions: g.actions.map((a) => (a.type === 'NOTIFICATION_SMS' && !a.senderId?.trim() ? { ...a, senderId: defaultSms } : a)) }))
}

/**
 * Nhóm hành động được lưu / tính chi phí / bắn thử theo hình thức chạy. Chỉ chiến dịch Thử nghiệm có A/B và nhóm đối chứng;
 * Chính thức chỉ có một nhóm (nhóm không đối chứng đầu tiên, 100%) nhận mọi khách hàng của tệp. Bản nháp vẫn giữ các nhóm
 * khác cho tới khi lưu, nên đổi lại Thử nghiệm trước khi lưu thì không mất gì. BE kiểm lại khi gửi duyệt.
 */
export function groupsForMode(groups: ActionGroup[], mode: CampaignMode): ActionGroup[] {
  if (mode === 'TEST') return groups
  const main = groups.find((g) => !g.isControl)
  return main ? [main.allocationPercent === 100 ? main : { ...main, allocationPercent: 100 }] : []
}

const ICONS: Record<ActionType, LucideIcon> = {
  NOTIFICATION_SMS: MessageSquareText,
  NOTIFICATION_WHATSAPP: MessageCircle,
  NOTIFICATION_USSD: Phone,
  TOP_UP: Wallet,
  ADD_MONEY: CircleDollarSign,
  ADD_PROMOTION: Gift,
  ADD_DATA: Wifi,
  ADD_SMS: MessageSquareText,
  ADD_CALL_MINUTES: PhoneCall,
}
export const actionIcon = (t: ActionType): LucideIcon => ICONS[t] ?? Coins

/** Đơn vị thời gian chờ giữa các hành động tuần tự; JSON vẫn lưu delayMinutes (phút). */
export type DelayUnit = 'DAY' | 'HOUR' | 'MINUTE'
export const DELAY_UNITS: DelayUnit[] = ['DAY', 'HOUR', 'MINUTE']
export const DELAY_FACTOR: Record<DelayUnit, number> = { DAY: 1440, HOUR: 60, MINUTE: 1 }
/** Tách số phút thành giá trị + đơn vị lớn nhất chia hết (0 → giờ, như trước khi có đơn vị). */
export function splitDelay(minutes: number): { value: number; unit: DelayUnit } {
  const m = Math.max(0, Math.round(minutes || 0))
  if (m === 0) return { value: 0, unit: 'HOUR' }
  const unit = DELAY_UNITS.find((u) => m % DELAY_FACTOR[u] === 0) ?? 'MINUTE'
  return { value: m / DELAY_FACTOR[unit], unit }
}

export const ACTION_CHANNEL: Partial<Record<ActionType, Channel>> = {
  NOTIFICATION_SMS: 'SMS',
  NOTIFICATION_WHATSAPP: 'WHATSAPP',
  NOTIFICATION_USSD: 'USSD',
}

/** Hành động cần nội dung văn bản (USSD lấy nội dung từ kịch bản) */
export const NEEDS_CONTENT: ActionType[] = ['NOTIFICATION_SMS']
/** Hành động viễn thông cần số lượng */
export const NEEDS_AMOUNT: ActionType[] = ['TOP_UP', 'ADD_MONEY', 'ADD_PROMOTION', 'ADD_DATA', 'ADD_SMS', 'ADD_CALL_MINUTES']
/** Hành động tặng có hạn dùng (số ngày) — khớp CampaignService.VALIDITY_TYPES (BE). */
export const VALIDITY_TYPES: ActionType[] = ['ADD_DATA', 'ADD_SMS', 'ADD_CALL_MINUTES', 'ADD_PROMOTION']
/** Trần hạn dùng — như BE (MAX_VALIDITY_DAYS) và AddDays của cộng thử CGGW. */
export const MAX_VALIDITY_DAYS = 3650
/**
 * Hành động cộng tài nguyên qua CGGW → BalTypeID OCS — khớp CggwGift (BE): bal_01 TK chính, bal_24 TK khuyến mại,
 * bal_19 data khuyến mại, bal_12 SMS, bal_14 phút gọi. Cộng tiền U-Money đi qua ví U-Money.
 */
export const CGGW_BAL_TYPE: Partial<Record<ActionType, number>> = {
  ADD_MONEY: 1,
  ADD_PROMOTION: 24,
  ADD_DATA: 19,
  ADD_SMS: 12,
  ADD_CALL_MINUTES: 14,
}
/** Trần số lượng CGGW nhận (charging < 1.000.000) — khớp CggwGift.MAX_AMOUNT (BE). */
export const CGGW_MAX_AMOUNT = 999_999
/** Số lượng gửi CGGW: số nguyên 1..CGGW_MAX_AMOUNT — như CampaignDispatcher.giftAmount (BE). */
export function validGiftAmount(v: number | null | undefined): boolean {
  return v != null && Number.isInteger(Number(v)) && Number(v) >= 1 && Number(v) <= CGGW_MAX_AMOUNT
}
export const AMOUNT_UNIT: Partial<Record<ActionType, string>> = {
  TOP_UP: 'Kip',
  ADD_MONEY: 'Kip',
  ADD_PROMOTION: 'Kip',
  ADD_DATA: 'MB',
  ADD_SMS: 'SMS',
  ADD_CALL_MINUTES: 'min',
}

/** Danh mục template sự kiện — khớp đúng enum BE CampaignEnums.EventTemplate (QA DEV-006) */
export const EVENT_TEMPLATES: EventTemplate[] = ['SIM_ACTIVATION_D0', 'TOPUP_FIRST_TIME', 'PACKAGE_EXPIRING_D3', 'BIRTHDAY']

// ───── Link tracking: nội dung chứa {{văn bản hiển thị}}, URL gốc lưu riêng trong trackingLinks của hành động; cùng quy tắc với BE (MessageParams) ─────
const TOKEN_RE = /\{\{([^{}\r\n]*)\}\}/g
const TEXT_RE = /^[^{}\r\n]+$/
export const MAX_URL_LENGTH = 2000
export const MAX_LINK_TEXT = 100
export const MAX_LINKS = 10
/** Hành động có nút "Chèn link tracking" (USSD không bấm được link). */
export const TRACK_LINK_ACTIONS: ActionType[] = ['NOTIFICATION_SMS']

/** Link của hành động; loại không hỗ trợ link luôn rỗng (BE cũng bỏ khi lưu). */
export const linksOf = (a: CampaignAction): TrackingLink[] => (TRACK_LINK_ACTIONS.includes(a.type) ? (a.trackingLinks ?? []) : [])
/** Mã của link trong nội dung. */
export const linkToken = (text: string) => `{{${text.trim()}}}`
/** Văn bản hiển thị dùng được: không trống, ≤ 100 ký tự, không ngoặc nhọn, không xuống dòng. */
export const validLinkText = (text: string) => {
  const v = text.trim()
  return !!v && v.length <= MAX_LINK_TEXT && TEXT_RE.test(v)
}
/** URL gốc dùng được: http(s)://, không khoảng trắng, không ngoặc nhọn. */
export const isHttpUrl = (url: string) => url.length <= MAX_URL_LENGTH && /^https?:\/\/[^\s{}]+$/i.test(url)
/** URL gõ thiếu giao thức (abc.xyz, //abc.xyz) → thêm https://. */
export function normalizeUrl(raw: string): string {
  const v = raw.trim()
  if (!v || /^[a-z][a-z0-9+.-]*:\/\//i.test(v)) return v
  return `https://${v.replace(/^\/+/, '')}`
}
/** Chữ bôi đen trông như URL (abc.com, https://unitel.la/km) → điền sẵn vào ô URL thay vì ô văn bản. */
export const looksLikeUrl = (text: string) => /^(https?:\/\/)?([\w-]+\.)+[a-z]{2,}(?::\d+)?([/?#][^\s{}]*)?$/i.test(text.trim())

const byText = (links: TrackingLink[]) => {
  const out = new Map<string, TrackingLink>()
  for (const l of links) if (validLinkText(l.text) && !out.has(l.text.trim())) out.set(l.text.trim(), l)
  return out
}
const tokens = (text: string | null | undefined) => (text && text.includes('{{') ? [...text.matchAll(TOKEN_RE)] : [])

/** Mã không khớp văn bản của link nào (so chính xác, bỏ khoảng trắng hai đầu), giữ cách viết, không trùng lặp. */
export function unknownTokens(text: string | null | undefined, links: TrackingLink[]): string[] {
  const known = byText(links)
  return [...new Set(tokens(text).filter((m) => !known.has(m[1].trim())).map((m) => m[0]))]
}
/** Văn bản (đã trim) của các link có mã trong các đoạn văn bản. */
export function usedLinkTexts(...texts: (string | null | undefined)[]): Set<string> {
  return new Set(texts.flatMap((t) => tokens(t).map((m) => m[1].trim())))
}
/** Nội dung như người nhận đọc: mã link → văn bản hiển thị (đếm ký tự SMS theo đó, như BE `displayText`). */
export function displayText(text: string | null | undefined, links: TrackingLink[]): string {
  if (!text) return ''
  const known = byText(links)
  return text.replace(TOKEN_RE, (m, inner: string) => known.get(inner.trim())?.text.trim() ?? m)
}
/** Link sai (văn bản / URL không hợp lệ, văn bản trùng) — chỉ có khi dữ liệu không đi qua popover. */
export function invalidLinks(links: TrackingLink[]): TrackingLink[] {
  const seen = new Set<string>()
  return links.filter((l) => {
    const v = l.text?.trim() ?? ''
    const dup = seen.has(v)
    seen.add(v)
    return !validLinkText(v) || dup || !isHttpUrl(l.url ?? '')
  })
}

const escapeRe = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
/** Thay URL gõ sẵn trong nội dung (đứng riêng, có thể kèm / cuối) bằng mã link; không thấy thì trả nguyên văn. */
export function replaceUrl(text: string, urls: string[], token: string): string {
  const alts = [...new Set(urls.map((u) => u.trim()).filter(Boolean))].sort((x, y) => y.length - x.length).map(escapeRe)
  if (!alts.length) return text
  const re = new RegExp(`(^|[\\s(])(?:${alts.join('|')})\\/?(?=$|[\\s.,!?;:)])`, 'gi')
  return text.replace(re, (_m, pre: string) => `${pre}${token}`)
}
/** Bỏ link: mã `{{text}}` trở lại thành chữ thường (văn bản còn, link mất — như "Bỏ liên kết" của Google Docs). */
export function unlinkText(text: string | null | undefined, linkText: string): string | null | undefined {
  if (!text) return text
  const v = linkText.trim()
  return text.replace(TOKEN_RE, (m, inner: string) => (inner.trim() === v ? v : m))
}
