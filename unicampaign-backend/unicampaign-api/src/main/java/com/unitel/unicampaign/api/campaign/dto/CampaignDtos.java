package com.unitel.unicampaign.api.campaign.dto;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignCostCalculator.CostEstimate;
import com.unitel.unicampaign.domain.campaign.CampaignDispatcher;
import com.unitel.unicampaign.domain.campaign.CampaignJson;
import com.unitel.unicampaign.domain.campaign.CampaignRef;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.Counts;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.campaign.CampaignCommand;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.EventTemplate;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.ChainInfo;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.Phase;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.Role;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.InheritType;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.GroupStats;
import com.unitel.unicampaign.domain.campaign.DashboardService.ChannelStat;
import com.unitel.unicampaign.domain.campaign.DashboardService.TrendPoint;
import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import com.unitel.unicampaign.domain.settings.GoalCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * DTO chiến dịch — shape = FE CampaignSummary / CampaignDetail / CampaignInput / CampaignReport / CampaignGroup.
 * sentRate/openRate/conversionRate của danh sách = 0 và uplift = null (chưa tính); tab Báo cáo có số gửi thật (CampaignReportDto).
 */
public final class CampaignDtos {

    private CampaignDtos() {
    }

    /**
     * Thông tin chuỗi kế thừa của một chiến dịch (null với chiến dịch độc lập) — FE dựng menu, nhãn, khoá theo đây
     * (đặc tả mục 4.5, 11.4). {@code phase}: EDITABLE | PENDING | ACTIVE | FINISHED; {@code control}: điều khiển chuỗi ở gốc.
     */
    public record ChainInfoDto(Role role, Long rootId, Long parentId, InheritType inheritType, Phase phase, int childCount,
                               int chainSize, ChainControl control, String approvalPackageId, boolean needsReview,
                               List<String> needsReviewReasons, boolean packageUpdated) {
        public static ChainInfoDto from(ChainInfo i) {
            return i == null ? null : new ChainInfoDto(i.role(), i.rootId(), i.parentId(), i.inheritType(), i.phase(),
                    i.childCount(), i.chainSize(), i.control(), i.approvalPackageId(), i.needsReview(),
                    i.needsReviewReasons(), i.packageUpdated());
        }
    }

    public record CampaignSummaryDto(Long id, String code, String name, CampaignMode mode, CampaignType type,
                                     CampaignStatus status, Long groupId, String groupName, Long segmentId,
                                     String segmentName, long targetCount, List<Channel> channels, OffsetDateTime startAt,
                                     OffsetDateTime endAt, OffsetDateTime createdAt, String createdBy, BigDecimal expectedCost,
                                     double sentRate, double openRate, double conversionRate, Double uplift,
                                     boolean deletable, ChainInfoDto chain, long rerunSubscribers) {

        public static CampaignSummaryDto from(Campaign c) {
            return from(c, (ChainInfo) null);
        }

        public static CampaignSummaryDto from(Campaign c, ChainInfo chain) {
            return from(c, chain, 0);
        }

        /**
         * {@code chain}: thông tin chuỗi ({@code CampaignChainService.infoFor}); null = độc lập / không cần.
         * {@code failed}: số thuê bao gửi lỗi của chiến dịch ({@code CampaignSendStore.failedSubscribers}) —
         * {@code rerunSubscribers} chỉ khác 0 khi chiến dịch đã kết thúc (Hoàn thành / Đã huỷ), tức được Chạy lại (BR-08.8).
         */
        public static CampaignSummaryDto from(Campaign c, ChainInfo chain, long failed) {
            return new CampaignSummaryDto(c.getId(), c.getCode(), c.getName(), c.getMode(), c.getType(), c.getStatus(),
                    c.getGroup() == null ? null : c.getGroup().getId(), c.getGroup() == null ? null : c.getGroup().getName(),
                    c.getSegment() == null ? null : c.getSegment().getId(),
                    c.getSegment() == null ? null : c.getSegment().getName(), c.getTargetCount(), c.getChannels(),
                    Times.toOffset(c.getStartAt()), Times.toOffset(c.getEndAt()), Times.toOffset(c.getCreatedAt()),
                    c.getCreatedBy(), money(c.getExpectedCost()), 0, 0, 0, null,
                    CampaignService.deletable(c) && (chain == null || chain.deletableInChain()), ChainInfoDto.from(chain),
                    CampaignService.RERUNNABLE.contains(c.getStatus()) ? failed : 0);
        }

        public static CampaignSummaryDto from(Campaign c, Map<Long, ChainInfo> chains) {
            return from(c, chains.get(c.getId()));
        }

        public static CampaignSummaryDto from(Campaign c, Map<Long, ChainInfo> chains, Map<Long, Long> failed) {
            return from(c, chains.get(c.getId()), failed.getOrDefault(c.getId(), 0L));
        }
    }

