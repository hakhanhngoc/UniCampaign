package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.settings.dto.SettingsDtos.NotificationSettingsDto;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.settings.NotificationSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chính sách gửi tin chung của hệ thống (retry, khung giờ không gửi, ngôn ngữ mặc định, trần số khách hàng của chiến
 * dịch Thử nghiệm). Đọc: mọi user đăng nhập (wizard chiến dịch cần khung giờ mặc định và trần testLimit); ghi:
 * SUPER_ADMIN. Đầu số và cấu hình từng đầu số ở
 * {@link SenderNumberController}.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings")
@RequiredArgsConstructor
@Tag(name = "settings", description = "Chính sách gửi tin chung: retry, khung giờ không gửi")
public class SettingsController {

    private final NotificationSettingService notification;

    @GetMapping("/notification")
    @Operation(summary = "Cấu hình gửi tin chung")
    public ApiResponse<NotificationSettingsDto> notificationSettings() {
        return ApiResponse.ok(NotificationSettingsDto.from(notification.get()));
    }

    @PutMapping("/notification")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình gửi tin chung", description = "Giờ dạng HH:mm; retry 0–10 lần, cách 1–1440 phút; "
            + "testModeMaxCustomers 1–1.000.000 (bỏ trống = giữ giá trị đang lưu).")
    @Auditable(actionType = "UPDATE", entityType = "NOTIFICATION_SETTING", entityId = "'1'",
            summary = "'Cập nhật cấu hình gửi tin'")
    public ApiResponse<NotificationSettingsDto> saveNotificationSettings(@Valid @RequestBody NotificationSettingsDto req) {
        return ApiResponse.ok(NotificationSettingsDto.from(notification.update(req.retryMaxAttempts(),
                req.retryIntervalMinutes(), req.refundOnFailure(), req.silentHoursEnabled(), req.silentFrom(),
                req.silentTo(), req.defaultLanguage(), req.testModeMaxCustomers(), CurrentUser.require().username())));
    }
}
