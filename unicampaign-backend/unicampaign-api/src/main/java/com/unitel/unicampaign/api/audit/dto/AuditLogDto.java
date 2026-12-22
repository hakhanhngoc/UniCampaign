package com.unitel.unicampaign.api.audit.dto;

import com.unitel.unicampaign.domain.audit.AuditLog;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.common.Times;

import java.time.OffsetDateTime;
import java.util.Map;

public record AuditLogDto(
        Long id,
        String actor,
        String actionType,
        String entityType,
        String entityId,
        String summary,
        String detailJson,
        Long workspaceId,
        String ip,
        OffsetDateTime createdAt,
        /* QA DEV-001: SUCCESS | FAILED; errorCode = statusCode client nhận khi FAILED, null khi SUCCESS */
        AuditStatus status,
        String errorCode,
        /* Số lần gọi hệ thống ngoài trong thao tác này (V30); null ở chế độ PROD */
        Long externalCallCount
) {
    /**
     * @param dev    chế độ DEV: trả {@code detailJson} và {@code externalCallCount}; PROD: cả hai null
     * @param counts requestId → số lần gọi ngoài (chỉ dùng khi dev)
     */
    public static AuditLogDto from(AuditLog a, boolean dev, Map<String, Long> counts) {
        return new AuditLogDto(a.getId(), a.getActor(), a.getActionType(), a.getEntityType(), a.getEntityId(),
                a.getSummary(), dev ? a.getDetailJson() : null, a.getWorkspaceId(), a.getClientIp(),
                Times.toOffset(a.getCreatedAt()),
                a.getStatus() == null ? AuditStatus.SUCCESS : a.getStatus(), a.getErrorCode(),
                dev ? (a.getRequestId() == null ? 0L : counts.getOrDefault(a.getRequestId(), 0L)) : null);
    }
}
