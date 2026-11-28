package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.DashboardService.Metric;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** QA DEV-016 (mục E của DEV-022): dashboard workspace — % "Chiến dịch đang chạy" so với tuần trước. */
@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    @Mock CampaignRepository repo;

    static Campaign approvedDaysAgo(int days) {
        Campaign c = new Campaign();
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null));
        c.setHistory(List.of(new HistoryEntry(Instant.now().minusSeconds(days * 86_400L).toString(), "a", "APPROVE", null)));
        return c;
    }

    @Test
    @DisplayName("runningCampaigns có previousTotal (đang chạy tại T₀, dựng từ HISTORY) và growth; trước = 0 ⇒ growth null")
    void runningCampaignsComparedWithLastWeek() {
        when(repo.countByWorkspaceId(5L)).thenReturn(10L);
        when(repo.countByWorkspaceIdAndCreatedAtBefore(eq(5L), any())).thenReturn(8L);
        when(repo.countByWorkspaceIdAndStatus(5L, CampaignStatus.RUNNING)).thenReturn(3L);
        when(repo.countByWorkspaceIdAndStatus(5L, CampaignStatus.PENDING_APPROVAL)).thenReturn(1L);
        // 2 chiến dịch đã duyệt (chạy ngay) trước T₀ = now − 7 ngày; 1 chiến dịch duyệt sau T₀ không tính
        when(repo.findRunStateCandidates(eq(5L), any(), eq(CampaignRunState.MAY_HAVE_RUN)))
                .thenReturn(List.of(approvedDaysAgo(10), approvedDaysAgo(9), approvedDaysAgo(2)));

        DashboardService.Summary s = new DashboardService(repo).summary(5L, 7);

        assertThat(s.runningCampaigns()).isEqualTo(new Metric(3, 2L, 50.0));
        assertThat(s.totalCampaigns()).isEqualTo(new Metric(10, 8L, 25.0));
        assertThat(s.pendingApprovals().total()).isEqualTo(1);
    }

    @Test
    @DisplayName("Không chiến dịch nào chạy tại T₀ ⇒ runningCampaigns.previousTotal = 0, growth null")
    void noPreviousRunning() {
        when(repo.findRunStateCandidates(eq(5L), any(), any())).thenReturn(List.of());
        when(repo.countByWorkspaceIdAndStatus(5L, CampaignStatus.RUNNING)).thenReturn(4L);

        DashboardService.Summary s = new DashboardService(repo).summary(5L, 7);

        assertThat(s.runningCampaigns()).isEqualTo(new Metric(4, 0L, null));
    }
}
