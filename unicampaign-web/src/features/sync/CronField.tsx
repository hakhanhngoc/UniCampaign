import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { AlertCircle, CalendarClock, Hand, Loader2 } from 'lucide-react'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { fmtDateTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { useCronPreview, useDebounced } from './api'
import { buildCron, CRON_MODES, describeCron, parseCron, QUARTZ_DOW, type CronParts } from './meta'

const pad = (n: number) => String(n).padStart(2, '0')
const clamp = (v: string, lo: number, hi: number, dflt: number) => {
  const n = Math.trunc(Number(v))
  return Number.isFinite(n) && v !== '' ? Math.min(hi, Math.max(lo, n)) : dflt
}

/**
 * Lịch chạy (chuyển từ CronScheduleField của BOC): mẫu dựng sẵn — chạy tay, hằng ngày, hằng tuần, hằng tháng,
 * mỗi N giờ / N phút — hoặc tự nhập biểu thức Quartz; bên dưới là các lần chạy tới lấy từ BE (giờ Lào).
 * Giá trị ban đầu đọc một lần khi mount — nơi dùng đổi `key` nếu cần nạp lại từ ngoài.
 */
export function CronField({ value, onChange, error, id }: { value: string; onChange: (cron: string) => void; error?: string | null; id?: string }) {
  const { t } = useTranslation()
  const [parts, setParts] = React.useState<CronParts>(() => parseCron(value))
  const update = (patch: Partial<CronParts>) => {
    const next = { ...parts, ...patch }
    // Chuyển sang "tự nhập" thì mang theo biểu thức đang có để sửa tiếp
    if (patch.mode === 'CUSTOM' && parts.mode !== 'CUSTOM') next.custom = buildCron(parts)
    setParts(next)
    onChange(buildCron(next))
  }
  const expr = buildCron(parts)
  const debounced = useDebounced(expr, 400)
  const preview = useCronPreview(parts.mode === 'MANUAL' ? '' : debounced, 5)
  const pending = debounced !== expr || preview.isFetching
  const data = debounced === expr ? preview.data : undefined
  const time = `${pad(parts.hh)}:${pad(parts.mm)}`
  const setTime = (v: string) => {
    const [h, m] = v.split(':').map(Number)
    if (Number.isFinite(h) && Number.isFinite(m)) update({ hh: h, mm: m })
  }
  const text = describeCron(expr, t)

  return (
    <div className="grid gap-3">
      <div className="grid gap-3 sm:grid-cols-[14rem_1fr]">
        <Select
          aria-label={t('sync.cron.mode.label')}
          value={parts.mode}
          onValueChange={(v) => update({ mode: v as CronParts['mode'] })}
          options={CRON_MODES.map((m) => ({ value: m, label: t(`sync.cron.mode.${m}`) }))}
        />
        <div className="flex flex-wrap items-center gap-2 text-sm">
          {(parts.mode === 'DAILY' || parts.mode === 'WEEKLY' || parts.mode === 'MONTHLY') && (
            <>
              {parts.mode === 'MONTHLY' && (
                <>
                  <span className="text-muted-foreground">{t('sync.cron.onDay')}</span>
                  <Input type="number" min={1} max={31} value={parts.day} onChange={(e) => update({ day: clamp(e.target.value, 1, 31, parts.day) })} className="w-20 tabular" aria-label={t('sync.cron.dayOfMonth')} />
                </>
              )}
              <span className="text-muted-foreground">{t('sync.cron.at')}</span>
              <Input id={id} type="time" value={time} onChange={(e) => setTime(e.target.value)} className="w-32 tabular" aria-label={t('sync.cron.runTime')} required />
            </>
          )}
          {parts.mode === 'HOURS' && (
            <>
              <span className="text-muted-foreground">{t('sync.cron.every')}</span>
              <Input type="number" min={1} max={23} value={parts.every} onChange={(e) => update({ every: clamp(e.target.value, 1, 23, parts.every) })} className="w-20 tabular" aria-label={t('sync.cron.everyHours')} />
              <span className="text-muted-foreground">{t('sync.cron.hoursUnit')}</span>
            </>
          )}
          {parts.mode === 'MINUTES' && (
            <>
              <span className="text-muted-foreground">{t('sync.cron.every')}</span>
              <Input type="number" min={1} max={59} value={parts.every} onChange={(e) => update({ every: clamp(e.target.value, 1, 59, parts.every) })} className="w-20 tabular" aria-label={t('sync.cron.everyMinutes')} />
              <span className="text-muted-foreground">{t('sync.cron.minutesUnit')}</span>
            </>
          )}
          {parts.mode === 'CUSTOM' && (
            <Input
              id={id}
              value={parts.custom}
              onChange={(e) => update({ custom: e.target.value })}
              placeholder="0 0 2 * * ?"
              className="font-mono"
              spellCheck={false}
              aria-invalid={!!error || (data != null && !data.valid) || undefined}
              aria-label={t('sync.cron.expr')}
            />
          )}
        </div>
      </div>

      {parts.mode === 'WEEKLY' && (
        <div className="flex flex-wrap gap-1.5" role="radiogroup" aria-label={t('sync.cron.onWeekday')}>
          {QUARTZ_DOW.map((d) => (
            <button
              key={d}
              type="button"
              role="radio"
              aria-checked={parts.dow === d}
              onClick={() => update({ dow: d })}
              className={cn(
                'h-8 cursor-pointer rounded-lg border px-3 text-[13px] font-medium transition outline-none focus-visible:ring-[3px] focus-visible:ring-ring',
                parts.dow === d ? 'border-brand-500 bg-accent text-accent-foreground' : 'bg-card text-muted-foreground hover:bg-muted',
              )}
            >
              {t(`sync.cron.dow.${d}`)}
            </button>
          ))}
        </div>
      )}

      {parts.mode === 'CUSTOM' && (
        <p className="text-xs text-muted-foreground">
          {t('sync.cron.quartzHelp')} <code className="rounded bg-muted px-1 font-mono">0 30 1 * * ?</code> · <code className="rounded bg-muted px-1 font-mono">0 0 6 ? * 2-6</code>
        </p>
      )}

      {/* Xem trước */}
      <div className="grid gap-2 rounded-xl border bg-muted/40 p-3 text-sm">
        {parts.mode === 'MANUAL' ? (
          <p className="flex items-start gap-2 text-muted-foreground">
            <Hand className="mt-0.5 size-4 shrink-0" />
            {t('sync.cron.manualHint')}
          </p>
        ) : (
          <>
            <div className="flex flex-wrap items-center gap-2">
              <CalendarClock className="size-4 text-brand-600" />
              {text && <span className="font-medium">{text}</span>}
              <code className="rounded bg-card px-1.5 py-0.5 font-mono text-xs text-muted-foreground">{expr || '—'}</code>
              {pending && <Loader2 className="size-3.5 animate-spin text-muted-foreground" aria-label={t('sync.loading')} />}
            </div>
            {data && !data.valid ? (
              <p className="flex items-start gap-1.5 text-xs text-danger">
                <AlertCircle className="mt-0.5 size-3.5 shrink-0" />
                {t('sync.cron.invalid', { msg: data.message ?? '' })}
              </p>
            ) : data ? (
              <div className="text-xs text-muted-foreground">
                <div className="mb-1">{t('sync.cron.nextRuns')}</div>
                {data.nextRuns.length === 0 ? (
                  <span>{t('sync.cron.noFutureRuns')}</span>
                ) : (
                  <ul className="flex flex-wrap gap-1.5">
                    {data.nextRuns.map((r) => (
                      <li key={r} className="rounded-md border bg-card px-2 py-0.5 font-mono text-[11px] text-foreground tabular">
                        {fmtDateTime(r)}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            ) : null}
          </>
        )}
      </div>
      {error && <p className="text-xs text-danger">{error}</p>}
    </div>
  )
}
