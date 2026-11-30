package com.unitel.unicampaign.api.workspace;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA DEV-003 (PO 28/11/2026): thêm thành viên cần MEMBER_ADD; đổi vai trò / gỡ cần MEMBER_MANAGE; sửa workspace cần
 * WORKSPACE_UPDATE. Kết hợp với ma trận mặc định V6 (ADMIN chỉ có MEMBER_ADD — xem PermissionEvaluatorTest) thì ADMIN
 * thêm được, đổi vai trò / gỡ / sửa workspace → 403.
 */
class MemberControllerPermissionTest {

    private static String preAuthorize(Class<?> type, String methodName) {
        Method m = Arrays.stream(type.getDeclaredMethods()).filter(x -> x.getName().equals(methodName)).findFirst()
                .orElseThrow();
        return m.getAnnotation(PreAuthorize.class).value();
    }

    @Test
    @DisplayName("POST thành viên cần MEMBER_ADD; PUT vai trò và DELETE cần MEMBER_MANAGE; PUT workspace cần WORKSPACE_UPDATE")
    void permissionPerEndpoint() {
        assertThat(preAuthorize(MemberController.class, "add")).isEqualTo("@perm.hasForPath(#id, 'MEMBER_ADD')");
        assertThat(preAuthorize(MemberController.class, "changeRole")).isEqualTo("@perm.hasForPath(#id, 'MEMBER_MANAGE')");
        assertThat(preAuthorize(MemberController.class, "remove")).isEqualTo("@perm.hasForPath(#id, 'MEMBER_MANAGE')");
        assertThat(preAuthorize(WorkspaceController.class, "update")).isEqualTo("@perm.hasIn(#id, 'WORKSPACE_UPDATE')");
    }

    @Test
    @DisplayName("QA DEV-102: GET workspace theo ma trận WORKSPACE_VIEW (như danh sách thành viên), không chỉ 'là thành viên'")
    void viewWorkspaceFollowsMatrix() {
        assertThat(preAuthorize(WorkspaceController.class, "get")).isEqualTo("@perm.hasIn(#id, 'WORKSPACE_VIEW')");
        assertThat(preAuthorize(MemberController.class, "list")).contains("'WORKSPACE_VIEW'");
    }
}
