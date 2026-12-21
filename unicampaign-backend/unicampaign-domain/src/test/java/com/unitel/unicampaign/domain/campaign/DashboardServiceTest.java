package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.DashboardService.Metric;
import com.unitel.unicampaign.domain.campaign.DashboardService.Range;
import com.unitel.unicampaign.domain.campaign.DashboardService.TrendPoint;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Dashboard workspace theo khoảng ngày from..to — QA DEV-016 (so với đầu kỳ) + bộ lọc ngày tuỳ chọn. */
@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock CampaignRepository repo;
    @Mock CampaignSendStore sends;

    static final LocalDate TODAY = LocalDate.now(Times.ZONE);

    static String daysAgo(int days) {
        return Instant.now().minusSeconds(days * 86_400L).toString();
    }

    static Campaign withHistory(String... actionAndAt) {
        Campaign c = new Campaign();
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        List<HistoryEntry> h = new ArrayList<>();
        for (int i = 0; i < actionAndAt.length; i += 2) {
            h.add(new HistoryEntry(actionAndAt[i + 1], "a", actionAndAt[i], null));
        }
        c.setHistory(h);
        return c;
    }

    static Campaign approvedDaysAgo(int days) {
        return withHistory("APPROVE", daysAgo(days));
    }

    @Test
    @DisplayName("Khoảng tới hôm nay: số hiện tại, runningCampaigns so với đầu ngày from (dựng từ HISTORY); trước = 0 ⇒ growth null")
    void liveRangeComparedWithStartOfPeriod() {
        when(repo.countByWorkspaceId(5L)).thenReturn(10L);
        when(repo.countByWorkspaceIdAndCreatedAtBefore(eq(5L), any())).thenReturn(8L);
        when(repo.countByWorkspaceIdAndStatus(5L, CampaignStatus.RUNNING)).thenReturn(3L);
        when(repo.countByWorkspaceIdAndStatus(5L, CampaignStatus.PENDING_APPROVAL)).thenReturn(1L);
        // đầu kỳ = đầu ngày (hôm nay − 6): 2 chiến dịch duyệt (chạy ngay) trước đó; chiến dịch duyệt 2 ngày trước không tính
        when(repo.findRunStateCandidates(eq(5L), any(), eq(CampaignRunState.MAY_HAVE_RUN)))
                .thenReturn(List.of(approvedDaysAgo(10), approvedDaysAgo(9), approvedDaysAgo(2)));

        DashboardService.Summary s = new DashboardService(repo, sends).summary(5L, Range.of(null, null, 7, TODAY));

        assertThat(s.runningCampaigns()).isEqualTo(new Metric(3, 2L, 50.0));
        assertThat(s.totalCampaigns()).isEqualTo(new Metric(10, 8L, 25.0));
        assertThat(s.pendingApprovals().total()).isEqualTo(1);
        assertThat(s.periodDays()).isEqualTo(7);
        assertThat(s.from()).isEqualTo(TODAY.minusDays(6).toString());
        assertThat(s.to()).isEqualTo(TODAY.toString());
    }

    @Test
    @DisplayName("Theo kênh: trả cả số tin gửi thành công và số tin lỗi (tỷ lệ gửi thành công = gửi ÷ (gửi + lỗi)); kênh chưa có tin = 0")
    void channelsCarrySentAndFailed() {
        Range r = Range.of(TODAY.minusDays(6), TODAY, 7, TODAY);
        when(sends.perChannel(eq(5L), any(), any())).thenReturn(java.util.Map.of("SMS", new long[]{3, 1}));

        List<DashboardService.ChannelStat> out = new DashboardService(repo, sends).channels(5L, r);

        DashboardService.ChannelStat sms = out.stream().filter(c -> c.channel() == CampaignEnums.Channel.SMS).findFirst().orElseThrow();
        assertThat(sms.sent()).isEqualTo(3);
        assertThat(sms.failed()).isEqualTo(1);
        assertThat(sms.delivered()).isZero();
        assertThat(out).filteredOn(c -> c.channel() != CampaignEnums.Channel.SMS)
                .allSatisfy(c -> assertThat(c.sent() + c.failed()).isZero());
    }

    @Test
    @DisplayName("Không chiến dịch nào chạy tại đầu kỳ ⇒ runningCampaigns.previousTotal = 0, growth null")
    void noPreviousRunning() {
        when(repo.findRunStateCandidates(eq(5L), any(), any())).thenReturn(List.of());
        when(repo.countByWorkspaceIdAndStatus(5L, CampaignStatus.RUNNING)).thenReturn(4L);

        DashboardService.Summary s = new DashboardService(repo, sends).summary(5L, Range.of(null, null, 7, TODAY));

        assertThat(s.runningCampaigns()).isEqualTo(new Metric(4, 0L, null));
    }

    @Test
    @DisplayName("Khoảng trong quá khứ: đang chạy / chờ duyệt / tổng tính tại hết ngày to và so với đầu kỳ, không đếm trạng thái hiện tại")
    void pastRangeUsesEndOfPeriod() {
        Range r = Range.of(TODAY.minusDays(9), TODAY.minusDays(3), 7, TODAY);
        Instant start = r.start(), end = r.endExclusive();
        when(repo.countByWorkspaceIdAndCreatedAtBefore(5L, end)).thenReturn(9L);
        when(repo.countByWorkspaceIdAndCreatedAtBefore(5L, start)).thenReturn(6L);
        // cuối kỳ: duyệt 5 ngày trước ⇒ đang chạy; duyệt 1 ngày trước (sau cuối kỳ) ⇒ chưa
        when(repo.findRunStateCandidates(5L, end, CampaignRunState.MAY_HAVE_RUN))
                .thenReturn(List.of(approvedDaysAgo(5), approvedDaysAgo(1)));
        when(repo.findRunStateCandidates(5L, start, CampaignRunState.MAY_HAVE_RUN)).thenReturn(List.of(approvedDaysAgo(12)));
        // chờ duyệt tại cuối kỳ: gửi duyệt 4 ngày trước ⇒ có; gửi 6 ngày trước rồi duyệt 5 ngày trước ⇒ không
        when(repo.findRunStateCandidates(5L, end, DashboardService.MAY_HAVE_BEEN_PENDING))
                .thenReturn(List.of(withHistory("SUBMIT", daysAgo(4)), withHistory("SUBMIT", daysAgo(6), "APPROVE", daysAgo(5))));
        // chờ duyệt tại đầu kỳ (đầu ngày hôm nay − 9 = cuối 7 ngày liền trước): 2 chiến dịch gửi duyệt 11–12 ngày trước, chưa duyệt
        when(repo.findRunStateCandidates(5L, start, DashboardService.MAY_HAVE_BEEN_PENDING))
                .thenReturn(List.of(withHistory("SUBMIT", daysAgo(12)), withHistory("SUBMIT", daysAgo(11))));

        DashboardService.Summary s = new DashboardService(repo, sends).summary(5L, r);

        assertThat(s.runningCampaigns()).isEqualTo(new Metric(1, 1L, 0.0));
        assertThat(s.pendingApprovals()).isEqualTo(new Metric(1, 2L, -50.0));
        assertThat(s.reachedCustomers()).isEqualTo(new Metric(0, 0L, null));
        assertThat(s.totalCampaigns()).isEqualTo(new Metric(9, 6L, 50.0));
        assertThat(s.periodDays()).isEqualTo(7);
        verify(repo, never()).countByWorkspaceIdAndStatus(anyLong(), any());
        verify(repo, never()).countByWorkspaceId(anyLong());
    }

    @Test
    @DisplayName("Range.of: thiếu cả hai ⇒ N ngày gần nhất; thiếu to ⇒ hôm nay; thiếu from ⇒ 7 ngày tới to")
    void rangeDefaults() {
        assertThat(Range.of(null, null, 30, TODAY)).isEqualTo(new Range(TODAY.minusDays(29), TODAY));
        assertThat(Range.of(TODAY.minusDays(2), null, 7, TODAY)).isEqualTo(new Range(TODAY.minusDays(2), TODAY));
        assertThat(Range.of(null, TODAY.minusDays(10), 7, TODAY)).isEqualTo(new Range(TODAY.minusDays(16), TODAY.minusDays(10)));
        assertThat(Range.of(TODAY, TODAY, 7, TODAY).days()).isEqualTo(1);
        assertThat(Range.of(TODAY.minusDays(89), TODAY, 7, TODAY).days()).isEqualTo(90);
        assertThat(Range.of(TODAY.minusDays(364), TODAY, 7, 365, TODAY).days()).isEqualTo(365);
    }

    @Test
    @DisplayName("Range.of: from sau to hoặc dài quá 90 ngày (tab Báo cáo: 365 ngày) ⇒ 400 INVALID_PARAM")
    void rangeValidation() {
        assertThatThrownBy(() -> Range.of(TODAY, TODAY.minusDays(1), 7, TODAY))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_PARAM);
                    assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.dateRange");
                });
        assertThatThrownBy(() -> Range.of(TODAY.minusDays(90), TODAY, 7, TODAY))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.dateRangeTooLong"));
        assertThatThrownBy(() -> Range.of(TODAY.minusDays(365), TODAY, 7, 365, TODAY))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.dateRangeTooLong"));
    }

    @Test
    @DisplayName("trend: mỗi ngày của from..to một điểm; số tin gửi lấy từ bộ máy gửi, ngày không có tin = 0")
    void trendCoversEveryDay() {
        Range r = new Range(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 4));
        when(sends.sentPerDay(5L, null, r.start(), r.endExclusive())).thenReturn(java.util.Map.of(LocalDate.of(2026, 11, 30), 12L));

        List<TrendPoint> t = new DashboardService(repo, sends).trend(5L, r);

        assertThat(t).hasSize(7);
        assertThat(t.get(0).date()).isEqualTo("2026-11-28");
        assertThat(t.get(6).date()).isEqualTo("2026-12-04");
        assertThat(t.get(2).sent()).isEqualTo(12);
        assertThat(t.get(0).sent()).isZero();
        assertThat(t).allMatch(p -> p.conversions() == 0);
    }

    @Test
    @DisplayName("campaignTrend lọc theo kênh: chỉ đếm tin của kênh đã chọn; không chọn kênh thì đếm mọi kênh")
    void campaignTrendFiltersByChannel() {
        Range r = new Range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3));
        when(sends.sentPerDay(null, 9L, "SMS", r.start(), r.endExclusive())).thenReturn(java.util.Map.of(LocalDate.of(2026, 12, 2), 4L));
        when(sends.sentPerDay(null, 9L, null, r.start(), r.endExclusive())).thenReturn(java.util.Map.of(LocalDate.of(2026, 12, 2), 7L));

        DashboardService svc = new DashboardService(repo, sends);

        assertThat(svc.campaignTrend(9L, r, CampaignEnums.Channel.SMS).get(1).sent()).isEqualTo(4);
        assertThat(svc.campaignTrend(9L, r).get(1).sent()).isEqualTo(7);
    }
}
