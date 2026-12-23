import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { Database, DatabaseZap, FileSpreadsheet, Lock, Plus, Sparkles, SquareMinus, Trash2, UsersRound, Zap } from 'lucide-react'
import { SEGMENT_FILTER_TYPES, type Segment, type SegmentStatus, type SegmentType } from '@/api/types'
import { useDeleteSegments, useSegments } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { SegmentStatusBadge } from '@/components/common/status'
import { ConfirmDialog } from '@/components/common/dialogs'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { Select } from '@/components/ui/select'
import { Tooltip } from '@/components/ui/misc'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk, notifyPartial } from '@/lib/notify'
import { SegmentMenu } from './segmentActions'
import { cn } from '@/lib/utils'

export const SEGMENT_ICON: Record<SegmentType, typeof Database> = { QUERY: Database, FILE: FileSpreadsheet, SUBTRACT: SquareMinus, AUDIENCE: DatabaseZap, EVENT: Zap, CAMPAIGN_OUTCOME: Sparkles }

export default function SegmentsPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const can = useCan()
  const [sp] = useSearchParams()
  const [page, setPage] = React.useState(0)
  const [query, setQuery] = React.useState('')
  const [type, setType] = React.useState('')
  const [status, setStatus] = React.useState('')
  const [selected, setSelected] = React.useState<(string | number)[]>([])
  const [confirm, setConfirm] = React.useState(false)
  const list = useSegments({ page, size: 10, query, type, status })
  const del = useDeleteSegments()
  // Tệp đã được chiến dịch dùng (mọi trạng thái) không xoá được (SRS BR-10.1): ô chọn hiện ổ khoá + lý do, "Chọn tất cả" bỏ qua chúng
  const deletable = (s: Segment) => s.referencedBy === 0
  const lockedOnPage = (list.data?.items ?? []).filter((s) => !deletable(s)).length
  // Đổi filter → về trang đầu + bỏ lựa chọn (quy ước bulk-delete); đổi trang chỉ bỏ lựa chọn
  const refilter = (fn: () => void) => {
    fn()
    setPage(0)
    setSelected([])
  }

  // Bảng table-fixed như màn Phê duyệt: tên / mô tả quá dài bị cắt "…" (di chuột xem đủ) thay vì kéo giãn bảng; khung hẹp ẩn
  // bớt cột phụ (container query theo độ rộng bảng)
  const SHOW = {
    created: 'hidden @min-[1040px]:table-cell',
    used: 'hidden @min-[900px]:table-cell',
    type: 'hidden @min-[760px]:table-cell',
    count: 'hidden @min-[620px]:table-cell',
  }
  const WRAP = 'whitespace-normal'
  const columns: Column<Segment>[] = [
    {
      key: 'name',
      header: t('segment.name'),
      cell: (s) => {
        const I = SEGMENT_ICON[s.type]
        const sub = s.description ?? s.fileName ?? '—'
        return (
          <div className="flex min-w-0 items-center gap-3">
            <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-accent text-brand-600">
              <I className="size-4" />
            </span>
            <div className="min-w-0 flex-1">
              <div className="truncate font-medium" title={s.name}>
                {s.name}
              </div>
              <div className="truncate text-xs text-muted-foreground" title={sub}>
                {sub}
              </div>
            </div>
          </div>
        )
      },
    },
    {
      key: 'type',
      header: t('segment.type'),
      width: '176px',
      headerClassName: SHOW.type,
      className: SHOW.type,
      cell: (s) => (
        <div className="truncate text-[13px]" title={t(`segmentType.${s.type}`)}>
          {t(`segmentType.${s.type}`)}
        </div>
      ),
    },
    {
      key: 'count',
      header: t('segment.count'),
      align: 'right',
      width: '120px',
      headerClassName: cn(SHOW.count, WRAP),
      className: SHOW.count,
      cell: (s) => <span className="font-medium whitespace-nowrap tabular">{s.status === 'BUILDING' ? '…' : fmtNumber(s.totalUsers)}</span>,
    },
    {
      key: 'status',
      header: t('common.status'),
      width: '128px',
      // Thất bại: tooltip tóm tắt lý do lỗi (SRS UC-10 dòng 8)
      cell: (s) =>
        s.status === 'FAILED' ? (
          <Tooltip content={s.errorMessage || t('segment.failedNoReason')}>
            <span tabIndex={0} className="inline-flex cursor-help rounded-full outline-none focus-visible:ring-2 focus-visible:ring-ring">
              <SegmentStatusBadge status={s.status} />
            </span>
          </Tooltip>
        ) : (
          <SegmentStatusBadge status={s.status} />
        ),
    },
    {
      key: 'used',
      header: t('segment.usedBy'),
      align: 'right',
      width: '104px',
      headerClassName: cn(SHOW.used, WRAP),
      className: SHOW.used,
      cell: (s) => <span className="text-[13px] tabular">{s.referencedBy}</span>,
    },
    {
      key: 'created',
      header: t('common.createdAt'),
      width: '156px',
      headerClassName: SHOW.created,
      className: SHOW.created,
      cell: (s) => (
        <div className="min-w-0 text-[13px] tabular text-foreground/80">
          <div className="truncate">{fmtDateTime(s.createdAt)}</div>
          <div className="truncate text-xs text-muted-foreground" title={s.createdBy ?? undefined}>
            {s.createdBy}
          </div>
        </div>
      ),
    },
    { key: 'actions', header: '', align: 'right', width: '64px', cell: (s) => <SegmentMenu s={s} /> },
  ]

  // Link cũ /segments?create=1 (trước khi tạo tệp thành trang riêng) → trang tạo tệp
  if (sp.get('create') === '1') return <Navigate to="/segments/new" replace />

  return (
    <>
      <PageHeader
        icon={<UsersRound />}
        title={t('nav.segments')}
        description={t('segment.desc')}
        actions={
          can('SEGMENT_MANAGE') && (
            <Button onClick={() => navigate('/segments/new')}>
              <Plus />
              {t('segment.create')}
            </Button>
          )
        }
      />
      <DataTable
        className="@container"
        fixed
        toolbar={
          selected.length > 0 ? (
            <>
              <span className="text-sm font-medium">{t('table.selected', { n: selected.length })}</span>
              <Button variant="ghost" size="sm" onClick={() => setSelected([])}>
                {t('common.clear')}
              </Button>
              {lockedOnPage > 0 && (
                <span className="inline-flex items-center gap-1.5 text-xs text-muted-foreground">
                  <Lock className="size-3.5 shrink-0" />
                  {t('segment.lockedSkipped', { count: lockedOnPage })}
                </span>
              )}
              <Button variant="destructive" size="sm" className="ml-auto" onClick={() => setConfirm(true)}>
                <Trash2 />
                {t('common.delete')}
              </Button>
            </>
          ) : (
            <>
              <SearchInput value={query} onChange={(v) => refilter(() => setQuery(v))} placeholder={t('segment.searchPh')} />
              <div className="ml-auto flex gap-2">
                <Select className="w-44" value={type} onValueChange={(v) => refilter(() => setType(v))} allLabel={t('segment.allTypes')} options={SEGMENT_FILTER_TYPES.map((x) => ({ value: x, label: t(`segmentType.${x}`) }))} />
                <Select className="w-40" value={status} onValueChange={(v) => refilter(() => setStatus(v))} allLabel={t('common.allStatus')} options={(['BUILDING', 'READY', 'FAILED', 'ARCHIVED'] as SegmentStatus[]).map((x) => ({ value: x, label: t(`segmentStatus.${x}`) }))} />
              </div>
            </>
          )
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(s) => s.id}
        loading={list.isLoading}
        meta={list.data?.meta}
        onPageChange={(p) => {
          setPage(p)
          setSelected([])
        }}
        onRowClick={(s) => navigate(`/segments/${s.id}`)}
        selectable={can('SEGMENT_MANAGE')}
        selectedIds={selected}
        onSelectionChange={setSelected}
        isRowSelectable={deletable}
        lockedHint={(s) => t('segment.lockedHint', { count: s.referencedBy })}
        empty={<EmptyState icon={<UsersRound />} title={t('segment.emptyTitle')} description={t('segment.emptyDesc')} />}
      />
      <ConfirmDialog
        open={confirm}
        onOpenChange={setConfirm}
        destructive
        title={t('segment.deleteTitle', { n: selected.length })}
        description={t('segment.deleteDesc')}
        confirmLabel={t('common.delete')}
        loading={del.isPending}
        onConfirm={() =>
          del.mutate(selected as number[], {
            onSuccess: (r) => {
              const action = t('notify.action.segmentDelete')
              const reasons = [...new Set(r.failed.map((x) => x.reason).filter(Boolean))].join('; ') || t('bulk.inUse')
              if (!r.failed.length) notifyOk(action, t('bulk.done', { n: r.deleted }))
              else if (!r.deleted) notifyFail(action, reasons)
              else notifyPartial(action, `${t('bulk.partial', { ok: r.deleted, fail: r.failed.length })} ${t('notify.reason', { reason: reasons })}`)
              setSelected([])
              setConfirm(false)
            },
            onError: (e) => notifyFail(t('notify.action.segmentDelete'), e),
          })
        }
      />
    </>
  )
}
