import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { Ban, Copy, CopyPlus, Eye, MoreHorizontal, Pause, Pencil, Play, RotateCcw, Send, Square, Trash2, Unlink } from 'lucide-react'
import type { CampaignStatus, CampaignSummary } from '@/api/types'
import { useCampaignCommand, useDeleteCampaign, useRemoveCampaignFromGroup, type CampaignCommand } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { useMayOperateCampaign } from '@/features/campaign/ownership'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { ConfirmDialog } from '@/components/common/dialogs'
import { notifyFail, notifyOk } from '@/lib/notify'

export const EDITABLE: CampaignStatus[] = ['DRAFT', 'REJECTED']

export type MenuCampaign = Pick<CampaignSummary, 'id' | 'name' | 'status' | 'deletable' | 'createdBy' | 'chain' | 'groupId' | 'rerunSubscribers'>

type Confirm = null | 'cancel' | 'delete' | 'rerun' | 'submitChain' | 'pauseChain' | 'resumeChain' | 'stopChain' | 'cloneChain' | 'removeFromGroup'

/**
 * Các thao tác hợp lệ theo trạng thái (máy trạng thái chiến dịch) và quy tắc chuỗi kế thừa (đặc tả Nhóm chiến dịch mục
 * 4.5, 11.2–11.4): gửi duyệt cả chuỗi; tạm dừng / tiếp tục / dừng chỉ ở gốc; chuỗi đã duyệt không sửa; Nhân bản ở gốc đã
 * gửi duyệt = Nhân bản chuỗi; Xoá mờ khi còn chiến dịch kế thừa phía sau. BE luôn kiểm tra lại.
 */
