/*
 * Chiến dịch / nhóm / phê duyệt / dashboard / tệp KH / cài đặt gửi tin — đọc từ BE thật (đợt 2).
 * Chưa có engine gửi tin: tỉ lệ gửi/mở, báo cáo, dashboard gửi tin = 0.
 */
import * as React from 'react'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { cleanParams, download, request, requestPage } from '@/api/client'
import type {
  AvailableSender,
  CampaignDetail,
  CampaignGroup,
  CampaignInput,
  CampaignRef,
  CampaignReport,
  CampaignSummary,
  ChannelStat,
  ChargingGateway,
  ChargingGatewayInput,
  ChargingTestChargeResult,
  ConnectionTestResult,
  DashboardSummary,
  NotificationSettings,
  PageQuery,
  Segment,
  SegmentAttribute,
  SegmentCondition,
  SegmentEstimate,
  SegmentMember,
  SenderChannel,
  SenderNumber,
  SenderNumberInput,
  SenderTestSendResult,
  GoalCategory,
  GoalCategoryAvailable,
  GoalCategoryInput,
  TestWhitelistAvailable,
  TestWhitelistEntry,
  TestWhitelistInput,
  TimePoint,
  UMoneyGateway,
  UMoneyGatewayInput,
} from '@/api/types'
import { useUiStore } from '@/stores/ui'

const useWs = () => useUiStore((s) => s.workspaceId)

// ───── Dashboard ─────
/** Khoảng ngày `yyyy-MM-dd`, tính cả hai đầu (BE hiểu theo giờ Lào, tối đa 365 ngày). */
export interface DateRange {
  from: string
  to: string
}
/** Không truyền range ⇒ BE lấy 7 ngày gần nhất (tham số mặc định periodDays=7). */
export function useDashboardSummary(range?: DateRange) {
  return useQuery({
    queryKey: ['dashboard', 'summary', useWs(), range?.from ?? null, range?.to ?? null],
    queryFn: () => request<DashboardSummary>({ url: '/dashboard/summary', params: range ? { ...range } : {} }),
  })
}
export function useDashboardTrend(range: DateRange) {
  return useQuery({
    queryKey: ['dashboard', 'trend', useWs(), range.from, range.to],
    queryFn: () => request<TimePoint[]>({ url: '/dashboard/trend', params: { ...range } }),
  })
}
export function useDashboardChannels(range: DateRange) {
  return useQuery({
    queryKey: ['dashboard', 'channels', useWs(), range.from, range.to],
    queryFn: () => request<ChannelStat[]>({ url: '/dashboard/channels', params: { ...range } }),
  })
}
/**
 * Xuất Excel dashboard (SRS BR-04.6): workspace hiện tại + khoảng ngày đang lọc, 5 sheet, tiêu đề theo ngôn ngữ đang chọn.
 * Quyền REPORT_VIEW; BE ghi nhật ký EXPORT / DASHBOARD.
 */
export function exportDashboard(range: DateRange, workspaceCode: string) {
  const code = workspaceCode.replace(/[^A-Za-z0-9_-]/g, '_')
  return download('/dashboard/export', { ...range }, `dashboard-${code}-${range.from}_${range.to}.xlsx`)
}

