import { format, subDays } from 'date-fns'

/** Khoảng ngày `yyyy-MM-dd`, tính cả hai đầu; '' = chưa chọn. */
export interface DateRangeValue {
  from: string
  to: string
}

export const isoDay = (d: Date) => format(d, 'yyyy-MM-dd')

/** `n` ngày gần nhất tính cả hôm nay: 1 = hôm nay, 7 = hôm nay − 6 … hôm nay. */
export function lastDays(n: number, today = new Date()): DateRangeValue {
  return { from: isoDay(subDays(today, n - 1)), to: isoDay(today) }
}