export function useCampaignOps(c: MenuCampaign, opts: { groupId?: number } = {}) {
  const { t } = useTranslation()
  const can = useCan()
  // Thành viên chỉ sửa / tạm dừng / tiếp tục / huỷ chiến dịch của mình (SRS BR-08.9)
  const own = useMayOperateCampaign()(c.createdBy)
  const cmd = useCampaignCommand()
  const del = useDeleteCampaign()
  const unlink = useRemoveCampaignFromGroup()
  const navigate = useNavigate()
  const [confirm, setConfirm] = React.useState<Confirm>(null)

  const chain = c.chain
  const isRoot = chain?.role === 'ROOT'
  const phase = chain?.phase
  const chainLabel: Record<CampaignCommand, string> = {
    submit: t('notify.action.chainSubmit'),
    pause: t('notify.action.chainPause'),
    resume: t('notify.action.chainResume'),
    cancel: t('notify.action.chainStop'),
    duplicate: t('notify.action.chainClone'),
    rerun: t('notify.action.campaignRerun'),
  }
  const cmdLabel: Record<CampaignCommand, string> = {
    submit: t('notify.action.campaignSubmit'),
    pause: t('notify.action.campaignPause'),
    resume: t('notify.action.campaignResume'),
    cancel: t('notify.action.campaignCancel'),
    duplicate: t('notify.action.campaignDuplicate'),
    rerun: t('notify.action.campaignRerun'),
  }
  const run = (k: CampaignCommand) => {
    // Lệnh ở gốc là thao tác cả chuỗi (gửi duyệt ở mọi chiến dịch của chuỗi cũng vậy)
    const label = chain && (isRoot || k === 'submit') ? chainLabel[k] : cmdLabel[k]
    cmd.mutate(
      { id: c.id, cmd: k },
      {
        onSuccess: (res) => {
          notifyOk(label, k === 'duplicate' || k === 'rerun' ? res.name : c.name)
          if (k === 'rerun') return navigate(`/campaigns/${res.id}/edit`)
          if (k !== 'duplicate') return
          // Nhân bản chuỗi: mở Chi tiết nhóm, tô sáng chuỗi mới (mục 11.3); còn lại mở sửa bản sao
          if (res.chain?.role === 'ROOT' && res.groupId) navigate(`/campaigns/groups/${res.groupId}?highlight=${res.id}`)
          else navigate(`/campaigns/${res.id}/edit`)
        },
        onError: (e) => notifyFail(label, e),
      },
    )
  }

  const s = c.status
  const editableStatus = EDITABLE.includes(s)
  // Chạy lại (BR-08.8): BE chỉ trả rerunSubscribers > 0 khi chiến dịch Hoàn thành / Đã huỷ có thuê bao gửi lỗi
  const rerun = (c.rerunSubscribers ?? 0) > 0 && can('CAMPAIGN_CREATE')
  const ops = chain
    ? {
        // Chuỗi Nháp / Bị từ chối / Đang chờ sửa được (Đang chờ: lưu nháp rút cả chuỗi về Nháp — P-05)
        edit: (phase === 'EDITABLE' || phase === 'PENDING') && can('CAMPAIGN_UPDATE') && own,
        submit: isRoot && phase === 'EDITABLE' && can('CAMPAIGN_SUBMIT'),
        pause: isRoot && phase === 'ACTIVE' && chain.control !== 'PAUSED' && can('CAMPAIGN_UPDATE') && own,
        resume: isRoot && phase === 'ACTIVE' && chain.control === 'PAUSED' && can('CAMPAIGN_UPDATE') && own,
        cancel: isRoot && phase === 'ACTIVE' && can('CAMPAIGN_CANCEL') && own,
        duplicate: (isRoot || phase === 'EDITABLE') && can('CAMPAIGN_CREATE'),
        remove: (phase === 'EDITABLE' || phase === 'FINISHED') && can('CAMPAIGN_DELETE') && (c.deletable || chain.childCount > 0),
        rerun,
      }
    : {
        edit: editableStatus && can('CAMPAIGN_UPDATE') && own,
        submit: editableStatus && can('CAMPAIGN_SUBMIT'),
        pause: s === 'RUNNING' && can('CAMPAIGN_UPDATE') && own,
        resume: s === 'PAUSED' && can('CAMPAIGN_UPDATE') && own,
        cancel: ['SCHEDULED', 'RUNNING', 'PAUSED', 'PENDING_APPROVAL'].includes(s) && can('CAMPAIGN_CANCEL') && own,
        duplicate: can('CAMPAIGN_CREATE'),
        // Chỉ xoá chiến dịch chưa từng chạy — BE tính cờ deletable (Nháp / Bị từ chối / Đã huỷ khi chưa chạy lần nào)
        remove: c.deletable && can('CAMPAIGN_DELETE'),
        rerun,
      }
  /** Xoá mờ: còn chiến dịch kế thừa phía sau (MSG-32) */
  const removeBlocked = !!chain && chain.childCount > 0
  /** Nhân bản ở gốc đã gửi duyệt trở đi = Nhân bản chuỗi (P-04) */
  const cloneChain = isRoot && phase !== 'EDITABLE'
  /** Gỡ khỏi nhóm — chỉ ở Chi tiết nhóm; chiến dịch thuộc chuỗi hiện mờ (mục 3.7) */
  const removeFromGroup = opts.groupId != null && can('CAMPAIGN_UPDATE') && own

  const dialogs = (
    <>
      <ConfirmDialog
        open={confirm === 'cancel'}
        onOpenChange={(o) => !o && setConfirm(null)}
        destructive
        title={t('campaign.ops.cancelTitle')}
        description={t('campaign.ops.cancelDesc', { name: c.name })}
        confirmLabel={t('campaign.ops.cancel')}
        cancelLabel={t('common.close')}
        loading={cmd.isPending}
        onConfirm={() => {
          run('cancel')
          setConfirm(null)
        }}
      />
      <ConfirmDialog
        open={confirm === 'rerun'}
        onOpenChange={(o) => !o && setConfirm(null)}
        title={t('campaign.ops.rerunTitle')}
        description={t('campaign.ops.rerunDesc', { name: c.name, n: c.rerunSubscribers ?? 0 })}
        confirmLabel={t('campaign.ops.rerun')}
        loading={cmd.isPending}
        onConfirm={() => {
          run('rerun')
          setConfirm(null)
        }}
      />
      <ConfirmDialog
        open={confirm === 'delete'}
        onOpenChange={(o) => !o && setConfirm(null)}
        destructive
        title={t('campaign.ops.deleteTitle')}
        description={t('campaign.ops.deleteDesc', { name: c.name })}
        confirmLabel={t('common.delete')}
        loading={del.isPending}
        onConfirm={() =>
          del.mutate(c.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.campaignDelete'), c.name)
              setConfirm(null)
              if (opts.groupId == null) navigate('/campaigns')
            },
            onError: (e) => notifyFail(t('notify.action.campaignDelete'), e),
          })
        }
      />
      {(
        [
          ['submitChain', 'submit', 'chain.p01'],
          ['pauseChain', 'pause', 'chain.p02'],
          ['resumeChain', 'resume', 'chain.p08'],
          ['stopChain', 'cancel', 'chain.p03'],
          ['cloneChain', 'duplicate', 'chain.p04'],
        ] as const
      ).map(([key, k, p]) => (
        <ConfirmDialog
          key={key}
          open={confirm === key}
          onOpenChange={(o) => !o && setConfirm(null)}
          destructive={key === 'stopChain'}
          title={t(`${p}.title`)}
          description={t(`${p}.desc`)}
          confirmLabel={t(`${p}.confirm`)}
          loading={cmd.isPending}
          onConfirm={() => {
            run(k)
            setConfirm(null)
          }}
        />
      ))}
      <ConfirmDialog
        open={confirm === 'removeFromGroup'}
        onOpenChange={(o) => !o && setConfirm(null)}
        destructive
        title={t('group.removeTitle')}
        description={t('group.removeDesc', { name: c.name })}
        confirmLabel={t('group.removeFromGroup')}
        loading={unlink.isPending}
        onConfirm={() =>
          opts.groupId != null &&
          unlink.mutate(
            { groupId: opts.groupId, campaignId: c.id },
            {
              onSuccess: () => {
                notifyOk(t('notify.action.groupRemove'), c.name)
                setConfirm(null)
              },
              onError: (e) => {
                notifyFail(t('notify.action.groupRemove'), e)
                setConfirm(null)
              },
            },
          )
        }
      />
    </>
  )

  /** Lệnh có popup xác nhận chuỗi thì mở popup, còn lại chạy ngay. */
  const trigger = (k: CampaignCommand) => {
    if (chain && k === 'submit') return setConfirm('submitChain')
    if (isRoot && k === 'pause') return setConfirm('pauseChain')
    if (isRoot && k === 'resume') return setConfirm('resumeChain')
    if (isRoot && k === 'cancel') return setConfirm('stopChain')
    if (cloneChain && k === 'duplicate') return setConfirm('cloneChain')
    if (k === 'cancel') return setConfirm('cancel')
    run(k)
  }

  return { ops, run, trigger, setConfirm, dialogs, pending: cmd.isPending, removeBlocked, cloneChain, removeFromGroup, isRoot }
}

