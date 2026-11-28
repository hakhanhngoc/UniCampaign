package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.pricing.ActionType;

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

    /** Một bước trong nhóm hành động. id do FE sinh (chuỗi). */
    public record CampaignAction(String id, ActionType type, int delayMinutes, String senderId, String subject,
                                 String content, String templateId, BigDecimal amount, String packageCode) {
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

    public record CampaignGoal(GoalMode mode, String description, int attributionWindowDays, boolean stopOnGoal,
                               Integer maxNoResponse) {
    }

    /** Lịch sử trạng thái hiển thị ở trang chi tiết. action: CREATE | SUBMIT | APPROVE | REJECT | START | PAUSE… */
    public record HistoryEntry(String at, String actor, String action, String note) {
    }
}
