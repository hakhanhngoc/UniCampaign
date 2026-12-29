/*
 * USSD Push (đặc tả API USSD Push v1.2): BE UniCampaign gọi API USSD thay FE (Basic Auth + IP được phép).
 * Đợt 1 chỉ đọc kịch bản: cấu hình kết nối, danh sách / chi tiết kịch bản, chọn kịch bản trong wizard, báo cáo.
 */
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { cleanParams, request, requestPage } from '@/api/client'
import type { UssdGateway, UssdGatewayInput, UssdReport, UssdScript, UssdScriptDetail, UssdTestResult } from '@/api/types'
import { useUiStore } from '@/stores/ui'

const useWs = () => useUiStore((s) => s.workspaceId)

// ───── Kết nối (Super Admin): ['settings','ussd'] ─────
export function useUssdGateway() {
  return useQuery({ queryKey: ['settings', 'ussd'], queryFn: () => request<UssdGateway>({ url: '/settings/ussd-gateway' }) })
}
export function useSaveUssdGateway() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: UssdGatewayInput) => request<UssdGateway>({ url: '/settings/ussd-gateway', method: 'PUT', data: body }),
    onSuccess: (data) => {
      qc.setQueryData(['settings', 'ussd'], data)
      return qc.invalidateQueries({ queryKey: ['ussd'] })
    },
  })
}
export function useTestUssdConnection() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request<UssdTestResult>({ url: '/settings/ussd-gateway/test-connection', method: 'POST', timeout: 150_000 }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['settings', 'ussd'] }),
  })
}

// ───── Kịch bản (Super Admin): ['ussd','scripts',…] ─────
export interface UssdScriptQuery {
  keyword?: string
  status?: number
  pushType?: number
  page: number
  size: number
}
export function useUssdScripts(q: UssdScriptQuery, enabled = true) {
  return useQuery({
    queryKey: ['ussd', 'scripts', q],
    queryFn: () => requestPage<UssdScript>({ url: '/ussd/scripts', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    enabled,
  })
}
export function useUssdScript(id: number | null) {
  return useQuery({
    queryKey: ['ussd', 'script', id],
    queryFn: () => request<UssdScriptDetail>({ url: `/ussd/scripts/${id}` }),
    enabled: id != null,
  })
}

// ───── Kịch bản đang bật cho wizard (CAMPAIGN_VIEW, theo workspace): ['ussd','available',ws,…] ─────
export function useAvailableUssdScripts(keyword: string, enabled = true) {
  const ws = useWs()
  return useQuery({
    queryKey: ['ussd', 'available', ws, keyword],
    queryFn: () => requestPage<UssdScript>({ url: '/ussd/scripts/available', params: cleanParams({ keyword, page: 0, size: 50 }) }),
    placeholderData: keepPreviousData,
    enabled: enabled && ws != null,
    staleTime: 60_000,
  })
}
export function useAvailableUssdScript(id: number | null) {
  const ws = useWs()
  return useQuery({
    queryKey: ['ussd', 'available', ws, 'detail', id],
    queryFn: () => request<UssdScriptDetail>({ url: `/ussd/scripts/available/${id}` }),
    enabled: id != null && ws != null,
    staleTime: 60_000,
  })
}

// ───── Báo cáo USSD của chiến dịch (REPORT_VIEW): ['campaign',id,'ussd-report'] ─────
export function useCampaignUssdReport(id: number | null, enabled = true) {
  const ws = useWs()
  return useQuery({
    queryKey: ['campaign', id, 'ussd-report'],
    queryFn: () => request<UssdReport>({ url: `/campaigns/${id}/ussd-report` }),
    enabled: enabled && id != null && ws != null,
  })
}

/** programId lưu dạng chuỗi trong templateId của hành động USSD; trả null khi trống / không phải số dương. */
export function ussdProgramId(templateId: string | null | undefined): number | null {
  if (!templateId) return null
  const n = Number(templateId.trim())
  return Number.isInteger(n) && n > 0 ? n : null
}
