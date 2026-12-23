import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router-dom'
import { Bell, Check, CheckCheck, ExternalLink } from 'lucide-react'
import type { AppNotification, NotificationFilter } from '@/api/types'
import { useMarkAllRead, useMarkRead, useNotifications, useUnreadCount } from '@/features/notification/api'
import { NOTIFICATION_META, notificationBody, notificationLink, notificationReason, notificationTitle } from '@/features/notification/present'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { StatusDot } from '@/components/ui/badge'
import { Tabs, TabsList, TabsTrigger, Tooltip } from '@/components/ui/misc'
import { fmtDateTimeSec } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'
import { cn } from '@/lib/utils'

const FILTERS: NotificationFilter[] = ['ALL', 'UNREAD', 'READ']
/** SRS UC-23: 20 mục / trang. */
const PAGE_SIZE = 20

export default function NotificationsPage() {
  const { t } = useTranslation()
  const [sp, setSp] = useSearchParams()
  const status = (FILTERS as string[]).includes(sp.get('status') ?? '') ? (sp.get('status') as NotificationFilter) : 'ALL'
  const page = Math.max(0, Number(sp.get('page')) || 0)
  const { data, isLoading, error } = useNotifications({ status, page, size: PAGE_SIZE })
  const count = useUnreadCount().data?.count ?? 0
  const markRead = useMarkRead()
  const markAll = useMarkAllRead()

  const go = (next: { status?: NotificationFilter; page?: number }) => {
    const n = new URLSearchParams(sp)
    const s = next.status ?? status
    if (s === 'ALL') n.delete('status')
    else n.set('status', s)
    const p = next.page ?? 0
    if (p > 0) n.set('page', String(p))
    else n.delete('page')
    setSp(n, { replace: true })
  }

  const read = (n: AppNotification) =>
    markRead.mutate(n.id, { onError: (e) => notifyFail(t('notify.action.notificationRead'), e) })

  const columns: Column<AppNotification>[] = [
    {
      key: 'type',
      header: t('notif.col.type'),
      width: '15rem',
      cell: (n) => {
        const meta = NOTIFICATION_META[n.type]
        return (
          <span className="flex min-w-0 items-center gap-2.5">
            <span className={cn('grid size-8 shrink-0 place-items-center rounded-full [&_svg]:size-4', meta.tone)}>{React.createElement(meta.icon)}</span>
            <span className={cn('min-w-0 truncate text-sm', !n.readAt && 'font-semibold')} title={notificationTitle(n, t)}>
              {notificationTitle(n, t)}
            </span>
          </span>
        )
      },
    },
    {
      key: 'content',
      header: t('notif.col.content'),
      cell: (n) => {
        const reason = notificationReason(n)
        const body = notificationBody(n, t)
        const why = reason ? t('notif.reason', { reason }) : null
        return (
          <span className="block min-w-0">
            <span className="block truncate text-sm" title={body}>
              {body}
            </span>
            {why && (
              <span className="mt-0.5 block truncate text-xs text-danger" title={why}>
                {why}
              </span>
            )}
          </span>
        )
      },
    },
    {
      key: 'time',
      header: t('notif.col.time'),
      width: '11rem',
      cell: (n) => <span className="text-sm whitespace-nowrap tabular">{fmtDateTimeSec(n.createdAt)}</span>,
    },
    {
      key: 'status',
      header: t('common.status'),
      width: '8rem',
      cell: (n) => <StatusDot variant={n.readAt ? 'neutral' : 'brand'}>{n.readAt ? t('notif.read') : t('notif.unread')}</StatusDot>,
    },
    {
      key: 'actions',
      header: '',
      align: 'right',
      width: '6rem',
      cell: (n) => {
        const to = notificationLink(n)
        return (
          <span className="inline-flex items-center gap-0.5" onClick={(e) => e.stopPropagation()}>
            {!n.readAt && (
              <Tooltip content={t('notif.markRead')}>
                <Button variant="ghost" size="icon-sm" aria-label={t('notif.markRead')} disabled={markRead.isPending} onClick={() => read(n)}>
                  <Check />
                </Button>
              </Tooltip>
            )}
            {to && (
              <Tooltip content={t('notif.openCampaign')}>
                <Button variant="ghost" size="icon-sm" asChild>
                  <Link to={to} aria-label={t('notif.openCampaign')} onClick={() => !n.readAt && read(n)}>
                    <ExternalLink />
                  </Link>
                </Button>
              </Tooltip>
            )}
          </span>
        )
      },
    },
  ]

  return (
    <>
      <PageHeader
        icon={<Bell />}
        title={t('notif.pageTitle')}
        description={t('notif.pageDesc')}
        actions={
          <Button
            variant="outline"
            disabled={count === 0 || markAll.isPending}
            onClick={() =>
              markAll.mutate(undefined, {
                onSuccess: () => notifyOk(t('notify.action.notificationReadAll')),
                onError: (e) => notifyFail(t('notify.action.notificationReadAll'), e),
              })
            }
          >
            <CheckCheck />
            {t('notif.markAllRead')}
          </Button>
        }
      />
      <Tabs value={status} onValueChange={(v) => go({ status: v as NotificationFilter })}>
        <TabsList className="mb-4">
          {FILTERS.map((f) => (
            <TabsTrigger key={f} value={f}>
              {t(`notif.filter.${f}`)}
              {f === 'UNREAD' && count > 0 && <span className="rounded-full bg-brand-600 px-1.5 text-[11px] font-semibold text-white tabular">{count > 99 ? '99+' : count}</span>}
            </TabsTrigger>
          ))}
        </TabsList>
      </Tabs>
      <DataTable
        fixed
        minWidth="880px"
        columns={columns}
        rows={data?.items}
        rowKey={(n) => n.id}
        loading={isLoading}
        error={error ? (error as Error).message : undefined}
        meta={data?.meta}
        onPageChange={(p) => go({ page: p })}
        numbered={false}
        empty={<EmptyState icon={<Check />} title={status === 'ALL' ? t('notif.empty') : t(`notif.emptyFilter.${status}`)} />}
        rowClassName={(n) => (n.readAt ? undefined : 'bg-brand-50/50 dark:bg-brand-500/10')}
      />
    </>
  )
}
