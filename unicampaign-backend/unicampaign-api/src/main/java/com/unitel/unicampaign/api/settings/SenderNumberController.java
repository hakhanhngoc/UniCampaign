package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.SenderKind;
import com.unitel.unicampaign.domain.settings.SenderNumber;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import com.unitel.unicampaign.domain.settings.SenderNumberService.GatewayInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.PolicyInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SenderInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.TestOutcome;
import com.unitel.unicampaign.domain.settings.SenderNumberService.TestSendOutcome;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WaTestSendInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WaTestSendOutcome;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WhatsAppInput;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Đầu số gửi tin + cấu hình riêng (kết nối, phạm vi workspace, chính sách gửi) — chuyển từ LaoAds. Từ V19 mỗi bản ghi
 * một kênh (SMS | USSD | WHATSAPP): {@code gateway} chỉ có ở SMS, {@code whatsapp} chỉ có ở WhatsApp, USSD không có
 * kết nối. Quản trị: SUPER_ADMIN. Wizard chiến dịch đọc {@code /available} theo workspace hiện tại.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/sender-numbers")
@RequiredArgsConstructor
@Tag(name = "sender-number", description = "Đầu số gửi tin và cấu hình từng đầu số")
public class SenderNumberController {

    // ───── DTO ─────

    public record TestResultDto(boolean ok, ConnectionTestCode code, String detail, Long latencyMs,
                                OffsetDateTime testedAt) {
    }

    /**
     * protocol: NONE | SMPP | HTTP | SOAP. url: HTTP API / endpoint SOAP; serviceId / sessionId / mtStatus: chỉ SOAP
     * sendMT (phần tử ServiceId / SessionId / Status).
     * Mật khẩu không bao giờ trả về — chỉ {@code hasPassword}.
     */
    public record GatewayDto(String protocol, String host, Integer port, String systemType, String url, String username,
                             boolean hasPassword, Integer tps, String serviceId, String sessionId, String mtStatus,
                             TestResultDto lastTest) {
    }

    /** "Gửi tin thử": receiver = số đã chuẩn hoá (856…). */
    public record SenderTestSendResultDto(boolean ok, ConnectionTestCode code, String detail, Long latencyMs,
                                          OffsetDateTime sentAt, String receiver) {
    }

    public record SenderTestSendRequest(@NotBlank @Size(max = 32) String isdn, @NotBlank String content) {
    }

    /**
     * ADA WhatsApp Business API (V28). Mật khẩu không bao giờ trả về — chỉ {@code hasPassword}. fromNumber = số WhatsApp
     * doanh nghiệp đã đăng ký ở ADA (tham số {@code from} khi gửi). webhookToken (V31): URL webhook trạng thái giao tin
     * cần đặt ở ADA BMP = {@code <địa chỉ công khai>/api/v1/webhooks/ada/{webhookToken}}.
     */
    public record WhatsAppDto(String apiUrl, String email, boolean hasPassword, String fromNumber,
                              String businessAccountId, TestResultDto lastTest, String webhookToken) {
    }

    /**
     * Một template WhatsApp trên ADA. bodyParams = số biến {{n}} của thân; buttonParams = số nút có phần động (URL có
     * {{1}}); headerType = IMAGE / VIDEO / DOCUMENT / TEXT / null; bodyExamples = giá trị mẫu ADA lưu cho các biến.
     */
    public record WhatsAppTemplateDto(String id, String name, String language, String status, String category,
                                      String headerType, String header, String body, String footer, int bodyParams,
                                      int buttonParams, List<String> buttons, List<String> bodyExamples) {

        public static WhatsAppTemplateDto from(WhatsAppGateway.Template t) {
            return new WhatsAppTemplateDto(t.id(), t.name(), t.language(), t.status(), t.category(), t.headerType(),
                    t.header(), t.body(), t.footer(), t.bodyParams(), t.buttonParams(), t.buttons(), t.bodyExamples());
        }
    }

    /** Danh sách template: ok = false khi ADA lỗi (đăng nhập, mạng…) — {@code code} / {@code detail} nói vì sao. */
    public record WhatsAppTemplatesDto(boolean ok, ConnectionTestCode code, String detail, List<WhatsAppTemplateDto> templates) {

