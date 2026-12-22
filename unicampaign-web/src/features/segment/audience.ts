/*
 * Quy tắc BCCS3 Audience API cho tệp khách hàng AUDIENCE ("Tài liệu API tích hợp", mục 4): kiểu dữ liệu, toán tử hợp lệ
 * theo kiểu, đúng một cột PHONE, logicalOperator cho mọi điều kiện trừ điều kiện cuối. BE kiểm lại y hệt (AudienceRequests).
 */
import type { AudienceColumn, AudienceCondition, AudienceDataType, AudienceOperator, AudienceRequest } from '@/api/types'

/** Trạng thái form dựng request (trang Tạo tệp giữ, AudienceBuilder hiển thị). */
export interface AudienceDraft {
  table: string | null
  /** null = mặc định (chỉ cột số thuê bao) */
  selected: string[] | null
  /** null = gợi ý tự động theo tên cột (phone / isdn / msisdn) */
  phone: string | null
  conditions: AudienceCondition[]
}

export const EMPTY_DRAFT: AudienceDraft = { table: null, selected: null, phone: null, conditions: [] }

export const PHONE_TARGET = 'PHONE'
const PHONE_HINT = /(phone|isdn|msisdn|sub_?id|so_?tb)/i

/** Cột số thuê bao hiệu lực: chọn tay, hoặc gợi ý cột có tên giống số thuê bao. */
export function effectivePhone(d: AudienceDraft, columns: AudienceColumn[] | undefined) {
  if (d.phone && columns?.some((c) => c.name === d.phone)) return d.phone
  return columns?.find((c) => (c.dataType === 'STRING' || c.dataType === 'LONG') && PHONE_HINT.test(c.name))?.name ?? null
}

/** Cột lấy về hiệu lực: luôn gồm cột số thuê bao. */
export function effectiveSelected(d: AudienceDraft, columns: AudienceColumn[] | undefined) {
  const phone = effectivePhone(d, columns)
  const base = (d.selected ?? []).filter((n) => columns?.some((c) => c.name === n))
  return phone && !base.includes(phone) ? [phone, ...base] : base
}

/** Tên trường đích mặc định: tên cột viết HOA, ký tự lạ thành "_". */
export function targetFieldOf(columnName: string) {
  return columnName.trim().toUpperCase().replace(/[^A-Z0-9_]/g, '_')
}

/** Draft → request đúng định dạng BCCS3 (đúng 1 cột PHONE; cột khác trùng tên PHONE đổi thành PHONE_RAW). */
export function toAudienceRequest(d: AudienceDraft, columns: AudienceColumn[] | undefined): AudienceRequest {
  const phone = effectivePhone(d, columns)
  const selectedColumns = effectiveSelected(d, columns)
    .map((name) => columns?.find((c) => c.name === name))
    .filter((c): c is AudienceColumn => !!c)
    .map((c) => {
      let target = c.name === phone ? PHONE_TARGET : targetFieldOf(c.name)
      if (c.name !== phone && target === PHONE_TARGET) target = `${PHONE_TARGET}_RAW`
      return { columnName: c.name, dataType: c.dataType, targetField: target }
    })
  const conditions = d.conditions.map((c, i) => ({
    ...c,
    value: c.value.trim(),
    logicalOperator: i < d.conditions.length - 1 ? (c.logicalOperator ?? 'AND') : null,
  }))
  return { tableName: d.table ?? '', selectedColumns, conditions }
}

export const AUDIENCE_OPERATORS: AudienceOperator[] = ['IS', 'NOT', 'LIKE', 'NOT_LIKE', 'GREATER_THAN', 'GREATER_EQUAL_THAN', 'LESS_THAN', 'LESS_EQUAL_THAN']

/** Kiểu dữ liệu hợp lệ cho từng toán tử (bảng mục 4.2 của tài liệu). */
const VALID_TYPES: Record<AudienceOperator, AudienceDataType[]> = {
  IS: ['STRING', 'INT', 'LONG', 'DOUBLE', 'DATE', 'BOOLEAN'],
  NOT: ['STRING', 'INT', 'LONG', 'DOUBLE', 'DATE', 'BOOLEAN'],
  LIKE: ['STRING'],
  NOT_LIKE: ['STRING'],
  GREATER_THAN: ['INT', 'LONG', 'DOUBLE', 'DATE', 'STRING'],
  GREATER_EQUAL_THAN: ['INT', 'LONG', 'DOUBLE', 'DATE', 'STRING'],
  LESS_THAN: ['INT', 'LONG', 'DOUBLE', 'DATE', 'STRING'],
  LESS_EQUAL_THAN: ['INT', 'LONG', 'DOUBLE', 'DATE', 'STRING'],
}

export function operatorsFor(type: AudienceDataType): AudienceOperator[] {
  return AUDIENCE_OPERATORS.filter((o) => VALID_TYPES[o].includes(type))
}

export function operatorAllowed(op: AudienceOperator, type: AudienceDataType) {
  return VALID_TYPES[op]?.includes(type) ?? false
}

/** Ô nhập giá trị theo kiểu dữ liệu. */
export function inputKindOf(type: AudienceDataType): 'number' | 'date' | 'boolean' | 'text' {
  if (type === 'INT' || type === 'LONG' || type === 'DOUBLE') return 'number'
  if (type === 'DATE') return 'date'
  if (type === 'BOOLEAN') return 'boolean'
  return 'text'
}

/** Giá trị có hợp kiểu không (kiểm phía FE trước khi gọi verify; BE kiểm lại). */
export function valueValid(type: AudienceDataType, value: string) {
  const v = value.trim()
  if (v === '') return false
  switch (type) {
    case 'INT':
    case 'LONG':
      return /^-?\d+$/.test(v)
    case 'DOUBLE':
      return /^-?\d+(\.\d+)?$/.test(v)
    case 'DATE':
      return /^\d{4}-\d{2}-\d{2}$/.test(v)
    case 'BOOLEAN':
      return v === 'true' || v === 'false'
    default:
      return true
  }
}

/** Mã lỗi kiểm tra cục bộ (khoá i18n `segment.aud.err.*`) theo đúng field path của BE. */
export type AudienceErrorCode = 'table' | 'phone' | 'column' | 'operator' | 'value'

export function validateAudience(req: AudienceRequest): Record<string, AudienceErrorCode> {
  const errors: Record<string, AudienceErrorCode> = {}
  if (!req.tableName) errors['request.tableName'] = 'table'
  const phones = req.selectedColumns.filter((c) => c.targetField === PHONE_TARGET)
  if (phones.length !== 1) errors['request.selectedColumns'] = 'phone'
  req.conditions.forEach((c, i) => {
    if (!c.columnName) errors[`request.conditions[${i}].columnName`] = 'column'
    else if (!operatorAllowed(c.operator, c.dataType)) errors[`request.conditions[${i}].operator`] = 'operator'
    else if (!valueValid(c.dataType, c.value)) errors[`request.conditions[${i}].value`] = 'value'
  })
  return errors
}
