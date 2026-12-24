/*
 * Hiển thị một thông báo: BE chỉ lưu loại + tham số (mã, tên chiến dịch, người thao tác, lý do…), FE dịch theo ngôn ngữ đang
 * chọn — nên thông báo cũ cũng đổi ngôn ngữ cùng giao diện.
 */
import type { TFunction } from 'i18next'
import { CheckCircle2, CircleStop, Clock, Flag, PlayCircle, XCircle, type LucideIcon } from 'lucide-react'
import type { AppNotification, NotificationType } from '@/api/types'

export const NOTIFICATION_META: Record<NotificationType, { icon: LucideIcon; tone: string }> = {
  CAMPAIGN_PENDING_APPROVAL: { icon: Clock, tone: 'bg-warning-soft text-warning' },
  CAMPAIGN_APPROVED: { icon: CheckCircle2, tone: 'bg-success-soft text-success' },
  CAMPAIGN_REJECTED: { icon: XCircle, tone: 'bg-danger-soft text-danger' },
  CAMPAIGN_STARTED: { icon: PlayCircle, tone: 'bg-info-soft text-info' },
  CAMPAIGN_COMPLETED: { icon: Flag, tone: 'bg-muted text-muted-foreground' },
  CAMPAIGN_AUTO_STOPPED: { icon: CircleStop, tone: 'bg-warning-soft text-warning' },
}

export function notificationTitle(n: AppNotification, t: TFunction) {
  return t(`notif.type.${n.type}`)
}

/** Tóm tắt một dòng: tên chiến dịch, người thao tác / trạng thái mới; lý do từ chối tách riêng ở `notificationReason`. */
export function notificationBody(n: AppNotification, t: TFunction) {
  const p = n.params
  const actor = !p.actor || p.actor === 'system' ? t('notif.system') : p.actor
  const status = p.status ? t(`campaignStatus.${p.status}`) : ''
  return t(`notif.body.${n.type}`, { name: p.name ?? '', code: p.code ?? '', actor, status })
}

/** Lý do từ chối, hoặc câu nêu Đã chi / ngân sách khi tự dừng. */
export function notificationReason(n: AppNotification) {
  return (n.type === 'CAMPAIGN_REJECTED' || n.type === 'CAMPAIGN_AUTO_STOPPED') && n.params.reason ? n.params.reason : null
}

/** Chờ duyệt → trang Phê duyệt (UC-09); còn lại → chi tiết chiến dịch (UC-07). */
export function notificationLink(n: AppNotification) {
  if (n.campaignId == null) return null
  return n.type === 'CAMPAIGN_PENDING_APPROVAL' ? `/approvals?focus=${n.campaignId}` : `/campaigns/${n.campaignId}`
}