// ───── Chiến dịch ─────
export interface CampaignQuery extends PageQuery {
  status?: string
  groupId?: number | ''
  mode?: string
}
export function useCampaigns(q: CampaignQuery) {
  return useQuery({
    queryKey: ['campaigns', useWs(), q],
    queryFn: () => requestPage<CampaignSummary>({ url: '/campaigns', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
  })
}
export function useCampaign(id: number | null) {
  return useQuery({
    queryKey: ['campaign', id],
    queryFn: () => request<CampaignDetail>({ url: `/campaigns/${id}` }),
    enabled: id != null && Number.isFinite(id),
  })
}
/**
 * Ứng viên "Chiến dịch loại trừ" (SRS UC-06 trường 8, BR-06.11): chiến dịch Đang chạy của mọi workspace, tìm theo tên / mã,
 * bỏ chiến dịch đang sửa, tối đa 20.
 */
export function useExclusionCandidates(query: string, excludeId: number | null, enabled = true) {
  const ws = useWs()
  return useQuery({
    queryKey: ['campaigns', ws, 'exclusion-candidates', query, excludeId],
    queryFn: () => request<CampaignRef[]>({ url: '/campaigns/exclusion-candidates', params: cleanParams({ query, excludeId }) }),
    placeholderData: keepPreviousData,
    enabled,
  })
}
/** Báo cáo chiến dịch trong khoảng ngày (như dashboard: tính cả hai đầu, tối đa 365 ngày); timeseries mỗi ngày một điểm. */
export function useCampaignReport(id: number | null, range: DateRange) {
  return useQuery({
    queryKey: ['campaign', id, 'report', range.from, range.to],
    queryFn: () => request<CampaignReport>({ url: `/campaigns/${id}/report`, params: { ...range } }),
    enabled: id != null && Number.isFinite(id),
  })
}
export function useCampaignGroups() {
  return useQuery({ queryKey: ['campaign-groups', useWs()], queryFn: () => request<CampaignGroup[]>({ url: '/campaign-groups' }) })
}
export function useCreateCampaignGroup() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (name: string) => request<CampaignGroup>({ url: '/campaign-groups', method: 'POST', data: { name } }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['campaign-groups'] }),
  })
}

function useInvalidateCampaigns() {
  const qc = useQueryClient()
  return () => {
    qc.invalidateQueries({ queryKey: ['campaigns'] })
    qc.invalidateQueries({ queryKey: ['campaign'] })
    qc.invalidateQueries({ queryKey: ['approvals'] })
    qc.invalidateQueries({ queryKey: ['dashboard'] })
  }
}

export function useSaveCampaign() {
  const inv = useInvalidateCampaigns()
  return useMutation({
    mutationFn: ({ id, submit, ...body }: CampaignInput & { id?: number; submit?: boolean }) =>
      request<CampaignDetail>({
        url: id ? `/campaigns/${id}` : '/campaigns',
        method: id ? 'PUT' : 'POST',
        data: body,
        params: submit ? { submit: true } : undefined,
      }),
    onSuccess: inv,
  })
}

export type CampaignCommand = 'submit' | 'pause' | 'resume' | 'cancel' | 'duplicate'
export function useCampaignCommand() {
  const inv = useInvalidateCampaigns()
  return useMutation({
    mutationFn: ({ id, cmd }: { id: number; cmd: CampaignCommand }) =>
      request<CampaignDetail>({ url: `/campaigns/${id}/${cmd}`, method: 'POST' }),
    // Cả khi lỗi: Tiếp tục chiến dịch đã hết lịch trả 409 nhưng BE đã chuyển nó sang Hoàn thành (SRS 2.4.2)
    onSettled: inv,
  })
}
export function useDeleteCampaign() {
  const inv = useInvalidateCampaigns()
  return useMutation({
    mutationFn: (id: number) => request<null>({ url: `/campaigns/${id}`, method: 'DELETE' }),
    onSettled: inv,
  })
}
/**
 * Bắn tin thử với nội dung đang soạn (actionGroups) — gửi được cả chiến dịch chưa lưu. SMS gửi thật qua gateway SOAP của
 * đầu số, mỗi tin một lần gọi gateway (tối đa 15 s) nên chờ lâu hơn mặc định.
 */
export function useTestSend() {
  return useMutation({
    mutationFn: ({ id, isdns, actionGroups }: { id?: number; isdns: string[]; actionGroups?: CampaignInput['actionGroups'] }) =>
      request<{ isdn: string; channel: string; status: 'SENT' | 'FAILED'; detail: string }[]>({
        url: '/campaigns/test-send',
        method: 'POST',
        data: { campaignId: id, isdns, actionGroups },
        timeout: 180_000,
      }),
  })
}

