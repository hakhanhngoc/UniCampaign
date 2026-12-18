/** Quy chuẩn nhập liệu dùng chung, mirror BE (SRS BR-13.3, BR-18.3, UC-11). */

/** Mã workspace: 2–32 ký tự chữ không dấu, số, `_`, `-` (BE `WorkspaceCreateRequest`, lưu chữ HOA). */
export const WORKSPACE_CODE_RE = /^[A-Za-z0-9_-]{2,32}$/

/** Tên tệp khách hàng tối đa 120 ký tự sau khi bỏ khoảng trắng đầu / cuối (SRS UC-11, BE `SegmentService.NAME_MAX`). */
export const SEGMENT_NAME_MAX = 120

const PHONE_FORMAT = /^[+]?[0-9\s\-().]{8,32}$/

/**
 * SĐT liên hệ (workspace, người dùng): bỏ khoảng trắng đầu / cuối rồi khớp `^[+]?[0-9\s\-().]{8,32}$`
 * và có 8–15 chữ số. Trống là hợp lệ (trường tuỳ chọn). BE kiểm giống hệt bằng `@PhoneNumber`.
 */
export function isValidPhone(value: string | null | undefined): boolean {
  const s = (value ?? '').trim()
  if (!s) return true
  if (!PHONE_FORMAT.test(s)) return false
  const digits = s.replace(/[^0-9]/g, '').length
  return digits >= 8 && digits <= 15
}

/** Giao diện cho bắn thử tối đa 10 số một lần (SRS UC-06 trường 17; BE nhận 1..20). */
export const TEST_ISDN_MAX = 10

/**
 * Chuẩn hoá số thuê bao Lào về `856…` (11–13 chữ số), giống BE `IsdnNormalizer` (trừ dạng số mũ của Excel):
 * nhận +856 / 00856 / 0 đầu, và 20XXXXXXXX (10 số) / 30XXXXXXX (9 số) thiếu mã nước. Không hợp lệ → null.
 */
export function normalizeIsdn(raw: string): string | null {
  let s = raw.trim()
  if (!s) return null
  if (s.endsWith('.0')) s = s.slice(0, -2)
  if (/[^0-9+\s\-.()]/.test(s)) return null
  let d = s.replace(/[^0-9]/g, '')
  if (d.startsWith('00856')) d = d.slice(2)
  if (!d.startsWith('856')) {
    if (d.startsWith('0')) d = '856' + d.slice(1)
    else if ((d.startsWith('20') && d.length === 10) || (d.startsWith('30') && d.length === 9)) d = '856' + d
    else return null
  }
  return d.length >= 11 && d.length <= 13 ? d : null
}
