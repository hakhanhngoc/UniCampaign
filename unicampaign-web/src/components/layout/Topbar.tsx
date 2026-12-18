import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { Bell, Check, CheckCheck, KeyRound, LogOut, Menu, Monitor, Moon, Sun } from 'lucide-react'
import { useMe, logout } from '@/features/auth/api'
import { useCurrentWorkspace } from '@/features/auth/permissions'
import { useMarkAllRead, useMarkRead, useNotificationStream, useNotifications, useUnreadCount } from '@/features/notification/api'
import { NOTIFICATION_META, notificationBody, notificationLink, notificationReason, notificationTitle } from '@/features/notification/present'
import type { AppNotification } from '@/api/types'
import { LANGS, LANG_LABEL, type Lang } from '@/i18n'
import { useUiStore } from '@/stores/ui'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuCheckItem,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Dialog, SheetContent } from '@/components/ui/dialog'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/misc'
import { Flag } from '@/components/common/Flag'
import { cn, initials } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { fmtRelative } from '@/lib/format'
import { Brand } from './Brand'
import { SidebarNav } from './Sidebar'
import { WorkspaceSwitcher } from './WorkspaceSwitcher'

function LanguageMenu() {
  const { i18n, t } = useTranslation()
  const cur = (i18n.resolvedLanguage ?? 'vi') as Lang
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="sm" className="gap-1.5 px-2.5" aria-label={t('layout.language')}>
          <Flag lang={cur} />
          <span className="hidden text-[13px] sm:inline">{cur.toUpperCase()}</span>
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        {LANGS.map((l) => (
          <DropdownMenuCheckItem key={l} checked={l === cur} onSelect={() => void i18n.changeLanguage(l)}>
            <Flag lang={l} />
            {LANG_LABEL[l].label}
          </DropdownMenuCheckItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

function ThemeMenu() {
  const { t } = useTranslation()
  const theme = useUiStore((s) => s.theme)
  const setTheme = useUiStore((s) => s.setTheme)
  const Icon = theme === 'dark' ? Moon : theme === 'light' ? Sun : Monitor
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon" aria-label={t('layout.theme')}>
          <Icon className="text-muted-foreground" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        {(
          [
            ['light', Sun],
            ['dark', Moon],
            ['system', Monitor],
          ] as const
        ).map(([k, I]) => (
          <DropdownMenuCheckItem key={k} checked={theme === k} onSelect={() => setTheme(k)}>
            <I />
            {t(`layout.themes.${k}`)}
          </DropdownMenuCheckItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

/** Số mục mới nhất trong hộp chuông (SRS UC-23: 5–10 mục). */
const BELL_SIZE = 8

function Notifications() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [open, setOpen] = React.useState(false)
  useNotificationStream()
  const count = useUnreadCount().data?.count ?? 0
  const { data, isLoading } = useNotifications({ status: 'ALL', page: 0, size: BELL_SIZE })
  const markRead = useMarkRead()
  const markAll = useMarkAllRead()
  const items = data?.items ?? []

  const openItem = (n: AppNotification) => {
    setOpen(false)
    if (!n.readAt) markRead.mutate(n.id, { onError: (e) => notifyFail(t('notify.action.notificationRead'), e) })
    const to = notificationLink(n)
    if (to) navigate(to)
  }

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button
          variant="ghost"
          size="icon"
          className="relative"
          aria-label={count > 0 ? t('notif.bellUnread', { n: count }) : t('layout.notifications')}
        >
          <Bell className="text-muted-foreground" />
          {count > 0 && (
            <span
              data-testid="notif-badge"
              className="absolute top-1 left-[calc(50%+1px)] grid h-4 min-w-4 place-items-center rounded-full bg-brand-600 px-1 text-[10px] leading-none font-semibold text-white ring-2 ring-background"
            >
              {count > 99 ? '99+' : count}
            </span>
          )}
        </Button>
      </PopoverTrigger>
      <PopoverContent align="end" className="w-[24rem] max-w-[calc(100vw-1.5rem)] p-0">
        <div className="flex items-center justify-between gap-3 border-b px-4 py-3">
          <div className="flex min-w-0 items-baseline gap-2">
            <span className="text-sm font-semibold">{t('layout.notifications')}</span>
            {count > 0 && <span className="text-xs text-muted-foreground">{t('notif.unreadCount', { n: count })}</span>}
          </div>
          <Button
            variant="link"
            size="sm"
            className="h-auto shrink-0 px-0 text-xs"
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
        </div>
        {isLoading ? (
          <div className="space-y-3 px-4 py-4">
            {[0, 1, 2].map((i) => (
              <div key={i} className="h-10 animate-pulse rounded-lg bg-muted" />
            ))}
          </div>
        ) : items.length === 0 ? (
          <div className="flex flex-col items-center gap-2 px-4 py-10 text-sm text-muted-foreground">
            <Check className="size-5" />
            {t('notif.empty')}
          </div>
        ) : (
          <ul className="max-h-[26rem] overflow-y-auto">
            {items.map((n) => (
              <li key={n.id}>
                <NotificationRow n={n} onOpen={() => openItem(n)} />
              </li>
            ))}
          </ul>
        )}
        {items.length > 0 && (
          <div className="border-t p-1.5">
            <Button
              variant="ghost"
              size="sm"
              className="w-full"
              onClick={() => {
                setOpen(false)
                navigate('/notifications')
              }}
            >
              {t('notif.viewAll')}
            </Button>
          </div>
        )}
      </PopoverContent>
    </Popover>
  )
}

function NotificationRow({ n, onOpen }: { n: AppNotification; onOpen: () => void }) {
  const { t } = useTranslation()
  const meta = NOTIFICATION_META[n.type]
  const reason = notificationReason(n)
  const unread = !n.readAt
  return (
    <button
      type="button"
      onClick={onOpen}
      data-unread={unread || undefined}
      className={cn(
        'flex w-full cursor-pointer gap-3 border-b px-4 py-3 text-left transition last:border-0 hover:bg-muted/60',
        unread && 'bg-brand-50/60 dark:bg-brand-500/10',
      )}
    >
      <span className={cn('grid size-8 shrink-0 place-items-center rounded-full [&_svg]:size-4', meta.tone)}>
        {React.createElement(meta.icon)}
      </span>
      <span className="min-w-0 flex-1">
        <span className={cn('block text-sm', unread ? 'font-semibold' : 'font-medium')}>{notificationTitle(n, t)}</span>
        <span className="line-clamp-3 text-xs text-muted-foreground [overflow-wrap:anywhere]">{notificationBody(n, t)}</span>
        {reason && (
          <span className="mt-0.5 line-clamp-2 text-xs text-danger [overflow-wrap:anywhere]">
            {t('notif.reason', { reason })}
          </span>
        )}
        <span className="mt-1 block text-[11px] text-muted-foreground">{fmtRelative(n.createdAt)}</span>
      </span>
      {unread && <span className="mt-1.5 size-2 shrink-0 rounded-full bg-brand-500" aria-label={t('notif.unread')} />}
    </button>
  )
}

function UserMenu() {
  const { t } = useTranslation()
  const { data } = useMe()
  const ws = useCurrentWorkspace()
  const navigate = useNavigate()
  const u = data?.user
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <button className="flex cursor-pointer items-center gap-2.5 rounded-full p-0.5 pr-1 outline-none focus-visible:ring-[3px] focus-visible:ring-ring md:rounded-xl md:pr-2.5 md:hover:bg-muted">
          <span className="grid size-8 place-items-center rounded-full bg-gradient-to-br from-brand-400 to-brand-700 text-xs font-semibold text-white">{initials(u?.fullName ?? u?.username)}</span>
          <span className="hidden text-left leading-tight md:block">
            <span className="block max-w-36 truncate text-[13px] font-semibold">{u?.fullName ?? u?.username}</span>
            <span className="block text-[11px] text-muted-foreground">
              {u?.systemRole === 'SUPER_ADMIN' ? t('role.SUPER_ADMIN') : ws?.role ? t(`role.${ws.role}`) : ''}
            </span>
          </span>
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-60">
        <DropdownMenuLabel className="font-normal">
          <div className="text-sm font-semibold text-foreground">{u?.fullName}</div>
          <div className="truncate text-xs">{u?.email ?? u?.username}</div>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={() => navigate('/profile')}>
          <KeyRound />
          {t('layout.profile')}
        </DropdownMenuItem>
        <DropdownMenuSeparator />
        <DropdownMenuItem
          variant="destructive"
          onSelect={async () => {
            await logout()
            navigate('/login', { replace: true })
          }}
        >
          <LogOut />
          {t('layout.logout')}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

export function Topbar() {
  const { t } = useTranslation()
  const [mobileOpen, setMobileOpen] = React.useState(false)
  return (
    <header className="sticky top-0 z-30 flex h-16 items-center gap-2 border-b bg-background/80 px-4 backdrop-blur-md md:px-6">
      <Button variant="ghost" size="icon" className="lg:hidden" onClick={() => setMobileOpen(true)} aria-label={t('layout.menu')}>
        <Menu />
      </Button>
      <div className="lg:hidden">
        <Brand />
      </div>
      <div className="ml-auto flex items-center gap-1">
        <LanguageMenu />
        <ThemeMenu />
        <Notifications />
        <div className="mx-1.5 h-6 w-px bg-border" />
        <UserMenu />
      </div>

      <Dialog open={mobileOpen} onOpenChange={setMobileOpen}>
        <SheetContent className="right-auto left-0 max-w-[290px] border-r border-l-0 data-[state=closed]:slide-out-to-left data-[state=open]:slide-in-from-left">
          <div className="flex h-16 items-center px-5">
            <Brand />
          </div>
          <div className="px-4 pb-4">
            <WorkspaceSwitcher />
          </div>
          <div className="flex-1 overflow-y-auto px-4 pb-6">
            <SidebarNav onNavigate={() => setMobileOpen(false)} />
          </div>
        </SheetContent>
      </Dialog>
    </header>
  )
}
