import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { Loader2 } from 'lucide-react'
import { toast } from 'sonner'
import { WORKSPACE_FORBIDDEN_EVENT } from '@/api/client'
import type { Permission } from '@/api/types'
import { useMe } from '@/features/auth/api'
import { useCan, useIsSuperAdmin } from '@/features/auth/permissions'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import { firstAllowedPath } from './nav'

export function FullScreenLoader() {
  return (
    <div className="grid min-h-screen place-items-center">
      <Loader2 className="size-6 animate-spin text-brand-500" />
    </div>
  )
}

/** Cần đăng nhập + /me đã tải. Không có workspace hợp lệ → /select-workspace. */
export function RequireAuth({ needWorkspace = true }: { needWorkspace?: boolean }) {
  const { t } = useTranslation()
  const token = useAuthStore((s) => s.accessToken)
  const loc = useLocation()
  const { data, isLoading, isError, refetch } = useMe()
  const wsId = useUiStore((s) => s.workspaceId)
  const setWs = useUiStore((s) => s.setWorkspaceId)

  const valid = data?.workspaces.some((w) => w.id === wsId && w.status === 'ACTIVE')

  // API trả 403 trong workspace đang mở ⇒ tải lại /me ngay: bị gỡ khỏi / khoá workspace thì chuyển trang ở dưới
  React.useEffect(() => {
    const onForbidden = () => void refetch()
    window.addEventListener(WORKSPACE_FORBIDDEN_EVENT, onForbidden)
    return () => window.removeEventListener(WORKSPACE_FORBIDDEN_EVENT, onForbidden)
  }, [refetch])

  // Workspace đang mở vừa hết hiệu lực (bị gỡ / bị khoá) ⇒ báo một lần trước khi chuyển trang
  const lastValid = React.useRef<{ id: number; name: string } | null>(null)
  React.useEffect(() => {
    if (!data) return
    if (valid && wsId != null) {
      lastValid.current = { id: wsId, name: data.workspaces.find((w) => w.id === wsId)?.name ?? '' }
      return
    }
    if (lastValid.current && lastValid.current.id === wsId) {
      toast.warning(t('errors.workspaceRevoked', { name: lastValid.current.name }), { duration: 10_000 })
    }
    lastValid.current = null
  }, [data, valid, wsId, t])
  // Chỉ có 1 workspace → tự chọn
  React.useEffect(() => {
    if (data && !valid) {
      const active = data.workspaces.filter((w) => w.status === 'ACTIVE')
      if (active.length === 1) setWs(active[0].id)
    }
  }, [data, valid, setWs])

  if (!token) return <Navigate to={`/login?redirect=${encodeURIComponent(loc.pathname + loc.search)}`} replace />
  if (isLoading) return <FullScreenLoader />
  if (isError || !data) return <Navigate to="/login" replace />
  if (needWorkspace && !valid) {
    const active = data.workspaces.filter((w) => w.status === 'ACTIVE')
    if (active.length === 1) return <FullScreenLoader />
    return <Navigate to="/select-workspace" replace />
  }
  return <Outlet />
}

/** Chặn route theo quyền (UX — BE vẫn kiểm tra thật). */
export function RequirePermission({ perm, superAdmin, children }: { perm?: Permission; superAdmin?: boolean; children: React.ReactNode }) {
  const can = useCan()
  const isSa = useIsSuperAdmin()
  const ok = superAdmin ? isSa : perm ? can(perm) : true
  if (!ok) return <Navigate to="/403" replace />
  return <>{children}</>
}

/** Route "/" (sau đăng nhập, chọn / đổi workspace, nút "Về tổng quan"): tới trang đầu tiên có quyền — QA DEV-103. */
export function HomeRedirect() {
  const can = useCan()
  const isSa = useIsSuperAdmin()
  return <Navigate to={firstAllowedPath(can, isSa)} replace />
}
