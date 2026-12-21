import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Check, ChevronDown, FolderKanban, Lock, Plus, Search, X } from 'lucide-react'
import { useCampaignGroup, useGroupOptions, useSaveCampaignGroup } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { isGroupGone } from '@/features/campaign/chain'
import { Input } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/misc'
import { notifyFail, notifyOk } from '@/lib/notify'
import { cn } from '@/lib/utils'
import { triggerCls } from '../filters'
import { GROUP_NAME_MAX } from '../groups/GroupDialogs'

/**
 * Ô "Nhóm chiến dịch" ở bước 1 của wizard (đặc tả mục 4): tìm theo tên, chọn một nhóm, hoặc gõ tên chưa có rồi
 * "Tạo nhóm “X”" để tạo và chọn ngay; "Bỏ nhóm" để chiến dịch không thuộc nhóm. `locked` = khoá ô (tạo / sửa từ màn
 * Chi tiết nhóm, hoặc chiến dịch đã thuộc chuỗi) — chú thích giải thích lý do hiện ngay dưới ô.
 */
export function GroupField({
  value,
  onChange,
  locked,
  invalid,
}: {
  value: number | null
  onChange: (id: number | null) => void
  /** Câu giải thích vì sao không đổi được nhóm (đã dịch); null = đổi được */
  locked?: string | null
  invalid?: boolean
}) {
  const { t } = useTranslation()
  const can = useCan()
  const [open, setOpen] = React.useState(false)
  const [query, setQuery] = React.useState('')
  const name = query.trim()
  const options = useGroupOptions(name, open)
  const current = useCampaignGroup(value)
  const create = useSaveCampaignGroup()
  const gone = isGroupGone(current.error)

  const pick = (id: number | null) => {
    onChange(id)
    setOpen(false)
    setQuery('')
  }
  const exact = (options.data ?? []).some((g) => g.name.trim().toLowerCase() === name.toLowerCase())
  const canCreate = can('CAMPAIGN_CREATE') && name.length > 0 && name.length <= GROUP_NAME_MAX && !exact && !options.isFetching
  const quickCreate = () =>
    create.mutate(
      { name, description: null },
      {
        onSuccess: (g) => {
          notifyOk(t('notify.action.groupCreate'), g.name)
          pick(g.id)
        },
        onError: (e) => notifyFail(t('notify.action.groupCreate'), e),
      },
    )

  const label = value == null ? t('group.field.placeholder') : gone ? '—' : (current.data?.name ?? '…')
  const trigger = (
    <button
      type="button"
      disabled={!!locked}
      className={cn(triggerCls, (invalid || gone) && 'border-danger', locked && 'bg-muted/50')}
      aria-label={t('campaign.wizard.group')}
      aria-invalid={invalid || gone || undefined}
    >
      <span className={cn('flex min-w-0 items-center gap-2', value == null && 'text-muted-foreground')}>
        <FolderKanban className="size-4 shrink-0 opacity-60" />
        <span className="truncate">{label}</span>
      </span>
      {locked ? <Lock className="size-3.5 shrink-0 opacity-60" /> : <ChevronDown className="size-4 shrink-0 opacity-60" />}
    </button>
  )

  return (
    <div className="grid gap-1.5">
      {locked ? (
        trigger
      ) : (
        <Popover
          open={open}
          onOpenChange={(o) => {
            setOpen(o)
            if (!o) setQuery('')
          }}
        >
          <PopoverTrigger asChild>{trigger}</PopoverTrigger>
          <PopoverContent align="start" className="w-(--radix-popover-trigger-width) min-w-72 p-0">
            <div className="relative border-b p-2">
              <Search className="pointer-events-none absolute top-1/2 left-4.5 size-4 -translate-y-1/2 text-muted-foreground" />
              <Input
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && canCreate) {
                    e.preventDefault()
                    quickCreate()
                  }
                }}
                placeholder={t('group.field.search')}
                maxLength={GROUP_NAME_MAX}
                className="h-8 pl-8"
                autoFocus
              />
            </div>
            <div role="listbox" aria-label={t('campaign.wizard.group')} className="max-h-56 overflow-y-auto p-1 scrollbar-thin">
              {(options.data ?? []).map((g) => (
                <button
                  key={g.id}
                  type="button"
                  role="option"
                  aria-selected={value === g.id}
                  onClick={() => pick(g.id)}
                  className={cn('flex w-full cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm hover:bg-muted', value === g.id && 'font-medium')}
                >
                  <span className="min-w-0 flex-1 truncate">{g.name}</span>
                  {value === g.id && <Check className="size-4 shrink-0 text-brand-600" />}
                </button>
              ))}
              {!options.data?.length && !canCreate && (
                <p className="px-2 py-3 text-center text-xs text-muted-foreground">{options.isLoading ? '…' : t('group.noMatch')}</p>
              )}
            </div>
            {(canCreate || value != null) && (
              <div className="grid border-t p-1">
                {canCreate && (
                  <button
                    type="button"
                    disabled={create.isPending}
                    onClick={quickCreate}
                    className="flex w-full cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm font-medium text-link hover:bg-muted disabled:opacity-50"
                  >
                    <Plus className="size-4 shrink-0" />
                    <span className="min-w-0 truncate">{t('group.field.quickCreate', { name })}</span>
                  </button>
                )}
                {value != null && (
                  <button
                    type="button"
                    onClick={() => pick(null)}
                    className="flex w-full cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm text-muted-foreground hover:bg-muted"
                  >
                    <X className="size-4 shrink-0" />
                    {t('group.field.clear')}
                  </button>
                )}
              </div>
            )}
          </PopoverContent>
        </Popover>
      )}
      {gone ? (
        <p className="text-xs text-danger">{t('group.field.gone')}</p>
      ) : (
        locked && <p className="text-xs text-muted-foreground">{locked}</p>
      )}
    </div>
  )
}
