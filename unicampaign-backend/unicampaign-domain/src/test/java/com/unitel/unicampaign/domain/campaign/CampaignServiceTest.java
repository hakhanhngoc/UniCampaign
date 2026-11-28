package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuoteService;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignServiceTest {

    @Mock CampaignRepository repo;
    @Mock CampaignGroupRepository groupRepo;
    @Mock SegmentRepository segmentRepo;
    @Mock PriceQuoteService priceQuotes;

    CampaignService service;

    @BeforeEach
    void setUp() {
        service = new CampaignService(repo, groupRepo, segmentRepo, priceQuotes);
        lenient().when(priceQuotes.active()).thenReturn(Optional.empty());
    }

    static ActionGroup group(int pct, boolean control, ActionType... types) {
        List<CampaignAction> actions = java.util.Arrays.stream(types)
                .map(t -> new CampaignAction("a", t, 0, null, null, "nội dung", null, null, null)).toList();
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
        c.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null));
        when(repo.findInWorkspace(1L, 5L)).thenReturn(Optional.of(c));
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
        CampaignCommand cmd = new CampaignCommand(" Ưu đãi ", null, CampaignMode.TEST, null, null, 9L, null, null,
                List.of("020 5555 1234"), List.of(group(100, false, ActionType.NOTIFICATION_WHATSAPP, ActionType.ADD_DATA)),
                null, null, null, null, null, null);

        Campaign c = service.create(5L, cmd, true, "admin_bsd");

        assertThat(c.getCode()).isEqualTo("CP00042");
        assertThat(c.getName()).isEqualTo("Ưu đãi");
        assertThat(c.getStatus()).isEqualTo(CampaignStatus.PENDING_APPROVAL);
        assertThat(c.getTargetCount()).isEqualTo(1000);          // TEST: tối đa 1000
        assertThat(c.getChannels()).containsExactly(Channel.WHATSAPP);
        assertThat(c.getTestIsdns()).containsExactly("8562055551234");
        assertThat(c.getHistory()).extracting(CampaignJson.HistoryEntry::action).containsExactly("CREATE", "SUBMIT");
    }

    @Test
    @DisplayName("Gửi duyệt thiếu tệp, không có hành động, phân bổ ≠ 100% → 400 liệt kê từng lỗi")
    void submitValidation() {
        Campaign c = new Campaign();
        c.setActionGroups(List.of(group(60, false), group(10, true)));
        c.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null));
        assertThatThrownBy(() -> CampaignService.validateForSubmit(c))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.messageKey())
                        .containsExactly("error.validation.campaignSegment", "error.validation.campaignNoAction",
                                "error.validation.allocationSum", "error.validation.startRequired"));
    }

    @Test
    @DisplayName("Duyệt: lịch NOW → RUNNING; lịch tương lai → SCHEDULED")
    void approve() {
        Campaign now = stored(CampaignStatus.PENDING_APPROVAL);
        assertThat(service.approve(5L, 1L, "owner").getStatus()).isEqualTo(CampaignStatus.RUNNING);

        now.setStatus(CampaignStatus.PENDING_APPROVAL);
        now.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null));
        now.setStartAt(Instant.now().plusSeconds(3600));
        assertThat(service.approve(5L, 1L, "owner").getStatus()).isEqualTo(CampaignStatus.SCHEDULED);
    }

    @Test
    @DisplayName("Từ chối cần lý do; sai trạng thái → 409 INVALID_TRANSITION; sửa khi đang chạy → 409 CAMPAIGN_LOCKED")
    void guards() {
        assertCode(() -> service.reject(5L, 1L, "  ", "owner"), ErrorCode.VALIDATION_ERROR);
        stored(CampaignStatus.RUNNING);
        assertCode(() -> service.reject(5L, 1L, "nội dung sai", "owner"), ErrorCode.INVALID_TRANSITION);
        assertCode(() -> service.resume(5L, 1L, "owner"), ErrorCode.INVALID_TRANSITION);
        assertCode(() -> service.update(5L, 1L, null, false, "owner"), ErrorCode.CAMPAIGN_LOCKED);
        assertCode(() -> service.delete(5L, 1L, "owner"), ErrorCode.CAMPAIGN_LOCKED);
        assertThat(service.pause(5L, 1L, "owner").getStatus()).isEqualTo(CampaignStatus.PAUSED);
        assertThat(service.cancel(5L, 1L, "owner").getStatus()).isEqualTo(CampaignStatus.CANCELLED);
        service.delete(5L, 1L, "owner");
        verify(repo).delete(org.mockito.ArgumentMatchers.any(Campaign.class));
    }

    @Test
    @DisplayName("Vòng đời theo giờ: SCHEDULED tới giờ → RUNNING, quá hạn → COMPLETED (actor system)")
    void advanceByTime() {
        Campaign s = new Campaign();
        s.setStatus(CampaignStatus.SCHEDULED);
        Campaign r = new Campaign();
        r.setStatus(CampaignStatus.RUNNING);
        when(repo.findDueToStart(org.mockito.ArgumentMatchers.eq(CampaignStatus.SCHEDULED), org.mockito.ArgumentMatchers.any())).thenReturn(List.of(s));
        when(repo.findDueToEnd(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(List.of(r));
        assertThat(service.advanceByTime(Instant.now())).isEqualTo(2);
        assertThat(s.getStatus()).isEqualTo(CampaignStatus.RUNNING);
        assertThat(r.getStatus()).isEqualTo(CampaignStatus.COMPLETED);
        assertThat(r.getHistory().get(0).actor()).isEqualTo(CampaignService.SYSTEM_ACTOR);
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
    @DisplayName("Bắn thử: chưa có gateway → FAILED kèm lý do; số sai báo riêng")
    void testSend() {
        List<CampaignService.TestSendResult> r = service.testSend(5L, null, List.of("2055551234", "xyz"));
        assertThat(r).extracting(CampaignService.TestSendResult::status).containsOnly("FAILED");
        assertThat(r.get(0).isdn()).isEqualTo("8562055551234");
        assertThat(r.get(1).detail()).isEqualTo("Số thuê bao không hợp lệ");
    }

    @Test
    @DisplayName("Nhóm trùng tên → 409 GROUP_NAME_DUPLICATE")
    void groupDuplicate() {
        when(groupRepo.existsName(anyLong(), org.mockito.ArgumentMatchers.eq("Data"))).thenReturn(true);
        assertCode(() -> service.createGroup(5L, " Data ", "admin"), ErrorCode.GROUP_NAME_DUPLICATE);
    }
}
