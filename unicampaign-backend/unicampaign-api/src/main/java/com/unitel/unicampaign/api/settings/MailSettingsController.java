package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.settings.SenderNumberController.TestResultDto;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.mail.MailKind;
import com.unitel.unicampaign.domain.mail.MailOutbox;
import com.unitel.unicampaign.domain.mail.MailSecurity;
import com.unitel.unicampaign.domain.mail.MailSetting;
import com.unitel.unicampaign.domain.mail.MailSettingService;
import com.unitel.unicampaign.domain.mail.MailSettingService.MailInput;
import com.unitel.unicampaign.domain.mail.MailSettingService.TestOutcome;
import com.unitel.unicampaign.domain.mail.MailStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Máy chủ SMTP gửi email cảnh báo chiến dịch (yêu cầu 21/12/2026, mục 4) và nhật ký thư đã xếp / gửi. Một cấu hình
 * cho cả hệ thống; chỉ SUPER_ADMIN.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/mail")
@RequiredArgsConstructor
@Tag(name = "mail-settings", description = "Email cảnh báo chiến dịch: máy chủ SMTP và nhật ký gửi")
public class MailSettingsController {

    // ───── DTO ─────

    /** configured = false: chưa lưu lần nào (các trường còn lại là mặc định). Mật khẩu không bao giờ trả về. */
    public record MailSettingsDto(boolean configured, String host, Integer port, MailSecurity security, String username,
                                  boolean hasPassword, String fromAddress, String fromName, String appUrl, String language,
                                  int timeoutSeconds, boolean enabled, boolean alertFailure, boolean alertCompleted,
                                  int failureIntervalMinutes, TestResultDto lastTest, OffsetDateTime updatedAt,
                                  String updatedBy) {
    }

    /**
     * password: null / rỗng = giữ mật khẩu đã lưu; clearPassword = xoá. username trống = máy chủ không yêu cầu đăng
     * nhập. language VI | EN | LO (mặc định VI). Số trống = mặc định (timeout 10 giây, khoảng gom lỗi 60 phút).
     */
    public record MailSettingsRequest(String host, Integer port, MailSecurity security, String username, String password,
                                      boolean clearPassword, String fromAddress, String fromName, String appUrl,
                                      String language, Integer timeoutSeconds, boolean enabled, boolean alertFailure,
                                      boolean alertCompleted, Integer failureIntervalMinutes) {
    }

    public record TestMailRequest(@NotBlank @Size(max = 255) String to) {
    }

    public record MailOutboxDto(Long id, MailKind kind, Long campaignId, Long workspaceId, List<String> recipients,
                                String subject, String body, MailStatus status, int attempts, String lastError,
                                Long failedCount, OffsetDateTime periodFrom, OffsetDateTime periodTo,
                                OffsetDateTime createdAt, OffsetDateTime nextAt, OffsetDateTime sentAt) {
        static MailOutboxDto from(MailOutbox m) {
            List<String> to = m.getRecipients() == null || m.getRecipients().isBlank() ? List.of()
                    : List.of(m.getRecipients().split(","));
            return new MailOutboxDto(m.getId(), m.getKind(), m.getCampaignId(), m.getWorkspaceId(), to, m.getSubject(),
                    m.getBody(), m.getStatus(), m.getAttempts(), m.getLastError(), m.getFailedCount(),
                    Times.toOffset(m.getPeriodFrom()), Times.toOffset(m.getPeriodTo()), Times.toOffset(m.getCreatedAt()),
                    Times.toOffset(m.getNextAt()), Times.toOffset(m.getSentAt()));
        }
    }

    private final MailSettingService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Cấu hình máy chủ gửi email cảnh báo", description = "configured = false khi chưa lưu lần nào.")
    public ApiResponse<MailSettingsDto> get() {
        return ApiResponse.ok(service.find().map(MailSettingsController::dto).orElseGet(MailSettingsController::unconfigured));
    }

