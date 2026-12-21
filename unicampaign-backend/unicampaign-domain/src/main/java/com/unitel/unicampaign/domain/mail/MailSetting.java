package com.unitel.unicampaign.domain.mail;

import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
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
 * LADS_MAIL_SETTING (V25) — máy chủ SMTP gửi email cảnh báo chiến dịch, đúng 1 dòng ID = {@value #SINGLETON_ID}.
 * Chưa có dòng = chưa cấu hình. Mật khẩu lưu mã hoá ({@code SecretCipher}).
 */
@Entity
@Table(name = "LADS_MAIL_SETTING")
@Getter
@Setter
@NoArgsConstructor
public class MailSetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "HOST", nullable = false, length = 255)
    private String host;

    @Column(name = "PORT", nullable = false)
    private int port;

    @Enumerated(EnumType.STRING)
    @Column(name = "SECURITY", nullable = false, length = 16)
    private MailSecurity security;

    /** null = máy chủ không yêu cầu đăng nhập. */
    @Column(name = "USERNAME", length = 255)
    private String username;

    @Column(name = "PASSWORD_ENC", length = 1000)
    private String passwordEnc;

    @Column(name = "FROM_ADDRESS", nullable = false, length = 255)
    private String fromAddress;

    @Column(name = "FROM_NAME", length = 100)
    private String fromName;

    /** Địa chỉ trang UniCampaign (không có / ở cuối) để chèn liên kết chiến dịch; null = không chèn. */
    @Column(name = "APP_URL", length = 500)
    private String appUrl;

    /** VI | EN | LO — ngôn ngữ nội dung thư. */
    @Column(name = "LANGUAGE", nullable = false, length = 8)
    private String language;

    @Column(name = "TIMEOUT_SEC", nullable = false)
    private int timeoutSeconds;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled;

    @Column(name = "ALERT_FAILURE", nullable = false)
    private boolean alertFailure;

    @Column(name = "ALERT_COMPLETED", nullable = false)
    private boolean alertCompleted;

    @Column(name = "FAILURE_INTERVAL_MIN", nullable = false)
    private int failureIntervalMinutes;

    @Column(name = "TEST_AT")
    private Instant testAt;

    @Column(name = "TEST_OK")
    private Boolean testOk;

    @Enumerated(EnumType.STRING)
    @Column(name = "TEST_CODE", length = 16)
    private ConnectionTestCode testCode;

    @Column(name = "TEST_DETAIL", length = 500)
    private String testDetail;

    @Column(name = "TEST_LATENCY_MS")
    private Long testLatencyMs;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;
}
