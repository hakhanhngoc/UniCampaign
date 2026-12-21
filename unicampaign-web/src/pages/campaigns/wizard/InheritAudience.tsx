import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowDown, Check, ChevronDown, FolderSearch, GitBranch, Info, Lock, Search, Target, Users, XCircle } from 'lucide-react'
import type { ChainSource, InheritType } from '@/api/types'
import { useChainSources } from '@/features/campaign/api'
import { ChainRoleBadge, InheritTag } from '@/features/campaign/chainUi'
import { Field } from '@/components/common/dialogs'
import { CampaignStatusBadge } from '@/components/common/status'
import { Input } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger, RadioCard, RadioGroup } from '@/components/ui/misc'
import { cn } from '@/lib/utils'
import { triggerCls } from '../filters'

export type AudienceMode = 'SEGMENT' | 'INHERIT'

/**
 * Chọn nguồn khách hàng ở bước 2 khi chiến dịch thuộc nhóm (đặc tả mục 5.2): "Chọn tệp khách hàng" như cũ, hoặc "Kế thừa
 * từ chiến dịch trong nhóm" — chỉ bật khi tạo từ màn Chi tiết nhóm. Chỉ chiến dịch mới chọn được; đã lưu thì giữ nguyên.
 */
export function AudienceModeCards({ value, onChange, inheritAllowed }: { value: AudienceMode; onChange: (v: AudienceMode) => void; inheritAllowed: boolean }) {
  const { t } = useTranslation()
  return (
    <Field label={t('chain.wizard.audienceMode')}>
      <RadioGroup value={value} onValueChange={(v) => onChange(v as AudienceMode)} className="grid gap-3 md:grid-cols-2">
        <RadioCard value="SEGMENT" icon={<Users />} title={t('chain.wizard.ownSegment')} description={t('chain.wizard.ownSegmentDesc')} />
        <RadioCard
          value="INHERIT"
          icon={<GitBranch />}
          disabled={!inheritAllowed}
          title={t('chain.wizard.inheritOption')}
          description={inheritAllowed ? t('chain.wizard.inheritOptionDesc') : t('chain.wizard.inheritOnlyFromGroup')}
        />
      </RadioGroup>
    </Field>
  )
}

const INHERIT_ICON: Record<InheritType, typeof Target> = { NOT_CONVERTED: FolderSearch, CONVERTED: Target, FAILED_DELIVERY: XCircle }

/**
 * Phần "Kế thừa từ chiến dịch trong nhóm": 1. chiến dịch nguồn (cùng nhóm, BE lọc nguồn hợp lệ), 2. đối tượng kế thừa
 * (Gửi WhatsApp lỗi chỉ khi nguồn có hành động WhatsApp), 3. quy tắc lấy tệp, rồi sơ đồ tóm tắt nguồn → chiến dịch này.
 */
