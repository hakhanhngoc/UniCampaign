/**
 * Mã lỗi CGGW (thẻ ErrorCode của processCharging) theo bảng "Desciption response Error Code of CGGW" trong tài liệu
 * "Unitel_campaign_ VCGW Template connect Charing GW" (root, gitignored). Mã không có trong bảng → theo nhóm chữ số đầu
 * (6xx VCGW, 7xx request, 8xx OCS, 9xx chung), còn lại "chưa có trong tài liệu".
 */
const KNOWN = ['201', '202', '203', '204', '205', '401', '402', '403', '404', '405', '409', '440', '600', '601', '700', '701', '702', '703', '800', '801', '803', '804', '900']
/** Mã có gợi ý xử lý trong tài liệu (charging.errHint.<mã>). */
const HINTS = ['201', '203', '204', '401', '404', '405']

/** Khoá i18n cho mã lỗi CGGW; null khi không có mã (lỗi mạng, SOAP Fault…) hoặc là thành công ("0", "0|<số dư>"). */
export function cggwError(code: string | null | undefined): { code: string; key: string; hintKey: string | null } | null {
  const c = code?.trim()
  if (!c || c === '0' || c.startsWith('0|')) return null
  if (KNOWN.includes(c)) return { code: c, key: `charging.err.${c}`, hintKey: HINTS.includes(c) ? `charging.errHint.${c}` : null }
  const group = /^[6-9]\d\d$/.test(c) ? c[0] : null
  return { code: c, key: group ? `charging.errGroup.${group}` : 'charging.errGroup.unknown', hintKey: null }
}

/**
 * Mã lỗi để dịch của một lần Cộng thử thất bại: ErrorCode; CGGW thật có lúc để ErrorCode rỗng và đặt mã ở thẻ return
 * (processChargingResponse, vd return=203) → dùng return. Không đổi cách xác định thành công (BE chỉ xét ErrorCode).
 */
export function cggwResultCode(r: { errorCode: string | null; returnValue: string | null }): string | null {
  return r.errorCode?.trim() || r.returnValue?.trim() || null
}
