package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.notification.CampaignNotice;
import com.unitel.unicampaign.domain.notification.NotificationType;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.EventTemplate;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.MonthMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuote;
import com.unitel.unicampaign.domain.pricing.PriceQuoteItem;
import com.unitel.unicampaign.domain.pricing.PriceQuoteService;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentRepository;
import com.unitel.unicampaign.domain.settings.SenderNumber;
import com.unitel.unicampaign.domain.settings.SenderNumberRepository;
import com.unitel.unicampaign.domain.settings.GoalCategory;
import com.unitel.unicampaign.domain.settings.GoalCategoryService;
import com.unitel.unicampaign.domain.settings.NotificationSettingService;
import com.unitel.unicampaign.domain.settings.TestWhitelistService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignServiceTest {

    @Mock CampaignRepository repo;
    @Mock CampaignGroupRepository groupRepo;
    @Mock SegmentRepository segmentRepo;
    @Mock PriceQuoteService priceQuotes;
    @Mock SenderNumberRepository senderRepo;
    @Mock TestWhitelistService whitelist;
    @Mock ApplicationEventPublisher events;
    @Mock GoalCategoryService goalCategories;
    @Mock NotificationSettingService settings;

    CampaignService service;

    @BeforeEach
    void setUp() {
        service = new CampaignService(repo, groupRepo, segmentRepo, priceQuotes, senderRepo, whitelist, events, goalCategories,
                settings, new CampaignChainService(repo));
        lenient().when(priceQuotes.active()).thenReturn(Optional.empty());
        lenient().when(settings.testModeMaxCustomers()).thenReturn(1000);
    }

    /** Lệnh tạo/sửa tối thiểu; test chỉnh mode / type / testLimit / template / nhóm hành động. */
    static CampaignCommand cmd(String name, CampaignMode mode, CampaignType type, Integer testLimit,
                               EventTemplate template, String description, List<ActionGroup> groups) {
        return new CampaignCommand(name, description, mode, type, null, 9L, null, null, null, groups,
                null, null, null, null, null, null, testLimit, template);
    }

    static ActionGroup smsGroup(String senderId) {
        return new ActionGroup("g", "Nhóm A", 100, false, GroupMode.SEQUENTIAL,
                List.of(new CampaignAction("a", ActionType.NOTIFICATION_SMS, 0, senderId, null, "nội dung", null, null, null, null, null, null)));
    }

    void readySegment(long users) {
        lenient().when(segmentRepo.findByIdAndWorkspaceId(9L, 5L)).thenReturn(Optional.of(segment(SegmentStatus.READY, users)));
        lenient().when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(repo.nextCodeNumber()).thenReturn(7L);
    }

    static void assertFields(ThrowingCallable call, String... fields) {
        assertThatThrownBy(call).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
            assertThat(e.getErrors()).extracting(FieldViolation::field).containsExactly(fields);
        });
    }

    static ActionGroup group(int pct, boolean control, ActionType... types) {
        List<CampaignAction> actions = java.util.Arrays.stream(types)
                .map(t -> new CampaignAction("a", t, 0, null, null, "nội dung", null,
                        com.unitel.unicampaign.domain.charging.CggwGift.isGift(t) ? BigDecimal.TEN : null, null, null, null, null)).toList();
        return new ActionGroup("g", control ? "Đối chứng" : "Nhóm A", pct, control, GroupMode.SEQUENTIAL, actions);
    }

    static Segment segment(SegmentStatus status, long users) {
        Segment s = new Segment();
        s.setId(9L);
        s.setStatus(status);
        s.setTotalUsers(users);
        return s;
    }

    Campaign stored(CampaignStatus status) {
        Campaign c = new Campaign();
        c.setId(1L);
        c.setCode("CP00001");
        c.setStatus(status);
        c.setWorkspaceId(5L);
        c.setActionGroups(List.of(group(90, false, ActionType.NOTIFICATION_SMS), group(10, true)));
        c.setSegment(segment(SegmentStatus.READY, 1000));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        lenient().when(repo.findInWorkspace(1L, 5L)).thenReturn(Optional.of(c));
        return c;
    }

    static void assertCode(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("Tạo + gửi duyệt: mã CPxxxxx, target theo tệp, kênh suy từ hành động, lịch sử CREATE→SUBMIT")
    void createAndSubmit() {
        when(repo.nextCodeNumber()).thenReturn(42L);
        when(segmentRepo.findByIdAndWorkspaceId(9L, 5L)).thenReturn(Optional.of(segment(SegmentStatus.READY, 5000)));
        when(repo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));
        com.unitel.unicampaign.domain.settings.SenderNumber brand = new com.unitel.unicampaign.domain.settings.SenderNumber();
        brand.setCode("UnitelWA");
        brand.setChannel(Channel.WHATSAPP);
        brand.setEnabled(true);
        brand.setAllWorkspaces(true);
        when(senderRepo.findAll()).thenReturn(List.of(brand));
        // hành động WhatsApp đủ brand + template + ngôn ngữ (23/12/2026)
        CampaignAction wa = new CampaignAction("w", ActionType.NOTIFICATION_WHATSAPP, 0, "UnitelWA", null, null, "promo_v1",
                null, null, null, null, null, new CampaignJson.WhatsAppMessage("lo", List.of("Anna"), null, null, List.of()));
        CampaignAction gift = new CampaignAction("d", ActionType.ADD_DATA, 0, null, null, "nội dung", null, BigDecimal.valueOf(100), null, null, null, null);
        CampaignCommand cmd = new CampaignCommand(" Ưu đãi ", null, CampaignMode.TEST, null, null, 9L, null, null,
                List.of("020 5555 1234"), List.of(new ActionGroup("g", "Nhóm A", 100, false, GroupMode.SEQUENTIAL, List.of(wa, gift))),
                null, null, null, null, null, null, 1000, null);

        Campaign c = service.create(5L, cmd, true, "admin_bsd");

        assertThat(c.getCode()).isEqualTo("CP00042");
        assertThat(c.getName()).isEqualTo("Ưu đãi");
        assertThat(c.getStatus()).isEqualTo(CampaignStatus.PENDING_APPROVAL);
        assertThat(c.getTargetCount()).isEqualTo(1000);          // TEST: min(5000, testLimit 1000)
        assertThat(c.getTestLimit()).isEqualTo(1000);
        assertThat(c.getChannels()).containsExactly(Channel.WHATSAPP);
        assertThat(c.getTestIsdns()).containsExactly("8562055551234");
        assertThat(c.getHistory()).extracting(CampaignJson.HistoryEntry::action).containsExactly("CREATE", "SUBMIT");
        // Thông báo Chờ duyệt cho người duyệt (SRS UC-23) — xử lý sau commit, lúc đó chiến dịch đã có id
        verify(events).publishEvent(new CampaignNotice(c, NotificationType.CAMPAIGN_PENDING_APPROVAL, "admin_bsd", null));
    }

    @Test
    @DisplayName("Gửi duyệt thiếu tệp, không có hành động, phân bổ ≠ 100% → 400 liệt kê từng lỗi")
    void submitValidation() {
        Campaign c = new Campaign();
        c.setActionGroups(List.of(group(60, false), group(10, true)));
        c.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null, null, null));
        assertThatThrownBy(() -> CampaignService.validateForSubmit(c, (code, channel) -> false, 1000))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.messageKey())
                        .containsExactly("error.validation.campaignSegment", "error.validation.campaignNoAction",
                                "error.validation.allocationSum", "error.validation.startRequired"));
    }

    @Test
    @DisplayName("Gửi duyệt: Chính thức có nhóm A/B hoặc nhóm đối chứng → 400 officialSingleGroup; Thử nghiệm chia nhóm được")
    void officialCampaignHasSingleGroup() {
        Campaign c = new Campaign();
        c.setMode(CampaignMode.OFFICIAL);
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        ThrowingCallable submit = () -> CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);

        for (List<ActionGroup> split : List.of(
                List.of(group(90, false, ActionType.ADD_DATA), group(10, true)),
                List.of(group(50, false, ActionType.ADD_DATA), group(50, false, ActionType.ADD_DATA)))) {
            c.setActionGroups(split);
            assertThatThrownBy(submit).isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                    .extracting(FieldViolation::field, FieldViolation::messageKey)
                    .containsExactly(tuple("actionGroups", "error.validation.officialSingleGroup")));
        }

        c.setActionGroups(List.of(group(100, false, ActionType.ADD_DATA)));
        CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);

        c.setMode(CampaignMode.TEST);
        c.setTestLimit(10);
        c.setActionGroups(List.of(group(45, false, ActionType.ADD_DATA), group(45, false, ActionType.ADD_DATA), group(10, true)));
        CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);
    }

    @Test
    @DisplayName("Duyệt: lịch NOW → RUNNING; lịch tương lai → SCHEDULED")
    void approve() {
        Campaign now = stored(CampaignStatus.PENDING_APPROVAL);
        assertThat(service.approve(5L, 1L, "owner", false).getStatus()).isEqualTo(CampaignStatus.RUNNING);

        now.setStatus(CampaignStatus.PENDING_APPROVAL);
        now.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null, null, null));
        now.setStartAt(Instant.now().plusSeconds(3600));
        assertThat(service.approve(5L, 1L, "owner", false).getStatus()).isEqualTo(CampaignStatus.SCHEDULED);
    }

    @Test
    @DisplayName("Thông báo chuông (SRS UC-23): gửi duyệt, duyệt (kèm trạng thái), từ chối (kèm lý do), tới giờ chạy, hoàn thành; "
            + "huỷ do hết hạn duyệt, tạm dừng, tiếp tục, huỷ tay không báo")
    void notices() {
        Campaign c = stored(CampaignStatus.PENDING_APPROVAL);
        service.approve(5L, 1L, "owner", false);
        service.pause(5L, 1L, "owner", false);
        service.resume(5L, 1L, "owner", false);
        service.cancel(5L, 1L, "owner", false);
        c.setStatus(CampaignStatus.PENDING_APPROVAL);
        service.reject(5L, 1L, "  Sai nội dung  ", "owner", false);

        Campaign s = new Campaign();
        s.setStatus(CampaignStatus.SCHEDULED);
        Campaign r = new Campaign();
        r.setStatus(CampaignStatus.RUNNING);
        Campaign expired = new Campaign();
        expired.setStatus(CampaignStatus.PENDING_APPROVAL);
        when(repo.findDueToStart(eq(CampaignStatus.SCHEDULED), any())).thenReturn(List.of(s));
        when(repo.findDueToEnd(eq(java.util.EnumSet.of(CampaignStatus.RUNNING, CampaignStatus.PAUSED)), any())).thenReturn(List.of(r));
        when(repo.findDueToEnd(eq(java.util.EnumSet.of(CampaignStatus.PENDING_APPROVAL)), any())).thenReturn(List.of(expired));
        service.advanceByTime(Instant.now());

        ArgumentCaptor<Object> ev = ArgumentCaptor.forClass(Object.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).publishEvent(ev.capture());
        List<CampaignNotice> notices = ev.getAllValues().stream().map(CampaignNotice.class::cast).toList();
        assertThat(notices).extracting(CampaignNotice::type, CampaignNotice::actor, CampaignNotice::reason).containsExactly(
                tuple(NotificationType.CAMPAIGN_APPROVED, "owner", null),
                tuple(NotificationType.CAMPAIGN_REJECTED, "owner", "Sai nội dung"),
                tuple(NotificationType.CAMPAIGN_STARTED, CampaignService.SYSTEM_ACTOR, null),
                tuple(NotificationType.CAMPAIGN_COMPLETED, CampaignService.SYSTEM_ACTOR, null));
        assertThat(notices.get(0).campaign()).isSameAs(c);
        assertThat(expired.getStatus()).isEqualTo(CampaignStatus.CANCELLED);
    }

    @Test
    @DisplayName("Tự dừng do chạm ngân sách (BR-06.16): Đang chạy → Hoàn thành, lịch sử AUTO_STOP do system kèm số liệu, báo người tạo; "
            + "trạng thái khác không đổi")
    void stopOnBudget() {
        Campaign c = stored(CampaignStatus.RUNNING);
        when(repo.findById(1L)).thenReturn(Optional.of(c));

        assertThat(service.stopOnBudget(1L, java.math.BigDecimal.valueOf(1000), java.math.BigDecimal.valueOf(1000))).isTrue();

        assertThat(c.getStatus()).isEqualTo(CampaignStatus.COMPLETED);
        CampaignJson.HistoryEntry last = c.getHistory().get(c.getHistory().size() - 1);
        assertThat(last.action()).isEqualTo(CampaignService.AUTO_STOP);
        assertThat(last.actor()).isEqualTo(CampaignService.SYSTEM_ACTOR);
        assertThat(last.note()).isEqualTo("Tự dừng do chạm ngân sách tối đa: Đã chi 1.000 ₭, ngân sách tối đa 1.000 ₭");
        verify(events).publishEvent(new CampaignNotice(c, NotificationType.CAMPAIGN_AUTO_STOPPED, CampaignService.SYSTEM_ACTOR,
                last.note()));

        assertThat(service.stopOnBudget(1L, java.math.BigDecimal.TEN, java.math.BigDecimal.ONE)).isFalse();   // đã Hoàn thành
        assertThat(c.getHistory()).filteredOn(h -> CampaignService.AUTO_STOP.equals(h.action())).hasSize(1);
    }

    @Test
    @DisplayName("Từ chối cần lý do; sai trạng thái → 409 INVALID_TRANSITION; sửa khi đang chạy → 409 CAMPAIGN_LOCKED")
    void guards() {
        assertCode(() -> service.reject(5L, 1L, "  ", "owner", false), ErrorCode.VALIDATION_ERROR);
        stored(CampaignStatus.RUNNING);
        assertCode(() -> service.reject(5L, 1L, "nội dung sai", "owner", false), ErrorCode.INVALID_TRANSITION);
        assertCode(() -> service.resume(5L, 1L, "owner", false), ErrorCode.INVALID_TRANSITION);
        assertCode(() -> service.update(5L, 1L, null, false, "owner", false), ErrorCode.CAMPAIGN_LOCKED);
        assertCode(() -> service.delete(5L, 1L, "owner"), ErrorCode.CAMPAIGN_LOCKED);
        assertThat(service.pause(5L, 1L, "owner", false).getStatus()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(service.cancel(5L, 1L, "owner", false).getStatus()).isEqualTo(CampaignStatus.CANCELLED);
        // Đã chạy rồi mới huỷ ⇒ không xoá được (chỉ xoá chiến dịch chưa từng chạy)
        assertThatThrownBy(() -> service.delete(5L, 1L, "owner")).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.CAMPAIGN_LOCKED);
            assertThat(e.getMessageKey()).isEqualTo("error.CAMPAIGN_LOCKED.delete");
        });
        verify(repo, org.mockito.Mockito.never()).delete(org.mockito.ArgumentMatchers.any(Campaign.class));
    }

    @Test
    @DisplayName("Xoá: chỉ chiến dịch chưa từng chạy — Nháp, Bị từ chối, huỷ lúc chờ duyệt / mới lên lịch")
    void deleteOnlyNeverRun() {
        Campaign c = stored(CampaignStatus.DRAFT);
        assertThat(CampaignService.deletable(c)).isTrue();

        c.setStatus(CampaignStatus.PENDING_APPROVAL);
        assertThat(service.cancel(5L, 1L, "owner", false).getStatus()).isEqualTo(CampaignStatus.CANCELLED);
        assertThat(CampaignService.deletable(c)).as("huỷ khi chờ duyệt").isTrue();

        // Duyệt khi lịch tương lai ⇒ SCHEDULED, huỷ trước giờ chạy ⇒ vẫn chưa từng chạy
        Campaign later = new Campaign();
        later.setStatus(CampaignStatus.CANCELLED);
        later.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null, null, null));
        later.setStartAt(Instant.now().plusSeconds(3600));
        later.addHistory("owner", "APPROVE", null);
        later.addHistory("owner", "CANCEL", null);
        assertThat(CampaignService.deletable(later)).isTrue();

        // Duyệt khi lịch NOW ⇒ chạy ngay ⇒ huỷ sau đó không xoá được; job START cũng vậy
        Campaign ranNow = new Campaign();
        ranNow.setStatus(CampaignStatus.CANCELLED);
        ranNow.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        ranNow.addHistory("owner", "APPROVE", null);
        ranNow.addHistory("owner", "CANCEL", null);
        assertThat(CampaignService.deletable(ranNow)).isFalse();
        Campaign started = new Campaign();
        started.setStatus(CampaignStatus.CANCELLED);
        started.addHistory(CampaignService.SYSTEM_ACTOR, "START", null);
        assertThat(CampaignService.deletable(started)).isFalse();

        Campaign done = new Campaign();
        done.setStatus(CampaignStatus.COMPLETED);
        assertThat(CampaignService.deletable(done)).isFalse();

        service.delete(5L, 1L, "owner");
        verify(repo).delete(c);
    }

    @Test
    @DisplayName("Duyệt chiến dịch đã quá endAt ⇒ 409 CAMPAIGN_LOCKED (expired) và chuyển ngay sang Đã huỷ do system (SRS 2.4.2)")
    void approveExpired() {
        Campaign c = stored(CampaignStatus.PENDING_APPROVAL);
        c.setEndAt(Instant.now().minusSeconds(60));
        assertThatThrownBy(() -> service.approve(5L, 1L, "owner", false)).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.CAMPAIGN_LOCKED);
            assertThat(e.getMessageKey()).isEqualTo("error.CAMPAIGN_LOCKED.expired");
        });
        assertThat(c.getStatus()).isEqualTo(CampaignStatus.CANCELLED);
        CampaignJson.HistoryEntry last = c.getHistory().get(c.getHistory().size() - 1);
        assertThat(last.action()).isEqualTo("CANCEL");
        assertThat(last.actor()).isEqualTo("system");
    }

    @Test
    @DisplayName("Tiếp tục chiến dịch Tạm dừng đã hết lịch ⇒ 409 CAMPAIGN_LOCKED (resumeExpired) và chuyển ngay sang Hoàn thành; "
            + "còn lịch thì chạy lại (SRS 2.4.2)")
    void resumeExpired() {
        Campaign live = stored(CampaignStatus.PAUSED);
        live.setEndAt(Instant.now().plusSeconds(3600));
        service.resume(5L, 1L, "owner", false);
        assertThat(live.getStatus()).isEqualTo(CampaignStatus.RUNNING);

        Campaign c = stored(CampaignStatus.PAUSED);
        c.setEndAt(Instant.now().minusSeconds(60));
        assertThatThrownBy(() -> service.resume(5L, 1L, "owner", false)).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.CAMPAIGN_LOCKED);
            assertThat(e.getMessageKey()).isEqualTo("error.CAMPAIGN_LOCKED.resumeExpired");
        });
        assertThat(c.getStatus()).isEqualTo(CampaignStatus.COMPLETED);
        CampaignJson.HistoryEntry last = c.getHistory().get(c.getHistory().size() - 1);
        assertThat(last.action()).isEqualTo("COMPLETE");
        assertThat(last.actor()).isEqualTo("system");
    }

    @Test
    @DisplayName("Vòng đời theo giờ: SCHEDULED tới giờ → RUNNING; RUNNING / PAUSED quá hạn → COMPLETED; "
            + "chờ duyệt quá hạn → CANCELLED (actor system)")
    void advanceByTime() {
        Campaign s = new Campaign();
        s.setStatus(CampaignStatus.SCHEDULED);
        Campaign r = new Campaign();
        r.setStatus(CampaignStatus.RUNNING);
        Campaign p = new Campaign();
        p.setStatus(CampaignStatus.PAUSED);
        Campaign pending = new Campaign();
        pending.setStatus(CampaignStatus.PENDING_APPROVAL);
        when(repo.findDueToStart(org.mockito.ArgumentMatchers.eq(CampaignStatus.SCHEDULED), org.mockito.ArgumentMatchers.any())).thenReturn(List.of(s));
        when(repo.findDueToEnd(org.mockito.ArgumentMatchers.eq(java.util.EnumSet.of(CampaignStatus.RUNNING, CampaignStatus.PAUSED)),
                org.mockito.ArgumentMatchers.any())).thenReturn(List.of(r, p));
        when(repo.findDueToEnd(org.mockito.ArgumentMatchers.eq(java.util.EnumSet.of(CampaignStatus.PENDING_APPROVAL)),
                org.mockito.ArgumentMatchers.any())).thenReturn(List.of(pending));
        assertThat(service.advanceByTime(Instant.now())).isEqualTo(4);
        assertThat(s.getStatus()).isEqualTo(CampaignStatus.RUNNING);
        assertThat(r.getStatus()).isEqualTo(CampaignStatus.COMPLETED);
        assertThat(r.getHistory().get(0).actor()).isEqualTo(CampaignService.SYSTEM_ACTOR);
        assertThat(p.getStatus()).as("tạm dừng mà hết lịch chạy").isEqualTo(CampaignStatus.COMPLETED);
        assertThat(p.getHistory().get(0).action()).isEqualTo("COMPLETE");
        assertThat(pending.getStatus()).as("chờ duyệt mà hết hạn").isEqualTo(CampaignStatus.CANCELLED);
        assertThat(pending.getHistory().get(0).actor()).isEqualTo(CampaignService.SYSTEM_ACTOR);
        assertThat(pending.getHistory().get(0).action()).isEqualTo("CANCEL");
        assertThat(CampaignService.deletable(pending)).as("chưa từng chạy").isTrue();
    }

    @Test
    @DisplayName("Chi phí = Σ nhóm không đối chứng: target × % × Σ đơn giá")
    void cost() {
        BigDecimal cost = CampaignCostCalculator.expectedCost(1000,
                List.of(group(90, false, ActionType.NOTIFICATION_SMS, ActionType.ADD_DATA), group(10, true, ActionType.NOTIFICATION_SMS)),
                Map.of(ActionType.NOTIFICATION_SMS, new BigDecimal("150"), ActionType.ADD_DATA, new BigDecimal("1000")));
        assertThat(cost).isEqualByComparingTo("1035000");
    }

    @Test
    @DisplayName("Chuẩn bị bắn thử: số chuẩn hoá, bỏ trùng; nội dung đang soạn chỉ lấy hành động nhắn tin của nhóm không đối chứng")
    void testSendPlanFromDraft() {
        when(whitelist.notAllowed(any())).thenReturn(List.of());
        CampaignService.TestSendPlan plan = service.testSendPlan(5L, null, List.of("2055551234", "02055551235", "8562055551234"),
                List.of(group(90, false, ActionType.NOTIFICATION_SMS, ActionType.ADD_DATA, ActionType.NOTIFICATION_USSD),
                        group(10, true, ActionType.NOTIFICATION_WHATSAPP)));
        assertThat(plan.isdns()).containsExactly("8562055551234", "8562055551235");
        assertThat(plan.actions()).extracting(CampaignJson.CampaignAction::type)
                .containsExactly(ActionType.NOTIFICATION_SMS, ActionType.NOTIFICATION_USSD);
        verify(repo, never()).findInWorkspace(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    @DisplayName("Chuẩn bị bắn thử: không gửi nội dung đang soạn → lấy hành động của chiến dịch đã lưu; không có gì → rỗng")
    void testSendPlanFromStored() {
        when(whitelist.notAllowed(any())).thenReturn(List.of());
        Campaign c = stored(CampaignStatus.DRAFT);
        c.setActionGroups(List.of(smsGroup("Unitel")));
        when(repo.findInWorkspace(1L, 5L)).thenReturn(Optional.of(c));
        assertThat(service.testSendPlan(5L, 1L, List.of("2055551234"), null).actions())
                .extracting(CampaignJson.CampaignAction::senderId).containsExactly("Unitel");
        assertThat(service.testSendPlan(5L, null, List.of("2055551234"), null).actions()).isEmpty();
    }

    @Test
    @DisplayName("Bắn thử có số ngoài whitelist hoặc sai định dạng (SRS BR-06.17) → 400 TEST_ISDN_NOT_ALLOWED, không gửi số nào")
    void testSendBlockedOutsideWhitelist() {
        when(whitelist.notAllowed(List.of("2055551234", "2055559999", "xyz"))).thenReturn(List.of("2055559999", "xyz"));
        assertThatThrownBy(() -> service.testSendPlan(5L, null, List.of("2055551234", "2055559999", "xyz"), null))
                .isInstanceOf(UniCampaignException.class)
                .satisfies(e -> {
                    UniCampaignException u = (UniCampaignException) e;
                    assertThat(u.getCode()).isEqualTo(ErrorCode.TEST_ISDN_NOT_ALLOWED);
                    assertThat(u.getMessage()).contains("2055559999, xyz").doesNotContain("2055551234");
                });
    }

    // ───────────── QA DEV-004: tên chiến dịch không trùng trong workspace ─────────────

    @Test
    @DisplayName("Tạo chiến dịch trùng tên (không phân biệt hoa thường) → 409 CAMPAIGN_NAME_DUPLICATE")
    void createDuplicateName() {
        readySegment(100);
        when(repo.existsName(5L, "Ưu đãi Tết")).thenReturn(true);
        assertCode(() -> service.create(5L, cmd(" Ưu đãi Tết ", null, null, null, null, null, List.of()), false, "admin"),
                ErrorCode.CAMPAIGN_NAME_DUPLICATE);
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("Sửa giữ nguyên tên (chỉ khác hoa thường) → không kiểm trùng, kể cả dữ liệu cũ đã trùng")
    void updateKeepingNameIsAllowed() {
        readySegment(100);
        Campaign c = stored(CampaignStatus.DRAFT);
        c.setName("Ưu đãi Tết");
        lenient().when(repo.existsName(anyLong(), anyString())).thenReturn(true);

        Campaign saved = service.update(5L, 1L, cmd("ưu đãi tết", null, null, null, null, null, List.of()), false, "admin", false);

        assertThat(saved.getName()).isEqualTo("ưu đãi tết");
        verify(repo, never()).existsName(anyLong(), anyString());
    }

    @Test
    @DisplayName("Sửa sang tên đã có trong workspace → 409 CAMPAIGN_NAME_DUPLICATE")
    void updateToDuplicateName() {
        readySegment(100);
        stored(CampaignStatus.DRAFT).setName("Cũ");
        when(repo.existsName(5L, "Khuyến mãi")).thenReturn(true);
        assertCode(() -> service.update(5L, 1L, cmd("Khuyến mãi", null, null, null, null, null, List.of()), false, "admin", false),
                ErrorCode.CAMPAIGN_NAME_DUPLICATE);
    }

    @Test
    @DisplayName("Nhân bản 2 lần: 'X (bản sao)' rồi 'X (bản sao 2)'; tên dài bị cắt nhưng giữ hậu tố, ≤ 255 ký tự")
    void duplicateNames() {
        Campaign src = stored(CampaignStatus.RUNNING);
        src.setName("X");
        when(repo.nextCodeNumber()).thenReturn(8L);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(repo.existsName(5L, "X (bản sao)")).thenReturn(false);
        assertThat(service.duplicate(5L, 1L, "admin").getName()).isEqualTo("X (bản sao)");

        when(repo.existsName(5L, "X (bản sao)")).thenReturn(true);
        when(repo.existsName(5L, "X (bản sao 2)")).thenReturn(false);
        assertThat(service.duplicate(5L, 1L, "admin").getName()).isEqualTo("X (bản sao 2)");

        String longName = "a".repeat(255);
        String copy = service.copyName(5L, longName);
        assertThat(copy).hasSize(255).endsWith(" (bản sao)");
    }

    @Test
    @DisplayName("Chạy lại (BR-08.8): Nháp mới '(chạy lại)' dùng tệp thuê bao gửi lỗi, giữ hành động, ghi RERUN_OF và lịch sử "
            + "RERUN ở chiến dịch gốc; chế độ thử giới hạn theo số thuê bao lỗi")
    void saveRerun() {
        Campaign src = stored(CampaignStatus.COMPLETED);
        src.setName("Khuyến mãi");
        src.setMode(CampaignMode.TEST);
        src.setTestLimit(500);
        when(repo.nextCodeNumber()).thenReturn(9L);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        Segment failed = segment(SegmentStatus.READY, 37);
        failed.setId(77L);

        Campaign c = service.saveRerun(src, failed, 37, "admin");

        assertThat(c.getStatus()).isEqualTo(CampaignStatus.DRAFT);
        assertThat(c.getName()).isEqualTo("Khuyến mãi (chạy lại)");
        assertThat(c.getSegment()).isSameAs(failed);
        assertThat(c.getRerunOfId()).isEqualTo(1L);
        assertThat(c.getTestLimit()).isEqualTo(37);
        assertThat(c.getActionGroups()).hasSize(2);
        assertThat(src.getHistory().get(src.getHistory().size() - 1).action()).isEqualTo(CampaignService.RERUN);
    }

    // ───────────── Lưu nháp chỉ cần tên (user 2026-12-22) ─────────────

    @Test
    @DisplayName("Nháp chỉ có tên ≥ 3 ký tự (không tệp, không hành động) → lưu được; gửi duyệt → 400 liệt kê các mục còn thiếu")
    void draftNeedsOnlyName() {
        readySegment(0);
        CampaignCommand bare = new CampaignCommand("Khuyến mãi Tết", null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);

        Campaign c = service.create(5L, bare, false, "a");

        assertThat(c.getStatus()).isEqualTo(CampaignStatus.DRAFT);
        assertThat(c.getSegment()).isNull();
        assertThat(c.getActionGroups()).isEmpty();
        assertThatThrownBy(() -> service.create(5L, bare, true, "a"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::messageKey)
                        .contains("error.validation.campaignSegment", "error.validation.campaignNoAction"));
    }

    @Test
    @DisplayName("Tên dưới 3 ký tự (sau khi bỏ khoảng trắng) → 400 field name nameMin, kể cả lưu nháp")
    void draftNameMinLength() {
        readySegment(0);
        for (String n : new String[]{"ab", "  ab  ", "\uD83D\uDE00\uD83D\uDE00"}) {
            CampaignCommand cmd = new CampaignCommand(n, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> service.create(5L, cmd, false, "a"))
                    .as(n)
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                            .extracting(FieldViolation::field, FieldViolation::messageKey)
                            .containsExactly(tuple("name", "error.validation.nameMin")));
        }
        CampaignCommand ok = new CampaignCommand(" abc ", null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null);
        assertThat(service.create(5L, ok, false, "a").getName()).isEqualTo("abc");
    }

    // ───────────── QA DEV-005: giới hạn số KH chạy thử ─────────────

    @Test
    @DisplayName("TEST: nháp lưu được khi chưa nhập testLimit, gửi duyệt thì bắt buộc; nhập ngoài 1..1000 → 400 ngay khi lưu")
    void testLimitRequiredAndBounded() {
        readySegment(100);
        Campaign draft = service.create(5L, cmd("T1_", CampaignMode.TEST, null, null, null, null, List.of()), false, "a");
        assertThat(draft.getStatus()).isEqualTo(CampaignStatus.DRAFT);
        assertThat(draft.getTestLimit()).isNull();
        assertThatThrownBy(() -> service.create(5L, cmd("T1b", CampaignMode.TEST, null, null, null, null,
                List.of(group(100, false, ActionType.ADD_DATA))), true, "a"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::field).contains("testLimit"));
        assertFields(() -> service.create(5L, cmd("T1_", CampaignMode.TEST, null, 0, null, null, List.of()), false, "a"),
                "testLimit");
        assertFields(() -> service.create(5L, cmd("T1_", CampaignMode.TEST, null, 1001, null, null, List.of()), false, "a"),
                "testLimit");
    }

    @Test
    @DisplayName("Trần testLimit theo cấu hình hệ thống (V27): trần 5000 nhận 3000; trần 200 từ chối 300, báo đúng trần mới")
    void testLimitFollowsConfiguredMax() {
        readySegment(10_000);
        when(settings.testModeMaxCustomers()).thenReturn(5000);
        Campaign c = service.create(5L, cmd("T3_", CampaignMode.TEST, null, 3000, null, null, List.of()), false, "a");
        assertThat(c.getTestLimit()).isEqualTo(3000);
        assertThat(c.getTargetCount()).isEqualTo(3000);

        when(settings.testModeMaxCustomers()).thenReturn(200);
        assertThatThrownBy(() -> service.create(5L, cmd("T4_", CampaignMode.TEST, null, 300, null, null, List.of()), false, "a"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .singleElement().satisfies(v -> {
                            assertThat(v.field()).isEqualTo("testLimit");
                            assertThat(v.args()).containsExactly(200);
                        }));
    }

    @Test
    @DisplayName("TEST testLimit 300, tệp 5000 thuê bao → targetCount 300, chi phí tính trên 300; nhân bản giữ testLimit")
    void testLimitDrivesTargetAndCost() {
        readySegment(5000);
        PriceQuoteItem sms = new PriceQuoteItem();
        sms.setActionType(ActionType.NOTIFICATION_SMS);
        sms.setUnitPrice(new BigDecimal("100"));
        PriceQuote quote = new PriceQuote();
        quote.setItems(List.of(sms));
        when(priceQuotes.active()).thenReturn(Optional.of(quote));

        Campaign c = service.create(5L, cmd("T2_", CampaignMode.TEST, null, 300, null, null,
                List.of(smsGroup("118"))), false, "admin");

        assertThat(c.getTestLimit()).isEqualTo(300);
        assertThat(c.getTargetCount()).isEqualTo(300);
        assertThat(c.getExpectedCost()).isEqualByComparingTo("30000");

        c.setId(1L);
        c.setStatus(CampaignStatus.DRAFT);
        when(repo.findInWorkspace(1L, 5L)).thenReturn(Optional.of(c));
        assertThat(service.duplicate(5L, 1L, "admin").getTestLimit()).isEqualTo(300);
    }

    @Test
    @DisplayName("Lưu: chi phí dự kiến tính ở BE (SMS 200 ký tự = 2 tin, lặp 3 ngày, phí theo thời hạn), budgetExpected theo BE")
    void costOnSave() {
        readySegment(1000);
        PriceQuoteItem sms = new PriceQuoteItem();
        sms.setActionType(ActionType.NOTIFICATION_SMS);
        sms.setUnitPrice(new BigDecimal("100"));
        sms.setTimePrice(new BigDecimal("50"));
        sms.setTimePricePercentage(false);
        PriceQuote quote = new PriceQuote();
        quote.setId(3L);
        quote.setName("Bảng giá 2027");
        quote.setItems(List.of(sms));
        when(priceQuotes.active()).thenReturn(Optional.of(quote));
        ActionGroup g = new ActionGroup("g", "Nhóm A", 100, false, GroupMode.SEQUENTIAL,
                List.of(new CampaignAction("a", ActionType.NOTIFICATION_SMS, 0, "118", null, "x".repeat(200), null, null, null, null, null, null)));
        CampaignSchedule daily = new CampaignSchedule(ScheduleType.RECURRING, "2027-01-01T08:00:00+07:00",
                "2027-01-03T10:00:00+07:00", null, null, null, null, null, false,
                List.of(new ScheduleFrame(RecurUnit.DAY, 1, "09:00", null, null, null, null, null, null)));
        CampaignCommand cmd = new CampaignCommand("Chi phí", null, CampaignMode.OFFICIAL, null, null, 9L, null, null, null,
                List.of(g), daily, null, new BigDecimal("1"), null, null, null, null, null);

        Campaign c = service.create(5L, cmd, false, "admin");

        // 1000 × (100 × 2 tin × 3 kỳ) + 50 = 600 050; FE gửi budget.expected = 1 bị bỏ qua
        assertThat(c.getExpectedCost()).isEqualByComparingTo("600050");
        assertThat(c.getBudgetExpected()).isEqualByComparingTo("600050");

        CampaignCostCalculator.CostEstimate est = service.estimate(5L, new CampaignService.CostQuery(9L, CampaignMode.OFFICIAL, null,
                null, List.of(g), daily, null, null));
        assertThat(est.total()).as("xem trước = lúc lưu").isEqualByComparingTo("600050");
        assertThat(est.runs()).isEqualTo(3);
        assertThat(est.priceQuoteName()).isEqualTo("Bảng giá 2027");
    }

    @Test
    @DisplayName("Ngân sách tối đa: âm → 400 khi lưu; > 0 mà nhỏ hơn chi phí dự kiến → 400 khi gửi duyệt; 0 / trống không chặn")
    void budgetMax() {
        readySegment(1000);
        CampaignCommand neg = new CampaignCommand("Âm_", null, CampaignMode.OFFICIAL, null, null, 9L, null, null, null,
                List.of(), null, null, null, new BigDecimal("-1"), null, null, null, null);
        assertFields(() -> service.create(5L, neg, false, "a"), "budget.max");

        Campaign c = new Campaign();
        c.setExpectedCost(new BigDecimal("5000"));
        c.setBudgetMax(new BigDecimal("4999"));
        List<FieldViolation> errors = new java.util.ArrayList<>();
        CampaignService.validateBudget(c, errors);
        assertThat(errors).extracting(FieldViolation::messageKey).containsExactly("error.validation.budgetMax");
        assertThat(errors.get(0).field()).isEqualTo("budget.max");
        assertThat(errors.get(0).args()).containsExactly("4999", "5000");
        for (String ok : new String[]{"5000", "0"}) {
            c.setBudgetMax(new BigDecimal(ok));
            List<FieldViolation> none = new java.util.ArrayList<>();
            CampaignService.validateBudget(c, none);
            assertThat(none).as(ok).isEmpty();
        }
        c.setBudgetMax(null);
        List<FieldViolation> none = new java.util.ArrayList<>();
        CampaignService.validateBudget(c, none);
        assertThat(none).isEmpty();
    }

    @Test
    @DisplayName("OFFICIAL bỏ qua testLimit gửi lên (lưu null), target = toàn bộ tệp")
    void officialIgnoresTestLimit() {
        readySegment(5000);
        Campaign c = service.create(5L, cmd("O1_", CampaignMode.OFFICIAL, null, 50, null, null, List.of()), false, "a");
        assertThat(c.getTestLimit()).isNull();
        assertThat(c.getTargetCount()).isEqualTo(5000);
    }

    // ───────────── QA DEV-006: template chiến dịch sự kiện ─────────────

    @Test
    @DisplayName("EVENT thiếu template: nháp lưu được, gửi duyệt → 400 field eventTemplate; có template thì lưu riêng, mô tả độc lập")
    void eventTemplate() {
        readySegment(100);
        Campaign draft = service.create(5L, cmd("E1_", null, CampaignType.EVENT, null, null, "mô tả", List.of()), false, "a");
        assertThat(draft.getType()).isEqualTo(CampaignType.EVENT);
        assertThat(draft.getEventTemplate()).isNull();
        assertThatThrownBy(() -> service.create(5L, cmd("E1b", null, CampaignType.EVENT, null, null, "mô tả",
                List.of(group(100, false, ActionType.ADD_DATA))), true, "a"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::field).contains("eventTemplate"));

        Campaign c = service.create(5L, cmd("E2_", null, CampaignType.EVENT, null, EventTemplate.BIRTHDAY, " Chúc mừng ",
                List.of()), false, "a");
        assertThat(c.getEventTemplate()).isEqualTo("BIRTHDAY");
        assertThat(c.getDescription()).isEqualTo("Chúc mừng");

        Campaign s = service.create(5L, cmd("S1_", null, CampaignType.STATIC, null, EventTemplate.BIRTHDAY, "x", List.of()),
                false, "a");
        assertThat(s.getEventTemplate()).isNull();
    }

    // ───────────── QA DEV-014 + cấu hình từng đầu số (V7): đầu số khi gửi duyệt ─────────────

    /** Đầu số trong danh mục; {@code workspaceIds} rỗng = mọi workspace; kênh mặc định SMS (V19: một bản ghi một kênh). */
    private static SenderNumber sender(String code, boolean enabled, Set<Long> workspaceIds, Channel... channel) {
        SenderNumber s = new SenderNumber();
        s.setCode(code);
        s.setEnabled(enabled);
        s.setAllWorkspaces(workspaceIds.isEmpty());
        s.setWorkspaceIds(new java.util.HashSet<>(workspaceIds));
        s.setChannel(channel.length == 0 ? Channel.SMS : channel[0]);
        return s;
    }

    @Test
    @DisplayName("Gửi duyệt: SMS thiếu đầu số → 400 field actionGroups[0].actions[0].senderId (Chưa chọn đầu số gửi)")
    void submitRequiresSender() {
        readySegment(100);
        when(senderRepo.findAll()).thenReturn(List.of(sender("118", true, Set.of())));
        assertThatThrownBy(() -> service.create(5L, cmd("S2_", null, null, null, null, null, List.of(smsGroup("  "))), true, "a"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::field, FieldViolation::messageKey)
                        .containsExactly(org.assertj.core.groups.Tuple.tuple("actionGroups[0].actions[0].senderId",
                                "error.validation.senderRequired")));
    }

    @Test
    @DisplayName("Gửi duyệt: đầu số không có / đã tắt / workspace không được dùng / không phải kênh SMS → 400 senderUnavailable")
    void submitRejectsUnusableSender() {
        readySegment(100);
        when(senderRepo.findAll()).thenReturn(List.of(
                sender("118", true, Set.of()),
                sender("OFF", false, Set.of()),
                sender("OTHERWS", true, Set.of(9L)),
                sender("USSDONLY", true, Set.of(), Channel.USSD),
                // cùng mã ở hai kênh: bản ghi SMS tắt thì hành động SMS không dùng được dù bản ghi USSD đang bật
                sender("DUAL", false, Set.of(), Channel.SMS),
                sender("DUAL", true, Set.of(), Channel.USSD)));
        for (String code : List.of("209", "off", "OTHERWS", "USSDONLY", "dual")) {
            assertThatThrownBy(() -> service.create(5L, cmd("S3_" + code, null, null, null, null, null, List.of(smsGroup(code))), true, "a"))
                    .as(code)
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                            .extracting(FieldViolation::messageKey).containsExactly("error.validation.senderUnavailable"));
        }
    }

    @Test
    @DisplayName("Đầu số chỉ mở cho một số workspace: đúng workspace thì gửi duyệt được")
    void scopedSenderAllowedForItsWorkspace() {
        readySegment(100);
        when(senderRepo.findAll()).thenReturn(List.of(sender("BSD_ONLY", true, Set.of(5L))));
        assertThat(service.create(5L, cmd("S6_", null, null, null, null, null, List.of(smsGroup("bsd_only"))), true, "a")
                .getStatus()).isEqualTo(CampaignStatus.PENDING_APPROVAL);
    }

    @Test
    @DisplayName("Chiến dịch chưa kết thúc dùng đầu số ở cùng kênh (không phân biệt hoa thường) → liệt kê mã, sắp xếp; kênh khác / đã huỷ / hoàn thành bỏ qua")
    void codesUsingSender() {
        java.util.function.BiFunction<String, String, Campaign> campaign = (code, sender) -> {
            Campaign c = new Campaign();
            c.setCode(code);
            c.setActionGroups(List.of(smsGroup(sender)));
            return c;
        };
        when(repo.findByStatusIn(CampaignService.NOT_FINISHED)).thenReturn(List.of(
                campaign.apply("CP00002", "unitel"), campaign.apply("CP00001", "UNITEL"), campaign.apply("CP00003", "118")));

        assertThat(service.codesUsingSender("UNITEL", Channel.SMS)).containsExactly("CP00001", "CP00002");
        assertThat(service.codesUsingSender("UNITEL", Channel.USSD)).as("hành động SMS không dùng bản ghi USSD").isEmpty();
        assertThat(CampaignService.NOT_FINISHED).doesNotContain(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED)
                .contains(CampaignStatus.DRAFT, CampaignStatus.REJECTED, CampaignStatus.RUNNING);
    }

    @Test
    @DisplayName("Gửi duyệt với đầu số đang bật (không phân biệt hoa thường) → PENDING_APPROVAL; lưu nháp thiếu đầu số vẫn được")
    void validSenderAndDraftWithoutSender() {
        readySegment(100);
        when(senderRepo.findAll()).thenReturn(List.of(sender("UNITEL", true, Set.of())));
        assertThat(service.create(5L, cmd("S4_", null, null, null, null, null, List.of(smsGroup("unitel"))), true, "a")
                .getStatus()).isEqualTo(CampaignStatus.PENDING_APPROVAL);

        assertThat(service.create(5L, cmd("S5_", null, null, null, null, null, List.of(smsGroup(null))), false, "a")
                .getStatus()).isEqualTo(CampaignStatus.DRAFT);
    }

    // ───────────── Hành trình: hạn dùng, điều kiện gửi, điều kiện đạt ─────────────

    static SegmentCondition cond(String field, ConditionOperator op, String value, ConditionJoin join) {
        return new SegmentCondition(field, op, value, null, join);
    }

    static CampaignAction action(String id, ActionType type, int delayMinutes, Integer validityDays, List<SegmentCondition> conds) {
        boolean sms = type == ActionType.NOTIFICATION_SMS;
        return new CampaignAction(id, type, delayMinutes, sms ? "Unitel" : null, null, sms ? "nội dung" : null, null,
                sms ? null : BigDecimal.valueOf(500), null, validityDays, conds, null);
    }

    @Test
    @DisplayName("Lưu: hạn dùng chỉ giữ cho tặng data / SMS / phút gọi / tiền KM; điều kiện gửi và điều kiện đạt null → rỗng")
    void normalizesJourneyFields() {
        readySegment(100);
        List<CampaignAction> actions = List.of(
                action("d", ActionType.ADD_DATA, 0, 3, null),
                action("s", ActionType.NOTIFICATION_SMS, 10080, 7,
                        List.of(cond("g_volume", ConditionOperator.EQ, "0", ConditionJoin.AND))));
        CampaignCommand cmd = new CampaignCommand("Hành trình", null, null, null, null, 9L, null, null, null,
                List.of(new ActionGroup("g", "Nhóm B", 100, false, GroupMode.SEQUENTIAL, actions)), null,
                new CampaignGoal(GoalMode.AUTO_OCS, "đăng ký 10K6S", 30, true, null, null, null),
                null, null, null, null, null, null);

        Campaign c = service.create(5L, cmd, false, "a");

        List<CampaignAction> saved = c.getActionGroups().get(0).actions();
        assertThat(saved.get(0).validityDays()).isEqualTo(3);
        assertThat(saved.get(0).sendConditions()).isEmpty();
        assertThat(saved.get(1).validityDays()).isNull();                   // SMS không có hạn dùng
        assertThat(saved.get(1).sendConditions()).hasSize(1);
        assertThat(c.getGoal().conditions()).isEmpty();
        assertThat(service.create(5L, cmd("Không mục tiêu", null, null, null, null, null, List.of(smsGroup("Unitel"))), false, "a")
                .getGoal()).isEqualTo(new CampaignGoal(GoalMode.NONE, null, 7, false, null, List.of(), null));
    }

    @Test
    @DisplayName("Lưu nháp: quá 20 điều kiện gửi / điều kiện đạt → 400; điều kiện chưa đúng cú pháp vẫn lưu nháp được")
    void conditionCountOnSave() {
        readySegment(100);
        List<SegmentCondition> many = java.util.Collections.nCopies(21, cond("g_volume", ConditionOperator.EQ, "0", ConditionJoin.AND));
        CampaignCommand tooMany = new CampaignCommand("N_x", null, null, null, null, 9L, null, null, null,
                List.of(new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(action("s", ActionType.NOTIFICATION_SMS, 0, null, many)))),
                null, new CampaignGoal(GoalMode.AUTO_OCS, null, 30, true, null, many, null), null, null, null, null, null, null);
        assertFields(() -> service.create(5L, tooMany, false, "a"), "actionGroups[0].actions[0].sendConditions", "goal.conditions");

        CampaignCommand draft = new CampaignCommand("Nháp", null, null, null, null, 9L, null, null, null,
                List.of(new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(action("s", ActionType.NOTIFICATION_SMS, 0, null,
                        List.of(cond("g_volume", ConditionOperator.GT, "", ConditionJoin.AND)))))),
                null, null, null, null, null, null, null, null);
        assertThat(service.create(5L, draft, false, "a").getStatus()).isEqualTo(CampaignStatus.DRAFT);
    }

    @Test
    @DisplayName("Gửi duyệt: mã chưa gắn link → unknownParam; văn bản link sai / trùng, URL sai → lỗi từng link; nhóm đối chứng bỏ qua")
    void submitRejectsUnknownParams() {
        Campaign c = new Campaign();
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        c.setActionGroups(List.of(
                new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(
                        new CampaignAction("s", ActionType.NOTIFICATION_SMS, 0, "Unitel", null,
                                "Chào {{name}}, bấm {{Xem ưu đãi}} hoặc {{Xem}} {{name}}", null, null, null, null, null,
                                List.of(new TrackingLink("Xem ưu đãi", "https://unitel.la/km"))),
                        new CampaignAction("e", ActionType.NOTIFICATION_SMS, 0, "Unitel", null,
                                "Ưu đãi {{promo}}, xem {{ promo }}", null, null, null, null, null,
                                List.of(new TrackingLink("promo", "unitel.la/km"), new TrackingLink("promo", "https://a.la"),
                                        new TrackingLink("a{b}", "https://b.la"))))),
                new ActionGroup("c", "Đối chứng", 0, true, GroupMode.SEQUENTIAL, List.of(
                        new CampaignAction("x", ActionType.NOTIFICATION_SMS, 0, "Unitel", null, "{{khong_co}}", null, null, null, null, null, null)))));

        assertThatThrownBy(() -> CampaignService.validateForSubmit(c, (code, channel) -> true, 1000))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(e.getErrors()).extracting(FieldViolation::field, FieldViolation::messageKey).containsExactly(
                            tuple("actionGroups[0].actions[0].content", "error.validation.unknownParam"),
                            tuple("actionGroups[0].actions[1].trackingLinks[0].url", "error.validation.trackingLink"),
                            tuple("actionGroups[0].actions[1].trackingLinks[1].text", "error.validation.trackingLinkDuplicate"),
                            tuple("actionGroups[0].actions[1].trackingLinks[2].text", "error.validation.trackingLinkText"));
                    assertThat(e.getErrors().get(0).args()).containsExactly("{{name}}, {{Xem}}");
                    assertThat(e.getErrors().get(1).args()).containsExactly("promo");
                    assertThat(e.getErrors().get(2).args()).containsExactly("promo");
                });
    }

    @Test
    @DisplayName("Gửi duyệt: mọi mã trong tiêu đề / nội dung khớp văn bản của một link → hợp lệ; link chưa dùng vẫn được")
    void submitAcceptsTrackingLinks() {
        Campaign c = new Campaign();
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        c.setActionGroups(List.of(new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(
                new CampaignAction("s", ActionType.NOTIFICATION_SMS, 0, "Unitel", null,
                        "Ưu đãi tháng 12: {{mtung}} và {{ Xem ưu đãi }}", null, null, null, null, null,
                        List.of(new TrackingLink("mtung", "https://abc.xyz"), new TrackingLink("Xem ưu đãi", "http://u.la/a?x=1"),
                                new TrackingLink("chưa dùng", "https://c.la"))),
                new CampaignAction("e", ActionType.NOTIFICATION_SMS, 0, "Unitel", null, "Không có mã", null, null, null, null, null, null)))));
        CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);
    }

    @Test
    @DisplayName("Lưu: link tracking chỉ giữ cho SMS và được trim; quá 10 link → 400")
    void normalizesTrackingLinks() {
        ActionGroup g = CampaignService.normalizeGroup(new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(
                new CampaignAction("s", ActionType.NOTIFICATION_SMS, 0, "Unitel", null, "{{link}}", null, null, null, null, null,
                        java.util.Arrays.asList(new TrackingLink(" link ", " https://abc.xyz "), null)),
                new CampaignAction("u", ActionType.NOTIFICATION_USSD, 0, null, null, "{{link}}", null, null, null, null, null,
                        List.of(new TrackingLink("link", "https://abc.xyz"))))));
        assertThat(g.actions().get(0).trackingLinks()).containsExactly(new TrackingLink("link", "https://abc.xyz"));
        assertThat(g.actions().get(1).trackingLinks()).isEmpty();
    }

    @Test
    @DisplayName("Gửi duyệt: số lượng quà CGGW phải là số nguyên 1..999999 (số lẻ, 1 000 000, trống → 400); Cộng tiền U-Money không áp quy tắc này")
    void submitValidatesGiftAmount() {
        Campaign c = new Campaign();
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        c.setActionGroups(List.of(new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(
                new CampaignAction("d", ActionType.ADD_DATA, 0, null, null, null, null, new BigDecimal("1.5"), null, 7, null, null),
                new CampaignAction("s", ActionType.ADD_SMS, 0, null, null, null, null, new BigDecimal("1000000"), null, 7, null, null),
                new CampaignAction("m", ActionType.ADD_MONEY, 0, null, null, null, null, null, null, null, null, null),
                new CampaignAction("k", ActionType.ADD_PROMOTION, 0, null, null, null, null, new BigDecimal("999999"), null, 7, null, null),
                new CampaignAction("u", ActionType.TOP_UP, 0, null, null, null, null, new BigDecimal("2.5"), null, null, null, null)))));

        assertFields(() -> CampaignService.validateForSubmit(c, (code, channel) -> true, 1000),
                "actionGroups[0].actions[0].amount",
                "actionGroups[0].actions[1].amount",
                "actionGroups[0].actions[2].amount");
    }

    @Test
    @DisplayName("Gửi duyệt: hạn dùng ngoài 1..3650, điều kiện gửi sai thuộc tính / phép so sánh, điều kiện đạt thiếu giá trị → 400 từng trường")
    void submitValidatesJourney() {
        Campaign c = new Campaign();
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        c.setActionGroups(List.of(new ActionGroup("g", "A", 100, false, GroupMode.SEQUENTIAL, List.of(
                action("d", ActionType.ADD_DATA, 0, 0, List.of(cond("khong_co", ConditionOperator.EQ, "1", ConditionJoin.AND))),
                action("s", ActionType.NOTIFICATION_SMS, 10080, null,
                        List.of(cond("vas_registered", ConditionOperator.GT, "10K6S", ConditionJoin.AND)))))));
        c.setGoal(new CampaignGoal(GoalMode.AUTO_OCS, null, 30, true, null,
                List.of(cond("g_volume", ConditionOperator.GT, "", ConditionJoin.AND)), null));

        assertFields(() -> CampaignService.validateForSubmit(c, (code, channel) -> true, 1000),
                "actionGroups[0].actions[0].validityDays",
                "actionGroups[0].actions[0].sendConditions[0].field",
                "actionGroups[0].actions[1].sendConditions[0].operator",
                "goal.conditions[0].value");
    }

    static final Instant START = Instant.parse("2026-12-20T02:00:00Z");
    static final Instant END = Instant.parse("2026-12-31T13:00:00Z");

    static CampaignSchedule recurring(Boolean advanced, List<ScheduleFrame> frames) {
        return new CampaignSchedule(ScheduleType.RECURRING, START.toString(), END.toString(), null, null, null, null, null,
                advanced, frames);
    }

    static Campaign submittableRecurring(CampaignSchedule schedule, Instant endAt) {
        Campaign c = new Campaign();
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setActionGroups(List.of(group(100, false, ActionType.ADD_DATA)));
        c.setSchedule(schedule);
        c.setStartAt(START);
        c.setEndAt(endAt);
        return c;
    }

    @Test
    @DisplayName("Gửi duyệt lịch theo chu kỳ thiếu thời gian kết thúc và không có khung thời gian → 400 schedule.endAt, schedule.frames")
    void recurringNeedsEndAndFrame() {
        Campaign c = submittableRecurring(recurring(false, List.of()), null);
        assertFields(() -> CampaignService.validateForSubmit(c, (code, channel) -> true, 1000), "schedule.endAt", "schedule.frames");
    }

    @Test
    @DisplayName("Cài đặt nâng cao: giờ sai, chu kỳ 0, không chọn thứ, tuần thứ 5 của tháng, 0 lần lặp, thiếu chu kỳ lặp → 400 từng khung")
    void advancedFramesValidated() {
        Campaign c = submittableRecurring(recurring(true, List.of(
                new ScheduleFrame(RecurUnit.DAY, 0, "25:00", null, null, null, null, null, 0),
                new ScheduleFrame(RecurUnit.WEEK, 1, "06:50", List.of(), null, null, null, null, null),
                new ScheduleFrame(RecurUnit.MONTH, 1, "06:50", null, MonthMode.WEEKDAY, null, 5, 1, null),
                new ScheduleFrame(null, 1, "06:50", null, null, null, null, null, null))), END);

        assertFields(() -> CampaignService.validateForSubmit(c, (code, channel) -> true, 1000),
                "schedule.frames[0].sendTime", "schedule.frames[0].every", "schedule.frames[0].maxRuns",
                "schedule.frames[1].weekdays", "schedule.frames[2].monthDay", "schedule.frames[3].unit");
    }

    @Test
    @DisplayName("Khung thời gian hợp lệ: ngày cuối tháng, thứ 2 tuần cuối, trường nâng cao để trống (theo ngày bắt đầu) → gửi duyệt được")
    void advancedFramesAccepted() {
        Campaign c = submittableRecurring(recurring(true, List.of(
                new ScheduleFrame(RecurUnit.DAY, 1, "06:50", null, null, null, null, null, null),
                new ScheduleFrame(RecurUnit.WEEK, 2, "06:50", List.of(1, 2), null, null, null, null, 12),
                new ScheduleFrame(RecurUnit.MONTH, 1, "06:50", null, MonthMode.DAY, -1, null, null, null),
                new ScheduleFrame(RecurUnit.MONTH, 1, "23:59", null, MonthMode.WEEKDAY, null, -1, 1, 1000))), END);
        CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);
    }

    @Test
    @DisplayName("Tắt cài đặt nâng cao: chỉ kiểm chu kỳ lặp và giờ, bỏ qua giá trị nâng cao còn lưu; lịch lặp cũ chỉ có unit vẫn gửi duyệt được")
    void basicAndLegacyRecurring() {
        Campaign basic = submittableRecurring(recurring(false, List.of(
                new ScheduleFrame(RecurUnit.WEEK, 0, "06:50", List.of(), null, null, null, null, 0))), END);
        CampaignService.validateForSubmit(basic, (code, channel) -> true, 1000);

        Campaign legacy = submittableRecurring(new CampaignSchedule(ScheduleType.RECURRING, START.toString(), END.toString(),
                2, RecurUnit.WEEK, List.of(1), "09:00", null, null, null), END);
        CampaignService.validateForSubmit(legacy, (code, channel) -> true, 1000);
    }

    @Test
    @DisplayName("Lưu nháp: quá 10 khung thời gian → 400 schedule.frames; khung chưa nhập giờ vẫn lưu nháp được")
    void scheduleFrameCountOnSave() {
        readySegment(100);
        ScheduleFrame frame = new ScheduleFrame(RecurUnit.DAY, 1, "09:00", null, null, null, null, null, null);
        CampaignCommand tooMany = new CampaignCommand("N_x", null, null, null, null, 9L, null, null, null,
                List.of(group(100, false, ActionType.ADD_DATA)), recurring(false, java.util.Collections.nCopies(11, frame)),
                null, null, null, null, null, null, null);
        assertFields(() -> service.create(5L, tooMany, false, "a"), "schedule.frames");

        CampaignCommand draft = new CampaignCommand("Nháp", null, null, null, null, 9L, null, null, null,
                List.of(group(100, false, ActionType.ADD_DATA)),
                recurring(false, List.of(new ScheduleFrame(RecurUnit.DAY, null, null, null, null, null, null, null, null))),
                null, null, null, null, null, null, null);
        Campaign saved = service.create(5L, draft, false, "a");
        assertThat(saved.getStatus()).isEqualTo(CampaignStatus.DRAFT);
        assertThat(saved.getSchedule().frames()).hasSize(1);
        assertThat(saved.getEndAt()).isEqualTo(END);
    }

    @Test
    @DisplayName("Gửi duyệt CAMP_01: Round 2 chỉ gửi khi chưa dùng data, Round 3 khi chưa đăng ký 10K6S, mục tiêu data > 0 hoặc đăng ký → hợp lệ")
    void submitAcceptsCamp01Journey() {
        Campaign c = new Campaign();
        c.setSegment(segment(SegmentStatus.READY, 10));
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        c.setActionGroups(List.of(new ActionGroup("g", "Nhóm B", 100, false, GroupMode.SEQUENTIAL, List.of(
                action("r1", ActionType.NOTIFICATION_SMS, 0, null, List.of()),
                action("gift", ActionType.ADD_DATA, 0, 3, List.of()),
                action("r2", ActionType.NOTIFICATION_SMS, 10080, null, List.of(
                        cond("g_volume", ConditionOperator.EQ, "0", ConditionJoin.AND),
                        cond("g_volume", ConditionOperator.IS_NULL, null, ConditionJoin.OR))),
                action("r3", ActionType.NOTIFICATION_SMS, 10080, null, List.of(
                        cond("vas_registered", ConditionOperator.NEQ, "10K6S", ConditionJoin.AND)))))));
        c.setGoal(new CampaignGoal(GoalMode.AUTO_OCS, null, 30, true, null, List.of(
                cond("g_volume", ConditionOperator.GT, "0", ConditionJoin.AND),
                cond("vas_registered", ConditionOperator.EQ, "10K6S", ConditionJoin.OR)), null));

        CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);

        // Mục tiêu MANUAL_FILE không đo theo điều kiện → bỏ qua điều kiện còn sót lại
        c.setGoal(new CampaignGoal(GoalMode.MANUAL_FILE, null, 30, true, null,
                List.of(cond("khong_co", ConditionOperator.EQ, "1", ConditionJoin.AND)), null));
        CampaignService.validateForSubmit(c, (code, channel) -> true, 1000);
    }

    // ───────────── QA DEV-010: không tự duyệt / từ chối ─────────────

    @Test
    @DisplayName("Người tạo tự duyệt → 403 SELF_APPROVAL_FORBIDDEN, trạng thái và lịch sử không đổi")
    void selfApprovalBlocked() {
        Campaign c = stored(CampaignStatus.PENDING_APPROVAL);
        c.setCreatedBy("admin_bsd");
        assertCode(() -> service.approve(5L, 1L, "ADMIN_BSD", false), ErrorCode.SELF_APPROVAL_FORBIDDEN);
        assertThat(c.getStatus()).isEqualTo(CampaignStatus.PENDING_APPROVAL);
        assertThat(c.getHistory()).isEmpty();
    }

    @Test
    @DisplayName("Người tạo tự từ chối → 403 SELF_APPROVAL_FORBIDDEN")
    void selfRejectBlocked() {
        stored(CampaignStatus.PENDING_APPROVAL).setCreatedBy("admin_bsd");
        assertCode(() -> service.reject(5L, 1L, "không đạt", "admin_bsd", false), ErrorCode.SELF_APPROVAL_FORBIDDEN);
    }

    @Test
    @DisplayName("Người khác duyệt chiến dịch → OK; SUPER_ADMIN tự duyệt chiến dịch của mình → OK")
    void otherOrSuperAdminCanApprove() {
        Campaign c = stored(CampaignStatus.PENDING_APPROVAL);
        c.setCreatedBy("admin_bsd");
        assertThat(service.approve(5L, 1L, "owner_bsd", false).getStatus()).isEqualTo(CampaignStatus.RUNNING);

        c.setStatus(CampaignStatus.PENDING_APPROVAL);
        c.setCreatedBy("superadmin");
        assertThat(service.approve(5L, 1L, "superadmin", true).getStatus()).isEqualTo(CampaignStatus.RUNNING);
    }

    @Test
    @DisplayName("Thứ tự kiểm: tự duyệt (403) trước sai trạng thái (409)")
    void selfCheckBeforeStatus() {
        stored(CampaignStatus.RUNNING).setCreatedBy("admin_bsd");
        assertCode(() -> service.approve(5L, 1L, "admin_bsd", false), ErrorCode.SELF_APPROVAL_FORBIDDEN);
        assertCode(() -> service.approve(5L, 1L, "owner_bsd", false), ErrorCode.INVALID_TRANSITION);
    }

    // ───────────── SRS UniCampaign BR-08.9 / BR-20.4: Thành viên chỉ thao tác chiến dịch của mình ─────────────

    @Test
    @DisplayName("Thành viên sửa / tạm dừng / tiếp tục / huỷ chiến dịch người khác tạo → 403, trạng thái và lịch sử không đổi")
    void memberCannotOperateOthersCampaign() {
        Campaign c = stored(CampaignStatus.DRAFT);
        c.setCreatedBy("owner_bsd");
        assertForbiddenOwner(() -> service.update(5L, 1L, null, false, "member_bsd", true));
        c.setStatus(CampaignStatus.RUNNING);
        assertForbiddenOwner(() -> service.pause(5L, 1L, "member_bsd", true));
        assertForbiddenOwner(() -> service.cancel(5L, 1L, "member_bsd", true));
        c.setStatus(CampaignStatus.PAUSED);
        assertForbiddenOwner(() -> service.resume(5L, 1L, "member_bsd", true));
        assertThat(c.getStatus()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(c.getHistory()).isEmpty();
    }

    @Test
    @DisplayName("Thành viên thao tác chiến dịch của mình (không phân biệt hoa thường) → OK; OWNER / ADMIN (ownOnly = false) thao tác chiến dịch người khác → OK")
    void ownerOfCampaignOrManagerCanOperate() {
        Campaign c = stored(CampaignStatus.RUNNING);
        c.setCreatedBy("member_bsd");
        assertThat(service.pause(5L, 1L, "MEMBER_BSD", true).getStatus()).isEqualTo(CampaignStatus.PAUSED);
        c.setCreatedBy("someone_else");
        assertThat(service.cancel(5L, 1L, "admin_bsd", false).getStatus()).isEqualTo(CampaignStatus.CANCELLED);
    }

    @Test
    @DisplayName("Thứ tự kiểm: không phải người tạo (403) trước sai trạng thái (409)")
    void ownerCheckBeforeStatus() {
        stored(CampaignStatus.COMPLETED).setCreatedBy("owner_bsd");
        assertForbiddenOwner(() -> service.pause(5L, 1L, "member_bsd", true));
        assertCode(() -> service.pause(5L, 1L, "owner_bsd", true), ErrorCode.INVALID_TRANSITION);
    }

    private static void assertForbiddenOwner(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.FORBIDDEN);
            assertThat(e.getMessageKey()).isEqualTo("error.FORBIDDEN.campaignOwner");
        });
    }

    static CampaignCommand excl(List<Long> ids) {
        return new CampaignCommand("Loại trừ", null, CampaignMode.OFFICIAL, null, null, 9L, null, null, null, List.of(), null,
                null, null, null, null, null, null, null, ids);
    }

    static CampaignRef ref(long id, CampaignStatus status) {
        return new CampaignRef(id, "CP000" + id, "Chiến dịch " + id, status, null, null, 2L, "BCD", "Workspace B");
    }

    @Test
    @DisplayName("Chiến dịch loại trừ: bỏ trùng; id mới phải Đang chạy (không tồn tại cùng một lỗi); quá 20 / tự loại trừ → 400; "
            + "id đã lưu giữ dù đã kết thúc; vắng mặt = giữ nguyên; nhân bản chép theo")
    void excludeCampaigns() {
        readySegment(1000);
        List<CampaignRef> all = List.of(ref(21L, CampaignStatus.RUNNING), ref(22L, CampaignStatus.COMPLETED));
        when(repo.findRefs(any())).thenAnswer(i -> all.stream()
                .filter(r -> ((java.util.Collection<?>) i.getArgument(0)).contains(r.id())).toList());

        assertThat(service.create(5L, excl(List.of(21L, 21L)), false, "a").getExcludeCampaignIds()).containsExactly(21L);
        assertFields(() -> service.create(5L, excl(List.of(21L, 22L, 404L)), false, "a"),
                "excludeCampaignIds", "excludeCampaignIds");
        assertFields(() -> service.create(5L, excl(java.util.stream.LongStream.rangeClosed(100, 120).boxed().toList()), false,
                "a"), "excludeCampaignIds");

        Campaign stored = stored(CampaignStatus.DRAFT);
        stored.setExcludeCampaignIds(new java.util.ArrayList<>(List.of(22L)));
        assertThat(service.update(5L, 1L, excl(List.of(22L, 21L)), false, "a", false).getExcludeCampaignIds())
                .as("22 đã lưu từ trước, nay Hoàn thành — vẫn giữ").containsExactly(22L, 21L);
        assertFields(() -> service.update(5L, 1L, excl(List.of(1L)), false, "a", false), "excludeCampaignIds");
        assertThat(service.update(5L, 1L, cmd("Loại trừ", CampaignMode.OFFICIAL, null, null, null, null, List.of()), false,
                "a", false).getExcludeCampaignIds()).as("không gửi trường").containsExactly(22L, 21L);
        assertThat(service.duplicate(5L, 1L, "a").getExcludeCampaignIds()).containsExactly(22L, 21L);
        assertThat(service.excludedCampaigns(stored)).extracting(CampaignRef::id).containsExactly(22L, 21L);
    }

    @Test
    @DisplayName("Ứng viên Chiến dịch loại trừ: chỉ Đang chạy, mọi workspace, tìm theo tên / mã, bỏ chiến dịch đang sửa")
    void exclusionCandidates() {
        when(repo.findRefsByStatus(eq(CampaignStatus.RUNNING), eq(1L), eq("%sale%"), any()))
                .thenReturn(List.of(ref(21L, CampaignStatus.RUNNING)));
        assertThat(service.exclusionCandidates(" Sale ", 1L, 20)).extracting(CampaignRef::workspaceCode).containsExactly("BCD");
    }

    static CampaignCommand withGoal(Long categoryId) {
        return new CampaignCommand("Mục tiêu", null, CampaignMode.OFFICIAL, null, null, 9L, null, null, null, List.of(), null,
                new CampaignGoal(GoalMode.NONE, null, 7, false, null, null, categoryId), null, null, null, null, null, null);
    }

    @Test
    @DisplayName("Mục tiêu chuẩn: id mới phải đang bật (không có / đã tắt → 400 goal.categoryId); id đã lưu giữ dù đã tắt; "
            + "bỏ chọn được; nhân bản chép theo")
    void goalCategory() {
        readySegment(1000);
        when(goalCategories.findEnabled(anyLong())).thenAnswer(i -> (long) i.getArgument(0) == 1L
                ? Optional.of(new GoalCategory()) : Optional.empty());

        assertThat(service.create(5L, withGoal(1L), false, "a").getGoal().categoryId()).isEqualTo(1L);
        assertFields(() -> service.create(5L, withGoal(2L), false, "a"), "goal.categoryId");

        Campaign stored = stored(CampaignStatus.DRAFT);
        stored.setGoal(new CampaignGoal(GoalMode.NONE, null, 7, false, null, List.of(), 2L));
        assertThat(service.update(5L, 1L, withGoal(2L), false, "a", false).getGoal().categoryId())
                .as("2 đã lưu từ trước, nay đã tắt — vẫn giữ").isEqualTo(2L);
        assertThat(service.duplicate(5L, 1L, "a").getGoal().categoryId()).isEqualTo(2L);
        assertThat(service.update(5L, 1L, withGoal(null), false, "a", false).getGoal().categoryId()).isNull();
        assertFields(() -> service.update(5L, 1L, withGoal(2L), false, "a", false), "goal.categoryId");
    }

    // ───────────── chuỗi kế thừa (đặc tả Nhóm chiến dịch mục 11) ─────────────

    /** Chuỗi gốc id 1 → kế thừa id 2 (người tạo "maker"), trạng thái cho trước. */
    List<Campaign> chain(CampaignStatus status) {
        Campaign root = stored(status);
        root.setName("Gốc");
        root.setCreatedBy("maker");
        root.setRootCampaignId(1L);
        root.setChainControl(com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl.NORMAL);
        Campaign child = new Campaign();
        child.setId(2L);
        child.setCode("CP00002");
        child.setName("Round 2");
        child.setWorkspaceId(5L);
        child.setStatus(status);
        child.setCreatedBy("maker");
        child.setParentCampaignId(1L);
        child.setRootCampaignId(1L);
        lenient().when(repo.findInWorkspace(2L, 5L)).thenReturn(Optional.of(child));
        lenient().when(repo.findChain(1L)).thenReturn(List.of(root, child));
        lenient().when(repo.chainMembers(org.mockito.ArgumentMatchers.anyCollection())).thenReturn(List.of(
                new Object[]{1L, 1L, null, status, null}, new Object[]{2L, 1L, 1L, status, null}));
        return List.of(root, child);
    }

    @Test
    @DisplayName("Duyệt / từ chối lẻ một chiến dịch thuộc gói chuỗi → 409 CHAIN_LOCKED.package (MSG-33)")
    void singleApprovalOfChainMemberRefused() {
        chain(CampaignStatus.PENDING_APPROVAL);
        assertThatThrownBy(() -> service.approve(5L, 2L, "boss", false))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.CHAIN_LOCKED.package"));
        assertThatThrownBy(() -> service.reject(5L, 1L, "lý do", "boss", false))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.CHAIN_LOCKED.package"));
    }

    @Test
    @DisplayName("Tạm dừng chiến dịch kế thừa → 409 CHAIN_LOCKED.rootOnly (MSG-30); ở gốc → dừng cả chuỗi")
    void pauseOnlyAtRoot() {
        List<Campaign> cs = chain(CampaignStatus.RUNNING);
        cs.get(1).setStatus(CampaignStatus.SCHEDULED);
        assertThatThrownBy(() -> service.pause(5L, 2L, "maker", false))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.CHAIN_LOCKED.rootOnly"));
        service.pause(5L, 1L, "maker", false);
        assertThat(cs.get(0).getChainControl())
                .isEqualTo(com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl.PAUSED);
        assertThat(cs).extracting(Campaign::getStatus).containsOnly(CampaignStatus.PAUSED);
    }

    @Test
    @DisplayName("Gửi duyệt chuỗi khi một chiến dịch thiếu dữ liệu → 400 CHAIN_INVALID nêu tên (MSG-25), không chiến dịch nào đổi trạng thái")
    void submitChainInvalid() {
        List<Campaign> cs = chain(CampaignStatus.DRAFT);
        assertThatThrownBy(() -> service.submit(5L, 1L, "maker"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.CHAIN_INVALID);
                    assertThat((String) e.getArgs()[0]).contains("Round 2");
                    assertThat(e.getErrors()).extracting(FieldViolation::field).anyMatch(f -> f.startsWith("CP00002:"));
                });
        assertThat(cs).extracting(Campaign::getStatus).containsOnly(CampaignStatus.DRAFT);
        assertThat(cs).extracting(Campaign::getApprovalPackageId).containsOnlyNulls();
    }

    @Test
    @DisplayName("Duyệt gói: gói đổi → 409 CHAIN_CHANGED; người tạo một chiến dịch trong gói tự duyệt → 403; hợp lệ → gốc chạy, con Chờ lịch chạy")
    void approveChain() {
        List<Campaign> cs = chain(CampaignStatus.PENDING_APPROVAL);
        cs.forEach(c -> c.setApprovalPackageId("pkg-1"));
        cs.get(1).setCreatedBy("other");
        assertCode(() -> service.approveChain(5L, 1L, "pkg-0", "boss", false), ErrorCode.CHAIN_CHANGED);
        assertCode(() -> service.approveChain(5L, 1L, "pkg-1", "other", false), ErrorCode.SELF_APPROVAL_FORBIDDEN);
        assertCode(() -> service.approveChain(5L, 2L, "pkg-1", "boss", false), ErrorCode.CHAIN_LOCKED);

        service.approveChain(5L, 1L, "pkg-1", "boss", false);
        assertThat(cs.get(0).getStatus()).isEqualTo(CampaignStatus.RUNNING);
        assertThat(cs.get(1).getStatus()).isEqualTo(CampaignStatus.SCHEDULED);
    }

    @Test
    @DisplayName("Từ chối gói: thiếu lý do → 400; có lý do → mọi chiến dịch Bị từ chối kèm lý do")
    void rejectChain() {
        List<Campaign> cs = chain(CampaignStatus.PENDING_APPROVAL);
        cs.forEach(c -> c.setApprovalPackageId("pkg-1"));
        assertCode(() -> service.rejectChain(5L, 1L, "pkg-1", " ", "boss", false), ErrorCode.VALIDATION_ERROR);
        service.rejectChain(5L, 1L, "pkg-1", "Sai nội dung", "boss", false);
        assertThat(cs).extracting(Campaign::getStatus).containsOnly(CampaignStatus.REJECTED);
        assertThat(cs).extracting(Campaign::getRejectReason).containsOnly("Sai nội dung");
    }

    @Test
    @DisplayName("Xoá chiến dịch đang có chiến dịch kế thừa → 409 CHAIN_LOCKED.hasChildren (MSG-32)")
    void deleteWithChildren() {
        chain(CampaignStatus.DRAFT);
        when(repo.existsByParentCampaignId(1L)).thenReturn(true);
        assertThatThrownBy(() -> service.delete(5L, 1L, "maker"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.CHAIN_LOCKED.hasChildren"));
        verify(repo, never()).delete(any());
    }

    @Test
    @DisplayName("Chiến dịch kế thừa Chờ lịch chạy quá ngày kết thúc → Hoàn thành (chưa có bộ máy chạy chuỗi, P11)")
    void inheritedScheduledExpires() {
        Instant now = Instant.parse("2027-01-01T00:00:00Z");
        Campaign child = chain(CampaignStatus.SCHEDULED).get(1);
        lenient().when(repo.findDueToEnd(java.util.EnumSet.of(CampaignStatus.SCHEDULED), now)).thenReturn(List.of(child));
        assertThat(service.advanceByTime(now)).isEqualTo(1);
        assertThat(child.getStatus()).isEqualTo(CampaignStatus.COMPLETED);
        assertThat(child.getHistory()).last().satisfies(h -> assertThat(h.note()).isEqualTo(CampaignService.CHAIN_ENGINE_NOTE));
    }
}
