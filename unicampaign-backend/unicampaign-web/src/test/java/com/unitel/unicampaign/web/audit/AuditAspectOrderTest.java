package com.unitel.unicampaign.web.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.audit.AuditWriter;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.aop.interceptor.ExposeInvocationInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authorization.method.AuthorizationInterceptorsOrder;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

/**
 * QA DEV-001 tiêu chí 4: AuditAspect phải bọc NGOÀI interceptor {@code @PreAuthorize}, nên thao tác bị từ chối quyền
 * (403) hoặc {@code @perm} ném 400 cũng ghi một bản ghi FAILED — exception vẫn đi ra nguyên vẹn. Context Spring tối
 * thiểu (method security + AspectJ proxy như ứng dụng thật), không DB.
 */
@SpringJUnitConfig(AuditAspectOrderTest.Config.class)
class AuditAspectOrderTest {

    @Autowired
    Guarded guarded;

    @Autowired
    AuditWriter writer;

    @BeforeEach
    void reset() {
        Mockito.reset(writer);
    }

    private AuditWriter.AuditEvent written() {
        ArgumentCaptor<AuditWriter.AuditEvent> ev = ArgumentCaptor.forClass(AuditWriter.AuditEvent.class);
        verify(writer).writeAsync(ev.capture());
        return ev.getValue();
    }

    @Test
    @DisplayName("Order của aspect: sau ExposeInvocationInterceptor (bind tham số), trước interceptor @PreAuthorize")
    void orderSitsBetweenExposeInvocationAndPreAuthorize() {
        assertThat(AuditAspect.ORDER).isGreaterThan(ExposeInvocationInterceptor.INSTANCE.getOrder())
                .isLessThan(AuthorizationInterceptorsOrder.PRE_AUTHORIZE.getOrder());
    }

    @Test
    @WithMockUser
    @DisplayName("@PreAuthorize trả false (403) → nhật ký FAILED / FORBIDDEN, AccessDeniedException được ném lại")
    void deniedIsAudited() {
        assertThatThrownBy(() -> guarded.denied(5L)).isInstanceOf(AccessDeniedException.class);

        AuditWriter.AuditEvent ev = written();
        assertThat(ev.status()).isEqualTo(AuditStatus.FAILED);
        assertThat(ev.errorCode()).isEqualTo("FORBIDDEN");
        assertThat(ev.actionType()).isEqualTo("APPROVE");
        assertThat(ev.entityId()).isEqualTo("5");
    }

    @Test
    @WithMockUser
    @DisplayName("@perm ném 400 WORKSPACE_REQUIRED → nhật ký FAILED / WORKSPACE_REQUIRED, exception nguyên vẹn")
    void permBadRequestIsAudited() {
        assertThatThrownBy(() -> guarded.missingHeader())
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.WORKSPACE_REQUIRED));

        assertThat(written().errorCode()).isEqualTo("WORKSPACE_REQUIRED");
    }

    @Test
    @WithMockUser
    @DisplayName("Qua kiểm tra quyền và thành công → nhật ký SUCCESS như cũ")
    void allowedIsAuditedAsSuccess() {
        assertThat(guarded.allowed(9L)).isEqualTo("ok-9");

        AuditWriter.AuditEvent ev = written();
        assertThat(ev.status()).isEqualTo(AuditStatus.SUCCESS);
        assertThat(ev.errorCode()).isNull();
    }

    @Configuration
    @EnableMethodSecurity
    @EnableAspectJAutoProxy
    static class Config {

        @Bean
        AuditWriter auditWriter() {
            return Mockito.mock(AuditWriter.class);
        }

        @Bean
        AuditAspect auditAspect(AuditWriter writer) {
            return new AuditAspect(writer, new ObjectMapper().findAndRegisterModules());
        }

        @Bean("perm")
        PermStub perm() {
            return new PermStub();
        }

        @Bean
        Guarded guarded() {
            return new Guarded();
        }
    }

    public static class PermStub {
        public boolean has(String permission) {
            if ("NO_HEADER".equals(permission)) {
                throw new UniCampaignException(ErrorCode.WORKSPACE_REQUIRED, "Thiếu header X-Workspace-Id");
            }
            return "OK".equals(permission);
        }
    }

    public static class Guarded {
        @PreAuthorize("@perm.has('DENY')")
        @Auditable(actionType = "APPROVE", entityType = "CAMPAIGN", entityId = "#id")
        public void denied(Long id) {
            // không bao giờ chạy tới
        }

        @PreAuthorize("@perm.has('NO_HEADER')")
        @Auditable(actionType = "UPDATE", entityType = "CAMPAIGN")
        public void missingHeader() {
            // không bao giờ chạy tới
        }

        @PreAuthorize("@perm.has('OK')")
        @Auditable(actionType = "UPDATE", entityType = "CAMPAIGN", entityId = "#id")
        public String allowed(Long id) {
            return "ok-" + id;
        }
    }
}
