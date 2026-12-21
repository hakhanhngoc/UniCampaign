package com.unitel.unicampaign.domain.mail;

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

import java.time.Instant;

/**
 * LADS_MAIL_OUTBOX (V25) — một thư cảnh báo chiến dịch: nội dung dựng sẵn lúc xếp hàng (theo ngôn ngữ cấu hình lúc
 * đó), job gửi khi tới hạn. Dòng giữ lại làm nhật ký gửi mail.
 */
@Entity
@Table(name = "LADS_MAIL_OUTBOX")
@Getter
@Setter
@NoArgsConstructor
public class MailOutbox {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_mail_outbox_seq")
    @SequenceGenerator(name = "lads_mail_outbox_seq", sequenceName = "LADS_MAIL_OUTBOX_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "KIND", nullable = false, length = 32)
    private MailKind kind;

    @Column(name = "CAMPAIGN_ID")
    private Long campaignId;

    @Column(name = "WORKSPACE_ID")
    private Long workspaceId;

    /** Địa chỉ người nhận, phân tách bằng dấu phẩy; null / rỗng = không có ai (SKIPPED). */
    @Column(name = "RECIPIENTS", columnDefinition = "TEXT")
    private String recipients;

    @Column(name = "SUBJECT", nullable = false, length = 500)
    private String subject;

    @Column(name = "BODY", nullable = false, columnDefinition = "TEXT")
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 16)
    private MailStatus status;

    @Column(name = "ATTEMPTS", nullable = false)
    private int attempts;

    @Column(name = "NEXT_AT", nullable = false)
    private Instant nextAt;

    @Column(name = "LAST_ERROR", length = 500)
    private String lastError;

    @Column(name = "PERIOD_FROM")
    private Instant periodFrom;

    @Column(name = "PERIOD_TO")
    private Instant periodTo;

    @Column(name = "FAILED_COUNT")
    private Long failedCount;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "SENT_AT")
    private Instant sentAt;
}
