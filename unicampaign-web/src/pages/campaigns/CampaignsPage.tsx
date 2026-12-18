import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { ChevronDown, FlaskConical, FolderKanban, Megaphone, Plus, Rocket } from 'lucide-react'
import type { CampaignStatus, CampaignSummary } from '@/api/types'
import { useCampaignGroups, useCampaigns } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { CampaignStatusBadge, CampaignTile, ChannelChips } from '@/components/common/status'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Select } from '@/components/ui/select'
import { Skeleton, Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/misc'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { fmtCompact, fmtDate, fmtNumber, fmtPercent, fmtTime } from '@/lib/format'
import { CampaignMenu } from './campaignActions'
import { NewGroupButton } from './wizard/NewGroupButton'

const STATUSES: CampaignStatus[] = ['DRAFT', 'PENDING_APPROVAL', 'SCHEDULED', 'RUNNING', 'PAUSED', 'COMPLETED', 'REJECTED', 'CANCELLED']

export function CreateCampaignButton() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button>
          <Plus />
          {t('campaign.create')}
          <ChevronDown className="opacity-80" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-72">
        <DropdownMenuItem onSelect={() => navigate('/campaigns/new?mode=OFFICIAL')} className="items-start py-2.5">
          <Rocket className="mt-0.5 text-brand-600!" />
          <span>
            <span className="block font-medium">{t('campaign.mode.OFFICIAL')}</span>
            <span className="block text-xs text-muted-foreground">{t('campaign.mode.OFFICIAL_desc')}</span>
          </span>
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={() => navigate('/campaigns/new?mode=TEST')} className="items-start py-2.5">
          <FlaskConical className="mt-0.5 text-info!" />
          <span>
            <span className="block font-medium">{t('campaign.mode.TEST')}</span>
            <span className="block text-xs text-muted-foreground">{t('campaign.mode.TEST_desc')}</span>
          </span>
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

export default function CampaignsPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const can = useCan()
  const [sp, setSp] = useSearchParams()
  const [page, setPage] = React.useState(0)
  const [size, setSize] = React.useState(10)
  const query = sp.get('q') ?? ''
  const status = sp.get('status') ?? ''
  const groupId = sp.get('group') ?? ''
  const tab = sp.get('tab') ?? 'campaigns'

  const setParam = (k: string, v: string) => {
    const next = new URLSearchParams(sp)
    if (v) next.set(k, v)
    else next.delete(k)
    setSp(next, { replace: true })
    setPage(0)
  }

  const list = useCampaigns({ page, size, query, status, groupId: groupId ? Number(groupId) : '' })
  const groups = useCampaignGroups()

  // Không cuộn ngang ở mọi mức zoom: bảng table-fixed, cột tên lấy phần còn lại (cắt "…"), cột khác rộng cố định (STT 56px của DataTable).
  // Khung bảng (@container) hẹp dần thì ẩn lần lượt Ngày tạo → Người tạo → Kênh → Tệp KH → Hiệu quả → Từ/Đến ngày →
  // Trạng thái (khi đó trạng thái hiện dưới tên). Ngưỡng = tổng độ rộng các cột cố định còn hiện + 222px tối thiểu cho cột tên.
  // Đủ mọi cột cần 1358px, vừa khung bảng lớn nhất 1374px (main max-w-[1440px]) — vì vậy Ngày tạo xếp ngày / giờ hai dòng.
  const SHOW = {
    createdAt: 'hidden @min-[1358px]:table-cell',
    createdBy: 'hidden @min-[1246px]:table-cell',
    channels: 'hidden @min-[1118px]:table-cell',
    segment: 'hidden @min-[998px]:table-cell',
    perf: 'hidden @min-[838px]:table-cell',
    dates: 'hidden @min-[710px]:table-cell',
    status: 'hidden @min-[486px]:table-cell',
  }
  const columns: Column<CampaignSummary>[] = [
    {
      key: 'name',
      header: t('campaign.col.name'),
      cell: (c) => (
        <div className="flex min-w-0 items-center gap-3">
          <CampaignTile c={c} />
          <div className="min-w-0 flex-1">
            <div className="truncate font-medium" title={c.name}>
              {c.name}
            </div>
            <div className="mt-0.5 flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1 text-xs text-muted-foreground @min-[486px]:flex-nowrap">
              <span className="shrink-0 font-mono">{c.code}</span>
              <CampaignStatusBadge status={c.status} className="shrink-0 @min-[486px]:hidden" />
              {c.groupName && (
                <span className="inline-flex min-w-0 items-center gap-1" title={c.groupName}>
                  <FolderKanban className="size-3 shrink-0" />
                  <span className="truncate">{c.groupName}</span>
                </span>
              )}
              {c.mode === 'TEST' && c.type === 'EVENT' && (
                <Badge variant="info" className="shrink-0">
                  {t('campaign.mode.TEST')}
                </Badge>
              )}
            </div>
          </div>
        </div>
      ),
    },
    {
      key: 'segment',
      header: t('campaign.col.segment'),
      width: '160px',
      headerClassName: SHOW.segment,
      className: SHOW.segment,
      cell: (c) => (
        <div className="min-w-0">
          <div className="truncate text-[13px]" title={c.segmentName ?? undefined}>
            {c.segmentName ?? '—'}
          </div>
          <div className="truncate text-xs text-muted-foreground tabular">{t('campaign.customers', { n: fmtNumber(c.targetCount) })}</div>
        </div>
      ),
    },
    {
      key: 'channels',
      header: t('campaign.col.channels'),
      width: '120px',
      headerClassName: SHOW.channels,
      className: SHOW.channels,
      cell: (c) => <ChannelChips channels={c.channels} className="flex-col items-start" />,
    },
    {
      key: 'status',
      header: t('common.status'),
      width: '144px',
      headerClassName: SHOW.status,
      className: SHOW.status,
      // nhãn dài (vd. "Pending approval") xuống dòng trong ô thay vì tràn sang cột bên cạnh
      cell: (c) => <CampaignStatusBadge status={c.status} className="max-w-full whitespace-normal" />,
    },
    {
      key: 'from',
      header: t('campaign.col.from'),
      width: '112px',
      headerClassName: SHOW.dates,
      className: SHOW.dates,
      cell: (c) => <span className="text-[13px] whitespace-nowrap tabular text-foreground/80">{fmtDate(c.startAt)}</span>,
    },
    {
      key: 'to',
      header: t('campaign.col.to'),
      width: '112px',
      headerClassName: SHOW.dates,
      className: SHOW.dates,
      cell: (c) => <span className="text-[13px] whitespace-nowrap tabular text-foreground/80">{fmtDate(c.endAt)}</span>,
    },
    {
      key: 'createdBy',
      header: t('campaign.col.createdBy'),
      width: '128px',
      headerClassName: SHOW.createdBy,
      className: SHOW.createdBy,
      cell: (c) => (
        <div className="truncate text-[13px]" title={c.createdBy}>
          {c.createdBy}
        </div>
      ),
    },
    {
      // SRS 3.2.7.1.5 (QA DEV-020); ẩn khi khung bảng hẹp để không cuộn ngang
      key: 'createdAt',
      header: t('campaign.col.createdAt'),
      width: '112px',
      headerClassName: SHOW.createdAt,
      className: SHOW.createdAt,
      cell: (c) => (
        <div className="text-[13px] whitespace-nowrap tabular text-foreground/80">
          {fmtDate(c.createdAt)}
          <div className="text-xs text-muted-foreground">{fmtTime(c.createdAt)}</div>
        </div>
      ),
    },
    {
      key: 'perf',
      header: t('campaign.col.performance'),
      align: 'right',
      width: '128px',
      headerClassName: SHOW.perf,
      className: SHOW.perf,
      cell: (c) =>
        ['RUNNING', 'PAUSED', 'COMPLETED'].includes(c.status) ? (
          <div className="text-right">
            <div className="font-semibold tabular">{fmtPercent(c.conversionRate)}</div>
            <div className="text-xs whitespace-nowrap text-muted-foreground tabular">{t('campaign.sentShort', { v: fmtPercent(c.sentRate, 0) })}</div>
          </div>
        ) : (
          <span className="text-xs whitespace-nowrap text-muted-foreground">{t('campaign.estCost', { v: fmtCompact(c.expectedCost) })}</span>
        ),
    },
    { key: 'menu', header: '', width: '64px', cell: (c) => <CampaignMenu c={c} /> },
  ]

  return (
    <>
      <PageHeader
        icon={<Megaphone />}
        title={t('nav.campaigns')}
        description={t('campaign.listDesc')}
        actions={can('CAMPAIGN_CREATE') && <CreateCampaignButton />}
      />
      <Tabs value={tab} onValueChange={(v) => setParam('tab', v === 'campaigns' ? '' : v)}>
        <TabsList className="mb-4">
          <TabsTrigger value="campaigns">
            <Megaphone />
            {t('campaign.tabCampaigns')}
          </TabsTrigger>
          <TabsTrigger value="groups">
            <FolderKanban />
            {t('campaign.tabGroups')}
          </TabsTrigger>
        </TabsList>

        <TabsContent value="campaigns">
          <DataTable
            className="@container"
            fixed
            toolbar={
              <>
                <SearchInput value={query} onChange={(v) => setParam('q', v)} placeholder={t('campaign.searchPh')} />
                <div className="ml-auto flex flex-wrap gap-2">
                  <Select
                    className="w-48"
                    value={groupId}
                    onValueChange={(v) => setParam('group', v)}
                    allLabel={t('campaign.allGroups')}
                    options={(groups.data ?? []).map((g) => ({ value: String(g.id), label: g.name }))}
                  />
                  <Select
                    className="w-44"
                    value={status}
                    onValueChange={(v) => setParam('status', v)}
                    allLabel={t('common.allStatus')}
                    options={STATUSES.map((s) => ({ value: s, label: t(`campaignStatus.${s}`) }))}
                  />
                </div>
              </>
            }
            columns={columns}
            rows={list.data?.items}
            rowKey={(c) => c.id}
            loading={list.isLoading}
            meta={list.data?.meta}
            onPageChange={setPage}
            onPageSizeChange={(s) => {
              setSize(s)
              setPage(0)
            }}
            onRowClick={(c) => navigate(`/campaigns/${c.id}`)}
            empty={
              <EmptyState
                icon={<Megaphone />}
                title={query || status || groupId ? t('common.noResult') : t('campaign.emptyTitle')}
                description={query || status || groupId ? t('common.noResultDesc') : t('campaign.emptyDesc')}
                action={!query && !status && !groupId && can('CAMPAIGN_CREATE') ? <CreateCampaignButton /> : undefined}
              />
            }
          />
        </TabsContent>

        <TabsContent value="groups">
          {/* Tạo nhóm ngay tại tab (quyền CAMPAIGN_CREATE như BE): hàng công cụ phía trên lưới, màn trống cũng có nút */}
          {!!groups.data?.length && (
            <div className="mb-4 flex flex-wrap items-center gap-3">
              <p className="text-sm text-muted-foreground">{t('campaign.groupCount', { n: fmtNumber(groups.data.length) })}</p>
              {can('CAMPAIGN_CREATE') && <NewGroupButton label={t('campaign.createGroup')} className="ml-auto" />}
            </div>
          )}
          {groups.isLoading ? (
            <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
              {[0, 1, 2].map((i) => (
                <Skeleton key={i} className="h-36 rounded-xl" />
              ))}
            </div>
          ) : !groups.data?.length ? (
            <EmptyState
              icon={<FolderKanban />}
              title={t('campaign.groupEmptyTitle')}
              description={t('campaign.groupEmptyDesc')}
              action={can('CAMPAIGN_CREATE') ? <NewGroupButton label={t('campaign.createGroup')} /> : undefined}
              className="rounded-xl border bg-card"
            />
          ) : (
            <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
              {groups.data.map((g) => (
                <button
                  key={g.id}
                  onClick={() => {
                    const next = new URLSearchParams()
                    next.set('group', String(g.id))
                    setSp(next)
                  }}
                  className="group cursor-pointer rounded-xl border bg-card p-5 text-left shadow-card transition hover:-translate-y-0.5 hover:border-brand-300"
                >
                  <div className="flex items-center gap-3">
                    <span className="grid size-10 place-items-center rounded-xl bg-accent text-brand-600">
                      <FolderKanban className="size-5" />
                    </span>
                    <div className="min-w-0">
                      <div className="truncate font-semibold">{g.name}</div>
                      <div className="text-xs text-muted-foreground">
                        {t('common.createdAt')} {fmtDate(g.createdAt)}
                      </div>
                    </div>
                  </div>
                  <div className="mt-5 grid grid-cols-2 gap-3 border-t pt-4">
                    <div>
                      <div className="text-xl font-semibold tabular">{g.campaignCount}</div>
                      <div className="text-xs text-muted-foreground">{t('campaign.groupTotal')}</div>
                    </div>
                    <div>
                      <div className="text-xl font-semibold tabular text-success">{g.runningCount}</div>
                      <div className="text-xs text-muted-foreground">{t('campaignStatus.RUNNING')}</div>
                    </div>
                  </div>
                </button>
              ))}
            </div>
          )}
        </TabsContent>
      </Tabs>
    </>
  )
}
