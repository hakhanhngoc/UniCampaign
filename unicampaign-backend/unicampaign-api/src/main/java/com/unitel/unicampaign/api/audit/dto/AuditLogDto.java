package com.unitel.unicampaign.api.audit.dto;

import com.unitel.unicampaign.domain.audit.AuditLog;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.common.Times;

import java.time.OffsetDateTime;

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
        String errorCode
) {
    public static AuditLogDto from(AuditLog a) {
        return new AuditLogDto(a.getId(), a.getActor(), a.getActionType(), a.getEntityType(), a.getEntityId(),
                a.getSummary(), a.getDetailJson(), a.getWorkspaceId(), a.getClientIp(),
                Times.toOffset(a.getCreatedAt()),
                a.getStatus() == null ? AuditStatus.SUCCESS : a.getStatus(), a.getErrorCode());
    }
}
