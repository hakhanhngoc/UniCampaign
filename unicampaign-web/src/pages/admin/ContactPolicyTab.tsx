import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Ban, Gauge, Plus, Trash2, Upload } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import { CONTACT_BLOCK_TYPES, type ContactBlock, type ContactBlockType, type ContactPolicy } from '@/api/types'
import {
  useAddContactBlock,
  useContactBlockCounts,
  useContactBlocks,
  useContactPolicy,
  useDeleteContactBlock,
  useImportContactBlocks,
  useSaveContactPolicy,
} from '@/features/campaign/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { ConfirmDialog, Field, FormDialog } from '@/components/common/dialogs'
import { SearchInput } from '@/components/common/SearchInput'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { fmtDateTime, fmtNumber } from '@/lib/format'
import { normalizeIsdn } from '@/lib/validation'
import { notifyFail, notifyOk } from '@/lib/notify'

/**
 * Tab "Chống làm phiền" của Cài đặt gửi tin (SRS BR-06.15, BR-06.18, BR-21.6; V36). SUPER_ADMIN. Ngưỡng để trống = tắt
 * quy tắc đó; BSD chưa chốt tham số (SRS open issue #6) nên mặc định tắt hết.
 */
export function ContactPolicyTab() {
  return (
    <div className="grid gap-6">
      <ContactPolicyCard />
      <ContactBlockCard />
    </div>
  )
}

interface PolicyForm {
  freqCapDay: string
  freqCapWeek: string
  blockedActStatus: string
  unitelPrefixes: string
}
const toForm = (p: ContactPolicy): PolicyForm => ({
  freqCapDay: p.freqCapDay == null ? '' : String(p.freqCapDay),
  freqCapWeek: p.freqCapWeek == null ? '' : String(p.freqCapWeek),
  blockedActStatus: p.blockedActStatus.join(', '),
  unitelPrefixes: p.unitelPrefixes.join(', '),
})

