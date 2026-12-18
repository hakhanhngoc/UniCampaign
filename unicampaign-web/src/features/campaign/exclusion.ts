import type { CampaignRef } from '@/api/types'

/** Số chiến dịch loại trừ tối đa — khớp CampaignService.MAX_EXCLUDED_CAMPAIGNS. */
export const MAX_EXCLUDED = 20

/** "UNI-0012 · Tên chiến dịch" — dùng ở chip, bước xem lại, màn chi tiết và khung duyệt. */
export function campaignRefLabel(c: Pick<CampaignRef, 'code' | 'name'>) {
  return `${c.code} · ${c.name}`
}
