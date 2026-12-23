import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { ArchiveRestore, Database, DatabaseZap, Pencil, PlugZap, Plus, Trash2 } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncDatabase } from '@/api/types'
import { useArchiveSyncDatabase, useSyncDatabases, useTestSyncDatabase } from '@/features/sync/api'
import { ArchivedBadge, SourceTypeBadge, SyncTabs } from '@/features/sync/components'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { ConfirmDialog } from '@/components/common/dialogs'
import { EmptyState } from '@/components/common/EmptyState'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Switch, Tooltip } from '@/components/ui/misc'
import { fmtDateTime, fmtRelative } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { SyncDatabaseSheet } from './SyncDatabaseSheet'

export default function SyncDatabasesPage() {
  const { t } = useTranslation()
  const [showArchived, setShowArchived] = React.useState(false)
  const list = useSyncDatabases(showArchived)
  const archive = useArchiveSyncDatabase()
  const test = useTestSyncDatabase()
  const [query, setQuery] = React.useState('')

  const [sheetOpen, setSheetOpen] = React.useState(false)
  const [target, setTarget] = React.useState<SyncDatabase | 'new' | null>(null)
  const [seq, setSeq] = React.useState(0)
  const openSheet = (d: SyncDatabase | 'new') => {
    setTarget(d)
    setSeq((n) => n + 1)
    setSheetOpen(true)
  }

  const [toArchive, setToArchive] = React.useState<SyncDatabase | null>(null)
  const [archiveOpen, setArchiveOpen] = React.useState(false)
  const askArchive = (d: SyncDatabase) => {
    if (d.archived) {
      archive.mutate(
        { id: d.id, archive: false },
        {
          onSuccess: () => {
            notifyOk(t('notify.action.syncDbUnarchive'), d.name)
            setSheetOpen(false)
          },
          onError: (e) => notifyFail(t('notify.action.syncDbUnarchive'), e),
        },
      )
      return
    }
    setToArchive(d)
    setArchiveOpen(true)
  }

  const runTest = (d: SyncDatabase) =>
    test.mutate(d.id, {
      onSuccess: (r) =>
        r.ok
          ? toast.success(t('sync.db.testOkNamed', { name: d.name }), { description: r.message ?? undefined })
          : toast.error(t('sync.db.testFailedNamed', { name: d.name }), { description: r.message ?? undefined }),
      onError: (e) => notifyFail(t('notify.action.testConnection'), e),
    })

  const q = query.trim().toLowerCase()
  const rows = (list.data ?? []).filter(
    (d) => !q || d.name.toLowerCase().includes(q) || d.connectionUrl.toLowerCase().includes(q) || (d.description ?? '').toLowerCase().includes(q),
  )

  const stop = (e: React.SyntheticEvent) => e.stopPropagation()
  const columns: Column<SyncDatabase>[] = [
    {
      key: 'name',
      header: t('sync.db.name'),
      cell: (d) => (
        <div className={cn('flex min-w-0 items-center gap-3', d.archived && 'opacity-70')}>
          <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground">
            <Database className="size-4" />
          </span>
          <div className="min-w-0 flex-1">
            <div className="flex min-w-0 items-center gap-2">
              <span className="truncate font-medium" title={d.name}>
                {d.name}
              </span>
              {d.archived && <ArchivedBadge />}
            </div>
            {d.description && (
              <div className="truncate text-xs text-muted-foreground" title={d.description}>
                {d.description}
              </div>
            )}
          </div>
        </div>
      ),
    },
    { key: 'type', header: t('sync.db.sourceType'), width: '144px', cell: (d) => <SourceTypeBadge type={d.sourceType} /> },
    {
      key: 'url',
      header: t('sync.db.url'), // không đặt width: chia đều phần còn lại với cột Tên
      headerClassName: 'whitespace-normal',
      cell: (d) => (
        <div className="grid min-w-0 gap-0.5">
          <span className="truncate font-mono text-xs" title={d.connectionUrl}>
            {d.connectionUrl}
          </span>
          {d.username && (
            <span className="truncate font-mono text-[11px] text-muted-foreground" title={d.username}>
              {d.username}
            </span>
          )}
        </div>
      ),
    },
    {
      key: 'used',
      header: t('sync.db.usedBy'),
      align: 'right',
      width: '112px',
      headerClassName: 'whitespace-normal',
      cell: (d) => (
        <Tooltip content={t('sync.db.usedByValue', { active: d.activeUsedByProcesses, total: d.usedByProcesses })}>
          <span className="tabular">
            {d.activeUsedByProcesses}
            {d.usedByProcesses !== d.activeUsedByProcesses && <span className="text-muted-foreground"> / {d.usedByProcesses}</span>}
          </span>
        </Tooltip>
      ),
    },
    { key: 'test', header: t('sync.db.lastTest'), width: '176px', headerClassName: 'whitespace-normal',  cell: (d) => <TestCell db={d} /> },
    {
      key: 'enabled',
      header: t('common.status'),
      width: '112px',
      cell: (d) => (d.archived ? <span className="text-xs text-muted-foreground">—</span> : <Badge variant={d.enabled ? 'success' : 'neutral'}>{t(d.enabled ? 'sync.on' : 'sync.off')}</Badge>),
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '128px',
      cell: (d) => (
        <div className="flex justify-end gap-1" onClick={stop} onKeyDown={stop}>
          <Button
            size="icon-sm"
            variant="ghost"
            onClick={() => runTest(d)}
            loading={test.isPending && test.variables === d.id}
            aria-label={`${t('sync.db.test')} ${d.name}`}
            title={t('sync.db.test')}
          >
            {!(test.isPending && test.variables === d.id) && <PlugZap />}
          </Button>
          <Button size="icon-sm" variant="ghost" onClick={() => openSheet(d)} aria-label={`${t('common.edit')} ${d.name}`} title={t('common.edit')}>
            <Pencil />
          </Button>
          {d.archived ? (
            <Button size="icon-sm" variant="ghost" onClick={() => askArchive(d)} disabled={archive.isPending} aria-label={`${t('sync.unarchive')} ${d.name}`} title={t('sync.unarchive')}>
              <ArchiveRestore />
            </Button>
          ) : (
            <Button size="icon-sm" variant="ghost" className="text-muted-foreground hover:text-danger" onClick={() => askArchive(d)} aria-label={`${t('sync.archive')} ${d.name}`} title={t('sync.archive')}>
              <Trash2 />
            </Button>
          )}
        </div>
      ),
    },
  ]

  const empty = !list.isLoading && (list.data ?? []).length === 0
  return (
    <>
      <PageHeader
        icon={<DatabaseZap />}
        title={t('nav.sync')}
        description={t('sync.desc')}
        actions={
          <Button onClick={() => openSheet('new')}>
            <Plus />
            {t('sync.db.add')}
          </Button>
        }
      />
      <SyncTabs />
      <DataTable
        fixed
        minWidth="1056px"
        toolbar={
          <>
            <SearchInput value={query} onChange={setQuery} placeholder={t('sync.db.searchPh')} className="w-full sm:w-64" />
            <label className="flex cursor-pointer items-center gap-2 text-sm text-muted-foreground select-none sm:ml-auto">
              <Switch checked={showArchived} onCheckedChange={setShowArchived} />
              {t('sync.showArchived')}
            </label>
          </>
        }
        columns={columns}
        rows={rows}
        rowKey={(d) => d.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        onRowClick={openSheet}
        empty={
          empty ? (
            <EmptyState
              icon={<Database />}
              title={t('sync.db.emptyTitle')}
              description={t('sync.db.emptyDesc')}
              action={
                <Button onClick={() => openSheet('new')}>
                  <Plus />
                  {t('sync.db.add')}
                </Button>
              }
              className="py-6"
            />
          ) : undefined
        }
      />
      <p className="mt-3 text-xs text-muted-foreground">{t('sync.db.listNote')}</p>

      <SyncDatabaseSheet open={sheetOpen} onOpenChange={setSheetOpen} target={target} seq={seq} onCreated={(d) => openSheet(d)} onArchive={askArchive} />

      <ConfirmDialog
        open={archiveOpen}
        onOpenChange={setArchiveOpen}
        destructive
        title={t('sync.db.archiveTitle', { name: toArchive?.name ?? '' })}
        description={toArchive && toArchive.activeUsedByProcesses > 0 ? t('sync.db.archiveDescUsed', { count: toArchive.activeUsedByProcesses }) : t('sync.db.archiveDesc')}
        confirmLabel={t('sync.archive')}
        loading={archive.isPending}
        onConfirm={() =>
          toArchive &&
          archive.mutate(
            { id: toArchive.id, archive: true },
            {
              onSuccess: () => {
                notifyOk(t('notify.action.syncDbArchive'), toArchive.name)
                setArchiveOpen(false)
                setSheetOpen(false)
              },
              onError: (e) => {
                notifyFail(t('notify.action.syncDbArchive'), e)
                setArchiveOpen(false)
              },
            },
          )
        }
      />
    </>
  )
}

function TestCell({ db }: { db: SyncDatabase }) {
  const { t } = useTranslation()
  if (!db.lastTestAt) return <span className="text-xs text-muted-foreground">{t('sync.db.neverTested')}</span>
  const ok = db.lastTestStatus === 'OK'
  return (
    <Tooltip content={`${db.lastTestMessage ?? ''} · ${fmtDateTime(db.lastTestAt)}`}>
      <span className="flex max-w-full min-w-0 items-center gap-2 text-sm">
        <span className={cn('size-2 shrink-0 rounded-full', ok ? 'bg-success' : 'bg-danger')} aria-hidden />
        <span className={cn('shrink-0', ok ? 'text-success' : 'text-danger')}>{t(ok ? 'sync.db.testOkShort' : 'sync.db.testFailedShort')}</span>
        <span className="min-w-0 truncate text-xs text-muted-foreground">{fmtRelative(db.lastTestAt)}</span>
      </span>
    </Tooltip>
  )
}