export function InheritAudience({
  groupId,
  campaignId,
  name,
  parentId,
  inheritType,
  onSource,
  onInheritType,
  sourceLocked,
  initialSource,
}: {
  groupId: number | null
  /** Chiến dịch đang sửa (BE bỏ nó và các chiến dịch phía sau khỏi danh sách nguồn) */
  campaignId: number | null
  name: string
  parentId: number | null
  inheritType: InheritType | null
  onSource: (s: ChainSource) => void
  onInheritType: (v: InheritType) => void
  /** Chuỗi đang chờ duyệt: không đổi nguồn (BE trả lỗi chainSource) */
  sourceLocked?: boolean
  /** Nguồn đã lưu (khi nó không còn trong danh sách nguồn hợp lệ) để vẫn hiện tên */
  initialSource?: { id: number; code: string; name: string } | null
}) {
  const { t } = useTranslation()
  const sources = useChainSources(groupId, campaignId)
  const source = sources.data?.find((s) => s.id === parentId) ?? null
  const sourceLabel = source ?? (initialSource && initialSource.id === parentId ? initialSource : null)
  const noWhatsapp = source != null && !source.hasWhatsapp
  return (
    <div className="grid gap-6">
      <Field label={t('chain.wizard.source')} required hint={sourceLocked ? undefined : t('chain.wizard.sourceRule')}>
        <SourcePicker sources={sources.data ?? []} loading={sources.isLoading} value={parentId} label={sourceLabel} onChange={onSource} locked={sourceLocked} />
      </Field>

      <Field label={t('chain.wizard.target')} required hint={parentId == null ? t('chain.wizard.pickSourceFirst') : noWhatsapp ? t('chain.wizard.noWhatsapp') : undefined}>
        <RadioGroup value={inheritType ?? ''} onValueChange={(v) => onInheritType(v as InheritType)} className="grid gap-3 @3xl:grid-cols-3">
          {(['NOT_CONVERTED', 'CONVERTED', 'FAILED_DELIVERY'] as const).map((k) => {
            const Icon = INHERIT_ICON[k]
            return (
              <RadioCard
                key={k}
                value={k}
                disabled={parentId == null || (k === 'FAILED_DELIVERY' && noWhatsapp)}
                icon={<Icon />}
                title={t(`chain.inherit.${k}`)}
                description={t(`chain.inheritDesc.${k}`)}
              />
            )
          })}
        </RadioGroup>
      </Field>

      <div className="grid gap-1.5">
        <div className="text-sm font-medium">{t('chain.wizard.rule')}</div>
        <p className="flex items-start gap-2 rounded-lg bg-muted/60 px-3 py-2.5 text-[13px] leading-relaxed text-muted-foreground">
          <Info className="mt-0.5 size-4 shrink-0" />
          {t('chain.wizard.ruleText')}
        </p>
      </div>

      {sourceLabel && (
        <div className="grid gap-2" data-testid="inherit-summary">
          <div className="text-sm font-medium">{t('chain.wizard.summary')}</div>
          <div className="flex flex-col items-start gap-1.5 rounded-xl border p-4">
            <div className="flex max-w-full items-center gap-2 rounded-lg border bg-card px-3 py-2 text-sm shadow-xs">
              {source && <ChainRoleBadge role={source.role === 'INDEPENDENT' ? 'ROOT' : source.role} />}
              <span className="truncate font-medium">{sourceLabel.name}</span>
              <span className="shrink-0 font-mono text-xs text-muted-foreground">{sourceLabel.code}</span>
            </div>
            <div className="flex items-center gap-2 pl-5 text-xs text-muted-foreground">
              <ArrowDown className="size-4" />
              {inheritType ? <InheritTag type={inheritType} /> : <span>{t('chain.wizard.target')}</span>}
            </div>
            <div className="flex max-w-full items-center gap-2 rounded-lg border border-brand-500 bg-accent/60 px-3 py-2 text-sm">
              <ChainRoleBadge role="INHERITED" />
              <span className="truncate font-medium">{name.trim() || t('chain.wizard.thisCampaign')}</span>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

/** Ô chọn chiến dịch nguồn: tìm theo tên / mã, mỗi dòng có vai trò, trạng thái; lọc tại chỗ (danh sách của một nhóm). */
function SourcePicker({
  sources,
  loading,
  value,
  label,
  onChange,
  locked,
}: {
  sources: ChainSource[]
  loading: boolean
  value: number | null
  label: { name: string; code: string } | null
  onChange: (s: ChainSource) => void
  locked?: boolean
}) {
  const { t } = useTranslation()
  const [open, setOpen] = React.useState(false)
  const [query, setQuery] = React.useState('')
  const q = query.trim().toLowerCase()
  const list = q ? sources.filter((s) => s.name.toLowerCase().includes(q) || s.code.toLowerCase().includes(q)) : sources
  const trigger = (
    <button type="button" disabled={locked} className={cn(triggerCls, 'h-10', locked && 'bg-muted/50')} aria-label={t('chain.wizard.source')}>
      <span className={cn('flex min-w-0 items-center gap-2', !label && 'text-muted-foreground')}>
        <GitBranch className="size-4 shrink-0 opacity-60" />
        {label ? (
          <>
            <span className="truncate">{label.name}</span>
            <span className="shrink-0 font-mono text-xs text-muted-foreground">{label.code}</span>
          </>
        ) : (
          <span className="truncate">{t('chain.wizard.sourcePh')}</span>
        )}
      </span>
      {locked ? <Lock className="size-3.5 shrink-0 opacity-60" /> : <ChevronDown className="size-4 shrink-0 opacity-60" />}
    </button>
  )
  if (locked) return trigger
  return (
    <Popover
      open={open}
      onOpenChange={(o) => {
        setOpen(o)
        if (!o) setQuery('')
      }}
    >
      <PopoverTrigger asChild>{trigger}</PopoverTrigger>
      <PopoverContent align="start" className="w-(--radix-popover-trigger-width) min-w-80 p-0">
        <div className="relative border-b p-2">
          <Search className="pointer-events-none absolute top-1/2 left-4.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input value={query} onChange={(e) => setQuery(e.target.value)} placeholder={t('chain.wizard.sourceSearch')} className="h-8 pl-8" autoFocus />
        </div>
        <div role="listbox" aria-label={t('chain.wizard.source')} className="max-h-72 overflow-y-auto p-1 scrollbar-thin">
          {list.map((s) => (
            <button
              key={s.id}
              type="button"
              role="option"
              aria-selected={value === s.id}
              onClick={() => {
                onChange(s)
                setOpen(false)
                setQuery('')
              }}
              className={cn('flex w-full cursor-pointer items-start gap-2 rounded-md px-2 py-2 text-left text-sm hover:bg-muted', value === s.id && 'bg-accent/50')}
            >
              <span className="min-w-0 flex-1">
                <span className="block truncate font-medium">{s.name}</span>
                <span className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
                  <span className="font-mono">{s.code}</span>
                  <ChainRoleBadge role={s.role} />
                  <CampaignStatusBadge status={s.status} />
                  {s.role === 'INHERITED' && s.rootName && <span className="truncate">· {t('chain.role.ROOT')}: {s.rootName}</span>}
                </span>
              </span>
              {value === s.id && <Check className="mt-0.5 size-4 shrink-0 text-brand-600" />}
            </button>
          ))}
          {!list.length && <p className="px-2 py-4 text-center text-xs text-muted-foreground">{loading ? '…' : q ? t('group.noMatch') : t('chain.wizard.sourceNone')}</p>}
        </div>
      </PopoverContent>
    </Popover>
  )
}