        public static WhatsAppTemplatesDto from(WhatsAppGateway.TemplatePage p) {
            return new WhatsAppTemplatesDto(p.ok(), p.code(), p.detail(),
                    p.templates().stream().map(WhatsAppTemplateDto::from).toList());
        }
    }

    /**
     * Gửi thử WhatsApp. type = TEMPLATE (mặc định khi trống): templateName + templateLang + tham số như hành động WhatsApp
     * của chiến dịch; TEXT: text = tin văn bản thường (tối đa 4096 ký tự), chỉ tới được người đã nhắn tới số doanh nghiệp
     * trong 24 giờ qua. Trường bắt buộc theo loại tin được kiểm ở service (lỗi theo trường).
     */
    public record WhatsAppTestSendRequest(@NotBlank @Size(max = 32) String isdn, @Size(max = 16) String type,
                                          @Size(max = 512) String templateName, @Size(max = 16) String templateLang,
                                          List<String> params, @Size(max = 16) String headerType, String header,
                                          List<String> buttonParams, @Size(max = 4096) String text) {
    }

    /** Kết quả gửi thử WhatsApp: messageId = mã tin ADA trả (webhook trạng thái giao tin dùng mã này). */
    public record WhatsAppTestSendResultDto(boolean ok, ConnectionTestCode code, String detail, Long latencyMs,
                                            OffsetDateTime sentAt, String receiver, String messageId) {
    }

    /** Mọi trường null = theo chính sách chung. */
    public record PolicyDto(Integer retryMaxAttempts, Integer retryIntervalMinutes, Boolean silentHoursEnabled,
                            String silentFrom, String silentTo, Long dailyLimit) {
    }

    /**
     * channel: SMS | USSD | WHATSAPP. gateway: chỉ SMS (null ở kênh khác); whatsapp: chỉ WHATSAPP (null ở kênh khác).
     * {@code sentToday} = số tin chiến dịch gửi thành công hôm nay (giờ Lào) qua đầu số này; bắn tin thử không tính.
     */
    public record SenderDto(Long id, String code, String channel, SenderKind kind, String description, boolean enabled,
                            boolean allWorkspaces, List<Long> workspaceIds, GatewayDto gateway, WhatsAppDto whatsapp,
                            PolicyDto policy, long sentToday, OffsetDateTime createdAt, String createdBy,
                            OffsetDateTime updatedAt, String updatedBy) {
    }

    public record AvailableSenderDto(Long id, String code, String channel, SenderKind kind, String description) {
    }

    /**
     * password: null/rỗng = giữ mật khẩu đã lưu; khác rỗng = thay; clearPassword = xoá. serviceId / sessionId / mtStatus:
     * SOAP sendMT — sessionId / mtStatus chỉ chữ số, bỏ trống = "0" / "1".
     */
    public record GatewayRequest(String protocol, String host, Integer port, String systemType, String url,
                                 String username, String password, Boolean clearPassword, Integer tps, String serviceId,
                                 String sessionId, String mtStatus) {
    }

    /**
     * ADA: password null/rỗng = giữ mật khẩu đã lưu; khác rỗng = thay; clearPassword = xoá. apiUrl bỏ trống =
     * https://bizmsgapi.ada-asia.com/prod. email / password / fromNumber bắt buộc khi cấu hình kết nối.
     */
    public record WhatsAppRequest(String apiUrl, String email, String password, Boolean clearPassword, String fromNumber,
                                  String businessAccountId) {
    }

