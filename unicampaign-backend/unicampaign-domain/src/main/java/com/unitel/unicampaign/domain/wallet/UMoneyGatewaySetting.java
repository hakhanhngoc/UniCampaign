package com.unitel.unicampaign.domain.wallet;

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
 * LADS_UMONEY_GATEWAY — kết nối ví U-Money (REST, OAuth2), đúng 1 dòng ID = {@value #SINGLETON_ID}.
 * Chưa có dòng = chưa cấu hình. Client secret và mật khẩu lưu mã hoá ({@code SecretCipher}).
 */
@Entity
@Table(name = "LADS_UMONEY_GATEWAY")
@Getter
@Setter
@NoArgsConstructor
public class UMoneyGatewaySetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "BASE_URL", nullable = false, length = 1000)
    private String baseUrl;

    @Column(name = "TOKEN_PATH", nullable = false, length = 200)
    private String tokenPath;

    @Column(name = "CREDIT_PATH", nullable = false, length = 200)
    private String creditPath;

    @Column(name = "CLIENT_ID", nullable = false, length = 128)
    private String clientId;

    @Column(name = "CLIENT_SECRET_ENC", nullable = false, length = 1000)
    private String clientSecretEnc;

    @Column(name = "USERNAME", nullable = false, length = 128)
    private String username;

    @Column(name = "PASSWORD_ENC", nullable = false, length = 1000)
    private String passwordEnc;

    @Column(name = "MERCHANT_SERVICE", nullable = false, length = 64)
    private String merchantService;

    @Column(name = "CONNECT_TIMEOUT_SEC", nullable = false)
    private int connectTimeoutSeconds;

    @Column(name = "READ_TIMEOUT_SEC", nullable = false)
    private int readTimeoutSeconds;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled;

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
