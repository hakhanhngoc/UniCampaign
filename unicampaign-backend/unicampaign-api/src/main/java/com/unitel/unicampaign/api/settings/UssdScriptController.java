package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.ussd.UssdGateway;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Kịch bản USSD Push (đọc — đợt 1; thêm / sửa / bật tắt qua API 03 / 04 — đợt 2) và báo cáo USSD của chiến dịch.
 * UniCampaign gọi USSD thay trình duyệt. Màn quản trị kịch bản: SUPER_ADMIN; ô chọn kịch bản trong wizard: CAMPAIGN_VIEW (chỉ kịch
 * bản đang bật, kết nối phải đang bật); báo cáo: REPORT_VIEW. Lỗi phía USSD → 400 USSD_REJECTED / 503 USSD_UNAVAILABLE,
 * chưa cấu hình → 400 USSD_NOT_CONFIGURED.
 */
@RestController
@RequestMapping(ApiPaths.V1)
@RequiredArgsConstructor
@Tag(name = "ussd", description = "Kịch bản và báo cáo USSD Push")
public class UssdScriptController {

    /** Báo cáo API 10 theo mã chiến dịch. configured = false: chưa cấu hình kết nối (mọi số = 0). */
    public record UssdReportDto(boolean configured, String campaignCode, long totalPushed, long totalResponded,
                                long totalRegisterSuccess, long totalRegisterFailed, long totalRegisterUnknown,
                                List<UssdGateway.ProgramReport> programs) {
    }

    /** Bật / tắt: 1 bật, 0 tắt. */
    public record StatusRequest(Integer status) {
    }

    /** Gửi thử: đúng một số thuê bao; requestKey (tuỳ chọn) giữ nguyên khi gửi lại để USSD không push trùng. */
    public record TestRequest(String isdn, String requestKey) {
    }

    private final UssdGatewayService service;
    private final CampaignService campaigns;
    private final WorkspaceContext workspace;

    @GetMapping("/ussd/scripts")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Danh sách kịch bản USSD (API 01)", description = "page từ 0; size 1..100.")
    public ApiResponse<List<UssdGateway.ScriptSummary>> list(
            @RequestParam(required = false) String keyword,
            @Parameter(description = "0 tắt, 1 bật; trống = cả hai") @RequestParam(required = false) Integer status,
            @Parameter(description = "1 thông báo, 2 có menu; trống = cả hai") @RequestParam(required = false) Integer pushType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.page(service.scripts(keyword, status, pushType, page, size), s -> s);
    }

    @GetMapping("/ussd/scripts/{programId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Chi tiết kịch bản USSD (API 02)",
            description = "Tài khoản SCRIPT_ADMIN nhận đủ bước / chuyển bước; CAMPAIGN_RUN chỉ nhận tin mở đầu và khung giờ.")
    public ApiResponse<UssdGateway.ScriptDetail> get(@PathVariable long programId) {
        return ApiResponse.ok(service.script(programId, false));
    }

