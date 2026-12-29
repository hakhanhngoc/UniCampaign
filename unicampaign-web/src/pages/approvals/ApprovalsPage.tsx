import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router-dom'
import { BadgeCheck, ExternalLink, FolderKanban, Layers } from 'lucide-react'
import type { CampaignSummary } from '@/api/types'
import { useApprovals, useCampaign, useReviewCampaign } from '@/features/campaign/api'
import { useIsOwnCampaign } from '@/features/campaign/selfApproval'
import { ReviewButtons, ReviewDialog, type ReviewDecision } from '@/features/campaign/review'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { CampaignStatusBadge, CampaignTile, ChannelChips } from '@/components/common/status'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Select } from '@/components/ui/select'
import { Dialog, DialogTitle, SheetContent } from '@/components/ui/dialog'
import { Skeleton } from '@/components/ui/misc'
import { fmtDate, fmtDateTime, fmtKip, fmtNumber, fmtRelative, fmtTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { actionIcon } from '@/pages/campaigns/wizard/actionMeta'
import { UssdActionScript } from '@/features/ussd/components'
import { ExcludedCampaigns } from '@/pages/campaigns/wizard/ExcludeCampaignsField'
import { goalCategoryLabel } from '@/features/campaign/goalCategory'
import { ChainPackageSheet } from './ChainPackageSheet'

/** Chiến dịch thuộc chuỗi đang chờ duyệt: không duyệt riêng, chỉ mở gói duyệt chuỗi (đặc tả mục 11.1). */
export function ChainPackageButton({ size, labelClassName, onOpen }: { size?: 'sm' | 'default'; labelClassName?: string; onOpen: () => void }) {
  const { t } = useTranslation()
  return (
    <Button size={size} variant="outline" aria-label={t('chain.approval.open')} onClick={onOpen}>
      <Layers />
      <span className={labelClassName}>{t('chain.approval.open')}</span>
    </Button>
  )
}

/** Ngày / giờ hai dòng để cột hẹp (112px) vẫn không cuộn ngang. */
function DateTime({ v }: { v: string | null }) {
  if (!v) return <span className="text-[13px] text-muted-foreground">—</span>
  return (
    <div className="text-[13px] whitespace-nowrap tabular text-foreground/80">
      {fmtDate(v)}
      <div className="text-xs text-muted-foreground">{fmtTime(v)}</div>
    </div>
  )
}

function Preview({ id, onDecide, onOpenChain }: { id: number; onDecide: (d: ReviewDecision, name: string) => void; onOpenChain: (rootId: number) => void }) {
  const { t } = useTranslation()
  const { data: c, isLoading } = useCampaign(id)
  const isOwn = useIsOwnCampaign()
  if (isLoading || !c) return <Skeleton className="m-6 h-80" />
  const own = isOwn(c.createdBy)
  const chainRoot = c.chain?.approvalPackageId ? c.chain.rootId : null
  return (
    <>
      <div className="border-b px-6 py-5 pr-12">
        <div className="flex items-center gap-2 text-xs text-muted-foreground">
          <span className="font-mono">{c.code}</span>·<Badge variant={c.mode === 'TEST' ? 'info' : 'brand'}>{t(`campaign.mode.${c.mode}`)}</Badge>
        </div>
        <h2 className="mt-1.5 text-lg font-semibold">{c.name}</h2>
        <p className="mt-1 text-sm text-muted-foreground">
          {t('campaign.by', { who: c.createdBy })} · {fmtRelative(c.createdAt)}
        </p>
      </div>
      <div className="flex-1 overflow-y-auto px-6 py-5 scrollbar-thin">
        <dl className="grid grid-cols-2 gap-4 text-sm">
          {[
            [t('campaign.col.segment'), c.segmentName],
            [t('metric.target'), fmtNumber(c.targetCount)],
            [t('campaign.wizard.expectedCost'), fmtKip(c.expectedCost)],
            [t('campaign.wizard.maxBudget'), c.budget.max ? fmtKip(c.budget.max) : '—'],
            [t('campaign.wizard.startAt'), fmtDateTime(c.schedule.startAt)],
            [t('campaign.wizard.endAt'), fmtDateTime(c.schedule.endAt)],
            [t('campaign.goalCategory.label'), goalCategoryLabel(c.goalCategory, t) ?? t('campaign.goalCategory.none')],
            [t('campaign.wizard.steps.goal'), t(`campaign.wizard.goal.${c.goal.mode}`)],
          ].map(([k, v]) => (
            <div key={k}>
              <dt className="text-xs text-muted-foreground">{k}</dt>
              <dd className="mt-0.5 font-medium">{v}</dd>
            </div>
          ))}
          <div className="col-span-2">
            <dt className="text-xs text-muted-foreground">{t('campaign.exclude.title')}</dt>
            <dd className="mt-0.5 font-medium">
              <ExcludedCampaigns refs={c.excludeCampaigns ?? []} />
            </dd>
          </div>
        </dl>
        <div className="mt-5">
          <div className="mb-2 text-xs text-muted-foreground">{t('campaign.col.channels')}</div>
          <ChannelChips channels={c.channels} />
        </div>
        <h3 className="mt-6 mb-3 text-sm font-semibold">{t('approval.contentPreview')}</h3>
        <div className="grid gap-3">
          {c.actionGroups
            .flatMap((g) => g.actions.map((a) => ({ g, a })))
            .map(({ g, a }) => {
              const I = actionIcon(a.type)
              return (
                <div key={a.id} className="rounded-xl border p-3">
                  <div className="flex items-center gap-2 text-[13px] font-medium">
                    <I className="size-4 text-brand-600" />
                    {t(`actionType.${a.type}`)}
                    <span className="ml-auto text-xs font-normal text-muted-foreground">
                      {g.name} · {g.allocationPercent}%
                    </span>
                  </div>
                  {a.content && (
                    <div className="mt-2 max-w-sm rounded-2xl rounded-tl-sm bg-muted px-3.5 py-2.5 text-[13px] whitespace-pre-wrap">
                      {a.senderId && <div className="mb-1 text-[11px] font-semibold text-muted-foreground">{a.senderId}</div>}
                      {a.content}
                    </div>
                  )}
                  {a.type === 'NOTIFICATION_USSD' ? (
                    <UssdActionScript a={a} className="mt-2" />
                  ) : (
                    a.templateId && <div className="mt-2 font-mono text-xs text-muted-foreground">template: {a.templateId}</div>
                  )}
                </div>
              )
            })}
        </div>
      </div>
      <div className="flex items-center gap-2 border-t px-6 py-4">
        <Button variant="ghost" asChild>
          <Link to={`/campaigns/${c.id}`}>
            <ExternalLink />
            {t('approval.openDetail')}
          </Link>
        </Button>
        {chainRoot != null ? (
          <div className="ml-auto flex flex-col items-end gap-1">
            <ChainPackageButton onOpen={() => onOpenChain(chainRoot)} />
            <p className="text-xs text-muted-foreground">{t('chain.approval.badge')}</p>
          </div>
        ) : (
          <div className="ml-auto flex flex-col items-end gap-1">
            <ReviewButtons own={own} onDecide={(d) => onDecide(d, c.name)} />
            {own && <p className="text-xs text-muted-foreground">{t('approval.selfNote')}</p>}
          </div>
        )}
      </div>
    </>
  )
}

export default function ApprovalsPage() {
  const { t } = useTranslation()
  const [sp, setSp] = useSearchParams()
  const [page, setPage] = React.useState(0)
  const [query, setQuery] = React.useState('')
  const [mode, setMode] = React.useState('')
  const list = useApprovals({ page, size: 10, query, mode })
  const review = useReviewCampaign()
  const focus = Number(sp.get('focus')) || null
  // ?chain=<id gốc>: mở gói duyệt chuỗi (từ Dashboard / danh sách)
  const chainRoot = Number(sp.get('chain')) || null
  const setChain = (rootId: number | null) => {
    const n = new URLSearchParams(sp)
    n.delete('focus')
    if (rootId) n.set('chain', String(rootId))
    else n.delete('chain')
    setSp(n, { replace: true })
  }
  const [decision, setDecision] = React.useState<null | { id: number; name: string; d: ReviewDecision }>(null)
  // QA DEV-010 (PO 28/11/2026): người tạo không tự duyệt / từ chối, trừ SUPER_ADMIN — BE vẫn kiểm (403)
  const isOwn = useIsOwnCampaign()

  const setFocus = (id: number | null) => {
    const n = new URLSearchParams(sp)
    if (id) n.set('focus', String(id))
    else n.delete('focus')
    setSp(n, { replace: true })
  }

  const confirm = (reason?: string) => {
    if (!decision) return
    const action = decision.d === 'approve' ? t('notify.action.campaignApprove') : t('notify.action.campaignReject')
    review.mutate(
      { id: decision.id, decision: decision.d, reason },
      {
        onSuccess: (c) => {
          notifyOk(action, c.name)
          setDecision(null)
          setFocus(null)
        },
        onError: (e) => notifyFail(action, e),
      },
    )
  }

  // Không cuộn ngang ở mọi mức zoom (cùng cách với danh sách chiến dịch): bảng table-fixed, cột tên lấy phần còn lại,
  // cột khác rộng cố định. Trạng thái luôn là cột riêng; khung bảng (@container) hẹp dần thì ẩn lần lượt Người gửi →
  // Tệp KH → Ngày tạo → Thời gian bắt đầu / kết thúc → Chi phí (người gửi, tệp KH vẫn xem được trong ngăn xem trước).
  // Chỉ khi khung < 622px (điện thoại) cột Trạng thái mới ẩn và nhãn hiện dưới tên; dưới 494px nút Từ chối / Duyệt chỉ còn icon.
  // Ngưỡng = tổng các cột cố định còn hiện + 222px cho cột tên. Đủ mọi cột cần 1366px, vừa khung bảng lớn nhất 1374px.
  // Loại (chính thức / thử nghiệm) nằm ở icon đầu dòng như danh sách chiến dịch.
  const SHOW = {
    by: 'hidden @min-[1366px]:table-cell',
    segment: 'hidden @min-[1246px]:table-cell',
    createdAt: 'hidden @min-[1102px]:table-cell',
    dates: 'hidden @min-[990px]:table-cell',
    cost: 'hidden @min-[766px]:table-cell',
    status: 'hidden @min-[622px]:table-cell',
  }
  // tiêu đề dài ("Thời gian bắt đầu", "Chi phí dự kiến") xuống hai dòng thay vì bị cắt "…"
  const WRAP = 'whitespace-normal'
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
            <div className="mt-0.5 flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1 text-xs text-muted-foreground">
              <span className="shrink-0 font-mono">{c.code}</span>
              <CampaignStatusBadge status={c.status} className="max-w-full whitespace-normal @min-[622px]:hidden" />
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
              {c.chain?.approvalPackageId && (
                <Badge variant="brand" className="shrink-0">
                  <Layers aria-hidden />
                  {t('chain.approval.badge')}
                </Badge>
              )}
              {c.chain?.packageUpdated && (
                <Badge variant="info" className="shrink-0">
                  {t('chain.updated')}
                </Badge>
              )}
            </div>
          </div>
        </div>
      ),
    },
    {
      key: 'seg',
      header: t('campaign.col.segment'),
      width: '144px',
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
      key: 'cost',
      header: t('campaign.wizard.expectedCost'),
      align: 'right',
      width: '144px',
      headerClassName: cn(SHOW.cost, WRAP),
      className: SHOW.cost,
      cell: (c) => <span className="text-[13px] whitespace-nowrap tabular">{fmtKip(c.expectedCost)}</span>,
    },
    {
      // danh sách này chỉ gồm chiến dịch chờ duyệt, nên cột luôn là "Chờ duyệt"
      key: 'status',
      header: t('common.status'),
      width: '128px',
      headerClassName: SHOW.status,
      className: SHOW.status,
      cell: (c) => <CampaignStatusBadge status={c.status} className="max-w-full whitespace-normal" />,
    },
    { key: 'startAt', header: t('campaign.col.startAt'), width: '112px', headerClassName: cn(SHOW.dates, WRAP), className: SHOW.dates, cell: (c) => <DateTime v={c.startAt} /> },
    { key: 'endAt', header: t('campaign.col.endAt'), width: '112px', headerClassName: cn(SHOW.dates, WRAP), className: SHOW.dates, cell: (c) => <DateTime v={c.endAt} /> },
    {
      key: 'by',
      header: t('approval.requestedBy'),
      width: '120px',
      headerClassName: SHOW.by,
      className: SHOW.by,
      cell: (c) => (
        <div className="truncate text-[13px]" title={c.createdBy}>
          {c.createdBy}
        </div>
      ),
    },
    { key: 'createdAt', header: t('campaign.col.createdAt'), width: '112px', headerClassName: SHOW.createdAt, className: SHOW.createdAt, cell: (c) => <DateTime v={c.createdAt} /> },
    {
      key: 'act',
      header: '',
      align: 'right',
      // độ rộng qua class (không qua `width`) để đổi theo khung bảng
      headerClassName: 'w-30 @min-[494px]:w-54',
      cell: (c) => {
        const own = isOwn(c.createdBy)
        const root = c.chain?.approvalPackageId ? c.chain.rootId : null
        if (root != null) {
          return (
            <div className="flex justify-end" onClick={(e) => e.stopPropagation()}>
              <ChainPackageButton size="sm" labelClassName="hidden @min-[494px]:inline" onOpen={() => setChain(root)} />
            </div>
          )
        }
        return (
          <div className="flex flex-col items-end gap-1" onClick={(e) => e.stopPropagation()}>
            <ReviewButtons size="sm" own={own} labelClassName="hidden @min-[494px]:inline" onDecide={(d) => setDecision({ id: c.id, name: c.name, d })} />
            {own && <span className="hidden text-right text-[11px] leading-tight text-balance text-muted-foreground @min-[494px]:block">{t('approval.selfNote')}</span>}
          </div>
        )
      },
    },
  ]

  return (
    <>
      <PageHeader icon={<BadgeCheck />} title={t('nav.approvals')} description={t('approval.desc')} />
      <DataTable
        className="@container"
        fixed
        toolbar={
          <>
            <SearchInput value={query} onChange={(v) => { setQuery(v); setPage(0) }} placeholder={t('campaign.searchPh')} />
            <Select className="ml-auto w-48" value={mode} onValueChange={(v) => { setMode(v); setPage(0) }} allLabel={t('approval.allTypes')} options={(['OFFICIAL', 'TEST'] as const).map((m) => ({ value: m, label: t(`campaign.mode.${m}`) }))} />
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(c) => c.id}
        loading={list.isLoading}
        meta={list.data?.meta}
        onPageChange={setPage}
        onRowClick={(c) => (c.chain?.approvalPackageId ? setChain(c.chain.rootId) : setFocus(c.id))}
        empty={<EmptyState icon={<BadgeCheck />} title={t('approval.emptyTitle')} description={t('approval.emptyDesc')} />}
      />

      <Dialog open={!!focus} onOpenChange={(o) => !o && setFocus(null)}>
        <SheetContent aria-describedby={undefined}>
          <DialogTitle className="sr-only">{t('approval.preview')}</DialogTitle>
          {focus && <Preview id={focus} onDecide={(d, name) => setDecision({ id: focus, name, d })} onOpenChain={setChain} />}
        </SheetContent>
      </Dialog>

      <ChainPackageSheet rootId={chainRoot} onClose={() => setChain(null)} />

      <ReviewDialog decision={decision?.d ?? null} campaignId={decision?.id} name={decision?.name} loading={review.isPending} onClose={() => setDecision(null)} onConfirm={confirm} />
    </>
  )
}
