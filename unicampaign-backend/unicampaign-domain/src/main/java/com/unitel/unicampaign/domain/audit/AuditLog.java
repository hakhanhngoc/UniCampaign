package com.unitel.unicampaign.domain.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * LADS_AUDIT_LOG — nhật ký thao tác. Chỉ đọc qua JPA; ghi bằng JdbcTemplate ({@link AuditWriter}, async).
 * Chưa partition (nếu bảng lớn: PostgreSQL hỗ trợ partition theo CREATED_AT).
 */
@Entity
@Table(name = "LADS_AUDIT_LOG")
@Getter
@Setter
@NoArgsConstructor
public class AuditLog {

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "ACTOR", nullable = false, length = 64)
    private String actor;

    @Column(name = "ACTOR_ID")
    private Long actorId;

    @Column(name = "ACTION_TYPE", nullable = false, length = 32)
    private String actionType;

    @Column(name = "ENTITY_TYPE", nullable = false, length = 64)
    private String entityType;

    @Column(name = "ENTITY_ID", length = 64)
    private String entityId;

    @Column(name = "WORKSPACE_ID")
    private Long workspaceId;

    @Column(name = "SUMMARY", length = 1000)
    private String summary;

    /** Cột TEXT. KHÔNG thêm @Lob: trên PostgreSQL Hibernate map @Lob String sang large object (oid), đọc TEXT sẽ lỗi. */
    @Column(name = "DETAIL_JSON")
    private String detailJson;

    @Column(name = "CLIENT_IP", length = 64)
    private String clientIp;

    @Column(name = "USER_AGENT", length = 500)
    private String userAgent;

    @Column(name = "REQUEST_ID", length = 64)
    private String requestId;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    /** V4 (QA DEV-001): kết quả thao tác. */
    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 16)
    private AuditStatus status;

    /** statusCode client nhận khi FAILED; null khi SUCCESS. */
    @Column(name = "ERROR_CODE", length = 64)
    private String errorCode;
}
