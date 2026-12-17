import * as React from 'react'
import { useTranslation } from 'react-i18next'
import {
  addDays,
  addMonths,
  differenceInCalendarDays,
  endOfWeek,
  isSameMonth,
  parseISO,
  startOfMonth,
  startOfWeek,
} from 'date-fns'
import { CalendarDays, ChevronLeft, ChevronRight, X } from 'lucide-react'
import { LOCALE_MAP, type Lang } from '@/i18n'
import { inputClass } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/misc'
import { fmtDate } from '@/lib/format'
import { isoDay, lastDays, type DateRangeValue } from '@/lib/dateRange'
import { cn } from '@/lib/utils'

const iso = isoDay

/** Số ngày của khoảng nếu đúng là "n ngày gần nhất tới hôm nay", ngược lại null. */
function presetOf(v: DateRangeValue, today: string, presets: number[]) {
  if (!v.from || v.to !== today) return null
  const n = differenceInCalendarDays(parseISO(v.to), parseISO(v.from)) + 1
  return presets.includes(n) ? n : null
}

interface Props {
  value: DateRangeValue
  onChange: (v: DateRangeValue) => void
  /** Nút chọn nhanh "n ngày" (mặc định 1 / 7 / 30). */
  presets?: number[]
  /** Khoảng dài nhất được chọn (vd 365 — giới hạn của BE dashboard/báo cáo). */
  maxDays?: number
  /** Cho phép bỏ trống (bộ lọc danh sách: trống = mọi thời gian). */
  clearable?: boolean
  className?: string
}

/**
 * Bộ lọc thời gian dùng chung: nút chọn nhanh 1 / 7 / 30 ngày + ô "Ngày bắt đầu – Ngày kết thúc" mở lịch 2 tháng.
 * Bấm ngày thứ nhất = bắt đầu, ngày thứ hai = kết thúc (chọn ngược chiều tự đảo). Không chọn được ngày tương lai.
 * Nút chọn nhanh sáng khi khoảng đang chọn đúng bằng "n ngày gần nhất tới hôm nay".
 */
export function DateRangeFilter({ value, onChange, presets = [1, 7, 30], maxDays, clearable, className }: Props) {
  const { t, i18n } = useTranslation()
  const locale = LOCALE_MAP[(i18n.resolvedLanguage ?? 'vi') as Lang] ?? 'vi-VN'
  const [now] = React.useState(() => new Date())
  const today = iso(now)
  const active = presetOf(value, today, presets)
  const [open, setOpen] = React.useState(false)
  const empty = !value.from || !value.to

  return (
    <div className={cn('flex flex-wrap items-center gap-2', className)}>
      <div role="group" aria-label={t('dateFilter.quick')} className="inline-flex">
        {presets.map((n) => (
          <button
            key={n}
            type="button"
            aria-pressed={active === n}
            onClick={() => onChange(lastDays(n, now))}
            className={cn(
              'relative -ml-px h-9 cursor-pointer border border-input bg-card px-3 text-sm whitespace-nowrap shadow-xs transition-colors outline-none first:ml-0 first:rounded-l-lg last:rounded-r-lg hover:text-brand-600 focus-visible:z-20 focus-visible:ring-[3px] focus-visible:ring-ring dark:hover:text-brand-400',
              active === n && 'z-10 border-brand-500 font-medium text-brand-600 dark:text-brand-400',
            )}
          >
            {t('dateFilter.days', { count: n })}
          </button>
        ))}
      </div>
      <Popover open={open} onOpenChange={setOpen}>
        <div className="relative">
          <PopoverTrigger asChild>
            <button
              type="button"
              aria-label={t('dateFilter.range')}
              className={cn(inputClass, 'w-auto cursor-pointer items-center gap-2 pr-9 text-left whitespace-nowrap tabular')}
            >
              <span className={cn(!value.from && 'text-muted-foreground/80')}>{value.from ? fmtDate(value.from) : t('dateFilter.start')}</span>
              <span className="text-muted-foreground">–</span>
              <span className={cn(!value.to && 'text-muted-foreground/80')}>{value.to ? fmtDate(value.to) : t('dateFilter.end')}</span>
            </button>
          </PopoverTrigger>
          {clearable && !empty ? (
            <button
              type="button"
              aria-label={t('dateFilter.clear')}
              title={t('dateFilter.clear')}
              onClick={() => onChange({ from: '', to: '' })}
              className="absolute top-1/2 right-2 grid size-6 -translate-y-1/2 cursor-pointer place-items-center rounded-md text-muted-foreground outline-none hover:bg-muted hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring"
            >
              <X className="size-4" />
            </button>
          ) : (
            <CalendarDays aria-hidden className="pointer-events-none absolute top-1/2 right-3 size-4 -translate-y-1/2 text-muted-foreground" />
          )}
        </div>
        {open && (
          <PopoverContent align="end" className="w-auto p-3" aria-label={t('dateFilter.range')} onOpenAutoFocus={(e) => e.preventDefault()}>
            <RangeCalendar
              value={value}
              today={today}
              maxDays={maxDays}
              locale={locale}
              onPick={(v) => {
                onChange(v)
                setOpen(false)
              }}
            />
          </PopoverContent>
        )}
      </Popover>
    </div>
  )
}

