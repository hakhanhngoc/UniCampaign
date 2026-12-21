package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chính sách gửi tin chung. Đầu số + cấu hình từng đầu số: {@link SenderNumberServiceTest}. */
class SettingsServiceTest {

    @Test
    @DisplayName("Cấu hình gửi tin: retry ngoài khoảng, giờ sai dạng → 400 kèm từng trường")
    void notificationValidation() {
        assertThatThrownBy(() -> NotificationSettingService.validate(11, 0, "25:00", "7:00"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.field())
                        .containsExactly("retryMaxAttempts", "retryIntervalMinutes", "silentFrom", "silentTo"));
        NotificationSettingService.validate(3, 30, "21:00", "07:00");
    }

    @Test
    @DisplayName("Trần số khách hàng chiến dịch Thử nghiệm: 1–1.000.000; bỏ trống = giữ giá trị đang lưu")
    void testModeMaxCustomersValidation() {
        for (int bad : new int[]{0, -5, 1_000_001}) {
            assertThatThrownBy(() -> NotificationSettingService.validate(3, 30, "21:00", "07:00", bad))
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                            .extracting(v -> v.field()).containsExactly("testModeMaxCustomers"));
        }
        NotificationSettingService.validate(3, 30, "21:00", "07:00", 1);
        NotificationSettingService.validate(3, 30, "21:00", "07:00", 1_000_000);
        NotificationSettingService.validate(3, 30, "21:00", "07:00", null);
        assertThat(NotificationSettingService.defaults().getTestModeMaxCustomers()).isEqualTo(1000);
    }
}
