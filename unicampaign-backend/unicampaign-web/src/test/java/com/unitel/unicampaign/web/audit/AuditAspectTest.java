package com.unitel.unicampaign.web.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.audit.AuditWriter;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.workspace.WorkspaceStatus;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SpEL trên record (#result.user.username, #req.status.name()), che secret trong detailJson. */
public class AuditAspectTest {

    final AuditWriter writer = mock(AuditWriter.class);
    final AuditAspect aspect = new AuditAspect(writer, new ObjectMapper().findAndRegisterModules());

    public record Login(String username, String password) {
    }

    public record UserView(Long id, String username) {
    }

    public record Tokens(String accessToken, String refreshToken, long expiresIn, UserView user) {
    }

    public record StatusReq(WorkspaceStatus status) {
    }

    public record Ws(Long id, String code) {
    }

    public static class FakeController {
        @Auditable(actionType = "LOGIN", entityType = "USER",
                actor = "#result != null ? #result.user.username : #req.username?.trim()?.toLowerCase()",
                actorId = "#result?.user?.id", entityId = "#result?.user?.id", summary = "'Đăng nhập bằng mật khẩu'")
        public ApiResponse<Tokens> login(Login req) {
            return null;
        }

        @Auditable(actionType = "UPDATE", entityType = "WORKSPACE",
                actionTypeExpr = "#req.status.name() == 'LOCKED' ? 'LOCK' : 'UNLOCK'",
                entityId = "#id", workspaceId = "#id",
                summary = "(#req.status.name() == 'LOCKED' ? 'Khoá' : 'Mở khoá') + ' workspace ' + #result.code")
        public ApiResponse<Ws> status(Long id, StatusReq req) {
            return null;
        }

        @Auditable(actionType = "EXPORT", entityType = "AUDIT_LOG",
                workspaceId = "#currentUser != null && #currentUser.isSuperAdmin() ? null : #workspaceHeader")
        public ApiResponse<Ws> export(String actor) {
            return null;
        }
    }

    private static Method method(String name) {
        for (Method m : FakeController.class.getMethods()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        throw new IllegalArgumentException(name);
    }

    /** join point giả: proceed() trả {@code result} hoặc ném {@code error}. */
    private ProceedingJoinPoint joinPoint(String name, Object[] args, Object result, Throwable error) throws Throwable {
        ProceedingJoinPoint jp = mock(ProceedingJoinPoint.class);
        MethodSignature sig = mock(MethodSignature.class);
        when(sig.getMethod()).thenReturn(method(name));
        when(jp.getSignature()).thenReturn(sig);
        when(jp.getArgs()).thenReturn(args);
        if (error != null) {
            when(jp.proceed()).thenThrow(error);
        } else {
            when(jp.proceed()).thenReturn(result);
        }
        return jp;
    }

    private AuditWriter.AuditEvent written() {
        ArgumentCaptor<AuditWriter.AuditEvent> ev = ArgumentCaptor.forClass(AuditWriter.AuditEvent.class);
        verify(writer).writeAsync(ev.capture());
        return ev.getValue();
    }

    private AuditWriter.AuditEvent build(String name, Object[] args, Object result, AuthUser current, Long wsHeader) {
        Method m = method(name);
        return aspect.buildEvent(m, args, m.getAnnotation(Auditable.class), result, current, wsHeader,
                "10.0.0.1", "JUnit", "req-1");
    }

    @Test
    void loginResolvesActorFromResultAndMasksSecrets() {
        var result = ApiResponse.ok(new Tokens("access.jwt.value", "refresh-raw", 1800,
                new UserView(5L, "owner_bsd")));
        AuditWriter.AuditEvent ev = build("login", new Object[]{new Login("Owner_BSD", "s3cret!")}, result, null, null);

        assertThat(ev.actionType()).isEqualTo("LOGIN");
        assertThat(ev.actor()).isEqualTo("owner_bsd");
        assertThat(ev.actorId()).isEqualTo(5L);
        assertThat(ev.entityId()).isEqualTo("5");
        assertThat(ev.summary()).isEqualTo("Đăng nhập bằng mật khẩu");
        assertThat(ev.clientIp()).isEqualTo("10.0.0.1");
        assertThat(ev.detailJson())
                .contains("\"password\":\"***\"", "\"accessToken\":\"***\"", "\"refreshToken\":\"***\"")
                .doesNotContain("s3cret!", "access.jwt.value", "refresh-raw");
    }

    @Test
    void statusChangeUsesExpressionsAndCurrentUser() {
        AuthUser sa = new AuthUser(1L, "superadmin", SystemRole.SUPER_ADMIN, 3L);
        AuditWriter.AuditEvent ev = build("status", new Object[]{7L, new StatusReq(WorkspaceStatus.LOCKED)},
                ApiResponse.ok(new Ws(7L, "BSD")), sa, null);

        assertThat(ev.actionType()).isEqualTo("LOCK");
        assertThat(ev.actor()).isEqualTo("superadmin");
        assertThat(ev.actorId()).isEqualTo(1L);
        assertThat(ev.entityId()).isEqualTo("7");
        assertThat(ev.workspaceId()).isEqualTo(7L);
        assertThat(ev.summary()).isEqualTo("Khoá workspace BSD");

        AuditWriter.AuditEvent unlock = build("status", new Object[]{7L, new StatusReq(WorkspaceStatus.ACTIVE)},
                ApiResponse.ok(new Ws(7L, "BSD")), sa, null);
        assertThat(unlock.actionType()).isEqualTo("UNLOCK");
    }

    @Test
    void workspaceHeaderVariableAndDefaultEntityId() {
        AuthUser owner = new AuthUser(2L, "owner_bsd", SystemRole.USER, null);
        AuditWriter.AuditEvent ev = build("export", new Object[]{"adm"}, ApiResponse.ok(new Ws(9L, "X")), owner, 10L);
        assertThat(ev.workspaceId()).isEqualTo(10L);
        assertThat(ev.entityId()).isEqualTo("9");

        AuthUser sa = new AuthUser(1L, "superadmin", SystemRole.SUPER_ADMIN, null);
        assertThat(build("export", new Object[]{"adm"}, ApiResponse.ok(null), sa, 10L).workspaceId()).isNull();
    }

    @Test
    @DisplayName("Method ném UniCampaignException → ghi FAILED kèm mã lỗi, exception được ném lại nguyên vẹn")
    void failureIsRecordedAndRethrown() throws Throwable {
        UniCampaignException boom = new UniCampaignException(ErrorCode.INVALID_TRANSITION, "Sai trạng thái", "RUNNING");
        Method m = method("status");
        ProceedingJoinPoint jp = joinPoint("status", new Object[]{7L, new StatusReq(WorkspaceStatus.LOCKED)}, null, boom);

        assertThatThrownBy(() -> aspect.intercept(jp, m.getAnnotation(Auditable.class))).isSameAs(boom);

        AuditWriter.AuditEvent ev = written();
        assertThat(ev.status()).isEqualTo(AuditStatus.FAILED);
        assertThat(ev.errorCode()).isEqualTo("INVALID_TRANSITION");
        assertThat(ev.actionType()).isEqualTo("LOCK");
        assertThat(ev.entityId()).isEqualTo("7");
        assertThat(ev.workspaceId()).isEqualTo(7L);
        assertThat(ev.summary()).isNull();                 // biểu thức dùng #result.code → không có kết quả
    }

    @Test
    @DisplayName("Method thành công → ghi SUCCESS, không có mã lỗi, trả nguyên kết quả")
    void successIsRecordedAsBefore() throws Throwable {
        Method m = method("status");
        var result = ApiResponse.ok(new Ws(7L, "BSD"));
        ProceedingJoinPoint jp = joinPoint("status", new Object[]{7L, new StatusReq(WorkspaceStatus.ACTIVE)}, result, null);

        assertThat(aspect.intercept(jp, m.getAnnotation(Auditable.class))).isSameAs(result);

        AuditWriter.AuditEvent ev = written();
        assertThat(ev.status()).isEqualTo(AuditStatus.SUCCESS);
        assertThat(ev.errorCode()).isNull();
        assertThat(ev.summary()).isEqualTo("Mở khoá workspace BSD");
    }

    @Test
    @DisplayName("Đăng nhập sai: actor = username đã nhập (chữ thường), actorId/entityId null, mật khẩu vẫn bị che")
    void failedLoginUsesTypedUsername() {
        Method m = method("login");
        UniCampaignException bad = UniCampaignException.withKey(ErrorCode.UNAUTHORIZED,
                "error.UNAUTHORIZED.badCredentials", "Sai tên đăng nhập hoặc mật khẩu");
        AuditWriter.AuditEvent ev = aspect.buildEvent(m, new Object[]{new Login(" Owner_BSD ", "s3cret!")},
                m.getAnnotation(Auditable.class), null, bad, null, null, "10.0.0.1", "JUnit", "req-2");

        assertThat(ev.status()).isEqualTo(AuditStatus.FAILED);
        assertThat(ev.errorCode()).isEqualTo("UNAUTHORIZED");
        assertThat(ev.actionType()).isEqualTo("LOGIN");
        assertThat(ev.entityType()).isEqualTo("USER");
        assertThat(ev.actor()).isEqualTo("owner_bsd");
        assertThat(ev.actorId()).isNull();
        assertThat(ev.entityId()).isNull();
        assertThat(ev.workspaceId()).isNull();
        assertThat(ev.detailJson()).contains("\"password\":\"***\"").doesNotContain("s3cret!");
    }

    @Test
    @DisplayName("Mã lỗi theo statusCode client nhận: từ chối quyền → FORBIDDEN, xung đột → CONFLICT, khác → INTERNAL_ERROR")
    void errorCodeMapping() {
        assertThat(AuditAspect.errorCodeOf(new AccessDeniedException("x"))).isEqualTo("FORBIDDEN");
        assertThat(AuditAspect.errorCodeOf(new UniCampaignException(ErrorCode.WORKSPACE_REQUIRED, "x")))
                .isEqualTo("WORKSPACE_REQUIRED");
        assertThat(AuditAspect.errorCodeOf(new DataIntegrityViolationException("x"))).isEqualTo("CONFLICT");
        assertThat(AuditAspect.errorCodeOf(new IllegalStateException("x"))).isEqualTo("INTERNAL_ERROR");
    }
}