    /** Chiến dịch nguồn / gốc gắn kèm chi tiết chiến dịch kế thừa. */
    public record CampaignLiteDto(Long id, String code, String name, CampaignMode mode, CampaignStatus status) {
        public static CampaignLiteDto from(Campaign c) {
            return c == null ? null : new CampaignLiteDto(c.getId(), c.getCode(), c.getName(), c.getMode(), c.getStatus());
        }
    }

    public record BudgetDto(BigDecimal expected, BigDecimal max) {
    }

    public record CampaignDetailDto(Long id, String code, String name, CampaignMode mode, CampaignType type,
                                    CampaignStatus status, Long groupId, String groupName, Long segmentId,
                                    String segmentName, long targetCount, List<Channel> channels, OffsetDateTime startAt,
                                    OffsetDateTime endAt, OffsetDateTime createdAt, String createdBy, BigDecimal expectedCost,
                                    double sentRate, double openRate, double conversionRate, Double uplift,
                                    boolean deletable, String description, Language language, List<String> testIsdns,
                                    List<ActionGroup> actionGroups, CampaignSchedule schedule, CampaignGoal goal,
                                    BudgetDto budget, String rejectReason, List<HistoryEntry> history,
                                    Integer testLimit, String eventTemplate, List<Long> excludeCampaignIds,
                                    List<CampaignRefDto> excludeCampaigns, GoalCategoryRefDto goalCategory,
                                    ChainInfoDto chain, Long parentCampaignId, InheritType inheritType,
                                    CampaignLiteDto parentCampaign, CampaignLiteDto rootCampaign,
                                    long rerunSubscribers, CampaignLiteDto rerunOf) {

        public static CampaignDetailDto from(Campaign c, List<CampaignRef> excluded, GoalCategory category) {
            return from(c, excluded, category, null, null, null, 0, null);
        }

        /**
         * {@code excluded}: Chiến dịch loại trừ đã tra ({@code CampaignService.excludedCampaigns}); {@code category}: Mục
         * tiêu chuẩn đã gắn ({@code CampaignService.goalCategoryOf}), null nếu chưa chọn; {@code chain}, {@code parent},
         * {@code root}: thông tin chuỗi, nguồn, gốc (null với chiến dịch độc lập); {@code failed}: số thuê bao gửi lỗi
         * (xem {@link CampaignSummaryDto#from(Campaign, ChainInfo, long)}); {@code rerunOf}: chiến dịch gốc nếu đây là bản
         * chạy lại.
         */
        public static CampaignDetailDto from(Campaign c, List<CampaignRef> excluded, GoalCategory category, ChainInfo chain,
                                             Campaign parent, Campaign root, long failed, Campaign rerunOf) {
            CampaignSummaryDto s = CampaignSummaryDto.from(c, chain, failed);
            return new CampaignDetailDto(s.id(), s.code(), s.name(), s.mode(), s.type(), s.status(), s.groupId(),
                    s.groupName(), s.segmentId(), s.segmentName(), s.targetCount(), s.channels(), s.startAt(), s.endAt(),
                    s.createdAt(), s.createdBy(), s.expectedCost(), s.sentRate(), s.openRate(), s.conversionRate(),
                    s.uplift(), s.deletable(), c.getDescription(), c.getLanguage(), c.getTestIsdns(), c.getActionGroups(), c.getSchedule(),
                    c.getGoal(), new BudgetDto(money(c.getBudgetExpected()), money(c.getBudgetMax())), c.getRejectReason(),
                    c.getHistory(), c.getTestLimit(), c.getEventTemplate(),
                    c.getExcludeCampaignIds() == null ? List.of() : c.getExcludeCampaignIds(),
                    excluded.stream().map(CampaignRefDto::from).toList(),
                    category == null ? null : GoalCategoryRefDto.from(category), s.chain(), c.getParentCampaignId(),
                    c.getInheritType(), CampaignLiteDto.from(parent), CampaignLiteDto.from(root), s.rerunSubscribers(),
                    CampaignLiteDto.from(rerunOf));
        }
    }

