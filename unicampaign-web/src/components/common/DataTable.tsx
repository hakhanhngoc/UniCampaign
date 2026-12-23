import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronLeft, ChevronRight, Inbox, Lock } from 'lucide-react'
import type { PageMeta } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Checkbox, Skeleton, Tooltip } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { cn } from '@/lib/utils'
import { fmtNumber } from '@/lib/format'

export interface Column<T> {
  key: string
  header: React.ReactNode
  cell: (row: T, index: number) => React.ReactNode
  className?: string
  headerClassName?: string
  align?: 'left' | 'right' | 'center'
  width?: string
}

interface Props<T> {
  columns: Column<T>[]
  rows: T[] | undefined
  rowKey: (row: T) => string | number
  loading?: boolean
  error?: React.ReactNode
  empty?: React.ReactNode
  onRowClick?: (row: T) => void
  meta?: PageMeta
  onPageChange?: (page: number) => void
  onPageSizeChange?: (size: number) => void
  /** Bật cột checkbox chọn nhiều dòng */
  selectable?: boolean
  selectedIds?: (string | number)[]
  onSelectionChange?: (ids: (string | number)[]) => void
  isRowSelectable?: (row: T) => boolean
  /** Lý do một dòng không chọn được: có thì ô chọn hiện ổ khoá + tooltip lý do thay cho checkbox mờ không lời giải thích. */
  lockedHint?: (row: T) => React.ReactNode
  toolbar?: React.ReactNode
  className?: string
  dense?: boolean
  /** table-layout: fixed — độ rộng cột lấy từ `width`, cột không có `width` chia phần còn lại; nội dung tự cắt "…" thay vì kéo giãn bảng */
  fixed?: boolean
  /** Bảng fixed: độ rộng tối thiểu của bảng (vd '880px') — khung hẹp hơn thì cuộn ngang thay vì bóp cột không có `width` về 0. */
  minWidth?: string
  /** Cột STT đầu bảng (sau ô chọn), rộng 56px, đánh số nối tiếp qua các trang theo `meta`. Mặc định bật; tắt cho bảng đã có cột thứ tự riêng (vd. xếp hạng). */
  numbered?: boolean
  /** Lớp thêm cho từng dòng (vd. tô nền thông báo chưa đọc). */
  rowClassName?: (row: T) => string | undefined
}

