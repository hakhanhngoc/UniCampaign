import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { ChevronDown, FlaskConical, FolderKanban, Megaphone, Plus, Rocket, UserRound } from 'lucide-react'
import type { CampaignSummary } from '@/api/types'
import { useCampaignGroup, useCampaigns } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { CampaignStatusBadge, CampaignTile, ChannelChips } from '@/components/common/status'
import { EmptyState } from '@/components/common/EmptyState'
import { SortHeader, type SortDir } from '@/components/common/SortHeader'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/misc'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { fmtCompact, fmtDate, fmtNumber, fmtPercent, fmtTime } from '@/lib/format'
import { notifyFail } from '@/lib/notify'
import { CampaignMenu } from './campaignActions'
import { parseStatuses } from '@/features/campaign/chain'
import { GroupFilter, StatusMultiFilter, UNGROUPED } from './filters'
import { CreateGroupButton, GroupsTab } from './groups/GroupsTab'

/**
 * "Tạo chiến dịch mới ⌄" (Chính thức / Thử nghiệm). `groupId`: tạo từ Chi tiết nhóm — wizard điền sẵn và khoá trường
 * Nhóm (đặc tả mục 3.8).
 */
export function CreateCampaignButton({ groupId, variant }: { groupId?: number; variant?: 'default' | 'outline' } = {}) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const g = groupId != null ? `&group=${groupId}` : ''
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant={variant}>
          <Plus />
          {t('campaign.create')}
          <ChevronDown className="opacity-80" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-72">
        <DropdownMenuItem onSelect={() => navigate(`/campaigns/new?mode=OFFICIAL${g}`)} className="items-start py-2.5">
          <Rocket className="mt-0.5 text-brand-600!" />
          <span>
            <span className="block font-medium">{t('campaign.mode.OFFICIAL')}</span>
            <span className="block text-xs text-muted-foreground">{t('campaign.mode.OFFICIAL_desc')}</span>
          </span>
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={() => navigate(`/campaigns/new?mode=TEST${g}`)} className="items-start py-2.5">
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
  // Trang, bộ lọc, sắp xếp, số dòng giữ trên URL: vào chi tiết rồi quay lại không mất (đặc tả mục 3.9)
  const page = Number(sp.get('page') ?? 0) || 0
  const size = Number(sp.get('size') ?? 10) || 10
  const query = sp.get('q') ?? ''
  const statuses = parseStatuses(sp.get('status'))
  const groupParam = sp.get('group') ?? ''
  const sort = sp.get('sort') ?? 'createdAt'
  const dir: SortDir = sp.get('dir') === 'asc' ? 'asc' : 'desc'
  const tab = sp.get('tab') ?? 'campaigns'

  /** Đổi điều kiện → về trang 1; đổi trang thì giữ. */
  const setParams = (p: Record<string, string | number | null>, resetPage = true) => {
    const next = new URLSearchParams(sp)
    for (const [k, v] of Object.entries(p)) {
      if (v === null || v === '') next.delete(k)
      else next.set(k, String(v))
    }
    if (resetPage) next.delete('page')
    setSp(next, { replace: true })
  }
  const setParam = (k: string, v: string) => setParams({ [k]: v })

  const groupId = groupParam && groupParam !== UNGROUPED ? Number(groupParam) : null
  const list = useCampaigns({
    page,
    size,
    query,
    status: statuses.join(','),
    groupId: groupId ?? '',
    ungrouped: groupParam === UNGROUPED || undefined,
    sort: sort === 'createdAt' ? undefined : sort,
    dir: dir === 'desc' ? undefined : dir,
  })
  // Nhóm đang lọc bị xoá ở nơi khác: bỏ lọc nhóm, về "Tất cả nhóm" và báo MSG-08
  const filterGroup = useCampaignGroup(groupId)
  const groupGone = filterGroup.error != null && (filterGroup.error as { status?: number }).status === 404
  React.useEffect(() => {
    if (!groupGone) return
    notifyFail(t('group.filter.placeholder'), t('group.gone'))
    setParams({ group: null })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [groupGone])
  const onSort = (f: string, d: SortDir) => setParams({ sort: f === 'createdAt' ? null : f, dir: d === 'desc' ? null : d })
  const filtered = !!(query || statuses.length || groupParam)

  // Không cuộn ngang ở mọi mức zoom: bảng table-fixed, cột tên lấy phần còn lại (cắt "…"), cột khác rộng cố định (STT 56px của DataTable).
  // Khung bảng (@container) hẹp dần thì ẩn lần lượt Ngày tạo → Người tạo → Kênh → Tệp KH → Hiệu quả → Từ/Đến ngày →
  // Trạng thái (khi đó trạng thái hiện dưới tên). Ngưỡng = tổng độ rộng các cột cố định còn hiện + 222px tối thiểu cho cột tên.
  // Khung bảng lớn nhất 1374px (main max-w-[1440px]): từ khi có cột Nhóm chiến dịch (đặc tả nhóm mục 3.2), Người tạo cần
  // 1498px nên ở màn rộng nhất nó hiện ở dòng phụ dưới tên; Nhóm cũng hiện ở dòng phụ khi cột Nhóm bị ẩn.
  const SHOW = {
    createdBy: 'hidden @min-[1498px]:table-cell',
    createdAt: 'hidden @min-[1370px]:table-cell',
    channels: 'hidden @min-[1258px]:table-cell',
    segment: 'hidden @min-[1138px]:table-cell',
    group: 'hidden @min-[978px]:table-cell',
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
                <span className="inline-flex min-w-0 items-center gap-1 @min-[978px]:hidden" title={c.groupName}>
                  <FolderKanban className="size-3 shrink-0" />
                  <span className="truncate">{c.groupName}</span>
                </span>
              )}
              <span className="hidden min-w-0 items-center gap-1 @min-[1370px]:inline-flex @min-[1498px]:hidden" title={c.createdBy}>
                <UserRound className="size-3 shrink-0" />
                <span className="truncate">{c.createdBy}</span>
              </span>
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
      key: 'group',
      header: t('campaign.col.group'),
      width: '140px',
      headerClassName: SHOW.group,
      className: SHOW.group,
      cell: (c) =>
        c.groupId && c.groupName ? (
          <Link
            to={`/campaigns/groups/${c.groupId}`}
            onClick={(e) => e.stopPropagation()}
            title={c.groupName}
            className="line-clamp-2 text-[13px] font-medium text-link hover:underline"
          >
            {c.groupName}
          </Link>
        ) : (
          <span className="text-muted-foreground">—</span>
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
            {c.chain?.role === 'INHERITED' ? t('chain.lockedAtRun') : (c.segmentName ?? '—')}
          </div>
          {c.chain?.role !== 'INHERITED' && <div className="truncate text-xs text-muted-foreground tabular">{t('campaign.customers', { n: fmtNumber(c.targetCount) })}</div>}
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
      header: <SortHeader label={t('campaign.col.from')} field="startAt" sort={sort} dir={dir} onSort={onSort} />,
      width: '112px',
      headerClassName: SHOW.dates,
      className: SHOW.dates,
      cell: (c) => <span className="text-[13px] whitespace-nowrap tabular text-foreground/80">{fmtDate(c.startAt)}</span>,
    },
    {
      key: 'to',
      header: <SortHeader label={t('campaign.col.to')} field="endAt" sort={sort} dir={dir} onSort={onSort} />,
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
      header: <SortHeader label={t('campaign.col.createdAt')} field="createdAt" sort={sort} dir={dir} onSort={onSort} />,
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
        actions={
          can('CAMPAIGN_CREATE') && (
            <div className="flex flex-wrap gap-2">
              {tab === 'groups' && <CreateGroupButton />}
              <CreateCampaignButton />
            </div>
          )
        }
      />
      <Tabs value={tab} onValueChange={(v) => setParams({ tab: v === 'campaigns' ? null : v }, false)}>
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
                <SearchInput value={query} onChange={(v) => setParam('q', v)} placeholder={t('campaign.searchCodePh')} />
                <div className="ml-auto flex flex-wrap gap-2">
                  <GroupFilter className="w-56" value={groupParam} label={filterGroup.data?.name} onChange={(v) => setParam('group', v)} />
                  <StatusMultiFilter className="w-48" value={statuses} onChange={(v) => setParam('status', v.join(','))} />
                </div>
              </>
            }
            columns={columns}
            rows={list.data?.items}
            rowKey={(c) => c.id}
            loading={list.isLoading}
            meta={list.data?.meta}
            onPageChange={(p) => setParams({ page: p || null }, false)}
            onPageSizeChange={(s) => setParams({ size: s === 10 ? null : s })}
            onRowClick={(c) => navigate(`/campaigns/${c.id}`)}
            empty={
              <EmptyState
                icon={<Megaphone />}
                title={filtered ? t('campaign.noMatch') : t('campaign.emptyTitle')}
                description={filtered ? t('common.noResultDesc') : t('campaign.emptyDesc')}
                action={!filtered && can('CAMPAIGN_CREATE') ? <CreateCampaignButton /> : undefined}
              />
            }
          />
        </TabsContent>

        <TabsContent value="groups">
          <GroupsTab />
        </TabsContent>
      </Tabs>
    </>
  )
}
