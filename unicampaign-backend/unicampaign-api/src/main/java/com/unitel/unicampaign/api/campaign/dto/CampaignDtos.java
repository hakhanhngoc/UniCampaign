package com.unitel.unicampaign.api.campaign.dto;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignCostCalculator.CostEstimate;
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
import com.unitel.unicampaign.domain.campaign.CampaignService.GroupView;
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

    public record CampaignSummaryDto(Long id, String code, String name, CampaignMode mode, CampaignType type,
                                     CampaignStatus status, Long groupId, String groupName, Long segmentId,
                                     String segmentName, long targetCount, List<Channel> channels, OffsetDateTime startAt,
                                     OffsetDateTime endAt, OffsetDateTime createdAt, String createdBy, BigDecimal expectedCost,
                                     double sentRate, double openRate, double conversionRate, Double uplift,
                                     boolean deletable) {

        public static CampaignSummaryDto from(Campaign c) {
            return new CampaignSummaryDto(c.getId(), c.getCode(), c.getName(), c.getMode(), c.getType(), c.getStatus(),
                    c.getGroup() == null ? null : c.getGroup().getId(), c.getGroup() == null ? null : c.getGroup().getName(),
                    c.getSegment() == null ? null : c.getSegment().getId(),
                    c.getSegment() == null ? null : c.getSegment().getName(), c.getTargetCount(), c.getChannels(),
                    Times.toOffset(c.getStartAt()), Times.toOffset(c.getEndAt()), Times.toOffset(c.getCreatedAt()),
                    c.getCreatedBy(), money(c.getExpectedCost()), 0, 0, 0, null, CampaignService.deletable(c));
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
                                    List<CampaignRefDto> excludeCampaigns, GoalCategoryRefDto goalCategory) {

        /**
         * {@code excluded}: Chiến dịch loại trừ đã tra ({@code CampaignService.excludedCampaigns}); {@code category}: Mục
         * tiêu chuẩn đã gắn ({@code CampaignService.goalCategoryOf}), null nếu chưa chọn.
         */
        public static CampaignDetailDto from(Campaign c, List<CampaignRef> excluded, GoalCategory category) {
            CampaignSummaryDto s = CampaignSummaryDto.from(c);
            return new CampaignDetailDto(s.id(), s.code(), s.name(), s.mode(), s.type(), s.status(), s.groupId(),
                    s.groupName(), s.segmentId(), s.segmentName(), s.targetCount(), s.channels(), s.startAt(), s.endAt(),
                    s.createdAt(), s.createdBy(), s.expectedCost(), s.sentRate(), s.openRate(), s.conversionRate(),
                    s.uplift(), s.deletable(), c.getDescription(), c.getLanguage(), c.getTestIsdns(), c.getActionGroups(), c.getSchedule(),
                    c.getGoal(), new BudgetDto(money(c.getBudgetExpected()), money(c.getBudgetMax())), c.getRejectReason(),
                    c.getHistory(), c.getTestLimit(), c.getEventTemplate(),
                    c.getExcludeCampaignIds() == null ? List.of() : c.getExcludeCampaignIds(),
                    excluded.stream().map(CampaignRefDto::from).toList(),
                    category == null ? null : GoalCategoryRefDto.from(category));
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
            @Size(max = 100) List<Long> excludeCampaignIds) {

        public CampaignCommand toCommand() {
            return new CampaignCommand(name, description, mode, type, groupId, segmentId, channels, language, testIsdns,
                    actionGroups, schedule, goal, budget == null ? null : budget.expected(),
                    budget == null ? null : budget.max(), startAt, endAt, testLimit, eventTemplate, excludeCampaignIds);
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

    public record CampaignGroupDto(Long id, String name, long campaignCount, long runningCount, OffsetDateTime createdAt) {
        public static CampaignGroupDto from(GroupView v) {
            return new CampaignGroupDto(v.group().getId(), v.group().getName(), v.campaignCount(), v.runningCount(),
                    Times.toOffset(v.group().getCreatedAt()));
        }
    }

    public record CreateGroupRequest(@NotBlank @Size(max = 255) String name) {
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
         * (LADS_CAMPAIGN_SEND). Báo nhận (DLR), mở, click, chuyển đổi, chi phí thực tế chưa có nguồn ⇒ 0.
         * {@code timeseries} = số tin gửi thành công mỗi ngày của khoảng đã chọn (đủ ngày, kể cả ngày 0).
         */
        public static CampaignReportDto of(Campaign c, List<TrendPoint> timeseries, Counts counts, Map<String, Long> reachedByGroup) {
            long target = c.getTargetCount();
            List<ReportGroup> groups = c.getActionGroups().stream()
                    .map(g -> {
                        long t = Math.round(target * g.allocationPercent() / 100.0);
                        long reached = g.id() == null ? 0 : reachedByGroup.getOrDefault(g.id(), 0L);
                        return new ReportGroup(g.name(), g.isControl(), t, t > 0 ? Math.min(1.0, reached / (double) t) : 0, 0, 0, null);
                    })
                    .toList();
            List<ChannelStat> channels = counts.sent() + counts.failed() > 0
                    ? List.of(new ChannelStat(Channel.SMS, counts.sent(), 0, 0, 0, 0)) : List.of();
            return new CampaignReportDto(new ReportTotals(target, counts.sent(), 0, counts.failed(), 0, 0, 0, BigDecimal.ZERO),
                    timeseries, channels, groups);
        }
    }

    /** LAK không có phần lẻ — bỏ ".0000" của NUMERIC(19,4). */
    static BigDecimal money(BigDecimal v) {
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
    }
}
