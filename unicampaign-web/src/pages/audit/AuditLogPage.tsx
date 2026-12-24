import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowLeftRight, Download, Eye, ScrollText } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { AuditLog, AuditMode, AuditStatus } from '@/api/types'
import { exportAuditLogs, useAuditExternalCalls, useAuditLogs, useAuditMode } from '@/features/admin/api'
import { useIsSuperAdmin } from '@/features/auth/permissions'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { DateRangeFilter } from '@/components/common/DateRangeFilter'
import { Button } from '@/components/ui/button'
import { Badge, StatusDot, type BadgeVariant } from '@/components/ui/badge'
import { Select } from '@/components/ui/select'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Skeleton, Tabs, TabsContent, TabsList, TabsTrigger, Tooltip } from '@/components/ui/misc'
import { fmtDateTime } from '@/lib/format'
import { notifyFail } from '@/lib/notify'
import { ExternalCallItem, ExternalCallsTab } from './ExternalCallViews'

// Đúng các mã BE đang ghi (QA DEV-009) — giữ đồng bộ với DYNAMIC.auditAction / auditEntity của check-i18n.mjs và CT §8
const ACTIONS = ['LOGIN', 'CREATE', 'UPDATE', 'DELETE', 'SUBMIT', 'APPROVE', 'REJECT', 'PAUSE', 'RESUME', 'CANCEL', 'LOCK', 'UNLOCK', 'CHANGE_ROLE', 'CHANGE_PASSWORD', 'RESET_PASSWORD', 'IMPORT', 'EXPORT', 'TEST', 'TEST_SEND', 'TEST_CHARGE', 'ARCHIVE', 'UNARCHIVE', 'RUN', 'SUBMIT_CHAIN', 'APPROVE_CHAIN', 'REJECT_CHAIN', 'PAUSE_CHAIN', 'RESUME_CHAIN', 'STOP_CHAIN', 'CLONE_CHAIN', 'ADD_TO_GROUP', 'REMOVE_FROM_GROUP', 'RERUN']
const ENTITIES = ['USER', 'WORKSPACE', 'MEMBER', 'ROLE_PERMISSION', 'PRICE_QUOTE', 'CAMPAIGN', 'CAMPAIGN_GROUP', 'SEGMENT', 'SENDER_NUMBER', 'NOTIFICATION_SETTING', 'MAIL_SETTING', 'CHARGING_GATEWAY', 'UMONEY_GATEWAY', 'BCCS3_SOURCE', 'AUDIT_LOG', 'DASHBOARD', 'DB_CONNECTION', 'SYNC_PROCESS', 'SYNC_DEPENDENCY', 'SYNC_TARGET_TABLE', 'SYNC_RUN', 'SUBSCRIBER_SNAPSHOT']
const STATUSES: AuditStatus[] = ['SUCCESS', 'FAILED']
const TONE: Record<string, BadgeVariant> = {
  CREATE: 'success',
  APPROVE: 'success',
  UNLOCK: 'success',
  RESUME: 'success',
  DELETE: 'danger',
  REJECT: 'danger',
  CANCEL: 'danger',
  LOCK: 'warning',
  PAUSE: 'warning',
  RESET_PASSWORD: 'warning',
  UPDATE: 'info',
  CHANGE_ROLE: 'info',
  CHANGE_PASSWORD: 'info',
  SUBMIT: 'brand',
  RUN: 'brand',
  ARCHIVE: 'warning',
  UNARCHIVE: 'success',
  SUBMIT_CHAIN: 'brand',
  APPROVE_CHAIN: 'success',
  REJECT_CHAIN: 'danger',
  PAUSE_CHAIN: 'warning',
  RESUME_CHAIN: 'success',
  STOP_CHAIN: 'danger',
  CLONE_CHAIN: 'success',
  ADD_TO_GROUP: 'info',
  REMOVE_FROM_GROUP: 'warning',
}

function AuditStatusBadge({ status }: { status: AuditStatus }) {
  const { t } = useTranslation()
  return <StatusDot variant={status === 'FAILED' ? 'danger' : 'success'}>{t(`auditStatus.${status}`)}</StatusDot>
}

/** detailJson pretty-print; không parse được thì hiện nguyên chuỗi. */
function prettyJson(raw: string | null) {
  if (!raw) return '—'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
}

/** Request / response nguyên văn với hệ thống ngoài của thao tác (chế độ DEV, V30). */
function AuditExternalCalls({ log }: { log: AuditLog }) {
  const { t } = useTranslation()
  const q = useAuditExternalCalls(log.id, (log.externalCallCount ?? 0) > 0)
  if (!log.externalCallCount) return null
  return (
    <div data-testid="audit-external-calls">
      <div className="mb-1.5 text-xs text-muted-foreground">{t('audit.ext.title', { n: log.externalCallCount })}</div>
      {q.isLoading && <Skeleton className="h-24" />}
      {q.isError && <div className="text-sm text-danger">{errorMessage(q.error)}</div>}
      <div className="grid gap-2">
        {q.data?.map((c, i) => <ExternalCallItem key={c.id} call={c} index={i} defaultOpen={q.data.length === 1} />)}
      </div>
    </div>
  )
}