    /** Mục tiêu chuẩn đã gắn (SRS UC-06 trường 15); {@code enabled} = false khi danh mục đã bị tắt sau đó. */
    public record GoalCategoryRefDto(Long id, String code, String name, boolean enabled) {
        public static GoalCategoryRefDto from(GoalCategory g) {
            return new GoalCategoryRefDto(g.getId(), g.getCode(), g.getName(), g.isEnabled());
        }
    }

    /**
     * Chiến dịch loại trừ / ứng viên chọn (SRS UC-06 trường 8, BR-06.11): chỉ thông tin nhận diện, có thể thuộc workspace
     * khác. {@code status} là trạng thái hiện tại (chiến dịch đã chọn có thể đã kết thúc).
     */
    public record CampaignRefDto(Long id, String code, String name, CampaignStatus status, OffsetDateTime startAt,
                                 OffsetDateTime endAt, String workspaceCode, String workspaceName) {
        public static CampaignRefDto from(CampaignRef r) {
            return new CampaignRefDto(r.id(), r.code(), r.name(), r.status(), Times.toOffset(r.startAt()),
                    Times.toOffset(r.endAt()), r.workspaceCode(), r.workspaceName());
        }
    }

    /**
     * = FE CampaignInput. targetCount/startAt/endAt cấp ngoài: BE tự tính (startAt/endAt chỉ dự phòng khi schedule thiếu).
     * testLimit: bắt buộc 1..testModeMaxCustomers (cấu hình hệ thống, mặc định 1000) khi mode = TEST (OFFICIAL bỏ
     * qua); eventTemplate: bắt buộc khi type = EVENT — mã ngoài danh mục → 400 VALIDATION_ERROR (field eventTemplate). excludeCampaignIds: Chiến dịch loại trừ (vắng mặt = giữ
     * danh sách đã lưu).
     */
    public record CampaignRequest(
            @NotBlank @Size(max = 255) String name,
            @Size(max = 2000) String description,
            CampaignMode mode,
            CampaignType type,
            Long groupId,
            Long segmentId,
            Long targetCount,
            @Size(max = 4) List<Channel> channels,
            String startAt,
            String endAt,
            Language language,
            @Size(max = 20) List<String> testIsdns,
            @Size(max = 10) List<ActionGroup> actionGroups,
            CampaignSchedule schedule,
            CampaignGoal goal,
            BudgetDto budget,
            Integer testLimit,
            EventTemplate eventTemplate,
            @Size(max = 100) List<Long> excludeCampaignIds,
            Long parentCampaignId,
            InheritType inheritType) {

        public CampaignCommand toCommand() {
            return toCommand(false);
        }

        /** {@code confirmAffected}: "Vẫn lưu" ở P-09 (query {@code ?confirmAffected=true}). */
        public CampaignCommand toCommand(boolean confirmAffected) {
            return new CampaignCommand(name, description, mode, type, groupId, segmentId, channels, language, testIsdns,
                    actionGroups, schedule, goal, budget == null ? null : budget.expected(),
                    budget == null ? null : budget.max(), startAt, endAt, testLimit, eventTemplate, excludeCampaignIds,
                    parentCampaignId, inheritType, confirmAffected);
        }
    }

    /**
     * Thân {@code POST /campaigns/cost-estimate}: cùng shape với CampaignInput, chỉ đọc các trường dùng để tính chi phí
     * (trường khác bị bỏ qua, không kiểm tên / trạng thái).
     */
    public record CostEstimateRequest(Long segmentId, CampaignMode mode, Integer testLimit, CampaignType type,
                                      @Size(max = 10) List<ActionGroup> actionGroups, CampaignSchedule schedule,
                                      String startAt, String endAt) {
        public CampaignService.CostQuery toQuery() {
            return new CampaignService.CostQuery(segmentId, mode, testLimit, type, actionGroups, schedule, startAt, endAt);
        }
    }

    /** Một hành động: {@code lineCost} = đơn giá × số tin SMS ghép × số kỳ lặp, cho một khách hàng. */
    public record CostActionDto(String actionId, ActionType type, BigDecimal unitPrice, int smsParts, int runs,
                                BigDecimal lineCost, BigDecimal timeFee) {
    }

