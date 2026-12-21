import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { ChevronLeft, ChevronRight, Megaphone } from 'lucide-react'
import type { CampaignStatus, CampaignSummary } from '@/api/types'
import { useAddCampaignsToGroup, useGroupCandidates } from '@/features/campaign/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/EmptyState'
import { CampaignStatusBadge, CampaignTile } from '@/components/common/status'
import { Button } from '@/components/ui/button'
import { Select } from '@/components/ui/select'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { fmtDate, fmtNumber, fmtTime } from '@/lib/format'
import { notifyFail, notifyOk, notifyPartial } from '@/lib/notify'
import { StatusMultiFilter } from '../filters'
import { isGroupGone } from '@/features/campaign/chain'

/** Tối đa mỗi lần thêm (MSG-22) */
const MAX = 100

/**
 * Popup "Thêm chiến dịch có sẵn vào nhóm" (đặc tả mục 3.6, màn 09–10): chỉ chiến dịch chưa thuộc nhóm nào và không thuộc
 * chuỗi kế thừa, mọi trạng thái. Lựa chọn giữ qua trang / tìm / lọc, tối đa 100. Gắn khi mở để mỗi lần mở bắt đầu trống.
 */
export function AddExistingDialog({ open, onOpenChange, groupId, groupName }: { open: boolean; onOpenChange: (o: boolean) => void; groupId: number; groupName: string }) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      {open && <AddExistingBody onOpenChange={onOpenChange} groupId={groupId} groupName={groupName} />}
    </Dialog>
  )
}

function AddExistingBody({ onOpenChange, groupId, groupName }: { onOpenChange: (o: boolean) => void; groupId: number; groupName: string }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [query, setQuery] = React.useState('')
  const [statuses, setStatuses] = React.useState<CampaignStatus[]>([])
  const [page, setPage] = React.useState(0)
  const [size, setSize] = React.useState(10)
  const [selected, setSelected] = React.useState<(string | number)[]>([])
  const list = useGroupCandidates(groupId, { page, size, query, status: statuses.join(',') })
  const add = useAddCampaignsToGroup()
  const action = t('notify.action.groupAdd')
  // Không còn chiến dịch nào ngoài nhóm (MSG-16): khoá ô tìm, bộ lọc và nút Thêm
  const none = !query && !statuses.length && list.data?.meta.totalItems === 0

  const onSelection = (ids: (string | number)[]) => {
    if (ids.length > MAX) return notifyFail(action, t('group.add.max'))
    setSelected(ids)
  }
  const submit = () => {
    if (!selected.length) return notifyFail(action, t('group.add.pickOne'))
    add.mutate(
      { groupId, campaignIds: selected.map(Number) },
      {
        onSuccess: (r) => {
          if (r.added === 0) {
            setSelected([])
            return notifyFail(action, t('group.add.noneAdded'))
          }
          if (r.skipped > 0) notifyPartial(action, t('group.add.partial', { added: fmtNumber(r.added), requested: fmtNumber(r.requested), skipped: fmtNumber(r.skipped) }))
          else notifyOk(action, groupName)
          onOpenChange(false)
        },
        onError: (e) => {
          notifyFail(action, e)
          if (isGroupGone(e)) {
            onOpenChange(false)
            navigate('/campaigns?tab=groups')
          }
        },
      },
    )
  }

  const columns: Column<CampaignSummary>[] = [
    {
      key: 'name',
      header: t('campaign.col.name'),
      cell: (c) => (
        <div className="flex min-w-0 items-center gap-2.5">
          <CampaignTile c={c} />
          <div className="min-w-0">
            <div className="truncate font-medium" title={c.name}>
              {c.name}
            </div>
            <div className="truncate font-mono text-xs text-muted-foreground">{c.code}</div>
          </div>
        </div>
      ),
    },
    {
      key: 'segment',
      header: t('campaign.col.segment'),
      width: '150px',
      cell: (c) => (
        <div className="truncate text-[13px]" title={c.segmentName ?? undefined}>
          {c.segmentName ?? '—'}
        </div>
      ),
    },
    { key: 'status', header: t('common.status'), width: '136px', cell: (c) => <CampaignStatusBadge status={c.status} className="max-w-full whitespace-normal" /> },
    { key: 'start', header: t('campaign.col.start'), width: '100px', cell: (c) => <DateCell v={c.startAt} /> },
    { key: 'end', header: t('campaign.col.end'), width: '100px', cell: (c) => <DateCell v={c.endAt} /> },
    { key: 'createdAt', header: t('campaign.col.createdAt'), width: '100px', cell: (c) => <DateCell v={c.createdAt} /> },
  ]

  return (
    <DialogContent className="flex max-h-[90vh] max-w-5xl flex-col">
      <DialogHeader>
        <DialogTitle>{t('group.add.title')}</DialogTitle>
        <DialogDescription>{t('group.add.desc', { name: groupName })}</DialogDescription>
      </DialogHeader>
      <div className="min-h-0 flex-1 overflow-y-auto">
        <DataTable
          fixed
          dense
          numbered={false}
          toolbar={
            <>
              <div className={none ? 'pointer-events-none opacity-50' : undefined}>
                <SearchInput
                  value={query}
                  onChange={(v) => {
                    setQuery(v)
                    setPage(0)
                  }}
                  placeholder={t('campaign.searchCodePh')}
                />
              </div>
              <StatusMultiFilter
                className="ml-auto w-48"
                disabled={none}
                value={statuses}
                onChange={(v) => {
                  setStatuses(v)
                  setPage(0)
                }}
              />
            </>
          }
          columns={columns}
          rows={list.data?.items}
          rowKey={(c) => c.id}
          loading={list.isLoading}
          selectable
          selectedIds={selected}
          onSelectionChange={onSelection}
          rowClassName={(c) => (selected.includes(c.id) ? 'bg-accent/60' : undefined)}
          empty={<EmptyState icon={<Megaphone />} title={none ? t('group.add.none') : t('campaign.noMatch')} />}
        />
      </div>
      <DialogFooter className="flex-wrap items-center gap-3 sm:justify-between">
        <span className="text-sm font-medium tabular">{t('group.add.selected', { n: fmtNumber(selected.length) })}</span>
        <div className="flex flex-wrap items-center gap-2">
          {list.data?.meta && list.data.meta.totalItems > 0 && (
            <CompactPager
              page={list.data.meta.currentPage}
              totalPages={list.data.meta.totalPages}
              size={size}
              onPage={setPage}
              onSize={(s) => {
                setSize(s)
                setPage(0)
              }}
            />
          )}
          <Button variant="outline" onClick={() => onOpenChange(false)} disabled={add.isPending}>
            {t('common.cancel')}
          </Button>
          <Button onClick={submit} loading={add.isPending} disabled={none}>
            {t('group.add.submit')}
          </Button>
        </div>
      </DialogFooter>
    </DialogContent>
  )
}

