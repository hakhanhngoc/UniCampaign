/*
 * Quy tắc chuỗi chiến dịch kế thừa ở phía FE (đặc tả Nhóm chiến dịch mục 5.1, 7.1, 7.2) — chỉ để ẩn / hiện nút và báo lỗi
 * sớm; BE (CampaignChainService, ChainSchedule) luôn kiểm tra lại.
 */
import { ApiError } from '@/api/client'
import type { CampaignInput, CampaignSchedule, CampaignStatus, RelativeSchedule } from '@/api/types'

/** Thứ tự trạng thái dùng chung cho thanh tình trạng nhóm, chú thích màu và bộ lọc nhiều trạng thái (đặc tả mục 3). */
export const STATUS_ORDER: CampaignStatus[] = ['DRAFT', 'PENDING_APPROVAL', 'REJECTED', 'SCHEDULED', 'RUNNING', 'PAUSED', 'CANCELLED', 'COMPLETED']

/** Đọc danh sách trạng thái trên URL dạng "A,B". */
export function parseStatuses(v: string | null): CampaignStatus[] {
  return (v ?? '').split(',').filter((s): s is CampaignStatus => (STATUS_ORDER as string[]).includes(s))
}

/** Nhóm chiến dịch không còn (đã xoá / không thuộc workspace) — BE trả 404: báo lỗi rồi về tab Nhóm chiến dịch (MSG-08). */
export function isGroupGone(e: unknown) {
  return e instanceof ApiError && e.status === 404
}

export const RELATIVE_TYPES = ['AFTER_INTERVAL', 'FIXED_DAY_IN_PERIOD'] as const
export type RelativeType = (typeof RELATIVE_TYPES)[number]

/** Số ngày "Chạy sau" tối đa — khớp ChainSchedule.MAX_OFFSET_DAYS */
export const MAX_OFFSET_DAYS = 366

export const isRelative = (s: CampaignSchedule | null | undefined) => s?.type === 'AFTER_INTERVAL' || s?.type === 'FIXED_DAY_IN_PERIOD'

/** Gốc chạy một lần (Ngay bây giờ / Theo lịch) hoặc lặp mỗi 1 tuần / mỗi 1 tháng, mọi khung cùng đơn vị (= ChainSchedule.rootScheduleSupported). */
export function rootScheduleSupported(s: CampaignSchedule | null | undefined): boolean {
  if (!s) return false
  if (s.type === 'NOW' || s.type === 'ONCE') return true
  if (s.type !== 'RECURRING') return false
  const frames = s.frames ?? []
  if (!frames.length) return false
  const unit = frames[0].unit
  return frames.every((f) => (f.unit === 'WEEK' || f.unit === 'MONTH') && f.unit === unit && (!s.advanced || f.every == null || f.every === 1))
}

/**
 * Hiện nút "Lưu và tạo chiến dịch kế thừa" / "Lưu và tạo kế thừa tiếp" (mục 5.1): thuộc nhóm, theo danh sách cố định,
 * mục tiêu tự động AUTO_OCS, và — với gốc — lịch được hỗ trợ.
 */
export function canSpawnInherited(d: CampaignInput): boolean {
  if (d.groupId == null || d.type !== 'STATIC' || d.goal.mode !== 'AUTO_OCS') return false
  return d.parentCampaignId != null || rootScheduleSupported(d.schedule)
}

/** Lịch gửi BE của chiến dịch kế thừa: chỉ kiểu + lịch tương đối + khung giờ không gửi; ngày kết thúc do BE gán theo gốc. */
export function relativeForSave(s: CampaignSchedule): CampaignSchedule {
  const type = isRelative(s) ? s.type : 'AFTER_INTERVAL'
  const r: RelativeSchedule = s.relative ?? { runTime: null }
  const relative: RelativeSchedule =
    type === 'AFTER_INTERVAL' ? { offsetDays: r.offsetDays ?? null, fixedDay: null, runTime: r.runTime ?? null } : { offsetDays: null, fixedDay: r.fixedDay ?? null, runTime: r.runTime ?? null }
  return { type, startAt: null, endAt: null, silentHours: s.silentHours, every: null, unit: null, weekdays: null, sendTime: null, advanced: null, frames: null, relative }
}

/** Lỗi nhập của lịch tương đối (đủ trường) — key trong campaign.wizard.err; lỗi theo kỳ do BE trả qua bản xem trước. */
export function validateRelative(s: CampaignSchedule): string | null {
  const r = s.relative
  if (s.type === 'AFTER_INTERVAL') {
    const n = r?.offsetDays
    if (n == null || !Number.isInteger(n) || n < 1 || n > MAX_OFFSET_DAYS) return 'campaign.wizard.err.relativeOffset'
  } else if (s.type === 'FIXED_DAY_IN_PERIOD') {
    const f = r?.fixedDay
    if (!f || (f.mode === 'DAY_OF_MONTH' ? f.day == null : f.weekday == null)) return 'campaign.wizard.err.relativeDay'
  }
  if (!r?.runTime || !/^\d{2}:\d{2}$/.test(r.runTime)) return 'campaign.wizard.err.relativeTime'
  return null
}

/** Tóm tắt lịch tương đối (bước Xem lại, Chi tiết chiến dịch): "Chạy sau 3 ngày · 09:00", "Ngày 5 · 09:00", "Tuần cuối · Thứ 6 · 09:00". */
export function describeRelative(s: CampaignSchedule, t: (k: string, o?: Record<string, unknown>) => string): string {
  const r = s.relative
  if (!r) return ''
  const parts: string[] = []
  if (s.type === 'AFTER_INTERVAL') parts.push(`${t('chain.schedule.runAfter')} ${r.offsetDays ?? '—'} ${t('chain.schedule.days')}`)
  const f = r.fixedDay
  if (s.type === 'FIXED_DAY_IN_PERIOD' && f) {
    if (f.mode === 'DAY_OF_MONTH') parts.push(f.day === -1 ? t('campaign.wizard.lastDay') : t('campaign.wizard.monthDay', { day: f.day }))
    else {
      if (f.week != null) parts.push(t(`campaign.wizard.ordinal.${f.week}`))
      if (f.weekday != null) parts.push(t(`weekdayLong.${f.weekday}`))
    }
  }
  if (r.runTime) parts.push(r.runTime)
  return parts.join(' · ')
}
