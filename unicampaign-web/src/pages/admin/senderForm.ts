/* Trạng thái form đầu số (drawer) ↔ SenderNumberInput gửi BE. Số giữ dạng chuỗi để ô nhập bỏ trống được. */
import type { GatewayProtocol, SenderChannel, SenderKind, SenderNumber, SenderNumberInput, SenderPolicy } from '@/api/types'

export type SilentMode = 'INHERIT' | 'CUSTOM' | 'OFF'
export const SILENT_MODES: SilentMode[] = ['INHERIT', 'CUSTOM', 'OFF']
export const PROTOCOLS: GatewayProtocol[] = ['NONE', 'SMPP', 'HTTP', 'SOAP']
export type SenderTab = 'info' | 'connection' | 'scope' | 'policy'

/** Địa chỉ API ADA BE dùng khi bỏ trống ("WABA API Collection Guide" v2.4). */
export const WA_API_URL_DEFAULT = 'https://bizmsgapi.ada-asia.com/prod'

/** Kênh có kết nối cấu hình được: SMS (gateway) và WhatsApp (ADA); USSD chưa có (V19). */
export const hasConnection = (c: SenderChannel) => c !== 'USSD'

/** Loại đầu số theo kênh: USSD luôn đầu số ngắn, WhatsApp luôn brand; chỉ SMS chọn được. */
export const kindOf = (c: SenderChannel, kind: SenderKind): SenderKind => (c === 'USSD' ? 'SHORTCODE' : c === 'WHATSAPP' ? 'BRANDNAME' : kind)

export interface SenderForm {
  code: string
  /** cố định sau khi tạo */
  channel: SenderChannel
  kind: SenderKind
  description: string
  enabled: boolean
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
  waApiUrl: string
  waEmail: string
  waPassword: string
  waClearPassword: boolean
  waFromNumber: string
  waBusinessAccountId: string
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

/** {@code channel}: kênh của bản ghi mới (tab con đang mở); bản ghi có sẵn giữ kênh của nó. */
export function formFromSender(s: SenderNumber | null, channel: SenderChannel = 'SMS'): SenderForm {
  const g = s?.gateway
  const w = s?.whatsapp
  const p = s?.policy
  const ch = s?.channel ?? channel
  return {
    code: s?.code ?? '',
    channel: ch,
    kind: s?.kind ?? kindOf(ch, 'SHORTCODE'),
    description: s?.description ?? '',
    enabled: s?.enabled ?? true,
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
    waApiUrl: w?.apiUrl ?? WA_API_URL_DEFAULT,
    waEmail: str(w?.email),
    waPassword: '',
    waClearPassword: false,
    waFromNumber: str(w?.fromNumber),
    waBusinessAccountId: str(w?.businessAccountId),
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
  const wa = f.channel === 'WHATSAPP'
  return {
    // Giữ hoa thường: mã là brandname hiện trên máy người nhận, SMSC phân biệt hoa thường
    code: f.code.trim(),
    channel: f.channel,
    kind: kindOf(f.channel, f.kind),
    description: textOrNull(f.description),
    enabled: f.enabled,
    allWorkspaces: f.allWorkspaces,
    workspaceIds: f.allWorkspaces ? [] : f.workspaceIds,
    whatsapp: !wa
      ? null
      : {
          apiUrl: textOrNull(f.waApiUrl),
          email: textOrNull(f.waEmail),
          // mật khẩu giữ nguyên ký tự (không trim), như mật khẩu gateway
          password: f.waClearPassword || f.waPassword.trim() === '' ? null : f.waPassword,
          clearPassword: f.waClearPassword || undefined,
          fromNumber: textOrNull(f.waFromNumber),
          businessAccountId: textOrNull(f.waBusinessAccountId),
        },
    // Kết nối gateway chỉ dành cho SMS
    gateway: f.channel !== 'SMS' ? null : {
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
  if (field.startsWith('gateway.') || field.startsWith('whatsapp.')) return 'connection'
  if (field.startsWith('workspaceIds')) return 'scope'
  if (field.startsWith('policy.')) return 'policy'
  return 'info'
}
