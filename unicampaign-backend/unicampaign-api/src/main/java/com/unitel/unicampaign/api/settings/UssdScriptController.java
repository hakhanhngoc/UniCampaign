package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Kịch bản USSD Push (đợt 1 chỉ đọc — tạo / sửa vẫn làm trên hệ thống USSD) và báo cáo USSD của chiến dịch. UniCampaign
 * gọi USSD thay trình duyệt. Màn quản trị kịch bản: SUPER_ADMIN; ô chọn kịch bản trong wizard: CAMPAIGN_VIEW (chỉ kịch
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
}
