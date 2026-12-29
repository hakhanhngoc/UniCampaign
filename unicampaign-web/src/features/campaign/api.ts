/*
 * Chiến dịch / nhóm / phê duyệt / dashboard / tệp KH / cài đặt gửi tin — đọc từ BE thật (đợt 2).
 * Chưa có engine gửi tin: tỉ lệ gửi/mở, báo cáo, dashboard gửi tin = 0.
 */
import * as React from 'react'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { cleanParams, download, request, requestPage } from '@/api/client'
import type {
  CampaignActionStat,
  DashboardEffectiveness,
  ContactBlock,
  ContactBlockImportResult,
  ContactBlockType,
  ContactPolicy,
  ContactPolicyInput,
  AudienceAvailability,
  AudienceColumn,
  AudienceRequest,
  AudienceVerifyResult,
  Bccs3Source,
  Bccs3SourceInput,
  Channel,
  AddCampaignsResult,
  AvailableSender,
  CampaignDetail,
  CampaignGroup,
  CampaignGroupInput,
  CampaignSchedule,
  ChainPackage,
  ChainPreview,
  ChainSource,
  GroupDeleteResult,
  GroupOption,
  GroupTree,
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
  WhatsAppTemplates,
  WhatsAppTestSendInput,
  WhatsAppTestSendResult,
  GoalCategory,
  GoalCategoryAvailable,
  GoalCategoryInput,
  TestWhitelistAvailable,
  TestWhitelistEntry,
  TestWhitelistInput,
  TimePoint,
  UMoneyGateway,
  UMoneyGatewayInput,
  UMoneyTestCreditInput,
  UMoneyTestCreditResult,
  NotConvertedSummary,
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
export function useDashboardEffectiveness(range: DateRange) {
  return useQuery({
    queryKey: ['dashboard', 'effectiveness', useWs(), range.from, range.to],
    queryFn: () => request<DashboardEffectiveness>({ url: '/dashboard/effectiveness', params: { ...range } }),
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
  /** Một hoặc nhiều trạng thái, phân tách bằng dấu phẩy (BE nhận danh sách) */
  status?: string
  groupId?: number | ''
  /** Chỉ chiến dịch chưa thuộc nhóm */
  ungrouped?: boolean
  mode?: string
  /** createdAt (mặc định) | startAt | endAt */
  sort?: string
  dir?: 'asc' | 'desc'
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
/** Báo cáo chiến dịch trong khoảng ngày (như dashboard: tính cả hai đầu, tối đa 365 ngày); timeseries mỗi ngày một điểm.
 *  {@code channel}: chỉ tính tin của kênh này (bỏ trống = mọi kênh). */
export function useCampaignReport(id: number | null, range: DateRange, channel?: Channel) {
  return useQuery({
    queryKey: ['campaign', id, 'report', range.from, range.to, channel ?? null],
    queryFn: () => request<CampaignReport>({ url: `/campaigns/${id}/report`, params: cleanParams({ ...range, channel }) }),
    enabled: id != null && Number.isFinite(id),
  })
}

// ───── Hiệu quả theo hành động (REPORT_VIEW): ['campaign', id, 'action-stats'] ─────
export function useCampaignActionStats(id: number | null, enabled = true) {
  return useQuery({
    queryKey: ['campaign', id, 'action-stats'],
    queryFn: () => request<CampaignActionStat[]>({ url: `/campaigns/${id}/action-stats` }),
    enabled: enabled && id != null && Number.isFinite(id),
  })
}

// ───── Khách chưa đạt mục tiêu (mục tiêu tự động OCS): ['campaign', id, 'not-converted'] ─────
export function useNotConvertedSummary(id: number, enabled: boolean) {
  return useQuery({
    queryKey: ['campaign', id, 'not-converted'],
    queryFn: () => request<NotConvertedSummary>({ url: `/campaigns/${id}/not-converted` }),
    enabled,
  })
}
/** Tạo tệp khách hàng "Từ kết quả chiến dịch" chứa khách chưa đạt (danh sách chốt lúc tạo). */
export function useCreateNotConvertedSegment(id: number) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { name: string; description?: string }) =>
      request<Segment>({ url: `/campaigns/${id}/not-converted/segment`, method: 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['segments'] }),
  })
}
/** File Excel khách chưa đạt (số thuê bao đầy đủ; BE ghi nhật ký EXPORT). */
export function exportNotConverted(id: number, code: string) {
  return download(`/campaigns/${id}/not-converted/export`, {}, `chua-dat-muc-tieu-${code}.xlsx`)
}