    /**
     * channel: SMS | USSD | WHATSAPP — bắt buộc khi thêm, bỏ qua khi sửa (kênh cố định sau khi tạo). kind: chỉ SMS cần;
     * USSD luôn SHORTCODE, WhatsApp luôn BRANDNAME. gateway: chỉ đọc ở SMS; whatsapp: chỉ đọc ở WhatsApp.
     */
    public record SenderRequest(@NotBlank @Size(max = 32) String code, @Size(max = 16) String channel, SenderKind kind,
                                @Size(max = 255) String description, boolean enabled,
                                boolean allWorkspaces, List<Long> workspaceIds, GatewayRequest gateway,
                                WhatsAppRequest whatsapp, PolicyDto policy) {

        SenderInput toInput() {
            GatewayInput gw = gateway == null ? GatewayInput.NONE
                    : new GatewayInput(gateway.protocol(), gateway.host(), gateway.port(), gateway.systemType(),
                    gateway.url(), gateway.username(), gateway.password(), Boolean.TRUE.equals(gateway.clearPassword()),
                    gateway.tps(), gateway.serviceId(), gateway.sessionId(), gateway.mtStatus());
            WhatsAppInput wa = whatsapp == null ? WhatsAppInput.NONE
                    : new WhatsAppInput(whatsapp.apiUrl(), whatsapp.email(), whatsapp.password(),
                    Boolean.TRUE.equals(whatsapp.clearPassword()), whatsapp.fromNumber(), whatsapp.businessAccountId());
            PolicyInput p = policy == null ? PolicyInput.INHERIT
                    : new PolicyInput(policy.retryMaxAttempts(), policy.retryIntervalMinutes(),
                    policy.silentHoursEnabled(), policy.silentFrom(), policy.silentTo(), policy.dailyLimit());
            return new SenderInput(code, kind, description, enabled, channel, allWorkspaces, workspaceIds, gw, wa, p);
        }
    }

    public record EnabledRequest(@NotNull Boolean enabled) {
    }

    private final SenderNumberService service;
    private final WorkspaceContext workspaceContext;

