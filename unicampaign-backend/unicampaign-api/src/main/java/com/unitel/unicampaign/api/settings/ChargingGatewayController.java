package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.settings.SenderNumberController.TestResultDto;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.ChargeInput;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.ChargeOutcome;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.GatewayInput;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.TestOutcome;
import com.unitel.unicampaign.domain.charging.ChargingGatewaySetting;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * Kết nối CGGW (Charging Gateway, SOAP processCharging) — cộng / trừ tài khoản thuê bao cho hành động viễn thông.
 * Một cấu hình cho cả hệ thống; chỉ SUPER_ADMIN.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/charging-gateway")
@RequiredArgsConstructor
@Tag(name = "charging-gateway", description = "Kết nối CGGW: cộng / trừ tài khoản thuê bao")
public class ChargingGatewayController {

    // ───── DTO ─────

    /** configured = false: chưa lưu lần nào (các trường còn lại là mặc định). Mật khẩu không bao giờ trả về. */
    public record ChargingGatewayDto(boolean configured, String url, String username, boolean hasPassword,
                                     String providerId, String serviceId, String cmd, int connectTimeoutSeconds,
                                     int readTimeoutSeconds, boolean enabled, TestResultDto lastTest,
                                     OffsetDateTime updatedAt, String updatedBy) {
    }

    /** password: null / rỗng = giữ mật khẩu đã lưu (lần đầu bắt buộc). cmd trống = ModifyBalReturnAllBal. */
    public record ChargingGatewayRequest(String url, String username, String password, String providerId,
                                         String serviceId, String cmd, Integer connectTimeoutSeconds,
                                         Integer readTimeoutSeconds, boolean enabled) {
    }

    /** amount = phần tử charging; addDays trống = 0; contents trống = "UniCampaign test". */
    public record ChargingTestChargeRequest(@NotBlank @Size(max = 32) String isdn, Integer balTypeId, Long amount,
                                            Integer addDays, @Size(max = 500) String contents) {
    }

    /** returnValue / errorCode / description: nguyên văn return / ErrorCode / Description của CGGW. */
    public record ChargingTestChargeResultDto(boolean ok, ConnectionTestCode code, String detail, Long latencyMs,
                                              OffsetDateTime chargedAt, String receiver, String requestId,
                                              String returnValue, String errorCode, String description) {
    }

    private final ChargingGatewayService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Cấu hình kết nối CGGW", description = "configured = false khi chưa lưu lần nào.")
    public ApiResponse<ChargingGatewayDto> get() {
        return ApiResponse.ok(service.find().map(ChargingGatewayController::dto).orElseGet(ChargingGatewayController::unconfigured));
    }

    @PutMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình kết nối CGGW",
            description = "password bỏ trống = giữ mật khẩu đã lưu (lần đầu bắt buộc). Đổi URL / tài khoản / providerId / "
                    + "serviceId / lệnh / mật khẩu → xoá kết quả kiểm tra cũ.")
    @Auditable(actionType = "UPDATE", entityType = "CHARGING_GATEWAY", entityId = "'1'",
            summary = "'Cập nhật kết nối CGGW'")
    public ApiResponse<ChargingGatewayDto> save(@RequestBody ChargingGatewayRequest req) {
        return ApiResponse.ok(dto(service.save(new GatewayInput(req.url(), req.username(), req.password(),
                req.providerId(), req.serviceId(), req.cmd(), req.connectTimeoutSeconds(), req.readTimeoutSeconds(),
                req.enabled()), user())));
    }

    @PostMapping("/test-connection")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Kiểm tra kết nối CGGW theo cấu hình đã lưu",
            description = "Gọi ProcessAuthen — không đổi số dư. Chưa cấu hình → 400 VALIDATION_ERROR.")
    @Auditable(actionType = "TEST", entityType = "CHARGING_GATEWAY", entityId = "'1'",
            summary = "'Kiểm tra kết nối CGGW: ' + #result.code")
    public ApiResponse<TestResultDto> testConnection() {
        TestOutcome r = service.testConnection(user());
        return ApiResponse.ok(new TestResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(), Times.toOffset(r.testedAt())));
    }

    @PostMapping("/test-charge")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Cộng thử một lần qua CGGW cho một số thuê bao — ĐỔI SỐ DƯ THẬT",
            description = "processCharging theo cấu hình đã lưu (không cần đang bật). ok = return 0 và ErrorCode rỗng / 0; "
                    + "lỗi CGGW vẫn trả 200 với ok = false.")
    @Auditable(actionType = "TEST_CHARGE", entityType = "CHARGING_GATEWAY", entityId = "'1'",
            summary = "'Cộng thử qua CGGW: ' + #result.code")
    public ApiResponse<ChargingTestChargeResultDto> testCharge(@Valid @RequestBody ChargingTestChargeRequest req) {
        ChargeOutcome r = service.testCharge(new ChargeInput(req.isdn(), req.balTypeId(), req.amount(), req.addDays(),
                req.contents()), user());
        return ApiResponse.ok(new ChargingTestChargeResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(),
                Times.toOffset(r.chargedAt()), r.receiver(), r.requestId(), r.returnValue(), r.errorCode(), r.description()));
    }

    private static ChargingGatewayDto dto(ChargingGatewaySetting s) {
        TestResultDto lastTest = s.getTestAt() == null ? null
                : new TestResultDto(Boolean.TRUE.equals(s.getTestOk()), s.getTestCode(), s.getTestDetail(),
                s.getTestLatencyMs(), Times.toOffset(s.getTestAt()));
        return new ChargingGatewayDto(true, s.getUrl(), s.getUsername(), s.getPasswordEnc() != null, s.getProviderId(),
                s.getServiceId(), s.getCmd(), s.getConnectTimeoutSeconds(), s.getReadTimeoutSeconds(), s.isEnabled(),
                lastTest, Times.toOffset(s.getUpdatedAt()), s.getUpdatedBy());
    }

    private static ChargingGatewayDto unconfigured() {
        return new ChargingGatewayDto(false, null, null, false, null, null, "ModifyBalReturnAllBal", 10, 10, false,
                null, null, null);
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
