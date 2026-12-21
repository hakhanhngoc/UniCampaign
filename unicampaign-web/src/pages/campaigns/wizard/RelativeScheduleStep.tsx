import { useTranslation } from 'react-i18next'
import { AlertTriangle, CalendarClock, CalendarDays, CheckCircle2, Hourglass, Info } from 'lucide-react'
import type { CampaignSchedule, ChainDayOption, ChainPreview, FixedDay, RelativeSchedule } from '@/api/types'
import { MAX_OFFSET_DAYS } from '@/features/campaign/chain'
import { ORDINALS, WEEK_ORDER } from '@/features/campaign/schedule'
import { Field } from '@/components/common/dialogs'
import { Input } from '@/components/ui/input'
import { RadioCard, RadioGroup, SegmentedRadio, Skeleton, Tooltip } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { fmtDate, fmtDateTime } from '@/lib/format'
import { cn } from '@/lib/utils'

/**
 * Bước 4 của chiến dịch kế thừa (đặc tả mục 5.4): không có ngày bắt đầu / kết thúc riêng — chạy theo từng kỳ của chiến
 * dịch gốc, mỗi kỳ một đợt. "Sau khoảng thời gian" = N ngày sau lần chạy của nguồn cùng kỳ; "Ngày cố định trong kỳ" =
 * một ngày chọn trên lưới (kỳ tháng: ngày 1–31 / cuối tháng, hoặc tuần + thứ; kỳ tuần: chỉ thứ). Mọi phép tính kỳ do BE
 * làm (POST /campaigns/chain-schedule/preview): lưới tô xám ngày không hợp lệ ở mọi kỳ, bảng cho thấy 4 kỳ sắp tới.
 */
