package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.settings.SenderNumberController.TestResultDto;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewayService;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewayService.CreditOutcome;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewayService.GatewayInput;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewayService.TestOutcome;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewaySetting;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * Kết nối ví điện tử U-Money (REST, OAuth2). Một cấu hình cho cả hệ thống; chỉ SUPER_ADMIN. Cấu hình, kiểm tra kết nối
 * (lấy token) và cộng thử tiền vào ví một số trong whitelist bắn thử (creditAccount, tiền thật).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/umoney-gateway")
@RequiredArgsConstructor
@Tag(name = "umoney-gateway", description = "Kết nối ví U-Money")
public class UMoneyGatewayController {

    // ───── DTO ─────

    /** configured = false: chưa lưu lần nào (các trường còn lại là mặc định). Client secret / mật khẩu không bao giờ trả về. */
    public record UMoneyGatewayDto(boolean configured, String baseUrl, String tokenPath, String creditPath,
                                   String clientId, boolean hasClientSecret, String username, boolean hasPassword,
                                   String merchantService, int connectTimeoutSeconds, int readTimeoutSeconds,
                                   boolean enabled, TestResultDto lastTest, OffsetDateTime updatedAt, String updatedBy) {
    }

    /**
     * clientSecret / password: null / rỗng = giữ giá trị đã lưu (lần đầu bắt buộc). tokenPath trống = /ewallet/token,
     * creditPath trống = /api/v1.0/partner/creditAccount, timeout trống = 10 giây.
     */
    public record UMoneyGatewayRequest(String baseUrl, String tokenPath, String creditPath, String clientId,
                                       String clientSecret, String username, String password, String merchantService,
                                       Integer connectTimeoutSeconds, Integer readTimeoutSeconds, boolean enabled) {
    }

    private final UMoneyGatewayService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Cấu hình kết nối U-Money", description = "configured = false khi chưa lưu lần nào.")
    public ApiResponse<UMoneyGatewayDto> get() {
        return ApiResponse.ok(service.find().map(UMoneyGatewayController::dto).orElseGet(UMoneyGatewayController::unconfigured));
    }