export function DataTable<T>({
  columns,
  rows,
  rowKey,
  loading,
  error,
  empty,
  onRowClick,
  meta,
  onPageChange,
  onPageSizeChange,
  selectable,
  selectedIds = [],
  onSelectionChange,
  isRowSelectable = () => true,
  lockedHint,
  toolbar,
  className,
  dense,
  fixed,
  minWidth,
  numbered = true,
  rowClassName,
}: Props<T>) {
  const { t } = useTranslation()
  const data = rows ?? []
  const selectableRows = data.filter(isRowSelectable)
  const allSelected = selectableRows.length > 0 && selectableRows.every((r) => selectedIds.includes(rowKey(r)))
  const someSelected = !allSelected && selectableRows.some((r) => selectedIds.includes(rowKey(r)))

  const toggleAll = () => {
    if (!onSelectionChange) return
    onSelectionChange(allSelected ? [] : selectableRows.map(rowKey))
  }
  const toggleOne = (id: string | number) => {
    if (!onSelectionChange) return
    onSelectionChange(selectedIds.includes(id) ? selectedIds.filter((x) => x !== id) : [...selectedIds, id])
  }
  const align = (a?: Column<T>['align']) => (a === 'right' ? 'text-right' : a === 'center' ? 'text-center' : 'text-left')
  const offset = meta ? meta.currentPage * meta.pageSize : 0
  const py = dense ? 'py-2' : 'py-3'

  return (
    <div className={cn('overflow-hidden rounded-xl border bg-card shadow-card', className)}>
      {toolbar && <div className="flex flex-wrap items-center gap-2 border-b px-4 py-3">{toolbar}</div>}
      <div className="overflow-x-auto scrollbar-thin">
        <table className={cn('w-full border-collapse text-sm', fixed && 'table-fixed')} style={fixed && minWidth ? { minWidth } : undefined}>
          <thead>
            <tr className="border-b bg-muted/50">
              {selectable && (
                <th className="w-10 px-4 py-2.5">
                  <Checkbox
                    aria-label={t('table.selectAll')}
                    checked={allSelected ? true : someSelected ? 'indeterminate' : false}
                    onCheckedChange={toggleAll}
                  />
                </th>
              )}
              {numbered && (
                <th
                  style={{ width: '56px' }}
                  className={cn('px-2 py-2.5 text-center text-xs font-medium tracking-wide whitespace-nowrap text-muted-foreground uppercase', fixed && 'overflow-hidden text-ellipsis')}
                >
                  {t('table.no')}
                </th>
              )}
              {columns.map((c) => (
                <th
                  key={c.key}
                  style={c.width ? { width: c.width } : undefined}
                  className={cn(
                    'px-4 py-2.5 text-xs font-medium tracking-wide text-muted-foreground uppercase',
                    // bảng tự co: tiêu đề xuống dòng khi thiếu chỗ thay vì đẩy bảng cuộn ngang; bảng fixed: một dòng, cắt "…"
                    fixed ? 'overflow-hidden text-ellipsis whitespace-nowrap' : 'text-balance',
                    align(c.align),
                    c.headerClassName,
                  )}
                >
                  {c.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {loading &&
              Array.from({ length: 5 }).map((_, i) => (
                <tr key={`sk-${i}`} className="border-b last:border-0">
                  {selectable && <td className={cn('px-4', py)} />}
                  {numbered && (
                    <td className={cn('px-2', py)}>
                      <Skeleton className="mx-auto h-4 w-5" />
                    </td>
                  )}
                  {columns.map((c) => ( // className của cột để cột bị ẩn theo màn hình cũng ẩn ở dòng skeleton
                    <td key={c.key} className={cn('px-4', py, c.className)}>
                      <Skeleton className="h-4 w-full max-w-40" />
                    </td>
                  ))}
                </tr>
              ))}
            {!loading &&
              !error &&
              data.map((row, i) => {
                const id = rowKey(row)
                const selected = selectedIds.includes(id)
                const hint = selectable && lockedHint && !isRowSelectable(row) ? lockedHint(row) : null
                return (
                  <tr
                    key={id}
                    onClick={onRowClick ? () => onRowClick(row) : undefined}
                    className={cn(
                      'border-b transition-colors last:border-0',
                      onRowClick && 'cursor-pointer hover:bg-muted/40',
                      selected && 'bg-accent/50',
                      rowClassName?.(row),
                    )}
                  >
                    {selectable && (
                      <td className={cn('px-4', py)} onClick={(e) => e.stopPropagation()}>
                        {hint ? (
                          <Tooltip content={hint} side="right">
                            <span
                              tabIndex={0}
                              aria-label={typeof hint === 'string' ? hint : undefined}
                              className="grid size-4 cursor-help place-items-center rounded-[5px] text-muted-foreground outline-none focus-visible:ring-[3px] focus-visible:ring-ring"
                            >
                              <Lock className="size-3.5" />
                            </span>
                          </Tooltip>
                        ) : (
                          <Checkbox
                            aria-label={t('table.selectRow')}
                            checked={selected}
                            disabled={!isRowSelectable(row)}
                            onCheckedChange={() => toggleOne(id)}
                          />
                        )}
                      </td>
                    )}
                    {numbered && (
                      <td className={cn('px-2 text-center align-middle text-[13px] tabular text-muted-foreground', py)}>{offset + i + 1}</td>
                    )}
                    {columns.map((c) => (
                      <td key={c.key} className={cn('px-4 align-middle', py, align(c.align), c.className)}>
                        {c.cell(row, i)}
                      </td>
                    ))}
                  </tr>
                )
              })}
          </tbody>
        </table>
      </div>
      {/* Lỗi / trống nằm ngoài <table>: một ô colSpan tính cả cột đang ẩn theo khung (@container) sẽ thêm cột "ma" và bóp các cột còn hiện ở bảng fixed */}
      {!loading && error && <div className="px-4 py-12 text-center text-sm text-danger">{error}</div>}
      {!loading && !error && data.length === 0 && (
        <div className="px-4 py-14">
          {empty ?? (
            <div className="flex flex-col items-center gap-2 text-muted-foreground">
              <span className="grid size-11 place-items-center rounded-full bg-muted">
                <Inbox className="size-5" />
              </span>
              <span className="text-sm">{t('table.empty')}</span>
            </div>
          )}
        </div>
      )}
      {meta && meta.totalItems > 0 && (
        <Pagination meta={meta} onPageChange={onPageChange} onPageSizeChange={onPageSizeChange} />
      )}
    </div>
  )
}

export function Pagination({
  meta,
  onPageChange,
  onPageSizeChange,
  summary,
  pageSizes,
}: {
  meta: PageMeta
  onPageChange?: (p: number) => void
  onPageSizeChange?: (s: number) => void
  /** Thay dòng "Hiển thị a–b / N" (vd Chi tiết nhóm: "… trên N mục (X chuỗi, Y độc lập)"); nhận from / to đã tính. */
  summary?: (range: { from: number; to: number }) => React.ReactNode
  /** Lựa chọn số dòng mỗi trang; mặc định 10 / 20 / 50 / 100 */
  pageSizes?: number[]
}) {
  const { t } = useTranslation()
  const from = meta.currentPage * meta.pageSize + 1
  const to = Math.min(meta.totalItems, from + meta.pageSize - 1)
  const pages = buildPages(meta.currentPage, meta.totalPages)
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 border-t px-4 py-3 text-[13px] text-muted-foreground">
      <span className="tabular">
        {summary ? summary({ from, to }) : t('table.showing', { from: fmtNumber(from), to: fmtNumber(to), total: fmtNumber(meta.totalItems) })}
      </span>
      <div className="flex items-center gap-1">
        {onPageSizeChange && (
          <div className="mr-2 w-28">
            <Select
              size="sm"
              aria-label={t('table.pageSize')}
              value={String(meta.pageSize)}
              onValueChange={(v) => onPageSizeChange(Number(v))}
              options={(pageSizes ?? [10, 20, 50, 100]).map((n) => ({ value: String(n), label: t('table.perPage', { n }) }))}
            />
          </div>
        )}
        <Button
          variant="ghost"
          size="icon-sm"
          aria-label={t('table.prev')}
          disabled={meta.currentPage <= 0}
          onClick={() => onPageChange?.(meta.currentPage - 1)}
        >
          <ChevronLeft />
        </Button>
        {pages.map((p, i) =>
          p === -1 ? (
            <span key={`e${i}`} className="px-1">
              …
            </span>
          ) : (
            <button
              key={p}
              onClick={() => onPageChange?.(p)}
              className={cn(
                'tabular h-8 min-w-8 cursor-pointer rounded-md px-2 text-[13px] transition',
                p === meta.currentPage ? 'bg-accent font-semibold text-accent-foreground' : 'hover:bg-muted',
              )}
            >
              {p + 1}
            </button>
          ),
        )}
        <Button
          variant="ghost"
          size="icon-sm"
          aria-label={t('table.next')}
          disabled={meta.currentPage >= meta.totalPages - 1}
          onClick={() => onPageChange?.(meta.currentPage + 1)}
        >
          <ChevronRight />
        </Button>
      </div>
    </div>
  )
}

function buildPages(current: number, total: number): number[] {
  if (total <= 7) return Array.from({ length: total }, (_, i) => i)
  const set = new Set([0, total - 1, current - 1, current, current + 1].filter((p) => p >= 0 && p < total))
  const sorted = [...set].sort((a, b) => a - b)
  const out: number[] = []
  sorted.forEach((p, i) => {
    if (i > 0 && p - sorted[i - 1] > 1) out.push(-1)
    out.push(p)
  })
  return out
}
