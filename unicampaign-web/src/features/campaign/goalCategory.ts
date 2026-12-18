import type { TFunction } from 'i18next'
import type { GoalCategoryRef } from '@/api/types'

/** Tên mục tiêu chuẩn đã gắn; thêm "(đã tắt)" khi danh mục bị tắt sau khi gắn. null = chưa chọn. */
export function goalCategoryLabel(ref: GoalCategoryRef | null | undefined, t: TFunction): string | null {
  if (!ref) return null
  return ref.enabled ? ref.name : t('campaign.goalCategory.disabled', { name: ref.name })
}
