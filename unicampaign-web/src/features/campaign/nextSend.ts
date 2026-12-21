import { useQuery } from '@tanstack/react-query'
import { request } from '@/api/client'
import type { CampaignNextSend } from '@/api/types'
import { useUiStore } from '@/stores/ui'

/**
 * Lần gửi tin tiếp theo: thời điểm và số khách hàng dự kiến (yêu cầu 21/12/2026, mục 6). Khoá nằm dưới
 * ['campaign', id] nên mọi thao tác trên chiến dịch (duyệt, tạm dừng…) làm mới luôn; số liệu đổi theo thời gian khi
 * chiến dịch đang chạy nên tự làm mới mỗi phút.
 */
export function useNextSend(id: number | null, enabled = true) {
  const ws = useUiStore((s) => s.workspaceId)
  return useQuery({
    queryKey: ['campaign', id, 'next-send', ws],
    queryFn: () => request<CampaignNextSend>({ url: `/campaigns/${id}/next-send` }),
    enabled: enabled && id != null && Number.isFinite(id) && ws != null,
    refetchInterval: 60_000,
  })
}
