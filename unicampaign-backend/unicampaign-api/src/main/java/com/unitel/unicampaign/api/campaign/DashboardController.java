package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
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
 * tối đa 365 ngày). Không gửi {@code from}/{@code to} ⇒ dùng {@code periodDays}/{@code days} ngày gần nhất (tham số cũ).
 * Số liệu gửi tin = 0 cho tới khi có engine gửi tin (đợt 3).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/dashboard")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "dashboard", description = "Tổng quan")
public class DashboardController {

    private final DashboardService service;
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
        workspace.requireWorkspaceId();
        return ApiResponse.ok(service.trend(range));
    }

    @GetMapping("/channels")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Hiệu quả theo kênh")
    public ApiResponse<List<ChannelStat>> channels(
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @Parameter(description = "Dùng khi không có from/to") @RequestParam(defaultValue = "30") int days) {
        Range range = Range.of(from, to, days);
        workspace.requireWorkspaceId();
        return ApiResponse.ok(service.channels(range));
    }
}
