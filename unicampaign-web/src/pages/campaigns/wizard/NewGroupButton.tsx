import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Plus } from 'lucide-react'
import { errorMessage } from '@/api/client'
import { useCreateCampaignGroup } from '@/features/campaign/api'
import { Field, FormDialog } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { notifyFail, notifyOk } from '@/lib/notify'

/**
 * Tạo nhóm chiến dịch. Mặc định là nút "+" cạnh ô chọn nhóm trong wizard (tạo xong chọn luôn qua `onCreated`);
 * truyền `label` để thành nút có chữ, như ở tab Nhóm chiến dịch của màn Chiến dịch.
 */
export function NewGroupButton({ onCreated, label, className }: { onCreated?: (id: number) => void; label?: string; className?: string }) {
  const { t } = useTranslation()
  const create = useCreateCampaignGroup()
  const [open, setOpen] = React.useState(false)
  const [name, setName] = React.useState('')
  const [err, setErr] = React.useState<string | null>(null)

  const submit = () => {
    if (!name.trim()) return setErr(t('campaign.wizard.newGroupRequired'))
    create.mutate(name.trim(), {
      onSuccess: (g) => {
        notifyOk(t('notify.action.groupCreate'), g.name)
        onCreated?.(g.id)
        setOpen(false)
      },
      onError: (e) => {
        setErr(errorMessage(e))
        notifyFail(t('notify.action.groupCreate'), e)
      },
    })
  }

  return (
    <>
      <Button
        type="button"
        variant="outline"
        size={label ? 'default' : 'icon'}
        className={className}
        aria-label={label ? undefined : t('campaign.wizard.newGroup')}
        title={label ? undefined : t('campaign.wizard.newGroup')}
        onClick={() => {
          setName('')
          setErr(null)
          setOpen(true)
        }}
      >
        <Plus />
        {label}
      </Button>
      <FormDialog open={open} onOpenChange={setOpen} title={t('campaign.wizard.newGroup')} loading={create.isPending} onSubmit={submit}>
        <Field label={t('campaign.wizard.newGroupName')} required>
          <Input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} autoFocus />
        </Field>
        {err && <p className="rounded-lg border border-danger/20 bg-danger-soft px-3 py-2 text-sm text-danger">{err}</p>}
      </FormDialog>
    </>
  )
}
