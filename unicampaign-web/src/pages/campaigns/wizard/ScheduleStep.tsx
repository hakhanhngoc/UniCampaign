import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Info, Plus, Trash2 } from 'lucide-react'
import type { CampaignSchedule, ScheduleFrame } from '@/api/types'
import { Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Checkbox, RadioGroup, RadioItem, Switch } from '@/components/ui/misc'
import { MAX_EVERY, MAX_FRAMES, MAX_RUNS, MONTH_DAYS, ORDINALS, UNITS, WEEK_ORDER, fromLocal, newFrame, sortWeek, toLocal, withDefaults } from '@/features/campaign/schedule'

/**
 * Bước "Thời gian chạy chiến dịch" theo UI LaoAds (SRS 3.2.5): Theo lịch / Ngay bây giờ / Theo chu kỳ. Theo chu kỳ có
 * khoảng thời gian chạy và các khung thời gian; "Cài đặt nâng cao" mở chu kỳ n, thứ trong tuần, ngày trong tháng và
 * số lần lặp của từng khung.
 */
export function ScheduleStep({ schedule, onChange }: { schedule: CampaignSchedule; onChange: (p: Partial<CampaignSchedule>) => void }) {
  const { t } = useTranslation()
  const [guide, setGuide] = React.useState(false)
  const frames = schedule.frames?.length ? schedule.frames : [newFrame()]
  const advanced = !!schedule.advanced

  return (
    <div className="rounded-xl border">
      <div className="flex flex-wrap items-center gap-x-8 gap-y-3 border-b px-5 py-4">
        <RadioGroup
          value={schedule.type}
          onValueChange={(v) => onChange({ type: v as CampaignSchedule['type'], frames })}
          aria-label={t('campaign.wizard.steps.schedule')}
          className="flex flex-wrap items-center gap-x-8 gap-y-3"
        >
          {(['ONCE', 'NOW', 'RECURRING'] as const).map((k) => (
            <RadioItem key={k} value={k}>
              {t(`campaign.wizard.schedule.${k}`)}
            </RadioItem>
          ))}
        </RadioGroup>
        {schedule.type === 'RECURRING' && (
          <label className="ml-auto flex cursor-pointer items-center gap-3 text-sm">
            {t('campaign.wizard.advanced')}
            <Switch checked={advanced} onCheckedChange={(on) => onChange({ advanced: on })} />
          </label>
        )}
      </div>

      <div className="grid gap-5 p-5">
        {schedule.type === 'NOW' && <Note>{t('campaign.wizard.schedule.NOW_desc')}</Note>}

        {schedule.type === 'ONCE' && (
          <>
            <Note>{t('campaign.wizard.schedule.ONCE_desc')}</Note>
            <div className="grid items-start gap-4 md:grid-cols-2">
              <Field label={t('campaign.wizard.onceStart')} required htmlFor="schedule-start">
                <Input id="schedule-start" type="datetime-local" value={toLocal(schedule.startAt)} onChange={(e) => onChange({ startAt: fromLocal(e.target.value) })} />
              </Field>
              {/* Không có trong UI LaoAds nhưng giữ: chiến dịch không có giờ kết thúc thì không tự chuyển Hoàn thành */}
              <Field label={t('campaign.wizard.onceEnd')} hint={t('campaign.wizard.onceEndHint')} htmlFor="schedule-end">
                <Input id="schedule-end" type="datetime-local" value={toLocal(schedule.endAt)} onChange={(e) => onChange({ endAt: fromLocal(e.target.value) })} />
              </Field>
            </div>
          </>
        )}

        {schedule.type === 'RECURRING' && (
          <>
            <div>
              <button
                type="button"
                aria-expanded={guide}
                onClick={() => setGuide(!guide)}
                className="inline-flex cursor-pointer items-center gap-1.5 rounded text-sm font-medium text-brand-600 outline-none hover:underline focus-visible:ring-[3px] focus-visible:ring-ring"
              >
                <Info className="size-4" />
                {t('campaign.wizard.guide')}
              </button>
              {guide && (
                <div className="mt-3 rounded-lg border bg-muted/40 p-4 text-[13px] leading-relaxed text-muted-foreground">
                  <p>{t('campaign.wizard.schedule.RECURRING_desc')}</p>
                  <ul className="mt-2 list-disc space-y-1 pl-5">
                    <li>{t('campaign.wizard.guide1')}</li>
                    <li>{t('campaign.wizard.guide2')}</li>
                    <li>{t('campaign.wizard.guide3')}</li>
                    <li>{t('campaign.wizard.guide4', { max: MAX_FRAMES })}</li>
                  </ul>
                </div>
              )}
            </div>

            <Field label={t('campaign.wizard.range')} required>
              <div className="flex flex-col rounded-lg border border-input bg-card px-1 shadow-xs transition focus-within:border-brand-500 focus-within:ring-[3px] focus-within:ring-ring sm:flex-row sm:items-center">
                <input
                  type="datetime-local"
                  aria-label={t('campaign.wizard.rangeStart')}
                  value={toLocal(schedule.startAt)}
                  onChange={(e) => onChange({ startAt: fromLocal(e.target.value) })}
                  className="h-9 min-w-0 flex-1 bg-transparent px-2 text-sm outline-none"
                />
                <span aria-hidden className="hidden px-1 text-muted-foreground sm:block">
                  –
                </span>
                <input
                  type="datetime-local"
                  aria-label={t('campaign.wizard.rangeEnd')}
                  value={toLocal(schedule.endAt)}
                  onChange={(e) => onChange({ endAt: fromLocal(e.target.value) })}
                  className="h-9 min-w-0 flex-1 border-t bg-transparent px-2 text-sm outline-none sm:border-t-0"
                />
              </div>
            </Field>

            {frames.map((f, i) => (
              <FrameCard
                key={i}
                index={i}
                frame={f}
                advanced={advanced}
                startAt={schedule.startAt}
                canRemove={frames.length > 1}
                onChange={(next) => onChange({ frames: frames.map((x, j) => (j === i ? next : x)) })}
                onRemove={() => onChange({ frames: frames.filter((_, j) => j !== i) })}
              />
            ))}

            <div className="flex flex-wrap items-center gap-3">
              <Button
                variant="ghost"
                className="-ml-3 text-brand-600 hover:text-brand-700"
                disabled={frames.length >= MAX_FRAMES}
                onClick={() => onChange({ frames: [...frames, newFrame()] })}
              >
                <Plus />
                {t('campaign.wizard.addFrame')}
              </Button>
              {frames.length >= MAX_FRAMES && <span className="text-xs text-muted-foreground">{t('campaign.wizard.framesMax', { max: MAX_FRAMES })}</span>}
            </div>
          </>
        )}
      </div>
    </div>
  )
}

