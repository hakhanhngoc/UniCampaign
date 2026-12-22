package com.unitel.unicampaign.domain.audit.external;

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
 * LADS_EXTERNAL_CALL (V30) — nhật ký gọi hệ thống ngoài, request / response nguyên văn. Chỉ đọc qua JPA; ghi bằng
 * JdbcTemplate (bất đồng bộ, theo lô) ở infra.
 */
@Entity
@Table(name = "LADS_EXTERNAL_CALL")
@Getter
@Setter
@NoArgsConstructor
public class ExternalCall {

    @Id
    @Column(name = "ID")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "SYSTEM", nullable = false, length = 32)
    private ExternalSystem system;

    @Column(name = "OPERATION", nullable = false, length = 64)
    private String operation;

    @Column(name = "METHOD", length = 16)
    private String method;

    @Column(name = "URL", columnDefinition = "TEXT")
    private String url;

    @Column(name = "REQUEST_HEADERS", columnDefinition = "TEXT")
    private String requestHeaders;

    @Column(name = "REQUEST_BODY", columnDefinition = "TEXT")
    private String requestBody;

    @Column(name = "REQUEST_LENGTH")
    private Long requestLength;

    @Column(name = "RESPONSE_STATUS")
    private Integer responseStatus;

    @Column(name = "RESPONSE_HEADERS", columnDefinition = "TEXT")
    private String responseHeaders;

    @Column(name = "RESPONSE_BODY", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "RESPONSE_LENGTH")
    private Long responseLength;

    @Column(name = "ERROR", columnDefinition = "TEXT")
    private String error;

    @Column(name = "DURATION_MS")
    private Long durationMs;

    @Column(name = "STARTED_AT", nullable = false)
    private Instant startedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "SOURCE", nullable = false, length = 16)
    private ExternalCallSource source;

    @Column(name = "REQUEST_ID", length = 64)
    private String requestId;

    @Column(name = "ACTOR_ID")
    private Long actorId;

    @Column(name = "WORKSPACE_ID")
    private Long workspaceId;
}
