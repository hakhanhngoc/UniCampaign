/*
 * Kiểu dữ liệu API. Phần "Core" bám đúng docs/API_CONTRACT_V1.md (BE đợt 1 đã có).
 * Phần "Đợt 2" (chiến dịch, tệp KH, cài đặt gửi tin, dashboard) BE đã làm theo đúng shape này.
 * Khi BE export openapi.yaml → `npm run gen:api` sinh src/api/schema.ts; chuyển dần sang dùng schema.
 */

// ───────────── Envelope ─────────────
export interface PageMeta {
  totalPages: number
  currentPage: number
  pageSize: number
  totalItems: number
}
export interface Envelope<T> {
  success: boolean
  data: T
  message?: string | null
  statusCode?: string
  metaData?: PageMeta
  requestId?: string
  errors?: { field: string; message: string }[]
}
export interface Paged<T> {
  items: T[]
  meta: PageMeta
}
export interface PageQuery {
  page?: number
  size?: number
  query?: string
}

// ───────────── Core (contract v1) ─────────────
export type SystemRole = 'SUPER_ADMIN' | 'USER'
export type WorkspaceRole = 'OWNER' | 'ADMIN' | 'MEMBER'
export type Permission =
  | 'WORKSPACE_VIEW'
  | 'WORKSPACE_UPDATE'
  | 'MEMBER_ADD'
  | 'MEMBER_MANAGE'
  | 'CAMPAIGN_VIEW'
  | 'CAMPAIGN_CREATE'
  | 'CAMPAIGN_UPDATE'
  | 'CAMPAIGN_SUBMIT'
  | 'CAMPAIGN_APPROVE'
  | 'CAMPAIGN_CANCEL'
  | 'CAMPAIGN_DELETE'
  | 'SEGMENT_VIEW'
  | 'SEGMENT_MANAGE'
  | 'SECRET_KEY_MANAGE'
  | 'REPORT_VIEW'
  | 'AUDIT_VIEW'

export const ALL_PERMISSIONS: Permission[] = [
  'WORKSPACE_VIEW',
  'WORKSPACE_UPDATE',
  'MEMBER_ADD',
  'MEMBER_MANAGE',
  'CAMPAIGN_VIEW',
  'CAMPAIGN_CREATE',
  'CAMPAIGN_UPDATE',
  'CAMPAIGN_SUBMIT',
  'CAMPAIGN_APPROVE',
  'CAMPAIGN_CANCEL',
  'CAMPAIGN_DELETE',
  'SEGMENT_VIEW',
  'SEGMENT_MANAGE',
  'SECRET_KEY_MANAGE',
  'REPORT_VIEW',
  'AUDIT_VIEW',
]

export interface UserDto {
  id: number
  username: string
  fullName: string | null
  email: string | null
  phone: string | null
  systemRole: SystemRole
  status: 'ACTIVE' | 'LOCKED'
  lastLoginAt: string | null
  createdAt: string
}
export interface AuthTokens {
  accessToken: string
  refreshToken: string
  expiresIn: number
  user: UserDto
}
export interface MyWorkspace {
  id: number
  code: string
  name: string
  status: 'ACTIVE' | 'LOCKED'
  role: WorkspaceRole | null
  permissions: Permission[]
}
export interface MeResponse {
  user: UserDto
  workspaces: MyWorkspace[]
}
export interface VsaConfig {
  enabled: boolean
  loginUrl: string | null
}

export interface Workspace {
  id: number
  code: string
  name: string
  description: string | null
  status: 'ACTIVE' | 'LOCKED'
  contactName: string | null
  contactEmail: string | null
  contactPhone: string | null
  memberCount: number
  createdAt: string
  updatedAt: string | null
}
export interface WorkspaceUpdateInput {
  name: string
  description?: string | null
  contactName?: string | null
  contactEmail?: string | null
  contactPhone?: string | null
}

export interface Member {
  id: number
  userId: number
  username: string
  fullName: string | null
  email: string | null
  phone: string | null
  role: WorkspaceRole
  status: 'ACTIVE' | 'REVOKED'
  joinedAt: string
}

/** GET /workspaces/{id}/members/candidates — tài khoản khớp username / email / SĐT để chọn khi thêm (SRS BR-14.6). */
export interface MemberCandidate {
  username: string
  fullName: string | null
  status: 'ACTIVE' | 'LOCKED'
  /** null = chưa từng là thành viên workspace này */
  membership: Member['status'] | null
}

export interface PermissionDef {
  code: Permission
  group: 'WORKSPACE' | 'MEMBER' | 'CAMPAIGN' | 'SEGMENT' | 'SECRET_KEY' | 'REPORT'
  description: string
}
export interface RoleDef {
  code: WorkspaceRole
  name: string
  permissions: Permission[]
}

export type ActionType =
  | 'TOP_UP'
  | 'ADD_MONEY'
  | 'ADD_PROMOTION'
  | 'ADD_DATA'
  | 'ADD_SMS'
  | 'ADD_CALL_MINUTES'
  | 'NOTIFICATION_SMS'
  | 'NOTIFICATION_WHATSAPP'
  | 'NOTIFICATION_USSD'

export const NOTIFICATION_ACTIONS: ActionType[] = [
  'NOTIFICATION_SMS',
  'NOTIFICATION_WHATSAPP',
  'NOTIFICATION_USSD',
]
export const TELECOM_ACTIONS: ActionType[] = [
  'TOP_UP',
  'ADD_MONEY',
  'ADD_PROMOTION',
  'ADD_DATA',
  'ADD_SMS',
  'ADD_CALL_MINUTES',
]

export interface PriceItem {
  actionType: ActionType
  unitPrice: number
  timePrice: number
  timePricePercentage: boolean
}
export type PriceQuoteStatus = 'DRAFT' | 'LOCKED' | 'ENDED'
export interface PriceQuote {
  id: number
  name: string
  note: string | null
  status: PriceQuoteStatus
  currency: 'LAK'
  items: PriceItem[]
  lockedAt: string | null
  lockedBy: string | null
  createdAt: string
  createdBy: string | null
  updatedAt: string | null
}
export interface PriceQuoteInput {
  name: string
  note?: string | null
  items: PriceItem[]
}

export type AuditStatus = 'SUCCESS' | 'FAILED'
export interface AuditLog {
  id: number
  actor: string
  actionType: string
  entityType: string
  entityId: string | null
  summary: string | null
  detailJson: string | null
  workspaceId: number | null
  ip: string | null
  createdAt: string
  /** QA DEV-001: kết quả thao tác; errorCode = statusCode client nhận khi FAILED */
  status: AuditStatus
  errorCode: string | null
  /** V30: số lần gọi hệ thống ngoài trong thao tác này; null ở chế độ PROD */
  externalCallCount?: number | null
}

/** V30: chế độ nhật ký (UNICAMPAIGN_AUDIT_MODE) — PROD không trả detailJson / nội dung gọi ngoài */
export type AuditMode = 'PROD' | 'DEV'
export type ExternalSystem = 'SMS_SOAP' | 'SMPP' | 'SMS_HTTP' | 'CGGW' | 'UMONEY' | 'ADA_WHATSAPP' | 'USSD_PUSH' | 'BCCS3' | 'SMTP' | 'VSA'
/** USER = trong request của người dùng (nối với dòng audit); ENGINE = bộ máy chạy nền */
export type ExternalCallSource = 'USER' | 'ENGINE' | 'INBOUND'
export interface ExternalCallSummary {
  id: number
  system: ExternalSystem
  operation: string
  method: string | null
  url: string | null
  /** mã HTTP; null khi không phải HTTP hoặc không nhận được phản hồi */
  responseStatus: number | null
  /** lỗi mạng / ngoại lệ (null = có phản hồi) */
  error: string | null
  durationMs: number | null
  startedAt: string
  source: ExternalCallSource
  requestId: string | null
  actorId: number | null
  workspaceId: number | null
}
/** Request / response NGUYÊN VĂN (kể cả mật khẩu, token). *Length lớn hơn độ dài chuỗi = đã bị cắt khi lưu. */
export interface ExternalCall extends ExternalCallSummary {
  requestHeaders: string | null
  requestBody: string | null
  requestLength: number | null
  responseHeaders: string | null
  responseBody: string | null
  responseLength: number | null
}
export interface ExternalCallQuery extends PageQuery {
  system?: string
  source?: string
  /** 'true' | 'false' */
  failed?: string
  q?: string
  from?: string
  to?: string
}

// ───────────── Đợt 2 (BE đã có từ 2026-11-28) ─────────────
export type Channel = 'SMS' | 'WHATSAPP' | 'USSD'
export const CHANNELS: Channel[] = ['SMS', 'WHATSAPP', 'USSD']

export type CampaignStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'SCHEDULED'
  | 'RUNNING'
  | 'PAUSED'
  | 'COMPLETED'
  | 'REJECTED'
  | 'CANCELLED'
export type CampaignMode = 'OFFICIAL' | 'TEST'
export type CampaignType = 'STATIC' | 'EVENT'
/** Template chiến dịch sự kiện — khớp enum BE CampaignEnums.EventTemplate (QA DEV-006) */
export type EventTemplate = 'SIM_ACTIVATION_D0' | 'TOPUP_FIRST_TIME' | 'PACKAGE_EXPIRING_D3' | 'BIRTHDAY'