    @PutMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu cấu hình máy chủ gửi email cảnh báo",
            description = "Đổi máy chủ / cổng / bảo mật / tài khoản / mật khẩu → xoá kết quả kiểm tra cũ. Tắt → thư còn chờ "
                    + "chuyển SKIPPED.")
    @Auditable(actionType = "UPDATE", entityType = "MAIL_SETTING", entityId = "'1'",
            summary = "'Cập nhật máy chủ gửi email' + (#result.enabled ? ' (bật)' : ' (tắt)')")
    public ApiResponse<MailSettingsDto> save(@RequestBody MailSettingsRequest req) {
        return ApiResponse.ok(dto(service.save(new MailInput(req.host(), req.port(), req.security(), req.username(),
                req.password(), req.clearPassword(), req.fromAddress(), req.fromName(), req.appUrl(), req.language(),
                req.timeoutSeconds(), req.enabled(), req.alertFailure(), req.alertCompleted(), req.failureIntervalMinutes()),
                user())));
    }

    @PostMapping("/test-connection")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Kiểm tra kết nối SMTP theo cấu hình đã lưu",
            description = "Kết nối và đăng nhập (nếu có tài khoản) rồi ngắt — không gửi thư. Chưa cấu hình → 400.")
    @Auditable(actionType = "TEST", entityType = "MAIL_SETTING", entityId = "'1'",
            summary = "'Kiểm tra kết nối máy chủ email: ' + #result.code")
    public ApiResponse<TestResultDto> testConnection() {
        return ApiResponse.ok(result(service.testConnection(user())));
    }

    @PostMapping("/test-mail")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Gửi một thư thử tới địa chỉ nhập vào",
            description = "Theo cấu hình đã lưu (không cần đang bật). Lỗi máy chủ mail vẫn trả 200 với ok = false.")
    @Auditable(actionType = "TEST_SEND", entityType = "MAIL_SETTING", entityId = "'1'",
            summary = "'Gửi thư thử: ' + #result.code")
    public ApiResponse<TestResultDto> testMail(@Valid @RequestBody TestMailRequest req) {
        return ApiResponse.ok(result(service.sendTest(req.to(), user())));
    }

    @GetMapping("/outbox")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Nhật ký email cảnh báo (mới nhất trước)", description = "status trống = mọi trạng thái.")
    public ApiResponse<List<MailOutboxDto>> outbox(@RequestParam(required = false) MailStatus status,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        Pageable p = PageParams.of(page, size);
        Pageable sorted = PageRequest.of(p.getPageNumber(), p.getPageSize(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return ApiResponse.page(service.outbox(status, sorted), MailOutboxDto::from);
    }

    private static TestResultDto result(TestOutcome r) {
        return new TestResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(), Times.toOffset(r.testedAt()));
    }

    private static MailSettingsDto dto(MailSetting s) {
        TestResultDto lastTest = s.getTestAt() == null ? null
                : new TestResultDto(Boolean.TRUE.equals(s.getTestOk()), s.getTestCode(), s.getTestDetail(),
                s.getTestLatencyMs(), Times.toOffset(s.getTestAt()));
        return new MailSettingsDto(true, s.getHost(), s.getPort(), s.getSecurity(), s.getUsername(),
                s.getPasswordEnc() != null, s.getFromAddress(), s.getFromName(), s.getAppUrl(), s.getLanguage(),
                s.getTimeoutSeconds(), s.isEnabled(), s.isAlertFailure(), s.isAlertCompleted(),
                s.getFailureIntervalMinutes(), lastTest, Times.toOffset(s.getUpdatedAt()), s.getUpdatedBy());
    }

    private static MailSettingsDto unconfigured() {
        return new MailSettingsDto(false, null, 587, MailSecurity.STARTTLS, null, false, null, "UniCampaign", null, "VI",
                10, false, true, true, 60, null, null, null);
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