function DateCell({ v }: { v: string | null }) {
  return (
    <div className="text-[13px] whitespace-nowrap tabular text-foreground/80">
      {fmtDate(v)}
      {v && <div className="text-xs text-muted-foreground">{fmtTime(v)}</div>}
    </div>
  )
}

/** Phân trang rút gọn ở chân popup: ‹ trang/tổng › + số dòng 10 / 20 / 50 (đặc tả mục 3.6, 3.9). */
function CompactPager({ page, totalPages, size, onPage, onSize }: { page: number; totalPages: number; size: number; onPage: (p: number) => void; onSize: (s: number) => void }) {
  const { t } = useTranslation()
  return (
    <div className="flex items-center gap-1 text-[13px] text-muted-foreground">
      <div className="w-28">
        <Select
          size="sm"
          aria-label={t('table.pageSize')}
          value={String(size)}
          onValueChange={(v) => onSize(Number(v))}
          options={[10, 20, 50].map((n) => ({ value: String(n), label: t('table.perPage', { n }) }))}
        />
      </div>
      <Button variant="ghost" size="icon-sm" aria-label={t('table.prev')} disabled={page <= 0} onClick={() => onPage(page - 1)}>
        <ChevronLeft />
      </Button>
      <span className="tabular">
        {page + 1}/{Math.max(1, totalPages)}
      </span>
      <Button variant="ghost" size="icon-sm" aria-label={t('table.next')} disabled={page >= totalPages - 1} onClick={() => onPage(page + 1)}>
        <ChevronRight />
      </Button>
    </div>
  )
}
