package com.unitel.unicampaign.domain.charging;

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
 * LADS_CHARGING_GATEWAY — kết nối CGGW (SOAP {@code processCharging}), đúng 1 dòng ID = {@value #SINGLETON_ID}.
 * Chưa có dòng = chưa cấu hình. Mật khẩu lưu mã hoá ({@code SecretCipher}).
 */
@Entity
@Table(name = "LADS_CHARGING_GATEWAY")
@Getter
@Setter
@NoArgsConstructor
public class ChargingGatewaySetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "URL", nullable = false, length = 1000)
    private String url;

    @Column(name = "USERNAME", nullable = false, length = 128)
    private String username;

    @Column(name = "PASSWORD_ENC", nullable = false, length = 1000)
    private String passwordEnc;

    @Column(name = "PROVIDER_ID", nullable = false, length = 64)
    private String providerId;

    @Column(name = "SERVICE_ID", nullable = false, length = 64)
    private String serviceId;

    @Column(name = "CMD", nullable = false, length = 64)
    private String cmd;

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
