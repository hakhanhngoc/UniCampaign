/*
 * USSD Push (đặc tả API USSD Push v1.2): BE UniCampaign gọi API USSD thay FE (Basic Auth + IP được phép).
 * Đợt 1 chỉ đọc kịch bản: cấu hình kết nối, danh sách / chi tiết kịch bản, chọn kịch bản trong wizard, báo cáo.
 */
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, cleanParams, request, requestPage } from '@/api/client'
import type {
  UssdGateway,
  UssdGatewayInput,
  UssdReport,
  UssdScript,
  UssdScriptDetail,
  UssdScriptInput,
  UssdScriptSaveResult,
  UssdTestPushResult,
  UssdTestResult,
  UssdWebservice,
  UssdWebserviceInput,
  UssdWebserviceSaveResult,
} from '@/api/types'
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

// ───── Soạn kịch bản (Super Admin, API 03/04) ─────
/** Mọi thay đổi kịch bản / Webservice: làm mới mọi query ['ussd', …] (danh sách, chi tiết, ô chọn của wizard). */
function useInvalidateUssd() {
  const qc = useQueryClient()
  return () => qc.invalidateQueries({ queryKey: ['ussd'] })
}
export function useCreateUssdScript() {
  const invalidate = useInvalidateUssd()
  return useMutation({
    mutationFn: (body: UssdScriptInput) => request<UssdScriptSaveResult>({ url: '/ussd/scripts', method: 'POST', data: body, timeout: 150_000 }),
    onSuccess: invalidate,
  })
}
export function useUpdateUssdScript() {
  const invalidate = useInvalidateUssd()
  return useMutation({
    mutationFn: ({ id, body }: { id: number; body: UssdScriptInput }) =>
      request<UssdScriptSaveResult>({ url: `/ussd/scripts/${id}`, method: 'PUT', data: body, timeout: 150_000 }),
    onSuccess: invalidate,
  })
}
/** Bật / tắt kịch bản. Tắt bỏ mọi thuê bao đang chờ gửi (skippedCount), không khôi phục được. */
export function useSetUssdScriptStatus() {
  const invalidate = useInvalidateUssd()
  return useMutation({
    mutationFn: ({ id, status }: { id: number; status: 0 | 1 }) =>
      request<UssdScriptSaveResult>({ url: `/ussd/scripts/${id}/status`, method: 'POST', data: { status }, timeout: 150_000 }),
    onSettled: invalidate,
  })
}

/**
 * Gửi thử kịch bản tới đúng một số (API 09). FE kiểm định dạng bằng {@link USSD_TEST_ISDN} trước, BE kiểm lại; sai định
 * dạng thì không gọi USSD. Không làm thay đổi danh sách kịch bản nên không invalidate.
 * <p>
 * {@code requestKey} cố định cho một lần mở hộp thoại → BE dùng làm batchId, gửi lại (tự động hay bấm lại) thì USSD trả
 * DUPLICATE chứ không push lần nữa. Nhờ vậy lỗi mạng (kết nối nhàn rỗi bị VPN / tường lửa cắt, request chưa tới server)
 * được tự gửi lại một lần an toàn.
 */
export function useTestUssdScript() {
  return useMutation({
    mutationFn: ({ id, isdn, requestKey }: { id: number; isdn: string; requestKey: string }) =>
      request<UssdTestPushResult>({ url: `/ussd/scripts/${id}/test`, method: 'POST', data: { isdn, requestKey }, timeout: 150_000 }),
    retry: (count, e) => count < 1 && e instanceof ApiError && e.statusCode === 'NETWORK',
    retryDelay: 500,
  })
}

/** Khoá ngẫu nhiên 32 ký tự hex — dùng crypto.getRandomValues vì randomUUID cần HTTPS (server chạy http). */
export function newRequestKey(): string {
  const b = new Uint8Array(16)
  crypto.getRandomValues(b)
  return Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('')
}

/** Một số thuê bao Lào theo đặc tả API 09: 20 + 8 chữ số hoặc 30 + 7 chữ số, có thể kèm 856, +856 hoặc 0 ở đầu (giống BE). */
export const USSD_TEST_ISDN = /^(?:\+?856|0)?(20\d{8}|30\d{7})$/

// ───── Webservice (Super Admin, API 06/07/08): ['ussd','webservices'] ─────
export function useUssdWebservices(enabled = true) {
  return useQuery({
    queryKey: ['ussd', 'webservices'],
    queryFn: () => request<UssdWebservice[]>({ url: '/ussd/webservices' }),
    enabled,
  })
}
export function useSaveUssdWebservice() {
  const invalidate = useInvalidateUssd()
  return useMutation({
    mutationFn: ({ id, body }: { id: number | null; body: UssdWebserviceInput }) =>
      request<UssdWebserviceSaveResult>(
        id == null
          ? { url: '/ussd/webservices', method: 'POST', data: body, timeout: 150_000 }
          : { url: `/ussd/webservices/${id}`, method: 'PUT', data: body, timeout: 150_000 },
      ),
    onSuccess: invalidate,
  })
}
export function useSetUssdWebserviceStatus() {
  const invalidate = useInvalidateUssd()
  return useMutation({
    mutationFn: ({ id, status }: { id: number; status: 0 | 1 }) =>
      request<UssdWebserviceSaveResult>({ url: `/ussd/webservices/${id}/status`, method: 'POST', data: { status }, timeout: 150_000 }),
    onSettled: invalidate,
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
