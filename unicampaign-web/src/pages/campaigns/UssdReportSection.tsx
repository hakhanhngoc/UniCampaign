import { useTranslation } from 'react-i18next'
import { CheckCircle2, CircleHelp, Info, MessageSquareReply, Send, XCircle } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { CampaignDetail, UssdReportMenu } from '@/api/types'
import { useCampaignUssdReport } from '@/features/ussd/api'
import { ChartCard } from '@/components/common/ChartCard'
import { StatCard } from '@/components/common/StatCard'
import { CHANNEL_META } from '@/components/common/status'
import { Tooltip } from '@/components/ui/misc'
import { fmtNumber } from '@/lib/format'

const USSD = CHANNEL_META.USSD

/**
 * Báo cáo USSD Push của chiến dịch (đọc từ hệ thống USSD qua BE): 5 số tổng và mỗi menu một biểu đồ số thuê bao theo
 * phím bấm. Mọi số là số thuê bao khác nhau — một thuê bao bấm nhiều phím được đếm ở mỗi phím.
 */
export function UssdReportSection({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const r = useCampaignUssdReport(c.id)
  const d = r.data
  const menus = (d?.programs ?? []).flatMap((p) => p.menus.map((m) => ({ program: p, menu: m })))
  const multiProgram = (d?.programs.length ?? 0) > 1

  return (
    <section className="grid gap-4" data-testid="ussd-report">
      <div>
        <h3 className="flex items-center gap-2 text-base font-semibold">
          <USSD.icon className="size-4" style={{ color: USSD.color }} />
          {t('ussd.report.title')}
        </h3>
        <p className="mt-0.5 flex items-start gap-1.5 text-xs text-muted-foreground">
          <Info className="mt-px size-3.5 shrink-0" />
          {t('ussd.report.distinctNote')}
        </p>
      </div>
      {r.isError ? (
        <p className="text-sm text-danger">{errorMessage(r.error)}</p>
      ) : d && !d.configured ? (
        <p className="rounded-lg border border-dashed px-4 py-3 text-sm text-muted-foreground">{t('ussd.report.notConfigured')}</p>
      ) : (
        <>
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-5">
            <StatCard label={t('ussd.report.pushed')} icon={<Send />} loading={r.isLoading} value={d && fmtNumber(d.totalPushed)} />
            <StatCard label={t('ussd.report.responded')} icon={<MessageSquareReply />} loading={r.isLoading} value={d && fmtNumber(d.totalResponded)} />
            <StatCard label={t('ussd.report.registerSuccess')} icon={<CheckCircle2 />} loading={r.isLoading} value={d && fmtNumber(d.totalRegisterSuccess)} />
            <StatCard label={t('ussd.report.registerFailed')} icon={<XCircle />} loading={r.isLoading} value={d && fmtNumber(d.totalRegisterFailed)} />
            <StatCard label={t('ussd.report.registerUnknown')} icon={<CircleHelp />} loading={r.isLoading} value={d && fmtNumber(d.totalRegisterUnknown)} />
          </div>
          {d && menus.length === 0 && <p className="text-sm text-muted-foreground">{t('ussd.report.noMenus')}</p>}
          {menus.length > 0 && (
            <div className="grid gap-6 xl:grid-cols-2">
              {menus.map(({ program, menu }) => (
                <ChartCard
                  key={`${program.programId}-${menu.stateId}`}
                  title={menu.stateName}
                  description={multiProgram ? `${program.programName} (#${program.programId})` : t('ussd.report.menuDesc', { id: menu.stateId })}
                  height={Math.max(120, menu.choices.length * 40 + 16)}
                  table={{
                    columns: [t('ussd.report.input'), t('ussd.report.nextStep'), t('ussd.report.subscribers')],
                    rows: menu.choices.map((ch) => [ch.input, ch.nextStateName ?? '—', fmtNumber(ch.totalSubscribers)]),
                  }}
                >
                  <ChoiceBars menu={menu} />
                </ChartCard>
              ))}
            </div>
          )}
        </>
      )}
    </section>
  )
}

/** Thanh ngang số thuê bao theo phím của một menu (màu cố định kênh USSD); kèm bảng ở ChartCard. */
function ChoiceBars({ menu }: { menu: UssdReportMenu }) {
  const { t } = useTranslation()
  if (menu.choices.length === 0) return <p className="text-sm text-muted-foreground">{t('ussd.report.noChoices')}</p>
  const max = Math.max(1, ...menu.choices.map((c) => c.totalSubscribers))
  return (
    <ul className="grid gap-2.5">
      {menu.choices.map((ch) => {
        const label = `${t('ussd.report.key', { input: ch.input === '*' ? t('ussd.script.anyInput') : ch.input })}${ch.nextStateName ? ` → ${ch.nextStateName}` : ''}`
        return (
          <li key={ch.input} className="grid grid-cols-[minmax(0,10rem)_1fr_auto] items-center gap-3 text-[13px] sm:grid-cols-[minmax(0,14rem)_1fr_auto]">
            <span className="truncate" title={label}>
              {label}
            </span>
            <Tooltip content={`${label}: ${fmtNumber(ch.totalSubscribers)}`}>
              <div className="h-6 rounded-md bg-muted">
                <div className="h-full rounded-md" style={{ width: `${Math.max(1.5, (ch.totalSubscribers / max) * 100)}%`, background: USSD.color }} />
              </div>
            </Tooltip>
            <span className="w-16 text-right font-medium tabular">{fmtNumber(ch.totalSubscribers)}</span>
          </li>
        )
      })}
    </ul>
  )
}
