import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { FolderKanban, GitBranchPlus, ListTree, Megaphone, Network, PackagePlus } from 'lucide-react'
import { useGroupTree } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { PageHeader } from '@/components/common/PageHeader'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/EmptyState'
import { Pagination } from '@/components/common/DataTable'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { SegmentedRadio, Skeleton, Tooltip } from '@/components/ui/misc'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { notifyFail } from '@/lib/notify'
import { CreateCampaignButton } from '../CampaignsPage'
import { AddExistingDialog } from './AddExistingDialog'
import { isGroupGone } from '@/features/campaign/chain'
import { GroupMenu } from './GroupDialogs'
import { GroupTreeDiagram } from './GroupTreeDiagram'
import { GroupTreeList } from './GroupTreeList'

/**
 * Chi tiết nhóm chiến dịch (đặc tả mục 4, màn 07–08, 12–13): khối Thông tin nhóm (⋮ sửa / xoá) và danh sách chiến dịch
 * trong nhóm theo cấu trúc chuỗi, hai chế độ Danh sách | Sơ đồ cây. Là nơi bắt đầu tạo chiến dịch kế thừa. Trang, tìm
 * kiếm, số dòng và chế độ xem giữ trên URL; `highlight` = gốc của chuỗi vừa nhân bản (tô sáng).
 */
