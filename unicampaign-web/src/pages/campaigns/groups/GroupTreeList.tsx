import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ChevronDown, ChevronRight } from 'lucide-react'
import type { TreeNode } from '@/api/types'
import { InheritTag, NeedsReviewTag } from '@/features/campaign/chainUi'
import { CampaignStatusBadge, CampaignTile } from '@/components/common/status'
import { Badge } from '@/components/ui/badge'
import { fmtDate, fmtNumber, fmtTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { CampaignMenu } from '../campaignActions'

/** Thụt lề mỗi cấp (đặc tả mục 4.3) */
const INDENT = 28
/** Tâm ô đầu dòng (nút thu gọn / điểm nối) tính từ mép trái của cấp */
const GUTTER = 12

interface Row {
  node: TreeNode
  /** STT cho dòng cấp cao nhất; dòng kế thừa để trống */
  no: number | null
  /** Ở mỗi cấp tổ tiên 1..depth-1: còn anh em phía sau → kẻ đường dọc xuyên dòng */
  guides: boolean[]
  last: boolean
  hasChildren: boolean
}

function flatten(items: TreeNode[], collapsed: Set<number>, offset: number): Row[] {
  const out: Row[] = []
  const walk = (n: TreeNode, guides: boolean[], last: boolean, no: number | null) => {
    out.push({ node: n, no, guides, last, hasChildren: n.children.length > 0 })
    if (n.depth === 0 && collapsed.has(n.campaign.id)) return
    n.children.forEach((c, i) => walk(c, n.depth === 0 ? [] : [...guides, !last], i === n.children.length - 1, null))
  }
  items.forEach((n, i) => walk(n, [], true, offset + i + 1))
  return out
}

/** Đường nối cây trong ô tên: đường dọc của các cấp tổ tiên, khuỷu vào dòng này, và đường xuống con (nếu có). */
function Connectors({ row, open }: { row: Row; open: boolean }) {
  const d = row.node.depth
  const line = 'pointer-events-none absolute border-border'
  return (
    <>
      {row.guides.map((g, i) =>
        g ? <span key={i} aria-hidden className={cn(line, 'top-0 bottom-0 border-l')} style={{ left: 16 + i * INDENT + GUTTER }} /> : null,
      )}
      {d > 0 && (
        <>
          <span aria-hidden className={cn(line, 'top-0 border-l', row.last ? 'h-1/2' : 'bottom-0')} style={{ left: 16 + (d - 1) * INDENT + GUTTER }} />
          <span aria-hidden className={cn(line, 'top-1/2 border-t')} style={{ left: 16 + (d - 1) * INDENT + GUTTER, width: INDENT - 2 }} />
        </>
      )}
      {row.hasChildren && open && (
        <span aria-hidden className={cn(line, 'bottom-0 border-l')} style={{ left: 16 + d * INDENT + GUTTER, top: d === 0 ? 'calc(50% + 12px)' : '50%' }} />
      )}
    </>
  )
}

/**
 * Chế độ Danh sách của Chi tiết nhóm (đặc tả mục 4.3): dòng gốc nền cam nhạt có nhãn "Chiến dịch gốc · N chiến dịch" và
 * nút thu gọn; con thụt lề 28px/cấp có nét nối; STT chỉ cho dòng cấp cao nhất. Đang tìm: dòng khớp tô đậm, cả chuỗi vẫn
 * hiện để giữ dạng cây. `highlight`: id gốc của chuỗi vừa nhân bản — tô sáng vài giây.
 */
export function GroupTreeList({
  items,
  offset,
  groupId,
  searching,
  highlight,
}: {
  items: TreeNode[]
  offset: number
  groupId: number
  searching: boolean
  highlight: number | null
}) {
  const { t } = useTranslation()
  const [collapsed, setCollapsed] = React.useState<Set<number>>(() => new Set())
  const rows = flatten(items, collapsed, offset)
  const toggle = (id: number) =>
    setCollapsed((s) => {
      const n = new Set(s)
      if (n.has(id)) n.delete(id)
      else n.add(id)
      return n
    })
  const th = 'px-3 py-2.5 text-left text-xs font-medium tracking-wide whitespace-nowrap text-muted-foreground uppercase'
  // Khung bảng hẹp thì ẩn dần Thời gian tạo → Kết thúc → Tệp KH (như tab Chiến dịch, không cuộn ngang)
  const SHOW = { createdAt: 'hidden @min-[1180px]:table-cell', end: 'hidden @min-[1060px]:table-cell', segment: 'hidden @min-[940px]:table-cell' }

  return (
    <div className="@container overflow-x-auto scrollbar-thin">
      <table className="w-full table-fixed border-collapse text-sm">
        <thead>
          <tr className="border-b bg-muted/50">
            <th className={cn(th, 'w-14 text-center')}>{t('table.no')}</th>
            <th className={th}>{t('campaign.col.name')}</th>
            <th className={cn(th, 'w-40')}>{t('chain.col.source')}</th>
            <th className={cn(th, 'w-44', SHOW.segment)}>{t('campaign.col.segment')}</th>
            <th className={cn(th, 'w-36')}>{t('common.status')}</th>
            <th className={cn(th, 'w-28')}>{t('campaign.col.start')}</th>
            <th className={cn(th, 'w-28', SHOW.end)}>{t('campaign.col.end')}</th>
            <th className={cn(th, 'w-28', SHOW.createdAt)}>{t('campaign.col.createdAt')}</th>
            <th className="w-14" />
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const { node } = row
            const c = node.campaign
            const root = node.role === 'ROOT'
            const inherited = node.role === 'INHERITED'
            const open = !collapsed.has(c.id)
            const ran = ['RUNNING', 'PAUSED', 'COMPLETED'].includes(c.status)
            const start = inherited ? node.firstRunAt : c.startAt
            return (
              <tr
                key={c.id}
                data-campaign={c.id}
                className={cn(
                  'border-b transition-colors last:border-0 hover:bg-muted/40',
                  root && 'bg-accent/40 hover:bg-accent/60',
                  highlight != null && (c.id === highlight || c.chain?.rootId === highlight) && 'animate-pulse bg-brand-100/60',
                )}
              >
                <td className="px-2 py-3 text-center align-middle text-[13px] tabular text-muted-foreground">{row.no ?? ''}</td>
                <td className="relative py-2.5 pr-3 align-middle" style={{ paddingLeft: 16 + node.depth * INDENT }}>
                  <Connectors row={row} open={open} />
                  <div className="relative flex min-w-0 items-center gap-2">
                    {root && row.hasChildren ? (
                      <button
                        type="button"
                        onClick={() => toggle(c.id)}
                        aria-expanded={open}
                        aria-label={open ? t('chain.collapse') : t('chain.expand')}
                        className="grid size-6 shrink-0 cursor-pointer place-items-center rounded-md bg-card text-muted-foreground ring-1 ring-border hover:text-foreground"
                      >
                        {open ? <ChevronDown className="size-4" /> : <ChevronRight className="size-4" />}
                      </button>
                    ) : (
                      <span className="w-6 shrink-0" aria-hidden />
                    )}
                    <CampaignTile c={c} />
                    <div className="min-w-0 flex-1">
                      <div className="flex min-w-0 items-center gap-2">
                        <Link
                          to={`/campaigns/${c.id}`}
                          title={c.name}
                          className={cn('truncate hover:underline', searching && node.match ? 'font-bold text-foreground' : 'font-medium', searching && !node.match && 'text-muted-foreground')}
                        >
                          {c.name}
                        </Link>
                        {c.chain?.needsReview && <NeedsReviewTag reasons={c.chain.needsReviewReasons} />}
                        {c.chain?.packageUpdated && <Badge variant="info">{t('chain.updated')}</Badge>}
                      </div>
                      <div className="mt-0.5 flex min-w-0 items-center gap-2 text-xs text-muted-foreground">
                        <span className="shrink-0 font-mono">{c.code}</span>
                        {root && (
                          <>
                            <span className="shrink-0 font-semibold text-brand-700">{t('chain.role.ROOT')}</span>
                            <span className="shrink-0">· {t('chain.size', { n: fmtNumber(node.chainSize) })}</span>
                          </>
                        )}
                      </div>
                    </div>
                  </div>
                </td>
                <td className="px-3 py-3 align-middle">{inherited ? <InheritTag type={c.chain?.inheritType} /> : <span className="text-muted-foreground">—</span>}</td>
                <td className={cn('px-3 py-3 align-middle', SHOW.segment)}>
                  {inherited ? (
                    ran && c.targetCount > 0 ? (
                      <span className="text-[13px] tabular">{t('campaign.customers', { n: fmtNumber(c.targetCount) })}</span>
                    ) : (
                      <span className="text-[13px] text-muted-foreground italic">{t('chain.lockedAtRun')}</span>
                    )
                  ) : (
                    <div className="min-w-0">
                      <div className="truncate text-[13px]" title={c.segmentName ?? undefined}>
                        {c.segmentName ?? '—'}
                      </div>
                      <div className="truncate text-xs text-muted-foreground tabular">{t('campaign.customers', { n: fmtNumber(c.targetCount) })}</div>
                    </div>
                  )}
                </td>
                <td className="px-3 py-3 align-middle">
                  <CampaignStatusBadge status={c.status} className="max-w-full whitespace-normal" />
                </td>
                <td className="px-3 py-3 align-middle text-[13px] whitespace-nowrap tabular text-foreground/80">
                  {fmtDate(start)}
                  {start && <div className="text-xs text-muted-foreground">{fmtTime(start)}</div>}
                </td>
                <td className={cn('px-3 py-3 align-middle text-[13px] whitespace-nowrap tabular text-foreground/80', SHOW.end)}>
                  {inherited ? '—' : fmtDate(c.endAt)}
                  {!inherited && c.endAt && <div className="text-xs text-muted-foreground">{fmtTime(c.endAt)}</div>}
                </td>
                <td className={cn('px-3 py-3 align-middle text-[13px] whitespace-nowrap tabular text-foreground/80', SHOW.createdAt)}>
                  {fmtDate(c.createdAt)}
                  <div className="text-xs text-muted-foreground">{fmtTime(c.createdAt)}</div>
                </td>
                <td className="px-2 py-3 text-right align-middle">
                  <CampaignMenu c={c} groupId={groupId} />
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}
