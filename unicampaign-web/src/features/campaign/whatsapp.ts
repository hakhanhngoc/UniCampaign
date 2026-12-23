import type { WhatsAppMessage, WhatsAppTemplate } from '@/api/types'

/** Header template cần link tệp công khai khi gửi (BE: WhatsAppComposer.MEDIA_HEADERS). */
export const WA_MEDIA_HEADERS = ['IMAGE', 'VIDEO', 'DOCUMENT']

/** Cùng tên template có thể có ở nhiều ngôn ngữ — khoá chọn = tên + ngôn ngữ. */
export const waTemplateKey = (name: string | null | undefined, lang: string | null | undefined) => `${name ?? ''}|${lang ?? ''}`

export const waNeedsHeader = (headerType: string | null | undefined) => !!headerType && WA_MEDIA_HEADERS.includes(headerType.toUpperCase())

/**
 * Tin của template vừa chọn: giữ giá trị đã nhập theo vị trí, đủ số ô tham số thân / nút của template; header media
 * giữ link đã nhập, header khác bỏ.
 */
export function waMessageFor(tpl: WhatsAppTemplate, prev: WhatsAppMessage | null | undefined): WhatsAppMessage {
  const resize = (arr: string[] | undefined, n: number) => Array.from({ length: n }, (_, i) => arr?.[i] ?? '')
  const media = waNeedsHeader(tpl.headerType)
  return {
    templateLang: tpl.language,
    params: resize(prev?.params, tpl.bodyParams),
    headerType: tpl.headerType,
    header: media ? (prev?.header ?? null) : null,
    buttonParams: resize(prev?.buttonParams, tpl.buttonParams),
  }
}

/** Lỗi đầu tiên của tin WhatsApp (key i18n) hoặc null — cùng quy tắc với BE CampaignService.validateWhatsApp. */
export function waMessageError(templateId: string | null | undefined, m: WhatsAppMessage | null | undefined): string | null {
  if (!templateId?.trim()) return 'campaign.wizard.err.waTemplate'
  if (!m?.templateLang?.trim()) return 'campaign.wizard.err.waTemplate'
  if (waNeedsHeader(m.headerType)) {
    const h = m.header?.trim()
    if (!h) return 'campaign.wizard.err.waHeader'
    if (!/^https?:\/\/\S+$/i.test(h)) return 'campaign.wizard.err.waHeaderUrl'
  }
  if ([...(m.params ?? []), ...(m.buttonParams ?? [])].some((p) => !p?.trim())) return 'campaign.wizard.err.waParams'
  return null
}
