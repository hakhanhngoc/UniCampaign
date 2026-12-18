import * as React from 'react'
import { useMe } from '@/features/auth/api'
import { useCurrentWorkspace, useIsSuperAdmin } from '@/features/auth/permissions'

/**
 * SRS UniCampaign BR-08.9 / BR-20.4: Thành viên (MEMBER) chỉ được sửa, tạm dừng, tiếp tục, huỷ chiến dịch do chính mình
 * tạo, dù ma trận cấp CAMPAIGN_UPDATE / CAMPAIGN_CANCEL. OWNER, ADMIN, SUPER_ADMIN thao tác mọi chiến dịch.
 * Trả hàm `mayOperate(createdBy)`. Chỉ là UX: BE trả 403 FORBIDDEN (`error.FORBIDDEN.campaignOwner`).
 */
export function useMayOperateCampaign() {
  const { data: me } = useMe()
  const ws = useCurrentWorkspace()
  const superAdmin = useIsSuperAdmin()
  const username = me?.user.username.toLowerCase()
  const memberOnly = !superAdmin && ws?.role === 'MEMBER'
  return React.useCallback(
    (createdBy: string | null | undefined) => !memberOnly || (!!username && createdBy?.toLowerCase() === username),
    [memberOnly, username],
  )
}
