/**
 * Email cảnh báo chiến dịch (V25): máy chủ SMTP, kiểm tra kết nối, gửi thư thử và nhật ký thư. Chỉ SUPER_ADMIN.
 */
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { cleanParams, request, requestPage } from '@/api/client'
import type { ConnectionTestResult, MailOutboxItem, MailOutboxQuery, MailSettings, MailSettingsInput } from '@/api/types'

const KEY = ['settings', 'mail'] as const

export function useMailSettings() {
  return useQuery({ queryKey: KEY, queryFn: () => request<MailSettings>({ url: '/settings/mail' }) })
}

export function useSaveMailSettings() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: MailSettingsInput) => request<MailSettings>({ url: '/settings/mail', method: 'PUT', data: body }),
    onSuccess: (data) => {
      qc.setQueryData(KEY, data)
      // tắt gửi thư → thư còn chờ chuyển SKIPPED
      qc.invalidateQueries({ queryKey: [...KEY, 'outbox'] })
    },
  })
}

/** Kết nối + đăng nhập SMTP theo cấu hình đã lưu, không gửi thư. */
export function useTestMailConnection() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request<ConnectionTestResult>({ url: '/settings/mail/test-connection', method: 'POST', timeout: 150_000 }),
    onSettled: () => qc.invalidateQueries({ queryKey: KEY, exact: true }),
  })
}

/** Gửi một thư thật tới địa chỉ nhập vào (lỗi máy chủ mail vẫn trả 200, ok = false). */
export function useSendTestMail() {
  return useMutation({
    mutationFn: (to: string) => request<ConnectionTestResult>({ url: '/settings/mail/test-mail', method: 'POST', data: { to }, timeout: 150_000 }),
  })
}

export function useMailOutbox(q: MailOutboxQuery) {
  return useQuery({
    queryKey: [...KEY, 'outbox', q],
    queryFn: () => requestPage<MailOutboxItem>({ url: '/settings/mail/outbox', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    // thư được xếp / gửi nền mỗi phút
    refetchInterval: 60_000,
  })
}
