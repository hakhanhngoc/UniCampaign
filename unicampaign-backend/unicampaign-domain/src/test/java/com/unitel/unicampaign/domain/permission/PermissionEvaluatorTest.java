package com.unitel.unicampaign.domain.permission;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.workspace.MemberRole;
import com.unitel.unicampaign.domain.workspace.MemberStatus;
import com.unitel.unicampaign.domain.workspace.WorkspaceMemberRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermissionEvaluatorTest {

    @Mock
    WorkspaceMemberRepository memberRepo;
    @Mock
    RolePermissionService rolePermissions;

    PermissionEvaluator evaluator;

    final AuthUser superAdmin = new AuthUser(1L, "superadmin", SystemRole.SUPER_ADMIN, null);
    final AuthUser user = new AuthUser(2L, "member_bsd", SystemRole.USER, null);

    @BeforeEach
    void setUp() {
        evaluator = new PermissionEvaluator(memberRepo, rolePermissions);
    }

    @Test
    void superAdminBypassesWithoutMembership() {
        assertThat(evaluator.hasPermission(superAdmin, 10L, "SECRET_KEY_MANAGE")).isTrue();
        assertThat(evaluator.isActiveMember(superAdmin, 10L)).isTrue();
        verifyNoInteractions(memberRepo, rolePermissions);
    }

    @Test
    void anonymousDenied() {
        assertThat(evaluator.hasPermission(null, 10L, "WORKSPACE_VIEW")).isFalse();
    }

    @Test
    void nonMemberDenied() {
        when(memberRepo.findRole(2L, 10L, MemberStatus.ACTIVE, WorkspaceStatus.ACTIVE)).thenReturn(Optional.empty());
        assertThat(evaluator.hasPermission(user, 10L, "WORKSPACE_VIEW")).isFalse();
        assertThat(evaluator.isActiveMember(user, 10L)).isFalse();
    }

    @Test
    void memberWithPermissionAllowed() {
        when(memberRepo.findRole(2L, 10L, MemberStatus.ACTIVE, WorkspaceStatus.ACTIVE))
                .thenReturn(Optional.of(MemberRole.MEMBER));
        when(rolePermissions.permissionsOf(MemberRole.MEMBER)).thenReturn(List.of("WORKSPACE_VIEW", "REPORT_VIEW"));
        assertThat(evaluator.hasPermission(user, 10L, "REPORT_VIEW")).isTrue();
    }

    @Test
    void memberWithoutPermissionDenied() {
        when(memberRepo.findRole(anyLong(), anyLong(), any(), any())).thenReturn(Optional.of(MemberRole.MEMBER));
        when(rolePermissions.permissionsOf(MemberRole.MEMBER)).thenReturn(List.of("WORKSPACE_VIEW"));
        assertThat(evaluator.hasPermission(user, 10L, "MEMBER_MANAGE")).isFalse();
    }

    @Test
    void effectivePermissionsForSuperAdminIsFullCatalog() {
        assertThat(evaluator.effectivePermissions(superAdmin, null)).containsExactlyElementsOf(Permission.allCodes());
        assertThat(evaluator.effectivePermissions(user, null)).isEmpty();
    }

    /** Ma trận mặc định của ADMIN sau V6 (QA DEV-003, PO 28/11/2026) — giữ khớp V6__split_member_permissions.sql. */
    static final List<String> DEFAULT_ADMIN = List.of("WORKSPACE_VIEW", "MEMBER_ADD", "CAMPAIGN_VIEW", "CAMPAIGN_CREATE",
            "CAMPAIGN_UPDATE", "CAMPAIGN_SUBMIT", "CAMPAIGN_APPROVE", "CAMPAIGN_DELETE", "SEGMENT_MANAGE", "REPORT_VIEW");

    @Test
    @DisplayName("Danh mục quyền có 16 mã (SRS UC-20), MEMBER_ADD thuộc nhóm MEMBER và đứng trước MEMBER_MANAGE")
    void catalogHasMemberAdd() {
        assertThat(Permission.allCodes()).hasSize(16).contains("MEMBER_ADD", "MEMBER_MANAGE");
        assertThat(Permission.MEMBER_ADD.group()).isEqualTo(PermissionGroup.MEMBER);
        assertThat(Permission.MEMBER_ADD.ordinal()).isLessThan(Permission.MEMBER_MANAGE.ordinal());
    }

    @Test
    @DisplayName("V14 (SRS BR-20.3): SEGMENT_VIEW, CAMPAIGN_CANCEL, AUDIT_VIEW tách riêng, đúng nhóm và thứ tự hiển thị của ma trận SRS")
    void catalogSplitViewCancelAudit() {
        assertThat(Permission.SEGMENT_VIEW.group()).isEqualTo(PermissionGroup.SEGMENT);
        assertThat(Permission.CAMPAIGN_CANCEL.group()).isEqualTo(PermissionGroup.CAMPAIGN);
        assertThat(Permission.AUDIT_VIEW.group()).isEqualTo(PermissionGroup.REPORT);
        assertThat(Permission.allCodes()).containsSubsequence("CAMPAIGN_APPROVE", "CAMPAIGN_CANCEL", "CAMPAIGN_DELETE",
                "SEGMENT_VIEW", "SEGMENT_MANAGE", "SECRET_KEY_MANAGE", "REPORT_VIEW", "AUDIT_VIEW");
    }

    @Test
    @DisplayName("ADMIN với ma trận mặc định mới: thêm thành viên được (MEMBER_ADD), đổi vai trò / gỡ / sửa workspace bị từ chối")
    void adminDefaultMatrixAfterSplit() {
        when(memberRepo.findRole(3L, 10L, MemberStatus.ACTIVE, WorkspaceStatus.ACTIVE)).thenReturn(Optional.of(MemberRole.ADMIN));
        when(rolePermissions.permissionsOf(MemberRole.ADMIN)).thenReturn(DEFAULT_ADMIN);
        AuthUser admin = new AuthUser(3L, "admin_bsd", SystemRole.USER, null);

        assertThat(evaluator.hasPermission(admin, 10L, "MEMBER_ADD")).isTrue();       // POST …/members
        assertThat(evaluator.hasPermission(admin, 10L, "MEMBER_MANAGE")).isFalse();   // PUT …/role, DELETE …/members/{id}
        assertThat(evaluator.hasPermission(admin, 10L, "WORKSPACE_UPDATE")).isFalse(); // PUT /workspaces/{id}
        assertThat(DEFAULT_ADMIN).hasSize(10);
    }
}