export default function GroupDetailPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const can = useCan()
  const { id } = useParams()
  const groupId = Number(id)
  const [sp, setSp] = useSearchParams()
  const page = Number(sp.get('page') ?? 0) || 0
  const size = Number(sp.get('size') ?? 10) || 10
  const query = sp.get('q') ?? ''
  const view = sp.get('view') === 'tree' ? 'tree' : 'list'
  const highlight = sp.get('highlight') ? Number(sp.get('highlight')) : null
  const [adding, setAdding] = React.useState(false)
  const set = (p: Record<string, string | number | null>, resetPage = true) => {
    const next = new URLSearchParams(sp)
    for (const [k, v] of Object.entries(p)) {
      if (v === null || v === '') next.delete(k)
      else next.set(k, String(v))
    }
    if (resetPage) next.delete('page')
    setSp(next, { replace: true })
  }

  const tree = useGroupTree(groupId, { page, size, query })
  const group = tree.data?.group
  const gone = isGroupGone(tree.error)

  // Nhóm không còn (MSG-08): báo lỗi, về tab Nhóm chiến dịch
  React.useEffect(() => {
    if (!gone) return
    notifyFail(t('group.detail.title'), t('group.gone'))
    navigate('/campaigns?tab=groups', { replace: true })
  }, [gone, navigate, t])

  // Chuỗi vừa nhân bản: cuộn tới, tô sáng ~4 giây rồi bỏ tham số
  React.useEffect(() => {
    if (highlight == null || !tree.data) return
    document.querySelector(`[data-campaign="${highlight}"]`)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
    const timer = window.setTimeout(() => set({ highlight: null }, false), 4000)
    return () => window.clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [highlight, tree.data])

  if (tree.isLoading || !group) {
    return (
      <div className="grid gap-4">
        <Skeleton className="h-10 w-72" />
        <Skeleton className="h-32 w-full rounded-xl" />
        <Skeleton className="h-96 w-full rounded-xl" />
      </div>
    )
  }

  const data = tree.data!
  const meta = { currentPage: data.page, pageSize: data.size, totalItems: data.totalItems, totalPages: data.totalPages }
  const blocked = data.inheritBlocked
  const searching = !!query.trim()
  const inheritButton = (
    <Button
      variant="outline"
      disabled={!!blocked}
      // Mở tab mới, bước 2 chưa chọn sẵn nguồn (mục 4.2)
      onClick={() => window.open(`/campaigns/new?group=${groupId}&inherit=1`, '_blank', 'noopener')}
    >
      <GitBranchPlus />
      {t('group.createInherit')}
    </Button>
  )

  return (
    <>
      <PageHeader
        crumbs={[
          { label: t('nav.campaigns'), to: '/campaigns' },
          { label: t('campaign.tabGroups'), to: '/campaigns?tab=groups' },
          { label: t('group.detail.title') },
        ]}
        icon={<FolderKanban />}
        title={group.name}
      />

      <Card className="mb-6">
        <CardContent className="flex flex-wrap items-start gap-6 p-5">
          <div className="min-w-0 flex-1">
            <div className="text-xs font-medium tracking-wide text-muted-foreground uppercase">{t('group.detail.info')}</div>
            <h2 className="mt-1 truncate text-lg font-semibold" title={group.name}>
              {group.name}
            </h2>
            <p className="mt-1 text-sm whitespace-pre-line text-muted-foreground">{group.description || t('group.detail.noDescription')}</p>
          </div>
          <dl className="grid grid-cols-2 gap-x-8 gap-y-1 text-sm">
            <dt className="text-xs text-muted-foreground">{t('group.col.createdAt')}</dt>
            <dt className="text-xs text-muted-foreground">{t('group.col.count')}</dt>
            <dd className="tabular">{fmtDateTime(group.createdAt)}</dd>
            <dd className="font-semibold tabular">{fmtNumber(group.campaignCount)}</dd>
          </dl>
          <GroupMenu group={group} placement="card" onDeleted={() => navigate('/campaigns?tab=groups')} />
        </CardContent>
      </Card>

      <div className="overflow-hidden rounded-xl border bg-card shadow-card">
        <div className="flex flex-wrap items-center gap-3 border-b px-4 py-3">
          <div className="min-w-0">
            <h2 className="font-semibold">{t('group.detail.campaigns')}</h2>
            <p className="text-xs text-muted-foreground">{t('group.detail.chainsHint')}</p>
          </div>
          <SegmentedRadio
            size="sm"
            className="ml-auto"
            aria-label={t('group.detail.campaigns')}
            value={view}
            onValueChange={(v) => set({ view: v === 'tree' ? 'tree' : null }, false)}
            options={[
              { value: 'list', icon: <ListTree />, label: t('group.view.list') },
              { value: 'tree', icon: <Network />, label: t('group.view.tree') },
            ]}
          />
        </div>
        <div className="flex flex-wrap items-center gap-2 border-b px-4 py-3">
          <SearchInput value={query} onChange={(v) => set({ q: v })} placeholder={t('group.detail.searchPh')} />
          <div className="ml-auto flex flex-wrap gap-2">
            {can('CAMPAIGN_UPDATE') && (
              <Button variant="outline" onClick={() => setAdding(true)}>
                <PackagePlus />
                {t('group.addExisting')}
              </Button>
            )}
            {can('CAMPAIGN_CREATE') &&
              (blocked ? (
                <Tooltip content={t(`group.inheritBlocked.${blocked}`)}>
                  <span tabIndex={0} className="inline-flex rounded-lg outline-none focus-visible:ring-[3px] focus-visible:ring-ring">
                    {inheritButton}
                  </span>
                </Tooltip>
              ) : (
                inheritButton
              ))}
            {can('CAMPAIGN_CREATE') && <CreateCampaignButton groupId={groupId} />}
          </div>
        </div>

        {data.items.length === 0 ? (
          <EmptyState
            icon={<Megaphone />}
            title={searching ? t('campaign.noMatch') : t('group.detail.emptyTitle')}
            description={searching ? t('common.noResultDesc') : t('group.detail.emptyDesc')}
            className="py-14"
          />
        ) : view === 'tree' ? (
          <GroupTreeDiagram items={data.items} groupId={groupId} searching={searching} highlight={highlight} />
        ) : (
          <GroupTreeList items={data.items} offset={data.page * data.size} groupId={groupId} searching={searching} highlight={highlight} />
        )}
        {data.totalItems > 0 && (
          <Pagination
            meta={meta}
            onPageChange={(p) => set({ page: p || null }, false)}
            onPageSizeChange={(s) => set({ size: s === 10 ? null : s })}
            summary={({ from, to }) =>
              t('group.detail.showing', {
                from: fmtNumber(from),
                to: fmtNumber(to),
                total: fmtNumber(data.totalItems),
                chains: fmtNumber(data.chainCount),
                independent: fmtNumber(data.independentCount),
              })
            }
          />
        )}
      </div>

      <AddExistingDialog open={adding} onOpenChange={setAdding} groupId={groupId} groupName={group.name} />
    </>
  )
}
