package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.segment.SegmentCondition;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cấu trúc lồng của chiến dịch, lưu JSONB (LADS_CAMPAIGN.ACTION_GROUPS / SCHEDULE / GOAL / HISTORY) và trả nguyên
 * cho FE — tên field trùng src/api/types.ts. Mốc thời gian bên trong để dạng chuỗi ISO-8601 như FE gửi
 * (START_AT / END_AT dạng cột TIMESTAMPTZ được suy ra để truy vấn).
 */
public final class CampaignJson {

    private CampaignJson() {
    }

    /**
     * Một bước trong nhóm hành động. id do FE sinh (chuỗi).
     *
     * @param validityDays   hạn dùng (ngày) của quà cộng vào tài khoản — chỉ với {@link CampaignService#VALIDITY_TYPES};
     *                       null = theo mặc định của loại tài khoản (CGGW AddDays = 0)
     * @param sendConditions điều kiện gửi: chỉ thực hiện bước cho thuê bao thoả điều kiện lúc tới lượt (cú pháp như tệp
     *                       QUERY, thêm thuộc tính sự kiện — {@code SegmentSqlBuilder.buildJourney}); rỗng = không lọc
     */
    public record CampaignAction(String id, ActionType type, int delayMinutes, String senderId, String subject,
                                 String content, String templateId, BigDecimal amount, String packageCode,
                                 Integer validityDays, List<SegmentCondition> sendConditions) {
    }

    /** Nhóm A/B… hoặc nhóm đối chứng (isControl — không gửi gì, để đo uplift). */
    public record ActionGroup(String id, String name, int allocationPercent, boolean isControl, GroupMode mode,
                              List<CampaignAction> actions) {
    }

    public record SilentHours(boolean enabled, String from, String to) {
    }

    /** weekdays: 1–7 (FE); sendTime HH:mm. */
    public record CampaignSchedule(ScheduleType type, String startAt, String endAt, Integer every, RecurUnit unit,
                                   List<Integer> weekdays, String sendTime, SilentHours silentHours) {
    }

    /**
     * @param conditions điều kiện đạt mục tiêu (AUTO_OCS): thuê bao thoả điều kiện trong cửa sổ ghi nhận là chuyển đổi;
     *                   {@code stopOnGoal} bỏ qua các bước sau cho thuê bao đã đạt. Rỗng = chỉ có mô tả chữ, không tự đo được
     */
    public record CampaignGoal(GoalMode mode, String description, int attributionWindowDays, boolean stopOnGoal,
                               Integer maxNoResponse, List<SegmentCondition> conditions) {
    }

    /** Lịch sử trạng thái hiển thị ở trang chi tiết. action: CREATE | SUBMIT | APPROVE | REJECT | START | PAUSE… */
    public record HistoryEntry(String at, String actor, String action, String note) {
    }
}
