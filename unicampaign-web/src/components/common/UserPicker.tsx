import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Check, ChevronDown, Search, UserRound } from 'lucide-react'
import { useDebounced } from '@/features/sync/api'
import { Input } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/misc'
import { cn, initials } from '@/lib/utils'

export interface UserPickerOption {
  username: string
  fullName: string | null
  /** Nhãn trạng thái bên phải dòng (đã khoá, đã là thành viên…) */
  badge?: React.ReactNode
  /** Vẫn hiện để người dùng hiểu vì sao, nhưng không chọn được */
  disabled?: boolean
}

/**
 * Ô chọn người dùng có tìm kiếm theo họ tên / username (yêu cầu 23/12/2026): bấm mở danh sách, gõ để lọc (chờ 300 ms
 * rồi mới gọi BE), chọn một dòng → `onChange(username)`. `fetchOptions` gọi BE; `queryKey` phân biệt nguồn dữ liệu
 * (thành viên workspace / quản trị người dùng) để cache không lẫn nhau.
 */
export function UserPicker({
  value,
  onChange,
  queryKey,
  fetchOptions,
  invalid,
  ariaLabel,
}: {
  value: string
  onChange: (username: string) => void
  queryKey: readonly unknown[]
  fetchOptions: (query: string) => Promise<UserPickerOption[]>
  invalid?: boolean
  ariaLabel: string
}) {
  const { t } = useTranslation()
  const [open, setOpen] = React.useState(false)
  const [query, setQuery] = React.useState('')
  // Dòng vừa chọn, để ô hiện họ tên mà không phải gọi lại BE; form đặt lại value = '' thì ô về placeholder.
  const [picked, setPicked] = React.useState<UserPickerOption | null>(null)
  const q = useDebounced(query.trim(), 300)
  const options = useQuery({
    queryKey: [...queryKey, 'user-options', q],
    queryFn: () => fetchOptions(q),
    placeholderData: keepPreviousData,
    enabled: open,
  })

  const shown = value ? (picked?.username === value ? picked : { username: value, fullName: null }) : null
  const pick = (o: UserPickerOption) => {
    setPicked(o)
    onChange(o.username)
    setOpen(false)
    setQuery('')
  }

  return (
    <Popover
      open={open}
      onOpenChange={(o) => {
        setOpen(o)
        if (!o) setQuery('')
      }}
    >
      <PopoverTrigger asChild>
        <button
          type="button"
          aria-label={ariaLabel}
          aria-invalid={invalid || undefined}
          className={cn(
            'flex h-9 w-full cursor-pointer items-center justify-between gap-2 rounded-lg border border-input bg-card px-3 text-sm whitespace-nowrap shadow-xs outline-none transition focus-visible:border-brand-500 focus-visible:ring-[3px] focus-visible:ring-ring',
            invalid && 'border-danger',
          )}
        >
          {shown ? (
            <span className="flex min-w-0 items-center gap-2">
              <span className="truncate">{shown.fullName ?? `@${shown.username}`}</span>
              {shown.fullName && <span className="truncate text-xs text-muted-foreground">@{shown.username}</span>}
            </span>
          ) : (
            <span className="flex min-w-0 items-center gap-2 text-muted-foreground">
              <UserRound className="size-4 shrink-0 opacity-60" />
              <span className="truncate">{t('userPicker.placeholder')}</span>
            </span>
          )}
          <ChevronDown className="size-4 shrink-0 opacity-60" />
        </button>
      </PopoverTrigger>
      <PopoverContent align="start" className="w-(--radix-popover-trigger-width) min-w-72 p-0">
        <div className="relative border-b p-2">
          <Search className="pointer-events-none absolute top-1/2 left-4.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={t('userPicker.search')}
            maxLength={100}
            className="h-8 pl-8"
            autoFocus
          />
        </div>
        <div role="listbox" aria-label={ariaLabel} className="max-h-64 overflow-y-auto p-1 scrollbar-thin">
          {(options.data ?? []).map((o) => {
            const selected = value === o.username
            return (
              <button
                key={o.username}
                type="button"
                role="option"
                aria-selected={selected}
                aria-disabled={o.disabled || undefined}
                disabled={o.disabled}
                onClick={() => pick(o)}
                className={cn(
                  'flex w-full cursor-pointer items-center gap-2.5 rounded-md px-2 py-1.5 text-left hover:bg-muted',
                  selected && 'bg-accent',
                  o.disabled && 'cursor-not-allowed opacity-60 hover:bg-transparent',
                )}
              >
                <span className="grid size-7 shrink-0 place-items-center rounded-full bg-muted text-[11px] font-semibold">
                  {initials(o.fullName ?? o.username)}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium">{o.fullName ?? o.username}</span>
                  <span className="block truncate text-xs text-muted-foreground">@{o.username}</span>
                </span>
                {o.badge}
                {selected && <Check className="size-4 shrink-0 text-brand-600" />}
              </button>
            )
          })}
          {!options.data?.length && (
            <p className="px-2 py-3 text-center text-xs text-muted-foreground">
              {options.isLoading ? '…' : options.isError ? t('userPicker.error') : t('userPicker.noMatch')}
            </p>
          )}
        </div>
        {(options.data?.length ?? 0) >= 20 && <p className="border-t px-3 py-1.5 text-[11px] text-muted-foreground">{t('userPicker.more')}</p>}
      </PopoverContent>
    </Popover>
  )
}
