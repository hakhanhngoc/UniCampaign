package com.unitel.unicampaign.api.audit;

import com.unitel.unicampaign.api.audit.dto.ExternalCallDto;
import com.unitel.unicampaign.api.audit.dto.ExternalCallSummaryDto;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.DateParams;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.domain.audit.external.AuditSettings;
import com.unitel.unicampaign.domain.audit.external.ExternalCallFilter;
import com.unitel.unicampaign.domain.audit.external.ExternalCallService;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * Nhật ký gọi hệ thống ngoài (V30) — mọi lần gọi, của cả thao tác tay lẫn bộ máy chạy nền (gửi tin chiến dịch, đồng
 * bộ…). Chỉ SUPER_ADMIN, chỉ chế độ DEV (PROD → 403). Tự xoá sau UNICAMPAIGN_EXTERNAL_LOG_RETENTION_DAYS ngày.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/audit-logs/external-calls")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "audit-log", description = "Nhật ký hệ thống")
public class ExternalCallController {

    private final ExternalCallService service;
    private final AuditSettings settings;

    @GetMapping
    @Operation(summary = "Tra cứu lần gọi hệ thống ngoài (chỉ chế độ DEV)",
            description = "from/to: yyyy-MM-dd (giờ Lào) hoặc ISO-8601, tối đa 90 ngày. failed=true: lỗi mạng hoặc "
                    + "HTTP ≥ 400. q: tìm 'chứa' (phân biệt hoa thường) trong URL, request, response. Danh sách không "
                    + "kèm header / thân — xem /{id}.")
    public ApiResponse<List<ExternalCallSummaryDto>> list(@RequestParam(required = false) Integer page,
                                                          @RequestParam(required = false) Integer size,
                                                          @RequestParam(required = false) ExternalSystem system,
                                                          @RequestParam(required = false) ExternalCallSource source,
                                                          @RequestParam(required = false) Boolean failed,
                                                          @RequestParam(required = false) String q,
                                                          @RequestParam(required = false) String from,
                                                          @RequestParam(required = false) String to) {
        AuditLogController.requireDev(settings);
        Instant f = DateParams.from("from", from);
        Instant t = DateParams.to("to", to);
        AuditLogController.checkRange(f, t);
        return ApiResponse.page(service.search(new ExternalCallFilter(system, source, failed, q, f, t),
                PageParams.of(page, size)), ExternalCallSummaryDto::from);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Một lần gọi hệ thống ngoài: request / response nguyên văn (chỉ chế độ DEV)")
    public ApiResponse<ExternalCallDto> get(@PathVariable Long id) {
        AuditLogController.requireDev(settings);
        return ApiResponse.ok(ExternalCallDto.from(service.get(id)));
    }
}