export interface CampaignSummary {
  id: number
  code: string
  name: string
  mode: CampaignMode
  type: CampaignType
  status: CampaignStatus
  groupId: number | null
  groupName: string | null
  segmentId: number | null
  segmentName: string | null
  targetCount: number
  channels: Channel[]
  startAt: string | null
  endAt: string | null
  createdAt: string
  createdBy: string
  expectedCost: number
  sentRate: number
  openRate: number
  conversionRate: number
  uplift: number | null
  /** Xoá được: Nháp / Bị từ chối / Đã huỷ khi chưa từng chạy, và quy tắc chuỗi (BE quyết định). */
  deletable: boolean
  /** Thông tin chuỗi kế thừa; null = chiến dịch độc lập (contract §25). */
  chain: ChainInfo | null
  /** Số thuê bao gửi lỗi sẽ được Chạy lại (SRS BR-08.8); > 0 chỉ khi chiến dịch Hoàn thành / Đã huỷ có tin lỗi. */
  rerunSubscribers: number
}

// ───── Nhóm chiến dịch & chuỗi chiến dịch kế thừa (V23, contract §25) ─────
export type ChainRole = 'ROOT' | 'INHERITED' | 'INDEPENDENT'
/** EDITABLE = gốc Nháp / Bị từ chối; PENDING = chờ duyệt; ACTIVE = đã duyệt, còn chiến dịch chưa xong; FINISHED = đã kết thúc */
export type ChainPhase = 'EDITABLE' | 'PENDING' | 'ACTIVE' | 'FINISHED'
export type ChainControl = 'NORMAL' | 'PAUSED' | 'STOPPED'
/** Đối tượng kế thừa: Chưa đạt mục tiêu / Đã đạt / Gửi WhatsApp lỗi */
export type InheritType = 'NOT_CONVERTED' | 'CONVERTED' | 'FAILED_DELIVERY'
/** Lý do "Cần sửa" do nguồn / gốc thay đổi */
export type NeedsReviewReason =
  | 'SOURCE_NO_WHATSAPP'
  | 'SCHEDULE_TOO_EARLY'
  | 'SCHEDULE_AFTER_NEXT_ROOT'
  | 'SCHEDULE_AFTER_ROOT_END'
  | 'SCHEDULE_KIND_MISMATCH'
  | 'SCHEDULE_NO_DAY'
export interface ChainInfo {
  role: ChainRole
  rootId: number
  parentId: number | null
  inheritType: InheritType | null
  phase: ChainPhase
  /** Số chiến dịch kế thừa trực tiếp */
  childCount: number
  /** Số chiến dịch của cả chuỗi, kể cả gốc */
  chainSize: number
  /** Điều khiển chuỗi, đọc từ gốc */
  control: ChainControl
  approvalPackageId: string | null
  needsReview: boolean
  needsReviewReasons: NeedsReviewReason[]
  /** Gói đã gửi duyệt rồi được sửa và gửi lại */
  packageUpdated: boolean
}
export interface CampaignLite {
  id: number
  code: string
  name: string
  mode: CampaignMode
  status: CampaignStatus
}
/** Ngày cố định trong kỳ: DAY_OF_MONTH `day` 1..31 / -1 (cuối tháng); WEEKDAY `weekday` 0..6 (0 = CN), kỳ tháng thêm `week` 1..4 / -1 */
export interface FixedDay {
  mode: 'DAY_OF_MONTH' | 'WEEKDAY'
  day?: number | null
  week?: number | null
  weekday?: number | null
}
/** Lịch tương đối của chiến dịch kế thừa: AFTER_INTERVAL dùng `offsetDays`, FIXED_DAY_IN_PERIOD dùng `fixedDay`; giờ HH:mm */
export interface RelativeSchedule {
  offsetDays?: number | null
  fixedDay?: FixedDay | null
  runTime: string | null
}
export type ChainRunError = 'INCOMPLETE' | 'KIND_MISMATCH' | 'NO_DAY' | 'TOO_EARLY' | 'AFTER_NEXT_ROOT' | 'AFTER_ROOT_END' | 'SOURCE_SKIPPED'
export interface ChainSource {
  id: number
  code: string
  name: string
  mode: CampaignMode
  status: CampaignStatus
  role: ChainRole
  hasWhatsapp: boolean
  rootId: number | null
  rootName: string | null
}
export interface ChainPreviewRun {
  index: number
  periodStart: string
  periodEnd: string | null
  sourceAt: string | null
  runAt: string | null
  error: ChainRunError | null
  skipped: boolean
}
export interface ChainDayOption {
  mode: 'DAY_OF_MONTH' | 'WEEKDAY'
  day: number | null
  week: number | null
  weekday: number | null
  /** yyyy-MM-dd — ngày chạy ở kỳ đầu */
  date: string | null
  enabled: boolean
}
export interface ChainPreview {
  rootId: number
  rootCode: string
  rootName: string
  kind: 'WEEK' | 'MONTH'
  /** Gốc Ngay bây giờ chưa duyệt: kỳ tính tạm theo hôm nay */
  tentative: boolean
  once: boolean
  rootEndAt: string | null
  periods: ChainPreviewRun[]
  error: ChainRunError | null
  dayOptions: ChainDayOption[]
}
export interface ChainPackageMember {
  campaign: CampaignDetail
  depth: number
  firstRunAt: string | null
  feasible: boolean
}
export interface ChainPackage {
  packageId: string | null
  rootId: number
  members: ChainPackageMember[]
  /** Tên chiến dịch không còn lần chạy khả thi trước ngày kết thúc của gốc */
  warnings: string[]
}

export interface CampaignAction {
  id: string
  type: ActionType
  delayMinutes: number
  senderId?: string | null
  subject?: string | null
  content?: string | null
  templateId?: string | null
  amount?: number | null
  packageCode?: string | null
  /** Hạn dùng (ngày) của quà cộng vào tài khoản — chỉ ADD_DATA / ADD_SMS / ADD_CALL_MINUTES / ADD_PROMOTION; null = mặc định loại TK */
  validityDays?: number | null
  /** Điều kiện gửi: chỉ thực hiện bước cho thuê bao thoả điều kiện lúc tới lượt; rỗng = không lọc */
  sendConditions?: SegmentCondition[]
  /** Link tracking (chỉ SMS / Email): `{{text}}` trong tiêu đề / nội dung hiện văn bản `text`, bấm vào tới `url` qua link tracking */
  trackingLinks?: TrackingLink[] | null
  /** WhatsApp (23/12/2026): ngôn ngữ + tham số template ADA; tên template nằm ở templateId. null ở hành động khác */
  whatsapp?: WhatsAppMessage | null
}
/** Tin template WhatsApp qua ADA — tên template ở CampaignAction.templateId */
export interface WhatsAppMessage {
  /** mã ngôn ngữ template trên ADA (en, lo…) */
  templateLang: string | null
  /** giá trị {{1}}, {{2}}… của thân template theo thứ tự */
  params: string[]
  /** IMAGE | VIDEO | DOCUMENT | TEXT | null */
  headerType: string | null
  /** link công khai của ảnh / video / tài liệu (header media) */
  header: string | null
  /** phần động của nút (URL có {{1}}) */
  buttonParams: string[]
}
/** Một link tracking của hành động: văn bản hiển thị (cũng là mã `{{text}}` trong nội dung) → URL gốc */
export interface TrackingLink {
  text: string
  url: string
}
export interface ActionGroup {
  id: string
  name: string
  allocationPercent: number
  isControl: boolean
  mode: 'SEQUENTIAL' | 'PARALLEL'
  actions: CampaignAction[]
}
export type RecurUnit = 'DAY' | 'WEEK' | 'MONTH'
/**
 * Một khung thời gian của lịch lặp (SRS 3.2.5.3). Giờ theo giờ Lào; thứ 0 = CN … 6 = T7. Trường nâng cao chỉ có
 * nghĩa khi `CampaignSchedule.advanced`; null = suy từ ngày bắt đầu của khoảng thời gian chạy.
 */
