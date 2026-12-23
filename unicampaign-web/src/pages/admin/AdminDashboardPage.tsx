import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Building2, ChartColumn, Download, Megaphone, Rocket, Trophy, Users } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { Metric, TopWorkspace } from '@/api/types'
import { exportTopWorkspaces, useAdminDashboardSummary, useTopWorkspaces } from '@/features/admin/api'
import { PageHeader } from '@/components/common/PageHeader'
import { StatCard } from '@/components/common/StatCard'
import { DataTable, type Column } from '@/components/common/DataTable'
import { EmptyState } from '@/components/common/EmptyState'
import { ActiveBadge } from '@/components/common/status'
import { Button } from '@/components/ui/button'
import { Card, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { fmtNumber } from '@/lib/format'
import { notifyFail } from '@/lib/notify'

const PERIOD_DAYS = 7
const TOP_LIMIT = 10

/**
 * Tổng quan hệ thống cho Super Admin (SRS 3.1.1–3.1.4, 3.1.6, 3.1.7 — QA DEV-022, quyết định PO 28/11/2026).
 * "Công ty" của SRS = Workspace. Lỗi tải → báo lỗi trên từng khối, không hiện số sai (SRS TH1).
 */
export default function AdminDashboardPage() {
  const { t } = useTranslation()
  const summary = useAdminDashboardSummary(PERIOD_DAYS)
  const top = useTopWorkspaces(TOP_LIMIT)
  const [exporting, setExporting] = React.useState(false)
  const s = summary.data
  const failed = summary.isError ? <span className="text-danger">{t('adminDash.loadError')}</span> : undefined

  const tile = (label: string, metric: Metric | undefined, icon: React.ReactNode) =>
    summary.isError ? (
      <StatCard label={label} value="—" hint={failed} icon={icon} />
    ) : (
      <StatCard label={label} metric={metric} loading={summary.isLoading} icon={icon} />
    )

  const columns: Column<TopWorkspace>[] = [
    { key: 'rank', header: t('adminDash.rank'), width: '72px', cell: (w) => <span className="font-semibold tabular">{w.rank}</span> },
    { key: 'code', header: t('adminDash.code'), width: '128px', cell: (w) => <div className="truncate font-mono text-[13px]" title={w.code}>{w.code}</div> },
    { key: 'name', header: t('adminDash.name'), cell: (w) => <div className="truncate font-medium" title={w.name}>{w.name}</div> },
    { key: 'status', header: t('common.status'), width: '128px', cell: (w) => <ActiveBadge status={w.status} /> },
    { key: 'count', header: t('adminDash.campaignCount'), align: 'right', width: '128px', headerClassName: 'whitespace-normal', cell: (w) => <span className="font-semibold tabular">{fmtNumber(w.campaignCount)}</span> },
  ]

  return (
    <div className="grid gap-6">
      <PageHeader icon={<ChartColumn />} title={t('nav.systemDashboard')} description={t('adminDash.desc', { n: PERIOD_DAYS })} className="mb-0" />

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {tile(t('adminDash.activeWorkspaces'), s?.activeWorkspaces, <Building2 />)}
        {tile(t('adminDash.runningCampaigns'), s?.runningCampaigns, <Rocket />)}
        {tile(t('adminDash.totalCampaigns'), s?.totalCampaigns, <Megaphone />)}
        {tile(t('adminDash.totalUsers'), s?.totalUsers, <Users />)}
      </div>

      <Card className="overflow-hidden">
        <CardHeader className="border-b px-5 py-4">
          <div>
            <CardTitle className="flex items-center gap-2">
              <Trophy className="size-4 text-brand-600" />
              {t('adminDash.topTitle')}
            </CardTitle>
            <CardDescription>{t('adminDash.topDesc')}</CardDescription>
          </div>
          <Button
            variant="outline"
            size="sm"
            loading={exporting}
            disabled={top.isError}
            onClick={async () => {
              setExporting(true)
              try {
                await exportTopWorkspaces(TOP_LIMIT)
              } catch (e) {
                notifyFail(t('notify.action.export'), e)
              } finally {
                setExporting(false)
              }
            }}
          >
            <Download />
            {t('common.exportExcel')}
          </Button>
        </CardHeader>
        <DataTable
          fixed
          minWidth="560px"
          numbered={false}
          className="rounded-none border-0 shadow-none"
          columns={columns}
          rows={top.data}
          rowKey={(w) => w.id}
          loading={top.isLoading}
          error={top.isError ? `${t('adminDash.loadError')}: ${errorMessage(top.error)}` : undefined}
          empty={<EmptyState icon={<Trophy />} title={t('adminDash.emptyTop')} className="py-10" />}
        />
      </Card>
    </div>
  )
}