function ContactPolicyCard() {
  const { t } = useTranslation()
  const policy = useContactPolicy()
  const save = useSaveContactPolicy()
  const [edit, setEdit] = React.useState<PolicyForm | null>(null)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const form = edit ?? (policy.data ? toForm(policy.data) : null)
  const set = (k: keyof PolicyForm, v: string) => form && setEdit({ ...form, [k]: v })
  const num = (s: string) => (s.trim() === '' ? null : Number(s))
  const action = t('notify.action.contactPolicySave')

  return (
    <Card className="max-w-3xl">
      <CardHeader>
        <div>
          <CardTitle className="flex items-center gap-2">
            <Gauge className="size-4 text-brand-600" />
            {t('contact.policy')}
          </CardTitle>
          <CardDescription>{t('contact.policyDesc')}</CardDescription>
        </div>
      </CardHeader>
      <CardContent>
        {!form ? (
          policy.isError ? <p className="text-sm text-danger">{errorMessage(policy.error)}</p> : <Skeleton className="h-48" />
        ) : (
          <form
            className="grid gap-5"
            onSubmit={(e) => {
              e.preventDefault()
              setErrors({})
              save.mutate(
                { freqCapDay: num(form.freqCapDay), freqCapWeek: num(form.freqCapWeek), blockedActStatus: form.blockedActStatus, unitelPrefixes: form.unitelPrefixes },
                {
                  onSuccess: () => {
                    setEdit(null)
                    notifyOk(action)
                  },
                  onError: (err) => {
                    if (err instanceof ApiError) setErrors(Object.fromEntries(err.errors.map((f) => [f.field, f.message])))
                    notifyFail(action, err)
                  },
                },
              )
            }}
          >
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label={t('contact.freqCapDay')} hint={t('contact.offHint')} error={errors.freqCapDay}>
                <Input type="number" min={1} max={1000} step={1} placeholder={t('contact.off')} value={form.freqCapDay} onChange={(e) => set('freqCapDay', e.target.value)} />
              </Field>
              <Field label={t('contact.freqCapWeek')} hint={t('contact.offHint')} error={errors.freqCapWeek}>
                <Input type="number" min={1} max={1000} step={1} placeholder={t('contact.off')} value={form.freqCapWeek} onChange={(e) => set('freqCapWeek', e.target.value)} />
              </Field>
            </div>
            <Field label={t('contact.actStatus')} hint={t('contact.actStatusHint')} error={errors.blockedActStatus}>
              <Input placeholder={t('contact.off')} maxLength={200} value={form.blockedActStatus} onChange={(e) => set('blockedActStatus', e.target.value)} />
            </Field>
            <Field label={t('contact.prefixes')} hint={t('contact.prefixesHint')} error={errors.unitelPrefixes}>
              <Input placeholder={t('contact.off')} maxLength={500} value={form.unitelPrefixes} onChange={(e) => set('unitelPrefixes', e.target.value)} />
            </Field>
            <p className="rounded-lg border bg-muted/40 px-3 py-2 text-xs text-muted-foreground">{t('contact.pending')}</p>
            <div className="flex items-center justify-between gap-3">
              <span className="text-xs text-muted-foreground">
                {policy.data?.updatedAt ? t('contact.updated', { at: fmtDateTime(policy.data.updatedAt), by: policy.data.updatedBy ?? '—' }) : ''}
              </span>
              <div className="flex gap-2">
                {edit && (
                  <Button type="button" variant="outline" onClick={() => { setEdit(null); setErrors({}) }}>
                    {t('common.cancel')}
                  </Button>
                )}
                <Button type="submit" disabled={!edit || save.isPending}>
                  {t('common.save')}
                </Button>
              </div>
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  )
}

function ContactBlockCard() {
  const { t } = useTranslation()
  const [page, setPage] = React.useState(0)
  const [size, setSize] = React.useState(10)
  const [query, setQuery] = React.useState('')
  const [type, setType] = React.useState<ContactBlockType | ''>('')
  const list = useContactBlocks({ page, size, query: query || undefined, type: type || undefined })
  const counts = useContactBlockCounts()
  const del = useDeleteContactBlock()
  const [addOpen, setAddOpen] = React.useState(false)
  const [importOpen, setImportOpen] = React.useState(false)
  const [seq, setSeq] = React.useState(0)
  const [toDelete, setToDelete] = React.useState<ContactBlock | null>(null)
  const [deleteOpen, setDeleteOpen] = React.useState(false)
  const typeOptions = CONTACT_BLOCK_TYPES.map((v) => ({ value: v, label: t(`contact.type.${v}`) }))

  const columns: Column<ContactBlock>[] = [
    { key: 'isdn', header: t('whitelist.col.isdn'), width: '168px', cell: (b) => <div className="truncate font-mono text-sm font-semibold">{b.isdn}</div> },
    { key: 'type', header: t('contact.col.type'), width: '200px', cell: (b) => <span className="text-sm">{t(`contact.type.${b.type}`)}</span> },
    { key: 'note', header: t('whitelist.col.note'), cell: (b) => <div className="truncate text-sm text-muted-foreground" title={b.note ?? undefined}>{b.note ?? '—'}</div> },
    {
      key: 'created',
      header: t('contact.col.created'),
      width: '160px',
      cell: (b) => (
        <div className="min-w-0 text-sm whitespace-nowrap">
          <div className="truncate tabular">{fmtDateTime(b.createdAt)}</div>
          <div className="truncate text-xs text-muted-foreground">{b.createdBy ?? '—'}</div>
        </div>
      ),
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '56px',
      cell: (b) => (
        <Button
          size="icon-sm"
          variant="ghost"
          className="text-muted-foreground hover:text-danger"
          onClick={() => {
            setToDelete(b)
            setDeleteOpen(true)
          }}
          aria-label={`${t('common.delete')} ${b.isdn}`}
          title={t('common.delete')}
        >
          <Trash2 />
        </Button>
      ),
    },
  ]

  return (
    <section aria-labelledby="contact-block-title" className="grid gap-3">
      <div className="flex flex-wrap items-start gap-3">
        <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-600 dark:bg-brand-500/15">
          <Ban className="size-4" />
        </span>
        <div className="min-w-0 flex-1">
          <h3 id="contact-block-title" className="font-semibold">
            {t('contact.blocks')}
          </h3>
          <p className="text-sm text-muted-foreground">{t('contact.blocksDesc')}</p>
        </div>
        <Button variant="outline" onClick={() => { setSeq((n) => n + 1); setImportOpen(true) }}>
          <Upload />
          {t('contact.import')}
        </Button>
        <Button onClick={() => { setSeq((n) => n + 1); setAddOpen(true) }}>
          <Plus />
          {t('contact.add')}
        </Button>
      </div>
      <div className="flex flex-wrap gap-2" aria-label={t('contact.counts')}>
        {CONTACT_BLOCK_TYPES.map((v) => (
          <span key={v} className="rounded-full border bg-card px-3 py-1 text-xs">
            {t(`contact.type.${v}`)}: <span className="font-semibold tabular">{counts.data ? fmtNumber(counts.data[v] ?? 0) : '…'}</span>
          </span>
        ))}
      </div>
      <DataTable
        fixed
        minWidth="720px"
        toolbar={
          <>
            <SearchInput value={query} onChange={(v) => { setQuery(v); setPage(0) }} placeholder={t('contact.search')} className="w-full sm:w-72" />
            <Select value={type} onValueChange={(v) => { setType(v as ContactBlockType | ''); setPage(0) }} options={typeOptions} allLabel={t('contact.allTypes')} aria-label={t('contact.col.type')} className="w-52" />
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(b) => b.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        empty={t('contact.empty')}
        meta={list.data?.meta}
        onPageChange={setPage}
        onPageSizeChange={(s) => { setSize(s); setPage(0) }}
      />

      <AddBlockDialog key={`a${seq}`} open={addOpen} onOpenChange={setAddOpen} />
      <ImportBlockDialog key={`i${seq}`} open={importOpen} onOpenChange={setImportOpen} />
      <ConfirmDialog
        open={deleteOpen}
        onOpenChange={setDeleteOpen}
        destructive
        title={t('contact.deleteTitle', { isdn: toDelete?.isdn ?? '' })}
        description={t('contact.deleteDesc')}
        confirmLabel={t('common.delete')}
        loading={del.isPending}
        onConfirm={() =>
          toDelete &&
          del.mutate(toDelete.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.contactBlockDelete'), toDelete.isdn)
              setDeleteOpen(false)
            },
            onError: (e) => {
              notifyFail(t('notify.action.contactBlockDelete'), e)
              setDeleteOpen(false)
            },
          })
        }
      />
    </section>
  )
}

function TypeField({ value, onChange }: { value: ContactBlockType; onChange: (v: ContactBlockType) => void }) {
  const { t } = useTranslation()
  return (
    <Field label={t('contact.col.type')} required>
      <Select value={value} onValueChange={(v) => onChange(v as ContactBlockType)} options={CONTACT_BLOCK_TYPES.map((v) => ({ value: v, label: t(`contact.type.${v}`) }))} />
    </Field>
  )
}

function AddBlockDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const { t } = useTranslation()
  const add = useAddContactBlock()
  const [isdn, setIsdn] = React.useState('')
  const [type, setType] = React.useState<ContactBlockType>('BLACKLIST')
  const [note, setNote] = React.useState('')
  const [err, setErr] = React.useState<string | null>(null)
  const action = t('notify.action.contactBlockAdd')
  return (
    <FormDialog
      open={open}
      onOpenChange={onOpenChange}
      title={t('contact.add')}
      loading={add.isPending}
      onSubmit={() => {
        if (!normalizeIsdn(isdn)) return setErr(t('whitelist.isdnInvalid'))
        add.mutate(
          { isdn: isdn.trim(), type, note: note.trim() || null },
          {
            onSuccess: (r) => {
              notifyOk(action, r.isdn)
              onOpenChange(false)
            },
            onError: (e) => {
              if (e instanceof ApiError && (e.statusCode === 'CONTACT_BLOCK_DUPLICATE' || e.errors.some((f) => f.field === 'isdn'))) {
                setErr(e.errors.find((f) => f.field === 'isdn')?.message ?? e.message)
              }
              notifyFail(action, e)
            },
          },
        )
      }}
    >
      <Field label={t('whitelist.col.isdn')} required error={err}>
        <Input autoFocus inputMode="tel" maxLength={32} value={isdn} onChange={(e) => { setIsdn(e.target.value); setErr(null) }} placeholder="020 5555 1234" />
      </Field>
      <TypeField value={type} onChange={setType} />
      <Field label={t('whitelist.col.note')}>
        <Input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
      </Field>
    </FormDialog>
  )
}

function ImportBlockDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (o: boolean) => void }) {
  const { t } = useTranslation()
  const imp = useImportContactBlocks()
  const [type, setType] = React.useState<ContactBlockType>('BLACKLIST')
  const [note, setNote] = React.useState('')
  const [file, setFile] = React.useState<File | null>(null)
  const [err, setErr] = React.useState<string | null>(null)
  const action = t('notify.action.contactBlockImport')
  return (
    <FormDialog
      open={open}
      onOpenChange={onOpenChange}
      title={t('contact.import')}
      description={t('contact.importDesc')}
      submitLabel={t('contact.importSubmit')}
      loading={imp.isPending}
      onSubmit={() => {
        if (!file) return setErr(t('contact.fileRequired'))
        imp.mutate(
          { type, note: note.trim() || undefined, file },
          {
            onSuccess: (r) => {
              notifyOk(action, t('contact.importSummary', { total: fmtNumber(r.totalRows), added: fmtNumber(r.added), existing: fmtNumber(r.existing), duplicate: fmtNumber(r.duplicate), invalid: fmtNumber(r.invalid) }))
              onOpenChange(false)
            },
            onError: (e) => notifyFail(action, e),
          },
        )
      }}
    >
      <TypeField value={type} onChange={setType} />
      <Field label={t('contact.file')} required error={err}>
        <Input type="file" accept=".xlsx,.xls,.csv" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setErr(null) }} />
      </Field>
      <Field label={t('whitelist.col.note')}>
        <Input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
      </Field>
    </FormDialog>
  )
}
