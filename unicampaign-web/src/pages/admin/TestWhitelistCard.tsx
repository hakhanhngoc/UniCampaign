import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Pencil, Plus, ShieldCheck, Trash2 } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { TestWhitelistEntry } from '@/api/types'
import { useDeleteTestWhitelist, useSaveTestWhitelist, useTestWhitelist } from '@/features/campaign/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { ConfirmDialog, Field, FormDialog } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Switch } from '@/components/ui/misc'
import { fmtDateTime } from '@/lib/format'
import { normalizeIsdn } from '@/lib/validation'
import { notifyFail, notifyOk } from '@/lib/notify'

/**
 * Whitelist số nội bộ nhận tin bắn thử (SRS BR-06.17, UC-21 tab Chính sách gửi chung). Một danh sách chung cho cả hệ thống,
 * chỉ SUPER_ADMIN vào được trang này. Bắn thử chiến dịch chỉ tới số đang bật (BE 400 TEST_ISDN_NOT_ALLOWED).
 */
export function TestWhitelistCard() {
  const { t } = useTranslation()
  const list = useTestWhitelist()
  const save = useSaveTestWhitelist()
  const del = useDeleteTestWhitelist()

  // Dialog: target giữ lại khi đóng để nội dung không biến mất giữa animation; seq đổi mỗi lần mở để form khởi tạo lại
  const [formOpen, setFormOpen] = React.useState(false)
  const [target, setTarget] = React.useState<TestWhitelistEntry | null>(null)
  const [seq, setSeq] = React.useState(0)
  const openForm = (e: TestWhitelistEntry | null) => {
    setTarget(e)
    setSeq((n) => n + 1)
    setFormOpen(true)
  }

  const [toDelete, setToDelete] = React.useState<TestWhitelistEntry | null>(null)
  const [deleteOpen, setDeleteOpen] = React.useState(false)

  const toggle = (e: TestWhitelistEntry, enabled: boolean) => {
    const action = enabled ? t('notify.action.whitelistEnable') : t('notify.action.whitelistDisable')
    save.mutate(
      { id: e.id, body: { isdn: e.isdn, note: e.note, enabled } },
      { onSuccess: (r) => notifyOk(action, r.isdn), onError: (err) => notifyFail(action, err) },
    )
  }

  const stop = (e: React.SyntheticEvent) => e.stopPropagation()
  const columns: Column<TestWhitelistEntry>[] = [
    { key: 'isdn', header: t('whitelist.col.isdn'), width: '176px', cell: (e) => <div className="truncate font-mono text-sm font-semibold" title={e.isdn}>{e.isdn}</div> },
    {
      key: 'note',
      header: t('whitelist.col.note'),
      cell: (e) => (
        <div className="truncate text-sm text-muted-foreground" title={e.note ?? undefined}>
          {e.note ?? '—'}
        </div>
      ),
    },
    {
      key: 'updated',
      header: t('whitelist.col.updated'),
      width: '160px',
      cell: (e) => (
        <div className="min-w-0 text-sm whitespace-nowrap">
          <div className="truncate tabular">{fmtDateTime(e.updatedAt ?? e.createdAt)}</div>
          <div className="truncate text-xs text-muted-foreground" title={e.updatedBy ?? e.createdBy ?? undefined}>{e.updatedBy ?? e.createdBy ?? '—'}</div>
        </div>
      ),
    },
    {
      key: 'enabled',
      header: t('whitelist.col.enabled'),
      align: 'center',
      width: '96px',
      cell: (e) => (
        <span onClick={stop} onKeyDown={stop} className="inline-flex">
          <Switch
            checked={e.enabled}
            disabled={save.isPending && save.variables?.id === e.id}
            onCheckedChange={(v) => toggle(e, v)}
            aria-label={`${t('whitelist.col.enabled')} ${e.isdn}`}
          />
        </span>
      ),
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '96px',
      cell: (e) => (
        <div className="flex justify-end gap-1" onClick={stop} onKeyDown={stop}>
          <Button size="icon-sm" variant="ghost" onClick={() => openForm(e)} aria-label={`${t('common.edit')} ${e.isdn}`} title={t('common.edit')}>
            <Pencil />
          </Button>
          <Button
            size="icon-sm"
            variant="ghost"
            className="text-muted-foreground hover:text-danger"
            onClick={() => {
              setToDelete(e)
              setDeleteOpen(true)
            }}
            aria-label={`${t('whitelist.delete')} ${e.isdn}`}
            title={t('whitelist.delete')}
          >
            <Trash2 />
          </Button>
        </div>
      ),
    },
  ]

  return (
    <section className="max-w-3xl" aria-labelledby="test-whitelist-title">
      <DataTable
        fixed
        minWidth="672px"
        toolbar={
          <>
            <div className="flex min-w-0 flex-1 items-start gap-3">
              <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-600 dark:bg-brand-500/15">
                <ShieldCheck className="size-4" />
              </span>
              <div className="min-w-0">
                <h3 id="test-whitelist-title" className="font-semibold">
                  {t('whitelist.title')}
                </h3>
                <p className="text-sm text-muted-foreground">{t('whitelist.desc')}</p>
              </div>
            </div>
            <Button onClick={() => openForm(null)}>
              <Plus />
              {t('whitelist.add')}
            </Button>
          </>
        }
        columns={columns}
        rows={list.data}
        rowKey={(e) => e.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        empty={t('whitelist.empty')}
        onRowClick={openForm}
      />

      <WhitelistDialog key={seq} open={formOpen} onOpenChange={setFormOpen} target={target} />

      <ConfirmDialog
        open={deleteOpen}
        onOpenChange={setDeleteOpen}
        destructive
        title={t('whitelist.deleteTitle', { isdn: toDelete?.isdn ?? '' })}
        description={t('whitelist.deleteDesc')}
        confirmLabel={t('common.delete')}
        loading={del.isPending}
        onConfirm={() =>
          toDelete &&
          del.mutate(toDelete.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.whitelistDelete'), toDelete.isdn)
              setDeleteOpen(false)
            },
            onError: (e) => {
              notifyFail(t('notify.action.whitelistDelete'), e)
              setDeleteOpen(false)
            },
          })
        }
      />
    </section>
  )
}