export function RelativeScheduleStep({
  parentId,
  schedule,
  onChange,
  preview: p,
  loading,
}: {
  parentId: number | null
  schedule: CampaignSchedule
  onChange: (p: Partial<CampaignSchedule>) => void
  /** Bản xem trước của BE (wizard hỏi sau khi ngừng gõ, dùng chung để chặn "Tiếp theo") */
  preview: ChainPreview | undefined
  loading: boolean
}) {
  const { t } = useTranslation()
  const r: RelativeSchedule = schedule.relative ?? { runTime: '09:00', offsetDays: 1 }
  const type = schedule.type === 'FIXED_DAY_IN_PERIOD' ? 'FIXED_DAY_IN_PERIOD' : 'AFTER_INTERVAL'
  const setRel = (p: Partial<RelativeSchedule>) => onChange({ relative: { ...r, ...p } })

  if (parentId == null) {
    return (
      <p className="flex items-start gap-3 rounded-xl border border-warning/30 bg-warning-soft px-4 py-3 text-sm">
        <AlertTriangle className="mt-0.5 size-4 shrink-0 text-warning" />
        {t('chain.schedule.bannerNoSource')}
      </p>
    )
  }

  return (
    <div className="@container grid gap-6">
      <div className="flex items-start gap-3 rounded-xl border border-info/25 bg-info-soft px-4 py-3 text-sm">
        <Info className="mt-0.5 size-4 shrink-0 text-info" />
        <div className="grid gap-0.5">
          <span>{p ? t('chain.schedule.banner', { root: p.rootName }) : t('chain.schedule.loading')}</span>
          {p && (
            <span className="text-xs text-muted-foreground">
              {p.rootEndAt ? t('chain.schedule.endsWithRoot', { date: fmtDateTime(p.rootEndAt) }) : t('chain.schedule.endsWithRootOpen')}
            </span>
          )}
        </div>
      </div>

      <RadioGroup
        value={type}
        onValueChange={(v) => {
          const next = v as CampaignSchedule['type']
          if (next === type) return
          // Đổi kiểu: giữ giờ chạy, đặt sẵn giá trị đầu tiên hợp lý của kiểu mới
          onChange({
            type: next,
            relative:
              next === 'AFTER_INTERVAL'
                ? { runTime: r.runTime, offsetDays: r.offsetDays ?? 1, fixedDay: null }
                : { runTime: r.runTime, offsetDays: null, fixedDay: r.fixedDay ?? defaultFixedDay(p) },
          })
        }}
        className="grid gap-3 @2xl:grid-cols-2"
      >
        <RadioCard value="AFTER_INTERVAL" icon={<Hourglass />} title={t('campaign.wizard.schedule.AFTER_INTERVAL')} description={t('campaign.wizard.schedule.AFTER_INTERVAL_desc')} />
        <RadioCard value="FIXED_DAY_IN_PERIOD" icon={<CalendarDays />} title={t('campaign.wizard.schedule.FIXED_DAY_IN_PERIOD')} description={t('campaign.wizard.schedule.FIXED_DAY_IN_PERIOD_desc')} />
      </RadioGroup>

      <div className="grid gap-5 rounded-xl border p-4 md:p-5">
        {type === 'AFTER_INTERVAL' ? (
          <div className="flex flex-wrap items-end gap-4">
            <Field label={t('chain.schedule.runAfter')} required>
              <div className="flex items-center gap-2">
                <Input
                  type="number"
                  min={1}
                  max={MAX_OFFSET_DAYS}
                  step={1}
                  className="w-24"
                  value={r.offsetDays ?? ''}
                  onChange={(e) => setRel({ offsetDays: e.target.value === '' ? null : Number(e.target.value) })}
                  aria-label={t('chain.schedule.runAfter')}
                />
                <span className="text-sm text-muted-foreground">{t('chain.schedule.days')}</span>
              </div>
            </Field>
            <Field label={t('chain.schedule.at')} required>
              <Input type="time" className="w-32" value={r.runTime ?? ''} onChange={(e) => setRel({ runTime: e.target.value || null })} aria-label={t('chain.schedule.at')} />
            </Field>
          </div>
        ) : (
          <div className="grid gap-4">
            <FixedDayPicker preview={p} value={r.fixedDay ?? null} onChange={(fixedDay) => setRel({ fixedDay })} />
            <Field label={t('chain.schedule.at')} required className="w-fit">
              <Input type="time" className="w-32" value={r.runTime ?? ''} onChange={(e) => setRel({ runTime: e.target.value || null })} aria-label={t('chain.schedule.at')} />
            </Field>
          </div>
        )}
      </div>

      <PreviewTable preview={p} loading={loading} />
    </div>
  )
}

function defaultFixedDay(p: ChainPreview | undefined): FixedDay {
  return p?.kind === 'WEEK' ? { mode: 'WEEKDAY', weekday: 1, week: null, day: null } : { mode: 'DAY_OF_MONTH', day: 1, week: null, weekday: null }
}

const sameOption = (o: ChainDayOption, f: FixedDay) =>
  o.mode === f.mode && (f.mode === 'DAY_OF_MONTH' ? o.day === f.day : o.weekday === f.weekday && (o.week ?? null) === (f.week ?? null))

/**
 * Lưới "Ngày chạy trong kỳ". Kỳ tháng: chuyển giữa Ngày trong tháng (1–31 + Ngày cuối tháng) và Thứ trong tuần (tuần 1–4 /
 * tuần cuối + thứ). Kỳ tuần: chỉ chọn thứ. Ô không hợp lệ ở mọi kỳ bị khoá; rê chuột thấy ngày thực ở kỳ đầu.
 */
