package com.unitel.unicampaign.api.settings.dto;

import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.settings.NotificationSetting;
import com.unitel.unicampaign.domain.settings.SenderKind;
import com.unitel.unicampaign.domain.settings.SenderNumber;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** DTO cài đặt gửi tin — shape = FE SenderNumber / NotificationSettings. */
public final class SettingsDtos {

    private SettingsDtos() {
    }

    public record SenderNumberDto(Long id, String code, SenderKind kind, String description, boolean enabled) {
        public static SenderNumberDto from(SenderNumber s) {
            return new SenderNumberDto(s.getId(), s.getCode(), s.getKind(), s.getDescription(), s.isEnabled());
        }
    }

    public record CreateSenderRequest(
            @NotBlank @Size(max = 32) String code,
            @NotNull SenderKind kind,
            @Size(max = 255) String description,
            Boolean enabled) {
    }

    /** Cập nhật từng phần (FE có thể chỉ gửi {enabled}). id trong body bị bỏ qua. */
    public record UpdateSenderRequest(
            @Size(min = 1, max = 32) String code,
            SenderKind kind,
            @Size(max = 255) String description,
            Boolean enabled) {
    }

    public record NotificationSettingsDto(
            @NotNull Integer retryMaxAttempts,
            @NotNull Integer retryIntervalMinutes,
            @NotNull Boolean refundOnFailure,
            @NotNull Boolean silentHoursEnabled,
            @NotBlank String silentFrom,
            @NotBlank String silentTo,
            @NotNull Language defaultLanguage) {

        public static NotificationSettingsDto from(NotificationSetting s) {
            return new NotificationSettingsDto(s.getRetryMaxAttempts(), s.getRetryIntervalMinutes(), s.isRefundOnFailure(),
                    s.isSilentHoursEnabled(), s.getSilentFrom(), s.getSilentTo(), s.getDefaultLanguage());
        }
    }
}
