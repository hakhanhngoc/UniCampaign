package com.unitel.unicampaign.api.common;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.permission.PermissionEvaluator;
import com.unitel.unicampaign.domain.workspace.MemberRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Bean {@code @perm} cho SpEL: {@code @PreAuthorize("@perm.has('MEMBER_MANAGE')")}.
 *
 * <ul>
 *   <li>{@link #has(String)} — endpoint 🏢: workspace lấy từ X-Workspace-Id (thiếu → 400 WORKSPACE_REQUIRED).</li>
 *   <li>{@link #hasForPath(Long, String)} — {@code /workspaces/{id}/members/**}: path id phải trùng header.</li>
 *   <li>{@link #hasIn(Long, String)} / {@link #isMemberOf(Long)} — {@code /workspaces/{id}}: workspace theo path,
 *       không cần header.</li>
 * </ul>
 * Trả false → Spring Security ném AccessDeniedException → 403 FORBIDDEN. Exception nghiệp vụ (400) ném trực
 * tiếp từ đây xuyên qua SpEL tới GlobalExceptionHandler (xem MethodSecurityPropagationTest).
 */
@Component("perm")
@RequiredArgsConstructor
public class PermissionGuard {

    private final WorkspaceContext workspaceContext;
    private final PermissionEvaluator evaluator;

    public boolean has(String permission) {
        long workspaceId = workspaceContext.requireWorkspaceId();
        return evaluator.hasPermission(CurrentUser.orNull(), workspaceId, permission);
    }

    public boolean hasForPath(Long pathWorkspaceId, String permission) {
        long workspaceId = workspaceContext.requireWorkspaceId();
        if (!Objects.equals(pathWorkspaceId, workspaceId)) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.workspaceMismatch",
                    "X-Workspace-Id không khớp với workspace trong đường dẫn");
        }
        return evaluator.hasPermission(CurrentUser.orNull(), workspaceId, permission);
    }

    public boolean hasIn(Long workspaceId, String permission) {
        return workspaceId != null && evaluator.hasPermission(CurrentUser.orNull(), workspaceId, permission);
    }

    public boolean isMemberOf(Long workspaceId) {
        return workspaceId != null && evaluator.isActiveMember(CurrentUser.orNull(), workspaceId);
    }

    /**
     * Người gọi là thành viên ACTIVE của workspace trong X-Workspace-Id (SUPER_ADMIN luôn đúng), không cần quyền cụ thể
     * — cho dữ liệu của chính người gọi trong workspace, vd. thông báo (SRS BR-23.1). Thiếu header → 400.
     */
    public boolean inWorkspace() {
        return evaluator.isActiveMember(CurrentUser.orNull(), workspaceContext.requireWorkspaceId());
    }

    /**
     * SRS UniCampaign BR-08.9 / BR-20.4: người gọi là Thành viên (MEMBER) của workspace trong X-Workspace-Id, nên chỉ
     * được sửa / tạm dừng / tiếp tục / huỷ chiến dịch do mình tạo. SUPER_ADMIN, OWNER, ADMIN → false.
     */
    public boolean ownCampaignsOnly() {
        AuthUser u = CurrentUser.orNull();
        if (u == null || u.isSuperAdmin()) {
            return false;
        }
        long workspaceId = workspaceContext.requireWorkspaceId();
        return evaluator.activeRole(u.id(), workspaceId).map(r -> r == MemberRole.MEMBER).orElse(false);
    }

    public boolean superAdmin() {
        AuthUser u = CurrentUser.orNull();
        return u != null && u.isSuperAdmin();
    }
}
