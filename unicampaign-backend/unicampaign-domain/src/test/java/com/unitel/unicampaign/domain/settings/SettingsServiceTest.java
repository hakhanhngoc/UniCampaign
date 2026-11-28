package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SettingsServiceTest {

    @Mock SenderNumberRepository senders;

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
    @DisplayName("Đầu số lưu chữ hoa; trùng (không phân biệt hoa thường) → 409 SENDER_CODE_DUPLICATE")
    void senderDuplicate() {
        when(senders.existsByCodeIgnoreCase("UNITEL")).thenReturn(true);
        SenderNumberService svc = new SenderNumberService(senders);
        assertThatThrownBy(() -> svc.create(" unitel ", SenderKind.BRANDNAME, null, true, "superadmin"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SENDER_CODE_DUPLICATE));
    }
}
