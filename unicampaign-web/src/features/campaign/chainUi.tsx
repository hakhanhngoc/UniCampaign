/*
 * Mảnh giao diện dùng chung của Nhóm chiến dịch & chuỗi kế thừa (đặc tả mục 3.3, 4.3, 5.7, 10.1): thanh Tình trạng chiến
 * dịch của nhóm + chú thích màu, nhãn đối tượng kế thừa, nhãn vai trò, nhãn "Cần sửa".
 */
import { useTranslation } from 'react-i18next'
import { AlertTriangle, GitBranch, Link2, Sprout } from 'lucide-react'
import type { CampaignStatus, ChainRole, InheritType, NeedsReviewReason } from '@/api/types'
import { STATUS_ORDER } from './chain'
import { Badge, type BadgeVariant } from '@/components/ui/badge'
import { Tooltip } from '@/components/ui/misc'
import { fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'

/** Thứ tự bộ nhãn (mục 10.1): thanh tình trạng, chú thích màu và tooltip đều theo thứ tự này. */

/**
 * Màu đoạn trên thanh tình trạng — cùng họ màu với chấm của nhãn trạng thái (`CampaignStatusBadge`) để đọc liền mạch;
 * Nháp nhạt, Đã huỷ đậm để hai trạng thái xám tách nhau, Tạm dừng cam nhạt khác Hoàn thành cam đậm.
 */
const BAR: Record<CampaignStatus, string> = {
  DRAFT: 'bg-muted-foreground/30',
  PENDING_APPROVAL: 'bg-warning',
  REJECTED: 'bg-danger',
  SCHEDULED: 'bg-info',
  RUNNING: 'bg-success',
  PAUSED: 'bg-brand-300',
  CANCELLED: 'bg-foreground/55',
  COMPLETED: 'bg-brand-600',
}

/**
 * Thanh Tình trạng chiến dịch của một nhóm: mỗi trạng thái có chiến dịch là một đoạn, dài theo tỷ lệ; dòng chữ dưới thanh
 * "N đang chạy" / "Không có chiến dịch đang chạy" / "Chưa có chiến dịch"; hover hiện số từng trạng thái.
 */
export function GroupStatusBar({ counts, className }: { counts: Partial<Record<CampaignStatus, number>>; className?: string }) {
  const { t } = useTranslation()
  const parts = STATUS_ORDER.map((s) => [s, counts[s] ?? 0] as const).filter(([, n]) => n > 0)
  const total = parts.reduce((a, [, n]) => a + n, 0)
  const running = counts.RUNNING ?? 0
  const summary = parts.map(([s, n]) => `${t(`campaignStatus.${s}`)}: ${fmtNumber(n)}`).join(' · ')
  return (
    <div className={cn('min-w-0', className)}>
      <Tooltip content={total ? summary : null}>
        <div
          role="img"
          aria-label={total ? summary : t('group.noCampaign')}
          tabIndex={total ? 0 : undefined}
          className="flex h-2 w-full gap-px overflow-hidden rounded-full bg-muted outline-none focus-visible:ring-[3px] focus-visible:ring-ring"
        >
          {parts.map(([s, n]) => (
            <span key={s} className={cn('h-full', BAR[s])} style={{ width: `${(n / total) * 100}%` }} />
          ))}
        </div>
      </Tooltip>
      <div className={cn('mt-1.5 text-xs', running ? 'font-medium text-success' : 'text-muted-foreground')}>
        {!total ? t('group.noCampaign') : running ? t('group.running', { n: fmtNumber(running) }) : t('group.noRunning')}
      </div>
    </div>
  )
}

/** Chú thích màu của thanh tình trạng, theo thứ tự bộ nhãn. */
export function StatusLegend({ className }: { className?: string }) {
  const { t } = useTranslation()
  return (
    <ul aria-label={t('group.legend')} className={cn('flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-muted-foreground', className)}>
      {STATUS_ORDER.map((s) => (
        <li key={s} className="inline-flex items-center gap-1.5 whitespace-nowrap">
          <span className={cn('size-2 rounded-full', BAR[s])} aria-hidden />
          {t(`campaignStatus.${s}`)}
        </li>
      ))}
    </ul>
  )
}

const INHERIT: Record<InheritType, BadgeVariant> = { NOT_CONVERTED: 'warning', CONVERTED: 'success', FAILED_DELIVERY: 'danger' }

/** Nhãn đối tượng kế thừa: Chưa đạt mục tiêu (cam) / Đạt mục tiêu (xanh lá) / Gửi WhatsApp lỗi (đỏ). */
export function InheritTag({ type, className }: { type: InheritType | null | undefined; className?: string }) {
  const { t } = useTranslation()
  if (!type) return <span className="text-muted-foreground">—</span>
  return (
    <Badge variant={INHERIT[type]} className={className}>
      {t(`chain.inherit.${type}`)}
    </Badge>
  )
}

const ROLE_ICON: Record<ChainRole, typeof Sprout> = { ROOT: Sprout, INHERITED: GitBranch, INDEPENDENT: Link2 }
const ROLE_VARIANT: Record<ChainRole, BadgeVariant> = { ROOT: 'brand', INHERITED: 'info', INDEPENDENT: 'neutral' }

/** Nhãn vai trò trong chuỗi: Chiến dịch gốc / Kế thừa / Độc lập. */
export function ChainRoleBadge({ role, className }: { role: ChainRole; className?: string }) {
  const { t } = useTranslation()
  const Icon = ROLE_ICON[role]
  return (
    <Badge variant={ROLE_VARIANT[role]} className={className}>
      <Icon aria-hidden />
      {t(`chain.role.${role}`)}
    </Badge>
  )
}

/** Nhãn "Cần sửa" (mục 5.7): chữ đỏ cạnh tên, hover / focus hiện lý do. Không phải trạng thái chiến dịch. */
export function NeedsReviewTag({ reasons, className }: { reasons: NeedsReviewReason[]; className?: string }) {
  const { t } = useTranslation()
  const text = reasons.length ? reasons.map((r) => t(`chain.reason.${r}`)).join('; ') : t('chain.needsReview')
  return (
    <Tooltip content={text}>
      <span
        tabIndex={0}
        aria-label={`${t('chain.needsReview')}: ${text}`}
        className={cn('inline-flex shrink-0 cursor-help items-center gap-1 text-xs font-medium text-danger outline-none focus-visible:ring-[3px] focus-visible:ring-ring rounded', className)}
      >
        <AlertTriangle className="size-3.5" aria-hidden />
        {t('chain.needsReview')}
      </span>
    </Tooltip>
  )
}