export interface ScheduleFrame {
  unit: RecurUnit
  /** Lặp mỗi n ngày / tuần / tháng (1..99) */
  every?: number | null
  /** HH:mm */
  sendTime: string
  /** WEEK: các thứ chạy */
  weekdays?: number[] | null
  /** MONTH: DAY = ngày `monthDay`; WEEKDAY = thứ `weekday` của tuần `weekOrdinal` */
  monthMode?: 'DAY' | 'WEEKDAY' | null
  /** 1..31, -1 = ngày cuối tháng */
  monthDay?: number | null
  /** 1..4, -1 = tuần cuối */
  weekOrdinal?: number | null
  weekday?: number | null
  /** Hoàn thành sau n lần lặp (1..1000); null = tới hết khoảng thời gian chạy */
  maxRuns?: number | null
}
export interface CampaignSchedule {
  /** AFTER_INTERVAL / FIXED_DAY_IN_PERIOD: chỉ chiến dịch kế thừa (lịch tương đối theo nguồn) */
  type: 'NOW' | 'ONCE' | 'RECURRING' | 'AFTER_INTERVAL' | 'FIXED_DAY_IN_PERIOD'
  startAt: string | null
  endAt: string | null
  /** "Cài đặt nâng cao" của lịch lặp */
  advanced?: boolean | null
  frames?: ScheduleFrame[] | null
  /** Lịch lặp cũ (một chu kỳ, trước khung thời gian) — chỉ đọc; wizard đổi sang `frames` khi mở sửa */
  every?: number | null
  unit?: RecurUnit | null
  weekdays?: number[] | null
  sendTime?: string | null
  silentHours?: { enabled: boolean; from: string; to: string }
  /** Lịch tương đối của chiến dịch kế thừa */
  relative?: RelativeSchedule | null
}
export interface CampaignGoal {
  mode: 'AUTO_OCS' | 'MANUAL_FILE' | 'NONE'
  description: string
  attributionWindowDays: number
  stopOnGoal: boolean
  maxNoResponse: number | null
  /** Điều kiện đạt mục tiêu (AUTO_OCS) — cú pháp như tệp QUERY, thêm thuộc tính sự kiện (vas_registered) */
  conditions?: SegmentCondition[]
  /** Mục tiêu chuẩn (SRS UC-06 trường 15, contract §21): id mới chọn phải đang bật; id đã lưu giữ dù đã tắt */
  categoryId?: number | null
}
export interface CampaignDetail extends CampaignSummary {
  description: string | null
  language: 'LO' | 'EN' | 'VI'
  testIsdns: string[]
  actionGroups: ActionGroup[]
  schedule: CampaignSchedule
  goal: CampaignGoal
  budget: { expected: number; max: number | null }
  rejectReason: string | null
  history: { at: string; actor: string; action: string; note?: string | null }[]
  /** QA DEV-005: bắt buộc 1..1000 khi mode = TEST; OFFICIAL → null */
  testLimit: number | null
  /** QA DEV-006: bắt buộc khi type = EVENT; STATIC → null */
  eventTemplate: EventTemplate | null
  /** Chiến dịch loại trừ (SRS BR-06.11): id chiến dịch, có thể thuộc workspace khác. Id mới thêm phải Đang chạy. */
  excludeCampaignIds: number[]
  /** Thông tin các chiến dịch loại trừ (BE tra, chỉ đọc) */
  excludeCampaigns: CampaignRef[]
  /** Mục tiêu chuẩn đã gắn (BE tra, chỉ đọc); null = chưa chọn */
  goalCategory: GoalCategoryRef | null
  /** Chiến dịch nguồn (chiến dịch kế thừa); null = gốc / độc lập */
  parentCampaignId: number | null
  inheritType: InheritType | null
  /** Nguồn và gốc (BE tra, chỉ đọc) */
  parentCampaign: CampaignLite | null
  rootCampaign: CampaignLite | null
  /** Chiến dịch gốc khi đây là bản Chạy lại cho thuê bao gửi lỗi (V35) */
  rerunOf: CampaignLite | null
}
/** Chiến dịch loại trừ / ứng viên (GET /campaigns/exclusion-candidates) — chỉ thông tin nhận diện, kể cả workspace khác. */
export interface CampaignRef {
  id: number
  code: string
  name: string
  status: CampaignStatus
  startAt: string | null
  endAt: string | null
  workspaceCode: string
  workspaceName: string
}
/** Thân POST /campaigns/cost-estimate — phần của CampaignInput dùng để tính chi phí (contract §9). */
export type CostEstimateInput = Pick<CampaignInput, 'segmentId' | 'mode' | 'testLimit' | 'type' | 'actionGroups' | 'schedule' | 'startAt' | 'endAt'>
/** CostActionDto — `lineCost` = đơn giá × số tin SMS ghép × số kỳ lặp, cho một khách hàng. */
export interface CostAction {
  actionId: string
  type: ActionType
  unitPrice: number
  smsParts: number
  runs: number
  lineCost: number
  timeFee: number
}
/** CostGroupDto — nhóm không đối chứng: cost = recipients × perRecipient + timeFee. */
export interface CostGroup {
  groupId: string
  name: string
  allocationPercent: number
  recipients: number
  perRecipient: number
  timeFee: number
  cost: number
  actions: CostAction[]
}
/** CostEstimateDto (SRS BR-06.6): `total` đã làm tròn — đúng số BE chốt khi lưu. `perCycle`: chiến dịch vô hạn, ước tính 1 kỳ. */
export interface CostEstimate {
  targetCount: number
  runs: number
  perCycle: boolean
  priceQuoteId: number | null
  priceQuoteName: string | null
  total: number
  groups: CostGroup[]
}
export type CampaignInput = Omit<
  CampaignDetail,
  | 'id'
  | 'code'
  | 'status'
  | 'createdAt'
  | 'createdBy'
  | 'sentRate'
  | 'openRate'
  | 'conversionRate'
  | 'uplift'
  | 'deletable'
  | 'rejectReason'
  | 'history'
  | 'groupName'
  | 'segmentName'
  | 'expectedCost'
  | 'excludeCampaigns'
  | 'goalCategory'
  | 'chain'
  | 'parentCampaign'
  | 'rootCampaign'
  | 'rerunSubscribers'
  | 'rerunOf'
>

export interface CampaignGroup {
  id: number
  name: string
  description: string | null
  campaignCount: number
  runningCount: number
  /** Số chiến dịch theo trạng thái (thanh trạng thái ở danh sách nhóm) */
  statusCounts: Partial<Record<CampaignStatus, number>>
  /** Còn chuỗi chưa kết thúc → không xoá được (P-07) */
  hasActiveChain: boolean
  createdAt: string
  createdBy: string
  updatedAt: string | null
}
export interface CampaignGroupInput {
  name: string
  description: string | null
}
export interface GroupOption {
  id: number
  name: string
}
export interface AddCampaignsResult {
  requested: number
  added: number
  skipped: number
}
export interface GroupDeleteResult {
  id: number
  name: string
  ungrouped: number
}
/** Một dòng của cây chiến dịch ở Chi tiết nhóm */
export interface TreeNode {
  campaign: CampaignSummary
  role: ChainRole
  depth: number
  /** Ở gốc: số chiến dịch của chuỗi */
  chainSize: number
  /** Chiến dịch kế thừa: lần chạy dự kiến đầu tiên */
  firstRunAt: string | null
  /** Khớp từ khoá tìm */
  match: boolean
  children: TreeNode[]
}
export interface GroupTree {
  group: CampaignGroup
  items: TreeNode[]
  totalItems: number
  totalPages: number
  page: number
  size: number
  chainCount: number
  independentCount: number
  /** null = bật "Tạo chiến dịch kế thừa"; EMPTY = nhóm trống; NO_SOURCE = không chiến dịch nào làm nguồn được */
  inheritBlocked: 'EMPTY' | 'NO_SOURCE' | null
}

export interface ChannelStat {
  channel: Channel
  sent: number
  /** Số tin gateway không nhận (lỗi) — tỷ lệ gửi thành công = sent ÷ (sent + failed) */
  failed: number
  delivered: number
  opened: number
  clicked: number
  converted: number
}
export interface TimePoint {
  date: string
  sent: number
  opens: number
  clicks: number
  conversions: number
}
/**
 * GET /campaigns/{id}/not-converted — khách đã được gửi thành công nhưng chưa đạt mục tiêu (mục tiêu tự động OCS).
 * `measurable` false khi mục tiêu không phải AUTO_OCS (`GOAL_NOT_AUTO`) hoặc chưa có điều kiện (`GOAL_NO_CONDITIONS`).
 */
export interface NotConvertedSummary {
  measurable: boolean
  reason: 'GOAL_NOT_AUTO' | 'GOAL_NO_CONDITIONS' | null
  /** Ngày ảnh chụp thuê bao dùng để đo (yyyy-MM-dd); null = chưa có */
  snapshotDay: string | null
  sent: number
  notConverted: number
}
export interface CampaignReport {
  totals: { target: number; sent: number; delivered: number; failed: number; opens: number; clicks: number; conversions: number; spent: number }
  timeseries: TimePoint[]
  channels: ChannelStat[]
  groups: { groupName: string; isControl: boolean; target: number; sentRate: number; openRate: number; conversionRate: number; uplift: number | null }[]
}

/** ActionStatDto — GET /campaigns/{id}/action-stats: một dòng mỗi hành động của nhóm không đối chứng, số liệu cả chiến dịch. */
export interface CampaignActionStat {
  groupId: string | null
  groupName: string
  actionId: string
  /** thứ tự trong nhóm, từ 1 */
  step: number
  type: ActionType
  /** null với hành động không phải nhắn tin (cộng tài nguyên…) */
  channel: Channel | null
  sent: number
  failed: number
  pending: number
  skipped: number
  delivered: number
  /** chưa có nguồn ⇒ 0 */
  opens: number
  clicks: number
  conversions: number
  /** chênh lệch tỷ lệ chuyển đổi so với nhóm đối chứng (điểm %); null = chưa tính */
  uplift: number | null
}

