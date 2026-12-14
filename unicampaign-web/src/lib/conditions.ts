import type { SegmentCondition } from '@/api/types'

/** Trần số điều kiện một bộ lọc — khớp SegmentSqlBuilder.MAX_CONDITIONS / CampaignService.MAX_JOURNEY_CONDITIONS (BE). */
export const MAX_CONDITIONS = 20

/** Điều kiện đã nhập đủ giá trị (BETWEEN cần cả hai đầu). */
export const isComplete = (c: SegmentCondition) =>
  !!c.field && (c.operator === 'IS_NULL' || (c.value !== '' && (c.operator !== 'BETWEEN' || !!c.valueTo)))
