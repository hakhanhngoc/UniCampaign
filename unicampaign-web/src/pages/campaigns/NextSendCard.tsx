import { useTranslation } from 'react-i18next'
import { CalendarClock, Info, RefreshCcw, Send, ShieldAlert } from 'lucide-react'
import type { CampaignDetail, CampaignNextSend } from '@/api/types'
import { useNextSend } from '@/features/campaign/nextSend'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/misc'
import { fmtDate, fmtDateTime, fmtNumber, fmtTime } from '@/lib/format'

/** Thời điểm dự kiến gửi, theo trạng thái chiến dịch. */
function whenText(n: CampaignNextSend, t: (k: string, o?: Record<string, unknown>) => string) {
  if (n.paused) return t('campaign.nextSend.whenPaused')
  if (!n.at) return t('campaign.nextSend.whenApproved')
  if (n.awaitingApproval) return t('campaign.nextSend.whenAfterApproval', { at: fmtDateTime(n.at) })
  return fmtDateTime(n.at)
}

/**
 * "Lần gửi tin tiếp theo" (yêu cầu 21/12/2026, mục 6): bao nhiêu khách hàng thoả điều kiện chiến dịch sẽ nhận tin ở đợt
 * gửi kế tiếp, và lúc nào. Số liệu do BE tính đúng như bộ máy gửi tin (trừ nhóm đối chứng, chiến dịch loại trừ và — chế
 * độ WHITELIST — số ngoài whitelist bắn thử); tự làm mới mỗi phút. Ẩn khi chiến dịch đã kết thúc.
 */
export function NextSendCard({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const q = useNextSend(c.id)
  const n = q.data

  if (q.isLoading) return <Skeleton className="mb-6 h-28 w-full rounded-xl" />
  if (!n || n.state === 'ENDED') return null

  const header = (
    <div className="flex min-w-0 flex-1 items-start gap-3">
      <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-600 dark:bg-brand-500/15">
        <Send className="size-4" />
      </span>
      <div className="min-w-0">
        <h3 className="font-semibold">{t('campaign.nextSend.title')}</h3>
        <p className="text-sm text-muted-foreground">{n.state === 'UPCOMING' ? t(n.planned ? 'campaign.nextSend.sourcePlanned' : 'campaign.nextSend.sourceEstimate') : t(`campaign.nextSend.state.${n.state}`)}</p>
      </div>
    </div>
  )

  const refresh = (
    <Button type="button" variant="ghost" size="sm" onClick={() => q.refetch()} loading={q.isFetching} aria-label={t('campaign.nextSend.refresh')}>
      <RefreshCcw />
      <span className="text-xs text-muted-foreground tabular">{t('campaign.nextSend.updated', { at: fmtTime(new Date(q.dataUpdatedAt)) })}</span>
    </Button>
  )

  if (n.state !== 'UPCOMING')
    return (
      <Card className="mb-6" data-testid="next-send">
        <CardContent className="flex flex-wrap items-center gap-3 pt-6">
          {header}
          {refresh}
        </CardContent>
      </Card>
    )

  // Các phần bị trừ khỏi đợt gửi — chỉ hiện dòng khác 0
  const minus: string[] = [
    ...(n.excluded ? [t('campaign.nextSend.minusExcluded', { n: fmtNumber(n.excluded) })] : []),
    ...(n.notWhitelisted ? [t('campaign.nextSend.minusWhitelist', { n: fmtNumber(n.notWhitelisted) })] : []),
  ]

  return (
    <Card className="mb-6" data-testid="next-send">
      <CardContent className="grid gap-4 pt-6">
        <div className="flex flex-wrap items-start gap-3">
          {header}
          <Badge variant={n.planned ? 'success' : 'info'}>{t(n.planned ? 'campaign.nextSend.planned' : 'campaign.nextSend.estimate')}</Badge>
          {refresh}
        </div>

        <div className="grid gap-3 sm:grid-cols-3">
          <div className="rounded-xl border p-4">
            <div className="flex items-center gap-1.5 text-xs font-medium text-muted-foreground">
              <CalendarClock className="size-3.5" />
              {t('campaign.nextSend.when')}
            </div>
            <div className="mt-1.5 text-[15px] leading-snug font-semibold tabular">{whenText(n, t)}</div>
          </div>
          <div className="rounded-xl border p-4">
            <div className="text-xs font-medium text-muted-foreground">{t('campaign.nextSend.customers')}</div>
            <div className="mt-1.5 text-[22px] leading-tight font-semibold tabular" data-testid="next-send-customers">
              {fmtNumber(n.customers)}
            </div>
            {minus.length > 0 && <div className="mt-1 text-xs text-muted-foreground">{t('campaign.nextSend.fromCandidates', { n: fmtNumber(n.candidates) })}</div>}
          </div>
          <div className="rounded-xl border p-4">
            <div className="text-xs font-medium text-muted-foreground">{t('campaign.nextSend.messages')}</div>
            <div className="mt-1.5 text-[22px] leading-tight font-semibold tabular">{fmtNumber(n.messages)}</div>
            {n.planned && n.remainingMessages > n.messages && <div className="mt-1 text-xs text-muted-foreground">{t('campaign.nextSend.remaining', { n: fmtNumber(n.remainingMessages) })}</div>}
          </div>
        </div>

        <ul className="grid gap-1 text-[13px] text-muted-foreground">
          {!n.planned && (
            <li>
              {t('campaign.nextSend.segmentLine', { members: fmtNumber(n.segmentMembers) })}
              {n.controlOrUnassigned > 0 && ` · ${t('campaign.nextSend.minusControl', { n: fmtNumber(n.controlOrUnassigned) })}`}
            </li>
          )}
          {minus.length > 0 && <li>{minus.join(' · ')}</li>}
          {n.latestDayCount != null && n.latestSnapshotDay && (
            <li className="flex items-start gap-1.5">
              <Info className="mt-0.5 size-3.5 shrink-0" />
              {t('campaign.nextSend.latestDay', {
                built: n.segmentSnapshotDay ? fmtDate(n.segmentSnapshotDay) : '—',
                day: fmtDate(n.latestSnapshotDay),
                n: fmtNumber(n.latestDayCount),
              })}
            </li>
          )}
        </ul>

        {n.dispatchMode === 'WHITELIST' && (
          <p className="flex items-start gap-2 rounded-lg border border-warning/25 bg-warning-soft/70 px-3 py-2 text-xs">
            <ShieldAlert className="mt-0.5 size-3.5 shrink-0 text-warning" />
            {t('campaign.nextSend.whitelistMode')}
          </p>
        )}
      </CardContent>
    </Card>
  )
}
