import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { Ban, Copy, Eye, MoreHorizontal, Pause, Pencil, Play, Send, Trash2 } from 'lucide-react'
import type { CampaignStatus, CampaignSummary } from '@/api/types'
import { useCampaignCommand, useDeleteCampaign, type CampaignCommand } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { useMayOperateCampaign } from '@/features/campaign/ownership'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { ConfirmDialog } from '@/components/common/dialogs'
import { notifyFail, notifyOk } from '@/lib/notify'

export const EDITABLE: CampaignStatus[] = ['DRAFT', 'REJECTED']

/** Các thao tác hợp lệ theo trạng thái (máy trạng thái chiến dịch). */
export function useCampaignOps(c: Pick<CampaignSummary, 'id' | 'name' | 'status' | 'deletable' | 'createdBy'>) {
  const { t } = useTranslation()
  const can = useCan()
  // Thành viên chỉ sửa / tạm dừng / tiếp tục / huỷ chiến dịch của mình (SRS BR-08.9)
  const own = useMayOperateCampaign()(c.createdBy)
  const cmd = useCampaignCommand()
  const del = useDeleteCampaign()
  const navigate = useNavigate()
  const [confirm, setConfirm] = React.useState<null | 'cancel' | 'delete'>(null)

  const cmdLabel: Record<CampaignCommand, string> = {
    submit: t('notify.action.campaignSubmit'),
    pause: t('notify.action.campaignPause'),
    resume: t('notify.action.campaignResume'),
    cancel: t('notify.action.campaignCancel'),
    duplicate: t('notify.action.campaignDuplicate'),
  }
  const run = (k: CampaignCommand) =>
    cmd.mutate(
      { id: c.id, cmd: k },
      {
        onSuccess: (res) => {
          notifyOk(cmdLabel[k], k === 'duplicate' ? res.name : c.name)
          if (k === 'duplicate') navigate(`/campaigns/${res.id}/edit`)
        },
        onError: (e) => notifyFail(cmdLabel[k], e),
      },
    )

  const s = c.status
  const ops = {
    edit: EDITABLE.includes(s) && can('CAMPAIGN_UPDATE') && own,
    submit: EDITABLE.includes(s) && can('CAMPAIGN_SUBMIT'),
    pause: s === 'RUNNING' && can('CAMPAIGN_UPDATE') && own,
    resume: s === 'PAUSED' && can('CAMPAIGN_UPDATE') && own,
    cancel: ['SCHEDULED', 'RUNNING', 'PAUSED', 'PENDING_APPROVAL'].includes(s) && can('CAMPAIGN_CANCEL') && own,
    duplicate: can('CAMPAIGN_CREATE'),
    // Chỉ xoá chiến dịch chưa từng chạy — BE tính cờ deletable (Nháp / Bị từ chối / Đã huỷ khi chưa chạy lần nào)
    remove: c.deletable && can('CAMPAIGN_DELETE'),
  }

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
              navigate('/campaigns')
            },
            onError: (e) => notifyFail(t('notify.action.campaignDelete'), e),
          })
        }
      />
    </>
  )

  return { ops, run, setConfirm, dialogs, pending: cmd.isPending }
}

/**
 * Menu ⋯ thao tác vòng đời (SRS UniCampaign UC-07/UC-08, dòng 523, 572): cùng một menu ở cuối mỗi dòng danh sách và ở góc
 * phải header trang chi tiết. Thứ tự theo SRS: Chỉnh sửa, Gửi duyệt, Tạm dừng, Tiếp tục, Nhân bản, Huỷ chiến dịch, Xoá
 * (dòng danh sách có thêm "Xem chi tiết" ở đầu). Mục nào hiện vẫn theo quyền + trạng thái (`useCampaignOps`).
 */
export function CampaignMenu({ c, placement = 'row' }: { c: Pick<CampaignSummary, 'id' | 'name' | 'status' | 'deletable' | 'createdBy'>; placement?: 'row' | 'header' }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { ops, run, setConfirm, dialogs, pending } = useCampaignOps(c)
  const row = placement === 'row'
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
            <DropdownMenuItem onSelect={() => navigate(`/campaigns/${c.id}/edit`)}>
              <Pencil />
              {t('common.edit')}
            </DropdownMenuItem>
          )}
          {ops.submit && (
            <DropdownMenuItem onSelect={() => run('submit')}>
              <Send />
              {t('campaign.ops.submit')}
            </DropdownMenuItem>
          )}
          {ops.pause && (
            <DropdownMenuItem onSelect={() => run('pause')}>
              <Pause />
              {t('campaign.ops.pause')}
            </DropdownMenuItem>
          )}
          {ops.resume && (
            <DropdownMenuItem onSelect={() => run('resume')}>
              <Play />
              {t('campaign.ops.resume')}
            </DropdownMenuItem>
          )}
          {ops.duplicate && (
            <DropdownMenuItem onSelect={() => run('duplicate')}>
              <Copy />
              {t('campaign.ops.duplicate')}
            </DropdownMenuItem>
          )}
          {(ops.cancel || ops.remove) && <DropdownMenuSeparator />}
          {ops.cancel && (
            <DropdownMenuItem variant="destructive" onSelect={() => setConfirm('cancel')}>
              <Ban />
              {t('campaign.ops.cancel')}
            </DropdownMenuItem>
          )}
          {ops.remove && (
            <DropdownMenuItem variant="destructive" onSelect={() => setConfirm('delete')}>
              <Trash2 />
              {t('common.delete')}
            </DropdownMenuItem>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
      {dialogs}
    </>
  )
}