    /** Một nhóm không đối chứng: {@code cost} = recipients × perRecipient + timeFee. */
    public record CostGroupDto(String groupId, String name, int allocationPercent, BigDecimal recipients,
                               BigDecimal perRecipient, BigDecimal timeFee, BigDecimal cost, List<CostActionDto> actions) {
    }

    /**
     * Chi phí dự kiến (SRS BR-06.6). {@code total} đã làm tròn tới Kip — đúng con số được chốt khi lưu.
     * {@code perCycle}: chiến dịch vô hạn (Theo sự kiện / lặp chưa có ngày kết thúc) → ước tính cho 1 kỳ.
     * {@code priceQuoteId} null: chưa có bảng giá đang áp dụng, mọi giá = 0.
     */
    public record CostEstimateDto(long targetCount, int runs, boolean perCycle, Long priceQuoteId, String priceQuoteName,
                                  BigDecimal total, List<CostGroupDto> groups) {
        public static CostEstimateDto from(CostEstimate e) {
            return new CostEstimateDto(e.targetCount(), e.runs(), e.perCycle(), e.priceQuoteId(), e.priceQuoteName(),
                    money(e.total()), e.groups().stream().map(g -> new CostGroupDto(g.groupId(), g.name(),
                    g.allocationPercent(), cents(g.recipients()), cents(g.perRecipient()), cents(g.timeFee()),
                    cents(g.cost()), g.actions().stream().map(a -> new CostActionDto(a.actionId(), a.type(),
                    cents(a.unitPrice()), a.smsParts(), a.runs(), cents(a.lineCost()), cents(a.timeFee()))).toList())).toList());
        }

        private static BigDecimal cents(BigDecimal v) {
            return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
        }
    }

    public record ReasonRequest(@Size(max = 1000) String reason) {
    }

    /** Điều kiện hành trình cần xem SQL (điều kiện gửi một bước hoặc điều kiện đạt mục tiêu). */
    public record ConditionPreviewRequest(@NotNull @Size(min = 1, max = 20) List<SegmentCondition> conditions) {
    }

    /**
     * actionGroups: các nhóm hành động đang soạn ở wizard (gửi thử được cả chiến dịch chưa lưu); null = lấy từ chiến
     * dịch đã lưu campaignId.
     */
    public record TestSendRequest(Long campaignId, @NotNull @Size(min = 1, max = 20) List<@NotBlank String> isdns,
                                  @Size(max = 10) List<ActionGroup> actionGroups) {
    }

    /**
     * Nhóm chiến dịch (đặc tả mục 3.3): {@code statusCounts} = số chiến dịch theo trạng thái hiện tại (thanh Tình trạng),
     * {@code hasActiveChain} = còn chuỗi chưa kết thúc (xoá nhóm bị chặn — P-07).
     */
    public record CampaignGroupDto(Long id, String name, String description, long campaignCount, long runningCount,
                                   Map<CampaignStatus, Long> statusCounts, boolean hasActiveChain,
                                   OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt) {
        public static CampaignGroupDto from(GroupStats v) {
            return new CampaignGroupDto(v.group().getId(), v.group().getName(), v.group().getDescription(), v.total(),
                    v.running(), v.counts(), v.hasActiveChain(), Times.toOffset(v.group().getCreatedAt()),
                    v.group().getCreatedBy(), Times.toOffset(v.group().getUpdatedAt()));
        }
    }

    /** Tạo / sửa nhóm: tên 1..255 (trim), mô tả ≤ 500 — kiểm ở service để trả đúng thông điệp MSG-01..03. */
    public record GroupRequest(String name, String description) {
    }

    public record GroupOptionDto(Long id, String name) {
    }

    /** Thêm chiến dịch có sẵn: tối đa 100 id mỗi lần. */
    public record AddCampaignsRequest(List<Long> campaignIds) {
    }

    /** {@code added} = số chiến dịch đã thêm; {@code skipped} = đã thuộc nhóm khác / thuộc chuỗi / không còn (MSG-13, 14). */
    public record AddCampaignsResultDto(int requested, int added, int skipped) {
    }

    /** Xoá nhóm: {@code ungrouped} = số chiến dịch đã về "Không thuộc nhóm". */
    public record GroupDeleteResultDto(Long id, String name, int ungrouped) {
    }

    /** Một dòng của cây chiến dịch ở Chi tiết nhóm. */
    public record TreeNodeDto(CampaignSummaryDto campaign, Role role, int depth, int chainSize, OffsetDateTime firstRunAt,
                              boolean match, List<TreeNodeDto> children) {
    }

