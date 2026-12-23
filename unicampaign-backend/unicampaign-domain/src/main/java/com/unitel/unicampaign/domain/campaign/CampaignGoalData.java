package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.util.List;

/** Các cột đơn của mục tiêu — bảng LADS_CAMPAIGN_GOAL (V32, 1–1). Điều kiện đạt mục tiêu nằm ở {@link Campaign}. */
@Embeddable
public class CampaignGoalData {

    static final String TABLE = "LADS_CAMPAIGN_GOAL";

    @Enumerated(EnumType.STRING)
    @Column(table = TABLE, name = "MODE", length = 16)
    private GoalMode mode;

    @Column(table = TABLE, name = "DESCRIPTION", columnDefinition = "TEXT")
    private String description;

    @Column(table = TABLE, name = "ATTRIBUTION_WINDOW_DAYS", nullable = false)
    private int attributionWindowDays;

    @Column(table = TABLE, name = "STOP_ON_GOAL", nullable = false)
    private boolean stopOnGoal;

    @Column(table = TABLE, name = "MAX_NO_RESPONSE")
    private Integer maxNoResponse;

    @Column(table = TABLE, name = "CATEGORY_ID")
    private Long categoryId;

    protected CampaignGoalData() {
    }

    static CampaignGoalData empty() {
        return new CampaignGoalData();
    }

    static CampaignGoalData of(CampaignGoal g) {
        CampaignGoalData d = new CampaignGoalData();
        d.mode = g.mode();
        d.description = g.description();
        d.attributionWindowDays = g.attributionWindowDays();
        d.stopOnGoal = g.stopOnGoal();
        d.maxNoResponse = g.maxNoResponse();
        d.categoryId = g.categoryId();
        return d;
    }

    CampaignGoal toRecord(List<SegmentCondition> conditions) {
        return new CampaignGoal(mode, description, attributionWindowDays, stopOnGoal, maxNoResponse, conditions, categoryId);
    }
}
