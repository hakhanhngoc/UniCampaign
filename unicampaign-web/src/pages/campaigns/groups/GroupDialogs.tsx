import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { MoreHorizontal, Pencil, Trash2 } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { CampaignGroup } from '@/api/types'
import { useDeleteCampaignGroup, useSaveCampaignGroup } from '@/features/campaign/api'
import { isGroupGone } from '@/features/campaign/chain'
import { useCan } from '@/features/auth/permissions'
import { ConfirmDialog, Field, FormDialog, NoticeDialog } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Input, Textarea } from '@/components/ui/input'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'

export const GROUP_NAME_MAX = 255
export const GROUP_DESC_MAX = 500

/**
 * Popup tạo / sửa nhóm (đặc tả mục 3.4, màn 04–05). Kiểm tra rỗng và độ dài khi bấm nút, trùng tên ở BE (409 hiện dưới
 * ô Tên); sửa ô đang lỗi thì xoá lỗi của ô đó. Sửa mà không đổi gì: đóng, không gọi BE. Chỉ gắn khi mở để form tự làm
 * mới mỗi lần mở.
 */
export function GroupFormDialog({
  open,
  onOpenChange,
  group,
  onSaved,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  /** Có = sửa; null = tạo */
  group?: CampaignGroup | null
  onSaved?: (g: CampaignGroup) => void
}) {
  if (!open) return null
  return <GroupForm onOpenChange={onOpenChange} group={group ?? null} onSaved={onSaved} />
}

function GroupForm({ onOpenChange, group, onSaved }: { onOpenChange: (o: boolean) => void; group: CampaignGroup | null; onSaved?: (g: CampaignGroup) => void }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const save = useSaveCampaignGroup()
  const [name, setName] = React.useState(group?.name ?? '')
  const [description, setDescription] = React.useState(group?.description ?? '')
  const [nameErr, setNameErr] = React.useState<string | null>(null)
  const [descErr, setDescErr] = React.useState<string | null>(null)
  const action = group ? t('notify.action.groupUpdate') : t('notify.action.groupCreate')

  const submit = () => {
    const n = name.trim()
    const d = description.trim()
    let bad = false
    if (!n) {
      setNameErr(t('group.form.nameRequired'))
      bad = true
    } else if (n.length > GROUP_NAME_MAX) {
      setNameErr(t('group.form.nameLength'))
      bad = true
    }
    if (d.length > GROUP_DESC_MAX) {
      setDescErr(t('group.form.descriptionLength'))
      bad = true
    }
    if (bad) return
    if (group && n === group.name && d === (group.description ?? '')) return onOpenChange(false)
    save.mutate(
      { id: group?.id, name: n, description: d || null },
      {
        onSuccess: (g) => {
          notifyOk(action, g.name)
          onOpenChange(false)
          onSaved?.(g)
        },
        onError: (e) => {
          if (e instanceof ApiError && e.statusCode === 'GROUP_NAME_DUPLICATE') setNameErr(e.message)
          notifyFail(action, e)
          if (isGroupGone(e)) {
            onOpenChange(false)
            navigate('/campaigns?tab=groups')
          }
        },
      },
    )
  }

  return (
    <FormDialog
      open
      onOpenChange={onOpenChange}
      title={group ? t('group.form.editTitle') : t('group.form.createTitle')}
      submitLabel={group ? t('common.saveChanges') : t('group.form.createTitle')}
      loading={save.isPending}
      onSubmit={submit}
    >
      <Field label={t('group.form.name')} required error={nameErr} htmlFor="group-name">
        <Input
          id="group-name"
          value={name}
          autoFocus
          aria-invalid={!!nameErr}
          placeholder={t('group.form.namePh')}
          onChange={(e) => {
            setName(e.target.value)
            setNameErr(null)
          }}
        />
      </Field>
      <Field
        label={t('group.form.description')}
        error={descErr}
        htmlFor="group-desc"
        hint={<span className="tabular">{`${description.length}/${GROUP_DESC_MAX}`}</span>}
      >
        <Textarea
          id="group-desc"
          rows={3}
          value={description}
          aria-invalid={!!descErr}
          placeholder={t('group.form.descriptionPh')}
          onChange={(e) => {
            setDescription(e.target.value)
            setDescErr(null)
          }}
        />
      </Field>
      {descErr && <p className="-mt-2 text-right text-xs text-muted-foreground tabular">{`${description.length}/${GROUP_DESC_MAX}`}</p>}
    </FormDialog>
  )
}

