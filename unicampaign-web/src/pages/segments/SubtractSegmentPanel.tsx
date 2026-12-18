import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Calculator, Users2 } from 'lucide-react'
import { RadioGroup as RadioPrimitive } from 'radix-ui'
import type { Segment } from '@/api/types'
import { errorMessage } from '@/api/client'
import { useEstimateSubtract, useSegments } from '@/features/campaign/api'
import { SearchInput } from '@/components/common/SearchInput'
import { Button } from '@/components/ui/button'
import { Checkbox, Skeleton } from '@/components/ui/misc'
import { fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'

/** Khớp SegmentService.SUBTRACT_MAX_EXCLUDES. */
export const SUBTRACT_MAX_EXCLUDES = 20
const LIMIT = 100
const COLS = 'grid grid-cols-[minmax(0,1fr)_5.5rem_3.5rem_4.5rem] items-center gap-x-3'

export type SegRef = Pick<Segment, 'id' | 'name' | 'totalUsers'>

/**
 * Tab "Phép trừ tệp (A − B)" của hộp thoại tạo tệp (yêu cầu bổ sung mục 6): tệp mới = khách hàng thuộc tệp gốc A nhưng không
 * thuộc tệp loại trừ B nào. Một danh sách tệp Sẵn sàng (BE tìm theo tên) với hai cột chọn: A (một tệp) và B (nhiều tệp, tối đa 20).
 * Tệp đã chọn được giữ cả khi ô tìm kiếm đang ẩn chúng.
 */
export function SubtractSegmentPanel({ base, excludes, onChange }: { base: SegRef | null; excludes: SegRef[]; onChange: (base: SegRef | null, excludes: SegRef[]) => void }) {
  const { t } = useTranslation()
  const [query, setQuery] = React.useState('')
  const list = useSegments({ page: 0, size: LIMIT, status: 'READY', query: query || undefined })
  const estimate = useEstimateSubtract()
  const items = list.data?.items ?? []
  const total = list.data?.meta.totalItems ?? items.length
  const bIds = new Set(excludes.map((x) => x.id))
  const full = excludes.length >= SUBTRACT_MAX_EXCLUDES

  const change = (a: SegRef | null, b: SegRef[]) => {
    estimate.reset()
    onChange(a, b)
  }
  const pickBase = (s: SegRef) => change(s, excludes.filter((x) => x.id !== s.id))
  const toggleB = (s: SegRef, on: boolean) => change(base?.id === s.id ? null : base, on ? [...excludes, s] : excludes.filter((x) => x.id !== s.id))
  const ref = (s: Segment): SegRef => ({ id: s.id, name: s.name, totalUsers: s.totalUsers })

  return (
    <div className="grid gap-3">
      <p className="text-xs text-muted-foreground">{t('segment.subtract.desc', { max: SUBTRACT_MAX_EXCLUDES })}</p>

      <div className="grid gap-1.5 rounded-xl border bg-muted/30 px-3 py-2.5 text-sm" data-testid="subtract-summary">
        <div className="flex min-w-0 gap-2">
          <span className="w-32 shrink-0 text-muted-foreground">{t('segment.subtract.base')}</span>
          <span className={cn('min-w-0 truncate', base ? 'font-medium' : 'text-muted-foreground')} title={base?.name}>
            {base ? `${base.name} (${fmtNumber(base.totalUsers)})` : t('segment.subtract.pickBase')}
          </span>
        </div>
        <div className="flex min-w-0 gap-2">
          <span className="w-32 shrink-0 text-muted-foreground">{t('segment.subtract.excludes')}</span>
          <span className={cn('min-w-0', excludes.length ? 'font-medium' : 'text-muted-foreground')}>
            {excludes.length ? excludes.map((x) => x.name).join(', ') : t('segment.subtract.pickExcludes')}
          </span>
        </div>
        <div className="mt-1 flex flex-wrap items-center gap-2 border-t pt-2">
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={!base || excludes.length === 0}
            loading={estimate.isPending}
            onClick={() => base && estimate.mutate({ baseSegmentId: base.id, excludeSegmentIds: excludes.map((x) => x.id) })}
          >
            <Calculator />
            {t('segment.estimate')}
          </Button>
          {estimate.data && (
            <span className="text-sm" data-testid="subtract-estimate">
              {t('segment.subtract.remaining')}: <b className="tabular">{fmtNumber(estimate.data.estimatedCount)}</b>
            </span>
          )}
          {estimate.isError && <span className="text-sm text-danger">{errorMessage(estimate.error)}</span>}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <SearchInput value={query} onChange={setQuery} placeholder={t('segment.searchPh')} className="w-full sm:w-64" />
        {list.data && <span className="ml-auto text-xs text-muted-foreground">{t('campaign.wizard.segReady', { count: total })}</span>}
      </div>

      <div className="overflow-hidden rounded-xl border">
        <div className={cn(COLS, 'border-b bg-muted/40 px-4 py-2 text-xs font-medium text-muted-foreground')}>
          <span>{t('segment.name')}</span>
          <span className="text-right">{t('segment.count')}</span>
          <span className="text-center">A</span>
          <span className="text-center">B</span>
        </div>
        {list.isLoading ? (
          <div className="grid gap-2 p-3">
            {[0, 1, 2].map((i) => (
              <Skeleton key={i} className="h-7" />
            ))}
          </div>
        ) : items.length === 0 ? (
          <div className="flex flex-col items-center gap-1 px-4 py-6 text-center text-sm text-muted-foreground">
            <Users2 className="mb-1 size-6 opacity-60" />
            {query ? t('common.noResult') : t('campaign.wizard.segNone')}
          </div>
        ) : (
          <RadioPrimitive.Root
            aria-label={t('segment.subtract.base')}
            value={base ? String(base.id) : ''}
            onValueChange={(v) => {
              const s = items.find((x) => String(x.id) === v)
              if (s) pickBase(ref(s))
            }}
            className="max-h-[16rem] divide-y overflow-y-auto"
          >
            {items.map((s) => {
              const isB = bIds.has(s.id)
              return (
                <div key={s.id} className={cn(COLS, 'px-4 py-2 text-sm', base?.id === s.id && 'bg-accent/60', isB && 'bg-danger-soft/50')}>
                  <span className="min-w-0 truncate font-medium" title={s.name}>
                    {s.name}
                  </span>
                  <span className="text-right tabular">{fmtNumber(s.totalUsers)}</span>
                  <span className="grid place-items-center">
                    <RadioPrimitive.Item
                      value={String(s.id)}
                      aria-label={`${t('segment.subtract.base')}: ${s.name}`}
                      className="grid size-4 cursor-pointer place-items-center rounded-full border border-input bg-card outline-none focus-visible:ring-[3px] focus-visible:ring-ring data-[state=checked]:border-brand-500"
                    >
                      <RadioPrimitive.Indicator className="size-2 rounded-full bg-brand-500" />
                    </RadioPrimitive.Item>
                  </span>
                  <span className="grid place-items-center">
                    <Checkbox
                      aria-label={`${t('segment.subtract.excludes')}: ${s.name}`}
                      checked={isB}
                      disabled={!isB && full}
                      onCheckedChange={(v) => toggleB(ref(s), v === true)}
                    />
                  </span>
                </div>
              )
            })}
          </RadioPrimitive.Root>
        )}
        {total > items.length && <p className="border-t bg-muted/30 px-4 py-2 text-xs text-muted-foreground">{t('campaign.wizard.segMore', { shown: items.length, total: fmtNumber(total) })}</p>}
      </div>
      {full && <p className="text-xs text-warning">{t('segment.subtract.full', { max: SUBTRACT_MAX_EXCLUDES })}</p>}
    </div>
  )
}
