package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignChainService.Role;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupStatus;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.AddResult;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.DeleteResult;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.Tree;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignGroupServiceTest {

    static final long WS = 5L;
    static final long GID = 3L;

    @Mock CampaignGroupRepository groups;
    @Mock CampaignRepository campaigns;

    CampaignGroupService service;
    CampaignGroup group;

    @BeforeEach
    void setUp() {
        service = new CampaignGroupService(groups, campaigns, new CampaignChainService(campaigns));
        group = new CampaignGroup();
        group.setId(GID);
        group.setWorkspaceId(WS);
        group.setName("Tết 2027");
        group.setStatus(GroupStatus.ACTIVE);
        lenient().when(groups.findByIdAndWorkspaceIdAndStatus(GID, WS, GroupStatus.ACTIVE)).thenReturn(Optional.of(group));
        lenient().when(campaigns.statusCountsByGroups(anyCollection())).thenReturn(List.of());
        lenient().when(campaigns.groupsWithChainMembers(anyCollection(), anyCollection())).thenReturn(List.of());
        lenient().when(campaigns.chainMembers(anyCollection())).thenReturn(List.of());
    }

    static Campaign campaign(long id, String name, String createdBy) {
        Campaign c = new Campaign();
        c.setId(id);
        c.setWorkspaceId(WS);
        c.setCode("CP" + id);
        c.setName(name);
        c.setStatus(CampaignStatus.DRAFT);
        c.setType(CampaignType.STATIC);
        c.setCreatedBy(createdBy);
        c.setCreatedAt(Instant.parse("2026-07-01T00:00:00Z").plusSeconds(id));
        return c;
    }

    static void assertFields(UniCampaignException e, String... keys) {
        assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(e.getErrors()).extracting(FieldViolation::messageKey).containsExactly(keys);
    }

    // ───────────── tạo / sửa ─────────────

    @Test
    @DisplayName("Tạo nhóm: tên trim, chống trùng theo tên chuẩn hoá (không phân biệt hoa thường, dấu) → 409 GROUP_NAME_DUPLICATE")
    void createDuplicate() {
        when(groups.existsName(eq(WS), eq(GroupStatus.ACTIVE), eq("tet 2027"), isNull())).thenReturn(true);
        assertThatThrownBy(() -> service.create(WS, "  TẾT 2027 ", null, "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.GROUP_NAME_DUPLICATE));
        verify(groups, never()).save(any());
    }

    @Test
    @DisplayName("Tạo nhóm: tên trống (MSG-01), quá 255 ký tự (MSG-02), mô tả quá 500 (MSG-03)")
    void createValidation() {
        assertThatThrownBy(() -> service.create(WS, "  ", "x".repeat(501), "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertFields(e, "error.validation.groupName", "error.validation.groupDescription"));
        assertThatThrownBy(() -> service.create(WS, "x".repeat(256), null, "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertFields(e, "error.validation.groupNameLength"));
    }

    @Test
    @DisplayName("Tạo nhóm hợp lệ: ACTIVE, ghi người tạo, mô tả rỗng lưu null")
    void createOk() {
        when(groups.save(any())).thenAnswer(i -> i.getArgument(0));
        CampaignGroup g = service.create(WS, " Hè 2027 ", "  ", "owner");
        assertThat(g.getName()).isEqualTo("Hè 2027");
        assertThat(g.getDescription()).isNull();
        assertThat(g.getStatus()).isEqualTo(GroupStatus.ACTIVE);
        assertThat(g.getCreatedBy()).isEqualTo("owner");
    }

    @Test
    @DisplayName("Sửa nhóm: trùng tên với nhóm khác → 409; nhóm đã xoá → 404")
    void updateRules() {
        when(groups.existsName(eq(WS), eq(GroupStatus.ACTIVE), eq("he 2027"), eq(GID))).thenReturn(true);
        assertThatThrownBy(() -> service.update(WS, GID, "Hè 2027", null, "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.GROUP_NAME_DUPLICATE));
        assertThatThrownBy(() -> service.update(WS, 99L, "Mới", null, "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND);
                    assertThat(e.getMessageKey()).isEqualTo("error.notFound.campaignGroup");
                });
    }

    // ───────────── xoá ─────────────

    @Test
    @DisplayName("Xoá nhóm còn chuỗi chưa kết thúc → 409 GROUP_HAS_ACTIVE_CHAIN (P-07), nhóm giữ nguyên")
    void deleteBlockedByChain() {
        when(campaigns.countChainMembersInGroup(eq(GID), anyCollection())).thenReturn(2L);
        assertThatThrownBy(() -> service.delete(WS, GID, "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.GROUP_HAS_ACTIVE_CHAIN));
        assertThat(group.getStatus()).isEqualTo(GroupStatus.ACTIVE);
    }

    @Test
    @DisplayName("Xoá nhóm: mọi chiến dịch về Không thuộc nhóm, nhóm DELETED (không xoá chiến dịch)")
    void deleteUngroups() {
        Campaign a = campaign(1, "A", "owner");
        Campaign b = campaign(2, "B", "owner");
        a.setGroup(group);
        b.setGroup(group);
        when(campaigns.countChainMembersInGroup(eq(GID), anyCollection())).thenReturn(0L);
        when(campaigns.findInGroup(WS, GID)).thenReturn(List.of(a, b));

        DeleteResult r = service.delete(WS, GID, "owner");

        assertThat(r.ungrouped()).isEqualTo(2);
        assertThat(a.getGroup()).isNull();
        assertThat(b.getGroup()).isNull();
        assertThat(group.getStatus()).isEqualTo(GroupStatus.DELETED);
        assertThat(group.getUpdatedBy()).isEqualTo("owner");
    }

    // ───────────── thêm / gỡ ─────────────

    @Test
    @DisplayName("Thêm chiến dịch: bỏ qua chiến dịch đã thuộc nhóm khác, thuộc chuỗi, không do mình tạo (Thành viên)")
    void addCampaignsSkips() {
        Campaign free = campaign(1, "Tự do", "member");
        Campaign other = campaign(2, "Nhóm khác", "member");
        CampaignGroup g2 = new CampaignGroup();
        g2.setId(8L);
        other.setGroup(g2);
        Campaign chained = campaign(3, "Thuộc chuỗi", "member");
        chained.setRootCampaignId(3L);
        Campaign notMine = campaign(4, "Của người khác", "owner");
        when(campaigns.findInWorkspace(eq(WS), anyCollection())).thenReturn(List.of(free, other, chained, notMine));

        AddResult r = service.addCampaigns(WS, GID, List.of(1L, 2L, 3L, 4L, 5L, 1L), "member", true);

        assertThat(r.requested()).isEqualTo(5);
        assertThat(r.added()).containsExactly(free);
        assertThat(r.skipped()).isEqualTo(4);
        assertThat(free.getGroup()).isSameAs(group);
        assertThat(notMine.getGroup()).isNull();
    }

    @Test
    @DisplayName("Thêm chiến dịch: không chọn gì (MSG-11), quá 100 (MSG-22)")
    void addCampaignsLimits() {
        assertThatThrownBy(() -> service.addCampaigns(WS, GID, List.of(), "owner", false))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertFields(e, "error.validation.groupAddEmpty"));
        List<Long> many = java.util.stream.LongStream.rangeClosed(1, 101).boxed().toList();
        assertThatThrownBy(() -> service.addCampaigns(WS, GID, many, "owner", false))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertFields(e, "error.validation.groupAddMax"));
    }

    @Test
    @DisplayName("Gỡ khỏi nhóm: chiến dịch thuộc chuỗi → 409 CHAIN_LOCKED (MSG-23); không thuộc nhóm → 409 CONFLICT (MSG-17)")
    void removeCampaignRules() {
        Campaign chained = campaign(1, "Gốc", "owner");
        chained.setGroup(group);
        chained.setRootCampaignId(1L);
        when(campaigns.findInWorkspace(1L, WS)).thenReturn(Optional.of(chained));
        assertThatThrownBy(() -> service.removeCampaign(WS, GID, 1L, "owner", false))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.CHAIN_LOCKED);
                    assertThat(e.getMessageKey()).isEqualTo("error.CHAIN_LOCKED.groupRemove");
                });

        Campaign elsewhere = campaign(2, "Ngoài nhóm", "owner");
        when(campaigns.findInWorkspace(2L, WS)).thenReturn(Optional.of(elsewhere));
        assertThatThrownBy(() -> service.removeCampaign(WS, GID, 2L, "owner", false))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.CONFLICT);
                    assertThat(e.getMessageKey()).isEqualTo("error.CONFLICT.notInGroup");
                });

        Campaign plain = campaign(3, "Độc lập", "owner");
        plain.setGroup(group);
        when(campaigns.findInWorkspace(3L, WS)).thenReturn(Optional.of(plain));
        assertThat(service.removeCampaign(WS, GID, 3L, "owner", false).getGroup()).isNull();
    }

    // ───────────── cây ─────────────

    @Test
    @DisplayName("Cây: phân trang theo gốc + độc lập (mới trước), con đi cùng gốc; tìm giữ nguyên nhánh có dòng khớp")
    void tree() {
        Campaign root = campaign(1, "Gốc tháng 8", "owner");
        root.setRootCampaignId(1L);
        Campaign r2 = campaign(2, "Round 2", "owner");
        r2.setParentCampaignId(1L);
        r2.setRootCampaignId(1L);
        Campaign r3 = campaign(3, "Round 3", "owner");
        r3.setParentCampaignId(2L);
        r3.setRootCampaignId(1L);
        Campaign solo = campaign(4, "Khuyến mãi lẻ", "owner");
        for (Campaign c : List.of(root, r2, r3, solo)) {
            c.setGroup(group);
        }
        when(campaigns.findInGroup(WS, GID)).thenReturn(List.of(root, r2, r3, solo));

        Tree page0 = service.tree(WS, GID, null, 0, 1, Instant.parse("2026-07-20T00:00:00Z"));
        assertThat(page0.totalItems()).isEqualTo(2);
        assertThat(page0.totalPages()).isEqualTo(2);
        assertThat(page0.chainCount()).isEqualTo(1);
        assertThat(page0.independentCount()).isEqualTo(1);
        assertThat(page0.items()).singleElement().satisfies(n -> {
            assertThat(n.campaign()).isSameAs(solo);
            assertThat(n.role()).isEqualTo(Role.INDEPENDENT);
        });

        Tree page1 = service.tree(WS, GID, null, 1, 1, Instant.parse("2026-07-20T00:00:00Z"));
        assertThat(page1.items()).singleElement().satisfies(n -> {
            assertThat(n.role()).isEqualTo(Role.ROOT);
            assertThat(n.chainSize()).isEqualTo(3);
            assertThat(n.children()).singleElement().satisfies(k -> {
                assertThat(k.campaign()).isSameAs(r2);
                assertThat(k.depth()).isEqualTo(1);
                assertThat(k.children()).extracting(x -> x.campaign().getId()).containsExactly(3L);
            });
        });

        Tree found = service.tree(WS, GID, "round 3", 0, 10, Instant.parse("2026-07-20T00:00:00Z"));
        assertThat(found.totalItems()).isEqualTo(1);
        assertThat(found.items().get(0).match()).isFalse();
        assertThat(found.items().get(0).children().get(0).children().get(0).match()).isTrue();
    }

    @Test
    @DisplayName("Nút Tạo chiến dịch kế thừa: nhóm trống → EMPTY; không chiến dịch nào làm nguồn được → NO_SOURCE")
    void inheritBlocked() {
        when(campaigns.findInGroup(WS, GID)).thenReturn(Collections.emptyList());
        assertThat(service.tree(WS, GID, null, 0, 10, Instant.now()).inheritBlocked()).isEqualTo("EMPTY");

        Campaign event = campaign(1, "Theo sự kiện", "owner");
        event.setType(CampaignType.EVENT);
        event.setGroup(group);
        when(campaigns.findInGroup(WS, GID)).thenReturn(List.of(event));
        assertThat(service.tree(WS, GID, null, 0, 10, Instant.now()).inheritBlocked()).isEqualTo("NO_SOURCE");
    }
}
