import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router-dom'
import {
  AlertOctagon,
  Ban,
  CalendarClock,
  ClipboardList,
  FileText,
  FlaskConical,
  Goal,
  Megaphone,
  Rocket,
  RotateCcw,
  Users2,
  Wallet,
  Zap,
} from 'lucide-react'
import type { ActionGroup, CampaignDetail, Channel } from '@/api/types'
import type { TFunction } from 'i18next'
import { useCampaign, useCampaignReport } from '@/features/campaign/api'
import { describeFrame, loadSchedule } from '@/features/campaign/schedule'
import { describeRelative, isRelative } from '@/features/campaign/chain'
import { InheritTag } from '@/features/campaign/chainUi'
import { goalCategoryLabel } from '@/features/campaign/goalCategory'
import { useCan } from '@/features/auth/permissions'
import { PageHeader } from '@/components/common/PageHeader'
import { ChartCard } from '@/components/common/ChartCard'
import { CampaignStatusBadge, CHANNEL_META } from '@/components/common/status'
import { FunnelBars, RateBar, TrendArea } from '@/components/charts/charts'
import { EmptyState } from '@/components/common/EmptyState'
import { DateRangeFilter } from '@/components/common/DateRangeFilter'
import { lastDays } from '@/lib/dateRange'
import { Badge } from '@/components/ui/badge'
import { Select } from '@/components/ui/select'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton, Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/misc'
import { fmtCompact, fmtDate, fmtDateTime, fmtKip, fmtNumber, fmtPercent, fmtSigned, sendSuccessRate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { CampaignMenu } from './campaignActions'
import { NextSendCard } from './NextSendCard'
import { NotConvertedCard } from './NotConvertedCard'
import { PendingApprovalBar } from './PendingApprovalBar'
import { ChainCard } from './ChainCard'
import { actionIcon, splitDelay } from './wizard/actionMeta'
import { UssdActionScript } from '@/features/ussd/components'
import { UssdReportSection } from './UssdReportSection'
import { ActionStatsTable } from './ActionStatsTable'
import { ConditionSummary } from '@/components/common/ConditionEditor'
import { ExcludedCampaigns } from './wizard/ExcludeCampaignsField'

type Metric = 'sent' | 'opens' | 'clicks' | 'conversions'

/** Uplift (điểm %) dương = xanh, âm = đỏ, bằng 0 (sau khi làm tròn 1 số lẻ như fmtSigned) = trung tính. */
const upliftTone = (v: number) => {
  const r = Math.round(v * 10)
  return r > 0 ? 'text-success' : r < 0 ? 'text-danger' : 'text-muted-foreground'
}

function Kpi({ label, value, sub }: { label: string; value: React.ReactNode; sub?: React.ReactNode }) {
  return (
    <div className="rounded-xl border bg-card p-4 shadow-card">
      <div className="text-xs font-medium text-muted-foreground">{label}</div>
      <div className="mt-1.5 text-[22px] leading-tight font-semibold tabular">{value}</div>
      {sub && <div className="mt-1 text-xs text-muted-foreground">{sub}</div>}
    </div>
  )
}

/** "2 giờ", "30 phút", "1 ngày" — thời gian chờ trước một hành động tuần tự (delayMinutes). */
function delayText(minutes: number, t: TFunction) {
  const d = splitDelay(minutes)
  return `${fmtNumber(d.value)} ${t(`campaign.wizard.delayUnit.${d.unit}`).toLocaleLowerCase()}`
}

function ReportTab({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const [range, setRange] = React.useState(() => lastDays(7))
  const [channel, setChannel] = React.useState<Channel | ''>('')
  const [metric, setMetric] = React.useState<Metric>('conversions')
  const r = useCampaignReport(c.id, range, channel || undefined)
  const started = ['RUNNING', 'PAUSED', 'COMPLETED'].includes(c.status)

  if (!started)
    return (
      <Card>
        <EmptyState icon={<CalendarClock />} title={t('campaign.detail.notStarted')} description={t('campaign.detail.notStartedDesc')} />
      </Card>
    )
  const tot = r.data?.totals
  const hasUssd = c.actionGroups.some((g) => g.actions.some((a) => a.type === 'NOTIFICATION_USSD'))
  return (
    <div className="grid gap-6">
      <div className="flex flex-wrap items-center justify-end gap-2">
        {/* Lọc theo kênh: chỉ các kênh chiến dịch có hành động; tổng, diễn biến, nhóm và bảng theo kênh đều theo kênh đã chọn */}
        {c.channels.length > 1 && (
          <Select
            className="w-44"
            aria-label={t('campaign.detail.channelFilter')}
            value={channel}
            onValueChange={(v) => setChannel(v as Channel | '')}
            allLabel={t('campaign.detail.allChannels')}
            options={c.channels.map((ch) => ({ value: ch, label: t(`channel.${ch}`) }))}
          />
        )}
        <DateRangeFilter value={range} onChange={setRange} maxDays={365} />
      </div>
      <div className="grid gap-4 sm:grid-cols-3 xl:grid-cols-6">
        {r.isLoading || !tot ? (
          Array.from({ length: 6 }).map((_, i) => <Skeleton key={i} className="h-[92px] rounded-xl" />)
        ) : (
          <>
            <Kpi label={t('metric.target')} value={fmtCompact(tot.target)} />
            <Kpi label={t('metric.sent')} value={fmtCompact(tot.sent)} sub={t('metric.failedN', { n: fmtNumber(tot.failed) })} />
            <Kpi label={t('metric.deliveryRate')} value={fmtPercent(sendSuccessRate(tot.sent, tot.failed))} />
            <Kpi label={t('metric.openRate')} value={fmtPercent(tot.delivered ? tot.opens / tot.delivered : 0)} />
            <Kpi label={t('metric.conversions')} value={fmtCompact(tot.conversions)} sub={fmtPercent(tot.target ? tot.conversions / tot.target : 0)} />
            <Kpi label={t('metric.spent')} value={fmtCompact(tot.spent)} sub={t('campaign.detail.ofBudget', { v: fmtCompact(c.budget.max ?? c.budget.expected) })} />
          </>
        )}
      </div>

      <NotConvertedCard c={c} />

      <div className="grid gap-6 xl:grid-cols-5">
        <ChartCard
          className="xl:col-span-3"
          title={t('campaign.detail.trend')}
          description={`${t(`metric.${metric}`)} · ${fmtDate(range.from)} – ${fmtDate(range.to)}`}
          loading={r.isLoading}
          actions={
            <div className="flex rounded-lg border p-0.5 text-xs">
              {(['sent', 'opens', 'clicks', 'conversions'] as Metric[]).map((m) => (
                <button key={m} aria-pressed={metric === m} onClick={() => setMetric(m)} className={cn('cursor-pointer rounded-md px-2 py-1 transition', metric === m ? 'bg-accent font-medium text-accent-foreground' : 'text-muted-foreground hover:text-foreground')}>
                  {t(`metric.${m}`)}
                </button>
              ))}
            </div>
          }
          table={r.data && { columns: [t('chart.date'), t(`metric.${metric}`)], rows: r.data.timeseries.map((p) => [p.date, fmtNumber(p[metric])]) }}
        >
          {r.data && <TrendArea data={r.data.timeseries} xKey="date" yKey={metric} valueLabel={t(`metric.${metric}`)} xFormat={(d) => d.slice(8, 10) + '/' + d.slice(5, 7)} />}
        </ChartCard>
        <Card className="xl:col-span-2">
          <CardHeader>
            <div>
              <CardTitle>{t('campaign.detail.funnel')}</CardTitle>
              <CardDescription>{t('campaign.detail.funnelDesc')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent>
            {tot ? (
              <FunnelBars
                steps={[
                  { label: t('metric.target'), value: tot.target },
                  { label: t('metric.sent'), value: tot.sent },
                  { label: t('metric.delivered'), value: tot.delivered },
                  { label: t('metric.opens'), value: tot.opens },
                  { label: t('metric.clicks'), value: tot.clicks },
                  { label: t('metric.conversions'), value: tot.conversions },
                ]}
              />
            ) : (
              <Skeleton className="h-60" />
            )}
          </CardContent>
        </Card>
      </div>

      <div className="grid gap-6 xl:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle>{t('campaign.detail.byChannel')}</CardTitle>
          </CardHeader>
          <CardContent className="overflow-x-auto px-0">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-y bg-muted/50 text-xs text-muted-foreground uppercase">
                  <th className="px-5 py-2 text-left font-medium">{t('campaign.col.channels')}</th>
                  <th className="px-3 py-2 text-right font-medium">{t('metric.sent')}</th>
                  <th className="px-3 py-2 text-left font-medium">{t('metric.deliveryRate')}</th>
                  <th className="px-5 py-2 text-left font-medium">{t('metric.openRate')}</th>
                </tr>
              </thead>
              <tbody>
                {r.data?.channels.map((ch) => {
                  const M = CHANNEL_META[ch.channel]
                  return (
                    <tr key={ch.channel} className="border-b last:border-0">
                      <td className="px-5 py-3">
                        <span className="flex items-center gap-2">
                          <M.icon className="size-4" style={{ color: M.color }} />
                          {t(`channel.${ch.channel}`)}
                        </span>
                      </td>
                      <td className="px-3 py-3 text-right tabular">{fmtNumber(ch.sent)}</td>
                      <td className="px-3 py-3">
                        <RateBar value={sendSuccessRate(ch.sent, ch.failed)} color={M.color} />
                      </td>
                      <td className="px-5 py-3">{ch.channel === 'SMS' ? <span className="text-xs text-muted-foreground">{t('campaign.detail.smsNoOpen')}</span> : <RateBar value={ch.delivered ? ch.opened / ch.delivered : 0} color={M.color} />}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('campaign.detail.byGroup')}</CardTitle>
              <CardDescription>{t('campaign.detail.byGroupDesc')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="overflow-x-auto px-0">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-y bg-muted/50 text-xs text-muted-foreground uppercase">
                  <th className="px-5 py-2 text-left font-medium">{t('campaign.detail.group')}</th>
                  <th className="px-3 py-2 text-right font-medium">{t('metric.target')}</th>
                  <th className="px-3 py-2 text-right font-medium">{t('metric.conversionRate')}</th>
                  <th className="px-5 py-2 text-right font-medium">Uplift</th>
                </tr>
              </thead>
              <tbody>
                {r.data?.groups.map((g) => (
                  <tr key={g.groupName} className="border-b last:border-0">
                    <td className="px-5 py-3">
                      <span className="flex items-center gap-2">
                        {g.groupName}
                        {g.isControl && g.groupName !== t('campaign.wizard.control') && <Badge>{t('campaign.wizard.control')}</Badge>}
                      </span>
                    </td>
                    <td className="px-3 py-3 text-right tabular">{fmtNumber(g.target)}</td>
                    <td className="px-3 py-3 text-right tabular">{fmtPercent(g.conversionRate)}</td>
                    <td className="px-5 py-3 text-right whitespace-nowrap tabular">{g.uplift == null ? '—' : <span className={cn('font-semibold', upliftTone(g.uplift))}>{fmtSigned(g.uplift)} pp</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </CardContent>
        </Card>
      </div>

      {/* USSD Push: báo cáo đọc từ hệ thống USSD, chỉ khi chiến dịch có hành động USSD (tab Báo cáo đã cần REPORT_VIEW) */}
      {hasUssd && <UssdReportSection c={c} />}
    </div>
  )
}

function GroupBlock({ g }: { g: ActionGroup }) {
  const { t } = useTranslation()
  return (
    <div className="rounded-xl border">
      <div className="flex items-center justify-between gap-3 border-b bg-muted/40 px-4 py-2.5">
        <div className="flex items-center gap-2 text-sm font-semibold">
          {g.name}
          {g.isControl && <Badge>{t('campaign.wizard.control')}</Badge>}
        </div>
        <div className="text-xs text-muted-foreground">
          {g.allocationPercent}% · {t(`campaign.wizard.mode.${g.mode}`)}
        </div>
      </div>
      {g.actions.length === 0 ? (
        <p className="px-4 py-3 text-sm text-muted-foreground">{t('campaign.wizard.controlNote')}</p>
      ) : (
        <ol className="divide-y">
          {g.actions.map((a, i) => {
            const Icon = actionIcon(a.type)
            return (
              <li key={a.id} className="flex gap-3 px-4 py-3">
                <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-accent text-brand-600">
                  <Icon className="size-4" />
                </span>
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2 text-sm font-medium">
                    {i + 1}. {t(`actionType.${a.type}`)}
                    {a.senderId && <Badge variant="outline">{a.senderId}</Badge>}
                    {a.delayMinutes > 0 && <span className="text-xs font-normal text-muted-foreground">{t('campaign.wizard.waitAfter')} {delayText(a.delayMinutes, t)}</span>}
                  </div>
                  {a.content && <p className="mt-1 rounded-lg bg-muted/60 px-3 py-2 text-[13px] whitespace-pre-wrap text-foreground/85">{a.content}</p>}
                  <UssdActionScript a={a} className="mt-1" />
                  {a.amount != null && (
                    <p className="mt-1 text-[13px] text-muted-foreground">
                      {t('campaign.wizard.amount')}: {fmtNumber(a.amount)}
                      {a.validityDays != null && ` · ${t('campaign.detail.validity', { n: a.validityDays })}`}
                    </p>
                  )}
                  {!!a.sendConditions?.length && (
                    <div className="mt-1.5 rounded-lg border border-dashed px-3 py-1.5">
                      <div className="text-[11px] font-medium tracking-wide text-muted-foreground uppercase">{t('campaign.wizard.sendCondition')}</div>
                      <ConditionSummary conditions={a.sendConditions} />
                    </div>
                  )}
                </div>
              </li>
            )
          })}
        </ol>
      )}
    </div>
  )
}

function ConfigSection({ c }: { c: CampaignDetail }) {
  // Không có quyền xem tệp khách hàng (SEGMENT_VIEW) thì chỉ hiện tên tệp, không có link
  const canSegment = useCan()('SEGMENT_VIEW')
  const { t } = useTranslation()
  // lịch lặp cũ (một chu kỳ) hiện như một khung thời gian
  const schedule = loadSchedule(c.schedule)
  const rows: [React.ElementType, string, React.ReactNode][] = [
    // QA DEV-006: template sự kiện lưu riêng, mô tả hiển thị cho mọi loại chiến dịch
    ...(c.type === 'EVENT' ? [[Zap, t('campaign.wizard.eventTemplate'), c.eventTemplate ? t(`campaign.event.${c.eventTemplate}`, { defaultValue: c.eventTemplate }) : '—'] as [React.ElementType, string, React.ReactNode]] : []),
    ...(c.description ? [[FileText, t('campaign.wizard.description'), <span className="whitespace-pre-wrap">{c.description}</span>] as [React.ElementType, string, React.ReactNode]] : []),
    // Bản Chạy lại cho thuê bao gửi lỗi (BR-08.8): link về chiến dịch gốc
    ...(c.rerunOf
      ? [
          [
            RotateCcw,
            t('campaign.rerunOf'),
            <Link className="text-link hover:underline" to={`/campaigns/${c.rerunOf.id}`}>
              {c.rerunOf.name} ({c.rerunOf.code})
            </Link>,
          ] as [React.ElementType, string, React.ReactNode],
        ]
      : []),
    [
      Users2,
      t('campaign.wizard.steps.audience'),
      // Chiến dịch kế thừa: tệp chốt lúc chạy từ kết quả của nguồn
      c.parentCampaign ? (
        <span className="inline-flex flex-wrap items-center gap-2">
          {t('chain.wizard.inheritFrom', { name: c.parentCampaign.name })}
          <InheritTag type={c.inheritType} />
          <span className="text-muted-foreground">· {t('chain.lockedAtRun')}</span>
        </span>
      ) : c.segmentId ? (
        canSegment ? (
          <Link className="text-link hover:underline" to={`/segments/${c.segmentId}`}>
            {c.segmentName}
          </Link>
        ) : (
          c.segmentName
        )
      ) : (
        '—'
      ),
    ],
    [Ban, t('campaign.exclude.title'), <ExcludedCampaigns refs={c.excludeCampaigns ?? []} />],
    [
      CalendarClock,
      t('campaign.wizard.steps.schedule'),
      <>
        {`${t(`campaign.wizard.schedule.${c.schedule.type}`)} · ${isRelative(c.schedule) ? describeRelative(c.schedule, t) : fmtDateTime(c.schedule.startAt)}${c.schedule.endAt ? ' → ' + fmtDateTime(c.schedule.endAt) : ''}${c.schedule.silentHours?.enabled ? ` · ${t('campaign.wizard.silent')} ${c.schedule.silentHours.from}–${c.schedule.silentHours.to}` : ''}`}
        {c.schedule.type === 'RECURRING' && (
          <ul className="mt-1 grid gap-0.5 text-[13px] text-muted-foreground">
            {(schedule.frames ?? []).map((f, i) => (
              <li key={i}>
                {t('campaign.wizard.frame', { n: i + 1 })}: {describeFrame(f, !!schedule.advanced, t)}
              </li>
            ))}
          </ul>
        )}
      </>,
    ],
    [
      Goal,
      t('campaign.wizard.steps.goal'),
      <>
        <span data-testid="goal-category">{goalCategoryLabel(c.goalCategory, t) ?? t('campaign.goalCategory.none')}</span>
        <div className="text-[13px] font-normal text-muted-foreground">
          {`${t(`campaign.wizard.goal.${c.goal.mode}`)} · ${t('campaign.wizard.window', { n: c.goal.attributionWindowDays })}`}
        </div>
      </>,
    ],
    [Wallet, t('campaign.wizard.budget'), `${fmtKip(c.budget.expected)}${c.budget.max ? ` (${t('campaign.wizard.maxBudget')}: ${fmtKip(c.budget.max)})` : ''}`],
  ]
  return (
    <div className="grid gap-6 xl:grid-cols-[1fr_380px]">
      <Card>
        <CardHeader>
          <CardTitle>{t('campaign.wizard.steps.actions')}</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4">
          {c.actionGroups.map((g) => (
            <GroupBlock key={g.id} g={g} />
          ))}
        </CardContent>
      </Card>
      <Card className="h-fit">
        <CardHeader>
          <CardTitle>{t('campaign.detail.summary')}</CardTitle>
        </CardHeader>
        <CardContent className="grid gap-4">
          {rows.map(([Icon, label, val]) => (
            <div key={label} className="flex gap-3">
              <Icon className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
              <div className="min-w-0">
                <div className="text-xs text-muted-foreground">{label}</div>
                <div className="mt-0.5 text-sm">{val}</div>
              </div>
            </div>
          ))}
          {c.goal.description && <p className="rounded-lg bg-muted/60 px-3 py-2 text-[13px] text-foreground/80">{c.goal.description}</p>}
          {c.goal.mode === 'AUTO_OCS' &&
            (c.goal.conditions?.length ? (
              <div className="rounded-lg border px-3 py-2">
                <div className="text-xs text-muted-foreground">{t('campaign.wizard.goalConditions')}</div>
                <ConditionSummary conditions={c.goal.conditions} className="mt-0.5" />
              </div>
            ) : (
              <p className="rounded-lg border border-warning/25 bg-warning-soft/70 px-3 py-2 text-xs">{t('campaign.wizard.goalNoCondition')}</p>
            ))}
        </CardContent>
      </Card>
    </div>
  )
}

function HistorySection({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  return (
    <Card>
      <CardHeader>
        <CardTitle>{t('campaign.detail.historyTitle')}</CardTitle>
      </CardHeader>
      <CardContent>
        <ol className="relative ml-2 border-l pl-6">
          {[...c.history].reverse().map((h, i) => (
            <li key={i} className="relative pb-6 last:pb-0">
              <span className={cn('absolute top-1 -left-[31px] size-3 rounded-full ring-4 ring-card', h.action === 'REJECT' ? 'bg-danger' : h.action === 'APPROVE' ? 'bg-success' : 'bg-brand-500')} />
              <div className="text-sm font-medium">{t(`campaign.history.${h.action}`, { defaultValue: h.action })}</div>
              <div className="text-xs text-muted-foreground">
                {h.actor} · {fmtDateTime(h.at)}
              </div>
              {h.note && <p className="mt-1.5 rounded-lg bg-muted/60 px-3 py-2 text-[13px]">{h.note}</p>}
            </li>
          ))}
        </ol>
      </CardContent>
    </Card>
  )
}

// Tab "Thông tin chiến dịch": hiệu quả theo hành động (cần REPORT_VIEW), cấu hình, rồi lịch sử thao tác
function InfoTab({ c }: { c: CampaignDetail }) {
  const canReport = useCan()('REPORT_VIEW')
  return (
    <div className="grid gap-6">
      {canReport && <ActionStatsTable c={c} />}
      <ConfigSection c={c} />
      <HistorySection c={c} />
    </div>
  )
}

export default function CampaignDetailPage() {
  const { t } = useTranslation()
  const { id } = useParams()
  const cid = Number(id)
  const { data: c, isLoading, isError } = useCampaign(Number.isFinite(cid) ? cid : null)
  // QA DEV-104: báo cáo cần REPORT_VIEW (BE trả 403) — không có quyền thì ẩn tab, mở thẳng tab Thông tin chiến dịch
  const canReport = useCan()('REPORT_VIEW')

  if (isLoading) return <Skeleton className="h-96 w-full rounded-xl" />
  if (isError || !c) return <EmptyState icon={<Megaphone />} title={t('status.notFoundTitle')} />

  return (
    <>
      <PageHeader
        crumbs={[{ label: t('nav.campaigns'), to: '/campaigns' }, { label: c.code }]}
        icon={c.mode === 'TEST' ? <FlaskConical /> : <Rocket />}
        title={c.name}
        description={
          <span className="flex flex-wrap items-center gap-2">
            <CampaignStatusBadge status={c.status} />
            <Badge variant={c.mode === 'TEST' ? 'info' : 'brand'}>{t(`campaign.mode.${c.mode}`)}</Badge>
            <span className="text-muted-foreground">
              {fmtDate(c.startAt)} → {fmtDate(c.endAt)} · {t('campaign.by', { who: c.createdBy })}
            </span>
          </span>
        }
        // Mọi thao tác vòng đời nằm trong menu ⋯ (SRS UniCampaign dòng 523, 572; yêu cầu bổ sung 18/12/2026, mục 12)
        actions={<CampaignMenu c={c} placement="header" />}
      />
      {c.status === 'REJECTED' && c.rejectReason && (
        <div className="mb-6 flex gap-3 rounded-xl border border-danger/25 bg-danger-soft px-4 py-3 text-sm">
          <AlertOctagon className="mt-0.5 size-4 shrink-0 text-danger" />
          <div>
            <div className="font-semibold text-danger">{t('campaign.detail.rejected')}</div>
            <div className="mt-0.5 text-foreground/85">{c.rejectReason}</div>
          </div>
        </div>
      )}
      {/* Duyệt / từ chối ngay trên trang chi tiết (người có CAMPAIGN_APPROVE) */}
      {c.status === 'PENDING_APPROVAL' && <PendingApprovalBar c={c} />}
      {/* Nhóm chiến dịch & chuỗi kế thừa (V23): vai trò trong chuỗi, nguồn / gốc */}
      <ChainCard c={c} />
      {/* Yêu cầu 21/12/2026, mục 6: số khách hàng dự kiến của lần gửi tiếp theo */}
      <NextSendCard c={c} />
      <Tabs defaultValue={canReport ? 'report' : 'info'}>
        <TabsList variant="underline" className="mb-6">
          {canReport && (
            <TabsTrigger value="report">
              <Megaphone />
              {t('campaign.detail.tabReport')}
            </TabsTrigger>
          )}
          <TabsTrigger value="info">
            <ClipboardList />
            {t('campaign.detail.tabInfo')}
          </TabsTrigger>
        </TabsList>
        {canReport && (
          <TabsContent value="report">
            <ReportTab c={c} />
          </TabsContent>
        )}
        <TabsContent value="info">
          <InfoTab c={c} />
        </TabsContent>
      </Tabs>
    </>
  )
}
