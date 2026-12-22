package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService.Summary;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService.Unmeasurable;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Khách chưa đạt mục tiêu: khi nào đo được, câu SQL theo từng khách, tạo tệp rỗng bị chặn. */
@ExtendWith(MockitoExtension.class)
class CampaignGoalOutcomeServiceTest {

    @Mock CampaignService campaigns;
    @Mock SubscriberSnapshotStore snapshots;
    @Mock SegmentService segments;
    @Mock JdbcTemplate jdbc;
    @Mock MessageSource messages;
    @InjectMocks CampaignGoalOutcomeService service;

    static Campaign campaign(GoalMode mode, List<SegmentCondition> conditions) {
        Campaign c = new Campaign();
        c.setId(27L);
        c.setCode("CP00027");
        c.setName("Đăng kí ST5K");
        c.setGoal(new CampaignGoal(mode, "", 7, false, null, conditions, null));
        return c;
    }

    static final List<SegmentCondition> VAS_OR_DATA = List.of(
            new SegmentCondition("vas_registered", ConditionOperator.EQ, "ST5K", null, ConditionJoin.AND),
            new SegmentCondition("g_volume", ConditionOperator.GT, "0", null, ConditionJoin.OR));

    @Test
    @DisplayName("Mục tiêu không tự động (OCS) / không có điều kiện ⇒ không đo, vẫn trả số khách đã gửi")
    void unmeasurableGoals() {
        when(campaigns.get(1L, 27L)).thenReturn(campaign(GoalMode.NONE, List.of()));
        when(jdbc.queryForObject(startsWith("SELECT COUNT(DISTINCT isdn)"), eq(Long.class), eq(27L))).thenReturn(10L);

        assertThat(service.summary(1L, 27L)).isEqualTo(new Summary(Unmeasurable.GOAL_NOT_AUTO, null, 10, 0));
        assertThat(CampaignGoalOutcomeService.unmeasurable(campaign(GoalMode.AUTO_OCS, List.of())))
                .isEqualTo(Unmeasurable.GOAL_NO_CONDITIONS);
        assertThat(CampaignGoalOutcomeService.unmeasurable(campaign(GoalMode.MANUAL_FILE, VAS_OR_DATA)))
                .isEqualTo(Unmeasurable.GOAL_NOT_AUTO);
        assertThat(CampaignGoalOutcomeService.unmeasurable(campaign(GoalMode.AUTO_OCS, VAS_OR_DATA))).isNull();
    }

    @Test
    @DisplayName("SQL: tập nền = tin SENT theo khách, nối trái ảnh chụp mới nhất, sự kiện tính từ lúc khách nhận tin")
    void queryPerCustomer() {
        LocalDate day = LocalDate.of(2026, 12, 21);
        when(snapshots.latestDay()).thenReturn(Optional.of(day));

        CampaignGoalOutcomeService.Query q = service.query(campaign(GoalMode.AUTO_OCS, VAS_OR_DATA));

        assertThat(q.sql()).contains("FROM lads_campaign_send WHERE campaign_id = ? AND status = 'SENT' GROUP BY isdn")
                .contains("LEFT JOIN lads_subscriber_snapshot ON lads_subscriber_snapshot.day = ?")
                .contains("e.isdn = b.s_isdn AND e.vas_service = ? AND e.sta_datetime >= b.s_first_sent")
                .contains("WHERE NOT COALESCE((");
        assertThat(q.params()).containsExactly(27L, day, "ST5K", new BigDecimal("0"));
        assertThat(q.day()).isEqualTo(day);

        when(snapshots.latestDay()).thenReturn(Optional.empty());
        assertThat(service.query(campaign(GoalMode.AUTO_OCS, VAS_OR_DATA)).params().get(1)).isEqualTo(LocalDate.EPOCH);
    }

    @Test
    @DisplayName("Tạo tệp: không đo được → 400 kèm lý do; không còn khách nào chưa đạt → 400, không tạo tệp")
    void createSegmentGuards() {
        when(campaigns.get(1L, 27L)).thenReturn(campaign(GoalMode.AUTO_OCS, List.of()));
        assertThatThrownBy(() -> service.createSegment(1L, 27L, "Tệp", null, "admin"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_PARAM);
                    assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.goalNoConditions");
                });

        when(campaigns.get(1L, 27L)).thenReturn(campaign(GoalMode.AUTO_OCS, VAS_OR_DATA));
        when(snapshots.latestDay()).thenReturn(Optional.of(LocalDate.of(2026, 12, 21)));
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM (WITH b AS"), eq(Long.class), any(Object[].class)))
                .thenReturn(0L);
        assertThatThrownBy(() -> service.createSegment(1L, 27L, "Tệp", null, "admin"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.notConvertedEmpty"));
        verify(segments, never()).createCampaignOutcome(any(Long.class), anyString(), any(), any(), anyString());
        verifyNoInteractions(messages);
    }
}
