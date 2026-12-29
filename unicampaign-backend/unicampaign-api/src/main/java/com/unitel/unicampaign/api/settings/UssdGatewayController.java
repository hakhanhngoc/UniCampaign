package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService.GatewayInput;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService.TestOutcome;
import com.unitel.unicampaign.domain.ussd.UssdGatewaySetting;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Kết nối USSD Push API ("Đặc tả API USSD Push" v1.2 — Basic Auth, IP được phép). Một cấu hình cho cả hệ thống; chỉ
 * SUPER_ADMIN. Mật khẩu lưu mã hoá, không bao giờ trả về. Kiểm tra kết nối dò quyền của tài khoản (SCRIPT_VIEW,
 * WEBSERVICE_VIEW) bằng API 01 + 06 — không gửi tin.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/ussd-gateway")
@RequiredArgsConstructor
@Tag(name = "ussd-gateway", description = "Kết nối USSD Push")
public class UssdGatewayController {

    /** configured = false: chưa lưu lần nào. permissions: quyền dò được ở lần kiểm tra gần nhất. */
    public record UssdGatewayDto(boolean configured, String baseUrl, String username, boolean hasPassword,
                                 int timeoutSeconds, boolean enabled, List<String> permissions, UssdTestResultDto lastTest,
                                 OffsetDateTime updatedAt, String updatedBy) {
    }

    /** password: null / rỗng = giữ mật khẩu đã lưu (lần đầu bắt buộc). timeoutSeconds trống = 15 giây. */
    public record UssdGatewayRequest(String baseUrl, String username, String password, Integer timeoutSeconds,
                                     boolean enabled) {
    }

    public record UssdTestResultDto(boolean ok, ConnectionTestCode code, String detail, Long latencyMs,
                                    OffsetDateTime testedAt, List<String> permissions) {
    }

    private final UssdGatewayService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Cấu hình kết nối USSD Push", description = "configured = false khi chưa lưu lần nào.")
    public ApiResponse<UssdGatewayDto> get() {
        return ApiResponse.ok(service.find().map(UssdGatewayController::dto).orElseGet(UssdGatewayController::unconfigured));
    }

    @PutMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình kết nối USSD Push",
            description = "baseUrl phải kết thúc bằng /ussd-push-api. password bỏ trống = giữ mật khẩu đã lưu (lần đầu bắt "
                    + "buộc). Đổi địa chỉ / tài khoản / mật khẩu → xoá kết quả kiểm tra và quyền dò được cũ.")
    @Auditable(actionType = "UPDATE", entityType = "USSD_GATEWAY", entityId = "'1'",
            summary = "'Cập nhật kết nối USSD Push'")
    public ApiResponse<UssdGatewayDto> save(@RequestBody UssdGatewayRequest req) {
        return ApiResponse.ok(dto(service.save(new GatewayInput(req.baseUrl(), req.username(), req.password(),
                req.timeoutSeconds(), req.enabled()), user())));
    }

    @PostMapping("/test-connection")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Kiểm tra kết nối USSD Push theo cấu hình đã lưu",
            description = "Gọi API 01 (1 kịch bản) rồi API 06 để dò quyền; không gửi tin. Chưa cấu hình → 400 "
                    + "USSD_NOT_CONFIGURED.")
    @Auditable(actionType = "TEST", entityType = "USSD_GATEWAY", entityId = "'1'",
            summary = "'Kiểm tra kết nối USSD Push: ' + #result.code")
    public ApiResponse<UssdTestResultDto> testConnection() {
        TestOutcome r = service.testConnection(user());
        return ApiResponse.ok(new UssdTestResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(),
                Times.toOffset(r.testedAt()), r.permissions()));
    }

    static UssdGatewayDto dto(UssdGatewaySetting s) {
        List<String> perms = UssdGatewayService.permissions(s);
        UssdTestResultDto lastTest = s.getTestAt() == null ? null
                : new UssdTestResultDto(Boolean.TRUE.equals(s.getTestOk()), s.getTestCode(), s.getTestDetail(),
                s.getTestLatencyMs(), Times.toOffset(s.getTestAt()), perms);
        return new UssdGatewayDto(true, s.getBaseUrl(), s.getUsername(), s.getPasswordEnc() != null,
                s.getTimeoutSeconds(), s.isEnabled(), perms, lastTest, Times.toOffset(s.getUpdatedAt()), s.getUpdatedBy());
    }

    private static UssdGatewayDto unconfigured() {
        return new UssdGatewayDto(false, null, null, false, 15, false, List.of(), null, null, null);
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
