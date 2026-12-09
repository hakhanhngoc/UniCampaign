/* Trạng thái form đầu số (drawer) ↔ SenderNumberInput gửi BE. Số giữ dạng chuỗi để ô nhập bỏ trống được. */
import type { GatewayProtocol, SenderChannel, SenderKind, SenderNumber, SenderNumberInput, SenderPolicy } from '@/api/types'
import { SENDER_CHANNELS } from '@/api/types'

export type SilentMode = 'INHERIT' | 'CUSTOM' | 'OFF'
export const SILENT_MODES: SilentMode[] = ['INHERIT', 'CUSTOM', 'OFF']
export const PROTOCOLS: GatewayProtocol[] = ['NONE', 'SMPP', 'HTTP', 'SOAP']
export type SenderTab = 'info' | 'connection' | 'scope' | 'policy'

/** Brandname: SMS / brand WhatsApp, không USSD; đầu số ngắn: SMS / USSD, không WhatsApp (BE trả 400 field `channels`). */
export const channelAllowed = (kind: SenderKind, c: SenderChannel) => (kind === 'BRANDNAME' ? c !== 'USSD' : c !== 'WHATSAPP')

export interface SenderForm {
  code: string
  kind: SenderKind
  description: string
  enabled: boolean
  channels: SenderChannel[]
  allWorkspaces: boolean
  workspaceIds: number[]
  protocol: GatewayProtocol
  host: string
  port: string
  systemType: string
  url: string
  username: string
  password: string
  clearPassword: boolean
  tps: string
  serviceId: string
  sessionId: string
  mtStatus: string
  retryOn: boolean
  retryMax: string
  intervalOn: boolean
  retryInterval: string
  silentMode: SilentMode
  silentFrom: string
  silentTo: string
  dailyLimit: string
}

const str = (v: string | number | null | undefined) => (v == null ? '' : String(v))
const numOrNull = (v: string) => (v.trim() === '' ? null : Number(v))
const textOrNull = (v: string) => (v.trim() === '' ? null : v.trim())

export function formFromSender(s: SenderNumber | null): SenderForm {
  const g = s?.gateway
  const p = s?.policy
  return {
    code: s?.code ?? '',
    kind: s?.kind ?? 'SHORTCODE',
    description: s?.description ?? '',
    enabled: s?.enabled ?? true,
    channels: s?.channels ?? ['SMS'],
    allWorkspaces: s?.allWorkspaces ?? true,
    workspaceIds: s?.workspaceIds ?? [],
    protocol: g?.protocol ?? 'NONE',
    host: str(g?.host),
    port: str(g?.port ?? 2775),
    systemType: str(g?.systemType),
    url: str(g?.url),
    username: str(g?.username),
    password: '',
    clearPassword: false,
    tps: str(g?.tps),
    serviceId: str(g?.serviceId),
    // giá trị như request mẫu của gateway khi chưa cấu hình
    sessionId: g?.sessionId ?? '0',
    mtStatus: g?.mtStatus ?? '1',
    retryOn: p?.retryMaxAttempts != null,
    retryMax: str(p?.retryMaxAttempts),
    intervalOn: p?.retryIntervalMinutes != null,
    retryInterval: str(p?.retryIntervalMinutes),
    silentMode: p?.silentHoursEnabled == null ? 'INHERIT' : p.silentHoursEnabled ? 'CUSTOM' : 'OFF',
    silentFrom: p?.silentFrom ?? '21:00',
    silentTo: p?.silentTo ?? '07:00',
    dailyLimit: str(p?.dailyLimit),
  }
}

export function formToInput(f: SenderForm): SenderNumberInput {
  const smpp = f.protocol === 'SMPP'
  const withUrl = f.protocol === 'HTTP' || f.protocol === 'SOAP'
  const none = f.protocol === 'NONE'
  return {
    // Giữ hoa thường: mã là brandname hiện trên máy người nhận, SMSC phân biệt hoa thường
    code: f.code.trim(),
    kind: f.kind,
    description: textOrNull(f.description),
    enabled: f.enabled,
    // Bỏ kênh loại đầu số không dùng được (người dùng đổi loại sau khi đã tick)
    channels: SENDER_CHANNELS.filter((c) => f.channels.includes(c) && channelAllowed(f.kind, c)),
    allWorkspaces: f.allWorkspaces,
    workspaceIds: f.allWorkspaces ? [] : f.workspaceIds,
    gateway: {
      protocol: f.protocol,
      host: smpp ? textOrNull(f.host) : null,
      port: smpp ? numOrNull(f.port) : null,
      systemType: smpp ? textOrNull(f.systemType) : null,
      url: withUrl ? textOrNull(f.url) : null,
      username: none ? null : textOrNull(f.username),
      password: none || f.clearPassword || f.password === '' ? null : f.password,
      clearPassword: none ? undefined : f.clearPassword || undefined,
      tps: none ? null : numOrNull(f.tps),
      serviceId: f.protocol === 'SOAP' ? textOrNull(f.serviceId) : null,
      sessionId: f.protocol === 'SOAP' ? textOrNull(f.sessionId) : null,
      mtStatus: f.protocol === 'SOAP' ? textOrNull(f.mtStatus) : null,
    },
    policy: {
      retryMaxAttempts: f.retryOn ? numOrNull(f.retryMax) : null,
      retryIntervalMinutes: f.intervalOn ? numOrNull(f.retryInterval) : null,
      silentHoursEnabled: f.silentMode === 'INHERIT' ? null : f.silentMode === 'CUSTOM',
      silentFrom: f.silentMode === 'CUSTOM' ? f.silentFrom : null,
      silentTo: f.silentMode === 'CUSTOM' ? f.silentTo : null,
      dailyLimit: numOrNull(f.dailyLimit),
    },
  }
}

/** Đầu số có trường chính sách nào ghi đè chính sách chung không. */
export const hasCustomPolicy = (p: SenderPolicy) =>
  p.retryMaxAttempts != null || p.retryIntervalMinutes != null || p.silentHoursEnabled != null || p.dailyLimit != null

/** Tab chứa field lỗi (theo `errors[].field` của BE). */
export function tabOfField(field: string): SenderTab {
  if (field.startsWith('gateway.')) return 'connection'
  if (field.startsWith('workspaceIds')) return 'scope'
  if (field.startsWith('policy.')) return 'policy'
  return 'info'
}
