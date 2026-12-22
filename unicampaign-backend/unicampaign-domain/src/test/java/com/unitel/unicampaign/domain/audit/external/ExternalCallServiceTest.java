package com.unitel.unicampaign.domain.audit.external;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExternalCallServiceTest {

    private final ExternalCallRepository repo = mock(ExternalCallRepository.class);
    private final ExternalCallService service = new ExternalCallService(repo);

    @Test
    @DisplayName("mẫu tìm 'chứa' giữ nguyên hoa thường, escape % _ ! bằng '!'")
    void containsPattern() {
        assertThat(ExternalCallService.containsPattern("  Tok_1%! ")).isEqualTo("%Tok!_1!%!!%");
        assertThat(ExternalCallService.containsPattern(" ")).isNull();
        assertThat(ExternalCallService.containsPattern(null)).isNull();
    }

    @Test
    @DisplayName("đếm theo requestId: bỏ null / trống, không truy vấn khi rỗng")
    void countByRequestIds() {
        assertThat(service.countByRequestIds(java.util.Arrays.asList(null, " "))).isEmpty();
        verifyNoInteractions(repo);
        when(repo.countByRequestIds(List.of("a", "b"))).thenReturn(List.<Object[]>of(new Object[]{"a", 2L}));
        assertThat(service.countByRequestIds(List.of("a", "b", "a"))).isEqualTo(Map.of("a", 2L));
    }

    @Test
    @DisplayName("chế độ: chỉ 'DEV' (không phân biệt hoa thường) là DEV; trống / lạ → PROD")
    void modeParse() {
        assertThat(AuditMode.parse(" dev ")).isEqualTo(AuditMode.DEV);
        assertThat(AuditMode.parse("PROD")).isEqualTo(AuditMode.PROD);
        assertThat(AuditMode.parse("")).isEqualTo(AuditMode.PROD);
        assertThat(AuditMode.parse(null)).isEqualTo(AuditMode.PROD);
        assertThat(AuditMode.parse("debug")).isEqualTo(AuditMode.PROD);
    }
}