    // ───── Quản trị (SUPER_ADMIN) ─────

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Danh sách đầu số kèm cấu hình", description = "sentToday = số tin chiến dịch gửi thành công hôm nay (giờ Lào), không tính bắn tin thử.")
    public ApiResponse<List<SenderDto>> list() {
        Map<String, Long> today = service.sentToday();
        return ApiResponse.ok(service.list().stream().map(s -> dto(s, today)).toList());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Chi tiết đầu số")
    public ApiResponse<SenderDto> get(@PathVariable Long id) {
        return ApiResponse.ok(dto(service.get(id), service.sentToday()));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Thêm đầu số",
            description = "Trùng mã trong cùng kênh → 409 SENDER_CODE_DUPLICATE; dữ liệu sai → 400 VALIDATION_ERROR.")
    @Auditable(actionType = "CREATE", entityType = "SENDER_NUMBER", entityId = "#result.id",
            summary = "'Thêm đầu số ' + #result.channel + ' ' + #result.code")
    public ApiResponse<SenderDto> create(@Valid @RequestBody SenderRequest req) {
        return ApiResponse.ok(dto(service.create(req.toInput(), user()), service.sentToday()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Sửa đầu số và cấu hình",
            description = "Gửi đầy đủ; kênh không đổi được. gateway.password / whatsapp.password bỏ trống = giữ giá trị đã lưu.")
    @Auditable(actionType = "UPDATE", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "'Cập nhật đầu số ' + #result.channel + ' ' + #result.code")
    public ApiResponse<SenderDto> update(@PathVariable Long id, @Valid @RequestBody SenderRequest req) {
        return ApiResponse.ok(dto(service.update(id, req.toInput(), user()), service.sentToday()));
    }

    @PatchMapping("/{id}/enabled")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Bật / tắt đầu số")
    @Auditable(actionType = "UPDATE", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "(#result.enabled ? 'Bật' : 'Tắt') + ' đầu số ' + #result.channel + ' ' + #result.code")
    public ApiResponse<SenderDto> setEnabled(@PathVariable Long id, @Valid @RequestBody EnabledRequest req) {
        return ApiResponse.ok(dto(service.setEnabled(id, req.enabled(), user()), service.sentToday()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Xoá đầu số",
            description = "Còn chiến dịch chưa kết thúc / huỷ (kể cả Nháp, Bị từ chối) dùng đầu số ở cùng kênh → 409 "
                    + "SENDER_IN_USE; khi đó tắt đầu số thay vì xoá.")
    @Auditable(actionType = "DELETE", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "'Xoá đầu số ' + #result.channel + ' ' + #result.code")
    public ApiResponse<SenderDto> delete(@PathVariable Long id) {
        return ApiResponse.ok(dto(service.delete(id, user()), Map.of()));
    }

    @PostMapping("/{id}/test-connection")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Kiểm tra kết nối theo cấu hình đã lưu",
            description = "SMS — SMPP: bind_transceiver rồi unbind; HTTP: GET URL; SOAP: TCP + WSDL. WhatsApp: đăng nhập ADA "
                    + "POST {apiUrl}/user/login bằng email / mật khẩu (không gửi tin). USSD hoặc chưa cấu hình → 400 VALIDATION_ERROR.")
    @Auditable(actionType = "TEST", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "'Kiểm tra kết nối đầu số id=' + #id + ': ' + #result.code")
    public ApiResponse<TestResultDto> testConnection(@PathVariable Long id) {
        TestOutcome r = service.testConnection(id, user());
        return ApiResponse.ok(new TestResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(), Times.toOffset(r.testedAt())));
    }

    @PostMapping("/{id}/test-send")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Gửi một tin thật tới một số thuê bao qua gateway đã lưu của đầu số",
            description = "Chỉ hỗ trợ SOAP sendMT; nguồn gửi = mã đầu số. Kết nối khác → 400 VALIDATION_ERROR (gateway.protocol). "
                    + "ok = gateway đã nhận yêu cầu (HTTP 200, không SOAP Fault); detail kèm sendMTResult.")
    @Auditable(actionType = "TEST_SEND", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "'Gửi tin thử qua đầu số id=' + #id + ': ' + #result.code")
    public ApiResponse<SenderTestSendResultDto> sendTestMessage(@PathVariable Long id, @Valid @RequestBody SenderTestSendRequest req) {
        TestSendOutcome r = service.testSend(id, req.isdn(), req.content(), user());
        return ApiResponse.ok(new SenderTestSendResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(),
                Times.toOffset(r.sentAt()), r.receiver()));
    }

    @GetMapping("/{id}/whatsapp-templates")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Template WhatsApp của brand trên ADA (mọi trạng thái)",
            description = "Đăng nhập ADA bằng kết nối đã lưu rồi GET {apiUrl}/template?pageNo=… (đọc hết các trang). ADA lỗi → "
                    + "ok = false kèm code / detail. Không phải brand WhatsApp hoặc chưa cấu hình kết nối → 400 VALIDATION_ERROR.")
    public ApiResponse<WhatsAppTemplatesDto> whatsappTemplates(@PathVariable Long id) {
        return ApiResponse.ok(WhatsAppTemplatesDto.from(service.whatsappTemplates(id)));
    }