    @PutMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình kết nối U-Money",
            description = "clientSecret / password bỏ trống = giữ giá trị đã lưu (lần đầu bắt buộc). Đổi địa chỉ / đường dẫn "
                    + "token / client id / tài khoản / bí mật → xoá kết quả kiểm tra cũ.")
    @Auditable(actionType = "UPDATE", entityType = "UMONEY_GATEWAY", entityId = "'1'",
            summary = "'Cập nhật kết nối U-Money'")
    public ApiResponse<UMoneyGatewayDto> save(@RequestBody UMoneyGatewayRequest req) {
        return ApiResponse.ok(dto(service.save(new GatewayInput(req.baseUrl(), req.tokenPath(), req.creditPath(),
                req.clientId(), req.clientSecret(), req.username(), req.password(), req.merchantService(),
                req.connectTimeoutSeconds(), req.readTimeoutSeconds(), req.enabled()), user())));
    }

    @PostMapping("/test-connection")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Kiểm tra kết nối U-Money theo cấu hình đã lưu",
            description = "Lấy token OAuth2 (grant_type=password) — không chuyển tiền. Chưa cấu hình → 400 VALIDATION_ERROR.")
    @Auditable(actionType = "TEST", entityType = "UMONEY_GATEWAY", entityId = "'1'",
            summary = "'Kiểm tra kết nối U-Money: ' + #result.code")
    public ApiResponse<TestResultDto> testConnection() {
        TestOutcome r = service.testConnection(user());
        return ApiResponse.ok(new TestResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(), Times.toOffset(r.testedAt())));
    }

    /** phoneNumber: số trong whitelist bắn thử (mọi dạng IsdnNormalizer nhận); amount: Kip, 1–100.000; content ≤ 200 ký tự. */
    public record TestCreditRequest(String phoneNumber, Long amount, String content) {
    }

    /**
     * status SUCCESS / FAILED / UNKNOWN (UNKNOWN = đã gửi nhưng không rõ kết quả — đối soát với U-Money bằng
     * merchantTransId). responseCode / message / transId / transDate là của U-Money (null khi không có).
     * merchantTransId / merchantTransDate: của lần gọi cuối; firstAttempt: lần đầu bị U-Money từ chối khi đã gửi lại với
     * merchantTransId mới (null = không gửi lại).
     */
    public record TestCreditDto(UMoneyGateway.CreditStatus status, Integer httpStatus, String responseCode,
                                String message, String transId, String transDate, String detail, Long latencyMs,
                                String phoneNumber, long amount, String merchantService, String merchantTransId,
                                String merchantTransDate, OffsetDateTime at, UMoneyGateway.CreditAttempt firstAttempt) {
    }

    @PostMapping("/test-credit")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "umoneyTestCredit", summary = "Cộng thử tiền vào ví U-Money (tiền thật)",
            description = "Theo cấu hình đã lưu: lấy token rồi gọi creditAccount, trừ ví merchant merchantService. Chỉ số "
                    + "trong whitelist bắn thử, tối đa 100.000 Kip. Mỗi lần một merchantTransId mới; U-Money từ chối "
                    + "rõ ràng (401 / 99998) → gửi lại 1 lần với merchantTransId mới, firstAttempt = lần bị từ chối. Chưa cấu hình / "
                    + "dữ liệu sai → 400 VALIDATION_ERROR.")
    @Auditable(actionType = "TEST", entityType = "UMONEY_GATEWAY", entityId = "'1'",
            summary = "'Cộng thử ' + #req.amount() + ' Kip vào ví U-Money ' + (#result == null ? #req.phoneNumber()"
                    + " : #result.phoneNumber + ': ' + #result.status + ' (merchantTransId ' + #result.merchantTransId"
                    + " + (#result.transId == null ? '' : ', transId ' + #result.transId)"
                    + " + (#result.firstAttempt == null ? '' : ', lần 1 ' + #result.firstAttempt.merchantTransId"
                    + " + ' bị từ chối ' + #result.firstAttempt.responseCode) + ')')")
    public ApiResponse<TestCreditDto> testCredit(@RequestBody TestCreditRequest req) {
        CreditOutcome r = service.testCredit(req.phoneNumber(), req.amount(), req.content(), umoneyLanguage(), user());
        return ApiResponse.ok(new TestCreditDto(r.status(), r.httpStatus(), r.responseCode(), r.message(), r.transId(),
                r.transDate(), r.detail(), r.latencyMs(), r.phoneNumber(), r.amount(), r.merchantService(),
                r.merchantTransId(), r.merchantTransDate(), Times.toOffset(r.at()), r.firstAttempt()));
    }

    /** U-Money nhận lo / en: người dùng chọn tiếng Lào → lo, còn lại → en (đọc được message lỗi). */
    private static String umoneyLanguage() {
        return "lo".equals(LocaleContextHolder.getLocale().getLanguage()) ? "lo" : "en";
    }

    private static UMoneyGatewayDto dto(UMoneyGatewaySetting s) {
        TestResultDto lastTest = s.getTestAt() == null ? null
                : new TestResultDto(Boolean.TRUE.equals(s.getTestOk()), s.getTestCode(), s.getTestDetail(),
                s.getTestLatencyMs(), Times.toOffset(s.getTestAt()));
        return new UMoneyGatewayDto(true, s.getBaseUrl(), s.getTokenPath(), s.getCreditPath(), s.getClientId(),
                s.getClientSecretEnc() != null, s.getUsername(), s.getPasswordEnc() != null, s.getMerchantService(),
                s.getConnectTimeoutSeconds(), s.getReadTimeoutSeconds(), s.isEnabled(), lastTest,
                Times.toOffset(s.getUpdatedAt()), s.getUpdatedBy());
    }

    private static UMoneyGatewayDto unconfigured() {
        return new UMoneyGatewayDto(false, null, "/ewallet/token", "/api/v1.0/partner/creditAccount", null, false, null,
                false, null, 10, 10, false, null, null, null);
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