/**
 * Xoá nhóm (đặc tả mục 3.5, màn 06): còn chuỗi chưa kết thúc → P-07, không xoá; còn lại hỏi xác nhận, nêu số chiến
 * dịch sẽ về "Chưa thuộc nhóm". BE kiểm tra lại: 409 GROUP_HAS_ACTIVE_CHAIN thì chuyển sang P-07.
 */
export function DeleteGroupDialog({
  group,
  open,
  onOpenChange,
  onDeleted,
}: {
  group: CampaignGroup
  open: boolean
  onOpenChange: (o: boolean) => void
  onDeleted?: () => void
}) {
  const { t } = useTranslation()
  const del = useDeleteCampaignGroup()
  const [blocked, setBlocked] = React.useState(false)
  const showBlocked = open && (group.hasActiveChain || blocked)
  const close = (o: boolean) => {
    if (!o) setBlocked(false)
    onOpenChange(o)
  }
  return (
    <>
      <NoticeDialog open={showBlocked} onOpenChange={close} title={t('group.delete.blockedTitle')} description={t('group.delete.blockedDesc')} />
      <ConfirmDialog
        open={open && !showBlocked}
        onOpenChange={close}
        destructive
        title={t('group.delete.title')}
        description={
          group.campaignCount > 0
            ? t('group.delete.desc', { name: group.name, n: fmtNumber(group.campaignCount) })
            : t('group.delete.descEmpty', { name: group.name })
        }
        confirmLabel={t('common.delete')}
        loading={del.isPending}
        onConfirm={() =>
          del.mutate(group.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.groupDelete'), group.name)
              close(false)
              onDeleted?.()
            },
            onError: (e) => {
              if (e instanceof ApiError && e.statusCode === 'GROUP_HAS_ACTIVE_CHAIN') return setBlocked(true)
              notifyFail(t('notify.action.groupDelete'), e)
              if (isGroupGone(e)) {
                close(false)
                onDeleted?.()
              }
            },
          })
        }
      />
    </>
  )
}

/** Menu ⋮ của nhóm: Chỉnh sửa (CAMPAIGN_UPDATE) / Xoá nhóm (CAMPAIGN_DELETE) — ở tab Nhóm và khối Thông tin nhóm. */
export function GroupMenu({ group, onDeleted, placement = 'row' }: { group: CampaignGroup; onDeleted?: () => void; placement?: 'row' | 'card' }) {
  const { t } = useTranslation()
  const can = useCan()
  const [edit, setEdit] = React.useState(false)
  const [remove, setRemove] = React.useState(false)
  if (!can('CAMPAIGN_UPDATE') && !can('CAMPAIGN_DELETE')) return null
  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant={placement === 'row' ? 'ghost' : 'outline'} size={placement === 'row' ? 'icon-sm' : 'icon'} aria-label={t('common.actions')} onClick={(e) => e.stopPropagation()}>
            <MoreHorizontal />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" onClick={(e) => e.stopPropagation()}>
          {can('CAMPAIGN_UPDATE') && (
            <DropdownMenuItem onSelect={() => setEdit(true)}>
              <Pencil />
              {t('common.edit')}
            </DropdownMenuItem>
          )}
          {can('CAMPAIGN_DELETE') && (
            <DropdownMenuItem variant="destructive" onSelect={() => setRemove(true)}>
              <Trash2 />
              {placement === 'row' ? t('common.delete') : t('group.deleteGroup')}
            </DropdownMenuItem>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
      <GroupFormDialog open={edit} onOpenChange={setEdit} group={group} />
      <DeleteGroupDialog group={group} open={remove} onOpenChange={setRemove} onDeleted={onDeleted} />
    </>
  )
}