function Note({ children }: { children: React.ReactNode }) {
  return (
    <p className="flex items-start gap-2 text-sm text-muted-foreground">
      <Info className="mt-0.5 size-4 shrink-0" />
      {children}
    </p>
  )
}

function FrameCard({
  index,
  frame,
  advanced,
  startAt,
  canRemove,
  onChange,
  onRemove,
}: {
  index: number
  frame: ScheduleFrame
  advanced: boolean
  startAt: string | null
  canRemove: boolean
  onChange: (f: ScheduleFrame) => void
  onRemove: () => void
}) {
  const { t } = useTranslation()
  const n = index + 1
  const id = `frame-${n}`
  const f = withDefaults(frame, startAt)
  const set = (p: Partial<ScheduleFrame>) => onChange({ ...frame, ...p })
  const unitLabel = t(`campaign.wizard.unit.${frame.unit}`)
  const everyInput = (onPick?: Partial<ScheduleFrame>, id?: string) => (
    <Input
      id={id}
      type="number"
      inputMode="numeric"
      min={1}
      max={MAX_EVERY}
      step={1}
      aria-label={id ? undefined : `${t('campaign.wizard.every')} (${unitLabel})`}
      value={frame.every ?? ''}
      onChange={(e) => set({ ...onPick, every: e.target.value === '' ? null : Number(e.target.value) })}
      className={id ? 'pr-14' : 'w-24'}
    />
  )
  const suffix = (s: string) => <span className="pointer-events-none absolute inset-y-0 right-3 flex items-center text-sm text-muted-foreground">{s}</span>

  // Các ô ngắn (chu kỳ, lặp mỗi n, giờ, số lần lặp) và nút xoá nằm chung một hàng, tự xuống dòng khi hẹp;
  // thứ trong tuần / ngày trong tháng ở hàng dưới
  return (
    <fieldset className="min-w-0 rounded-xl border px-4 pt-1 pb-4">
      <legend className="mr-2 ml-auto rounded-full border bg-muted px-2.5 py-0.5 text-xs font-medium text-muted-foreground">{t('campaign.wizard.frame', { n })}</legend>
      <div className="grid gap-4">
        <div className="flex flex-wrap items-end gap-x-3 gap-y-3">
          <Field label={advanced ? t('campaign.wizard.repeatTerm') : t('campaign.wizard.every')} required className="w-32">
            <Select
              aria-label={`${t('campaign.wizard.frame', { n })} · ${advanced ? t('campaign.wizard.repeatTerm') : t('campaign.wizard.every')}`}
              value={frame.unit}
              onValueChange={(v) => set({ unit: v as ScheduleFrame['unit'] })}
              options={UNITS.map((u) => ({ value: u, label: t(`campaign.wizard.unitTitle.${u}`) }))}
            />
          </Field>

          {advanced && frame.unit !== 'MONTH' && (
            <Field label={t('campaign.wizard.repeatEvery')} htmlFor={`${id}-every`} className="w-28">
              <div className="relative">
                {everyInput(undefined, `${id}-every`)}
                {suffix(unitLabel)}
              </div>
            </Field>
          )}

          <Field label={t('campaign.wizard.sendTime')} required htmlFor={`${id}-time`} className="w-32">
            <Input id={`${id}-time`} type="time" value={frame.sendTime ?? ''} onChange={(e) => set({ sendTime: e.target.value })} />
          </Field>

          {advanced && (
            <Field label={t('campaign.wizard.maxRuns')} htmlFor={`${id}-runs`} className="w-52">
              <div className="relative">
                <Input
                  id={`${id}-runs`}
                  type="number"
                  inputMode="numeric"
                  min={1}
                  max={MAX_RUNS}
                  step={1}
                  placeholder={t('campaign.wizard.maxRunsPh')}
                  title={t('campaign.wizard.maxRunsHint')}
                  value={frame.maxRuns ?? ''}
                  onChange={(e) => set({ maxRuns: e.target.value === '' ? null : Number(e.target.value) })}
                  className="pr-[4.5rem]"
                />
                {suffix(t('campaign.wizard.maxRunsUnit'))}
              </div>
            </Field>
          )}

          <Button
            variant="ghost"
            size="icon"
            className="ml-auto text-danger hover:bg-danger-soft hover:text-danger"
            disabled={!canRemove}
            onClick={onRemove}
            aria-label={t('campaign.wizard.removeFrame', { n })}
            title={t('campaign.wizard.removeFrame', { n })}
          >
            <Trash2 />
          </Button>
        </div>

        {advanced && frame.unit === 'WEEK' && (
          <div role="group" aria-label={t('campaign.wizard.weekdays')} className="flex flex-wrap gap-x-6 gap-y-3">
            {WEEK_ORDER.map((d) => {
              const on = f.weekdays.includes(d)
              return (
                <label key={d} className="flex cursor-pointer items-center gap-2 text-sm">
                  <Checkbox checked={on} onCheckedChange={(c) => set({ weekdays: c === true ? sortWeek([...f.weekdays, d]) : f.weekdays.filter((x) => x !== d) })} />
                  {t(`weekdayLong.${d}`)}
                </label>
              )
            })}
          </div>
        )}

        {advanced && frame.unit === 'MONTH' && (
          <RadioGroup value={f.monthMode} onValueChange={(v) => set({ monthMode: v as 'DAY' | 'WEEKDAY' })} className="grid gap-3">
            <div className="flex flex-wrap items-center gap-3 text-sm">
              <RadioItem value="DAY" aria-label={t('campaign.wizard.monthByDay')} className="text-muted-foreground">
                {t('campaign.wizard.every')}
              </RadioItem>
              <Select
                aria-label={t('campaign.wizard.monthByDay')}
                className="w-44"
                value={String(f.monthDay)}
                onValueChange={(v) => set({ monthMode: 'DAY', monthDay: Number(v) })}
                options={MONTH_DAYS.map((d) => ({ value: String(d), label: d === -1 ? t('campaign.wizard.lastDay') : t('campaign.wizard.monthDay', { day: d }) }))}
              />
              <span className="text-muted-foreground">{t('campaign.wizard.ofEvery')}</span>
              {everyInput({ monthMode: 'DAY' })}
              <span className="text-muted-foreground">{unitLabel}</span>
            </div>
            <div className="flex flex-wrap items-center gap-3 text-sm">
              <RadioItem value="WEEKDAY" aria-label={t('campaign.wizard.monthByWeekday')} className="text-muted-foreground">
                {t('campaign.wizard.every')}
              </RadioItem>
              <Select
                aria-label={t('campaign.wizard.weekOrdinal')}
                className="w-36"
                value={String(f.weekOrdinal)}
                onValueChange={(v) => set({ monthMode: 'WEEKDAY', weekOrdinal: Number(v) })}
                options={ORDINALS.map((o) => ({ value: String(o), label: t(`campaign.wizard.ordinal.${o}`) }))}
              />
              <Select
                aria-label={t('campaign.wizard.weekdays')}
                className="w-36"
                value={String(f.weekday)}
                onValueChange={(v) => set({ monthMode: 'WEEKDAY', weekday: Number(v) })}
                options={WEEK_ORDER.map((d) => ({ value: String(d), label: t(`weekdayLong.${d}`) }))}
              />
              <span className="text-muted-foreground">{t('campaign.wizard.ofEvery')}</span>
              {everyInput({ monthMode: 'WEEKDAY' })}
              <span className="text-muted-foreground">{unitLabel}</span>
            </div>
          </RadioGroup>
        )}
      </div>
    </fieldset>
  )
}
