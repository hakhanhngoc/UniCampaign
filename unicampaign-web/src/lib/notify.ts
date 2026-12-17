import { toast } from 'sonner'
import i18n from '@/i18n'
import { ApiError } from '@/api/client'

/**
 * Thông báo kết quả cho mọi thao tác tạo / sửa / xoá / đổi trạng thái.
 * Tiêu đề luôn là "<Thao tác> thành công" hoặc "<Thao tác> thất bại"; thất bại luôn kèm "Nguyên nhân: …".
 * `action` là nhãn đã dịch, truyền bằng t('notify.action.…') ở nơi gọi để check-i18n bắt được key.
 */

/** Nguyên nhân lỗi đọc được: message của BE + lỗi từng trường (nếu khác message); lỗi 5xx kèm mã yêu cầu để tra log. */
export function errorReason(e: unknown): string {
  if (e instanceof ApiError) {
    const details = [...new Set(e.errors.map((x) => x.message).filter(Boolean))].filter((m) => m !== e.message)
    let reason = details.length ? `${e.message}: ${details.join('; ')}` : e.message
    if (e.status >= 500 && e.requestId) reason += ` (${i18n.t('notify.requestId', { id: e.requestId })})`
    return reason
  }
  if (e instanceof Error) return e.message
  return String(e)
}

/** "<action> thành công"; `detail` (vd tên bản ghi) hiện ở dòng mô tả. */
export function notifyOk(action: string, detail?: string | null) {
  toast.success(i18n.t('notify.ok', { action }), { description: detail || undefined })
}

/** "<action> thất bại" + "Nguyên nhân: …". `e` là lỗi API, Error hoặc chuỗi nguyên nhân (vd lỗi kiểm tra phía client). */
export function notifyFail(action: string, e: unknown) {
  toast.error(i18n.t('notify.fail', { action }), {
    description: i18n.t('notify.reason', { reason: errorReason(e) }),
    duration: 10_000,
  })
}

/** "<action> chưa hoàn tất" — thao tác hàng loạt chỉ thành công một phần; `detail` nêu số lượng và lý do. */
export function notifyPartial(action: string, detail: string) {
  toast.warning(i18n.t('notify.partial', { action }), { description: detail, duration: 10_000 })
}
