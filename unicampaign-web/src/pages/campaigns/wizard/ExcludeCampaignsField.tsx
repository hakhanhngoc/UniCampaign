import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Ban, Plus, X } from 'lucide-react'
import type { CampaignRef } from '@/api/types'
import { useExclusionCandidates } from '@/features/campaign/api'
import { MAX_EXCLUDED, campaignRefLabel } from '@/features/campaign/exclusion'
import { SearchInput } from '@/components/common/SearchInput'
import { CampaignStatusBadge } from '@/components/common/status'
import { Skeleton } from '@/components/ui/misc'
import { fmtDate } from '@/lib/format'


/**
 * Bước 2 · "Chiến dịch loại trừ" (SRS UC-06 trường 8, BR-06.11): khách hàng đang nhận một trong các chiến dịch này sẽ không
 * nhận chiến dịch đang tạo. Chỉ chọn được chiến dịch Đang chạy (mọi workspace, BE tìm theo tên / mã, tối đa 20 kết quả).
 * Chiến dịch đã chọn trước đó mà nay không còn chạy vẫn giữ trong danh sách, kèm nhãn trạng thái.
 */
export function ExcludeCampaignsField({ value, onChange, excludeId }: { value: CampaignRef[]; onChange: (v: CampaignRef[]) => void; excludeId: number | null }) {
  const { t } = useTranslation()
  const [query, setQuery] = React.useState('')
  const list = useExclusionCandidates(query, excludeId)
  const chosen = new Set(value.map((c) => c.id))
  const items = (list.data ?? []).filter((c) => !chosen.has(c.id))
  const full = value.length >= MAX_EXCLUDED

  return (
    <section className="grid gap-3" data-testid="exclude-campaigns">
      <div>
        <h3 className="text-sm font-semibold">{t('campaign.exclude.title')}</h3>
        <p className="mt-0.5 text-xs text-muted-foreground">{t('campaign.exclude.hint', { max: MAX_EXCLUDED })}</p>
      </div>

      {value.length > 0 && (
        <ul className="flex flex-wrap gap-2" aria-label={t('campaign.exclude.selected')}>
          {value.map((c) => (
            <li key={c.id} className="flex max-w-full min-w-0 items-center gap-1.5 rounded-lg border bg-muted/40 py-1 pr-1 pl-2.5 text-xs">
              <Ban className="size-3.5 shrink-0 text-muted-foreground" />
              <span className="min-w-0 truncate font-medium" title={campaignRefLabel(c)}>
                {campaignRefLabel(c)}
              </span>
              {c.status !== 'RUNNING' && <CampaignStatusBadge status={c.status} />}
              <button
                type="button"
                aria-label={t('campaign.exclude.remove', { name: c.name })}
                onClick={() => onChange(value.filter((x) => x.id !== c.id))}
                className="grid size-5 shrink-0 cursor-pointer place-items-center rounded text-muted-foreground hover:bg-muted hover:text-foreground"
              >
                <X className="size-3.5" />
              </button>
            </li>
          ))}
        </ul>
      )}

      <div className="overflow-hidden rounded-xl border">
        <div className="flex flex-wrap items-center gap-2 border-b bg-muted/40 px-3 py-2">
          <SearchInput value={query} onChange={setQuery} placeholder={t('campaign.exclude.searchPh')} className="w-full sm:w-72" />
          <span className="ml-auto text-xs text-muted-foreground tabular">{t('campaign.exclude.count', { count: value.length, max: MAX_EXCLUDED })}</span>
        </div>
        {list.isLoading ? (
          <div className="grid gap-2 p-3">
            {[0, 1].map((i) => (
              <Skeleton key={i} className="h-7" />
            ))}
          </div>
        ) : items.length === 0 ? (
          <p className="px-4 py-4 text-center text-sm text-muted-foreground">{query ? t('common.noResult') : t('campaign.exclude.none')}</p>
        ) : (
          <ul className="max-h-56 divide-y overflow-y-auto">
            {items.map((c) => (
              <li key={c.id} className="flex min-w-0 items-center gap-3 px-3 py-2 text-sm">
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-medium" title={c.name}>
                    {c.name}
                  </span>
                  <span className="block truncate text-xs text-muted-foreground">
                    {c.code} · {c.workspaceName}
                    {c.endAt ? ` · ${t('campaign.exclude.until', { date: fmtDate(c.endAt) })}` : ''}
                  </span>
                </span>
                <button
                  type="button"
                  disabled={full}
                  onClick={() => onChange([...value, c])}
                  className="inline-flex shrink-0 cursor-pointer items-center gap-1 rounded-md border px-2 py-1 text-xs font-medium hover:bg-muted disabled:cursor-not-allowed disabled:opacity-50"
                >
                  <Plus className="size-3.5" />
                  {t('campaign.exclude.add')}
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>
      {full && <p className="text-xs text-warning">{t('campaign.exclude.full', { max: MAX_EXCLUDED })}</p>}
    </section>
  )
}

/**
 * Danh sách chiến dịch loại trừ chỉ đọc (màn chi tiết tab Thiết lập — SRS UC-07 trường 9; khung duyệt — UC-09 trường 6).
 * Không gắn link: chiến dịch có thể thuộc workspace khác, mở theo workspace đang chọn sẽ 404.
 */
export function ExcludedCampaigns({ refs }: { refs: CampaignRef[] }) {
  const { t } = useTranslation()
  if (!refs.length) return <span className="text-muted-foreground">{t('campaign.exclude.empty')}</span>
  return (
    <ul className="grid gap-1" data-testid="excluded-campaigns">
      {refs.map((c) => (
        <li key={c.id} className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1">
          <span className="min-w-0 truncate" title={campaignRefLabel(c)}>
            {campaignRefLabel(c)}
          </span>
          <span className="text-xs font-normal text-muted-foreground">{c.workspaceCode}</span>
          {c.status !== 'RUNNING' && <CampaignStatusBadge status={c.status} />}
        </li>
      ))}
    </ul>
  )
}
