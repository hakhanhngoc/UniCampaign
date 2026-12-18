/*
 * Chi phí dự kiến (SRS BR-06.6) chỉ tính ở BE: wizard gọi POST /campaigns/cost-estimate với bản nháp hiện tại, lưu
 * chiến dịch thì BE tính lại bằng cùng hàm và chốt con số đó. FE không giữ công thức riêng.
 */
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { request } from '@/api/client'
import type { CostEstimate, CostEstimateInput } from '@/api/types'
import { useUiStore } from '@/stores/ui'

export function useCostEstimate(input: CostEstimateInput, enabled = true) {
  const ws = useUiStore((s) => s.workspaceId)
  return useQuery({
    queryKey: ['campaign-cost', ws, input],
    queryFn: () => request<CostEstimate>({ url: '/campaigns/cost-estimate', method: 'POST', data: input }),
    placeholderData: keepPreviousData,
    enabled: enabled && ws != null,
    staleTime: 0,
  })
}
