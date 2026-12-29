import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Info } from 'lucide-react'
import type { CampaignActionStat, CampaignDetail } from '@/api/types'
import { useCampaignActionStats } from '@/features/campaign/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { Tooltip } from '@/components/ui/misc'
import { fmtNumber, fmtPercent, fmtSigned, sendSuccessRate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { errorMessage } from '@/api/client'

type Col = 'sendRate' | 'sent' | 'failed' | 'openRate' | 'opens' | 'clickRate' | 'clicks' | 'conversionRate' | 'conversions' | 'uplift'

const ratio = (part: number, whole: number) => (whole > 0 ? part / whole : 0)

/** Tiêu đề cột kèm ⓘ: rê chuột xem cách tính. */
function Head({ col }: { col: Col }) {
  const { t } = useTranslation()
  return (
    <span className="inline-flex items-center gap-1 whitespace-nowrap">
      {t(`campaign.actionStats.col.${col}`)}
      <Tooltip content={t(`campaign.actionStats.hint.${col}`)}>
        <button type="button" className="cursor-help text-muted-foreground hover:text-foreground" aria-label={t(`campaign.actionStats.hint.${col}`)}>
          <Info className="size-3.5" />
        </button>
      </Tooltip>
    </span>
  )
}

/**
 * Bảng "Hiệu quả theo hành động" ở tab Báo cáo (thay thẻ Hiệu quả theo kênh): mỗi hành động của nhóm không đối chứng một dòng, số liệu cả
 * chiến dịch từ bộ máy gửi. Mở / click / chuyển đổi chưa có nguồn nên BE trả 0, mức tăng hiệu quả chưa tính hiện "-".
 */
export function ActionStatsTable({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const q = useCampaignActionStats(c.id)
  // nhiều nhóm (A/B): ghi tên nhóm trước hành động để phân biệt
  const multiGroup = new Set((q.data ?? []).map((r) => r.groupId)).size > 1

  const columns: Column<CampaignActionStat>[] = React.useMemo(() => {
    const num = (col: Col, value: (r: CampaignActionStat) => React.ReactNode): Column<CampaignActionStat> => ({
      key: col,
      header: <Head col={col} />,
      cell: (r) => <span className="tabular">{value(r)}</span>,
    })
    return [
      {
        key: 'action',
        header: t('campaign.actionStats.col.action'),
        cell: (r) => (
          <span className="whitespace-nowrap">
            {multiGroup && <span className="text-muted-foreground">{r.groupName} · </span>}
            {r.channel ? t(`channel.${r.channel}`) : t(`actionType.${r.type}`)}
          </span>
        ),
      },
      num('sendRate', (r) => fmtPercent(sendSuccessRate(r.sent, r.failed))),
      num('sent', (r) => fmtNumber(r.sent)),
      num('failed', (r) => fmtNumber(r.failed)),
      num('openRate', (r) => fmtPercent(ratio(r.opens, r.sent))),
      num('opens', (r) => fmtNumber(r.opens)),
      num('clickRate', (r) => fmtPercent(ratio(r.clicks, r.sent))),
      num('clicks', (r) => fmtNumber(r.clicks)),
      num('conversionRate', (r) => fmtPercent(ratio(r.conversions, r.sent))),
      num('conversions', (r) => fmtNumber(r.conversions)),
      num('uplift', (r) =>
        r.uplift == null ? '-' : <span className={cn('font-semibold', r.uplift > 0 ? 'text-success' : r.uplift < 0 ? 'text-danger' : 'text-muted-foreground')}>{fmtSigned(r.uplift)} pp</span>,
      ),
    ]
  }, [t, multiGroup])

  return (
    <DataTable
      columns={columns}
      rows={q.data}
      rowKey={(r) => r.actionId}
      loading={q.isLoading}
      error={q.isError ? errorMessage(q.error) : undefined}
      empty={t('campaign.actionStats.noData')}
      toolbar={
        <div>
          <div className="font-semibold">{t('campaign.actionStats.title')}</div>
          <div className="text-xs text-muted-foreground">{t('campaign.actionStats.scope')}</div>
        </div>
      }
    />
  )
}
