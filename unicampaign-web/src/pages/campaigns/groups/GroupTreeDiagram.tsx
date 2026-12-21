import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router-dom'
import { Pencil, Send } from 'lucide-react'
import type { InheritType, TreeNode } from '@/api/types'
import { ChainRoleBadge, InheritTag, NeedsReviewTag } from '@/features/campaign/chainUi'
import { CampaignStatusBadge } from '@/components/common/status'
import { Button } from '@/components/ui/button'
import { fmtDateTime, fmtNumber, fmtPercent } from '@/lib/format'
import { cn } from '@/lib/utils'
import { useCampaignOps } from '../campaignActions'

const CARD_W = 256
const CARD_H = 148
/** Khoảng cách cột: đủ chỗ cho mũi tên và nhãn đối tượng kế thừa */
const GAP_X = 150
const GAP_Y = 20
const ELBOW = 28

interface Placed {
  node: TreeNode
  x: number
  y: number
  parent: Placed | null
}

/** Xếp chuỗi: gốc bên trái, mỗi cấp một cột sang phải; lá xếp lần lượt từ trên xuống, cha nằm giữa các con. */
function layout(root: TreeNode): { placed: Placed[]; width: number; height: number } {
  const placed: Placed[] = []
  let leaf = 0
  let maxDepth = 0
  const visit = (n: TreeNode, depth: number, parent: Placed | null): Placed => {
    maxDepth = Math.max(maxDepth, depth)
    const p: Placed = { node: n, x: depth * (CARD_W + GAP_X), y: 0, parent }
    placed.push(p)
    if (!n.children.length) {
      p.y = leaf++ * (CARD_H + GAP_Y)
    } else {
      const kids = n.children.map((c) => visit(c, depth + 1, p))
      p.y = (kids[0].y + kids[kids.length - 1].y) / 2
    }
    return p
  }
  visit(root, 0, null)
  return { placed, width: (maxDepth + 1) * CARD_W + maxDepth * GAP_X, height: Math.max(1, leaf) * (CARD_H + GAP_Y) - GAP_Y }
}

/** Thẻ chiến dịch của sơ đồ (đặc tả mục 4.4): vai trò + trạng thái, tên một dòng, dòng số liệu, dòng thời gian, thao tác. */
function DiagramCard({ node, groupId, dim, className, style }: { node: TreeNode; groupId: number; dim: boolean; className?: string; style?: React.CSSProperties }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const c = node.campaign
  const { ops, trigger, dialogs } = useCampaignOps(c, { groupId })
  const phase = c.chain?.phase
  const approved = phase === 'ACTIVE' || phase === 'FINISHED' || (!c.chain && !['DRAFT', 'REJECTED', 'PENDING_APPROVAL'].includes(c.status))
  const ran = ['RUNNING', 'PAUSED', 'COMPLETED'].includes(c.status)
  const start = node.role === 'INHERITED' ? node.firstRunAt : c.startAt
  const time = approved && !ran && start ? t('chain.diagram.nextRun', { time: fmtDateTime(start) }) : t('chain.diagram.start', { time: fmtDateTime(start) })
  return (
    <div
      style={style}
      onClick={() => navigate(`/campaigns/${c.id}`)}
      className={cn(
        'flex cursor-pointer flex-col rounded-xl border bg-card p-3 shadow-card transition hover:border-brand-300 hover:shadow-pop',
        node.role === 'ROOT' && 'border-brand-200 bg-accent/30',
        dim && 'opacity-40',
        className,
      )}
    >
      <div className="flex min-w-0 items-center justify-between gap-2">
        <ChainRoleBadge role={node.role} />
        <CampaignStatusBadge status={c.status} className="min-w-0 truncate" />
      </div>
      <Link
        to={`/campaigns/${c.id}`}
        onClick={(e) => e.stopPropagation()}
        title={c.name}
        className={cn('mt-2 truncate text-sm hover:underline', node.match ? 'font-semibold' : 'font-medium')}
      >
        {c.name}
      </Link>
      <div className="mt-1 flex min-h-5 min-w-0 items-center gap-2 text-xs text-muted-foreground">
        {c.chain?.needsReview ? (
          <NeedsReviewTag reasons={c.chain.needsReviewReasons} />
        ) : approved ? (
          <span className="truncate tabular">{ran ? t('chain.diagram.lastBatch', { n: fmtNumber(c.targetCount), rate: fmtPercent(c.conversionRate) }) : '—'}</span>
        ) : (
          <span className="truncate font-mono">{c.code}</span>
        )}
      </div>
      <div className="mt-0.5 truncate text-xs text-muted-foreground tabular">{time}</div>
      <div className="mt-auto flex items-center gap-1 pt-1.5" onClick={(e) => e.stopPropagation()}>
        {ops.edit && (
          <Button variant="link" size="sm" className="h-7 px-1" asChild>
            <Link to={`/campaigns/${c.id}/edit?fromGroup=${groupId}`}>
              <Pencil />
              {t('chain.diagram.edit')}
            </Link>
          </Button>
        )}
        {node.role === 'ROOT' && ops.submit && (
          <Button size="sm" className="ml-auto h-7" onClick={() => trigger('submit')}>
            <Send />
            {t('campaign.ops.submit')}
          </Button>
        )}
      </div>
      {dialogs}
    </div>
  )
}

