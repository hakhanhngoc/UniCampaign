package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.Language;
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

/** LADS_NOTIFICATION_SETTING — cấu hình gửi tin chung, đúng 1 dòng ID = {@value #SINGLETON_ID} (seed ở V3). */
@Entity
@Table(name = "LADS_NOTIFICATION_SETTING")
@Getter
@Setter
@NoArgsConstructor
public class NotificationSetting {

    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "RETRY_MAX_ATTEMPTS", nullable = false)
    private int retryMaxAttempts;

    @Column(name = "RETRY_INTERVAL_MINUTES", nullable = false)
    private int retryIntervalMinutes;

    @Column(name = "REFUND_ON_FAILURE", nullable = false)
    private boolean refundOnFailure;

    @Column(name = "SILENT_HOURS_ENABLED", nullable = false)
    private boolean silentHoursEnabled;

    /** HH:mm (giờ Lào). Khung giờ được phép vắt qua nửa đêm (21:00 → 07:00). */
    @Column(name = "SILENT_FROM", nullable = false, length = 5)
    private String silentFrom;

    @Column(name = "SILENT_TO", nullable = false, length = 5)
    private String silentTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "DEFAULT_LANGUAGE", nullable = false, length = 2)
    private Language defaultLanguage;

    /** Trần số khách hàng của chiến dịch Thử nghiệm (testLimit ∈ [1, giá trị này]); V27, mặc định 1000. */
    @Column(name = "TEST_MODE_MAX_CUSTOMERS", nullable = false)
    private int testModeMaxCustomers;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;
}
