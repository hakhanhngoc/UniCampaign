/*
 * Mock cho phần BE CHƯA CÓ — nạp ở cả VITE_API_MODE=mock và hybrid.
 * Hiện trống: dashboard / chiến dịch / phê duyệt / tệp KH / cài đặt gửi tin đã có BE (đợt 2) và nằm ở campaign.ts.
 * Module mới mà BE chưa làm → thêm handler vào đây; BE làm xong → chuyển sang core.ts / campaign.ts.
 */
import type { HttpHandler } from 'msw'

export const pendingHandlers: HttpHandler[] = []
