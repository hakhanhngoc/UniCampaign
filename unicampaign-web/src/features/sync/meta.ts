import type { TFunction } from 'i18next'
import type { BadgeVariant } from '@/components/ui/badge'
import type { SyncRunStatus, SyncSourceType } from '@/api/types'

/** Mẫu URL JDBC theo loại nguồn (BE chỉ nhận đúng tiền tố — xem SyncEnums.SourceType). */
export const URL_TEMPLATE: Record<SyncSourceType, string> = {
  ORACLE: 'jdbc:oracle:thin:@//host:1521/SERVICE',
  HIVE: 'jdbc:hive2://host:10000/default',
  POSTGRES: 'jdbc:postgresql://host:5432/db',
  MYSQL: 'jdbc:mysql://host:3306/db',
  MARIADB: 'jdbc:mariadb://host:3306/db',
}
export const URL_PREFIXES: Record<SyncSourceType, string[]> = {
  ORACLE: ['jdbc:oracle:'],
  HIVE: ['jdbc:hive2:'],
  POSTGRES: ['jdbc:postgresql:'],
  MYSQL: ['jdbc:mysql:', 'jdbc:mariadb:'],
  MARIADB: ['jdbc:mariadb:', 'jdbc:mysql:'],
}
/** URL có đúng tiền tố của loại nguồn không (BE kiểm tra lại). */
export function urlMatchesType(type: SyncSourceType, url: string) {
  const u = url.trim().toLowerCase()
  return URL_PREFIXES[type].some((p) => u.startsWith(p))
}

export const RUN_TONE: Record<SyncRunStatus, BadgeVariant> = {
  RUNNING: 'info',
  SUCCESS: 'success',
  FAILED: 'danger',
  BLOCKED: 'warning',
}

/**
 * Bảng ảnh chụp thuê bao theo ngày mà tệp khách hàng Từ thuộc tính đọc — đích chính của đồng bộ OCS all_report_stl_new.
 * Chỉ nạp bằng DAY_PARTITION (BE bắt buộc).
 */
export const SUBSCRIBER_SNAPSHOT_TABLE = 'lads_subscriber_snapshot'

// ───────────── Cron (cú pháp Quartz: giây phút giờ ngày tháng thứ [năm], giờ Lào) ─────────────
export type CronMode = 'MANUAL' | 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'MINUTES' | 'HOURS' | 'CUSTOM'
export const CRON_MODES: CronMode[] = ['MANUAL', 'DAILY', 'WEEKLY', 'MONTHLY', 'HOURS', 'MINUTES', 'CUSTOM']
/** Quartz: 1 = Chủ nhật … 7 = Thứ bảy */
export const QUARTZ_DOW = [2, 3, 4, 5, 6, 7, 1]

export interface CronParts {
  mode: CronMode
  hh: number
  mm: number
  /** thứ trong tuần (Quartz 1..7) */
  dow: number
  /** ngày trong tháng 1..31 */
  day: number
  /** mỗi n phút / n giờ */
  every: number
  custom: string
}

export const DEFAULT_CRON: CronParts = { mode: 'DAILY', hh: 2, mm: 0, dow: 2, day: 1, every: 15, custom: '' }

const inRange = (n: number, lo: number, hi: number) => Number.isInteger(n) && n >= lo && n <= hi

/** Nhận dạng biểu thức về một mẫu dựng sẵn; không khớp → CUSTOM (giữ nguyên chuỗi). */
export function parseCron(expr: string | null | undefined): CronParts {
  const e = (expr ?? '').trim().replace(/\s+/g, ' ')
  if (!e) return { ...DEFAULT_CRON, mode: 'MANUAL' }
  const base = { ...DEFAULT_CRON, custom: e }
  let m = e.match(/^0 (\d{1,2}) (\d{1,2}) \* \* \?$/)
  if (m && inRange(+m[1], 0, 59) && inRange(+m[2], 0, 23)) return { ...base, mode: 'DAILY', mm: +m[1], hh: +m[2] }
  m = e.match(/^0 (\d{1,2}) (\d{1,2}) \? \* ([1-7])$/)
  if (m && inRange(+m[1], 0, 59) && inRange(+m[2], 0, 23)) return { ...base, mode: 'WEEKLY', mm: +m[1], hh: +m[2], dow: +m[3] }
  m = e.match(/^0 (\d{1,2}) (\d{1,2}) (\d{1,2}) \* \?$/)
  if (m && inRange(+m[1], 0, 59) && inRange(+m[2], 0, 23) && inRange(+m[3], 1, 31)) return { ...base, mode: 'MONTHLY', mm: +m[1], hh: +m[2], day: +m[3] }
  m = e.match(/^0 (?:0|\*)\/(\d{1,2}) \* \* \* \?$/)
  if (m && inRange(+m[1], 1, 59)) return { ...base, mode: 'MINUTES', every: +m[1] }
  if (e === '0 0 * * * ?') return { ...base, mode: 'HOURS', every: 1 }
  m = e.match(/^0 0 (?:0|\*)\/(\d{1,2}) \* \* \?$/)
  if (m && inRange(+m[1], 1, 23)) return { ...base, mode: 'HOURS', every: +m[1] }
  return { ...base, mode: 'CUSTOM' }
}

/** Dựng biểu thức Quartz từ các phần; MANUAL → '' (chỉ chạy tay). */
export function buildCron(p: CronParts): string {
  switch (p.mode) {
    case 'MANUAL':
      return ''
    case 'DAILY':
      return `0 ${p.mm} ${p.hh} * * ?`
    case 'WEEKLY':
      return `0 ${p.mm} ${p.hh} ? * ${p.dow}`
    case 'MONTHLY':
      return `0 ${p.mm} ${p.hh} ${p.day} * ?`
    case 'MINUTES':
      return `0 0/${p.every} * * * ?`
    case 'HOURS':
      return p.every === 1 ? '0 0 * * * ?' : `0 0 0/${p.every} * * ?`
    case 'CUSTOM':
      return p.custom.trim()
  }
}

const pad = (n: number) => String(n).padStart(2, '0')

/** Mô tả dễ đọc của lịch; biểu thức tự nhập (CUSTOM) → null để nơi gọi hiện nguyên biểu thức. */
export function describeCron(expr: string | null | undefined, t: TFunction): string | null {
  const p = parseCron(expr)
  const time = `${pad(p.hh)}:${pad(p.mm)}`
  switch (p.mode) {
    case 'MANUAL':
      return t('sync.cron.manualOnly')
    case 'DAILY':
      return t('sync.cron.desc.DAILY', { time })
    case 'WEEKLY':
      return t('sync.cron.desc.WEEKLY', { day: t(`sync.cron.dow.${p.dow}`), time })
    case 'MONTHLY':
      return t('sync.cron.desc.MONTHLY', { day: p.day, time })
    case 'MINUTES':
      return t('sync.cron.desc.MINUTES', { n: p.every })
    case 'HOURS':
      return t('sync.cron.desc.HOURS', { n: p.every })
    case 'CUSTOM':
      return null
  }
}

/** 7 → "7 giây", 125 → "2 phút 5 giây", 3720 → "1 giờ 2 phút". */
export function fmtDuration(sec: number | null | undefined, t: TFunction): string {
  if (sec == null) return '—'
  const s = Math.max(0, Math.round(sec))
  if (s < 60) return t('sync.duration.s', { s })
  if (s < 3600) return t('sync.duration.ms', { m: Math.floor(s / 60), s: s % 60 })
  return t('sync.duration.hm', { h: Math.floor(s / 3600), m: Math.floor((s % 3600) / 60) })
}
