package com.unitel.unicampaign.domain.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LADS_NOTIFICATION (V16) — một thông báo của một người nhận trong một workspace (SRS BR-23.1, BR-23.3). Lưu loại +
 * tham số ({@code code}, {@code name}, {@code actor}, {@code reason}, {@code status}); câu chữ do FE dựng theo ngôn ngữ.
 */
@Entity
@Table(name = "LADS_NOTIFICATION")
@Getter
@Setter
@NoArgsConstructor
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_notification_seq")
    @SequenceGenerator(name = "lads_notification_seq", sequenceName = "LADS_NOTIFICATION_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "WORKSPACE_ID", nullable = false)
    private Long workspaceId;

    @Column(name = "USER_ID", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "TYPE", nullable = false, length = 40)
    private NotificationType type;

    @Column(name = "CAMPAIGN_ID")
    private Long campaignId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "PARAMS", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> params = new LinkedHashMap<>();

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "READ_AT")
    private Instant readAt;
}