// ───── Phê duyệt ─────
export function useApprovals(q: PageQuery & { mode?: string }, enabled = true) {
  return useQuery({
    queryKey: ['approvals', useWs(), q],
    queryFn: () => requestPage<CampaignSummary>({ url: '/campaign-approvals', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    enabled,
  })
}
export function useReviewCampaign() {
  const inv = useInvalidateCampaigns()
  return useMutation({
    mutationFn: ({ id, decision, reason }: { id: number; decision: 'approve' | 'reject'; reason?: string }) =>
      request<CampaignDetail>({ url: `/campaign-approvals/${id}/${decision}`, method: 'POST', data: { reason } }),
    // Cả khi lỗi: duyệt chiến dịch quá hạn trả 409 nhưng BE đã chuyển nó sang Đã huỷ
    onSettled: inv,
  })
}

// ───── Tệp khách hàng ─────
export interface SegmentQuery extends PageQuery {
  type?: string
  status?: string
}
export function useSegments(q: SegmentQuery) {
  return useQuery({
    queryKey: ['segments', useWs(), q],
    queryFn: () => requestPage<Segment>({ url: '/segments', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    // Tệp đang dựng (tạo mới / tạo lại) tự chuyển READY / FAILED ở nền — hỏi lại tới khi xong
    refetchInterval: (query) => (query.state.data?.items.some((s) => s.status === 'BUILDING') ? 3000 : false),
  })
}
export function useSegment(id: number | null) {
  return useQuery({
    queryKey: ['segment', id],
    queryFn: () => request<Segment>({ url: `/segments/${id}` }),
    enabled: id != null && Number.isFinite(id),
    refetchInterval: (query) => (query.state.data?.status === 'BUILDING' ? 3000 : false),
  })
}
export function useSegmentMembers(id: number | null, page: number) {
  return useQuery({
    queryKey: ['segment', id, 'members', page],
    queryFn: () => requestPage<SegmentMember>({ url: `/segments/${id}/members`, params: { page, size: 10 } }),
    enabled: id != null,
    placeholderData: keepPreviousData,
  })
}
/** Nguồn của tệp Từ thuộc tính: ngày ảnh chụp thuê bao mới nhất + số thuê bao (day null = chưa có dữ liệu). */
export function useSubscriberSnapshot(enabled = true) {
  return useQuery({
    queryKey: ['segment-attributes', 'snapshot', useWs()],
    queryFn: () => request<{ day: string | null; rowCount: number | null }>({ url: '/segments/subscriber-snapshot' }),
    enabled,
    staleTime: 5 * 60_000,
  })
}
/** Danh sách chọn của thuộc tính lấy từ ngày dữ liệu thuê bao mới nhất → làm mới sau 5 phút (và khi tải dữ liệu mới). */
const ATTRIBUTES_STALE = 5 * 60_000
export function useSegmentAttributes() {
  return useQuery({ queryKey: ['segment-attributes'], queryFn: () => request<SegmentAttribute[]>({ url: '/segment-attributes' }), staleTime: ATTRIBUTES_STALE })
}
/** Thuộc tính cho điều kiện hành trình (điều kiện gửi / điều kiện đạt): như tệp QUERY + thuộc tính sự kiện. */
export function useJourneyAttributes() {
  return useQuery({
    queryKey: ['segment-attributes', 'JOURNEY'],
    queryFn: () => request<SegmentAttribute[]>({ url: '/segment-attributes', params: { scope: 'JOURNEY' } }),
    staleTime: ATTRIBUTES_STALE,
  })
}
/** SQL của điều kiện hành trình (mốc bắt đầu hành trình hiện là :journey_start) — hàm thuần nên cache mãi. */
export function useJourneySqlPreview(conditions: SegmentCondition[], enabled: boolean) {
  return useQuery({
    queryKey: ['journey-sql', useWs(), conditions],
    queryFn: () => request<{ sql: string }>({ url: '/campaigns/conditions/sql-preview', method: 'POST', data: { conditions } }),
    enabled,
    staleTime: Infinity,
    placeholderData: keepPreviousData,
  })
}
export function useEstimateSegment() {
  return useMutation({
    mutationFn: (conditions: SegmentCondition[]) =>
      request<SegmentEstimate>({ url: '/segments/estimate', method: 'POST', data: { conditions } }),
  })
}
/** Câu SQL BE sinh từ điều kiện (cùng bộ dựng WHERE sẽ chạy, giá trị điền sẵn) — chỉ để xem. Hàm thuần nên cache mãi. */
export function useSegmentSqlPreview(conditions: SegmentCondition[], enabled: boolean) {
  return useQuery({
    queryKey: ['segment-sql', useWs(), conditions],
    queryFn: () => request<{ sql: string }>({ url: '/segments/sql-preview', method: 'POST', data: { conditions } }),
    enabled,
    staleTime: Infinity,
    placeholderData: keepPreviousData,
  })
}
export function useCreateSegment() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { name: string; description?: string; type: 'QUERY'; conditions: SegmentCondition[] }) =>
      request<Segment>({ url: '/segments', method: 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['segments'] }),
  })
}
/** Phép trừ tệp A − B (SRS UC-11, BR-11.4): tệp mới = thuê bao của A không thuộc tệp B nào, dựng nền như tệp QUERY. */
export function useCreateSubtractSegment() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { name: string; description?: string; baseSegmentId: number; excludeSegmentIds: number[] }) =>
      request<Segment>({ url: '/segments/subtract', method: 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['segments'] }),
  })
}
export function useEstimateSubtract() {
  return useMutation({
    mutationFn: (body: { baseSegmentId: number; excludeSegmentIds: number[] }) =>
      request<{ estimatedCount: number }>({ url: '/segments/subtract/estimate', method: 'POST', data: body }),
  })
}
/** Tệp FILE: tải file thật (multipart) — BE đọc .xlsx/.xls/.csv, chuẩn hoá số, bỏ trùng. */
export function useImportSegment() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ name, description, file }: { name: string; description?: string; file: File }) => {
      const form = new FormData()
      form.append('name', name)
      if (description) form.append('description', description)
      form.append('file', file)
      return request<Segment>({ url: '/segments/import', method: 'POST', data: form, timeout: 120_000 })
    },
    onSuccess: () => qc.invalidateQueries({ queryKey: ['segments'] }),
  })
}
/** "Tải file mẫu" import tệp KH (QA DEV-013) — .xlsx tiêu đề ISDN + 2 số mẫu, import nguyên file → 2 thuê bao. */
export function downloadSegmentTemplate() {
  return download('/segments/import-template', {}, 'segment-template.xlsx')
}
/** Lưu trữ / khôi phục / tạo lại (SRS UC-10, UC-12). Tạo lại: conditions vắng = dựng lại với điều kiện đã lưu. */
export function useSegmentTransition() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, op, conditions }: { id: number; op: 'archive' | 'unarchive' | 'rebuild'; conditions?: SegmentCondition[] }) =>
      request<Segment>({ url: `/segments/${id}/${op}`, method: 'POST', data: conditions ? { conditions } : undefined }),
    onSuccess: (s) => {
      qc.setQueryData(['segment', s.id], s)
      return qc.invalidateQueries({ queryKey: ['segments'] })
    },
  })
}
export function useDeleteSegments() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (ids: number[]) => request<{ deleted: number; failed: { id: number; reason: string }[] }>({ url: '/segments/bulk-delete', method: 'POST', data: { ids } }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['segments'] }),
  })
}