export interface Metric {
  total: number
  previousTotal: number | null
  growth: number | null
}
/** GET /dashboard/effectiveness (UC-04 trường 13–15): chỉ số đã có nguồn — tin gửi và Đã chi theo chiến dịch trong kỳ. */
export interface CampaignEffect {
  id: number
  code: string
  name: string
  mode: CampaignMode
  group: string | null
  goalCategory: string | null
  sent: number
  failed: number
  /** sent ÷ (sent + failed); null khi chưa có tin chốt kết quả */
  successRate: number | null
  spent: number
}
/** label null = không có nhóm / chưa chọn mục tiêu */
export interface GroupEffect {
  label: string | null
  campaigns: number
  sent: number
  failed: number
  spent: number
}
export interface DashboardEffectiveness {
  spent: number
  sent: number
  failed: number
  best: CampaignEffect[]
  worst: CampaignEffect[]
  byGroup: GroupEffect[]
  byGoal: GroupEffect[]
}
export interface DashboardSummary {
  runningCampaigns: Metric
  pendingApprovals: Metric
  totalCampaigns: Metric
  reachedCustomers: Metric
  /** Số ngày của khoảng from..to (tính cả hai đầu) */
  periodDays: number
  /** Khoảng BE đã áp dụng, yyyy-MM-dd */
  from: string
  to: string
}

/** Dashboard Super Admin toàn hệ thống — GET /admin/dashboard/summary (QA DEV-022) */
export interface AdminDashboardSummary {
  activeWorkspaces: Metric
  runningCampaigns: Metric
  totalCampaigns: Metric
  totalUsers: Metric
  periodDays: number
}
/** GET /admin/dashboard/top-workspaces */
export interface TopWorkspace {
  rank: number
  id: number
  code: string
  name: string
  status: 'ACTIVE' | 'LOCKED'
  campaignCount: number
}

/** SUBTRACT: phép trừ tệp A − B (SRS UC-11, BR-11.4); AUDIENCE: lấy danh sách từ BCCS3 Audience API */
export type SegmentType = 'FILE' | 'QUERY' | 'SUBTRACT' | 'AUDIENCE' | 'EVENT' | 'CAMPAIGN_OUTCOME'
/**
 * Lựa chọn của bộ lọc Loại (danh sách tệp, Bước 2 wizard): chỉ các loại tạo được từ UI. EVENT / CAMPAIGN_OUTCOME (SRS UC-10)
 * do engine đợt 3 sinh, hiện chưa có tệp nào nên bị ẩn khỏi bộ lọc (quyết định 2026-12-19); cột Loại vẫn hiển thị được.
 */
export const SEGMENT_FILTER_TYPES: SegmentType[] = ['QUERY', 'FILE', 'SUBTRACT', 'AUDIENCE']
export type SegmentStatus = 'BUILDING' | 'READY' | 'FAILED' | 'ARCHIVED'
export interface SegmentCondition {
  field: string
  operator: 'EQ' | 'NEQ' | 'GT' | 'GTE' | 'LT' | 'LTE' | 'BETWEEN' | 'IN' | 'IS_NULL'
  value: string
  valueTo?: string
  join: 'AND' | 'OR'
}
export interface Segment {
  id: number
  name: string
  description: string | null
  type: SegmentType
  source: 'OCS' | 'DWH' | 'FILE' | 'SEGMENT' | 'CAMPAIGN' | 'EVENT' | 'BCCS3'
  status: SegmentStatus
  totalUsers: number
  fileName: string | null
  conditions: SegmentCondition[]
  /** Số chiến dịch dùng tệp ở mọi trạng thái — chỉ xoá được khi = 0 (SRS BR-10.1). */
  referencedBy: number
  /** READY và không còn chiến dịch chưa kết thúc dùng tệp → hiện nút Lưu trữ (SRS BR-10.3, BE tính). */
  archivable: boolean
  createdAt: string
  createdBy: string
  updatedAt: string | null
  /** Lý do khi status = FAILED (dựng tệp QUERY / SUBTRACT / nạp tệp AUDIENCE thất bại). */
  errorMessage?: string
  /** Kết quả import tệp FILE / nạp tệp AUDIENCE (vắng với tệp QUERY, tệp import trước V13, tệp AUDIENCE chưa nạp xong): totalRows = valid + duplicate + invalid. */
  importStats?: SegmentImportStats
  /** Tệp SUBTRACT: tệp gốc A và các tệp loại trừ B (id + tên lúc tạo) */
  subtract?: SegmentSubtractSource
  /** Tệp QUERY: ngày ảnh chụp thuê bao dùng khi dựng (yyyy-MM-dd); vắng = chưa có dữ liệu thuê bao lúc dựng */
  snapshotDay?: string
  /** Tệp AUDIENCE: request BCCS3 đã lưu (bảng, cột lấy về, điều kiện) */
  audience?: AudienceRequest
}
/** Kiểu dữ liệu Audience API (tài liệu mục 4.1) — BE chuẩn hoá kiểu cột catalog về các giá trị này. */
export type AudienceDataType = 'BOOLEAN' | 'INT' | 'LONG' | 'DOUBLE' | 'DATE' | 'STRING'
/** Toán tử Audience API (tài liệu mục 4.2). */
export type AudienceOperator = 'IS' | 'NOT' | 'LIKE' | 'NOT_LIKE' | 'GREATER_THAN' | 'GREATER_EQUAL_THAN' | 'LESS_THAN' | 'LESS_EQUAL_THAN'
export interface AudienceColumn {
  name: string
  dataType: AudienceDataType
}
export interface AudienceSelectedColumn {
  columnName: string
  dataType: AudienceDataType
  /** Đúng một cột 'PHONE' (cột số thuê bao); cột khác: tên cột viết HOA */
  targetField: string
}
export interface AudienceCondition {
  columnName: string
  operator: AudienceOperator
  dataType: AudienceDataType
  /** Nối với điều kiện kế tiếp; điều kiện cuối = null */
  logicalOperator?: 'AND' | 'OR' | null
  value: string
}
/** Body của verify / tạo tệp AUDIENCE (đúng định dạng BCCS3); conditions luôn là mảng */
export interface AudienceRequest {
  tableName: string
  selectedColumns: AudienceSelectedColumn[]
  conditions: AudienceCondition[]
}
/** POST /segments/audience/bccs3/verify — BCCS3 không trả số lượng thuê bao */
export interface AudienceVerifyResult {
  valid: boolean
  message: string | null
}
/** GET /segments/audience/bccs3/availability — tạo tệp được khi configured && enabled */
export interface AudienceAvailability {
  configured: boolean
  enabled: boolean
}
export interface SegmentSubtractSource {
  baseId: number
  baseName: string
  excludes: { id: number; name: string }[]
}
export interface SegmentImportStats {
  totalRows: number
  valid: number
  duplicate: number
  invalid: number
  /** V36: số hợp lệ bị loại vì ngoài đầu số Unitel / ACT_STATUS bị chặn (BR-11.7 ý 3) */
  filtered: number
}
/** Nhóm thuộc tính lọc (SegmentEnums.AttributeGroup) — thứ tự hiển thị theo BE. */
export type AttributeGroup = 'PROFILE' | 'LOCATION' | 'PACKAGE' | 'USAGE' | 'RECHARGE' | 'BALANCE' | 'DEVICE' | 'SERVICE' | 'EVENT'
export interface SegmentAttribute {
  field: string
  /** EVENT: thuộc tính sự kiện — chỉ có khi lấy với scope=JOURNEY (điều kiện hành trình chiến dịch) */
  group: AttributeGroup
  /** DATE: so theo ngày, giá trị yyyy-MM-dd */
  dataType: 'STRING' | 'NUMBER' | 'BOOLEAN' | 'DATE' | 'EVENT'
  /** Danh sách chọn = tối đa 200 giá trị phổ biến nhất trong ngày dữ liệu thuê bao mới nhất; vắng = nhập tự do */
  options?: string[]
}
/** POST /segments/estimate — snapshotDay vắng khi chưa có dữ liệu thuê bao (số ước tính là 0) */
export interface SegmentEstimate {
  estimatedCount: number
  snapshotDay?: string
}
export interface SegmentMember {
  recipientKey: string
  phone: string
  attributes: Record<string, string | number>
}

// ───── Đầu số gửi tin (cấu hình từng đầu số) — /settings/sender-numbers, hợp đồng giống LaoAds ─────
export type SenderKind = 'SHORTCODE' | 'BRANDNAME'
/**
 * Từ V19 mỗi bản ghi đầu số đúng một kênh, cố định sau khi tạo. SMS: đầu số ngắn hoặc brandname, kết nối gateway;
 * USSD: luôn SHORTCODE, chưa có kết nối; WHATSAPP: luôn BRANDNAME, kết nối ADA WhatsApp Business API (V28).
 */
