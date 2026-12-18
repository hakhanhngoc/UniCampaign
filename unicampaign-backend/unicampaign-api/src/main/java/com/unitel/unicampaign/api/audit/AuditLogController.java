package com.unitel.unicampaign.api.audit;

import com.unitel.unicampaign.api.audit.dto.AuditLogDto;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.DateParams;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.AuditExcelService;
import com.unitel.unicampaign.domain.audit.AuditFilter;
import com.unitel.unicampaign.domain.audit.AuditService;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Contract §8 — nhật ký hệ thống.
 * SUPER_ADMIN: xem tất cả (tuỳ chọn lọc {@code workspaceId}); user khác: cần AUDIT_VIEW (tách khỏi REPORT_VIEW từ V14, SRS BR-20.3) + X-Workspace-Id,
 * chỉ thấy log của workspace đó.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/audit-logs")
@RequiredArgsConstructor
@WorkspaceScoped(required = false)
@Tag(name = "audit-log", description = "Nhật ký hệ thống")
public class AuditLogController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final AuditService auditService;
    private final AuditExcelService excelService;
    private final WorkspaceContext workspaceContext;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN') or @perm.has('AUDIT_VIEW')")
    @Operation(summary = "Tra cứu nhật ký", description = "from/to: yyyy-MM-dd (giờ Lào, to tính hết ngày) "
            + "hoặc ISO-8601. actor tìm 'chứa'. status SUCCESS | FAILED. workspaceId chỉ có tác dụng với SUPER_ADMIN.")
    public ApiResponse<List<AuditLogDto>> list(@RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size,
                                               @RequestParam(required = false) String actor,
                                               @RequestParam(required = false) String actionType,
                                               @RequestParam(required = false) String entityType,
                                               @RequestParam(required = false) String from,
                                               @RequestParam(required = false) String to,
                                               @RequestParam(required = false) AuditStatus status,
                                               @Parameter(description = "Chỉ SUPER_ADMIN")
                                               @RequestParam(required = false) Long workspaceId) {
        AuditFilter f = filter(actor, actionType, entityType, from, to, status, workspaceId);
        return ApiResponse.page(auditService.search(f, PageParams.of(page, size)), AuditLogDto::from);
    }

    @GetMapping("/export")
    @PreAuthorize("hasRole('SUPER_ADMIN') or @perm.has('AUDIT_VIEW')")
    @Operation(summary = "Xuất Excel (.xlsx, không bọc envelope) — cùng bộ lọc, tối đa 10.000 dòng",
            description = "Vượt 10.000 dòng → 400 EXPORT_TOO_LARGE (JSON envelope).")
    @Auditable(actionType = "EXPORT", entityType = "AUDIT_LOG",
            workspaceId = "#currentUser != null && #currentUser.isSuperAdmin() ? null : #workspaceHeader",
            summary = "'Xuất Excel nhật ký hệ thống'")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String actor,
                                         @RequestParam(required = false) String actionType,
                                         @RequestParam(required = false) String entityType,
                                         @RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to,
                                         @RequestParam(required = false) AuditStatus status,
                                         @RequestParam(required = false) Long workspaceId) {
        AuditFilter f = filter(actor, actionType, entityType, from, to, status, workspaceId);
        byte[] body = excelService.export(f);
        String filename = "audit_log_" + LocalDateTime.now(Times.ZONE).format(FILE_TS) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(body);
    }

    private AuditFilter filter(String actor, String actionType, String entityType, String from, String to,
                               AuditStatus status, Long workspaceIdParam) {
        AuthUser user = CurrentUser.require();
        Long ws = user.isSuperAdmin() ? workspaceIdParam : Long.valueOf(workspaceContext.requireWorkspaceId());
        Instant f = DateParams.from("from", from);
        Instant t = DateParams.to("to", to);
        checkRange(f, t);
        return new AuditFilter(actor, actionType, entityType, ws, f, t, status);
    }

    /** SRS UniCampaign BR-17.6: khoảng tra cứu / xuất tối đa 90 ngày (Đến ngày − Từ ngày ≤ 90), Từ ngày ≤ Đến ngày. */
    static final int MAX_RANGE_DAYS = 90;

    static void checkRange(Instant from, Instant to) {
        if (from == null || to == null) {
            return; // để trống một hoặc cả hai mốc: không giới hạn (danh sách mặc định không lọc thời gian)
        }
        if (!from.isBefore(to)) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.dateRange",
                    "Ngày bắt đầu phải trước hoặc bằng ngày kết thúc");
        }
        // `to` dạng ngày là 00:00 ngày kế tiếp (loại trừ) ⇒ Đến − Từ ≤ 90 ngày ⇔ khoảng thực ≤ 91 ngày
        if (Duration.between(from, to).compareTo(Duration.ofDays(MAX_RANGE_DAYS + 1L)) > 0) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.dateRangeTooLong",
                    "Khoảng thời gian tối đa " + MAX_RANGE_DAYS + " ngày", MAX_RANGE_DAYS);
        }
    }
}
