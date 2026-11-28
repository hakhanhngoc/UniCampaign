package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.settings.dto.SettingsDtos.CreateSenderRequest;
import com.unitel.unicampaign.api.settings.dto.SettingsDtos.NotificationSettingsDto;
import com.unitel.unicampaign.api.settings.dto.SettingsDtos.SenderNumberDto;
import com.unitel.unicampaign.api.settings.dto.SettingsDtos.UpdateSenderRequest;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.settings.NotificationSettingService;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Cấu hình gửi tin (hệ thống). Đọc: mọi user đăng nhập (wizard chiến dịch cần); ghi: SUPER_ADMIN. */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings")
@RequiredArgsConstructor
@Tag(name = "settings", description = "Cấu hình gửi tin: đầu số, retry, khung giờ không gửi")
public class SettingsController {

    private final SenderNumberService senders;
    private final NotificationSettingService notification;

    @GetMapping("/sender-numbers")
    @Operation(summary = "Danh mục đầu số / brandname")
    public ApiResponse<List<SenderNumberDto>> senders() {
        return ApiResponse.ok(senders.list().stream().map(SenderNumberDto::from).toList());
    }

    @PostMapping("/sender-numbers")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Thêm đầu số", description = "Trùng mã (không phân biệt hoa thường) → 409 SENDER_CODE_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "SENDER_NUMBER", summary = "'Thêm đầu số ' + #result.code")
    public ApiResponse<SenderNumberDto> createSender(@Valid @RequestBody CreateSenderRequest req) {
        return ApiResponse.ok(SenderNumberDto.from(senders.create(req.code(), req.kind(), req.description(),
                req.enabled() == null || req.enabled(), CurrentUser.require().username())));
    }

    @PutMapping("/sender-numbers/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Sửa đầu số (trường null = giữ nguyên)")
    @Auditable(actionType = "UPDATE", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "'Cập nhật đầu số ' + #result.code + (#result.enabled ? '' : ' (tắt)')")
    public ApiResponse<SenderNumberDto> updateSender(@PathVariable Long id, @Valid @RequestBody UpdateSenderRequest req) {
        return ApiResponse.ok(SenderNumberDto.from(senders.update(id, req.code(), req.kind(), req.description(),
                req.enabled(), CurrentUser.require().username())));
    }

    @GetMapping("/notification")
    @Operation(summary = "Cấu hình gửi tin chung")
    public ApiResponse<NotificationSettingsDto> notificationSettings() {
        return ApiResponse.ok(NotificationSettingsDto.from(notification.get()));
    }

    @PutMapping("/notification")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình gửi tin chung", description = "Giờ dạng HH:mm; retry 0–10 lần, cách 1–1440 phút.")
    @Auditable(actionType = "UPDATE", entityType = "NOTIFICATION_SETTING", entityId = "'1'",
            summary = "'Cập nhật cấu hình gửi tin'")
    public ApiResponse<NotificationSettingsDto> saveNotificationSettings(@Valid @RequestBody NotificationSettingsDto req) {
        return ApiResponse.ok(NotificationSettingsDto.from(notification.update(req.retryMaxAttempts(),
                req.retryIntervalMinutes(), req.refundOnFailure(), req.silentHoursEnabled(), req.silentFrom(),
                req.silentTo(), req.defaultLanguage(), CurrentUser.require().username())));
    }
}
