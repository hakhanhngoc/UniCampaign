package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.DashboardEffectService;
import com.unitel.unicampaign.domain.campaign.DashboardExcelService;
import com.unitel.unicampaign.domain.campaign.DashboardService;
import com.unitel.unicampaign.domain.campaign.DashboardService.ChannelStat;
import com.unitel.unicampaign.domain.campaign.DashboardService.Range;
import com.unitel.unicampaign.domain.campaign.DashboardService.Summary;
import com.unitel.unicampaign.domain.campaign.DashboardService.TrendPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Tổng quan workspace (REPORT_VIEW) theo khoảng ngày {@code from..to} ({@code yyyy-MM-dd}, giờ Lào, tính cả hai đầu,
 * tối đa 90 ngày). Không gửi {@code from}/{@code to} ⇒ dùng {@code periodDays}/{@code days} ngày gần nhất (tham số cũ).
 * Số tin SMS đã gửi / KH đã tiếp cận lấy từ bộ máy gửi tin chiến dịch; báo nhận, mở, click, chuyển đổi chưa có nguồn = 0.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/dashboard")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "dashboard", description = "Tổng quan")
public class DashboardController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final DashboardService service;
    private final DashboardExcelService excel;
    private final DashboardEffectService effects;
    private final WorkspaceContext workspace;

    @GetMapping("/summary")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Chỉ số tổng quan",
            description = "Chỉ số tại cuối kỳ (to = hôm nay ⇒ hiện tại) so với đầu kỳ (đầu ngày from).")
    public ApiResponse<Summary> summary(
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @Parameter(description = "Dùng khi không có from/to") @RequestParam(defaultValue = "7") int periodDays) {
        return ApiResponse.ok(service.summary(workspace.requireWorkspaceId(), Range.of(from, to, periodDays)));
    }

    @GetMapping("/trend")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Xu hướng gửi / mở / chuyển đổi theo ngày", description = "Mỗi ngày của from..to một điểm.")
    public ApiResponse<List<TrendPoint>> trend(
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @Parameter(description = "Dùng khi không có from/to") @RequestParam(defaultValue = "30") int days) {
        Range range = Range.of(from, to, days);
        return ApiResponse.ok(service.trend(workspace.requireWorkspaceId(), range));
    }

    @GetMapping("/channels")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Hiệu quả theo kênh")
    public ApiResponse<List<ChannelStat>> channels(
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @Parameter(description = "Dùng khi không có from/to") @RequestParam(defaultValue = "30") int days) {
        Range range = Range.of(from, to, days);
        return ApiResponse.ok(service.channels(workspace.requireWorkspaceId(), range));
    }

    @GetMapping("/effectiveness")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Chi phí và hiệu quả theo chiến dịch / nhóm / mục tiêu (UC-04 trường 13–15)",
            description = "Tin SENT / FAILED và Đã chi trong kỳ. Top 5 tạm xếp theo tỷ lệ gửi thành công (chưa có doanh thu "
                    + "để tính ROI); best và worst không trùng nhau.")
    public ApiResponse<DashboardEffectService.Effectiveness> effectiveness(
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @Parameter(description = "Dùng khi không có from/to") @RequestParam(defaultValue = "7") int periodDays) {
        return ApiResponse.ok(effects.effectiveness(workspace.requireWorkspaceId(), Range.of(from, to, periodDays)));
    }

    @GetMapping("/export")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Xuất Excel dashboard (.xlsx, không bọc envelope)",
            description = "SRS BR-04.6: workspace hiện tại, khoảng from..to (tối đa 90 ngày) kèm kỳ so sánh N ngày liền trước. "
                    + "5 sheet: Tổng quan KPI, Xu hướng theo ngày, Hiệu quả theo kênh, Top 5 chiến dịch ROI, Hiệu quả theo "
                    + "Nhóm & Mục tiêu; tiêu đề theo Accept-Language. Lỗi (400 khoảng ngày…) trả envelope JSON.")
    @Auditable(actionType = "EXPORT", entityType = "DASHBOARD", workspaceId = "#workspaceHeader",
            summary = "'Xuất Excel dashboard ' + (#from ?: '') + ' → ' + (#to ?: '')")
    public ResponseEntity<byte[]> export(
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @Parameter(description = "Dùng khi không có from/to") @RequestParam(defaultValue = "7") int periodDays) {
        long ws = workspace.requireWorkspaceId();
        Range range = Range.of(from, to, periodDays);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(excel.fileName(ws, range)).build().toString())
                .body(excel.export(ws, range));
    }
}