    /**
     * Cây chiến dịch của nhóm, phân trang theo dòng cấp cao nhất (mục 4.3): {@code totalItems} = số gốc + độc lập sau khi
     * tìm. {@code inheritBlocked}: null = bật nút "Tạo chiến dịch kế thừa"; EMPTY | NO_SOURCE = khoá (tooltip mục 4.2).
     */
    public record GroupTreeDto(CampaignGroupDto group, List<TreeNodeDto> items, long totalItems, int totalPages, int page,
                               int size, long chainCount, long independentCount, String inheritBlocked) {
    }

    /** Lựa chọn ở ô "Chiến dịch nguồn" (bước 2 chiến dịch kế thừa). */
    public record ChainSourceDto(Long id, String code, String name, CampaignMode mode, CampaignStatus status, Role role,
                                 boolean hasWhatsapp, Long rootId, String rootName) {
    }

    /** Xem trước lịch tương đối: nguồn + lịch đang nhập ở bước 4. */
    public record ChainPreviewRequest(@NotNull Long parentCampaignId, CampaignSchedule schedule) {
    }

    /** Một kỳ sắp tới: kỳ mở lúc {@code periodStart}, nguồn chạy {@code sourceAt}, đợt này chạy {@code runAt}. */
    public record ChainPreviewRunDto(int index, OffsetDateTime periodStart, OffsetDateTime periodEnd,
                                     OffsetDateTime sourceAt, OffsetDateTime runAt, String error, boolean skipped) {
    }

    /** Một ô của lưới "Ngày cố định trong kỳ": ngày thực ở kỳ đầu, khoá khi không hợp lệ ở mọi kỳ (SC-01, SC-02). */
    public record ChainDayOptionDto(String mode, Integer day, Integer week, Integer weekday, String date, boolean enabled) {
    }

    /**
     * {@code kind}: WEEK | MONTH (kỳ theo tuần chỉ chọn thứ — SC-06); {@code tentative}: gốc Ngay bây giờ chưa duyệt, kỳ
     * tính tạm theo hôm nay; {@code error}: lỗi đầu tiên ở mọi kỳ (null = hợp lệ).
     */
    public record ChainPreviewDto(Long rootId, String rootCode, String rootName, String kind, boolean tentative,
                                  boolean once, OffsetDateTime rootEndAt, List<ChainPreviewRunDto> periods, String error,
                                  List<ChainDayOptionDto> dayOptions) {
    }

    /** Một chiến dịch trong gói duyệt chuỗi. {@code feasible} = còn lần chạy khả thi trước ngày kết thúc của gốc. */
    public record ChainPackageMemberDto(CampaignDetailDto campaign, int depth, OffsetDateTime firstRunAt, boolean feasible) {
    }

    /** Gói duyệt chuỗi (mục 11.1): {@code warnings} = tên chiến dịch không còn lần chạy khả thi (TC-33). */
    public record ChainPackageDto(String packageId, Long rootId, List<ChainPackageMemberDto> members, List<String> warnings) {
    }

    /** Duyệt / từ chối cả gói: {@code packageId} của bản đang xem (đổi → 409 CHAIN_CHANGED); lý do bắt buộc khi từ chối. */
    public record ChainDecisionRequest(String packageId, @Size(max = 1000) String reason) {
    }

    public record ReportTotals(long target, long sent, long delivered, long failed, long opens, long clicks,
                               long conversions, BigDecimal spent) {
    }

    public record ReportGroup(String groupName, boolean isControl, long target, double sentRate, double openRate,
                              double conversionRate, Double uplift) {
    }

