import { useTranslation } from 'react-i18next'
import { FlaskConical, Mail, MessageCircle, MessageSquareText, Phone, Rocket, Zap } from 'lucide-react'
import { StatusDot, type BadgeVariant } from '@/components/ui/badge'
import type { CampaignStatus, CampaignSummary, Channel, PriceQuoteStatus, SegmentStatus } from '@/api/types'
import { cn } from '@/lib/utils'

/**
 * Ô icon đầu dòng chiến dịch: tia sét = sự kiện, bình thí nghiệm = thử nghiệm, tên lửa = chính thức.
 * Chiến dịch sự kiện thử nghiệm vẫn là tia sét, nên nơi dùng phải tự hiện tag "Thử nghiệm" cho trường hợp đó.
 */
export function CampaignTile({ c }: { c: Pick<CampaignSummary, 'mode' | 'type'> }) {
  const { t } = useTranslation()
  const flask = c.mode === 'TEST' && c.type !== 'EVENT'
  return (
    <span
      className={cn('grid size-9 shrink-0 place-items-center rounded-lg', c.mode === 'TEST' ? 'bg-info-soft text-info' : 'bg-accent text-brand-600')}
      {...(flask ? { role: 'img', title: t('campaign.mode.TEST'), 'aria-label': t('campaign.mode.TEST') } : {})}
    >
      {c.type === 'EVENT' ? <Zap className="size-4" /> : flask ? <FlaskConical className="size-4" /> : <Rocket className="size-4" />}
    </span>
  )
}

const CAMPAIGN: Record<CampaignStatus, BadgeVariant> = {
  DRAFT: 'neutral',
  PENDING_APPROVAL: 'warning',
  SCHEDULED: 'info',
  RUNNING: 'success',
  PAUSED: 'outline',
  COMPLETED: 'brand',
  REJECTED: 'danger',
  CANCELLED: 'neutral',
}
export function CampaignStatusBadge({ status, className }: { status: CampaignStatus; className?: string }) {
  const { t } = useTranslation()
  return (
    <StatusDot variant={CAMPAIGN[status]} className={className}>
      {t(`campaignStatus.${status}`)}
    </StatusDot>
  )
}

const SEGMENT: Record<SegmentStatus, BadgeVariant> = { BUILDING: 'info', READY: 'success', FAILED: 'danger', ARCHIVED: 'neutral' }
export function SegmentStatusBadge({ status }: { status: SegmentStatus }) {
  const { t } = useTranslation()
  return <StatusDot variant={SEGMENT[status]}>{t(`segmentStatus.${status}`)}</StatusDot>
}

const PRICE: Record<PriceQuoteStatus, BadgeVariant> = { DRAFT: 'neutral', LOCKED: 'success', ENDED: 'outline' }
export function PriceStatusBadge({ status }: { status: PriceQuoteStatus }) {
  const { t } = useTranslation()
  return <StatusDot variant={PRICE[status]}>{t(`priceStatus.${status}`)}</StatusDot>
}

export function ActiveBadge({ status }: { status: 'ACTIVE' | 'LOCKED' | 'REVOKED' }) {
  const { t } = useTranslation()
  return <StatusDot variant={status === 'ACTIVE' ? 'success' : 'danger'}>{t(`activeStatus.${status}`)}</StatusDot>
}

/** Biểu tượng + màu cố định theo kênh (màu theo entity, không theo thứ hạng). */
export const CHANNEL_META: Record<Channel, { icon: typeof Mail; color: string }> = {
  SMS: { icon: MessageSquareText, color: 'var(--series-1)' },
  EMAIL: { icon: Mail, color: 'var(--series-2)' },
  WHATSAPP: { icon: MessageCircle, color: 'var(--series-3)' },
  USSD: { icon: Phone, color: 'var(--series-4)' },
}

export function ChannelChips({ channels, className }: { channels: Channel[]; className?: string }) {
  const { t } = useTranslation()
  return (
    <div className={cn('flex flex-wrap gap-1', className)}>
      {channels.map((c) => {
        const M = CHANNEL_META[c]
        return (
          <span
            key={c}
            title={t(`channel.${c}`)}
            className="inline-flex items-center gap-1 rounded-md border bg-card px-1.5 py-0.5 text-[11px] font-medium text-foreground/80"
          >
            <M.icon className="size-3" style={{ color: M.color }} />
            {t(`channel.${c}`)}
          </span>
        )
      })}
    </div>
  )
}
