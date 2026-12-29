import * as React from 'react'
import { createBrowserRouter, Navigate } from 'react-router-dom'
import { AppShell } from '@/components/layout/AppShell'
import { FullScreenLoader, HomeRedirect, RequireAuth, RequirePermission } from '@/components/layout/guards'
import { ForbiddenPage, NotFoundPage } from '@/pages/misc/StatusPages'

const L = (f: () => Promise<{ default: React.ComponentType }>) => {
  const C = React.lazy(f)
  return (
    <React.Suspense fallback={<FullScreenLoader />}>
      <C />
    </React.Suspense>
  )
}

export const router = createBrowserRouter([
  { path: '/login', element: L(() => import('@/pages/auth/LoginPage')) },
  { path: '/auth/vsa/callback', element: L(() => import('@/pages/auth/VsaCallbackPage')) },
  {
    element: <RequireAuth needWorkspace={false} />,
    children: [{ path: '/select-workspace', element: L(() => import('@/pages/auth/SelectWorkspacePage')) }],
  },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <AppShell />,
        children: [
          { index: true, element: <HomeRedirect /> },
          { path: '/dashboard', element: <RequirePermission perm="REPORT_VIEW">{L(() => import('@/pages/dashboard/DashboardPage'))}</RequirePermission> },
          { path: '/campaigns', element: <RequirePermission perm="CAMPAIGN_VIEW">{L(() => import('@/pages/campaigns/CampaignsPage'))}</RequirePermission> },
          { path: '/campaigns/groups/:id', element: <RequirePermission perm="CAMPAIGN_VIEW">{L(() => import('@/pages/campaigns/groups/GroupDetailPage'))}</RequirePermission> },
          { path: '/campaigns/new', element: <RequirePermission perm="CAMPAIGN_CREATE">{L(() => import('@/pages/campaigns/wizard/CampaignWizardPage'))}</RequirePermission> },
          { path: '/campaigns/:id', element: <RequirePermission perm="CAMPAIGN_VIEW">{L(() => import('@/pages/campaigns/CampaignDetailPage'))}</RequirePermission> },
          { path: '/campaigns/:id/edit', element: <RequirePermission perm="CAMPAIGN_UPDATE">{L(() => import('@/pages/campaigns/wizard/CampaignWizardPage'))}</RequirePermission> },
          { path: '/approvals', element: <RequirePermission perm="CAMPAIGN_APPROVE">{L(() => import('@/pages/approvals/ApprovalsPage'))}</RequirePermission> },
          { path: '/segments', element: <RequirePermission perm="SEGMENT_VIEW">{L(() => import('@/pages/segments/SegmentsPage'))}</RequirePermission> },
          { path: '/segments/new', element: <RequirePermission perm="SEGMENT_MANAGE">{L(() => import('@/pages/segments/CreateSegmentPage'))}</RequirePermission> },
          { path: '/segments/:id', element: <RequirePermission perm="SEGMENT_VIEW">{L(() => import('@/pages/segments/SegmentDetailPage'))}</RequirePermission> },
          { path: '/workspace', element: <RequirePermission perm="WORKSPACE_VIEW">{L(() => import('@/pages/workspace/WorkspacePage'))}</RequirePermission> },
          { path: '/workspace/members', element: <RequirePermission perm="WORKSPACE_VIEW">{L(() => import('@/pages/workspace/MembersPage'))}</RequirePermission> },
          { path: '/price-quotes', element: L(() => import('@/pages/price/PriceQuotesPage')) },
          { path: '/audit-logs', element: <RequirePermission perm="AUDIT_VIEW">{L(() => import('@/pages/audit/AuditLogPage'))}</RequirePermission> },
          { path: '/admin/dashboard', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/AdminDashboardPage'))}</RequirePermission> },
          { path: '/admin/workspaces', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/AdminWorkspacesPage'))}</RequirePermission> },
          { path: '/admin/users', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/AdminUsersPage'))}</RequirePermission> },
          { path: '/admin/roles', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/RolesPage'))}</RequirePermission> },
          { path: '/admin/sending', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/SendingSettingsPage'))}</RequirePermission> },
          { path: '/admin/ussd-scripts', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/UssdScriptsPage'))}</RequirePermission> },
          { path: '/admin/ussd-scripts/new', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/UssdScriptEditorPage'))}</RequirePermission> },
          { path: '/admin/ussd-scripts/:id/edit', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/UssdScriptEditorPage'))}</RequirePermission> },
          { path: '/admin/ussd-webservices', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/UssdWebservicesPage'))}</RequirePermission> },
          { path: '/admin/subscriber-data', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/SubscriberDataPage'))}</RequirePermission> },
          { path: '/admin/sync', element: <Navigate to="/admin/sync/processes" replace /> },
          { path: '/admin/sync/processes', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncProcessesPage'))}</RequirePermission> },
          { path: '/admin/sync/processes/new', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncProcessFormPage'))}</RequirePermission> },
          { path: '/admin/sync/processes/:id', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncProcessDetailPage'))}</RequirePermission> },
          { path: '/admin/sync/processes/:id/edit', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncProcessFormPage'))}</RequirePermission> },
          { path: '/admin/sync/databases', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncDatabasesPage'))}</RequirePermission> },
          { path: '/admin/sync/history', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncHistoryPage'))}</RequirePermission> },
          { path: '/admin/sync/history/:runId', element: <RequirePermission superAdmin>{L(() => import('@/pages/admin/sync/SyncRunDetailPage'))}</RequirePermission> },
          { path: '/notifications', element: L(() => import('@/pages/notifications/NotificationsPage')) },
          { path: '/profile', element: L(() => import('@/pages/profile/ProfilePage')) },
          { path: '/403', element: <ForbiddenPage /> },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
])
