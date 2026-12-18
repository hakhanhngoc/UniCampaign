package com.unitel.unicampaign.api.campaign.dto;

import com.unitel.unicampaign.domain.campaign.Campaign;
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
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * DTO chiến dịch — shape = FE CampaignSummary / CampaignDetail / CampaignInput / CampaignReport / CampaignGroup.
 * sentRate/openRate/conversionRate = 0 và uplift = null cho tới khi có engine gửi tin + dữ liệu delivery (đợt 3).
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
                                    Integer testLimit, String eventTemplate) {

        public static CampaignDetailDto from(Campaign c) {
            CampaignSummaryDto s = CampaignSummaryDto.from(c);
            return new CampaignDetailDto(s.id(), s.code(), s.name(), s.mode(), s.type(), s.status(), s.groupId(),
                    s.groupName(), s.segmentId(), s.segmentName(), s.targetCount(), s.channels(), s.startAt(), s.endAt(),
                    s.createdAt(), s.createdBy(), s.expectedCost(), s.sentRate(), s.openRate(), s.conversionRate(),
                    s.uplift(), s.deletable(), c.getDescription(), c.getLanguage(), c.getTestIsdns(), c.getActionGroups(), c.getSchedule(),
                    c.getGoal(), new BudgetDto(money(c.getBudgetExpected()), money(c.getBudgetMax())), c.getRejectReason(),
                    c.getHistory(), c.getTestLimit(), c.getEventTemplate());
        }
    }

    /**
     * = FE CampaignInput. targetCount/startAt/endAt cấp ngoài: BE tự tính (startAt/endAt chỉ dự phòng khi schedule thiếu).
     * testLimit: bắt buộc 1..1000 khi mode = TEST (OFFICIAL bỏ qua); eventTemplate: bắt buộc khi type = EVENT — mã ngoài
     * danh mục → 400 VALIDATION_ERROR (field eventTemplate).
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
            EventTemplate eventTemplate) {

        public CampaignCommand toCommand() {
            return new CampaignCommand(name, description, mode, type, groupId, segmentId, channels, language, testIsdns,
                    actionGroups, schedule, goal, budget == null ? null : budget.expected(),
                    budget == null ? null : budget.max(), startAt, endAt, testLimit, eventTemplate);
        }
    }

    public record ReasonRequest(@Size(max = 1000) String reason) {
    }

    /** Điều kiện hành trình cần xem SQL (điều kiện gửi một bước hoặc điều kiện đạt mục tiêu). */
    public record ConditionPreviewRequest(@NotNull @Size(min = 1, max = 20) List<SegmentCondition> conditions) {
    }

    public record TestSendRequest(Long campaignId, @NotNull @Size(min = 1, max = 20) List<@NotBlank String> isdns) {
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
         * Chưa có dữ liệu delivery: mọi chỉ số 0, chỉ target theo tệp và phân bổ nhóm là thật.
         * {@code timeseries} = chuỗi điểm 0 của khoảng ngày đã chọn, để biểu đồ FE hiện đúng khung thời gian.
         */
        public static CampaignReportDto of(Campaign c, List<TrendPoint> timeseries) {
            long target = c.getTargetCount();
            List<ReportGroup> groups = c.getActionGroups().stream()
                    .map(g -> new ReportGroup(g.name(), g.isControl(), Math.round(target * g.allocationPercent() / 100.0),
                            0, 0, 0, null))
                    .toList();
            return new CampaignReportDto(new ReportTotals(target, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO), timeseries, List.of(), groups);
        }
    }

    /** LAK không có phần lẻ — bỏ ".0000" của NUMERIC(19,4). */
    static BigDecimal money(BigDecimal v) {
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
    }
}
