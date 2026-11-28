package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.EventTemplate;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.common.Language;

import java.math.BigDecimal;
import java.util.List;

/**
 * Dữ liệu tạo/sửa chiến dịch (= FE CampaignInput). targetCount, expectedCost, START_AT/END_AT do BE tính
 * (startAt/endAt ở cấp ngoài chỉ dùng khi schedule không có). {@code testLimit} chỉ có nghĩa khi mode = TEST,
 * {@code eventTemplate} chỉ khi type = EVENT (QA DEV-005, DEV-006).
 */
public record CampaignCommand(
        String name,
        String description,
        CampaignMode mode,
        CampaignType type,
        Long groupId,
        Long segmentId,
        List<Channel> channels,
        Language language,
        List<String> testIsdns,
        List<ActionGroup> actionGroups,
        CampaignSchedule schedule,
        CampaignGoal goal,
        BigDecimal budgetExpected,
        BigDecimal budgetMax,
        String startAt,
        String endAt,
        Integer testLimit,
        EventTemplate eventTemplate
) {
}
