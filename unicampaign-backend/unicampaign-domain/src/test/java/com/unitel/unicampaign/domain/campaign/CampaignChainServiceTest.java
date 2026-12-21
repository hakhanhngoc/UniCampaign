package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignChainService.ChainInfo;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.Phase;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.Role;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.SourceOption;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.InheritType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.RelativeSchedule;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignChainServiceTest {

    static final long WS = 5L;
    static final Instant NOW = lao(2026, 7, 20, 10, 0);

    @Mock CampaignRepository repo;

    CampaignChainService chains;
    CampaignGroup group;

    @BeforeEach
    void setUp() {
        chains = new CampaignChainService(repo);
        group = new CampaignGroup();
        group.setId(3L);
        group.setWorkspaceId(WS);
        group.setName("Tết 2027");
        group.setStatus(GroupStatus.ACTIVE);
    }

    static Instant lao(int y, int m, int d, int h, int min) {
        return LocalDateTime.of(y, m, d, h, min).atZone(Times.ZONE).toInstant();
    }

    /** Chiến dịch đủ điều kiện làm gốc: danh sách cố định, mục tiêu AUTO_OCS, lặp ngày 3 hằng tháng 03/08 → 31/12. */
    Campaign root(long id, String name) {
        Campaign c = base(id, name);
        c.setSchedule(new CampaignSchedule(ScheduleType.RECURRING, null, null, 1, RecurUnit.MONTH, null, "09:00", null, null,
                null));
        c.setStartAt(lao(2026, 8, 3, 9, 0));
        c.setEndAt(lao(2026, 12, 31, 23, 59));
        return c;
    }

    Campaign base(long id, String name) {
        Campaign c = new Campaign();
        c.setId(id);
        c.setWorkspaceId(WS);
        c.setCode("CP" + id);
        c.setName(name);
        c.setStatus(CampaignStatus.DRAFT);
        c.setType(CampaignType.STATIC);
        c.setGroup(group);
        c.setGoal(new CampaignGoal(GoalMode.AUTO_OCS, "Nạp thẻ", 3, false, null, List.of(), null));
        c.setCreatedAt(lao(2026, 7, 1, 8, 0).plusSeconds(id));
        return c;
    }

    /** Chiến dịch kế thừa chạy sau nguồn {@code days} ngày, 09:00. */
    Campaign child(long id, String name, Campaign parent, Campaign root, int days) {
        Campaign c = base(id, name);
        c.setParentCampaignId(parent.getId());
        c.setRootCampaignId(root.getId());
        c.setInheritType(InheritType.NOT_CONVERTED);
        c.setEndAt(root.getEndAt());
        c.setSchedule(relative(days));
        return c;
    }

    static CampaignSchedule relative(int days) {
        return new CampaignSchedule(ScheduleType.AFTER_INTERVAL, null, null, null, null, null, null, null, null, null,
                new RelativeSchedule(days, null, "09:00"));
    }

    static void makeRoot(Campaign r) {
        r.setRootCampaignId(r.getId());
        r.setChainControl(ChainControl.NORMAL);
    }

    // ───────────── điều kiện nguồn ─────────────

    @Test
    @DisplayName("Làm nguồn được: danh sách cố định + mục tiêu tự động + lịch hợp lệ + thuộc nhóm + Nháp / Bị từ chối")
    void canBeSource() {
        Campaign r = root(1, "Gốc");
        assertThat(CampaignChainService.canBeSource(r, null)).isTrue();

        r.setStatus(CampaignStatus.RUNNING);
        assertThat(CampaignChainService.canBeSource(r, null)).as("độc lập đã chạy").isFalse();
        r.setStatus(CampaignStatus.REJECTED);
        assertThat(CampaignChainService.canBeSource(r, null)).isTrue();

        r.setType(CampaignType.EVENT);
        assertThat(CampaignChainService.canBeSource(r, null)).as("theo sự kiện").isFalse();
        r.setType(CampaignType.STATIC);

        r.setGoal(new CampaignGoal(GoalMode.MANUAL_FILE, null, 3, false, null, List.of(), null));
        assertThat(CampaignChainService.canBeSource(r, null)).as("mục tiêu không tự động").isFalse();
        r.setGoal(new CampaignGoal(GoalMode.AUTO_OCS, null, 3, false, null, List.of(), null));

        r.setGroup(null);
        assertThat(CampaignChainService.canBeSource(r, null)).as("không thuộc nhóm").isFalse();
        r.setGroup(group);

        makeRoot(r);
        assertThat(CampaignChainService.canBeSource(r, Phase.EDITABLE)).isTrue();
        assertThat(CampaignChainService.canBeSource(r, Phase.PENDING)).as("chuỗi đã gửi duyệt").isFalse();
        assertThat(CampaignChainService.canBeSource(r, Phase.ACTIVE)).isFalse();
    }

    @Test
    @DisplayName("IN-04: danh sách nguồn bỏ chính chiến dịch đang sửa và mọi chiến dịch phía sau nó")
    void sourcesExcludeSelfAndDescendants() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "Round 2", r, r, 2);
        Campaign b = child(3, "Round 3", a, r, 2);
        Campaign x = root(4, "Độc lập");
        Campaign running = root(5, "Đang chạy");
        running.setStatus(CampaignStatus.RUNNING);
        when(repo.findInGroup(WS, 3L)).thenReturn(List.of(r, a, b, x, running));

        List<SourceOption> options = chains.sources(WS, 3L, 2L);
        assertThat(options).extracting(o -> o.campaign().getId()).containsExactly(4L, 1L);
        assertThat(options).extracting(SourceOption::role).containsExactly(Role.INDEPENDENT, Role.ROOT);
        assertThat(chains.sources(WS, 3L, null)).extracting(o -> o.campaign().getId()).containsExactly(4L, 3L, 2L, 1L);
    }

    // ───────────── quan hệ chuỗi ─────────────

    @Test
    @DisplayName("Gắn vào nguồn độc lập: nguồn thành gốc (trỏ về chính nó), chiến dịch mới nhận nguồn + gốc")
    void attachToIndependent() {
        Campaign r = root(1, "Gốc");
        Campaign c = child(2, "Round 2", r, r, 2);
        c.setParentCampaignId(null);
        c.setRootCampaignId(null);

        chains.attach(c, r);

        assertThat(r.getRootCampaignId()).isEqualTo(1L);
        assertThat(r.getChainControl()).isEqualTo(ChainControl.NORMAL);
        assertThat(c.getParentCampaignId()).isEqualTo(1L);
        assertThat(c.getRootCampaignId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Đổi nguồn sang chuỗi khác: cả nhánh đổi gốc, gốc cũ hết con thì về độc lập")
    void attachMovesBranch() {
        Campaign oldRoot = root(1, "Gốc cũ");
        makeRoot(oldRoot);
        Campaign a = child(2, "A", oldRoot, oldRoot, 2);
        Campaign b = child(3, "B", a, oldRoot, 2);
        Campaign newRoot = root(4, "Gốc mới");
        when(repo.findChain(1L)).thenReturn(List.of(oldRoot, a, b));

        chains.attach(a, newRoot);

        assertThat(a.getParentCampaignId()).isEqualTo(4L);
        assertThat(a.getRootCampaignId()).isEqualTo(4L);
        assertThat(b.getRootCampaignId()).isEqualTo(4L);
        assertThat(newRoot.getRootCampaignId()).isEqualTo(4L);
        assertThat(oldRoot.getRootCampaignId()).isNull();
        assertThat(oldRoot.getChainControl()).isNull();
    }

    @Test
    @DisplayName("Xoá chiến dịch kế thừa cuối cùng: gốc về chiến dịch độc lập")
    void afterDeleteDetachesRoot() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "A", r, r, 2);
        when(repo.findChain(1L)).thenReturn(List.of(r, a));

        chains.afterDelete(a);

        assertThat(r.getRootCampaignId()).isNull();
        assertThat(r.inChain()).isFalse();
    }

    @Test
    @DisplayName("Gốc đổi mục tiêu / ngày kết thúc → chiến dịch kế thừa nhận theo, giữ thời gian ghi nhận của riêng mình")
    void propagateFromRoot() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "A", r, r, 2);
        a.setGoal(new CampaignGoal(GoalMode.AUTO_OCS, "cũ", 7, true, 2, List.of(), null));
        r.setGoal(new CampaignGoal(GoalMode.AUTO_OCS, "Nạp thẻ ≥ 10k", 3, false, null, List.of(), 9L));
        r.setEndAt(lao(2026, 11, 30, 23, 59));

        CampaignChainService.propagateFromRoot(r, List.of(r, a));

        assertThat(a.getEndAt()).isEqualTo(r.getEndAt());
        assertThat(a.getGoal().description()).isEqualTo("Nạp thẻ ≥ 10k");
        assertThat(a.getGoal().categoryId()).isEqualTo(9L);
        assertThat(a.getGoal().attributionWindowDays()).isEqualTo(7);
        assertThat(a.getGoal().stopOnGoal()).isTrue();
        assertThat(a.getSchedule().relative().offsetDays()).isEqualTo(2);
    }

    // ───────────── kiểm tra lại chuỗi (mục 5.7) ─────────────

    @Test
    @DisplayName("Nguồn đang có con đổi sang Theo sự kiện → 409 CHAIN_LOCKED.sourceIneligible (MSG-34)")
    void sourceNoLongerEligible() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "A", r, r, 2);
        when(repo.findChain(1L)).thenReturn(List.of(r, a));
        r.setType(CampaignType.EVENT);

        assertThatThrownBy(() -> chains.revalidate(r, false, NOW))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.CHAIN_LOCKED);
                    assertThat(e.getMessageKey()).isEqualTo("error.CHAIN_LOCKED.sourceIneligible");
                    assertThat(e.getArgs()).containsExactly(1);
                });
    }

    @Test
    @DisplayName("Lịch của chính chiến dịch kế thừa rơi vào lần chạy kế tiếp của gốc → 400 schedule.relative (MSG-24)")
    void ownScheduleInvalid() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "A", r, r, 31);
        when(repo.findChain(1L)).thenReturn(List.of(r, a));

        assertThatThrownBy(() -> chains.revalidate(a, false, NOW))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(e.getErrors()).extracting(FieldViolation::field, FieldViolation::messageKey)
                            .containsExactly(org.assertj.core.groups.Tuple.tuple("schedule.relative",
                                    "error.validation.chainAfterNextRoot"));
                });
    }

    @Test
    @DisplayName("P-09: gốc rút ngày kết thúc làm chiến dịch phía sau sai → 409 CHAIN_AFFECTED nêu tên; Vẫn lưu → gắn Cần sửa")
    void affectedThenConfirmed() {
        Campaign r = root(1, "Gốc");
        r.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null, null, null));
        r.setEndAt(lao(2026, 8, 31, 23, 59));
        makeRoot(r);
        Campaign a = child(2, "Round 2", r, r, 10);
        when(repo.findChain(1L)).thenReturn(new ArrayList<>(List.of(r, a)));
        chains.revalidate(r, false, NOW);
        assertThat(a.isNeedsReview()).isFalse();

        r.setEndAt(lao(2026, 8, 10, 23, 59));
        assertThatThrownBy(() -> chains.revalidate(r, false, NOW))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.CHAIN_AFFECTED);
                    assertThat(e.getArgs()).containsExactly("Round 2");
                });

        chains.revalidate(r, true, NOW);
        assertThat(a.getEndAt()).isEqualTo(r.getEndAt());
        assertThat(a.isNeedsReview()).isTrue();
        assertThat(a.getNeedsReviewReasons()).containsExactly("SCHEDULE_AFTER_ROOT_END");

        // gốc kéo dài lại → chiến dịch hợp lệ trở lại được bỏ nhãn
        r.setEndAt(lao(2026, 8, 31, 23, 59));
        chains.revalidate(r, false, NOW);
        assertThat(a.isNeedsReview()).isFalse();
        assertThat(a.getNeedsReviewReasons()).isNull();
    }

    @Test
    @DisplayName("Nguồn bỏ hành động WhatsApp khi con kế thừa \"Gửi WhatsApp lỗi\" → lý do SOURCE_NO_WHATSAPP")
    void reviewReasonNoWhatsapp() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "Gửi bù SMS", r, r, 1);
        a.setInheritType(InheritType.FAILED_DELIVERY);
        Map<Long, Campaign> byId = Map.of(1L, r, 2L, a);
        assertThat(CampaignChainService.reviewReasons(a, byId, ChainSchedule.plan(r, NOW)))
                .containsExactly("SOURCE_NO_WHATSAPP");
    }

    @Test
    @DisplayName("Chuỗi nhất quán: mọi chiến dịch cùng gốc và truy ngược về đúng gốc; nguồn mất → không nhất quán")
    void consistency() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "A", r, r, 2);
        Campaign b = child(3, "B", a, r, 2);
        assertThat(CampaignChainService.consistent(List.of(r, a, b), r)).isTrue();
        assertThat(CampaignChainService.consistent(List.of(r, b), r)).isFalse();
        b.setRootCampaignId(9L);
        assertThat(CampaignChainService.consistent(List.of(r, a, b), r)).isFalse();
    }

    @Test
    @DisplayName("Thông tin chuỗi: vai trò, số con trực tiếp, cỡ chuỗi, giai đoạn, điều khiển đọc từ gốc")
    void infoFor() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        r.setStatus(CampaignStatus.RUNNING);
        r.setChainControl(ChainControl.PAUSED);
        Campaign a = child(2, "A", r, r, 2);
        a.setStatus(CampaignStatus.SCHEDULED);
        Campaign x = root(4, "Độc lập");
        lenient().when(repo.chainMembers(anyCollection())).thenReturn(List.of(
                new Object[]{1L, 1L, null, CampaignStatus.RUNNING, ChainControl.PAUSED},
                new Object[]{2L, 1L, 1L, CampaignStatus.SCHEDULED, null}));

        Map<Long, ChainInfo> info = chains.infoFor(List.of(r, a, x));

        assertThat(info).containsOnlyKeys(1L, 2L);
        assertThat(info.get(1L).role()).isEqualTo(Role.ROOT);
        assertThat(info.get(1L).childCount()).isEqualTo(1);
        assertThat(info.get(1L).chainSize()).isEqualTo(2);
        assertThat(info.get(1L).phase()).isEqualTo(Phase.ACTIVE);
        assertThat(info.get(2L).role()).isEqualTo(Role.INHERITED);
        assertThat(info.get(2L).control()).isEqualTo(ChainControl.PAUSED);
        assertThat(info.get(1L).deletableInChain()).isFalse();
        assertThat(info.get(2L).deletableInChain()).as("chuỗi đang chạy").isFalse();
    }

    @Test
    @DisplayName("Lần chạy dự kiến đầu tiên: lần hợp lệ sau hiện tại; không còn lần khả thi → cảnh báo ở gói duyệt")
    void firstRunsAndInfeasible() {
        Campaign r = root(1, "Gốc");
        makeRoot(r);
        Campaign a = child(2, "A", r, r, 2);
        Map<Long, Instant> first = CampaignChainService.firstRuns(List.of(r, a), r, NOW);
        assertThat(first.get(2L)).isEqualTo(lao(2026, 8, 5, 9, 0));
        assertThat(CampaignChainService.infeasible(List.of(r, a), r, NOW)).isEmpty();
        assertThat(CampaignChainService.infeasible(List.of(r, a), r, lao(2027, 1, 5, 0, 0))).containsExactly(a);
    }
}
