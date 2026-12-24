import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Banknote, CircleDollarSign, Smartphone, TrendingUp, Trophy, UserRoundCheck } from 'lucide-react'
import type { CampaignEffect, GroupEffect } from '@/api/types'
import { useDashboardEffectiveness, type DateRange } from '@/features/campaign/api'
import { RateBar } from '@/components/charts/charts'
import { EmptyState } from '@/components/common/EmptyState'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton, Tabs, TabsList, TabsTrigger } from '@/components/ui/misc'
import { fmtKip, fmtNumber, fmtPercent, sendSuccessRate } from '@/lib/format'

/**
 * Khối bổ sung của Dashboard workspace (SRS UC-04 trường 12–15, BR-04.5; yêu cầu bổ sung mục 10). Chi phí, số gửi, Top
 * chiến dịch và hiệu quả theo nhóm / mục tiêu dùng số thật (tin gửi, Đã chi từ V34). Doanh thu / ARPU, kích hoạt lại, nâng
 * gói, người dùng app chưa có nguồn dữ liệu nên hiện "Chưa có dữ liệu" (không dựng số giả).
 */
export function EffectSection({ range }: { range: DateRange }) {
  const { t } = useTranslation()
  const q = useDashboardEffectiveness(range)
  const [top, setTop] = React.useState<'best' | 'worst'>('best')
  const [by, setBy] = React.useState<'group' | 'goal'>('group')
  const e = q.data
  const rate = e ? (e.sent + e.failed > 0 ? sendSuccessRate(e.sent, e.failed) : null) : null
  const perMessage = e && e.sent > 0 ? e.spent / e.sent : null

  return (
    <>
      <div className="grid gap-6 xl:grid-cols-3">
        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('dashboard.effect.costTitle')}</CardTitle>
              <CardDescription>{t('dashboard.effect.costDesc')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="pt-4">
            {!e ? (
              <Skeleton className="h-48 w-full" />
            ) : (
              <dl className="grid grid-cols-2 gap-3">
                <Tile icon={<Banknote />} label={t('dashboard.effect.spent')} value={fmtKip(e.spent)} />
                <Tile icon={<TrendingUp />} label={t('dashboard.effect.sent')} value={fmtNumber(e.sent)} />
                <Tile icon={<UserRoundCheck />} label={t('dashboard.effect.successRate')} value={fmtPercent(rate)} />
                <Tile icon={<CircleDollarSign />} label={t('dashboard.effect.perMessage')} value={perMessage == null ? '—' : fmtKip(Math.round(perMessage))} />
                <div className="col-span-2 rounded-lg border border-dashed px-3 py-2 text-xs text-muted-foreground">{t('dashboard.effect.noRoi')}</div>
              </dl>
            )}
          </CardContent>
        </Card>

        <Card className="xl:col-span-2">
          <CardHeader>
            <div>
              <CardTitle className="flex items-center gap-2">
                <Trophy className="size-4 text-brand-600" />
                {t('dashboard.effect.topTitle')}
              </CardTitle>
              <CardDescription>{t('dashboard.effect.topDesc')}</CardDescription>
            </div>
            <Tabs value={top} onValueChange={(v) => setTop(v as 'best' | 'worst')}>
              <TabsList>
                <TabsTrigger value="best">{t('dashboard.effect.best')}</TabsTrigger>
                <TabsTrigger value="worst">{t('dashboard.effect.worst')}</TabsTrigger>
              </TabsList>
            </Tabs>
          </CardHeader>
          <CardContent className="px-0 pb-2">
            {!e ? <Skeleton className="mx-5 h-48" /> : <TopTable rows={top === 'best' ? e.best : e.worst} />}
          </CardContent>
        </Card>
      </div>

      <div className="grid gap-6 xl:grid-cols-3">
        <Card className="xl:col-span-2">
          <CardHeader>
            <div>
              <CardTitle>{t('dashboard.effect.byTitle')}</CardTitle>
              <CardDescription>{t('dashboard.effect.byDesc')}</CardDescription>
            </div>
            <Tabs value={by} onValueChange={(v) => setBy(v as 'group' | 'goal')}>
              <TabsList>
                <TabsTrigger value="group">{t('dashboard.effect.byGroup')}</TabsTrigger>
                <TabsTrigger value="goal">{t('dashboard.effect.byGoal')}</TabsTrigger>
              </TabsList>
            </Tabs>
          </CardHeader>
          <CardContent className="px-0 pb-2">
            {!e ? <Skeleton className="mx-5 h-40" /> : <GroupTable rows={by === 'group' ? e.byGroup : e.byGoal} none={by === 'group' ? t('dashboard.effect.noGroup') : t('dashboard.effect.noGoal')} />}
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('dashboard.effect.bizTitle')}</CardTitle>
              <CardDescription>{t('dashboard.effect.bizDesc')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="pt-2">
            <ul className="divide-y">
              {(
                [
                  [<CircleDollarSign key="r" />, 'revenue'],
                  [<UserRoundCheck key="a" />, 'reactivated'],
                  [<TrendingUp key="u" />, 'upgraded'],
                  [<Smartphone key="p" />, 'appUsers'],
                ] as const
              ).map(([icon, k]) => (
                <li key={k} className="flex items-start gap-3 py-3">
                  <span className="mt-0.5 grid size-7 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground [&_svg]:size-4">{icon}</span>
                  <div className="min-w-0 flex-1">
                    <div className="flex items-baseline justify-between gap-2">
                      <span className="text-sm font-medium">{t(`dashboard.effect.biz.${k}`)}</span>
                      <span className="shrink-0 text-xs text-muted-foreground">{t('dashboard.effect.noData')}</span>
                    </div>
                    <p className="text-xs text-muted-foreground">{t(`dashboard.effect.bizWhy.${k}`)}</p>
                  </div>
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      </div>
    </>
  )
}

function Tile({ icon, label, value }: { icon: React.ReactNode; label: string; value: string }) {
  return (
    <div className="rounded-lg border bg-muted/30 px-3 py-2.5">
      <dt className="flex items-center gap-1.5 text-xs text-muted-foreground [&_svg]:size-3.5">
        {icon}
        {label}
      </dt>
      <dd className="mt-1 truncate text-lg font-semibold tabular" title={value}>
        {value}
      </dd>
    </div>
  )
}

function TopTable({ rows }: { rows: CampaignEffect[] }) {
  const { t } = useTranslation()
  if (!rows.length) return <EmptyState icon={<Trophy />} title={t('dashboard.effect.topEmpty')} className="py-10" />
  return (
    <table className="w-full table-fixed text-sm">
      <thead className="text-xs text-muted-foreground">
        <tr className="border-b">
          <th className="w-10 px-5 py-2 text-left font-medium">#</th>
          <th className="px-2 py-2 text-left font-medium">{t('dashboard.effect.col.campaign')}</th>
          <th className="w-24 px-2 py-2 text-right font-medium">{t('dashboard.effect.col.sent')}</th>
          <th className="w-40 px-2 py-2 text-left font-medium">{t('dashboard.effect.col.successRate')}</th>
          <th className="w-32 px-5 py-2 text-right font-medium">{t('dashboard.effect.col.spent')}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((r, i) => (
          <tr key={r.id} className="border-b last:border-0">
            <td className="px-5 py-2.5 text-muted-foreground tabular">{i + 1}</td>
            <td className="min-w-0 px-2 py-2.5">
              <Link to={`/campaigns/${r.id}`} className="block truncate font-medium hover:underline" title={r.name}>
                {r.name}
              </Link>
              <span className="block truncate text-xs text-muted-foreground">
                {r.code}
                {r.group ? ` · ${r.group}` : ''}
              </span>
            </td>
            <td className="px-2 py-2.5 text-right tabular">{fmtNumber(r.sent)}</td>
            <td className="px-2 py-2.5">
              <RateBar value={r.successRate ?? 0} />
            </td>
            <td className="px-5 py-2.5 text-right tabular">{fmtKip(r.spent)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function GroupTable({ rows, none }: { rows: GroupEffect[]; none: string }) {
  const { t } = useTranslation()
  if (!rows.length) return <EmptyState icon={<TrendingUp />} title={t('dashboard.effect.byEmpty')} className="py-10" />
  return (
    <table className="w-full table-fixed text-sm">
      <thead className="text-xs text-muted-foreground">
        <tr className="border-b">
          <th className="px-5 py-2 text-left font-medium">{t('dashboard.effect.col.label')}</th>
          <th className="w-24 px-2 py-2 text-right font-medium">{t('dashboard.effect.col.campaigns')}</th>
          <th className="w-24 px-2 py-2 text-right font-medium">{t('dashboard.effect.col.sent')}</th>
          <th className="w-40 px-2 py-2 text-left font-medium">{t('dashboard.effect.col.successRate')}</th>
          <th className="w-32 px-2 py-2 text-right font-medium">{t('dashboard.effect.col.spent')}</th>
          <th className="w-28 px-5 py-2 text-right font-medium whitespace-nowrap">{t('dashboard.effect.col.conversions')}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((r) => (
          <tr key={r.label ?? '__none__'} className="border-b last:border-0">
            <td className={`truncate px-5 py-2.5 ${r.label ? 'font-medium' : 'text-muted-foreground italic'}`} title={r.label ?? none}>
              {r.label ?? none}
            </td>
            <td className="px-2 py-2.5 text-right tabular">{fmtNumber(r.campaigns)}</td>
            <td className="px-2 py-2.5 text-right tabular">{fmtNumber(r.sent)}</td>
            <td className="px-2 py-2.5">
              <RateBar value={sendSuccessRate(r.sent, r.failed)} />
            </td>
            <td className="px-2 py-2.5 text-right tabular">{fmtKip(r.spent)}</td>
            <td className="px-5 py-2.5 text-right text-muted-foreground" title={t('dashboard.effect.noConversion')}>
              —
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
