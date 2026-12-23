import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Layers, Lock, LockOpen, Plus } from 'lucide-react'
import { ApiError, errorMessage, requestPage } from '@/api/client'
import type { UserDto, Workspace } from '@/api/types'
import { useAdminWorkspaces, useCreateWorkspace, useSetWorkspaceStatus } from '@/features/workspace/api'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { ConfirmDialog, FormDialog, Field } from '@/components/common/dialogs'
import { ActiveBadge } from '@/components/common/status'
import { UserPicker } from '@/components/common/UserPicker'
import { Button } from '@/components/ui/button'
import { Input, Textarea } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { fmtDate } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'
import { WORKSPACE_CODE_RE } from '@/lib/validation'

/** Ô chọn chủ sở hữu: tài khoản đang hoạt động có họ tên / username / email / SĐT chứa `query` (tối đa 20). */
const fetchOwnerOptions = (query: string) =>
  requestPage<UserDto>({ url: '/admin/users', params: { query: query || undefined, status: 'ACTIVE', size: 20 } }).then((p) =>
    p.items.map((u) => ({ username: u.username, fullName: u.fullName })),
  )

export default function AdminWorkspacesPage() {
  const { t } = useTranslation()
  const [page, setPage] = React.useState(0)
  const [query, setQuery] = React.useState('')
  const [status, setStatus] = React.useState('')
  const list = useAdminWorkspaces({ page, size: 10, query, status })
  const create = useCreateWorkspace()
  const setSt = useSetWorkspaceStatus()
  const [open, setOpen] = React.useState(false)
  const [form, setForm] = React.useState({ code: '', name: '', description: '', ownerUsername: '' })
  // Lỗi hiện ngay dưới ô: mã sai quy chuẩn (kiểm khi bấm Lưu) hoặc mã / tên trùng (409 từ BE).
  const [errs, setErrs] = React.useState<{ code?: string; name?: string; owner?: string }>({})
  const openCreate = (o: boolean) => {
    setOpen(o)
    if (!o) setErrs({})
  }
  const [target, setTarget] = React.useState<Workspace | null>(null)
  const lockLabel = target?.status === 'ACTIVE' ? t('notify.action.workspaceLock') : t('notify.action.workspaceUnlock')

  const columns: Column<Workspace>[] = [
    {
      key: 'name',
      header: t('workspace.name'),
      cell: (w) => (
        <div className="flex min-w-0 items-center gap-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-brand-gradient text-[11px] font-bold text-white">{w.code.slice(0, 3)}</span>
          <div className="min-w-0">
            <div className="truncate font-medium" title={w.name}>{w.name}</div>
            <div className="truncate font-mono text-xs text-muted-foreground">{w.code}</div>
          </div>
        </div>
      ),
    },
    {
      key: 'desc', // không đặt width: chia đều phần còn lại với cột Tên workspace
      header: t('segment.description'),
      cell: (w) => (
        <div className="truncate text-[13px] text-muted-foreground" title={w.description ?? undefined}>
          {w.description ?? '—'}
        </div>
      ),
    },
    { key: 'members', header: t('workspace.members'), align: 'right', width: '112px', headerClassName: 'whitespace-normal', cell: (w) => <span className="tabular">{w.memberCount}</span> },
    { key: 'status', header: t('common.status'), width: '128px', cell: (w) => <ActiveBadge status={w.status} /> },
    { key: 'created', header: t('common.createdAt'), width: '112px', cell: (w) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDate(w.createdAt)}</span> },
    {
      key: 'act',
      header: '',
      align: 'right',
      width: '136px',
      cell: (w) => (
        <Button size="sm" variant="ghost" onClick={() => setTarget(w)}>
          {w.status === 'ACTIVE' ? <Lock /> : <LockOpen />}
          {w.status === 'ACTIVE' ? t('common.lock') : t('common.unlock')}
        </Button>
      ),
    },
  ]

  return (
    <>
      <PageHeader
        icon={<Layers />}
        title={t('nav.adminWorkspaces')}
        description={t('adminWs.desc')}
        actions={
          <Button onClick={() => setOpen(true)}>
            <Plus />
            {t('adminWs.create')}
          </Button>
        }
      />
      <DataTable
        fixed
        minWidth="900px"
        toolbar={
          <>
            <SearchInput value={query} onChange={(v) => { setQuery(v); setPage(0) }} placeholder={t('adminWs.searchPh')} />
            <Select className="ml-auto w-40" value={status} onValueChange={(v) => { setStatus(v); setPage(0) }} allLabel={t('common.allStatus')} options={(['ACTIVE', 'LOCKED'] as const).map((s) => ({ value: s, label: t(`activeStatus.${s}`) }))} />
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(w) => w.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        meta={list.data?.meta}
        onPageChange={setPage}
      />
      <FormDialog
        open={open}
        onOpenChange={openCreate}
        title={t('adminWs.create')}
        description={t('adminWs.createDesc')}
        loading={create.isPending}
        onSubmit={() => {
          if (!WORKSPACE_CODE_RE.test(form.code) || !form.ownerUsername) {
            setErrs({
              code: WORKSPACE_CODE_RE.test(form.code) ? undefined : t('adminWs.codeInvalid'),
              owner: form.ownerUsername ? undefined : t('userPicker.required'),
            })
            return
          }
          setErrs({})
          create.mutate(form, {
            onSuccess: (w) => {
              notifyOk(t('notify.action.workspaceCreate'), `${w.code} · ${w.name}`)
              setOpen(false)
              setForm({ code: '', name: '', description: '', ownerUsername: '' })
            },
            onError: (e) => {
              if (e instanceof ApiError && e.statusCode === 'WORKSPACE_CODE_DUPLICATE') setErrs({ code: e.message })
              if (e instanceof ApiError && e.statusCode === 'WORKSPACE_NAME_DUPLICATE') setErrs({ name: e.message })
              notifyFail(t('notify.action.workspaceCreate'), e)
            },
          })
        }}
      >
        <div className="grid items-start gap-4 sm:grid-cols-[180px_1fr]">
          <Field label={t('adminWs.code')} required error={errs.code}>
            <Input
              value={form.code}
              onChange={(e) => {
                setForm({ ...form, code: e.target.value.toUpperCase().replace(/[^A-Z0-9_-]/g, '') })
                if (errs.code) setErrs({ ...errs, code: undefined })
              }}
              maxLength={32}
              className="font-mono"
              required
            />
          </Field>
          <Field label={t('workspace.name')} required error={errs.name}>
            <Input
              value={form.name}
              onChange={(e) => {
                setForm({ ...form, name: e.target.value })
                if (errs.name) setErrs({ ...errs, name: undefined })
              }}
              maxLength={255}
              required
            />
          </Field>
        </div>
        {!errs.code && <p className="-mt-2 text-xs text-muted-foreground">{t('adminWs.codeHint')}</p>}
        <Field label={t('segment.description')}>
          <Textarea rows={2} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} maxLength={1000} />
        </Field>
        <Field label={t('adminWs.owner')} required hint={errs.owner ? undefined : t('adminWs.ownerHint')} error={errs.owner}>
          <UserPicker
            value={form.ownerUsername}
            onChange={(username) => {
              setForm({ ...form, ownerUsername: username })
              if (errs.owner) setErrs({ ...errs, owner: undefined })
            }}
            queryKey={['admin', 'users']}
            fetchOptions={fetchOwnerOptions}
            invalid={!!errs.owner}
            ariaLabel={t('adminWs.owner')}
          />
        </Field>
      </FormDialog>
      <ConfirmDialog
        open={!!target}
        onOpenChange={(o) => !o && setTarget(null)}
        destructive={target?.status === 'ACTIVE'}
        title={target?.status === 'ACTIVE' ? t('adminWs.lockTitle') : t('adminWs.unlockTitle')}
        description={t(target?.status === 'ACTIVE' ? 'adminWs.lockDesc' : 'adminWs.unlockDesc', { name: target?.name })}
        loading={setSt.isPending}
        onConfirm={() =>
          target &&
          setSt.mutate(
            { id: target.id, status: target.status === 'ACTIVE' ? 'LOCKED' : 'ACTIVE' },
            {
              onSuccess: () => {
                notifyOk(lockLabel, target.name)
                setTarget(null)
              },
              onError: (e) => notifyFail(lockLabel, e),
            },
          )
        }
      />
    </>
  )
}
