package com.unitel.unicampaign.domain.audit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    AuditLogRepository repo;

    AuditService service;

    final Pageable page = PageRequest.of(0, 10);

    @BeforeEach
    void setUp() {
        service = new AuditService(repo);
    }

    @Test
    @DisplayName("Không lọc thời gian → truyền mốc rất xa, KHÔNG truyền null (PostgreSQL lỗi 42P18 với ? IS NULL kiểu thời gian)")
    void nullTimeBoundsBecomeSentinels() {
        service.search(new AuditFilter(null, null, null, null, null, null), page);

        verify(repo).search(isNull(), isNull(), isNull(), isNull(), isNull(),
                eq(AuditService.NO_LOWER_BOUND), eq(AuditService.NO_UPPER_BOUND), eq(page));
    }

    @Test
    @DisplayName("Có from/to → giữ nguyên; actor thành pattern LIKE chữ thường")
    void givenBoundsPassThrough() {
        Instant from = Instant.parse("2026-11-01T00:00:00Z");
        Instant to = Instant.parse("2026-11-02T00:00:00Z");

        service.search(new AuditFilter("Super", " LOGIN ", null, 7L, from, to), page);

        verify(repo).search(eq("%super%"), eq("LOGIN"), isNull(), eq(7L), isNull(), eq(from), eq(to), any());
    }

    @Test
    @DisplayName("Lọc theo trạng thái thao tác (QA DEV-001) → truyền nguyên giá trị FAILED")
    void statusFilterPassThrough() {
        service.search(new AuditFilter(null, null, null, null, null, null, AuditStatus.FAILED), page);

        verify(repo).search(isNull(), isNull(), isNull(), isNull(), eq(AuditStatus.FAILED),
                eq(AuditService.NO_LOWER_BOUND), eq(AuditService.NO_UPPER_BOUND), eq(page));
    }
}
