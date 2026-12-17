import type { TFunction } from 'i18next'
import type { CampaignSchedule, RecurUnit, ScheduleFrame } from '@/api/types'
import { fmtNumber } from '@/lib/format'

/*
 * Lịch chạy chiến dịch (SRS 3.2.5, UI LaoAds "Thời gian chạy chiến dịch"). Trần khớp CampaignService
 * (MAX_SCHEDULE_FRAMES / MAX_FRAME_EVERY / MAX_FRAME_RUNS).
 */
export const MAX_FRAMES = 10
export const MAX_EVERY = 99
export const MAX_RUNS = 1000
export const UNITS: RecurUnit[] = ['DAY', 'WEEK', 'MONTH']
/** Thứ 2 → Chủ nhật (0 = CN như Date.getDay) */
export const WEEK_ORDER = [1, 2, 3, 4, 5, 6, 0]
/** Tuần trong tháng: 1..4, -1 = tuần cuối */
export const ORDINALS = [1, 2, 3, 4, -1]
/** Ngày trong tháng: 1..31, -1 = ngày cuối tháng */
export const MONTH_DAYS = [...Array.from({ length: 31 }, (_, i) => i + 1), -1]

const HH_MM = /^([01]\d|2[0-3]):[0-5]\d$/

export const toLocal = (iso: string | null | undefined) => (iso ? new Date(iso).toLocaleString('sv-SE').slice(0, 16).replace(' ', 'T') : '')
export const fromLocal = (v: string) => (v ? new Date(v).toISOString() : null)

export const sortWeek = (days: number[]) => [...new Set(days)].sort((a, b) => WEEK_ORDER.indexOf(a) - WEEK_ORDER.indexOf(b))

export const newFrame = (): ScheduleFrame => ({ unit: 'DAY', every: 1, sendTime: '09:00' })

export type FrameView = ScheduleFrame & { weekdays: number[]; monthMode: 'DAY' | 'WEEKDAY'; monthDay: number; weekOrdinal: number; weekday: number }

/**
 * Giá trị nâng cao còn trống lấy theo ngày bắt đầu của khoảng (cùng nghĩa với BE / engine: tắt cài đặt nâng cao =
 * lặp theo thứ / ngày của thời gian bắt đầu), để màn hình hiện đúng cái sẽ chạy.
 */
export function withDefaults(f: ScheduleFrame, startAt: string | null | undefined): FrameView {
  const d = startAt ? new Date(startAt) : new Date()
  const day = d.getDate()
  const ordinal = Math.ceil(day / 7)
  return {
    ...f,
    weekdays: f.weekdays ?? [d.getDay()],
    monthMode: f.monthMode ?? 'DAY',
    monthDay: f.monthDay ?? day,
    weekOrdinal: f.weekOrdinal ?? (ordinal > 4 ? -1 : ordinal),
    weekday: f.weekday ?? d.getDay(),
  }
}

/**
 * Mở chiến dịch đã lưu: lịch lặp cũ (một chu kỳ every/unit/weekdays/sendTime) thành một khung thời gian; lịch nào cũng
 * có sẵn ít nhất một khung để chuyển sang "Theo chu kỳ" là có ngay khung 1.
 */
export function loadSchedule(s: CampaignSchedule): CampaignSchedule {
  if (s.frames?.length) return s
  if (s.type !== 'RECURRING' || !s.unit) return { ...s, frames: [newFrame()] }
  const every = s.every ?? 1
  const weekdays = s.unit === 'WEEK' && s.weekdays?.length ? s.weekdays : null
  return { ...s, advanced: every !== 1 || weekdays != null, frames: [{ unit: s.unit, every, sendTime: s.sendTime ?? '09:00', weekdays }] }
}

/**
 * Bản gửi BE: bỏ trường lịch cũ; không phải lịch lặp thì không gửi khung. Tắt nâng cao → chỉ còn chu kỳ + giờ
 * (mỗi 1 đơn vị, theo ngày bắt đầu, không giới hạn lần lặp); bật → điền giá trị đang hiển thị, chỉ giữ trường hợp đơn vị.
 */