/** Thêm / sửa một số. Khởi tạo lại mỗi lần mở nhờ `key` (không đồng bộ state trong effect). */
function WhitelistDialog({ open, onOpenChange, target }: { open: boolean; onOpenChange: (o: boolean) => void; target: TestWhitelistEntry | null }) {
  const { t } = useTranslation()
  const save = useSaveTestWhitelist()
  const [isdn, setIsdn] = React.useState(target?.isdn ?? '')
  const [note, setNote] = React.useState(target?.note ?? '')
  const [enabled, setEnabled] = React.useState(target?.enabled ?? true)
  const [isdnErr, setIsdnErr] = React.useState<string | null>(null)
  const action = target ? t('notify.action.whitelistUpdate') : t('notify.action.whitelistCreate')

  const onSubmit = () => {
    if (!normalizeIsdn(isdn)) {
      setIsdnErr(t('whitelist.isdnInvalid'))
      return
    }
    save.mutate(
      { id: target?.id, body: { isdn: isdn.trim(), note: note.trim() || null, enabled } },
      {
        onSuccess: (r) => {
          notifyOk(action, r.isdn)
          onOpenChange(false)
        },
        onError: (e) => {
          // Trùng số / sai định dạng: hiện ngay dưới ô nhập, toast vẫn báo kèm nguyên nhân
          if (e instanceof ApiError && (e.statusCode === 'TEST_WHITELIST_DUPLICATE' || e.errors.some((f) => f.field === 'isdn'))) {
            setIsdnErr(e.errors.find((f) => f.field === 'isdn')?.message ?? e.message)
          }
          notifyFail(action, e)
        },
      },
    )
  }

  return (
    <FormDialog
      open={open}
      onOpenChange={onOpenChange}
      title={target ? t('whitelist.editTitle', { isdn: target.isdn }) : t('whitelist.addTitle')}
      submitLabel={target ? t('common.saveChanges') : t('whitelist.add')}
      loading={save.isPending}
      onSubmit={onSubmit}
    >
      <Field label={t('whitelist.isdn')} htmlFor="wl-isdn" required error={isdnErr} hint={isdnErr ? undefined : t('whitelist.isdnHint')}>
        <Input
          id="wl-isdn"
          value={isdn}
          onChange={(e) => {
            setIsdn(e.target.value)
            setIsdnErr(null)
          }}
          placeholder="8562055510001"
          className="font-mono"
          maxLength={32}
          inputMode="tel"
          aria-invalid={!!isdnErr}
          autoFocus
        />
      </Field>
      <Field label={t('whitelist.note')} htmlFor="wl-note">
        <Input id="wl-note" value={note} onChange={(e) => setNote(e.target.value)} placeholder={t('whitelist.notePh')} maxLength={255} />
      </Field>
      <label className="flex items-center gap-3 text-sm">
        <Switch checked={enabled} onCheckedChange={setEnabled} />
        {t('whitelist.enabled')}
      </label>
    </FormDialog>
  )
}