    public record CampaignReportDto(ReportTotals totals, List<TrendPoint> timeseries, List<ChannelStat> channels,
                                    List<ReportGroup> groups) {

        /**
         * Số tin đã gửi / lỗi và tỉ lệ đã gửi của nhóm (thuê bao đã nhận ≥ 1 tin / KH của nhóm) đọc từ bộ máy gửi SMS
         * (LADS_CAMPAIGN_SEND). Đã chi ({@code spent}) = tổng chi phí tin đã đẩy tới gateway (V34) của cả chiến dịch.
         * Báo nhận SMS (DLR), mở, click, chuyển đổi chưa có nguồn ⇒ 0.
         * {@code timeseries} = số tin gửi thành công mỗi ngày của khoảng đã chọn (đủ ngày, kể cả ngày 0).
         * {@code counts} / {@code reachedByGroup} / {@code timeseries} đã lọc theo {@code channel} (null = mọi kênh);
         * {@code perChannel} (kênh → [đã gửi, lỗi, đã nhận]) cho bảng theo kênh, chỉ giữ kênh đang lọc. "Đã nhận" = webhook
         * trạng thái giao tin báo DELIVERED / READ (hiện chỉ WhatsApp).
         */
        public static CampaignReportDto of(Campaign c, List<TrendPoint> timeseries, Counts counts, Map<String, Long> reachedByGroup,
                                           Map<String, long[]> perChannel, Channel channel, BigDecimal spent) {
            long target = c.getTargetCount();
            List<ReportGroup> groups = c.getActionGroups().stream()
                    .map(g -> {
                        long t = Math.round(target * g.allocationPercent() / 100.0);
                        long reached = g.id() == null ? 0 : reachedByGroup.getOrDefault(g.id(), 0L);
                        return new ReportGroup(g.name(), g.isControl(), t, t > 0 ? Math.min(1.0, reached / (double) t) : 0, 0, 0, null);
                    })
                    .toList();
            List<ChannelStat> channels = java.util.Arrays.stream(Channel.values())
                    .filter(ch -> channel == null || ch == channel)
                    .filter(ch -> perChannel.containsKey(ch.name()))
                    .filter(ch -> perChannel.get(ch.name())[0] + perChannel.get(ch.name())[1] > 0)
                    .map(ch -> new ChannelStat(ch, perChannel.get(ch.name())[0], delivered(perChannel.get(ch.name())), 0, 0, 0,
                            perChannel.get(ch.name())[1]))
                    .toList();
            long delivered = perChannel.entrySet().stream()
                    .filter(e -> channel == null || channel.name().equals(e.getKey()))
                    .mapToLong(e -> delivered(e.getValue()))
                    .sum();
            return new CampaignReportDto(new ReportTotals(target, counts.sent(), delivered, counts.failed(), 0, 0, 0,
                    money(spent == null ? BigDecimal.ZERO : spent)),
                    timeseries, channels, groups);
        }
    }

    /**
     * Số liệu một hành động (bảng "Hiệu quả theo hành động" ở tab Thông tin chiến dịch). {@code step} = thứ tự trong nhóm
     * (từ 1). Đếm từ bộ máy gửi (LADS_CAMPAIGN_SEND): đã gửi / lỗi / chờ / bỏ qua / đã nhận (webhook DELIVERED / READ, hiện
     * chỉ WhatsApp). Mở, click, chuyển đổi chưa có nguồn ⇒ 0; mức tăng hiệu quả (uplift so với nhóm đối chứng) chưa tính ⇒ null.
     */
    public record ActionStatDto(String groupId, String groupName, String actionId, int step, ActionType type,
                                Channel channel, long sent, long failed, long pending, long skipped, long delivered,
                                long opens, long clicks, long conversions, Double uplift) {

        /** Mỗi hành động của các nhóm không đối chứng, theo thứ tự nhóm / bước như cấu hình. */
        public static List<ActionStatDto> of(Campaign c, Map<String, long[]> perAction) {
            List<ActionStatDto> out = new java.util.ArrayList<>();
            List<CampaignJson.ActionGroup> groups = c.getActionGroups();
            for (int gi = 0; gi < groups.size(); gi++) {
                CampaignJson.ActionGroup g = groups.get(gi);
                if (g == null || g.isControl() || g.actions() == null) {
                    continue;
                }
                for (int ai = 0; ai < g.actions().size(); ai++) {
                    CampaignJson.CampaignAction a = g.actions().get(ai);
                    if (a == null) {
                        continue;
                    }
                    String key = CampaignDispatcher.actionKey(gi, ai, a);
                    long[] v = perAction.getOrDefault(key, new long[5]);
                    out.add(new ActionStatDto(g.id(), g.name(), key, ai + 1, a.type(), CampaignService.channelOf(a.type()),
                            v[0], v[1], v[2], v[3], v.length > 4 ? v[4] : 0, 0, 0, 0, null));
                }
            }
            return out;
        }
    }

    private static long delivered(long[] v) {
        return v != null && v.length > 2 ? v[2] : 0;
    }

    /** LAK không có phần lẻ — bỏ ".0000" của NUMERIC(19,4). */
    static BigDecimal money(BigDecimal v) {
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
    }
}
