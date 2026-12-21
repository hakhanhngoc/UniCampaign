package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.EventTemplate;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.InheritType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.common.Language;

import java.math.BigDecimal;
import java.util.List;

/**
 * Dữ liệu tạo/sửa chiến dịch (= FE CampaignInput). targetCount, expectedCost, START_AT/END_AT do BE tính
 * (startAt/endAt ở cấp ngoài chỉ dùng khi schedule không có). {@code testLimit} chỉ có nghĩa khi mode = TEST,
 * {@code eventTemplate} chỉ khi type = EVENT (QA DEV-005, DEV-006). {@code excludeCampaignIds}: Chiến dịch loại trừ
 * (SRS BR-06.11); null = giữ danh sách đã lưu. {@code parentCampaignId} / {@code inheritType}: chiến dịch kế thừa (nguồn
 * chỉ đặt khi tạo, đổi được khi chuỗi chưa gửi duyệt). {@code confirmAffected}: "Vẫn lưu" ở P-09 — chiến dịch phía sau
 * không còn hợp lệ được gắn nhãn Cần sửa thay vì chặn lưu.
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
        EventTemplate eventTemplate,
        List<Long> excludeCampaignIds,
        Long parentCampaignId,
        InheritType inheritType,
        boolean confirmAffected
) {

    /** Chiến dịch thường (không kế thừa). */
    public CampaignCommand(String name, String description, CampaignMode mode, CampaignType type, Long groupId,
                           Long segmentId, List<Channel> channels, Language language, List<String> testIsdns,
                           List<ActionGroup> actionGroups, CampaignSchedule schedule, CampaignGoal goal,
                           BigDecimal budgetExpected, BigDecimal budgetMax, String startAt, String endAt,
                           Integer testLimit, EventTemplate eventTemplate, List<Long> excludeCampaignIds) {
        this(name, description, mode, type, groupId, segmentId, channels, language, testIsdns, actionGroups, schedule, goal,
                budgetExpected, budgetMax, startAt, endAt, testLimit, eventTemplate, excludeCampaignIds, null, null, false);
    }

    /** Không đụng tới Chiến dịch loại trừ (giữ danh sách đã lưu). */
    public CampaignCommand(String name, String description, CampaignMode mode, CampaignType type, Long groupId,
                           Long segmentId, List<Channel> channels, Language language, List<String> testIsdns,
                           List<ActionGroup> actionGroups, CampaignSchedule schedule, CampaignGoal goal,
                           BigDecimal budgetExpected, BigDecimal budgetMax, String startAt, String endAt,
                           Integer testLimit, EventTemplate eventTemplate) {
        this(name, description, mode, type, groupId, segmentId, channels, language, testIsdns, actionGroups, schedule, goal,
                budgetExpected, budgetMax, startAt, endAt, testLimit, eventTemplate, null);
    }
}
