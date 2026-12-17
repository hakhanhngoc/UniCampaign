package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** QA DEV-016 / DEV-022 mục B: dựng "đang chạy tại T" từ HISTORY. */
class CampaignRunStateTest {

    static final Instant T = Instant.parse("2026-11-20T00:00:00Z");

    static Campaign campaign(ScheduleType type, Instant startAt, Object... entries) {
        Campaign c = new Campaign();
        c.setSchedule(new CampaignSchedule(type, null, null, null, null, null, null, null, null, null));
        c.setStartAt(startAt);
        List<HistoryEntry> h = new ArrayList<>();
        for (int i = 0; i < entries.length; i += 2) {
            h.add(new HistoryEntry(((Instant) entries[i]).toString(), "x", (String) entries[i + 1], null));
        }
        c.setHistory(h);
        return c;
    }

    static Instant daysBefore(int d) {
        return T.minusSeconds(d * 86_400L);
    }

    @Test
    @DisplayName("Không có mục lịch sử nào ≤ T → không chạy")
    void noHistory() {
        assertThat(CampaignRunState.wasRunningAt(campaign(ScheduleType.NOW, null), T)).isFalse();
        assertThat(CampaignRunState.wasRunningAt(
                campaign(ScheduleType.NOW, null, T.plusSeconds(60), "APPROVE"), T)).isFalse();   // sau T bị bỏ qua
    }

    @Test
    @DisplayName("START (job chuyển SCHEDULED → RUNNING) ⇒ đang chạy")
    void start() {
        Campaign c = campaign(ScheduleType.ONCE, daysBefore(2), daysBefore(5), "CREATE", daysBefore(4), "SUBMIT",
                daysBefore(3), "APPROVE", daysBefore(2), "START");
        assertThat(CampaignRunState.wasRunningAt(c, T)).isTrue();
        assertThat(CampaignRunState.wasRunningAt(c, daysBefore(3))).isFalse();             // lúc đó mới SCHEDULED
    }

    @Test
    @DisplayName("APPROVE với lịch NOW / startAt đã tới ⇒ chạy ngay; APPROVE với startAt tương lai ⇒ lên lịch")
    void approve() {
        assertThat(CampaignRunState.wasRunningAt(
                campaign(ScheduleType.NOW, null, daysBefore(3), "APPROVE"), T)).isTrue();
        assertThat(CampaignRunState.wasRunningAt(
                campaign(ScheduleType.ONCE, daysBefore(4), daysBefore(3), "APPROVE"), T)).isTrue();
        assertThat(CampaignRunState.wasRunningAt(
                campaign(ScheduleType.ONCE, T.plusSeconds(3600), daysBefore(3), "APPROVE"), T)).isFalse();
    }

    @Test
    @DisplayName("PAUSE ⇒ không chạy; RESUME sau đó ⇒ chạy lại")
    void pauseResume() {
        Campaign paused = campaign(ScheduleType.NOW, null, daysBefore(4), "APPROVE", daysBefore(2), "PAUSE");
        assertThat(CampaignRunState.wasRunningAt(paused, T)).isFalse();
        Campaign resumed = campaign(ScheduleType.NOW, null, daysBefore(4), "APPROVE", daysBefore(2), "PAUSE",
                daysBefore(1), "RESUME");
        assertThat(CampaignRunState.wasRunningAt(resumed, T)).isTrue();
    }

    @Test
    @DisplayName("CANCEL / COMPLETE ⇒ không chạy; đếm nhiều chiến dịch")
    void cancelComplete() {
        Campaign cancelled = campaign(ScheduleType.NOW, null, daysBefore(4), "APPROVE", daysBefore(2), "CANCEL");
        Campaign completed = campaign(ScheduleType.NOW, null, daysBefore(4), "APPROVE", daysBefore(1), "COMPLETE");
        Campaign running = campaign(ScheduleType.NOW, null, daysBefore(4), "APPROVE");
        assertThat(CampaignRunState.wasRunningAt(cancelled, T)).isFalse();
        assertThat(CampaignRunState.wasRunningAt(completed, T)).isFalse();
        assertThat(CampaignRunState.countRunningAt(List.of(cancelled, completed, running), T)).isEqualTo(1);
    }
}