function FixedDayPicker({ preview, value, onChange }: { preview: ChainPreview | undefined; value: FixedDay | null; onChange: (f: FixedDay) => void }) {
  const { t } = useTranslation()
  if (!preview) return <Skeleton className="h-40 w-full rounded-lg" />
  const week = preview.kind === 'WEEK'
  const mode = week ? 'WEEKDAY' : (value?.mode ?? 'DAY_OF_MONTH')
  const ordinal = value?.mode === 'WEEKDAY' && value.week != null ? value.week : 1
  const option = (f: FixedDay) => preview.dayOptions.find((o) => sameOption(o, f))

  // hàm vẽ một ô (không tạo component trong lúc render)
  const cell = (f: FixedDay, label: string | number, wide = false) => {
    const o = option(f)
    const enabled = o?.enabled ?? true
    const selected = value != null && sameOption({ mode: value.mode, day: value.day ?? null, week: value.week ?? null, weekday: value.weekday ?? null, date: null, enabled: true }, f)
    const tip = !enabled ? t('chain.schedule.dayDisabled') : o?.date ? t('chain.schedule.dayTip', { date: fmtDate(o.date) }) : null
    const btn = (
      <button
        type="button"
        disabled={!enabled}
        aria-pressed={selected}
        aria-label={tip ? `${label} · ${tip}` : undefined}
        onClick={() => onChange(f)}
        className={cn(
          'h-9 w-full rounded-md border text-sm tabular transition outline-none focus-visible:ring-[3px] focus-visible:ring-ring',
          wide && 'px-3',
          selected ? 'border-brand-500 bg-brand-500 font-semibold text-white' : 'bg-card hover:border-brand-300 hover:text-brand-600',
          !enabled && 'cursor-not-allowed border-dashed bg-muted/50 text-muted-foreground/60 line-through hover:border-border hover:text-muted-foreground/60',
        )}
      >
        {label}
      </button>
    )
    const k = `${f.mode}-${f.day ?? ''}-${f.week ?? ''}-${f.weekday ?? ''}`
    // nút bị khoá không nhận sự kiện chuột → gắn tooltip vào ô bọc ngoài
    const box = (
      <span key={k} className={cn('grid', wide && 'col-span-3')}>
        {btn}
      </span>
    )
    return tip ? (
      <Tooltip key={k} content={tip}>
        {box}
      </Tooltip>
    ) : (
      box
    )
  }

  return (
    <Field label={t('chain.schedule.dayInPeriod')} required hint={week ? t('chain.schedule.weekRoot') : undefined}>
      <div className="grid gap-3">
        {!week && (
          <SegmentedRadio
            size="sm"
            aria-label={t('chain.schedule.dayInPeriod')}
            value={mode}
            onValueChange={(m) => onChange(m === 'DAY_OF_MONTH' ? { mode: 'DAY_OF_MONTH', day: 1, week: null, weekday: null } : { mode: 'WEEKDAY', week: 1, weekday: 1, day: null })}
            options={[
              { value: 'DAY_OF_MONTH', label: t('chain.schedule.byMonthDay') },
              { value: 'WEEKDAY', label: t('chain.schedule.byWeekday') },
            ]}
            className="w-fit"
          />
        )}
        {mode === 'DAY_OF_MONTH' ? (
          <div className="grid max-w-md grid-cols-7 gap-1.5" role="group" aria-label={t('chain.schedule.byMonthDay')}>
            {Array.from({ length: 31 }, (_, i) => i + 1).map((d) => cell({ mode: 'DAY_OF_MONTH', day: d, week: null, weekday: null }, d))}
            {cell({ mode: 'DAY_OF_MONTH', day: -1, week: null, weekday: null }, t('campaign.wizard.lastDay'), true)}
          </div>
        ) : (
          <div className="grid gap-3">
            {!week && (
              <Select
                aria-label={t('campaign.wizard.weekOrdinal')}
                className="w-40"
                value={String(ordinal)}
                onValueChange={(v) => onChange({ mode: 'WEEKDAY', week: Number(v), weekday: value?.weekday ?? 1, day: null })}
                options={ORDINALS.map((o) => ({ value: String(o), label: t(`campaign.wizard.ordinal.${o}`) }))}
              />
            )}
            <div className="grid max-w-md grid-cols-7 gap-1.5" role="group" aria-label={t('chain.schedule.byWeekday')}>
              {WEEK_ORDER.map((d) => cell({ mode: 'WEEKDAY', weekday: d, week: week ? null : ordinal, day: null }, t(`weekday.${d}`)))}
            </div>
          </div>
        )}
      </div>
    </Field>
  )
}