export type SenderChannel = 'SMS' | 'USSD' | 'WHATSAPP'
export const SENDER_CHANNELS: SenderChannel[] = ['SMS', 'USSD', 'WHATSAPP']
/** SOAP = web service sendMT của SMS gateway Unitel (…/Service.asmx, AuthHeader + ServiceId) */
export type GatewayProtocol = 'NONE' | 'SMPP' | 'HTTP' | 'SOAP'
export type ConnectionTestCode = 'OK' | 'TIMEOUT' | 'REFUSED' | 'UNKNOWN_HOST' | 'AUTH_FAILED' | 'REJECTED' | 'PROTOCOL_ERROR' | 'ERROR'
/** TestResultDto */
export interface ConnectionTestResult {
  ok: boolean
  code: ConnectionTestCode
  detail: string | null
  latencyMs: number | null
  testedAt: string
}
/** GatewayDto */
export interface SenderGateway {
  protocol: GatewayProtocol
  /** SMPP */
  host: string | null
  port: number | null
  systemType: string | null
  /** HTTP: URL API; SOAP: URL endpoint …/Service.asmx */
  url: string | null
  /** SMPP system_id (≤ 15 ký tự) / HTTP user / SOAP Username của AuthHeader (≤ 128) */
  username: string | null
  /** Mật khẩu không bao giờ trả về — chỉ biết đã lưu hay chưa */
  hasPassword: boolean
  /** null = không giới hạn */
  tps: number | null
  /** SOAP sendMT: ServiceId gateway cấp */
  serviceId: string | null
  /** SOAP sendMT: SessionId (chuỗi chữ số, mặc định "0") */
  sessionId: string | null
  /** SOAP sendMT: Status (chuỗi chữ số, mặc định "1") */
  mtStatus: string | null
  lastTest: ConnectionTestResult | null
}
/** WhatsAppDto — ADA WhatsApp Business API (V28). Mật khẩu không bao giờ trả về — chỉ hasPassword. */
export interface SenderWhatsApp {
  /** null = chưa cấu hình */
  apiUrl: string | null
  email: string | null
  hasPassword: boolean
  /** số WhatsApp doanh nghiệp đã đăng ký ở ADA (tham số from) */
  fromNumber: string | null
  businessAccountId: string | null
  lastTest: ConnectionTestResult | null
  /** V31: khoá webhook — URL đặt ở ADA BMP = <origin>/api/v1/webhooks/ada/{webhookToken} */
  webhookToken: string | null
}
/** Một template WhatsApp trên ADA (WhatsAppTemplateDto) */
export interface WhatsAppTemplate {
  id: string | null
  name: string
  language: string | null
  /** APPROVED | PENDING | REJECTED… */
  status: string | null
  category: string | null
  /** IMAGE | VIDEO | DOCUMENT | TEXT | null */
  headerType: string | null
  header: string | null
  body: string | null
  footer: string | null
  /** số biến {{n}} của thân */
  bodyParams: number
  /** số nút có phần động */
  buttonParams: number
  buttons: string[]
  bodyExamples: string[]
}
/** Danh sách template: ok = false khi ADA lỗi — code / detail nói vì sao */
export interface WhatsAppTemplates {
  ok: boolean
  code: ConnectionTestCode
  detail: string | null
  templates: WhatsAppTemplate[]
}
/**
 * Gửi thử WhatsApp. TEMPLATE: tin template như hành động WhatsApp của chiến dịch. TEXT: tin văn bản thường (tối đa
 * 4096 ký tự) — WhatsApp chỉ giao khi người nhận đã nhắn tới số doanh nghiệp trong 24 giờ qua.
 */
export type WhatsAppTestSendInput =
  | {
      type: 'TEMPLATE'
      isdn: string
      templateName: string
      templateLang: string
      params: string[]
      headerType: string | null
      header: string | null
      buttonParams: string[]
    }
  | { type: 'TEXT'; isdn: string; text: string }
/** Kết quả gửi thử WhatsApp: messageId = mã tin ADA (webhook trạng thái giao tin dùng mã này) */
export interface WhatsAppTestSendResult {
  ok: boolean
  code: ConnectionTestCode
  detail: string | null
  latencyMs: number | null
  sentAt: string
  receiver: string
  messageId: string | null
}
/** TestSendResultDto — "Gửi tin thử" (chỉ SOAP). ok = gateway đã nhận yêu cầu; detail kèm sendMTResult. */
export interface SenderTestSendResult {
  ok: boolean
  code: ConnectionTestCode
  detail: string | null
  latencyMs: number | null
  sentAt: string
  /** số đã chuẩn hoá 856… */
  receiver: string
}
/** ChargingGatewayDto — kết nối CGGW (SOAP processCharging), một cấu hình cho cả hệ thống. configured = false: chưa lưu lần nào. */
export interface ChargingGateway {
  configured: boolean
  /** địa chỉ web service, có thể kèm ?wsdl */
  url: string | null
  username: string | null
  /** Mật khẩu không bao giờ trả về */
  hasPassword: boolean
  providerId: string | null
  serviceId: string | null
  /** mặc định ModifyBalReturnAllBal */
  cmd: string
  connectTimeoutSeconds: number
  readTimeoutSeconds: number
  /** engine (đợt 3) chỉ gọi CGGW khi bật; cộng thử không cần bật */
  enabled: boolean
  lastTest: ConnectionTestResult | null
  updatedAt: string | null
  updatedBy: string | null
}
/** ChargingGatewayRequest — password rỗng = giữ mật khẩu đã lưu (lần đầu bắt buộc). */
export interface ChargingGatewayInput {
  url: string
  username: string
  password: string
  providerId: string
  serviceId: string
  cmd: string
  connectTimeoutSeconds: number | null
  readTimeoutSeconds: number | null
  enabled: boolean
}
/** ChargingTestChargeResultDto — "Cộng thử". ok = return 0 và ErrorCode rỗng / 0; returnValue / errorCode / description nguyên văn CGGW. */
export interface ChargingTestChargeResult {
  ok: boolean
  code: ConnectionTestCode
  detail: string | null
  latencyMs: number | null
  chargedAt: string
  receiver: string
  requestId: string
  returnValue: string | null
  errorCode: string | null
  description: string | null
}
/** UMoneyGatewayDto — kết nối ví U-Money (REST, OAuth2), một cấu hình cho cả hệ thống. configured = false: chưa lưu lần nào. */
export interface UMoneyGateway {
  configured: boolean
  /** địa chỉ gốc API, vd http://host:8087 */
  baseUrl: string | null
  /** mặc định /ewallet/token */
  tokenPath: string
  /** mặc định /api/v1.0/partner/creditAccount — dùng khi cộng thử tiền */
  creditPath: string
  clientId: string | null
  /** Client secret không bao giờ trả về */
  hasClientSecret: boolean
  username: string | null
  /** Mật khẩu không bao giờ trả về */
  hasPassword: boolean
  merchantService: string | null
  connectTimeoutSeconds: number
  readTimeoutSeconds: number
  enabled: boolean
  lastTest: ConnectionTestResult | null
  updatedAt: string | null
  updatedBy: string | null
}
/** UMoneyGatewayRequest — clientSecret / password rỗng = giữ giá trị đã lưu (lần đầu bắt buộc); đường dẫn rỗng = mặc định. */
export interface UMoneyGatewayInput {
  baseUrl: string
  tokenPath: string
  creditPath: string
  clientId: string
  clientSecret: string
  username: string
  password: string
  merchantService: string
  connectTimeoutSeconds: number | null
  readTimeoutSeconds: number | null
  enabled: boolean
}
/** TestCreditRequest — cộng thử tiền U-Money: số trong whitelist bắn thử, amount Kip 1–100.000, content ≤ 200 ký tự. */
export interface UMoneyTestCreditInput {
  phoneNumber: string
  amount: number
  content: string
}
/** SUCCESS: đã cộng; FAILED: chắc chắn chưa cộng; UNKNOWN: đã gửi nhưng không rõ kết quả — đối soát bằng merchantTransId. */
export type UMoneyCreditStatus = 'SUCCESS' | 'FAILED' | 'UNKNOWN'
/** TestCreditDto — kết quả cộng thử; responseCode / message / transId / transDate nguyên văn U-Money (null khi không có). */
export interface UMoneyTestCreditResult {
  status: UMoneyCreditStatus
  httpStatus: number | null
  responseCode: string | null
  message: string | null
  transId: string | null
  transDate: string | null
  detail: string | null
  latencyMs: number | null
  phoneNumber: string
  amount: number
  merchantService: string
  merchantTransId: string
  merchantTransDate: string
  at: string
  /** Lần đầu bị U-Money từ chối rõ ràng (401 / 99998) trước khi gửi lại với merchantTransId mới; null = không gửi lại. merchantTransId ở trên là của lần cuối. */
  firstAttempt: UMoneyCreditAttempt | null
}
export interface UMoneyCreditAttempt {
  merchantTransId: string
  merchantTransDate: string
  httpStatus: number | null
  responseCode: string | null
  message: string | null
  detail: string | null
}
// ───── USSD Push (đặc tả API USSD Push v1.2) — BE gọi thay FE, đợt 1 chỉ đọc kịch bản ─────
/** Quyền dò được ở lần kiểm tra kết nối gần nhất. */
export type UssdPermission = 'SCRIPT_VIEW' | 'WEBSERVICE_VIEW'
export const USSD_PERMISSIONS: UssdPermission[] = ['SCRIPT_VIEW', 'WEBSERVICE_VIEW']
/** UssdGatewayDto — một cấu hình cho cả hệ thống; mật khẩu không bao giờ trả về. configured = false: chưa lưu lần nào. */
export interface UssdGateway {
  configured: boolean
  /** địa chỉ gốc, gồm /ussd-push-api, vd http://host:8081/ussd-push-api */
  baseUrl: string | null
  username: string | null
  hasPassword: boolean
  timeoutSeconds: number
  enabled: boolean
  permissions: UssdPermission[]
  lastTest: ConnectionTestResult | null
  updatedAt: string | null
  updatedBy: string | null
}
/** password rỗng = giữ giá trị đã lưu (lần đầu bắt buộc); timeoutSeconds null = 15. */
export interface UssdGatewayInput {
  baseUrl: string
  username: string
  password: string
  timeoutSeconds: number | null
  enabled: boolean
}
export interface UssdTestResult extends ConnectionTestResult {
  permissions: UssdPermission[]
}
/** 1 thông báo một chiều, 2 có menu bấm phím */
export type UssdPushType = 1 | 2
export const USSD_PUSH_TYPES: UssdPushType[] = [1, 2]
/** 0 mở đầu, 1 kết thúc, 2 menu con, 3 gọi Webservice */
export type UssdStateType = 0 | 1 | 2 | 3
export interface UssdScript {
  programId: number
  name: string
  pushType: UssdPushType
  /** 0 tắt, 1 bật */
  status: 0 | 1
}
export interface UssdWindow {
  /** HH:mm giờ Lào */
  from: string
  to: string
  status: 0 | 1
}
export interface UssdState {
  stateId: number
  name: string
  type: UssdStateType
  charSet: number | null
  content: string | null
  webserviceId: number | null
  defaultNextStep: number | null
}
export interface UssdTransition {
  fromStateId: number
  /** phím bấm (bước menu) hoặc mã kết quả Webservice (bước type 3); "*" = mọi giá trị còn lại */
  input: string
  toStateId: number
}
export interface UssdScriptDetail extends UssdScript {
  /** tin đầu tiên thuê bao nhận được */
  content: string | null
  windows: UssdWindow[]
  states: UssdState[]
  transitions: UssdTransition[]
}
export interface UssdReportChoice {
  input: string
  nextStateName: string | null
  totalSubscribers: number
}
export interface UssdReportMenu {
  stateId: number
  stateName: string
  choices: UssdReportChoice[]
}
export interface UssdReportProgram {
  programId: number
  programName: string
  menus: UssdReportMenu[]
}
/** Báo cáo USSD của chiến dịch (API 10) — mọi số là số thuê bao khác nhau. configured = false: chưa cấu hình kết nối (số 0). */
export interface UssdReport {
  configured: boolean
  campaignCode: string
  totalPushed: number
  totalResponded: number
  totalRegisterSuccess: number
  totalRegisterFailed: number
  totalRegisterUnknown: number
  programs: UssdReportProgram[]
}