// ───── Nhóm chiến dịch (contract §25): ['campaign-groups', ws, …] danh sách / lựa chọn; ['campaign-group', id, …] chi tiết ─────
export interface GroupQuery extends PageQuery {
  /** createdAt (mặc định) | name */
  sort?: string
  dir?: 'asc' | 'desc'
}
export function useCampaignGroups(q: GroupQuery, enabled = true) {
  return useQuery({
    queryKey: ['campaign-groups', useWs(), q],
    queryFn: () => requestPage<CampaignGroup>({ url: '/campaign-groups', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    enabled,
  })
}
/** Nhóm để chọn (bộ lọc danh sách, trường Nhóm ở wizard), mới tạo trước. */
export function useGroupOptions(query = '', enabled = true) {
  return useQuery({
    queryKey: ['campaign-groups', useWs(), 'options', query],
    queryFn: () => request<GroupOption[]>({ url: '/campaign-groups/options', params: cleanParams({ query, limit: 200 }) }),
    placeholderData: keepPreviousData,
    enabled,
  })
}
export function useCampaignGroup(id: number | null) {
  return useQuery({
    queryKey: ['campaign-group', id],
    queryFn: () => request<CampaignGroup>({ url: `/campaign-groups/${id}` }),
    enabled: id != null && Number.isFinite(id),
  })
}
export function useGroupTree(id: number | null, q: { page: number; size: number; query?: string }) {
  return useQuery({
    queryKey: ['campaign-group', id, 'tree', q],
    queryFn: () => request<GroupTree>({ url: `/campaign-groups/${id}/tree`, params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    enabled: id != null && Number.isFinite(id),
  })
}
/** Chiến dịch có sẵn thêm được vào nhóm: độc lập, chưa thuộc nhóm nào, mọi trạng thái. */
export function useGroupCandidates(id: number | null, q: PageQuery & { status?: string }, enabled = true) {
  return useQuery({
    queryKey: ['campaign-group', id, 'candidates', q],
    queryFn: () => requestPage<CampaignSummary>({ url: `/campaign-groups/${id}/candidates`, params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    enabled: enabled && id != null,
  })
}
function useInvalidateGroups() {
  const qc = useQueryClient()
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: ['campaign-groups'] }),
      qc.invalidateQueries({ queryKey: ['campaign-group'] }),
      qc.invalidateQueries({ queryKey: ['campaigns'] }),
      qc.invalidateQueries({ queryKey: ['campaign'] }),
    ])
}
export function useSaveCampaignGroup() {
  const inv = useInvalidateGroups()
  return useMutation({
    mutationFn: ({ id, ...body }: CampaignGroupInput & { id?: number }) =>
      request<CampaignGroup>({ url: id ? `/campaign-groups/${id}` : '/campaign-groups', method: id ? 'PUT' : 'POST', data: body }),
    onSuccess: inv,
  })
}
export function useDeleteCampaignGroup() {
  const inv = useInvalidateGroups()
  return useMutation({
    mutationFn: (id: number) => request<GroupDeleteResult>({ url: `/campaign-groups/${id}`, method: 'DELETE' }),
    onSettled: inv,
  })
}
export function useAddCampaignsToGroup() {
  const inv = useInvalidateGroups()
  return useMutation({
    mutationFn: ({ groupId, campaignIds }: { groupId: number; campaignIds: number[] }) =>
      request<AddCampaignsResult>({ url: `/campaign-groups/${groupId}/campaigns`, method: 'POST', data: { campaignIds } }),
    onSettled: inv,
  })
}
export function useRemoveCampaignFromGroup() {
  const inv = useInvalidateGroups()
  return useMutation({
    mutationFn: ({ groupId, campaignId }: { groupId: number; campaignId: number }) =>
      request<CampaignSummary>({ url: `/campaign-groups/${groupId}/campaigns/${campaignId}`, method: 'DELETE' }),
    onSettled: inv,
  })
}

// ───── Chuỗi chiến dịch kế thừa ─────
/** Nguồn chọn được ở bước 2 (cùng nhóm, IN-01..IN-04); `excludeId` = chiến dịch đang sửa (bỏ nó và mọi chiến dịch phía sau). */
export function useChainSources(groupId: number | null, excludeId: number | null, enabled = true) {
  return useQuery({
    queryKey: ['campaign-group', groupId, 'chain-sources', excludeId],
    queryFn: () => request<ChainSource[]>({ url: '/campaigns/chain-sources', params: cleanParams({ groupId, excludeId }) }),
    enabled: enabled && groupId != null,
  })
}
/** Xem trước lịch tương đối ở bước 4 (không lưu): 4 kỳ sắp tới, lỗi đầu tiên, lưới Ngày cố định trong kỳ. */
export function useChainPreview(parentCampaignId: number | null, schedule: CampaignSchedule | null, enabled = true) {
  return useQuery({
    queryKey: ['chain-preview', useWs(), parentCampaignId, schedule],
    queryFn: () =>
      request<ChainPreview>({ url: '/campaigns/chain-schedule/preview', method: 'POST', data: { parentCampaignId, schedule } }),
    placeholderData: keepPreviousData,
    enabled: enabled && parentCampaignId != null,
  })
}
export function useChainPackage(rootId: number | null) {
  return useQuery({
    queryKey: ['approvals', 'chain', rootId],
    queryFn: () => request<ChainPackage>({ url: `/campaign-approvals/chains/${rootId}` }),
    enabled: rootId != null,
  })
}

function useInvalidateCampaigns() {
  const qc = useQueryClient()
  return () => {
    qc.invalidateQueries({ queryKey: ['campaigns'] })
    qc.invalidateQueries({ queryKey: ['campaign'] })
    qc.invalidateQueries({ queryKey: ['approvals'] })
    qc.invalidateQueries({ queryKey: ['dashboard'] })
    qc.invalidateQueries({ queryKey: ['campaign-groups'] })
    qc.invalidateQueries({ queryKey: ['campaign-group'] })
  }
}

/**
 * Lưu chiến dịch. `confirmAffected` = "Vẫn lưu" ở P-09: BE gắn nhãn Cần sửa cho chiến dịch phía sau thay vì trả 409
 * CHAIN_AFFECTED.
 */
export function useSaveCampaign() {
  const inv = useInvalidateCampaigns()
  return useMutation({
    mutationFn: ({ id, submit, confirmAffected, ...body }: CampaignInput & { id?: number; submit?: boolean; confirmAffected?: boolean }) =>
      request<CampaignDetail>({
        url: id ? `/campaigns/${id}` : '/campaigns',
        method: id ? 'PUT' : 'POST',
        data: body,
        params: cleanParams({ submit: submit || undefined, confirmAffected: confirmAffected || undefined }),
      }),
    onSuccess: inv,
  })
}

/** `rerun` = Chạy lại cho thuê bao gửi lỗi (BR-08.8): trả chiến dịch Nháp mới. */
export type CampaignCommand = 'submit' | 'pause' | 'resume' | 'cancel' | 'duplicate' | 'rerun'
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
/** Duyệt / từ chối cả gói chuỗi; `packageId` = gói đang xem (gói đổi → 409 CHAIN_CHANGED). */
export function useReviewChain() {
  const inv = useInvalidateCampaigns()
  return useMutation({
    mutationFn: ({ rootId, decision, packageId, reason }: { rootId: number; decision: 'approve' | 'reject'; packageId: string | null; reason?: string }) =>
      request<CampaignDetail>({ url: `/campaign-approvals/chains/${rootId}/${decision}`, method: 'POST', data: { packageId, reason } }),
    onSettled: inv,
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
// ───── Tệp AUDIENCE — nguồn BCCS3 Audience API: ['audience', ws, …] ─────
/** Nguồn BCCS3 dùng được không (SUPER_ADMIN đã cấu hình và đang bật). */
export function useAudienceAvailability(enabled = true) {
  return useQuery({
    queryKey: ['audience', useWs(), 'availability'],
    queryFn: () => request<AudienceAvailability>({ url: '/segments/audience/bccs3/availability' }),
    enabled,
  })
}
export function useAudienceTables(enabled: boolean) {
  return useQuery({
    queryKey: ['audience', useWs(), 'tables'],
    queryFn: () => request<string[]>({ url: '/segments/audience/bccs3/tables', timeout: 150_000 }),
    enabled,
    staleTime: 5 * 60_000,
    retry: false,
  })
}
export function useAudienceColumns(table: string | null) {
  return useQuery({
    queryKey: ['audience', useWs(), 'columns', table],
    queryFn: () => request<AudienceColumn[]>({ url: `/segments/audience/bccs3/tables/${encodeURIComponent(table ?? '')}/columns`, timeout: 150_000 }),
    enabled: !!table,
    staleTime: 5 * 60_000,
    retry: false,
  })
}
/** Hỏi BCCS3 điều kiện có hợp lệ không — BCCS3 không trả số lượng thuê bao. */
export function useVerifyAudience() {
  return useMutation({
    mutationFn: (body: AudienceRequest) =>
      request<AudienceVerifyResult>({ url: '/segments/audience/bccs3/verify', method: 'POST', data: body, timeout: 150_000 }),
  })
}
/** Tạo tệp AUDIENCE: BE verify với BCCS3 rồi lưu BUILDING, danh sách nạp nền. */
export function useCreateAudienceSegment() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { name: string; description?: string; request: AudienceRequest }) =>
      request<Segment>({ url: '/segments/audience', method: 'POST', data: body, timeout: 150_000 }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['segments'] }),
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
// ───── WhatsApp qua ADA (V31) ─────
/** Template của brand WhatsApp trên ADA (mọi trạng thái) — SUPER_ADMIN, màn cấu hình gửi tin. Gọi ra ADA: chỉ khi `enabled`. */
export function useSenderWhatsappTemplates(id: number | null, enabled: boolean) {
  return useQuery({
    queryKey: ['settings', 'senders', id, 'whatsapp-templates'],
    queryFn: () => request<WhatsAppTemplates>({ url: `/settings/sender-numbers/${id}/whatsapp-templates`, timeout: 60_000 }),
    enabled: enabled && id != null,
    staleTime: 60_000,
    retry: false,
  })
}
/** Gửi MỘT TIN WhatsApp thật (template hoặc văn bản) qua kết nối ADA đã lưu của brand. BE chờ ADA tối đa 15 s mỗi lần gọi — FE chờ 60 s. */
export function useWhatsappTestSend() {
  return useMutation({
    mutationFn: ({ id, data }: { id: number; data: WhatsAppTestSendInput }) =>
      request<WhatsAppTestSendResult>({ url: `/settings/sender-numbers/${id}/whatsapp-test-send`, method: 'POST', data, timeout: 60_000 }),
  })
}
/** Template đã được Meta duyệt của brand `sender` mà workspace dùng được — wizard chiến dịch. */
export function useAvailableWhatsappTemplates(sender: string | null | undefined) {
  return useQuery({
    queryKey: ['senders', 'available', useWs(), 'whatsapp-templates', sender ?? null],
    queryFn: () => request<WhatsAppTemplates>({ url: '/settings/sender-numbers/available/whatsapp-templates', params: { sender }, timeout: 60_000 }),
    enabled: !!sender,
    staleTime: 5 * 60_000,
    retry: false,
  })
}
// ───── Chống làm phiền (SUPER_ADMIN, V36): ngưỡng chung + danh sách không gửi ─────
export function useContactPolicy() {
  return useQuery({ queryKey: ['settings', 'contact-policy'], queryFn: () => request<ContactPolicy>({ url: '/settings/contact-policy' }) })
}
/** Ngưỡng ngoài 1–1000, mã / đầu số sai → 400 VALIDATION_ERROR theo field. */
export function useSaveContactPolicy() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: ContactPolicyInput) => request<ContactPolicy>({ url: '/settings/contact-policy', method: 'PUT', data: body }),
    onSuccess: (data) => qc.setQueryData(['settings', 'contact-policy'], data),
  })
}
export function useContactBlocks(q: { page: number; size: number; query?: string; type?: ContactBlockType }) {
  return useQuery({
    queryKey: ['settings', 'contact-blocks', q],
    queryFn: () => requestPage<ContactBlock>({ url: '/settings/contact-blocks', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
  })
}
export function useContactBlockCounts() {
  return useQuery({
    queryKey: ['settings', 'contact-blocks', 'counts'],
    queryFn: () => request<Record<ContactBlockType, number>>({ url: '/settings/contact-blocks/counts' }),
  })
}
/** Đã có cùng loại → 409 CONTACT_BLOCK_DUPLICATE; số sai → 400 field `isdn`. */
export function useAddContactBlock() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { isdn: string; type: ContactBlockType; note?: string | null }) =>
      request<ContactBlock>({ url: '/settings/contact-blocks', method: 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'contact-blocks'] }),
  })
}
export function useImportContactBlocks() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ type, note, file }: { type: ContactBlockType; note?: string; file: File }) => {
      const form = new FormData()
      form.append('type', type)
      if (note) form.append('note', note)
      form.append('file', file)
      return request<ContactBlockImportResult>({ url: '/settings/contact-blocks/import', method: 'POST', data: form, timeout: 120_000 })
    },
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'contact-blocks'] }),
  })
}
export function useDeleteContactBlock() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<ContactBlock>({ url: `/settings/contact-blocks/${id}`, method: 'DELETE' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['settings', 'contact-blocks'] }),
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
/** Cộng thử tiền THẬT vào ví U-Money của một số trong whitelist bắn thử (creditAccount, trừ ví merchant). */
export function useUMoneyTestCredit() {
  return useMutation({
    mutationFn: (body: UMoneyTestCreditInput) =>
      request<UMoneyTestCreditResult>({ url: '/settings/umoney-gateway/test-credit', method: 'POST', data: body, timeout: 300_000 }),
  })
}

// ───── Kết nối BCCS3 Audience API (Super Admin): ['settings','bccs3'] ─────
export function useBccs3Source() {
  return useQuery({ queryKey: ['settings', 'bccs3'], queryFn: () => request<Bccs3Source>({ url: '/settings/bccs3-source' }) })
}
export function useSaveBccs3Source() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: Bccs3SourceInput) => request<Bccs3Source>({ url: '/settings/bccs3-source', method: 'PUT', data: body }),
    onSuccess: (data) => {
      qc.setQueryData(['settings', 'bccs3'], data)
      return qc.invalidateQueries({ queryKey: ['audience'] })
    },
  })
}
/** Đọc danh sách bảng (GET catalog/tables) theo cấu hình đã lưu. */
export function useTestBccs3Connection() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request<ConnectionTestResult>({ url: '/settings/bccs3-source/test-connection', method: 'POST', timeout: 150_000 }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['settings', 'bccs3'] }),
  })
}
