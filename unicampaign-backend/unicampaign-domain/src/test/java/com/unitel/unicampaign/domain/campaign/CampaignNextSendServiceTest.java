package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.SilentHours;
import com.unitel.unicampaign.domain.campaign.CampaignNextSendService.NextSend;
import com.unitel.unicampaign.domain.campaign.CampaignNextSendService.State;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.Audience;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.Counts;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CampaignNextSendServiceTest {

    /** 03:00Z = 10:00 giờ Lào. */
    static final Instant NOW = Instant.parse("2026-12-21T03:00:00Z");

    @Mock
    CampaignService campaigns;
    @Mock
    CampaignSendStore sends;
    @Mock
    CampaignDispatcher dispatcher;
    @Mock
    SubscriberSnapshotStore snapshots;
    @Mock
    SegmentService segments;

    CampaignNextSendService service;
    Campaign c;
    Segment seg;

    @BeforeEach
    void setUp() {
        service = new CampaignNextSendService(campaigns, sends, dispatcher, snapshots, segments);
        when(dispatcher.mode()).thenReturn(CampaignDispatcher.Mode.WHITELIST);
        seg = new Segment();
        seg.setId(5L);
        seg.setType(SegmentType.FILE);
        seg.setTotalUsers(1000);
        c = new Campaign();
        c.setId(24L);
        c.setWorkspaceId(7L);
        c.setStatus(CampaignStatus.SCHEDULED);
        c.setType(CampaignType.STATIC);
        c.setMode(CampaignMode.OFFICIAL);
        c.setSegment(seg);
        c.setStartAt(NOW.plus(Duration.ofHours(2)));
        // A 50% tuần tự: SMS ngay, SMS sau 60 phút · B 30% song song: SMS ngay · đối chứng 20%
        c.setActionGroups(List.of(
                new ActionGroup("A", "A", 50, false, GroupMode.SEQUENTIAL, List.of(sms("a1", 0), sms("a2", 60))),
                new ActionGroup("B", "B", 30, false, GroupMode.PARALLEL, List.of(sms("b1", 0))),
                new ActionGroup("C", "Đối chứng", 20, true, GroupMode.SEQUENTIAL, List.of())));
        when(campaigns.get(7L, 24L)).thenReturn(c);
        when(snapshots.latestDay()).thenReturn(Optional.empty());
        when(sends.counts(anyLong())).thenReturn(Counts.ZERO);
    }

    static CampaignAction sms(String id, int delay) {
        return new CampaignAction(id, ActionType.NOTIFICATION_SMS, delay, "Unitel", null, "Xin chào", null, null, null,
                null, null, null);
    }

    @Test
    @DisplayName("chưa lập danh sách: chia tệp như lúc lập, đợt đầu = bước SMS sớm nhất của mọi nhóm nhận tin, lúc = giờ bắt đầu")
    void estimatesFromSegment() {
        when(sends.segmentSplit(eq(24L), eq(5L), isNull(), any(), any())).thenReturn(new Audience[]{
                new Audience(500, 3, 1, 2, 499),
                new Audience(300, 1, 0, 1, 300),
                new Audience(200, 0, 0, 0, 200)});

        NextSend n = service.nextSend(7L, 24L, NOW);

        verify(sends).segmentSplit(eq(24L), eq(5L), isNull(), eq(new int[]{50, 80, 100}), any());
        assertThat(n.state()).isEqualTo(State.UPCOMING);
        assertThat(n.planned()).isFalse();
        assertThat(n.at()).isEqualTo(NOW.plus(Duration.ofHours(2)));
        assertThat(n.candidates()).isEqualTo(800);
        assertThat(n.customers()).isEqualTo(3);              // chế độ WHITELIST: chỉ số trong whitelist, trừ loại trừ
        assertThat(n.messages()).isEqualTo(3);
        assertThat(n.notWhitelisted()).isEqualTo(796);
        assertThat(n.excluded()).isEqualTo(1);
        assertThat(n.segmentMembers()).isEqualTo(1000);
        assertThat(n.controlOrUnassigned()).isEqualTo(200);
    }

    @Test
    @DisplayName("chế độ ALL: gửi mọi số trừ chiến dịch loại trừ; Thử nghiệm chỉ lấy testLimit số đầu")
    void allModeAndTestLimit() {
        when(dispatcher.mode()).thenReturn(CampaignDispatcher.Mode.ALL);
        c.setMode(CampaignMode.TEST);
        c.setTestLimit(100);
        when(sends.segmentSplit(eq(24L), eq(5L), eq(100L), any(), any())).thenReturn(new Audience[]{
                new Audience(50, 0, 2, 0, 48), new Audience(30, 0, 0, 0, 30), new Audience(20, 0, 0, 0, 20)});

        NextSend n = service.nextSend(7L, 24L, NOW);

        assertThat(n.customers()).isEqualTo(78);
        assertThat(n.notWhitelisted()).isZero();
        assertThat(n.segmentMembers()).isEqualTo(100);
    }

    @Test
    @DisplayName("bước đầu của nhóm có độ trễ khác nhau: đợt tiếp theo chỉ gồm các nhóm có bước sớm nhất")
    void earliestStepOnly() {
        c.setActionGroups(List.of(
                new ActionGroup("A", "A", 50, false, GroupMode.SEQUENTIAL, List.of(sms("a1", 30))),
                new ActionGroup("B", "B", 50, false, GroupMode.SEQUENTIAL, List.of(sms("b1", 10)))));
        when(dispatcher.mode()).thenReturn(CampaignDispatcher.Mode.ALL);
        when(sends.segmentSplit(anyLong(), anyLong(), any(), any(), any())).thenReturn(new Audience[]{
                new Audience(500, 0, 0, 0, 500), new Audience(500, 0, 0, 0, 500)});

        NextSend n = service.nextSend(7L, 24L, NOW);

        assertThat(n.customers()).isEqualTo(500);
        assertThat(n.at()).isEqualTo(NOW.plus(Duration.ofHours(2)).plus(Duration.ofMinutes(10)));
    }

    @Test
    @DisplayName("chờ duyệt mà giờ bắt đầu đã qua → chưa biết giờ gửi (chạy ngay khi được duyệt)")
    void awaitingApproval() {
        c.setStatus(CampaignStatus.PENDING_APPROVAL);
        c.setStartAt(NOW.minus(Duration.ofHours(1)));
        when(sends.segmentSplit(anyLong(), anyLong(), any(), any(), any())).thenReturn(new Audience[]{
                Audience.ZERO, Audience.ZERO, Audience.ZERO});

        NextSend n = service.nextSend(7L, 24L, NOW);

        assertThat(n.awaitingApproval()).isTrue();
        assertThat(n.at()).isNull();
    }

    @Test
    @DisplayName("giờ gửi rơi vào khung giờ không gửi của chiến dịch → dời tới hết khung")
    void silentHours() {
        c.setStartAt(Instant.parse("2026-12-21T15:00:00Z"));      // 22:00 giờ Lào
        c.setSchedule(new CampaignSchedule(null, null, null, null, null, null, null,
                new SilentHours(true, "21:00", "07:00"), null, null));
        when(sends.segmentSplit(anyLong(), anyLong(), any(), any(), any())).thenReturn(new Audience[]{
                Audience.ZERO, Audience.ZERO, Audience.ZERO});

        NextSend n = service.nextSend(7L, 24L, NOW);

        assertThat(n.at()).isEqualTo(Instant.parse("2026-12-22T00:00:00Z"));   // 07:00 giờ Lào hôm sau
    }

    @Test
    @DisplayName("đã lập danh sách: đọc các tin còn chờ của đợt sớm nhất; quá hạn → hiển thị là bây giờ")
    void fromPlannedRows() {
        c.setStatus(CampaignStatus.RUNNING);
        Instant due = NOW.minus(Duration.ofMinutes(3));
        when(sends.isPlanned(24L)).thenReturn(true);
        when(sends.nextDue(24L)).thenReturn(due);
        when(sends.pendingAudience(eq(24L), eq(due.plus(Duration.ofMinutes(1))), any()))
                .thenReturn(new Audience(400, 4, 0, 4, 400));
        when(sends.pendingBefore(24L, due.plus(Duration.ofMinutes(1)))).thenReturn(800L);
        when(sends.counts(24L)).thenReturn(new Counts(10, 0, 1200, 0));

        NextSend n = service.nextSend(7L, 24L, NOW);

        assertThat(n.planned()).isTrue();
        assertThat(n.at()).isEqualTo(NOW);
        assertThat(n.customers()).isEqualTo(4);
        assertThat(n.messages()).isEqualTo(8);                 // 2 tin / thuê bao trong đợt
        assertThat(n.notWhitelisted()).isEqualTo(396);
        assertThat(n.remainingMessages()).isEqualTo(1200);
        verify(sends, never()).segmentSplit(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("đã lập mà không còn tin chờ → đã gửi hết; tạm dừng → cờ paused")
    void sentAllAndPaused() {
        c.setStatus(CampaignStatus.RUNNING);
        when(sends.isPlanned(24L)).thenReturn(true);
        assertThat(service.nextSend(7L, 24L, NOW).state()).isEqualTo(State.SENT_ALL);

        c.setStatus(CampaignStatus.PAUSED);
        when(sends.nextDue(24L)).thenReturn(NOW.plus(Duration.ofMinutes(5)));
        when(sends.pendingAudience(anyLong(), any(), any())).thenReturn(new Audience(1, 1, 0, 1, 1));
        when(sends.pendingBefore(anyLong(), any())).thenReturn(1L);
        NextSend n = service.nextSend(7L, 24L, NOW);
        assertThat(n.paused()).isTrue();
        assertThat(n.at()).isEqualTo(NOW.plus(Duration.ofMinutes(5)));
    }

    @Test
    @DisplayName("kết thúc / bộ máy tắt / theo sự kiện / chưa có tệp / không có SMS → trạng thái tương ứng, không đếm")
    void states() {
        c.setStatus(CampaignStatus.COMPLETED);
        assertThat(service.nextSend(7L, 24L, NOW).state()).isEqualTo(State.ENDED);
        c.setStatus(CampaignStatus.SCHEDULED);

        when(dispatcher.mode()).thenReturn(CampaignDispatcher.Mode.OFF);
        assertThat(service.nextSend(7L, 24L, NOW).state()).isEqualTo(State.DISPATCH_OFF);
        when(dispatcher.mode()).thenReturn(CampaignDispatcher.Mode.WHITELIST);

        c.setType(CampaignType.EVENT);
        assertThat(service.nextSend(7L, 24L, NOW).state()).isEqualTo(State.EVENT_UNSUPPORTED);
        c.setType(CampaignType.STATIC);

        c.setSegment(null);
        assertThat(service.nextSend(7L, 24L, NOW).state()).isEqualTo(State.NO_SEGMENT);
        c.setSegment(seg);

        c.setActionGroups(List.of(new ActionGroup("A", "A", 100, false, GroupMode.SEQUENTIAL, List.of(
                new CampaignAction("x", ActionType.NOTIFICATION_USSD, 0, null, null, null, null, null, null, null, null, null)))));
        assertThat(service.nextSend(7L, 24L, NOW).state()).isEqualTo(State.NO_SMS);
        verify(sends, never()).segmentSplit(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("tệp lọc theo thuộc tính dựng từ ngày cũ → kèm số thoả điều kiện trên ngày dữ liệu mới nhất")
    void queryLatestDay() {
        seg.setType(SegmentType.QUERY);
        seg.setSnapshotDay(LocalDate.of(2026, 12, 18));
        seg.setConditions(List.of(new SegmentCondition("gender", ConditionOperator.EQ, "F", null, ConditionJoin.AND)));
        when(snapshots.latestDay()).thenReturn(Optional.of(LocalDate.of(2026, 12, 20)));
        when(segments.estimate(any())).thenReturn(new SegmentService.Estimate(1500, LocalDate.of(2026, 12, 20)));
        when(sends.segmentSplit(anyLong(), anyLong(), any(), any(), any())).thenReturn(new Audience[]{
                Audience.ZERO, Audience.ZERO, Audience.ZERO});

        NextSend n = service.nextSend(7L, 24L, NOW);

        assertThat(n.segmentSnapshotDay()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(n.latestSnapshotDay()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(n.latestDayCount()).isEqualTo(1500L);

        seg.setSnapshotDay(LocalDate.of(2026, 12, 20));
        assertThat(service.nextSend(7L, 24L, NOW).latestDayCount()).isNull();
    }
}
