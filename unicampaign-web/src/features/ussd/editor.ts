/*
 * Trình soạn kịch bản USSD (đợt 2): dữ liệu form, nhân bản, dựng body API 03/04 và kiểm tra các quy tắc dễ phía FE.
 * Phần còn lại (bước đi tới được, có đường tới bước kết thúc, vòng Webservice…) để USSD kiểm — lỗi trả về theo đúng
 * đường dẫn field (vd states[2].content), và vì FE gửi mảng theo thứ tự trên form nên chỉ số khớp dòng trên form.
 */
import type { TFunction } from 'i18next'
import type { UssdPushType, UssdScriptDetail, UssdScriptInput, UssdStateInput, UssdStateType, UssdTransition, UssdWindow } from '@/api/types'

export const USSD_NAME_MAX = 255
export const USSD_CONTENT_MAX = 1000
export const USSD_INPUT_MAX_BYTES = 100
export const USSD_MAX_STATES = 500
export const USSD_MAX_TRANSITIONS = 5000
export const USSD_MAX_WINDOWS = 100

export interface ScriptForm {
  name: string
  pushType: UssdPushType
  status: 0 | 1
  windows: UssdWindow[]
  states: UssdStateInput[]
  transitions: UssdTransition[]
}

/** Bước cần nội dung (thuê bao nhìn thấy): mở đầu, kết thúc, menu con. */
export const needsContent = (type: UssdStateType) => type !== 3
/** Bước có nhánh đi tiếp: mở đầu, menu con, gọi Webservice (không phải kết thúc). */
export const hasNext = (type: UssdStateType) => type !== 1

export function emptyForm(): ScriptForm {
  return {
    name: '',
    pushType: 2,
    status: 0,
    windows: [{ from: '08:00', to: '20:00', status: 1 }],
    states: [{ stateId: -1, name: '', type: 0, charSet: 2, content: '', webserviceId: null, defaultNextStep: null }],
    transitions: [],
  }
}

/** stateId tạm cho bước mới: số âm nhỏ hơn mọi số âm đang dùng. */
export function nextTempId(states: { stateId: number }[]): number {
  return Math.min(0, ...states.map((s) => s.stateId)) - 1
}

/** Form từ chi tiết kịch bản (bản đầy đủ của SCRIPT_ADMIN). clone = nhân bản: mọi stateId đổi sang số âm, tên thêm hậu tố. */
export function formFrom(d: UssdScriptDetail, clone?: { suffix: string }): ScriptForm {
  const map = new Map<number, number>()
  d.states.forEach((s, i) => map.set(s.stateId, clone ? -(i + 1) : s.stateId))
  const id = (v: number | null) => (v == null ? null : (map.get(v) ?? v))
  return {
    name: clone ? `${d.name}${clone.suffix}`.slice(0, USSD_NAME_MAX) : d.name,
    pushType: d.pushType,
    status: clone ? 0 : d.status,
    windows: d.windows.map((w) => ({ ...w })),
    states: d.states.map((s) => ({
      stateId: id(s.stateId)!,
      name: s.name,
      type: s.type,
      charSet: s.charSet === 1 || s.charSet === 2 ? s.charSet : null,
      content: s.content,
      webserviceId: s.webserviceId,
      defaultNextStep: id(s.defaultNextStep),
    })),
    transitions: d.transitions.map((t) => ({ fromStateId: id(t.fromStateId)!, input: t.input, toStateId: id(t.toStateId)! })),
  }
}

/** Body gửi BE: bỏ nội dung của bước gọi Webservice, webserviceId của bước khác; thông báo một chiều không có nhánh. */
export function toInput(f: ScriptForm): UssdScriptInput {
  return {
    name: f.name.trim(),
    pushType: f.pushType,
    status: f.status,
    windows: f.windows.map((w) => ({ from: w.from, to: w.to, status: w.status })),
    states: f.states.map((s) => ({
      stateId: s.stateId,
      name: s.name.trim(),
      type: s.type,
      charSet: s.charSet,
      content: needsContent(s.type) ? (s.content ?? '') : null,
      webserviceId: s.type === 3 ? s.webserviceId : null,
      defaultNextStep: f.pushType === 1 ? null : s.defaultNextStep,
    })),
    transitions: f.pushType === 1 ? [] : f.transitions.map((t) => ({ fromStateId: t.fromStateId, input: t.input, toStateId: t.toStateId })),
  }
}

/** Xoá một bước: bỏ luôn các nhánh đi / đến bước đó và bước mặc định trỏ tới nó. */
export function removeState(f: ScriptForm, stateId: number): ScriptForm {
  return {
    ...f,
    states: f.states.filter((s) => s.stateId !== stateId).map((s) => (s.defaultNextStep === stateId ? { ...s, defaultNextStep: null } : s)),
    transitions: f.transitions.filter((t) => t.fromStateId !== stateId && t.toStateId !== stateId),
  }
}

const HHMM = /^([01]\d|2[0-3]):[0-5]\d$/
const minutes = (hhmm: string) => Number(hhmm.slice(0, 2)) * 60 + Number(hhmm.slice(3, 5))
const bytes = (s: string) => new TextEncoder().encode(s).length

/**
 * Kiểm tra phía FE; trả lỗi theo đúng đường dẫn field của USSD (name, windows[1].from, states[2].content,
 * transitions[0].input…) để dùng chung chỗ hiện với lỗi USSD trả về.
 */