    @PostMapping("/{id}/whatsapp-test-send")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Gửi một tin WhatsApp thật (template hoặc văn bản) qua kết nối ADA đã lưu của brand",
            description = "POST {apiUrl}/message: type=TEMPLATE (mặc định) gửi type=template; type=TEXT gửi type=text — WhatsApp chỉ "
                    + "giao khi người nhận đã nhắn tới số doanh nghiệp trong 24 giờ qua, ngoài phiên ADA vẫn nhận gửi và lỗi về qua "
                    + "webhook. ok = ADA đã nhận gửi (errorCode 0), messageId = data[0]; ADA từ chối (11201 template chưa có / đang "
                    + "duyệt, 10702 sai số gửi, 10202 thiếu tham số) → ok = false kèm detail.")
    @Auditable(actionType = "TEST_SEND", entityType = "SENDER_NUMBER", entityId = "#id",
            summary = "'Gửi thử WhatsApp qua brand id=' + #id + ': ' + #result.code")
    public ApiResponse<WhatsAppTestSendResultDto> whatsappTestSend(@PathVariable Long id,
                                                                    @Valid @RequestBody WhatsAppTestSendRequest req) {
        WaTestSendOutcome r = service.testSendWhatsApp(id, new WaTestSendInput(req.isdn(), req.type(), req.templateName(),
                req.templateLang(), req.params(), req.headerType(), req.header(), req.buttonParams(), req.text()), user());
        return ApiResponse.ok(new WhatsAppTestSendResultDto(r.ok(), r.code(), r.detail(), r.latencyMs(),
                Times.toOffset(r.sentAt()), r.receiver(), r.messageId()));
    }

    // ───── Cho wizard chiến dịch (theo workspace) ─────

    @GetMapping("/available/whatsapp-templates")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE') or @perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Template WhatsApp đã được Meta duyệt của một brand workspace được dùng",
            description = "sender = mã brand WhatsApp. Chỉ template APPROVED. Brand không có / tắt / ngoài phạm vi / chưa cấu "
                    + "hình → 400 VALIDATION_ERROR (senderId); ADA lỗi → ok = false kèm code / detail.")
    public ApiResponse<WhatsAppTemplatesDto> availableWhatsappTemplates(@RequestParam String sender) {
        return ApiResponse.ok(WhatsAppTemplatesDto.from(
                service.whatsappTemplatesFor(workspaceContext.requireWorkspaceId(), sender)));
    }

    @GetMapping("/available")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Đầu số workspace hiện tại được dùng",
            description = "Chỉ đầu số đang bật, trong phạm vi workspace và đúng kênh (bỏ trống = mọi kênh).")
    public ApiResponse<List<AvailableSenderDto>> available(@RequestParam(required = false) String channel) {
        Channel c = null;
        if (channel != null && !channel.isBlank()) {
            try {
                c = Channel.valueOf(channel.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw UniCampaignException.validation(List.of(new FieldViolation("channel", "error.validation.invalidValue",
                        "Giá trị không hợp lệ")));
            }
        }
        return ApiResponse.ok(service.available(workspaceContext.requireWorkspaceId(), c).stream()
                .map(s -> new AvailableSenderDto(s.getId(), s.getCode(), s.getChannel().name(), s.getKind(),
                        s.getDescription()))
                .toList());
    }

    // ───── map ─────

    static SenderDto dto(SenderNumber s, Map<String, Long> sentToday) {
        // Kết quả kiểm tra kết nối dùng chung cột GW_TEST_* cho SMS và WhatsApp
        TestResultDto lastTest = s.getGwTestAt() == null ? null
                : new TestResultDto(Boolean.TRUE.equals(s.getGwTestOk()), s.getGwTestCode(), s.getGwTestDetail(),
                s.getGwTestLatencyMs(), Times.toOffset(s.getGwTestAt()));
        GatewayDto gw = s.getChannel() != Channel.SMS ? null
                : new GatewayDto(s.getGwProtocol() == null ? "NONE" : s.getGwProtocol().name(), s.getGwHost(),
                s.getGwPort(), s.getGwSystemType(), s.getGwUrl(), s.getGwUsername(), s.getGwPasswordEnc() != null,
                s.getGwTps(), s.getGwServiceId(), s.getGwSessionId(), s.getGwMtStatus(), lastTest);
        WhatsAppDto wa = s.getChannel() != Channel.WHATSAPP ? null
                : new WhatsAppDto(s.getWaApiUrl(), s.getWaEmail(), s.getWaPasswordEnc() != null, s.getWaFromNumber(),
                s.getWaBusinessAccountId(), lastTest, s.getWaWebhookToken());
        PolicyDto policy = new PolicyDto(s.getRetryMax(), s.getRetryIntervalMin(), s.getSilentEnabled(),
                s.getSilentFrom(), s.getSilentTo(), s.getDailyLimit());
        List<Long> ws = s.isAllWorkspaces() || s.getWorkspaceIds() == null ? List.of()
                : s.getWorkspaceIds().stream().sorted().toList();
        return new SenderDto(s.getId(), s.getCode(), s.getChannel().name(), s.getKind(), s.getDescription(),
                s.isEnabled(), s.isAllWorkspaces(), ws, gw, wa, policy, sentToday.getOrDefault(SenderNumberService.sentKey(s.getChannel(), s.getCode()), 0L),
                Times.toOffset(s.getCreatedAt()), s.getCreatedBy(), Times.toOffset(s.getUpdatedAt()), s.getUpdatedBy());
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