/**
 * Menu ⋯ thao tác vòng đời (SRS UniCampaign UC-07/UC-08; đặc tả Nhóm chiến dịch mục 4.5): cùng một menu ở cuối mỗi dòng
 * danh sách, ở Chi tiết nhóm và ở góc phải header trang chi tiết. Thứ tự: Xem thông tin, Chỉnh sửa, Gửi duyệt, Tạm dừng
 * / Tiếp tục, Dừng, Nhân bản (chuỗi), Chạy lại, Huỷ, Xoá, Gỡ khỏi nhóm. Mục nào hiện theo quyền + trạng thái + chuỗi (`useCampaignOps`).
 */
export function CampaignMenu({ c, placement = 'row', groupId }: { c: MenuCampaign; placement?: 'row' | 'header'; groupId?: number }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { ops, trigger, setConfirm, dialogs, pending, removeBlocked, cloneChain, removeFromGroup, isRoot } = useCampaignOps(c, { groupId })
  const row = placement === 'row'
  const inChain = !!c.chain
  // Header không có mục "Xem chi tiết" — không còn thao tác nào thì ẩn luôn nút
  if (!row && !Object.values(ops).some(Boolean)) return null
  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          {row ? (
            <Button variant="ghost" size="icon-sm" aria-label={t('common.actions')} onClick={(e) => e.stopPropagation()}>
              <MoreHorizontal />
            </Button>
          ) : (
            <Button variant="outline" size="icon" aria-label={t('common.actions')} disabled={pending}>
              <MoreHorizontal />
            </Button>
          )}
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" onClick={(e) => e.stopPropagation()}>
          {row && (
            <DropdownMenuItem onSelect={() => navigate(`/campaigns/${c.id}`)}>
              <Eye />
              {t('common.view')}
            </DropdownMenuItem>
          )}
          {ops.edit && (
            <DropdownMenuItem onSelect={() => navigate(`/campaigns/${c.id}/edit${groupId != null ? `?fromGroup=${groupId}` : ''}`)}>
              <Pencil />
              {t('common.edit')}
            </DropdownMenuItem>
          )}
          {ops.submit && (
            <DropdownMenuItem onSelect={() => trigger('submit')}>
              <Send />
              {t('campaign.ops.submit')}
            </DropdownMenuItem>
          )}
          {ops.pause && (
            <DropdownMenuItem onSelect={() => trigger('pause')}>
              <Pause />
              {t('campaign.ops.pause')}
            </DropdownMenuItem>
          )}
          {ops.resume && (
            <DropdownMenuItem onSelect={() => trigger('resume')}>
              <Play />
              {t('campaign.ops.resume')}
            </DropdownMenuItem>
          )}
          {ops.cancel && isRoot && (
            <DropdownMenuItem variant="destructive" onSelect={() => trigger('cancel')}>
              <Square />
              {t('chain.ops.stop')}
            </DropdownMenuItem>
          )}
          {ops.duplicate && (
            <DropdownMenuItem onSelect={() => trigger('duplicate')}>
              {cloneChain ? <CopyPlus /> : <Copy />}
              {cloneChain ? t('chain.ops.clone') : t('campaign.ops.duplicate')}
            </DropdownMenuItem>
          )}
          {ops.rerun && (
            <DropdownMenuItem onSelect={() => setConfirm('rerun')}>
              <RotateCcw />
              {t('campaign.ops.rerun')}
            </DropdownMenuItem>
          )}
          {((ops.cancel && !isRoot) || ops.remove) && <DropdownMenuSeparator />}
          {ops.cancel && !isRoot && (
            <DropdownMenuItem variant="destructive" onSelect={() => setConfirm('cancel')}>
              <Ban />
              {t('campaign.ops.cancel')}
            </DropdownMenuItem>
          )}
          {ops.remove && (
            <DropdownMenuItem variant="destructive" disabled={removeBlocked} onSelect={() => setConfirm('delete')}>
              <Trash2 />
              <span>
                <span className="block">{t('common.delete')}</span>
                {removeBlocked && <span className="block text-xs text-muted-foreground">{t('chain.ops.hasChildren')}</span>}
              </span>
            </DropdownMenuItem>
          )}
          {removeFromGroup && (
            <>
              <DropdownMenuSeparator />
              <DropdownMenuItem variant="destructive" disabled={inChain} onSelect={() => setConfirm('removeFromGroup')}>
                <Unlink />
                <span>
                  <span className="block">{t('group.removeFromGroup')}</span>
                  {inChain && <span className="block text-xs text-muted-foreground">{t('chain.ops.inChain')}</span>}
                </span>
              </DropdownMenuItem>
            </>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
      {dialogs}
    </>
  )
}
