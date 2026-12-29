import {
  BadgeCheck,
  Building2,
  ChartColumn,
  Contact,
  DatabaseZap,
  LayoutDashboard,
  ListTree,
  Layers,
  Megaphone,
  ScrollText,
  Send,
  ShieldCheck,
  UserCog,
  Users,
  UsersRound,
  Wallet,
  Webhook,
  type LucideIcon,
} from 'lucide-react'
import type { Permission } from '@/api/types'

export interface NavItem {
  key: string
  to: string
  icon: LucideIcon
  /** Quyền cần trong workspace hiện tại. */
  perm?: Permission
  /** Chỉ SUPER_ADMIN. */
  superAdmin?: boolean
  /** Hiện nếu SUPER_ADMIN hoặc có perm. */
  badge?: 'approvals'
}
export interface NavGroup {
  key: string
  items: NavItem[]
}

export const NAV: NavGroup[] = [
  {
    key: 'operate',
    items: [
      { key: 'dashboard', to: '/dashboard', icon: LayoutDashboard, perm: 'REPORT_VIEW' },
      { key: 'campaigns', to: '/campaigns', icon: Megaphone, perm: 'CAMPAIGN_VIEW' },
      { key: 'approvals', to: '/approvals', icon: BadgeCheck, perm: 'CAMPAIGN_APPROVE', badge: 'approvals' },
      { key: 'segments', to: '/segments', icon: UsersRound, perm: 'SEGMENT_VIEW' },
    ],
  },
  {
    key: 'workspace',
    items: [
      { key: 'workspaceInfo', to: '/workspace', icon: Building2, perm: 'WORKSPACE_VIEW' },
      { key: 'members', to: '/workspace/members', icon: UserCog, perm: 'WORKSPACE_VIEW' },
      { key: 'priceQuotes', to: '/price-quotes', icon: Wallet },
      { key: 'auditLogs', to: '/audit-logs', icon: ScrollText, perm: 'AUDIT_VIEW' },
    ],
  },
  {
    key: 'system',
    items: [
      { key: 'systemDashboard', to: '/admin/dashboard', icon: ChartColumn, superAdmin: true },
      { key: 'adminWorkspaces', to: '/admin/workspaces', icon: Layers, superAdmin: true },
      { key: 'adminUsers', to: '/admin/users', icon: Users, superAdmin: true },
      { key: 'adminRoles', to: '/admin/roles', icon: ShieldCheck, superAdmin: true },
      { key: 'adminSending', to: '/admin/sending', icon: Send, superAdmin: true },
      { key: 'adminUssdScripts', to: '/admin/ussd-scripts', icon: ListTree, superAdmin: true },
      { key: 'adminUssdWebservices', to: '/admin/ussd-webservices', icon: Webhook, superAdmin: true },
      { key: 'sync', to: '/admin/sync', icon: DatabaseZap, superAdmin: true },
      { key: 'subscriberData', to: '/admin/subscriber-data', icon: Contact, superAdmin: true },
    ],
  },
]

/**
 * Trang chủ theo quyền (QA DEV-103): mục menu đầu tiên người dùng được vào, theo đúng thứ tự sidebar — thay cho
 * '/dashboard' gán cứng (Tổng quan cần REPORT_VIEW; ma trận có thể bỏ quyền này). Bảng giá không cần quyền nên luôn có.
 */
export function firstAllowedPath(can: (p: Permission) => boolean, isSuperAdmin: boolean): string {
  for (const group of NAV) {
    for (const item of group.items) {
      if (item.superAdmin ? isSuperAdmin : !item.perm || can(item.perm)) return item.to
    }
  }
  return '/price-quotes'
}