    @PostMapping("/ussd/scripts")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdCreateScript", summary = "Thêm kịch bản USSD (API 03)",
            description = "stateId của bước là số âm (-1, -2…); USSD cấp ID thật trong stateIdMap. Lỗi quy tắc bước / nhánh / "
                    + "khung giờ → 400 VALIDATION_ERROR, field là đường dẫn của USSD (vd states[2].content). Mất kết nối → "
                    + "503 (createUnknown): tải lại danh sách trước khi tạo lại.")
    @Auditable(actionType = "CREATE", entityType = "USSD_SCRIPT", entityId = "#result.programId",
            summary = "'Thêm kịch bản USSD ' + #result.programId + ': ' + #in.name()")
    public ApiResponse<UssdGateway.ScriptSaveResult> create(@RequestBody UssdGateway.ScriptInput in) {
        return ApiResponse.ok(service.createScript(in, user()));
    }

    @PutMapping("/ussd/scripts/{programId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdUpdateScript", summary = "Sửa toàn bộ kịch bản USSD (API 04)",
            description = "Kịch bản phải đang tắt (409 SCRIPT_IN_USE của USSD → 400 USSD_REJECTED). Bước cũ giữ stateId dương, "
                    + "bước mới số âm, bước cũ không gửi lên bị xoá.")
    @Auditable(actionType = "UPDATE", entityType = "USSD_SCRIPT", entityId = "#programId",
            summary = "'Sửa kịch bản USSD ' + #programId + ': ' + #in.name()")
    public ApiResponse<UssdGateway.ScriptSaveResult> update(@PathVariable long programId,
                                                            @RequestBody UssdGateway.ScriptInput in) {
        return ApiResponse.ok(service.updateScript(programId, in, user()));
    }

    @PostMapping("/ussd/scripts/{programId}/status")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdScriptStatus", summary = "Bật / tắt kịch bản USSD (API 04)",
            description = "Tắt bỏ mọi thuê bao đang chờ gửi (skippedCount), không khôi phục.")
    @Auditable(actionType = "UPDATE", entityType = "USSD_SCRIPT", entityId = "#programId",
            summary = "(#req.status() == 1 ? 'Bật' : 'Tắt') + ' kịch bản USSD ' + #programId"
                    + " + (#result == null || #result.skippedCount == 0 ? '' : ' (bỏ ' + #result.skippedCount + ' thuê bao đang chờ)')")
    public ApiResponse<UssdGateway.ScriptSaveResult> status(@PathVariable long programId, @RequestBody StatusRequest req) {
        return ApiResponse.ok(service.setScriptStatus(programId, req.status(), user()));
    }

    @PostMapping("/ussd/scripts/{programId}/test")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdTestScript", summary = "Gửi thử kịch bản USSD tới một số (API 09)",
            description = "Đúng một số: phần sau mã nước là 20 + 8 chữ số hoặc 30 + 7 chữ số, có thể kèm 856 / +856 / 0. Sai "
                    + "định dạng → 400 VALIDATION_ERROR (field isdn), không gọi USSD. Kết nối phải đang bật. campaignId cố định "
                    + "UC-TEST, batchId = UCT-<programId>-<requestKey> (cùng requestKey → USSD trả DUPLICATE, không push lại; trống → theo thời điểm), hạn gửi 1 giờ. Gửi được mọi giờ: trong khung giờ của kịch bản → gửi thẳng; ngoài giờ → qua bản sao '[TEST] #<id> …' "
                    + "(khung 00:00–23:59, tạo / cập nhật tự động, cần tài khoản USSD có SCRIPT_ADMIN; ẩn khỏi ô chọn của wizard). "
                    + "viaProgramId / viaCopy cho biết kịch bản đã nhận lô.")
    @Auditable(actionType = "TEST_SEND", entityType = "USSD_SCRIPT", entityId = "#programId",
            summary = "'Gửi thử kịch bản USSD ' + #programId + (#result.viaCopy ? ' qua bản sao ' + #result.viaProgramId : '')"
                    + " + ' tới ' + #result.isdnMasked + ' (' + #result.result + ')'")
    public ApiResponse<UssdGatewayService.TestPushOutcome> test(@PathVariable long programId, @RequestBody TestRequest req) {
        return ApiResponse.ok(service.testPush(programId, req == null ? null : req.isdn(), req == null ? null : req.requestKey(), user()));
    }

    @GetMapping("/ussd/scripts/available")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Kịch bản USSD đang bật — ô chọn của wizard", description = "Kết nối phải đang bật. page từ 0.")
    public ApiResponse<List<UssdGateway.ScriptSummary>> available(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ApiResponse.page(service.availableScripts(keyword, page, size), s -> s);
    }

    @GetMapping("/ussd/scripts/available/{programId}")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Xem trước kịch bản USSD cho wizard", description = "Kết nối phải đang bật.")
    public ApiResponse<UssdGateway.ScriptDetail> availableOne(@PathVariable long programId) {
        return ApiResponse.ok(service.script(programId, true));
    }

    @GetMapping("/campaigns/{id}/ussd-report")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Báo cáo USSD của chiến dịch (API 10)",
            description = "Theo mã chiến dịch (campaignId gửi sang USSD). Mọi số là số thuê bao khác nhau. Chưa cấu hình "
                    + "kết nối → configured = false, số 0.")
    public ApiResponse<UssdReportDto> report(@PathVariable Long id) {
        Campaign c = campaigns.get(workspace.requireWorkspaceId(), id);
        UssdGateway.Report r = service.report(c.getCode());
        if (r == null) {
            return ApiResponse.ok(new UssdReportDto(false, c.getCode(), 0, 0, 0, 0, 0, List.of()));
        }
        return ApiResponse.ok(new UssdReportDto(true, c.getCode(), r.totalPushed(), r.totalResponded(),
                r.totalRegisterSuccess(), r.totalRegisterFailed(), r.totalRegisterUnknown(),
                r.programs() == null ? List.of() : r.programs()));
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
