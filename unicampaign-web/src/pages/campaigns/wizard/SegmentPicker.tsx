import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { RadioGroup as RadioPrimitive } from 'radix-ui'
import { CheckCircle2, Users2 } from 'lucide-react'
import { useSegment, useSegments } from '@/features/campaign/api'
import { SearchInput } from '@/components/common/SearchInput'
import { SegmentStatusBadge } from '@/components/common/status'
import { Badge } from '@/components/ui/badge'
import { SegmentedRadio, Skeleton } from '@/components/ui/misc'
import { fmtDate, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'

/** Số tệp tải một lần; nhiều hơn thì nhắc tìm theo tên (BE lọc `query`). */
const LIMIT = 100
/**
 * Cột: nút chọn · tên · loại · số khách hàng · cập nhật. Khung hẹp (< 32rem, vd. màn 1024px) bỏ cột Loại — loại hiện thành dòng
 * nhỏ dưới tên để tên còn đủ chỗ; cột Cập nhật chỉ có khi khung ≥ 42rem.
 */
const COLS = 'grid grid-cols-[1rem_minmax(0,1fr)_5.5rem] items-center gap-x-3 @lg:grid-cols-[1rem_minmax(0,1fr)_9rem_6.5rem] @2xl:grid-cols-[1rem_minmax(0,1fr)_9rem_6.5rem_6rem]'

/**
 * Bước 2 · chọn tệp khách hàng. Danh sách dạng bảng một dòng / tệp (thay cho thẻ lớn 2 cột), cao tối đa ~8 dòng rồi cuộn,
 * có ô tìm theo tên và lọc loại tệp (lọc ở BE, chỉ tệp READY). Tệp đang chọn luôn hiện ở dòng "Đã chọn" phía trên, kể cả
 * khi bộ lọc đang ẩn nó.
 */
export function SegmentPicker({ value, onChange }: { value: number | null; onChange: (id: number) => void }) {
  const { t } = useTranslation()
  const [query, setQuery] = React.useState('')
  const [type, setType] = React.useState('')
  const list = useSegments({ page: 0, size: LIMIT, status: 'READY', query: query || undefined, type: type || undefined })
  const selected = useSegment(value)
  const items = list.data?.items ?? []
  const total = list.data?.meta.totalItems ?? items.length
  const filtered = !!query || !!type
  const sel = selected.data

  return (
    <div className="@container grid gap-3">
      <div className="flex flex-wrap items-center gap-2">
        <SearchInput value={query} onChange={setQuery} placeholder={t('segment.searchPh')} className="w-full @lg:w-64" />
        <SegmentedRadio
          size="sm"
          aria-label={t('segment.type')}
          value={type || 'ALL'}
          onValueChange={(v) => setType(v === 'ALL' ? '' : v)}
          options={[
            { value: 'ALL', label: t('segment.allTypes') },
            { value: 'QUERY', label: t('segmentType.QUERY') },
            { value: 'FILE', label: t('segmentType.FILE') },
            { value: 'SUBTRACT', label: t('segmentType.SUBTRACT') },
          ]}
        />
        {list.data && <span className="ml-auto text-xs text-muted-foreground">{t('campaign.wizard.segReady', { count: total })}</span>}
      </div>

      {sel && (
        <div className="flex min-w-0 items-center gap-2 rounded-lg border border-brand-500/40 bg-accent/60 px-3 py-2 text-sm">
          <CheckCircle2 className="size-4 shrink-0 text-brand-600" />
          <span className="shrink-0 text-muted-foreground">{t('campaign.wizard.segSelected')}:</span>
          <span className="min-w-0 truncate font-medium" title={sel.name}>
            {sel.name}
          </span>
          {sel.status !== 'READY' && <SegmentStatusBadge status={sel.status} />}
          <span className="ml-auto shrink-0 text-muted-foreground">
            <span className="font-semibold text-foreground tabular">{fmtNumber(sel.totalUsers)}</span> {t('campaign.wizard.subs')}
          </span>
        </div>
      )}

      <div className="overflow-hidden rounded-xl border">
        <div className={cn(COLS, 'border-b bg-muted/40 px-4 py-2 text-xs font-medium text-muted-foreground')}>
          <span />
          <span>{t('segment.name')}</span>
          <span className="hidden @lg:block">{t('segment.type')}</span>
          <span className="text-right">{t('segment.count')}</span>
          <span className="hidden text-right @2xl:block">{t('common.updatedAt')}</span>
        </div>
        {list.isLoading ? (
          <div className="grid gap-2 p-3">
            {[0, 1, 2, 3].map((i) => (
              <Skeleton key={i} className="h-8" />
            ))}
          </div>
        ) : items.length === 0 ? (
          <div className="flex flex-col items-center gap-1 px-4 py-8 text-center text-sm text-muted-foreground">
            <Users2 className="mb-1 size-6 opacity-60" />
            {filtered ? (
              <>
                <span className="font-medium text-foreground">{t('common.noResult')}</span>
                {t('common.noResultDesc')}
              </>
            ) : (
              t('campaign.wizard.segNone')
            )}
          </div>
        ) : (
          <RadioPrimitive.Root
            aria-label={t('campaign.wizard.steps.audience')}
            value={value ? String(value) : ''}
            onValueChange={(v) => onChange(Number(v))}
            className="max-h-[22.5rem] divide-y overflow-y-auto"
          >
            {items.map((s) => (
              <RadioPrimitive.Item
                key={s.id}
                value={String(s.id)}
                className={cn(
                  COLS,
                  'group w-full cursor-pointer px-4 py-2.5 text-left text-sm outline-none transition-colors hover:bg-muted/50 focus-visible:bg-muted/60 focus-visible:ring-[3px] focus-visible:ring-ring focus-visible:ring-inset data-[state=checked]:bg-accent/60',
                )}
              >
                <span className="grid size-4 place-items-center rounded-full border border-input bg-card group-data-[state=checked]:border-brand-500">
                  <RadioPrimitive.Indicator className="size-2 rounded-full bg-brand-500" />
                </span>
                <span className="min-w-0">
                  <span className="block truncate font-medium group-data-[state=checked]:text-brand-700 dark:group-data-[state=checked]:text-brand-300" title={s.name}>
                    {s.name}
                  </span>
                  <span className="block truncate text-xs text-muted-foreground @lg:hidden">{t(`segmentType.${s.type}`)}</span>
                </span>
                <span className="hidden min-w-0 @lg:block">
                  <Badge variant="outline" className="max-w-full truncate">
                    {t(`segmentType.${s.type}`)}
                  </Badge>
                </span>
                <span className="text-right tabular">{fmtNumber(s.totalUsers)}</span>
                <span className="hidden text-right text-xs text-muted-foreground tabular @2xl:block">{fmtDate(s.updatedAt ?? s.createdAt)}</span>
              </RadioPrimitive.Item>
            ))}
          </RadioPrimitive.Root>
        )}
        {total > items.length && <p className="border-t bg-muted/30 px-4 py-2 text-xs text-muted-foreground">{t('campaign.wizard.segMore', { shown: items.length, total: fmtNumber(total) })}</p>}
      </div>
    </div>
  )
}
