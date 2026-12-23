import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Eye, MoreHorizontal, Pencil, ShieldCheck, Trash2, UserCog, UserPlus } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { Member, MemberCandidate, WorkspaceRole } from '@/api/types'
import { useMe } from '@/features/auth/api'
import { useCan, useCurrentWorkspace, useIsSuperAdmin } from '@/features/auth/permissions'
import { fetchMemberUserOptions, useAddMember, useChangeMemberRole, useMembers, useRemoveMember } from '@/features/workspace/api'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { ConfirmDialog, FormDialog, Field } from '@/components/common/dialogs'
import { ActiveBadge } from '@/components/common/status'
import { UserPicker, type UserPickerOption } from '@/components/common/UserPicker'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Select } from '@/components/ui/select'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { initials } from '@/lib/utils'
import { fmtDate } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'

const ROLES: WorkspaceRole[] = ['OWNER', 'ADMIN', 'MEMBER']
const MEMBER_STATUSES: Member['status'][] = ['ACTIVE', 'REVOKED']

export default function MembersPage() {
  const { t } = useTranslation()
  const can = useCan()
  const isSa = useIsSuperAdmin()
  const { data: me } = useMe()
  const ws = useCurrentWorkspace()
  const wsId = ws?.id ?? 0
  const [page, setPage] = React.useState(0)
  const [query, setQuery] = React.useState('')
  const [role, setRole] = React.useState<WorkspaceRole | ''>('')
  // SRS 3.4.4.1 / 3.4.1.1 TH2 (QA DEV-011): mặc định chỉ thành viên đang hoạt động; '' = tất cả
  const [status, setStatus] = React.useState<Member['status'] | ''>('ACTIVE')
  const list = useMembers(ws?.id ?? null, { page, size: 10, query, role, status })
  const add = useAddMember(wsId)
  const changeRole = useChangeMemberRole(wsId)
  const remove = useRemoveMember(wsId)
  const [addOpen, setAddOpen] = React.useState(false)
  const [addForm, setAddForm] = React.useState({ identifier: '', role: 'MEMBER' as WorkspaceRole })
  const [addErr, setAddErr] = React.useState<string | null>(null)
  const [roleTarget, setRoleTarget] = React.useState<Member | null>(null)
  const [newRole, setNewRole] = React.useState<WorkspaceRole>('MEMBER')
  const [removeTarget, setRemoveTarget] = React.useState<Member | null>(null)
  const [viewTarget, setViewTarget] = React.useState<Member | null>(null)

  // QA DEV-003 (PO 28/11/2026): thêm = MEMBER_ADD; đổi vai trò / gỡ = MEMBER_MANAGE
  const canAdd = can('MEMBER_ADD')
  const manage = can('MEMBER_MANAGE')
  const iAmOwner = ws?.role === 'OWNER' || isSa
  // SRS 3.4: chỉ Owner được gán vai trò Chủ sở hữu
  const assignable = ROLES.filter((r) => r !== 'OWNER' || iAmOwner)
  // Tài khoản đã khoá hoặc đang là thành viên vẫn hiện (để người dùng hiểu vì sao) nhưng không chọn được (SRS BR-14.6).
  const candidateOption = (c: MemberCandidate): UserPickerOption => {
    const locked = c.status === 'LOCKED'
    const isMember = c.membership === 'ACTIVE'
    return {
      username: c.username,
      fullName: c.fullName,
      disabled: locked || isMember,
      badge: locked ? (
        <Badge variant="danger">{t('members.candidateLocked')}</Badge>
      ) : isMember ? (
        <Badge variant="info">{t('members.candidateMember')}</Badge>
      ) : c.membership === 'REVOKED' ? (
        <Badge variant="neutral">{t('members.candidateRevoked')}</Badge>
      ) : undefined,
    }
  }
  /** Điều kiện hiện nút Sửa/Gỡ — dùng chung cho dòng và popup chi tiết (SRS 3.4.5). */
  const rowOps = (m: Member) => {
    const self = m.userId === me?.user.id
    const active = m.status === 'ACTIVE'
    return {
      canRole: active && manage && !self && (m.role !== 'OWNER' || iAmOwner),
      canRemove: active && manage && !self && m.role !== 'OWNER',
    }
  }
  const openRole = (m: Member) => {
    setRoleTarget(m)
    setNewRole(m.role)
  }

  const columns: Column<Member>[] = [
    {
      key: 'user',
      header: t('members.member'),
      cell: (m) => (
        <div className="flex min-w-0 items-center gap-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-full bg-muted text-xs font-semibold">{initials(m.fullName ?? m.username)}</span>
          <div className="min-w-0">
            <div className="flex min-w-0 items-center gap-2 font-medium">
              <span className="truncate" title={m.fullName ?? m.username}>{m.fullName ?? m.username}</span>
              {m.userId === me?.user.id && <Badge variant="info" className="shrink-0">{t('members.you')}</Badge>}
            </div>
            <div className="truncate text-xs text-muted-foreground" title={'@' + m.username}>@{m.username}</div>
          </div>
        </div>
      ),
    },
    {
      key: 'contact', // không đặt width: chia đều phần còn lại với cột Thành viên
      header: t('members.contact'),
      cell: (m) => (
        <div className="min-w-0 text-[13px]">
          <div className="truncate" title={m.email ?? undefined}>{m.email ?? '—'}</div>
          <div className="truncate text-xs text-muted-foreground">{m.phone ?? ''}</div>
        </div>
      ),
    },
    { key: 'role', header: t('members.role'), width: '128px', cell: (m) => <Badge variant={m.role === 'OWNER' ? 'brand' : m.role === 'ADMIN' ? 'info' : 'neutral'}>{t(`role.${m.role}`)}</Badge> },
    { key: 'status', header: t('common.status'), width: '128px', cell: (m) => <ActiveBadge status={m.status} /> },
    { key: 'joined', header: t('members.joined'), width: '120px', cell: (m) => <span className="text-[13px] whitespace-nowrap tabular">{fmtDate(m.joinedAt)}</span> },
    {
      key: 'menu',
      header: '',
      width: '88px',
      cell: (m) => {
        // Thành viên đã gỡ (REVOKED) chỉ hiện khi lọc "Đã thu hồi"/"Tất cả"; thêm lại = kích hoạt lại cùng bản ghi
        const { canRole, canRemove } = rowOps(m)
        return (
          <div className="flex justify-end gap-0.5">
            <Button variant="ghost" size="icon-sm" aria-label={t('common.view')} title={t('common.view')} onClick={() => setViewTarget(m)}>
              <Eye />
            </Button>
            {(canRole || canRemove) && (
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button variant="ghost" size="icon-sm" aria-label={t('common.actions')}>
                    <MoreHorizontal />
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  {canRole && (
                    <DropdownMenuItem onSelect={() => openRole(m)}>
                      <ShieldCheck />
                      {t('members.changeRole')}
                    </DropdownMenuItem>
                  )}
                  {canRole && canRemove && <DropdownMenuSeparator />}
                  {canRemove && (
                    <DropdownMenuItem variant="destructive" onSelect={() => setRemoveTarget(m)}>
                      <Trash2 />
                      {t('members.remove')}
                    </DropdownMenuItem>
                  )}
                </DropdownMenuContent>
              </DropdownMenu>
            )}
          </div>
        )
      },
    },
  ]
  const viewOps = viewTarget ? rowOps(viewTarget) : { canRole: false, canRemove: false }

  return (
    <>
      <PageHeader
        icon={<UserCog />}
        crumbs={[{ label: t('nav.workspaceInfo'), to: '/workspace' }, { label: t('nav.members') }]}
        title={t('nav.members')}
        description={t('members.desc', { ws: ws?.name ?? '' })}
        actions={
          canAdd && (
            <Button onClick={() => setAddOpen(true)}>
              <UserPlus />
              {t('members.add')}
            </Button>
          )
        }
      />
      <DataTable
        fixed
        minWidth="860px"
        toolbar={
          <>
            <SearchInput value={query} onChange={(v) => { setQuery(v); setPage(0) }} placeholder={t('members.searchPh')} />
            <Select className="ml-auto w-44" value={role} onValueChange={(v) => { setRole(v as WorkspaceRole | ''); setPage(0) }} allLabel={t('members.allRoles')} options={ROLES.map((r) => ({ value: r, label: t(`role.${r}`) }))} />
            <Select className="w-44" aria-label={t('common.status')} value={status} onValueChange={(v) => { setStatus(v as Member['status'] | ''); setPage(0) }} allLabel={t('common.allStatus')} options={MEMBER_STATUSES.map((s) => ({ value: s, label: t(`activeStatus.${s}`) }))} />
          </>
        }
        columns={columns}
        rows={list.data?.items}
        rowKey={(m) => m.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        meta={list.data?.meta}
        onPageChange={setPage}
      />

      <FormDialog
        open={addOpen}
        onOpenChange={(o) => {
          setAddOpen(o)
          if (!o) setAddErr(null)
        }}
        title={t('members.add')}
        description={t('members.addDesc')}
        submitLabel={t('members.addBtn')}
        loading={add.isPending}
        onSubmit={() => {
          if (!addForm.identifier) {
            setAddErr(t('userPicker.required'))
            return
          }
          add.mutate(addForm, {
            onSuccess: (m) => {
              notifyOk(t('notify.action.memberAdd'), m.fullName ?? m.username)
              setAddOpen(false)
              setAddForm({ identifier: '', role: 'MEMBER' })
            },
            onError: (e) => notifyFail(t('notify.action.memberAdd'), e),
          })
        }}
      >
        <Field label={t('members.account')} required hint={addErr ? undefined : t('members.accountHint')} error={addErr}>
          <UserPicker
            value={addForm.identifier}
            onChange={(username) => {
              setAddForm({ ...addForm, identifier: username })
              setAddErr(null)
            }}
            queryKey={['members', wsId]}
            fetchOptions={(q) => fetchMemberUserOptions(wsId, q).then((list) => list.map(candidateOption))}
            invalid={!!addErr}
            ariaLabel={t('members.account')}
          />
        </Field>
        <Field label={t('members.role')} required>
          <Select value={addForm.role} onValueChange={(v) => setAddForm({ ...addForm, role: v as WorkspaceRole })} options={assignable.map((r) => ({ value: r, label: t(`role.${r}`) }))} />
        </Field>
      </FormDialog>

      <FormDialog
        open={!!roleTarget}
        onOpenChange={(o) => !o && setRoleTarget(null)}
        title={t('members.changeRole')}
        description={roleTarget?.fullName ?? roleTarget?.username}
        loading={changeRole.isPending}
        onSubmit={() =>
          roleTarget &&
          changeRole.mutate(
            { memberId: roleTarget.id, role: newRole },
            {
              onSuccess: () => {
                notifyOk(t('notify.action.memberRole'), `${roleTarget.fullName ?? roleTarget.username} → ${t(`role.${newRole}`)}`)
                setRoleTarget(null)
              },
              onError: (e) => notifyFail(t('notify.action.memberRole'), e),
            },
          )
        }
      >
        <Field label={t('members.role')}>
          <Select value={newRole} onValueChange={(v) => setNewRole(v as WorkspaceRole)} options={assignable.map((r) => ({ value: r, label: t(`role.${r}`) }))} />
        </Field>
      </FormDialog>

      {/* Popup chỉ đọc (SRS 3.4.5, QA DEV-021) — dữ liệu lấy từ dòng đã tải, không gọi thêm API */}
      <Dialog open={!!viewTarget} onOpenChange={(o) => !o && setViewTarget(null)}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>{t('members.detailTitle')}</DialogTitle>
            <DialogDescription>@{viewTarget?.username}</DialogDescription>
          </DialogHeader>
          {viewTarget && (
            <dl className="grid gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
              {(
                [
                  [t('members.fullName'), viewTarget.fullName ?? '—'],
                  [t('members.username'), viewTarget.username],
                  [t('members.email'), viewTarget.email ?? '—'],
                  [t('members.phone'), viewTarget.phone ?? '—'],
                  [t('members.role'), <Badge variant={viewTarget.role === 'OWNER' ? 'brand' : viewTarget.role === 'ADMIN' ? 'info' : 'neutral'}>{t(`role.${viewTarget.role}`)}</Badge>],
                  [t('common.status'), <ActiveBadge status={viewTarget.status} />],
                  [t('members.joined'), fmtDate(viewTarget.joinedAt)],
                ] as [string, React.ReactNode][]
              ).map(([k, v]) => (
                <div key={k} className="min-w-0">
                  <dt className="text-xs text-muted-foreground">{k}</dt>
                  <dd className="mt-0.5 font-medium break-words">{v}</dd>
                </div>
              ))}
            </dl>
          )}
          <DialogFooter>
            {viewTarget && viewOps.canRemove && (
              <Button
                variant="outline"
                className="text-danger hover:text-danger"
                onClick={() => {
                  setRemoveTarget(viewTarget)
                  setViewTarget(null)
                }}
              >
                <Trash2 />
                {t('members.remove')}
              </Button>
            )}
            {viewTarget && viewOps.canRole && (
              <Button
                onClick={() => {
                  openRole(viewTarget)
                  setViewTarget(null)
                }}
              >
                <Pencil />
                {t('common.edit')}
              </Button>
            )}
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <ConfirmDialog
        open={!!removeTarget}
        onOpenChange={(o) => !o && setRemoveTarget(null)}
        destructive
        title={t('members.removeTitle')}
        description={t('members.removeDesc', { name: removeTarget?.fullName ?? removeTarget?.username })}
        confirmLabel={t('members.remove')}
        loading={remove.isPending}
        onConfirm={() =>
          removeTarget &&
          remove.mutate(removeTarget.id, {
            onSuccess: () => {
              notifyOk(t('notify.action.memberRemove'), removeTarget.fullName ?? removeTarget.username)
              setRemoveTarget(null)
            },
            onError: (e) => notifyFail(t('notify.action.memberRemove'), e),
          })
        }
      />
    </>
  )
}
