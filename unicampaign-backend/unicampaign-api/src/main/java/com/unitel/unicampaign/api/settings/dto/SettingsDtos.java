package com.unitel.unicampaign.api.settings.dto;

import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.settings.NotificationSetting;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** DTO chính sách gửi tin chung — shape = FE NotificationSettings. Đầu số: SenderNumberController. */
public final class SettingsDtos {

    private SettingsDtos() {
    }

    public record NotificationSettingsDto(
            @NotNull Integer retryMaxAttempts,
            @NotNull Integer retryIntervalMinutes,
            @NotNull Boolean refundOnFailure,
            @NotNull Boolean silentHoursEnabled,
            @NotBlank String silentFrom,
            @NotBlank String silentTo,
            @NotNull Language defaultLanguage,
            // V27: trần số khách hàng của chiến dịch Thử nghiệm; null khi lưu = giữ giá trị đang lưu
            @Min(1) Integer testModeMaxCustomers) {

        public static NotificationSettingsDto from(NotificationSetting s) {
            return new NotificationSettingsDto(s.getRetryMaxAttempts(), s.getRetryIntervalMinutes(), s.isRefundOnFailure(),
                    s.isSilentHoursEnabled(), s.getSilentFrom(), s.getSilentTo(), s.getDefaultLanguage(),
                    s.getTestModeMaxCustomers());
        }
    }
}