export function scheduleForSave(s: CampaignSchedule): CampaignSchedule {
  const base: CampaignSchedule = { type: s.type, startAt: s.startAt, endAt: s.endAt, silentHours: s.silentHours, every: null, unit: null, weekdays: null, sendTime: null }
  if (s.type !== 'RECURRING') return { ...base, advanced: null, frames: null }
  const advanced = !!s.advanced
  const frames = (s.frames ?? []).map((raw): ScheduleFrame => {
    if (!advanced) return { unit: raw.unit, every: 1, sendTime: raw.sendTime }
    const f = withDefaults(raw, s.startAt)
    const out: ScheduleFrame = { unit: f.unit, every: f.every ?? 1, sendTime: f.sendTime, maxRuns: f.maxRuns ?? null }
    if (f.unit === 'WEEK') out.weekdays = sortWeek(f.weekdays)
    if (f.unit === 'MONTH') {
      out.monthMode = f.monthMode
      if (f.monthMode === 'DAY') out.monthDay = f.monthDay
      else Object.assign(out, { weekOrdinal: f.weekOrdinal, weekday: f.weekday })
    }
    return out
  })
  return { ...base, advanced, frames }
}

export interface ScheduleError {
  key: string
  values?: Record<string, unknown>
}

const isInt = (v: number, min: number, max: number) => Number.isInteger(v) && v >= min && v <= max

/** Kiểm như BE lúc gửi duyệt (validateForSubmit), báo lỗi đầu tiên kèm số khung. */
export function validateSchedule(s: CampaignSchedule): ScheduleError | null {
  if (s.type === 'NOW') return null
  if (!s.startAt) return { key: 'campaign.wizard.err.start' }
  if (s.type === 'RECURRING' && !s.endAt) return { key: 'campaign.wizard.err.end' }
  if (s.endAt && Date.parse(s.endAt) <= Date.parse(s.startAt)) return { key: 'campaign.wizard.err.endBeforeStart' }
  if (s.type !== 'RECURRING') return null
  const frames = s.frames ?? []
  if (!frames.length) return { key: 'campaign.wizard.err.frames' }
  for (const [i, raw] of frames.entries()) {
    const n = i + 1
    if (!HH_MM.test(raw.sendTime ?? '')) return { key: 'campaign.wizard.err.frameTime', values: { n } }
    if (!s.advanced) continue
    const f = withDefaults(raw, s.startAt)
    if (f.every != null && !isInt(f.every, 1, MAX_EVERY)) return { key: 'campaign.wizard.err.frameEvery', values: { n, max: MAX_EVERY } }
    if (f.unit === 'WEEK' && !f.weekdays.length) return { key: 'campaign.wizard.err.frameWeekdays', values: { n } }
    if (f.maxRuns != null && !isInt(f.maxRuns, 1, MAX_RUNS)) return { key: 'campaign.wizard.err.frameMaxRuns', values: { n, max: fmtNumber(MAX_RUNS) } }
  }
  return null
}

/** "Mỗi 2 tuần vào T2, T3 lúc 06:50 · tối đa 5 lần" — dùng ở bước tổng quan và trang chi tiết. */
export function describeFrame(f: ScheduleFrame, advanced: boolean, t: TFunction): string {
  const every = advanced ? (f.every ?? 1) : 1
  const parts = [every === 1 ? t(`campaign.wizard.everyOne.${f.unit}`) : t('campaign.wizard.everyN', { n: every, unit: t(`campaign.wizard.unit.${f.unit}`) })]
  if (advanced && f.unit === 'WEEK' && f.weekdays?.length) {
    parts.push(t('campaign.wizard.onDays', { days: sortWeek(f.weekdays).map((d) => t(`weekday.${d}`)).join(', ') }))
  }
  if (advanced && f.unit === 'MONTH') {
    if (f.monthMode === 'WEEKDAY' && f.weekday != null && f.weekOrdinal != null) {
      parts.push(t('campaign.wizard.onNthWeekday', { day: t(`weekdayLong.${f.weekday}`), nth: t(`campaign.wizard.ordinal.${f.weekOrdinal}`).toLocaleLowerCase() }))
    } else if (f.monthDay != null) {
      parts.push(f.monthDay === -1 ? t('campaign.wizard.onLastDay') : t('campaign.wizard.onMonthDay', { day: f.monthDay }))
    }
  }
  parts.push(t('campaign.wizard.atTime', { time: f.sendTime }))
  const text = parts.join(' ')
  return advanced && f.maxRuns ? `${text} · ${t('campaign.wizard.maxRunsDesc', { n: f.maxRuns })}` : text
}