// ───── Cài đặt gửi tin: đầu số ─────
// ['settings','senders'] = danh sách + chi tiết (Super Admin); ['senders','available', ws, channel] = wizard
const invalidateSenders = (qc: ReturnType<typeof useQueryClient>) =>
  Promise.all([qc.invalidateQueries({ queryKey: ['settings', 'senders'] }), qc.invalidateQueries({ queryKey: ['senders', 'available'] })])

export function useSenderNumbers() {
  return useQuery({ queryKey: ['settings', 'senders'], queryFn: () => request<SenderNumber[]>({ url: '/settings/sender-numbers' }) })
}
export function useSenderNumber(id: number | null | undefined) {
  return useQuery({
    queryKey: ['settings', 'senders', id],
    queryFn: () => request<SenderNumber>({ url: `/settings/sender-numbers/${id}` }),
    enabled: id != null,
  })
}
/** Trùng mã → 409 SENDER_CODE_DUPLICATE; dữ liệu sai → 400 VALIDATION_ERROR kèm errors[{field}] (vd `gateway.host`). */
export function useSaveSender() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id?: number; body: SenderNumberInput }) =>
      request<SenderNumber>({ url: id ? `/settings/sender-numbers/${id}` : '/settings/sender-numbers', method: id ? 'PUT' : 'POST', data: body }),
    onSuccess: () => invalidateSenders(qc),
  })
}
export function useToggleSender() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, enabled }: { id: number; enabled: boolean }) =>
      request<SenderNumber>({ url: `/settings/sender-numbers/${id}/enabled`, method: 'PATCH', data: { enabled } }),
    onSuccess: () => invalidateSenders(qc),
  })
}
/** Còn chiến dịch chưa kết thúc dùng đầu số → 409 SENDER_IN_USE (message nêu mã chiến dịch). */
export function useDeleteSender() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<SenderNumber>({ url: `/settings/sender-numbers/${id}`, method: 'DELETE' }),
    onSuccess: () => invalidateSenders(qc),
  })
}
/** Kiểm tra cấu hình kết nối ĐÃ LƯU (chưa cấu hình gateway → 400); BE lưu kết quả vào gateway.lastTest. */
export function useTestSenderConnection() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<ConnectionTestResult>({ url: `/settings/sender-numbers/${id}/test-connection`, method: 'POST' }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['settings', 'senders'] }),
  })
}
/**
 * Gửi MỘT TIN THẬT tới một số qua gateway ĐÃ LƯU của đầu số (chỉ SOAP sendMT; kết nối khác → 400 field gateway.protocol).
 * BE chờ gateway tối đa 15 s kết nối + 15 s phản hồi — FE chờ 45 s.
 */
