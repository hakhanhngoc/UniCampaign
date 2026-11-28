package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.campaign.DashboardService;
import com.unitel.unicampaign.domain.campaign.DashboardService.ChannelStat;
import com.unitel.unicampaign.domain.campaign.DashboardService.Summary;
import com.unitel.unicampaign.domain.campaign.DashboardService.TrendPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Tổng quan workspace (REPORT_VIEW). Số liệu gửi tin = 0 cho tới khi có engine gửi tin (đợt 3). */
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
    @Operation(summary = "Chỉ số tổng quan", description = "totalCampaigns so với số chiến dịch trước periodDays ngày.")
    public ApiResponse<Summary> summary(@RequestParam(defaultValue = "7") int periodDays) {
        return ApiResponse.ok(service.summary(workspace.requireWorkspaceId(), periodDays));
    }

    @GetMapping("/trend")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Xu hướng gửi / mở / chuyển đổi theo ngày")
    public ApiResponse<List<TrendPoint>> trend(@RequestParam(defaultValue = "30") int days) {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(service.trend(days));
    }

    @GetMapping("/channels")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Hiệu quả theo kênh")
    public ApiResponse<List<ChannelStat>> channels(@RequestParam(defaultValue = "30") int days) {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(service.channels());
    }
}
