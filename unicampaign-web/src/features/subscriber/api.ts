/*
 * Dữ liệu thuê bao (ảnh chụp theo ngày, chỉ SUPER_ADMIN) — /admin/subscriber-data. Toàn hệ thống nên query key không
 * chứa workspace id. Tải file xong thì làm mới danh sách chọn của thuộc tính lọc (lấy từ ngày mới nhất).
 */
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/api/client'
import type { SubscriberDataOverview, SubscriberImportResult } from '@/api/types'

const BASE = '/admin/subscriber-data'

export function useSubscriberData() {
  return useQuery({ queryKey: ['subscriber-data'], queryFn: () => request<SubscriberDataOverview>({ url: BASE }) })
}

/** file .csv / .csv.gz; day (yyyy-MM-dd) chỉ dùng khi file không có cột day. */
export function useImportSubscriberData() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ file, day }: { file: File; day?: string }) => {
      const form = new FormData()
      form.append('file', file)
      if (day) form.append('day', day)
      // file lớn: nạp trong một giao dịch, có thể mất vài phút
      return request<SubscriberImportResult>({ url: `${BASE}/import`, method: 'POST', data: form, timeout: 600_000 })
    },
    onSettled: () => {
      qc.invalidateQueries({ queryKey: ['subscriber-data'] })
      qc.invalidateQueries({ queryKey: ['segment-attributes'] })
    },
  })
}