// ───── USSD Push đợt 2: soạn kịch bản (API 03/04) và Webservice (API 06/07/08) ─────
/** Một bước khi lưu: stateId âm = bước mới (số tạm), dương = giữ bước cũ lấy từ chi tiết kịch bản. */
export interface UssdStateInput {
  stateId: number
  name: string
  type: UssdStateType
  /** 1 hoặc 2, null = mặc định 2 */
  charSet: 1 | 2 | null
  /** bắt buộc với type 0, 1, 2; ≤ 1000 ký tự */
  content: string | null
  /** chỉ type 3, Webservice đang bật */
  webserviceId: number | null
  defaultNextStep: number | null
}
/** Body thêm (POST /ussd/scripts) / sửa toàn bộ (PUT /ussd/scripts/{id} — kịch bản phải đang tắt). */
export interface UssdScriptInput {
  name: string
  pushType: UssdPushType
  status: 0 | 1
  windows: UssdWindow[]
  states: UssdStateInput[]
  transitions: UssdTransition[]
}
export interface UssdScriptSaveResult {
  programId: number
  status: 0 | 1
  /** số thuê bao đang chờ bị bỏ khi tắt */
  skippedCount: number
  stateIdMap: { tempId: number; stateId: number }[]
}
/** Kết quả gửi thử kịch bản tới một số (API 09): INSERTED = đã vào hàng chờ, DUPLICATE = đã có từ trước */
export interface UssdTestPushResult {
  programId: number
  /** dạng 856… */
  isdn: string
  isdnMasked: string
  campaignId: string
  batchId: string
  result: 'INSERTED' | 'DUPLICATE' | string
  queueId: number | null
  expiresAt: string
  /** kịch bản thực sự nhận lô: chính kịch bản gốc (trong khung giờ) hoặc bản sao [TEST] khung cả ngày */
  viaProgramId: number
  viaCopy: boolean
}
/** 1 SOAP, 2 REST */
export type UssdWsType = 1 | 2
export const USSD_WS_TYPES: UssdWsType[] = [1, 2]
/** 1 JSON, 2 chuỗi mã|thông báo; null với SOAP */
export type UssdWsResponseType = 1 | 2
export const USSD_WS_RESPONSE_TYPES: UssdWsResponseType[] = [1, 2]
/** Webservice (API 06) — không bao giờ có tài khoản dịch vụ. */
export interface UssdWebservice {
  webserviceId: number
  name: string
  status: 0 | 1
  url: string
  webserviceType: UssdWsType
  responseType: UssdWsResponseType | null
  errorCodeTag: string | null
  /** mili giây */
  timeout: number
  template: string | null
  header: string | null
}
/** KEEP: giữ tài khoản đang lưu (thêm mới = không có); SET: đặt mới (cả hai, chuỗi đã mã hoá PassTranformer); CLEAR: xoá (chỉ khi sửa). */
export type UssdWsCredentials = 'KEEP' | 'SET' | 'CLEAR'
export const USSD_WS_CREDENTIALS: UssdWsCredentials[] = ['KEEP', 'SET', 'CLEAR']
export interface UssdWebserviceInput {
  name: string
  status: 0 | 1
  url: string
  webserviceType: UssdWsType
  responseType: UssdWsResponseType | null
  errorCodeTag: string | null
  timeout: number
  template: string | null
  header: string | null
  credentials: UssdWsCredentials
  username: string | null
  password: string | null
}
export interface UssdWebserviceSaveResult {
  webserviceId: number
  status: 0 | 1
}