export function validateScript(f: ScriptForm, t: TFunction): Record<string, string> {
  const e: Record<string, string> = {}
  const name = f.name.trim()
  if (!name) e.name = t('ussd.editor.err.required')
  else if (name.length > USSD_NAME_MAX) e.name = t('ussd.editor.err.maxLength', { max: USSD_NAME_MAX })

  // khung giờ
  if (f.windows.length > USSD_MAX_WINDOWS) e.windows = t('ussd.editor.err.maxItems', { max: USSD_MAX_WINDOWS })
  f.windows.forEach((w, i) => {
    if (!HHMM.test(w.from)) e[`windows[${i}].from`] = t('ussd.editor.err.hhmm')
    if (!HHMM.test(w.to)) e[`windows[${i}].to`] = t('ussd.editor.err.hhmm')
    if (HHMM.test(w.from) && HHMM.test(w.to) && minutes(w.from) > minutes(w.to)) e[`windows[${i}]`] = t('ussd.editor.err.windowOrder')
  })
  const on = f.windows.map((w, i) => ({ w, i })).filter(({ w }) => w.status === 1 && HHMM.test(w.from) && HHMM.test(w.to) && minutes(w.from) <= minutes(w.to))
  for (let a = 0; a < on.length; a++)
    for (let b = a + 1; b < on.length; b++) {
      const x = on[a].w
      const y = on[b].w
      // tính cả phút kết thúc: 08:00–12:00 và 12:00–13:00 giao nhau
      if (minutes(x.from) <= minutes(y.to) && minutes(y.from) <= minutes(x.to)) e[`windows[${on[b].i}]`] ??= t('ussd.editor.err.windowOverlap')
    }
  if (f.status === 1 && !f.windows.some((w) => w.status === 1)) e.windows ??= t('ussd.editor.err.needEnabledWindow')

  // bước
  if (f.states.length === 0) e.states = t('ussd.editor.err.noStates')
  else if (f.states.length > USSD_MAX_STATES) e.states = t('ussd.editor.err.maxItems', { max: USSD_MAX_STATES })
  const begins = f.states.filter((s) => s.type === 0).length
  if (f.states.length > 0 && begins !== 1) e.states = t('ussd.editor.err.oneBegin')
  if (f.pushType === 1 && f.states.length > 1) e.states ??= t('ussd.editor.err.notifySingle')
  const ids = new Set(f.states.map((s) => s.stateId))
  f.states.forEach((s, i) => {
    const p = `states[${i}]`
    if (!s.name.trim()) e[`${p}.name`] = t('ussd.editor.err.required')
    else if (s.name.trim().length > USSD_NAME_MAX) e[`${p}.name`] = t('ussd.editor.err.maxLength', { max: USSD_NAME_MAX })
    if (needsContent(s.type)) {
      if (!(s.content ?? '').trim()) e[`${p}.content`] = t('ussd.editor.err.required')
      else if ((s.content ?? '').length > USSD_CONTENT_MAX) e[`${p}.content`] = t('ussd.editor.err.maxLength', { max: USSD_CONTENT_MAX })
    }
    if (s.type === 3 && s.webserviceId == null) e[`${p}.webserviceId`] = t('ussd.editor.err.webservice')
    if (f.pushType === 2 && s.defaultNextStep != null) {
      if (!ids.has(s.defaultNextStep)) e[`${p}.defaultNextStep`] = t('ussd.editor.err.missingState')
      else if (s.type === 1) e[`${p}.defaultNextStep`] = t('ussd.editor.err.endHasNext')
    }
  })

  // nhánh
  if (f.pushType === 2) {
    if (f.transitions.length > USSD_MAX_TRANSITIONS) e.transitions = t('ussd.editor.err.maxItems', { max: USSD_MAX_TRANSITIONS })
    const byId = new Map(f.states.map((s) => [s.stateId, s]))
    const seen = new Set<string>()
    f.transitions.forEach((tr, i) => {
      const p = `transitions[${i}]`
      const from = byId.get(tr.fromStateId)
      if (!from) e[`${p}.fromStateId`] = t('ussd.editor.err.missingState')
      else if (from.type === 1) e[`${p}.fromStateId`] = t('ussd.editor.err.endHasNext')
      if (!byId.has(tr.toStateId)) e[`${p}.toStateId`] = t('ussd.editor.err.missingState')
      if (!tr.input) e[`${p}.input`] = t('ussd.editor.err.required')
      else if (bytes(tr.input) > USSD_INPUT_MAX_BYTES) e[`${p}.input`] = t('ussd.editor.err.inputBytes', { max: USSD_INPUT_MAX_BYTES })
      else {
        const k = `${tr.fromStateId}\u0000${tr.input}`
        if (seen.has(k)) e[`${p}.input`] = t('ussd.editor.err.duplicateInput')
        seen.add(k)
      }
    })
    // bước mở đầu / menu / gọi Webservice phải có ít nhất một đường đi tiếp
    f.states.forEach((s, i) => {
      if (hasNext(s.type) && s.defaultNextStep == null && !f.transitions.some((tr) => tr.fromStateId === s.stateId)) e[`states[${i}]`] ??= t('ussd.editor.err.needNext')
    })
  }
  return e
}

/** Nhãn bước dùng trong ô chọn: "Tên (#id)" với bước đã lưu, "Tên" với bước mới. */
export function stateLabel(s: { stateId: number; name: string }, fallback: string) {
  const n = s.name.trim() || fallback
  return s.stateId > 0 ? `${n} (#${s.stateId})` : n
}