export function useTestSendSender() {
  return useMutation({
    mutationFn: ({ id, isdn, content }: { id: number; isdn: string; content: string }) =>
      request<SenderTestSendResult>({ url: `/settings/sender-numbers/${id}/test-send`, method: 'POST', data: { isdn, content }, timeout: 45_000 }),
  })
}
// ───── Whitelist bắn thử (SUPER_ADMIN quản lý; wizard đọc số đang bật) ─────
const WHITELIST_KEY = ['settings', 'test-whitelist'] as const
export function useTestWhitelist() {
  return useQuery({ queryKey: WHITELIST_KEY, queryFn: () => request<TestWhitelistEntry[]>({ url: '/settings/test-whitelist' }) })
}
/** Trùng số → 409 TEST_WHITELIST_DUPLICATE; số sai định dạng → 400 VALIDATION_ERROR field `isdn`. */
export function useSaveTestWhitelist() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id?: number; body: TestWhitelistInput }) =>
      request<TestWhitelistEntry>({ url: id ? `/settings/test-whitelist/${id}` : '/settings/test-whitelist', method: id ? 'PUT' : 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'test-whitelist'] }),
  })
}
export function useDeleteTestWhitelist() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<TestWhitelistEntry>({ url: `/settings/test-whitelist/${id}`, method: 'DELETE' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'test-whitelist'] }),
  })
}
/** Số đang bật cho ô bắn thử của wizard (cùng quyền CAMPAIGN_CREATE với POST /campaigns/test-send). */
export function useAvailableTestIsdns(enabled = true) {
  return useQuery({
    queryKey: ['settings', 'test-whitelist', 'available', useWs()],
    queryFn: () => request<TestWhitelistAvailable[]>({ url: '/settings/test-whitelist/available' }),
    enabled,
  })
}
// ───── Danh mục Mục tiêu chuẩn (SUPER_ADMIN quản lý; wizard đọc mục đang bật) ─────
const GOAL_CATEGORY_KEY = ['settings', 'goal-categories'] as const
export function useGoalCategories() {
  return useQuery({ queryKey: GOAL_CATEGORY_KEY, queryFn: () => request<GoalCategory[]>({ url: '/settings/goal-categories' }) })
}
/** Trùng mã / tên → 409 GOAL_CATEGORY_DUPLICATE; mã sai dạng / tên trống → 400 VALIDATION_ERROR field `code` / `name`. */
export function useSaveGoalCategory() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id?: number; body: GoalCategoryInput }) =>
      request<GoalCategory>({ url: id ? `/settings/goal-categories/${id}` : '/settings/goal-categories', method: id ? 'PUT' : 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'goal-categories'] }),
  })
}
/** Mục tiêu đang bật cho wizard bước 5 (quyền CAMPAIGN_CREATE hoặc CAMPAIGN_UPDATE). */
export function useAvailableGoalCategories(enabled = true) {
  return useQuery({
    queryKey: ['settings', 'goal-categories', 'available', useWs()],
    queryFn: () => request<GoalCategoryAvailable[]>({ url: '/settings/goal-categories/available' }),
    enabled,
  })
}
/** Đầu số workspace hiện tại được dùng, đang bật, hỗ trợ kênh (bỏ trống = mọi kênh). Cần quyền CAMPAIGN_VIEW. */
export function useAvailableSenders(channel?: SenderChannel) {
  return useQuery({
    queryKey: ['senders', 'available', useWs(), channel ?? null],
    queryFn: () => request<AvailableSender[]>({ url: '/settings/sender-numbers/available', params: cleanParams({ channel }) }),
  })
}
/** Mã đầu số dùng được theo từng kênh; kênh chưa tải xong thì không có key (wizard chỉ kiểm "đã chọn"). */
export type AvailableSenderCodes = Partial<Record<SenderChannel, string[]>>
/**
 * QA F1 theo cấu hình từng đầu số: mã đầu số workspace được dùng cho mỗi kênh (cùng cache với ô chọn đầu số của wizard).
 * Giá trị đã chọn không còn trong danh sách của kênh thì coi như chưa chọn.
 */
