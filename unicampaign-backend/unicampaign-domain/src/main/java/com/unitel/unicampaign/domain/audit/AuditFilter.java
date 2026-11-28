package com.unitel.unicampaign.domain.audit;

import java.time.Instant;

/**
 * Bộ lọc nhật ký. {@code from} inclusive, {@code to} exclusive. {@code workspaceId} null = tất cả
 * (chỉ SUPER_ADMIN; user thường luôn bị ép theo X-Workspace-Id). {@code status} null = mọi kết quả.
 */
public record AuditFilter(String actor, String actionType, String entityType, Long workspaceId,
                          Instant from, Instant to, AuditStatus status) {

    /** Không lọc theo kết quả thao tác. */
    public AuditFilter(String actor, String actionType, String entityType, Long workspaceId, Instant from, Instant to) {
        this(actor, actionType, entityType, workspaceId, from, to, null);
    }
}
