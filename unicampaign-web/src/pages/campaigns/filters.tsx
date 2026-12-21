import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Check, ChevronDown, FolderKanban, FolderX, Search, X } from 'lucide-react'
import type { CampaignStatus } from '@/api/types'
import { useGroupOptions } from '@/features/campaign/api'
import { STATUS_ORDER } from '@/features/campaign/chain'
import { CampaignStatusBadge } from '@/components/common/status'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Checkbox, Popover, PopoverContent, PopoverTrigger } from '@/components/ui/misc'
import { cn } from '@/lib/utils'

/** Giá trị bộ lọc nhóm: '' = Tất cả nhóm, 'none' = Chưa thuộc nhóm, còn lại = id nhóm. */
export const UNGROUPED = 'none'

export const triggerCls =
  'flex h-9 w-full cursor-pointer items-center justify-between gap-2 rounded-lg border border-input bg-card px-3 text-sm whitespace-nowrap shadow-xs outline-none transition focus-visible:border-brand-500 focus-visible:ring-[3px] focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50'

/**
 * Bộ lọc "Chọn nhóm chiến dịch" (đặc tả mục 3.2): ô tìm tên nhóm; "Tất cả nhóm" và "Chưa thuộc nhóm" cố định ở trên;
 * danh sách nhóm đang hoạt động cao khoảng 5 dòng, cuộn bên trong; chú thích sắp xếp cố định ở dưới.
 */
export function GroupFilter({ value, label, onChange, className }: { value: string; label?: string | null; onChange: (v: string) => void; className?: string }) {
  const { t } = useTranslation()
  const [open, setOpen] = React.useState(false)
  const [query, setQuery] = React.useState('')
  const options = useGroupOptions(query.trim(), open)
  const pick = (v: string) => {
    onChange(v)
    setOpen(false)
    setQuery('')
  }
  const current = value === UNGROUPED ? t('group.filter.ungrouped') : value ? (label ?? '…') : t('group.filter.all')
  // hàm vẽ một dòng (không phải component: không tạo component trong lúc render)
  const item = (v: string, children: React.ReactNode, icon?: React.ReactNode) => (
    <button
      key={v}
      type="button"
      role="option"
      aria-selected={value === v}
      onClick={() => pick(v)}
      className={cn('flex w-full cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm hover:bg-muted', value === v && 'font-medium text-foreground')}
    >
      {icon}
      <span className="min-w-0 flex-1 truncate">{children}</span>
      {value === v && <Check className="size-4 shrink-0 text-brand-600" />}
    </button>
  )
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <button type="button" className={cn(triggerCls, className)} aria-label={t('group.filter.placeholder')}>
          <span className={cn('flex min-w-0 items-center gap-2 truncate', !value && 'text-muted-foreground')}>
            <FolderKanban className="size-4 shrink-0 opacity-60" />
            <span className="truncate">{current}</span>
          </span>
          <ChevronDown className="size-4 shrink-0 opacity-60" />
        </button>
      </PopoverTrigger>
      <PopoverContent align="start" className="w-72 p-0">
        <div className="relative border-b p-2">
          <Search className="pointer-events-none absolute top-1/2 left-4.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input value={query} onChange={(e) => setQuery(e.target.value)} placeholder={t('group.filter.search')} className="h-8 pl-8" autoFocus />
        </div>
        <div role="listbox" aria-label={t('group.filter.placeholder')} className="p-1">
          {item('', t('group.filter.all'))}
          {item(UNGROUPED, t('group.filter.ungrouped'), <FolderX className="size-4 text-muted-foreground" />)}
          <div className="my-1 border-t" />
          <div className="max-h-44 overflow-y-auto scrollbar-thin">
            {options.data?.length ? (
              options.data.map((g) => item(String(g.id), g.name))
            ) : (
              <p className="px-2 py-3 text-center text-xs text-muted-foreground">{options.isLoading ? '…' : t('group.noMatch')}</p>
            )}
          </div>
        </div>
        <p className="border-t px-3 py-2 text-xs text-muted-foreground">{t('group.filter.sortNote')}</p>
      </PopoverContent>
    </Popover>
  )
}

/** Bộ lọc chọn nhiều trạng thái (đặc tả mục 3 "Quy ước chung"); thứ tự theo bộ nhãn. */
export function StatusMultiFilter({
  value,
  onChange,
  className,
  disabled,
}: {
  value: CampaignStatus[]
  onChange: (v: CampaignStatus[]) => void
  className?: string
  disabled?: boolean
}) {
  const { t } = useTranslation()
  const label = !value.length ? t('common.allStatus') : value.length === 1 ? t(`campaignStatus.${value[0]}`) : t('campaign.statusCount', { n: value.length })
  const toggle = (s: CampaignStatus) => onChange(value.includes(s) ? value.filter((x) => x !== s) : STATUS_ORDER.filter((x) => x === s || value.includes(x)))
  return (
    <Popover>
      <PopoverTrigger asChild>
        <button type="button" disabled={disabled} className={cn(triggerCls, className)} aria-label={t('campaign.statusFilter')}>
          <span className={cn('truncate', !value.length && 'text-muted-foreground')}>{label}</span>
          <ChevronDown className="size-4 shrink-0 opacity-60" />
        </button>
      </PopoverTrigger>
      <PopoverContent align="end" className="w-60 p-1">
        <div role="group" aria-label={t('campaign.statusFilter')}>
          {STATUS_ORDER.map((s) => (
            <label key={s} className="flex cursor-pointer items-center gap-2.5 rounded-md px-2 py-1.5 hover:bg-muted">
              <Checkbox checked={value.includes(s)} onCheckedChange={() => toggle(s)} />
              <CampaignStatusBadge status={s} />
            </label>
          ))}
        </div>
        {value.length > 0 && (
          <div className="mt-1 border-t p-1">
            <Button variant="ghost" size="sm" className="w-full justify-start" onClick={() => onChange([])}>
              <X />
              {t('common.clear')}
            </Button>
          </div>
        )}
      </PopoverContent>
    </Popover>
  )
}