/** Bccs3SourceDto — kết nối BCCS3 Audience API (nguồn tệp AUDIENCE), một cấu hình cho cả hệ thống. configured = false: chưa lưu lần nào. */
export interface Bccs3Source {
  configured: boolean
  /** gồm cả prefix, vd http://host:8082/api/v1/internal/bbcs3 */
  baseUrl: string | null
  /** API key không bao giờ trả về */
  hasApiKey: boolean
  connectTimeoutSeconds: number
  readTimeoutSeconds: number
  /** stream quá số giây này không có dòng mới → nạp tệp thất bại */
  streamIdleSeconds: number
  enabled: boolean
  lastTest: ConnectionTestResult | null
  updatedAt: string | null
  updatedBy: string | null
}
/** Bccs3SourceRequest — apiKey rỗng = giữ giá trị đã lưu (lần đầu bắt buộc); timeout null = mặc định. */
export interface Bccs3SourceInput {
  baseUrl: string
  apiKey: string
  connectTimeoutSeconds: number | null
  readTimeoutSeconds: number | null
  streamIdleSeconds: number | null
  enabled: boolean
}
/** PolicyDto — mọi trường null = theo chính sách chung (/settings/notification). */
export interface SenderPolicy {
  retryMaxAttempts: number | null
  retryIntervalMinutes: number | null
  /** null = theo chung; true = khung riêng; false = đầu số này không chặn giờ */
  silentHoursEnabled: boolean | null
  silentFrom: string | null
  silentTo: string | null
  /** null = không giới hạn */
  dailyLimit: number | null
}
/** SenderDto */
export interface SenderNumber {
  id: number
  code: string
  kind: SenderKind
  description: string | null
  enabled: boolean
  channel: SenderChannel
  allWorkspaces: boolean
  workspaceIds: number[]
  /** chỉ SMS; null ở USSD / WhatsApp */
  gateway: SenderGateway | null
  /** chỉ WhatsApp; null ở SMS / USSD */
  whatsapp: SenderWhatsApp | null
  policy: SenderPolicy
  /** Số tin đã gửi qua đầu số trong ngày — luôn 0 cho tới khi có engine gửi tin (đợt 3) */
  sentToday: number
  createdAt: string
  createdBy: string | null
  updatedAt: string | null
  updatedBy: string | null
}
export interface SenderGatewayInput {
  protocol: GatewayProtocol
  host: string | null
  port: number | null
  systemType: string | null
  url: string | null
  username: string | null
  /** bỏ trống/null = giữ mật khẩu đã lưu; chuỗi khác rỗng = thay */
  password?: string | null
  /** true = xoá mật khẩu đã lưu */
  clearPassword?: boolean
  tps: number | null
  /** SOAP sendMT — sessionId / mtStatus chỉ chữ số, null = "0" / "1" */
  serviceId: string | null
  sessionId: string | null
  mtStatus: string | null
}
/** WhatsAppRequest — mọi trường trống = chưa cấu hình kết nối; password trống = giữ mật khẩu đã lưu. */
export interface SenderWhatsAppInput {
  /** null = https://bizmsgapi.ada-asia.com/prod */
  apiUrl: string | null
  email: string | null
  password?: string | null
  clearPassword?: boolean
  fromNumber: string | null
  businessAccountId: string | null
}
/** SenderRequest — POST / PUT gửi đầy đủ. channel chỉ đọc khi thêm; kind chỉ SMS cần. */
export interface SenderNumberInput {
  code: string
  channel: SenderChannel
  kind: SenderKind | null
  description: string | null
  enabled: boolean
  allWorkspaces: boolean
  workspaceIds: number[]
  gateway: SenderGatewayInput | null
  whatsapp: SenderWhatsAppInput | null
  policy: SenderPolicy
}
/** AvailableSenderDto — đầu số workspace hiện tại được dùng (wizard chọn đầu số). */
export interface AvailableSender {
  id: number
  code: string
  channel: SenderChannel
  kind: SenderKind
  description: string | null
}
/** WhitelistDto — số nội bộ được nhận tin bắn thử (SRS BR-06.17; SUPER_ADMIN quản lý, contract §11). ISDN dạng 856…. */
// ───── Chống làm phiền (V36, SRS BR-06.15 / BR-06.18 / BR-21.6) ─────
export type ContactBlockType = 'BLACKLIST' | 'VIP' | 'INTERNAL' | 'ENTERPRISE' | 'OPT_OUT'
export const CONTACT_BLOCK_TYPES: ContactBlockType[] = ['BLACKLIST', 'VIP', 'INTERNAL', 'ENTERPRISE', 'OPT_OUT']
/** null / mảng rỗng = quy tắc đó tắt. */
export interface ContactPolicy {
  freqCapDay: number | null
  freqCapWeek: number | null
  blockedActStatus: string[]
  unitelPrefixes: string[]
  updatedAt: string | null
  updatedBy: string | null
}
/** Thân PUT: danh sách gửi dạng chuỗi cách nhau dấu phẩy; trống = tắt. */
export interface ContactPolicyInput {
  freqCapDay: number | null
  freqCapWeek: number | null
  blockedActStatus: string
  unitelPrefixes: string
}
export interface ContactBlock {
  id: number
  isdn: string
  type: ContactBlockType
  note: string | null
  createdAt: string
  createdBy: string | null
}
export interface ContactBlockImportResult {
  totalRows: number
  added: number
  existing: number
  duplicate: number
  invalid: number
}
export interface TestWhitelistEntry {
  id: number
  isdn: string
  note: string | null
  enabled: boolean
  createdAt: string
  createdBy: string | null
  updatedAt: string | null
  updatedBy: string | null
}
/** Thân POST / PUT; `enabled` vắng: tạo mới = bật, sửa = giữ nguyên. */
export interface TestWhitelistInput {
  isdn: string
  note?: string | null
  enabled?: boolean
}
/** AvailableDto — số đang bật để wizard chọn khi bắn thử (quyền CAMPAIGN_CREATE). */
export interface TestWhitelistAvailable {
  isdn: string
  note: string | null
}
/** GoalCategoryDto — danh mục Mục tiêu chuẩn (SRS UC-21, UC-06 trường 15; SUPER_ADMIN quản lý, contract §21). Không xoá. */
export interface GoalCategory {
  id: number
  /** Chữ in hoa / số / _, cố định sau khi tạo */
  code: string
  name: string
  description: string | null
  enabled: boolean
  createdAt: string
  createdBy: string | null
  updatedAt: string | null
  updatedBy: string | null
}
/** Thân POST (cần `code`) / PUT (bỏ qua `code`); `enabled` vắng: tạo mới = bật, sửa = giữ nguyên. */
export interface GoalCategoryInput {
  code?: string
  name: string
  description?: string | null
  enabled?: boolean
}
/** AvailableDto — mục tiêu đang bật cho wizard bước 5. */
export interface GoalCategoryAvailable {
  id: number
  code: string
  name: string
  description: string | null
}
/** GoalCategoryRefDto — mục tiêu chuẩn đã gắn với chiến dịch; `enabled` = false nếu đã tắt sau đó. */
export interface GoalCategoryRef {
  id: number
  code: string
  name: string
  enabled: boolean
}
/** NotificationType — sự kiện chiến dịch sinh thông báo (SRS UC-14, contract §18). */
export type NotificationType =
  | 'CAMPAIGN_PENDING_APPROVAL'
  | 'CAMPAIGN_APPROVED'
  | 'CAMPAIGN_REJECTED'
  | 'CAMPAIGN_STARTED'
  | 'CAMPAIGN_COMPLETED'
  /** Tự dừng do Đã chi chạm Ngân sách tối đa (BR-06.16); `params.reason` nêu Đã chi và ngân sách. */
  | 'CAMPAIGN_AUTO_STOPPED'
export type NotificationFilter = 'ALL' | 'UNREAD' | 'READ'
/**
 * NotificationDto — params do BE ghi lúc tạo: `code`, `name`, `actor` (người gây ra sự kiện, `system` cho job),
 * `reason` (chỉ REJECTED), `status` (chỉ APPROVED: trạng thái sau duyệt). FE tự dịch theo ngôn ngữ đang chọn.
 */
export interface AppNotification {
  id: number
  type: NotificationType
  campaignId: number | null
  params: Record<string, string>
  createdAt: string
  readAt: string | null
}
/** Sự kiện SSE `notification` trên /notifications/stream. */
export interface NotificationStreamEvent {
  workspaceId: number
  kind: 'NEW' | 'READ'
}
export interface NotificationSettings {
  retryMaxAttempts: number
  retryIntervalMinutes: number
  refundOnFailure: boolean
  silentHoursEnabled: boolean
  silentFrom: string
  silentTo: string
  defaultLanguage: 'LO' | 'EN' | 'VI'
  /** V27: trần số khách hàng của chiến dịch Thử nghiệm (testLimit ∈ [1, giá trị này]), 1–1.000.000, mặc định 1000 */
  testModeMaxCustomers: number
}

// ───────────── Đồng bộ dữ liệu — /admin/sync (chỉ SUPER_ADMIN, chuyển từ BOC, contract §12) ─────────────
/** Loại CSDL nguồn — mỗi loại chỉ nhận URL JDBC có tiền tố tương ứng. MYSQL = BCCS3. */
export type SyncSourceType = 'ORACLE' | 'HIVE' | 'POSTGRES' | 'MYSQL' | 'MARIADB'
export const SYNC_SOURCE_TYPES: SyncSourceType[] = ['ORACLE', 'HIVE', 'POSTGRES', 'MYSQL', 'MARIADB']
/**
 * TRUNCATE_LOAD = thay toàn bộ · APPEND_SNAPSHOT = thay các dòng snapshot_date hôm nay · APPEND_ALL = nạp thêm ·
 * DAY_PARTITION = ảnh chụp thuê bao theo ngày — chỉ cho bảng lads_subscriber_snapshot và bảng đó chỉ nạp bằng cách này.
 */
export type SyncLoadStrategy = 'TRUNCATE_LOAD' | 'APPEND_SNAPSHOT' | 'APPEND_ALL' | 'DAY_PARTITION'
/** Các cách nạp cho bảng tuỳ chọn (DAY_PARTITION tự chọn khi đích là bảng ảnh chụp thuê bao). */
export const SYNC_LOAD_STRATEGIES: SyncLoadStrategy[] = ['TRUNCATE_LOAD', 'APPEND_SNAPSHOT', 'APPEND_ALL']
/** BLOCKED = không chạy vì tiến trình phụ thuộc chưa SUCCESS trong khoảng lookback */
export type SyncRunStatus = 'RUNNING' | 'SUCCESS' | 'FAILED' | 'BLOCKED'
export const SYNC_RUN_STATUSES: SyncRunStatus[] = ['RUNNING', 'SUCCESS', 'FAILED', 'BLOCKED']
export type SyncRunBy = 'SCHEDULER' | 'MANUAL'

/** DbConnectionDto — mật khẩu không bao giờ trả về, chỉ hasPassword. */
export interface SyncDatabase {
  id: number
  name: string
  sourceType: SyncSourceType
  connectionUrl: string
  username: string | null
  hasPassword: boolean
  description: string | null
  enabled: boolean
  lastTestAt: string | null
  lastTestStatus: 'OK' | 'FAILED' | null
  lastTestMessage: string | null
  /** Số tiến trình gắn với CSDL (kể cả đã lưu trữ) / đang hoạt động */
  usedByProcesses: number
  activeUsedByProcesses: number
  archived: boolean
  archivedAt: string | null
  archivedBy: string | null
  createdAt: string
  createdBy: string | null
  updatedAt: string | null
  updatedBy: string | null
}
/** DbConnectionRequest — password trống/null = giữ mật khẩu đã lưu; clearPassword = xoá. */
export interface SyncDatabaseInput {
  name: string
  sourceType: SyncSourceType
  connectionUrl: string
  username: string | null
  password?: string | null
  clearPassword?: boolean
  description: string | null
  enabled: boolean
}
/** ConnectionTestDto — luôn HTTP 200, kết quả nằm trong ok/message. */
export interface SyncConnectionTest {
  ok: boolean
  message: string | null
  testedAt: string
}

