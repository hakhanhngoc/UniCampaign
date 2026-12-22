package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.settings.SenderNumberController.TestResultDto;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService.SourceInput;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService.TestOutcome;
import com.unitel.unicampaign.domain.audience.Bccs3SourceSetting;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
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

/**
 * Kết nối BCCS3 Audience API — nguồn tạo tệp khách hàng AUDIENCE ("Tài liệu API tích hợp"). Một cấu hình cho cả hệ
 * thống; chỉ SUPER_ADMIN. API key mã hoá khi lưu, không bao giờ trả về.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/bccs3-source")
@RequiredArgsConstructor
@Tag(name = "bccs3-source", description = "Kết nối BCCS3 Audience API")
public class Bccs3SourceController {

    // ───── DTO ─────

    /** configured = false: chưa lưu lần nào (các trường còn lại là mặc định). */
    public record Bccs3SourceDto(boolean configured, String baseUrl, boolean hasApiKey, int connectTimeoutSeconds,
                                 int readTimeoutSeconds, int streamIdleSeconds, boolean enabled, TestResultDto lastTest,
                                 OffsetDateTime updatedAt, String updatedBy) {
    }

    /**
     * baseUrl gồm cả prefix, vd {@code http://host:8082/api/v1/internal/bbcs3}. apiKey null / rỗng = giữ giá trị đã lưu
     * (lần đầu bắt buộc). Timeout trống = mặc định (kết nối / phản hồi 10 giây, stream không có dòng mới 120 giây).
     */
    public record Bccs3SourceRequest(String baseUrl, String apiKey, Integer connectTimeoutSeconds,
                                     Integer readTimeoutSeconds, Integer streamIdleSeconds, boolean enabled) {
    }

    private final Bccs3SourceService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Cấu hình kết nối BCCS3 Audience", description = "configured = false khi chưa lưu lần nào.")
    public ApiResponse<Bccs3SourceDto> get() {
        return ApiResponse.ok(service.find().map(Bccs3SourceController::dto).orElseGet(Bccs3SourceController::unconfigured));
    }

    @PutMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình kết nối BCCS3 Audience",
            description = "apiKey bỏ trống = giữ giá trị đã lưu (lần đầu bắt buộc). Đổi địa chỉ / API key → xoá kết quả kiểm "
                    + "tra cũ. Tắt nguồn chỉ chặn tạo tệp mới; tệp đang nạp vẫn nạp tiếp.")
    @Auditable(actionType = "UPDATE", entityType = "BCCS3_SOURCE", entityId = "'1'",
            summary = "'Cập nhật kết nối BCCS3 Audience'")
    public ApiResponse<Bccs3SourceDto> save(@RequestBody Bccs3SourceRequest req) {
        return ApiResponse.ok(dto(service.save(new SourceInput(req.baseUrl(), req.apiKey(), req.connectTimeoutSeconds(),
                req.readTimeoutSeconds(), req.streamIdleSeconds(), req.enabled()), user())));
    }

    @PostMapping("/test-connection")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Kiểm tra kết nối BCCS3 theo cấu hình đã lưu",
            description = "Gọi GET /catalog/tables (chỉ đọc). Chưa cấu hình → 400 BCCS3_NOT_CONFIGURED.")
    @Auditable(actionType = "TEST", entityType = "BCCS3_SOURCE", entityId = "'1'",
            summary = "'Kiểm tra kết nối BCCS3: ' + #result.code")
    public ApiResponse<TestResultDto> testConnection() {
        TestOutcome r = service.testConnection(user());
        return ApiResponse.ok(new TestResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(), Times.toOffset(r.testedAt())));
    }

    private static Bccs3SourceDto dto(Bccs3SourceSetting s) {
        TestResultDto lastTest = s.getTestAt() == null ? null
                : new TestResultDto(Boolean.TRUE.equals(s.getTestOk()), s.getTestCode(), s.getTestDetail(),
                s.getTestLatencyMs(), Times.toOffset(s.getTestAt()));
        return new Bccs3SourceDto(true, s.getBaseUrl(), s.getApiKeyEnc() != null, s.getConnectTimeoutSeconds(),
                s.getReadTimeoutSeconds(), s.getStreamIdleSeconds(), s.isEnabled(), lastTest,
                Times.toOffset(s.getUpdatedAt()), s.getUpdatedBy());
    }

    private static Bccs3SourceDto unconfigured() {
        return new Bccs3SourceDto(false, null, false, 10, 10, 120, false, null, null, null);
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