export function useAvailableSenderCodes(): AvailableSenderCodes {
  const sms = useAvailableSenders('SMS').data
  const ussd = useAvailableSenders('USSD').data
  const whatsapp = useAvailableSenders('WHATSAPP').data
  return React.useMemo(() => {
    const out: AvailableSenderCodes = {}
    if (sms) out.SMS = sms.map((s) => s.code)
    if (ussd) out.USSD = ussd.map((s) => s.code)
    if (whatsapp) out.WHATSAPP = whatsapp.map((s) => s.code)
    return out
  }, [sms, ussd, whatsapp])
}
export function useNotificationSettings() {
  return useQuery({ queryKey: ['settings', 'notification'], queryFn: () => request<NotificationSettings>({ url: '/settings/notification' }) })
}
export function useSaveNotificationSettings() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: NotificationSettings) => request<NotificationSettings>({ url: '/settings/notification', method: 'PUT', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'notification'] }),
  })
}

// ───── Kết nối CGGW (Super Admin): ['settings','charging'] ─────
export function useChargingGateway() {
  return useQuery({ queryKey: ['settings', 'charging'], queryFn: () => request<ChargingGateway>({ url: '/settings/charging-gateway' }) })
}
export function useSaveChargingGateway() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: ChargingGatewayInput) => request<ChargingGateway>({ url: '/settings/charging-gateway', method: 'PUT', data: body }),
    onSuccess: (data) => qc.setQueryData(['settings', 'charging'], data),
  })
}
/** ProcessAuthen theo cấu hình đã lưu — không đổi số dư. */
export function useTestChargingConnection() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request<ConnectionTestResult>({ url: '/settings/charging-gateway/test-connection', method: 'POST', timeout: 150_000 }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['settings', 'charging'] }),
  })
}
/** processCharging thật cho một số thuê bao — ĐỔI SỐ DƯ THẬT. */
export function useTestCharge() {
  return useMutation({
    mutationFn: (body: { isdn: string; balTypeId: number; amount: number; addDays: number; contents: string }) =>
      request<ChargingTestChargeResult>({ url: '/settings/charging-gateway/test-charge', method: 'POST', data: body, timeout: 150_000 }),
  })
}

// ───── Kết nối ví U-Money (Super Admin): ['settings','umoney'] ─────
export function useUMoneyGateway() {
  return useQuery({ queryKey: ['settings', 'umoney'], queryFn: () => request<UMoneyGateway>({ url: '/settings/umoney-gateway' }) })
}
export function useSaveUMoneyGateway() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: UMoneyGatewayInput) => request<UMoneyGateway>({ url: '/settings/umoney-gateway', method: 'PUT', data: body }),
    onSuccess: (data) => qc.setQueryData(['settings', 'umoney'], data),
  })
}
/** Lấy token OAuth2 theo cấu hình đã lưu — không chuyển tiền. */
export function useTestUMoneyConnection() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request<ConnectionTestResult>({ url: '/settings/umoney-gateway/test-connection', method: 'POST', timeout: 150_000 }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['settings', 'umoney'] }),
  })
}