/** "Các kỳ sắp tới": kỳ mở lúc nào, nguồn chạy lúc nào, đợt này chạy lúc nào; dòng lỗi đỏ nêu lý do, kỳ bị bỏ qua ghi rõ. */
function PreviewTable({ preview, loading }: { preview: ChainPreview | undefined; loading: boolean }) {
  const { t } = useTranslation()
  if (loading && !preview) return <Skeleton className="h-40 w-full rounded-xl" />
  if (!preview) return null
  const error = preview.error && preview.error !== 'INCOMPLETE' ? preview.error : null
  const first = preview.periods[0]
  return (
    <div className="grid gap-3" data-testid="chain-preview">
      {!error && first?.runAt && first.sourceAt && !first.error && !first.skipped && (
        <p className="flex items-start gap-2 rounded-lg border border-success/25 bg-success-soft px-3 py-2.5 text-sm">
          <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-success" />
          {t('chain.schedule.check', { period: fmtDate(first.periodStart), source: fmtDateTime(first.sourceAt), run: fmtDateTime(first.runAt) })}
        </p>
      )}
      {error && (
        <p role="alert" className="flex items-start gap-2 rounded-lg border border-danger/20 bg-danger-soft px-3 py-2.5 text-sm text-danger">
          <AlertTriangle className="mt-0.5 size-4 shrink-0" />
          {t(`chain.runError.${error}`)}
        </p>
      )}
      <div className="overflow-hidden rounded-xl border">
        <div className="flex items-center gap-2 border-b bg-muted/40 px-4 py-2.5 text-sm font-medium">
          <CalendarClock className="size-4 text-muted-foreground" />
          {t('chain.schedule.upcoming')}
        </div>
        {preview.periods.length ? (
          <table className="w-full text-sm">
            <thead className="text-xs text-muted-foreground">
              <tr className="border-b">
                <th className="px-4 py-2 text-left font-medium">{t('chain.schedule.period')}</th>
                <th className="px-4 py-2 text-left font-medium">{t('chain.schedule.sourceStart')}</th>
                <th className="px-4 py-2 text-left font-medium">{t('chain.schedule.runAt')}</th>
              </tr>
            </thead>
            <tbody>
              {preview.periods.map((run) => (
                <tr key={run.index} className={cn('border-b last:border-0', run.error && 'bg-danger-soft/40')}>
                  <td className="px-4 py-2 tabular">
                    <span className="font-medium">#{run.index + 1}</span> <span className="text-muted-foreground">{fmtDate(run.periodStart)}</span>
                  </td>
                  <td className="px-4 py-2 tabular">{run.sourceAt ? fmtDateTime(run.sourceAt) : '—'}</td>
                  <td className="px-4 py-2 tabular">
                    {run.skipped ? (
                      <span className="text-muted-foreground">{t('chain.schedule.skipped')}</span>
                    ) : run.error && run.error !== 'INCOMPLETE' ? (
                      <span className="text-danger">
                        {run.runAt ? `${fmtDateTime(run.runAt)} · ` : ''}
                        {t(`chain.runError.${run.error}`)}
                      </span>
                    ) : run.runAt ? (
                      <span className="font-medium">{fmtDateTime(run.runAt)}</span>
                    ) : (
                      '—'
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        ) : (
          <p className="px-4 py-4 text-sm text-muted-foreground">{t('chain.runError.INCOMPLETE')}</p>
        )}
      </div>
      {preview.tentative && <p className="text-xs text-muted-foreground">{t('chain.schedule.tentative')}</p>}
    </div>
  )
}
