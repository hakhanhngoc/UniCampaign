import { useTranslation } from 'react-i18next'
import { Info } from 'lucide-react'
import type { CostEstimate } from '@/api/types'
import { fmtKip, fmtNumber } from '@/lib/format'

/**
 * Cách ra con số chi phí dự kiến (SRS BR-06.6), theo đúng kết quả BE trả về: mỗi nhóm không đối chứng = số KH × Σ(đơn
 * giá × số tin SMS ghép × số kỳ lặp) + phí theo thời hạn. Chiến dịch vô hạn chỉ ước tính 1 kỳ — nhắc đặt ngân sách tối đa.
 * `grouped` = false (Chính thức, một nhóm nhận cả tệp): bỏ cột Nhóm.
 */
export function CostBreakdown({ cost, grouped = true }: { cost: CostEstimate; grouped?: boolean }) {
  const { t } = useTranslation()
  if (!cost.groups.length) return null
  return (
    <div className="rounded-xl border">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b px-4 py-3">
        <span className="text-sm font-semibold">{t('campaign.cost.title')}</span>
        <span className="text-xs text-muted-foreground">
          {cost.perCycle ? t('campaign.cost.runsPerCycle') : t('campaign.cost.runs', { n: fmtNumber(cost.runs) })}
        </span>
      </div>
      <div className="overflow-x-auto scrollbar-thin">
        <table className="w-full text-sm">
          <thead>
            <tr className="border-b bg-muted/50 text-xs text-muted-foreground uppercase">
              {grouped && <th className="px-4 py-2 text-left font-medium">{t('campaign.cost.group')}</th>}
              <th className="px-4 py-2 text-right font-medium">{t('campaign.cost.recipients')}</th>
              <th className="px-4 py-2 text-left font-medium">{t('campaign.cost.perRecipient')}</th>
              <th className="px-4 py-2 text-right font-medium">{t('campaign.cost.timeFee')}</th>
              <th className="px-4 py-2 text-right font-medium">{t('campaign.cost.amount')}</th>
            </tr>
          </thead>
          <tbody>
            {cost.groups.map((g) => (
              <tr key={g.groupId} className="border-b align-top last:border-0">
                {grouped && (
                  <td className="px-4 py-2.5">
                    <span className="font-medium">{g.name}</span>
                    <span className="ml-1.5 text-xs text-muted-foreground tabular">{g.allocationPercent}%</span>
                  </td>
                )}
                <td className="px-4 py-2.5 text-right tabular">{fmtNumber(g.recipients)}</td>
                <td className="px-4 py-2.5">
                  {g.actions.length === 0 ? (
                    <span className="text-muted-foreground">—</span>
                  ) : (
                    <ul className="space-y-0.5">
                      {g.actions.map((a, i) => (
                        <li key={`${a.actionId}-${i}`} className="text-xs">
                          <span className="font-medium">{t(`actionType.${a.type}`)}</span>
                          <span className="text-muted-foreground tabular">
                            {' '}
                            {fmtKip(a.unitPrice)}
                            {a.type === 'NOTIFICATION_SMS' && ` × ${t('campaign.cost.parts', { n: a.smsParts })}`}
                            {a.runs !== 1 && ` × ${t('campaign.cost.runsShort', { n: fmtNumber(a.runs) })}`}
                            {' = '}
                            {fmtKip(a.lineCost)}
                          </span>
                        </li>
                      ))}
                    </ul>
                  )}
                </td>
                <td className="px-4 py-2.5 text-right tabular">{g.timeFee ? fmtKip(g.timeFee) : '—'}</td>
                <td className="px-4 py-2.5 text-right font-medium tabular">{fmtKip(Math.round(g.cost))}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {cost.perCycle && (
        <p className="flex gap-2 border-t px-4 py-2.5 text-xs text-muted-foreground">
          <Info className="mt-px size-3.5 shrink-0" />
          {t('campaign.cost.perCycleHint')}
        </p>
      )}
    </div>
  )
}
