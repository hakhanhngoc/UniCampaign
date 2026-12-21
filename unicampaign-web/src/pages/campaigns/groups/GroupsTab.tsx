import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { FolderKanban, Plus } from 'lucide-react'
import type { CampaignGroup } from '@/api/types'
import { useCampaignGroups } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { GroupStatusBar, StatusLegend } from '@/features/campaign/chainUi'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/EmptyState'
import { SortHeader, type SortDir } from '@/components/common/SortHeader'
import { Button } from '@/components/ui/button'
import { fmtDate, fmtNumber, fmtTime } from '@/lib/format'
import { GroupFormDialog, GroupMenu } from './GroupDialogs'

/** Nút "Tạo nhóm chiến dịch" — tạo xong mở Chi tiết nhóm vừa tạo (đặc tả mục 3.4). */
export function CreateGroupButton({ variant = 'outline' }: { variant?: 'outline' | 'default' }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [open, setOpen] = React.useState(false)
  return (
    <>
      <Button variant={variant} onClick={() => setOpen(true)}>
        <Plus />
        {t('campaign.createGroup')}
      </Button>
      <GroupFormDialog open={open} onOpenChange={setOpen} onSaved={(g) => navigate(`/campaigns/groups/${g.id}`)} />
    </>
  )
}

/**
 * Tab Nhóm chiến dịch (đặc tả mục 3.3, màn 03): bảng nhóm đang hoạt động, mới tạo trước, có phân trang; thanh Tình trạng
 * chiến dịch mỗi nhóm + chú thích màu trên thanh công cụ. Trang, tìm kiếm, sắp xếp, số dòng giữ trên URL (mục 3.9).
 */
export function GroupsTab() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const can = useCan()
  const [sp, setSp] = useSearchParams()
  const query = sp.get('gq') ?? ''
  const page = Number(sp.get('gpage') ?? 0) || 0
  const size = Number(sp.get('gsize') ?? 10) || 10
  const sort = sp.get('gsort') ?? 'createdAt'
  const dir: SortDir = sp.get('gdir') === 'asc' ? 'asc' : 'desc'
  const set = (p: Record<string, string | number | null>, resetPage = true) => {
    const next = new URLSearchParams(sp)
    for (const [k, v] of Object.entries(p)) {
      if (v === null || v === '' || v === 0) next.delete(k)
      else next.set(k, String(v))
    }
    if (resetPage) next.delete('gpage')
    setSp(next, { replace: true })
  }
  const list = useCampaignGroups({ page, size, query, sort, dir })
  // Xoá dòng cuối của trang cuối: tự lùi về trang trước (mục 3.9)
  const meta = list.data?.meta
  React.useEffect(() => {
    if (meta && page > 0 && list.data?.items.length === 0 && meta.totalItems > 0) set({ gpage: Math.max(0, meta.totalPages - 1) }, false)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [meta, page])

  const onSort = (f: string, d: SortDir) => set({ gsort: f === 'createdAt' ? null : f, gdir: d === 'desc' ? null : d })
  const columns: Column<CampaignGroup>[] = [
    {
      key: 'name',
      header: t('group.col.name'),
      cell: (g) => (
        <div className="flex min-w-0 items-start gap-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-accent text-brand-600">
            <FolderKanban className="size-4" />
          </span>
          <div className="min-w-0">
            <div className="truncate font-medium" title={g.name}>
              {g.name}
            </div>
            {g.description && (
              <p className="line-clamp-2 text-xs text-muted-foreground" title={g.description}>
                {g.description}
              </p>
            )}
          </div>
        </div>
      ),
    },
    {
      key: 'count',
      header: t('group.col.count'),
      width: '120px',
      align: 'right',
      cell: (g) => <span className="font-semibold tabular">{fmtNumber(g.campaignCount)}</span>,
    },
    {
      key: 'status',
      header: t('group.col.status'),
      width: '32%',
      cell: (g) => <GroupStatusBar counts={g.statusCounts} />,
    },
    {
      key: 'createdAt',
      header: <SortHeader label={t('group.col.createdAt')} field="createdAt" sort={sort} dir={dir} onSort={onSort} />,
      width: '136px',
      cell: (g) => (
        <div className="text-[13px] whitespace-nowrap tabular text-foreground/80">
          {fmtDate(g.createdAt)}
          <div className="text-xs text-muted-foreground">{fmtTime(g.createdAt)}</div>
        </div>
      ),
    },
    { key: 'menu', header: '', width: '64px', cell: (g) => <GroupMenu group={g} /> },
  ]

  return (
    <DataTable
      fixed
      toolbar={
        <>
          <SearchInput value={query} onChange={(v) => set({ gq: v })} placeholder={t('group.searchPh')} />
          <StatusLegend className="ml-auto" />
        </>
      }
      columns={columns}
      rows={list.data?.items}
      rowKey={(g) => g.id}
      loading={list.isLoading}
      meta={meta}
      onPageChange={(p) => set({ gpage: p }, false)}
      onPageSizeChange={(s) => set({ gsize: s === 10 ? null : s })}
      onRowClick={(g) => navigate(`/campaigns/groups/${g.id}`)}
      empty={
        query ? (
          <EmptyState icon={<FolderKanban />} title={t('group.noMatch')} description={t('common.noResultDesc')} />
        ) : (
          <EmptyState
            icon={<FolderKanban />}
            title={t('group.emptyTitle')}
            description={t('campaign.groupEmptyDesc')}
            action={can('CAMPAIGN_CREATE') ? <CreateGroupButton variant="default" /> : undefined}
          />
        )
      }
    />
  )
}
