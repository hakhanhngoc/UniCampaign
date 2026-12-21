import { useTranslation } from 'react-i18next'
import { ArrowDown, ArrowUp, ArrowUpDown } from 'lucide-react'
import { cn } from '@/lib/utils'

export type SortDir = 'asc' | 'desc'

/**
 * Tiêu đề cột bấm để sắp xếp: lần đầu giảm dần (mới nhất trước), bấm lại đảo chiều. Mũi tên cho biết cột đang sắp xếp
 * và chiều; `aria-sort` đặt ở `th` không làm được qua DataTable nên dùng nhãn nút.
 */
export function SortHeader({
  label,
  field,
  sort,
  dir,
  onSort,
  className,
}: {
  label: string
  field: string
  sort: string
  dir: SortDir
  onSort: (field: string, dir: SortDir) => void
  className?: string
}) {
  const { t } = useTranslation()
  const active = sort === field
  const Icon = !active ? ArrowUpDown : dir === 'asc' ? ArrowUp : ArrowDown
  return (
    <button
      type="button"
      onClick={() => onSort(field, active && dir === 'desc' ? 'asc' : 'desc')}
      aria-label={t('campaign.sortBy', { col: label })}
      className={cn(
        'inline-flex max-w-full cursor-pointer items-center gap-1 rounded uppercase outline-none hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring',
        active && 'text-foreground',
        className,
      )}
    >
      <span className="truncate">{label}</span>
      <Icon className={cn('size-3 shrink-0', !active && 'opacity-50')} aria-hidden />
    </button>
  )
}
