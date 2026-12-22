package com.unitel.unicampaign.domain.audit.external;

import java.time.Instant;

/** Một dòng của danh sách nhật ký gọi ngoài — không kèm header / body (có thể rất lớn). */
public record ExternalCallSummary(
        Long id,
        ExternalSystem system,
        String operation,
        String method,
        String url,
        Integer responseStatus,
        String error,
        Long durationMs,
        Instant startedAt,
        ExternalCallSource source,
        String requestId,
        Long actorId,
        Long workspaceId
) {
}
