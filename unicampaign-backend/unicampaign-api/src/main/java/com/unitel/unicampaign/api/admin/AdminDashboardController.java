package com.unitel.unicampaign.api.admin;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.dashboard.AdminDashboardService;
import com.unitel.unicampaign.domain.dashboard.AdminDashboardService.Summary;
import com.unitel.unicampaign.domain.dashboard.AdminDashboardService.TopWorkspace;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Dashboard Super Admin toàn hệ thống (QA DEV-022 + DEV-016, SRS 3.1.1–3.1.4, 3.1.6, 3.1.7). Chỉ SUPER_ADMIN, không cần
 * X-Workspace-Id. periodDays kẹp 1–365 (mặc định 7), limit kẹp 1–50 (mặc định 10) — không báo lỗi.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/admin/dashboard")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
@Tag(name = "admin-dashboard", description = "Dashboard Super Admin (toàn hệ thống)")
public class AdminDashboardController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final AdminDashboardService service;

    @GetMapping("/summary")
    @Operation(summary = "Workspace hoạt động, chiến dịch đang chạy, tổng chiến dịch, tổng người dùng (+ % so với kỳ trước)",
            description = "growth = round((total − previousTotal) × 100 / previousTotal, 2); previousTotal = 0 → growth null.")
    public ApiResponse<Summary> summary(@RequestParam(defaultValue = "7") int periodDays) {
        return ApiResponse.ok(service.summary(periodDays));
    }

    @GetMapping("/top-workspaces")
    @Operation(summary = "Top workspace theo số chiến dịch",
            description = "Chỉ workspace có ≥ 1 chiến dịch (gồm cả LOCKED); giảm dần theo số chiến dịch, hoà theo code.")
    public ApiResponse<List<TopWorkspace>> topWorkspaces(@RequestParam(defaultValue = "10") int limit) {
        return ApiResponse.ok(service.topWorkspaces(limit));
    }

    @GetMapping("/export/top-workspaces")
    @Operation(summary = "Xuất Excel top workspace (.xlsx, không bọc envelope) — cùng nội dung với /top-workspaces")
    @Auditable(actionType = "EXPORT", entityType = "DASHBOARD", summary = "'Xuất Excel top workspace'")
    public ResponseEntity<byte[]> exportTopWorkspaces(@RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=top-workspaces.xlsx")
                .body(service.exportTopWorkspaces(limit));
    }
}
