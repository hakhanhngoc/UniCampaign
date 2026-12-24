package com.unitel.unicampaign.domain.subscriber;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignRepository;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Trạng thái khách hàng (V33): hết hạn ghi nhận, chiến dịch lỗi không chặn vòng cập nhật, chuẩn hoá số tra cứu. */
@ExtendWith(MockitoExtension.class)
class SubscriberStateServiceTest {

    @Mock JdbcTemplate jdbc;
    @Mock CampaignRepository campaigns;
    @Mock SubscriberSnapshotStore snapshots;
    @Mock PlatformTransactionManager txManager;
    @InjectMocks SubscriberStateService service;

    static final Instant NOW = Instant.parse("2026-12-24T03:00:00Z");
    static final List<SegmentCondition> GOI_X =
            List.of(new SegmentCondition("data_package", ConditionOperator.EQ, "GOI_X", null, ConditionJoin.AND));

    static Campaign campaign(long id, GoalMode mode, int windowDays, CampaignStatus status) {
        Campaign c = new Campaign();
        c.setId(id);
        c.setCode("CP" + id);
        c.setStatus(status);
        c.setGoal(new CampaignGoal(mode, "", windowDays, false, null, mode == GoalMode.AUTO_OCS ? GOI_X : List.of(), null));
        return c;
    }

    @Nested
    @DisplayName("Hết hạn ghi nhận → NOT_CONVERTED")
    class Expire {

        @Test
        @DisplayName("Cửa sổ ghi nhận 7 ngày: hết hạn khi tin đầu tiên cũ hơn 7 ngày + 2 ngày chờ dữ liệu")
        void windowFromFirstSend() {
            Campaign c = campaign(9, GoalMode.AUTO_OCS, 7, CampaignStatus.RUNNING);
            when(jdbc.update(startsWith("UPDATE lads_subscriber_run_history SET goal_status = 'NOT_CONVERTED'"),
                    any(), eq(9L), any())).thenReturn(3);

            assertThat(service.expire(c, NOW)).isEqualTo(3);

            ArgumentCaptor<Object> cutoff = ArgumentCaptor.forClass(Object.class);
            verify(jdbc).update(startsWith("UPDATE lads_subscriber_run_history SET goal_status = 'NOT_CONVERTED'"),
                    any(), eq(9L), cutoff.capture());
            assertThat(cutoff.getValue()).isEqualTo(Times.toOffset(NOW.minus(Duration.ofDays(9))));
        }

        @Test
        @DisplayName("Không có cửa sổ: chiến dịch còn chạy thì chưa kết luận")
        void noWindowStillRunning() {
            assertThat(service.expire(campaign(9, GoalMode.AUTO_OCS, 0, CampaignStatus.RUNNING), NOW)).isZero();
            verifyNoInteractions(jdbc);
        }

        @Test
        @DisplayName("Không có cửa sổ: kết thúc chưa đủ 2 ngày thì chờ dữ liệu, đủ rồi thì mọi lượt PENDING → NOT_CONVERTED")
        void noWindowAfterEnd() {
            Campaign recent = campaign(12, GoalMode.AUTO_OCS, 0, CampaignStatus.COMPLETED);
            recent.setEndAt(NOW.minus(Duration.ofDays(1)));
            assertThat(service.expire(recent, NOW)).isZero();

            Campaign old = campaign(12, GoalMode.AUTO_OCS, 0, CampaignStatus.CANCELLED);
            old.setEndAt(NOW.plus(Duration.ofDays(10)));                    // huỷ trước hạn: tính từ lúc huỷ
            old.setUpdatedAt(NOW.minus(Duration.ofDays(3)));
            when(jdbc.update(startsWith("UPDATE lads_subscriber_run_history SET goal_status = 'NOT_CONVERTED'"),
                    any(), eq(12L))).thenReturn(5);
            assertThat(service.expire(old, NOW)).isEqualTo(5);
        }
    }

    @Test
    @DisplayName("Mục tiêu không đo được: lượt mới ghi UNMEASURABLE, không đánh giá điều kiện")
    void unmeasurableCampaign() {
        when(campaigns.findById(11L)).thenReturn(Optional.of(campaign(11, GoalMode.NONE, 7, CampaignStatus.RUNNING)));
        lenient().when(jdbc.update(startsWith("INSERT INTO lads_subscriber_run_history"), any(Object[].class))).thenReturn(2);

        SubscriberStateService.CampaignResult r = service.refreshCampaign(11L, LocalDate.of(2026, 12, 23), NOW);

        assertThat(r.newRuns()).isEqualTo(2);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(startsWith("INSERT INTO lads_subscriber_run_history"), args.capture());
        assertThat(args.getValue()).contains(SubscriberStateService.UNMEASURABLE);
        verify(jdbc, never()).update(startsWith("UPDATE lads_subscriber_run_history h SET baseline_met"), any(Object[].class));
    }

    @Test
    @DisplayName("Một chiến dịch lỗi không chặn các chiến dịch khác; vẫn tổng hợp lại trạng thái")
    void failingCampaignDoesNotStopRound() {
        TransactionStatus st = new SimpleTransactionStatus();
        lenient().when(txManager.getTransaction(any())).thenReturn(st);
        when(jdbc.queryForList(SubscriberStateService.CAMPAIGNS_TO_REFRESH, Long.class)).thenReturn(List.of(5L, 11L));
        when(snapshots.latestDay()).thenReturn(Optional.empty());
        when(campaigns.findById(5L)).thenThrow(new IllegalStateException("điều kiện hỏng"));
        when(campaigns.findById(11L)).thenReturn(Optional.of(campaign(11, GoalMode.NONE, 0, CampaignStatus.RUNNING)));
        lenient().when(jdbc.update(startsWith("INSERT INTO lads_subscriber_run_history"), any(Object[].class))).thenReturn(1);
        lenient().when(jdbc.update(startsWith("WITH t AS"), any(Object[].class))).thenReturn(1);

        SubscriberStateService.RefreshResult r = service.refresh(NOW);

        assertThat(r.campaigns()).isEqualTo(2);
        assertThat(r.failedCampaigns()).isEqualTo(1);
        assertThat(r.newRuns()).isEqualTo(1);
        assertThat(r.states()).isEqualTo(1);
        verify(campaigns).findById(11L);
    }

    @Test
    @DisplayName("Số tra cứu: chuẩn hoá về 856…, chữ cái → lỗi trường isdn")
    void normalizeIsdn() {
        assertThat(SubscriberStateService.normalizeIsdn("020 5555 0002")).isEqualTo("8562055550002");
        assertThat(SubscriberStateService.normalizeIsdn("+856 20 5555 0002")).isEqualTo("8562055550002");
        assertThatThrownBy(() -> SubscriberStateService.normalizeIsdn("abc")).isInstanceOf(UniCampaignException.class);
    }
}