interface CalendarProps {
  value: DateRangeValue
  today: string
  maxDays?: number
  locale: string
  onPick: (v: DateRangeValue) => void
}

/** Lịch 2 tháng chọn khoảng; chỉ mount khi popover mở nên state tự về đầu mỗi lần mở. */
function RangeCalendar({ value, today, maxDays, locale, onPick }: CalendarProps) {
  const { t } = useTranslation()
  // Tháng bên phải chứa ngày kết thúc đang chọn (hoặc hôm nay)
  const [right, setRight] = React.useState(() => startOfMonth(parseISO(value.to || today)))
  const [anchor, setAnchor] = React.useState<string | null>(null)
  const [hover, setHover] = React.useState<string | null>(null)
  const [focus, setFocus] = React.useState(() => value.to || today)
  const grid = React.useRef<HTMLDivElement>(null)
  const keyMove = React.useRef(false)
  const left = addMonths(right, -1)
  // Ô nhận Tab: ngày đang focus nếu đang hiện, không thì ngày 1 của tháng trái (đổi tháng bằng nút ‹ ›)
  const tabDay = parseISO(focus) >= left && parseISO(focus) < addMonths(right, 1) ? focus : iso(left)

  // Đưa focus vào ngày đang chọn khi mở, và theo phím mũi tên
  React.useEffect(() => {
    const el = grid.current?.querySelector<HTMLButtonElement>(`button[data-day="${focus}"]`)
    if (el && (keyMove.current || document.activeElement === document.body || !grid.current?.contains(document.activeElement))) el.focus()
    keyMove.current = false
  }, [focus, right])

  const disabled = (d: string) => {
    if (d > today) return true
    if (anchor && maxDays) return Math.abs(differenceInCalendarDays(parseISO(d), parseISO(anchor))) + 1 > maxDays
    return false
  }

  const [lo, hi] = (() => {
    if (anchor) {
      const other = hover && !disabled(hover) ? hover : anchor
      return anchor <= other ? [anchor, other] : [other, anchor]
    }
    return [value.from, value.to]
  })()

  const pick = (d: string) => {
    if (disabled(d)) return
    if (!anchor) {
      setAnchor(d)
      setFocus(d)
      return
    }
    onPick(anchor <= d ? { from: anchor, to: d } : { from: d, to: anchor })
  }

  const moveFocus = (target: Date) => {
    // Không đi vào ngày tương lai (ô bị khoá, không nhận focus được)
    const d = iso(target) > today ? parseISO(today) : target
    const next = iso(d)
    keyMove.current = true
    setFocus(next)
    const m = startOfMonth(d)
    if (m > right) setRight(m)
    else if (m < left) setRight(addMonths(m, 1))
  }

  const onKeyDown = (e: React.KeyboardEvent) => {
    const cur = parseISO(focus)
    const step: Record<string, () => Date> = {
      ArrowLeft: () => addDays(cur, -1),
      ArrowRight: () => addDays(cur, 1),
      ArrowUp: () => addDays(cur, -7),
      ArrowDown: () => addDays(cur, 7),
      Home: () => startOfWeek(cur, { weekStartsOn: 1 }),
      End: () => endOfWeek(cur, { weekStartsOn: 1 }),
      PageUp: () => addMonths(cur, -1),
      PageDown: () => addMonths(cur, 1),
    }
    const f = step[e.key]
    if (!f) return
    e.preventDefault()
    moveFocus(f())
  }

  const weekdays = React.useMemo(() => {
    const fmt = new Intl.DateTimeFormat(locale, { weekday: 'short' })
    const monday = startOfWeek(new Date(2026, 0, 5), { weekStartsOn: 1 })
    return Array.from({ length: 7 }, (_, i) => fmt.format(addDays(monday, i)))
  }, [locale])
  const monthTitle = (m: Date) => {
    const s = new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric' }).format(m)
    return s.charAt(0).toUpperCase() + s.slice(1)
  }
  const dayLabel = new Intl.DateTimeFormat(locale, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })

  const month = (m: Date) => {
    const start = startOfWeek(m, { weekStartsOn: 1 })
    const days = Array.from({ length: 42 }, (_, i) => addDays(start, i))
    return (
      <div className="w-[252px]">
        <div className="mb-2 text-center text-sm font-medium">{monthTitle(m)}</div>
        <table role="grid" aria-label={monthTitle(m)} className="w-full border-collapse">
          <thead>
            <tr>
              {weekdays.map((w) => (
                <th key={w} scope="col" className="h-7 text-[11px] font-normal text-muted-foreground">
                  {w}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {Array.from({ length: 6 }, (_, r) => (
              <tr key={r}>
                {days.slice(r * 7, r * 7 + 7).map((d) => {
                  if (!isSameMonth(d, m)) return <td key={iso(d)} className="h-9" />
                  const k = iso(d)
                  const off = disabled(k)
                  const edge = !!lo && (k === lo || k === hi)
                  const inside = !!lo && !!hi && k > lo && k < hi
                  return (
                    <td key={k} className={cn('h-9 p-0', inside && 'bg-brand-50 dark:bg-brand-500/15', edge && lo !== hi && (k === lo ? 'rounded-l-md bg-brand-50 dark:bg-brand-500/15' : 'rounded-r-md bg-brand-50 dark:bg-brand-500/15'))}>
                      <button
                        type="button"
                        data-day={k}
                        tabIndex={k === tabDay ? 0 : -1}
                        disabled={off}
                        aria-pressed={edge}
                        aria-label={dayLabel.format(d)}
                        aria-current={k === today ? 'date' : undefined}
                        onClick={() => pick(k)}
                        onMouseEnter={() => anchor && setHover(k)}
                        onFocus={() => anchor && setHover(k)}
                        className={cn(
                          'mx-auto grid size-9 cursor-pointer place-items-center rounded-md text-[13px] tabular outline-none focus-visible:ring-[3px] focus-visible:ring-ring disabled:cursor-not-allowed disabled:text-muted-foreground/40',
                          edge ? 'bg-brand-600 font-medium text-white' : !off && 'hover:bg-muted',
                          !edge && k === today && 'font-semibold text-brand-600 dark:text-brand-400',
                        )}
                      >
                        {d.getDate()}
                      </button>
                    </td>
                  )
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    )
  }

  const canNext = addMonths(right, 1) <= startOfMonth(parseISO(today))
  return (
    <div ref={grid} onKeyDown={onKeyDown} onMouseLeave={() => setHover(null)}>
      <div className="relative flex flex-col gap-4 sm:flex-row">
        <button
          type="button"
          aria-label={t('dateFilter.prevMonth')}
          onClick={() => setRight(addMonths(right, -1))}
          className="absolute top-0 left-0 grid size-7 cursor-pointer place-items-center rounded-md text-muted-foreground outline-none hover:bg-muted hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring"
        >
          <ChevronLeft className="size-4" />
        </button>
        <button
          type="button"
          aria-label={t('dateFilter.nextMonth')}
          disabled={!canNext}
          onClick={() => setRight(addMonths(right, 1))}
          className="absolute top-0 right-0 grid size-7 cursor-pointer place-items-center rounded-md text-muted-foreground outline-none hover:bg-muted hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring disabled:pointer-events-none disabled:opacity-30"
        >
          <ChevronRight className="size-4" />
        </button>
        {month(left)}
        {month(right)}
      </div>
      <p className="mt-2 border-t pt-2 text-xs text-muted-foreground" aria-live="polite">
        {anchor ? t('dateFilter.pickEnd', { date: fmtDate(anchor) }) : t('dateFilter.pickStart')}
        {maxDays ? ` · ${t('dateFilter.maxDays', { n: maxDays })}` : ''}
      </p>
    </div>
  )
}
