import * as React from 'react'
import { useMe } from '@/features/auth/api'
import { useIsSuperAdmin } from '@/features/auth/permissions'

/**
 * QA DEV-010 (PO 28/11/2026): người tạo chiến dịch không được tự duyệt / từ chối, SUPER_ADMIN được miễn.
 * Trả hàm `isOwn(createdBy)` — true nếu nút Duyệt/Từ chối phải disabled. Chỉ là UX: BE vẫn trả 403
 * SELF_APPROVAL_FORBIDDEN (FE toast đúng message server).
 */
export function useIsOwnCampaign() {
  const { data: me } = useMe()
  const superAdmin = useIsSuperAdmin()
  const username = me?.user.username.toLowerCase()
  return React.useCallback(
    (createdBy: string | null | undefined) => !superAdmin && !!username && createdBy?.toLowerCase() === username,
    [superAdmin, username],
  )
}