/** Một khối chuỗi: thẻ đặt tuyệt đối, SVG vẽ đường nối có mũi tên từ nguồn tới con, nhãn đối tượng kế thừa trên đường nối. */
function ChainBlock({ root, groupId, searching, highlight }: { root: TreeNode; groupId: number; searching: boolean; highlight: boolean }) {
  const { placed, width, height } = layout(root)
  const markerId = `arrow-${root.campaign.id}`
  return (
    <div className={cn('overflow-x-auto scrollbar-thin rounded-xl p-1', highlight && 'ring-2 ring-brand-500')}>
      <div className="relative" style={{ width, height }}>
        <svg className="pointer-events-none absolute inset-0 text-border" width={width} height={height} aria-hidden>
          <defs>
            <marker id={markerId} viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
              <path d="M0,0 L10,5 L0,10 z" className="fill-muted-foreground" />
            </marker>
          </defs>
          {placed
            .filter((p) => p.parent)
            .map((p) => {
              const par = p.parent as Placed
              const x1 = par.x + CARD_W
              const y1 = par.y + CARD_H / 2
              const x2 = p.x - 2
              const y2 = p.y + CARD_H / 2
              const mx = x1 + ELBOW
              return (
                <path
                  key={p.node.campaign.id}
                  d={`M${x1},${y1} H${mx} V${y2} H${x2}`}
                  fill="none"
                  stroke="currentColor"
                  strokeWidth={1.5}
                  className="text-muted-foreground/60"
                  markerEnd={`url(#${markerId})`}
                />
              )
            })}
        </svg>
        {placed
          .filter((p) => p.parent)
          .map((p) => {
            const par = p.parent as Placed
            const left = par.x + CARD_W + ELBOW + 4
            return (
              <div
                key={`l${p.node.campaign.id}`}
                className="absolute flex -translate-y-1/2 justify-center"
                style={{ left, width: p.x - left - 10, top: p.y + CARD_H / 2 - 12 }}
              >
                <InheritTag type={p.node.campaign.chain?.inheritType as InheritType | undefined} className="max-w-full truncate text-[11px]" />
              </div>
            )
          })}
        {placed.map((p) => (
          <DiagramCard
            key={p.node.campaign.id}
            node={p.node}
            groupId={groupId}
            dim={searching && !p.node.match}
            className="absolute"
            style={{ left: p.x, top: p.y, width: CARD_W, height: CARD_H }}
          />
        ))}
      </div>
    </div>
  )
}

/**
 * Chế độ Sơ đồ cây (đặc tả mục 4.4): mỗi chuỗi một khối, xếp theo thứ tự trang (gốc mới tạo trước), ngăn bằng đường kẻ
 * đứt; chiến dịch độc lập ở hàng cuối, mỗi chiến dịch một thẻ, không đường nối. Đang tìm: thẻ không khớp làm mờ.
 */
export function GroupTreeDiagram({ items, groupId, searching, highlight }: { items: TreeNode[]; groupId: number; searching: boolean; highlight: number | null }) {
  const { t } = useTranslation()
  const chains = items.filter((n) => n.role === 'ROOT')
  const singles = items.filter((n) => n.role !== 'ROOT')
  return (
    <div className="grid gap-0 p-4">
      <p className="mb-3 text-xs text-muted-foreground">{t('chain.diagram.legend')}</p>
      {chains.map((n, i) => (
        <div key={n.campaign.id} data-campaign={n.campaign.id} className={cn('py-4', i > 0 && 'border-t border-dashed')}>
          <ChainBlock root={n} groupId={groupId} searching={searching} highlight={highlight === n.campaign.id} />
        </div>
      ))}
      {singles.length > 0 && (
        <div className={cn('py-4', chains.length > 0 && 'border-t border-dashed')}>
          <h3 className="mb-3 text-xs font-semibold tracking-wide text-muted-foreground uppercase">{t('chain.diagram.independent')}</h3>
          <div className="flex flex-wrap gap-4">
            {singles.map((n) => (
              <DiagramCard key={n.campaign.id} node={n} groupId={groupId} dim={searching && !n.match} style={{ width: CARD_W, height: CARD_H }} />
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