/** SyncProcessDto — lastStatus = RUNNING khi đang có lần chạy; scheduled = đang có lịch Quartz. */
export interface SyncProcess {
  id: number
  name: string
  databaseId: number
  databaseName: string | null
  sourceType: SyncSourceType | null
  /** null = chỉ chạy tay */
  scheduleCron: string | null
  targetTable: string
  enabled: boolean
  loadStrategy: SyncLoadStrategy
  lastRunAt: string | null
  lastStatus: SyncRunStatus | null
  /** Số dòng của lần SUCCESS gần nhất */
  rowsLast: number | null
  scheduled: boolean
  archived: boolean
  archivedAt: string | null
  createdAt: string
  createdBy: string | null
  updatedAt: string | null
  updatedBy: string | null
}
/** SyncProcessDetailDto */
export interface SyncProcessDetail extends SyncProcess {
  connectionUrl: string | null
  username: string | null
  databaseArchived: boolean
  sqlCommand: string
  /** 5 lần chạy gần nhất, mới nhất trước */
  recentRuns: SyncRun[]
  /** Thượng nguồn: tiến trình này phụ thuộc */
  dependencies: SyncDependency[]
  /** Hạ nguồn: tiến trình đang phụ thuộc tiến trình này */
  dependents: SyncDependency[]
}
/** SyncProcessRequest — dependencies chỉ dùng khi tạo (sửa qua /processes/{id}/dependencies). */
export interface SyncProcessInput {
  name: string
  databaseId: number
  sqlCommand: string
  targetTable: string
  /** null/rỗng = chỉ chạy tay */
  scheduleCron: string | null
  loadStrategy: SyncLoadStrategy
  enabled: boolean
  dependencies?: SyncDependencyInput[]
}
/** DependencyDto */
export interface SyncDependency {
  id: number
  processId: number
  processName: string | null
  dependsOnId: number
  dependsOnName: string | null
  lookbackHours: number
}
/** DependencyRequest — lookbackHours 1..720 */
export interface SyncDependencyInput {
  dependsOnId: number
  lookbackHours: number
}
/** SyncRunDto — rows = tiến độ khi RUNNING (cập nhật mỗi 50.000 dòng), tổng số dòng khi SUCCESS. */
export interface SyncRun {
  id: number
  processId: number
  processName: string | null
  startedAt: string
  endedAt: string | null
  status: SyncRunStatus
  rows: number | null
  durationSec: number | null
  runBy: SyncRunBy
  runByUser: string | null
  errorMessage: string | null
  /** yyyy-MM-dd */
  snapshotDate: string | null
  retryOf: number | null
  blockedReason: string | null
  insertSql: string | null
  cleanupSql: string | null
}
/** SyncEngine.ColumnInfo — existsInTarget null khi bảng đích chưa có; meta = run_id / snapshot_date do engine ghi. */
export interface SyncColumnInfo {
  name: string
  typeLabel: string
  existsInTarget: boolean | null
  meta: boolean
}
/** SyncEngine.SqlPreview */
export interface SyncSqlPreview {
  insertSql: string
  cleanupSql: string | null
  mapping: SyncColumnInfo[]
  strategy: SyncLoadStrategy
  targetExists: boolean
  createTableDdl: string | null
  canCreateTarget: boolean
  cannotCreateReason: string | null
}
/** CronPreviewDto — giờ Lào */
export interface SyncCronPreview {
  valid: boolean
  message: string | null
  nextRuns: string[]
}
export interface SyncHistoryQuery extends PageQuery {
  processId?: number | ''
  status?: SyncRunStatus | ''
  /** yyyy-MM-dd */
  from?: string
  to?: string
}

// ───── Dữ liệu thuê bao (ảnh chụp theo ngày) — /admin/subscriber-data, SUPER_ADMIN ─────
export interface SubscriberDataDay {
  /** yyyy-MM-dd */
  day: string
  rowCount: number
  /** Dòng bỏ qua: ISDN không hợp lệ hoặc trùng trong ngày */
  skippedRows: number
  source: 'SYNC' | 'UPLOAD'
  /** Tên tiến trình đồng bộ hoặc tên file */
  sourceRef: string | null
  loadedAt: string
  loadedBy: string | null
}
export interface SubscriberDataOverview {
  /** Số ngày giữ lại (UNICAMPAIGN_SUBSCRIBER_RETENTION_DAYS) */
  retentionDays: number
  /** Ngày tệp khách hàng đang đọc; null = chưa có dữ liệu */
  latestDay: string | null
  /** Mới nhất trước */
  days: SubscriberDataDay[]
}
export interface SubscriberImportResult {
  fileName: string
  days: { day: string; rows: number; skipped: number }[]
  rows: number
  skipped: number
  /** Cột trong file không có trong bảng (thông tin định danh…) — bị bỏ qua */
  ignoredColumns: string[]
  /** Ngày cũ bị xoá do quá số ngày giữ lại */
  pruned: string[]
}

// ───── Email cảnh báo chiến dịch (V25) ─────
export type MailSecurity = 'NONE' | 'STARTTLS' | 'SSL'
export const MAIL_SECURITIES: MailSecurity[] = ['STARTTLS', 'SSL', 'NONE']
export type MailLanguage = 'VI' | 'EN' | 'LO'
export type MailKind = 'CAMPAIGN_SEND_FAILED' | 'CAMPAIGN_COMPLETED'
export type MailStatus = 'PENDING' | 'SENT' | 'FAILED' | 'SKIPPED'
export const MAIL_STATUSES: MailStatus[] = ['PENDING', 'SENT', 'FAILED', 'SKIPPED']
/** GET /settings/mail — configured = false: chưa lưu lần nào (các trường là mặc định). Mật khẩu không bao giờ trả về. */
export interface MailSettings {
  configured: boolean
  host: string | null
  port: number | null
  security: MailSecurity
  /** null = máy chủ không yêu cầu đăng nhập */
  username: string | null
  hasPassword: boolean
  fromAddress: string | null
  fromName: string | null
  /** Địa chỉ web UniCampaign dùng cho link trong thư */
  appUrl: string | null
  language: MailLanguage
  timeoutSeconds: number
  /** Tắt = không gửi thư nào (thư đang chờ chuyển SKIPPED) */
  enabled: boolean
  /** Thư báo tin gửi lỗi (gom theo khoảng failureIntervalMinutes) */
  alertFailure: boolean
  /** Thư báo chiến dịch hết thời gian chạy */
  alertCompleted: boolean
  failureIntervalMinutes: number
  lastTest: ConnectionTestResult | null
  updatedAt: string | null
  updatedBy: string | null
}
/** PUT /settings/mail — password rỗng = giữ mật khẩu đã lưu; số null = mặc định */
export interface MailSettingsInput {
  host: string
  port: number | null
  security: MailSecurity
  username: string
  password: string
  clearPassword: boolean
  fromAddress: string
  fromName: string
  appUrl: string
  language: MailLanguage
  timeoutSeconds: number | null
  enabled: boolean
  alertFailure: boolean
  alertCompleted: boolean
  failureIntervalMinutes: number | null
}
/** GET /settings/mail/outbox — một thư đã xếp / gửi */
export interface MailOutboxItem {
  id: number
  kind: MailKind
  campaignId: number | null
  workspaceId: number | null
  recipients: string[]
  subject: string
  body: string
  status: MailStatus
  attempts: number
  /** "MÃ: chi tiết" của lần gửi lỗi gần nhất, hoặc lý do bỏ qua */
  lastError: string | null
  /** Thư báo lỗi: số tin lỗi trong khoảng periodFrom–periodTo */
  failedCount: number | null
  periodFrom: string | null
  periodTo: string | null
  createdAt: string
  /** Lần gửi (lại) kế tiếp khi còn PENDING */
  nextAt: string | null
  sentAt: string | null
}
export interface MailOutboxQuery {
  status?: MailStatus | ''
  page?: number
  size?: number
}

// ───── Lần gửi tin tiếp theo của chiến dịch (yêu cầu 21/12/2026, mục 6) ─────
export type NextSendState = 'UPCOMING' | 'SENT_ALL' | 'ENDED' | 'EVENT_UNSUPPORTED' | 'NO_SEGMENT' | 'NO_SMS' | 'DISPATCH_OFF'
/** GET /campaigns/{id}/next-send */
export interface CampaignNextSend {
  state: NextSendState
  /** WHITELIST | ALL | OFF (UNICAMPAIGN_DISPATCH_MODE) */
  dispatchMode: 'WHITELIST' | 'ALL' | 'OFF'
  /** true = đã lập danh sách gửi (đọc các tin còn chờ); false = ước tính từ tệp khách hàng */
  planned: boolean
  /** Thời điểm dự kiến; null = gửi ngay khi được duyệt */
  at: string | null
  paused: boolean
  awaitingApproval: boolean
  /** Số khách hàng sẽ nhận tin ở lần gửi tiếp theo */
  customers: number
  messages: number
  /** Khách hàng thuộc các nhóm nhận tin (trước khi trừ loại trừ / whitelist) */
  candidates: number
  /** Trừ vì thuộc chiến dịch loại trừ đang chạy */
  excluded: number
  /** Trừ vì ngoài whitelist bắn thử (chế độ WHITELIST) */
  notWhitelisted: number
  segmentMembers: number
  /** Nhóm đối chứng hoặc ngoài phân bổ / ngoài testLimit */
  controlOrUnassigned: number
  /** Tổng tin còn chờ gửi (mọi đợt), chỉ khi planned */
  remainingMessages: number
  /** yyyy-MM-dd — ngày dữ liệu tệp lọc theo thuộc tính đã dựng */
  segmentSnapshotDay: string | null
  latestSnapshotDay: string | null
  /** Số thuê bao thoả điều kiện tệp trên ngày dữ liệu mới nhất (khi mới hơn ngày đã dựng) */
  latestDayCount: number | null
}
