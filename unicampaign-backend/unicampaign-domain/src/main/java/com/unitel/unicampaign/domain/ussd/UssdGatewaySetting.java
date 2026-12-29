package com.unitel.unicampaign.domain.ussd;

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
 * LADS_USSD_GATEWAY — kết nối USSD Push API (Basic Auth), đúng 1 dòng ID = {@value #SINGLETON_ID}. Chưa có dòng = chưa
 * cấu hình. Mật khẩu lưu mã hoá ({@code SecretCipher}).
 */
@Entity
@Table(name = "LADS_USSD_GATEWAY")
@Getter
@Setter
@NoArgsConstructor
public class UssdGatewaySetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "BASE_URL", nullable = false, length = 1000)
    private String baseUrl;

    @Column(name = "USERNAME", nullable = false, length = 128)
    private String username;

    @Column(name = "PASSWORD_ENC", nullable = false, length = 1000)
    private String passwordEnc;

    @Column(name = "TIMEOUT_SEC", nullable = false)
    private int timeoutSeconds;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled;

    /** Quyền dò được ở lần kiểm tra gần nhất, cách nhau dấu phẩy (SCRIPT_VIEW, WEBSERVICE_VIEW). */
    @Column(name = "PERMISSIONS", length = 200)
    private String permissions;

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