/**
 * Popup chỉ đọc — thông tin dòng lấy từ dòng đã tải (SRS 3.1.9, QA DEV-008). Chế độ DEV: thêm chi tiết JSON và tải
 * request / response với hệ thống ngoài; PROD: không có cả hai (BE cũng không trả).
 */
function AuditDetailDialog({ log, mode, onClose }: { log: AuditLog | null; mode: AuditMode | undefined; onClose: () => void }) {
  const { t } = useTranslation()
  const rows: [string, React.ReactNode][] = log
    ? [
        [t('audit.time'), fmtDateTime(log.createdAt)],
        [t('audit.actor'), log.actor],
        ['IP', log.ip ?? '—'],
        [t('audit.action'), t(`auditAction.${log.actionType}`, { defaultValue: log.actionType })],
        [t('audit.entity'), `${t(`auditEntity.${log.entityType}`, { defaultValue: log.entityType })}${log.entityId ? ` #${log.entityId}` : ''}`],
        [t('audit.workspaceId'), log.workspaceId ?? '—'],
        [t('common.status'), <AuditStatusBadge status={log.status} />],
        [t('audit.errorCode'), log.errorCode ? <span className="font-mono">{log.errorCode}</span> : '—'],
      ]
    : []
  return (
    <Dialog open={!!log} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className={mode === 'DEV' ? 'max-w-4xl' : 'max-w-2xl'} aria-describedby={undefined}>
        <DialogHeader>
          <DialogTitle>{t('audit.detailTitle')}</DialogTitle>
        </DialogHeader>
        {log && (
          <div className="grid max-h-[70vh] gap-4 overflow-auto text-sm scrollbar-thin">
            <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2">
              {rows.map(([k, v]) => (
                <div key={k} className="min-w-0">
                  <dt className="text-xs text-muted-foreground">{k}</dt>
                  <dd className="mt-0.5 font-medium break-words">{v}</dd>
                </div>
              ))}
              <div className="sm:col-span-2">
                <dt className="text-xs text-muted-foreground">{t('audit.summary')}</dt>
                <dd className="mt-0.5">{log.summary ?? '—'}</dd>
              </div>
            </dl>
            {mode === 'DEV' ? (
              <>
                <div>
                  <div className="mb-1.5 text-xs text-muted-foreground">{t('audit.detail')}</div>
                  <pre className="max-h-72 overflow-auto rounded-lg border bg-muted/50 p-3 font-mono text-xs whitespace-pre-wrap break-all scrollbar-thin">{prettyJson(log.detailJson)}</pre>
                </div>
                <AuditExternalCalls log={log} />
              </>
            ) : (
              <div className="rounded-lg border border-dashed px-3 py-2 text-xs text-muted-foreground">{t('audit.prodNoDetail')}</div>
            )}
          </div>
        )}
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>
            {t('common.close')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

export default function AuditLogPage() {
  const { t } = useTranslation()
  const [page, setPage] = React.useState(0)
  const [f, setF] = React.useState({ actor: '', actionType: '', entityType: '', status: '', from: '', to: '' })
  const set = (k: keyof typeof f, v: string) => {
    setF((x) => ({ ...x, [k]: v }))
    setPage(0)
  }
  const list = useAuditLogs({ page, size: 20, ...f })
  const [exporting, setExporting] = React.useState(false)
  const [viewing, setViewing] = React.useState<AuditLog | null>(null)
  const mode = useAuditMode().data?.mode
  const superAdmin = useIsSuperAdmin()

  // IP chỉ hiện khi khung bảng đủ rộng (xem đủ trong chi tiết) để cột Nội dung không bị bóp
  const IP = 'hidden @min-[1240px]:table-cell'
  const columns: Column<AuditLog>[] = [
    { key: 'time', header: t('audit.time'), width: '160px', cell: (a) => <div className="truncate text-[13px] tabular">{fmtDateTime(a.createdAt)}</div> },
    { key: 'actor', header: t('audit.actor'), width: '120px', headerClassName: 'whitespace-normal',  cell: (a) => <div className="truncate font-medium" title={a.actor}>{a.actor}</div> },
    {
      key: 'action',
      header: t('audit.action'),
      width: '136px',
      cell: (a) => {
        const label = t(`auditAction.${a.actionType}`, { defaultValue: a.actionType })
        return (
          <Badge variant={TONE[a.actionType] ?? 'neutral'} className="max-w-full" title={label}>
            <span className="truncate">{label}</span>
          </Badge>
        )
      },
    },
    {
      key: 'entity',
      header: t('audit.entity'),
      width: '136px',
      cell: (a) => {
        const label = `${t(`auditEntity.${a.entityType}`, { defaultValue: a.entityType })}${a.entityId ? ` #${a.entityId}` : ''}`
        return (
          <div className="truncate text-[13px] text-muted-foreground" title={label}>
            {label}
          </div>
        )
      },
    },
    { key: 'status', header: t('common.status'), width: '128px', cell: (a) => <AuditStatusBadge status={a.status} /> },
    { key: 'summary', header: t('audit.summary'), cell: (a) => <div className="truncate text-[13px]" title={a.summary ?? undefined}>{a.summary}</div> },
    { key: 'ip', header: 'IP', width: '112px', headerClassName: IP, className: IP, cell: (a) => <div className="truncate font-mono text-xs text-muted-foreground" title={a.ip ?? undefined}>{a.ip}</div> },
    ...(mode === 'DEV'
      ? [
          {
            key: 'ext',
            header: t('audit.ext.column'),
            align: 'center' as const,
            width: '112px',
            cell: (a: AuditLog) =>
              a.externalCallCount ? (
                <Badge variant="info" title={t('audit.ext.title', { n: a.externalCallCount })}>
                  <ArrowLeftRight className="size-3" />
                  {a.externalCallCount}
                </Badge>
              ) : null,
          },
        ]
      : []),
    {
      key: 'view',
      header: '',
      width: '48px',
      cell: (a) => (
        <Button variant="ghost" size="icon-sm" aria-label={t('audit.view')} title={t('audit.view')} onClick={() => setViewing(a)}>
          <Eye />
        </Button>
      ),
    },
  ]

  /* bảng thao tác — đặt trong tab khi chế độ DEV và là SUPER_ADMIN */
  const actionTable = (
    <DataTable
      className="@container"
      fixed
      minWidth={mode === 'DEV' ? '1052px' : '940px'}
      dense
      toolbar={
        <>
          <SearchInput value={f.actor} onChange={(v) => set('actor', v)} placeholder={t('audit.actorPh')} className="sm:w-56" />
          <Select className="w-40" value={f.actionType} onValueChange={(v) => set('actionType', v)} allLabel={t('audit.allActions')} options={ACTIONS.map((a) => ({ value: a, label: t(`auditAction.${a}`) }))} />
          <Select className="w-44" value={f.entityType} onValueChange={(v) => set('entityType', v)} allLabel={t('audit.allEntities')} options={ENTITIES.map((a) => ({ value: a, label: t(`auditEntity.${a}`) }))} />
          <Select className="w-40" value={f.status} onValueChange={(v) => set('status', v)} allLabel={t('common.allStatus')} options={STATUSES.map((s) => ({ value: s, label: t(`auditStatus.${s}`) }))} aria-label={t('common.status')} />
          {/* SRS UniCampaign BR-17.6: một lần tra cứu / xuất tối đa 90 ngày (BE cũng chặn) */}
          <DateRangeFilter
            clearable
            maxDays={90}
            className="ml-auto"
            value={{ from: f.from, to: f.to }}
            onChange={(r) => {
              setF((x) => ({ ...x, ...r }))
              setPage(0)
            }}
          />
        </>
      }
      columns={columns}
      rows={list.data?.items}
      rowKey={(a) => a.id}
      loading={list.isLoading}
      error={list.isError ? errorMessage(list.error) : undefined}
      meta={list.data?.meta}
      onPageChange={setPage}
    />
  )

  return (
    <>
      <PageHeader
        icon={<ScrollText />}
        title={t('nav.auditLogs')}
        description={t('audit.desc')}
        actions={
          <>
            {mode && (
              <Tooltip content={t(`auditMode.hint.${mode}`)}>
                <Badge variant={mode === 'DEV' ? 'warning' : 'neutral'} data-testid="audit-mode">
                  {t('auditMode.label', { mode })}
                </Badge>
              </Tooltip>
            )}
            <Button
              variant="outline"
              loading={exporting}
              onClick={async () => {
                setExporting(true)
                try {
                  await exportAuditLogs(f)
                } catch (e) {
                  notifyFail(t('notify.action.export'), e)
                } finally {
                  setExporting(false)
                }
              }}
            >
              <Download />
              {t('common.exportExcel')}
            </Button>
          </>
        }
      />
      {mode === 'DEV' && superAdmin ? (
        <Tabs defaultValue="actions">
          <TabsList className="mb-4">
            <TabsTrigger value="actions">{t('audit.tabActions')}</TabsTrigger>
            <TabsTrigger value="external">
              <ArrowLeftRight />
              {t('audit.tabExternal')}
            </TabsTrigger>
          </TabsList>
          <TabsContent value="actions">{actionTable}</TabsContent>
          <TabsContent value="external">
            <ExternalCallsTab />
          </TabsContent>
        </Tabs>
      ) : (
        actionTable
      )}
      <AuditDetailDialog log={viewing} mode={mode} onClose={() => setViewing(null)} />
    </>
  )
}
