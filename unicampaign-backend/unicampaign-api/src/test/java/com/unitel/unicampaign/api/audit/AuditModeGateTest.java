package com.unitel.unicampaign.api.audit;

import com.unitel.unicampaign.api.audit.dto.AuditLogDto;
import com.unitel.unicampaign.domain.audit.AuditLog;
import com.unitel.unicampaign.domain.audit.external.AuditSettings;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditModeGateTest {

    private static AuditLog log() {
        AuditLog a = new AuditLog();
        a.setId(1L);
        a.setActor("admin");
        a.setActionType("TEST");
        a.setEntityType("UMONEY_GATEWAY");
        a.setDetailJson("{\"params\":{}}");
        a.setRequestId("req-1");
        a.setCreatedAt(Instant.parse("2026-12-22T03:00:00Z"));
        return a;
    }

    @Test
    @DisplayName("PROD: danh sách không trả detailJson và số lần gọi ngoài")
    void prodHidesDetail() {
        AuditLogDto d = AuditLogDto.from(log(), false, Map.of("req-1", 2L));
        assertThat(d.detailJson()).isNull();
        assertThat(d.externalCallCount()).isNull();
    }

    @Test
    @DisplayName("DEV: trả detailJson và số lần gọi ngoài theo requestId (không có → 0)")
    void devShowsDetail() {
        AuditLogDto d = AuditLogDto.from(log(), true, Map.of("req-1", 2L));
        assertThat(d.detailJson()).isEqualTo("{\"params\":{}}");
        assertThat(d.externalCallCount()).isEqualTo(2L);
        assertThat(AuditLogDto.from(log(), true, Map.of()).externalCallCount()).isZero();
    }

    @Test
    @DisplayName("nội dung gọi ngoài: PROD → 403 FORBIDDEN, DEV → cho qua")
    void requireDev() {
        assertThatThrownBy(() -> AuditLogController.requireDev(new AuditSettings("PROD")))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatCode(() -> AuditLogController.requireDev(new AuditSettings("DEV"))).doesNotThrowAnyException();
    }
}
