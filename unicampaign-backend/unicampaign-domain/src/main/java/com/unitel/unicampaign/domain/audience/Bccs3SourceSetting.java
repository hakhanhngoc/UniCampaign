package com.unitel.unicampaign.domain.audience;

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
 * LADS_BCCS3_SOURCE — kết nối BCCS3 Audience API (nguồn tệp khách hàng), đúng 1 dòng ID = {@value #SINGLETON_ID}.
 * Chưa có dòng = chưa cấu hình. API key lưu mã hoá ({@code SecretCipher}).
 */
@Entity
@Table(name = "LADS_BCCS3_SOURCE")
@Getter
@Setter
@NoArgsConstructor
public class Bccs3SourceSetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "ID")
    private Long id;

    /** Gồm cả prefix, vd {@code http://host:8082/api/v1/internal/bbcs3} (không có "/" cuối). */
    @Column(name = "BASE_URL", nullable = false, length = 1000)
    private String baseUrl;

    @Column(name = "API_KEY_ENC", nullable = false, length = 1000)
    private String apiKeyEnc;

    @Column(name = "CONNECT_TIMEOUT_SEC", nullable = false)
    private int connectTimeoutSeconds;

    @Column(name = "READ_TIMEOUT_SEC", nullable = false)
    private int readTimeoutSeconds;

    @Column(name = "STREAM_IDLE_SEC", nullable = false)
    private int streamIdleSeconds;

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
