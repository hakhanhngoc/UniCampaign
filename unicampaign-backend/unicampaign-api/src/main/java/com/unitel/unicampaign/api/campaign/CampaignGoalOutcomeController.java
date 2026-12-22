package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentDto;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService.Export;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService.Summary;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService.Unmeasurable;
import com.unitel.unicampaign.domain.segment.Segment;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Khách chưa đạt mục tiêu của chiến dịch (mục tiêu tự động OCS): tóm tắt số lượng, tạo tệp khách hàng "Từ kết quả
 * chiến dịch", xuất Excel. Cách tính: {@link CampaignGoalOutcomeService}.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaigns/{id}/not-converted")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign", description = "Chiến dịch")
public class CampaignGoalOutcomeController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final CampaignGoalOutcomeService service;
    private final WorkspaceContext workspace;

    /**
     * @param measurable   false khi mục tiêu không phải tự động (OCS) hoặc chưa có điều kiện ({@code reason})
     * @param snapshotDay  ngày ảnh chụp thuê bao dùng để đo (yyyy-MM-dd; null = chưa có)
     * @param sent         số khách đã được gửi thành công
     * @param notConverted số khách chưa đạt mục tiêu
     */
    public record NotConvertedSummaryDto(boolean measurable, Unmeasurable reason, LocalDate snapshotDay, long sent,
                                         long notConverted) {
    }

    /** {@code description} trống = mô tả mặc định (mã chiến dịch + ngày dữ liệu). */
    public record NotConvertedSegmentRequest(@NotBlank @Size(max = 120) String name, @Size(max = 500) String description) {
    }

    @GetMapping
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(operationId = "notConvertedSummary", summary = "Số khách chưa đạt mục tiêu",
            description = "Tập nền = khách có ít nhất một tin SENT; Đạt = thoả goal.conditions (thuộc tính hồ sơ theo ảnh "
                    + "chụp thuê bao mới nhất, thuộc tính sự kiện từ lúc khách nhận tin); Chưa đạt = phần còn lại. "
                    + "measurable = false khi mục tiêu không phải AUTO_OCS hoặc chưa có điều kiện.")
    public ApiResponse<NotConvertedSummaryDto> summary(@PathVariable Long id) {
        Summary s = service.summary(workspace.requireWorkspaceId(), id);
        return ApiResponse.ok(new NotConvertedSummaryDto(s.reason() == null, s.reason(), s.snapshotDay(), s.sent(),
                s.notConverted()));
    }

    @PostMapping("/segment")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(operationId = "notConvertedSegment", summary = "Tạo tệp khách hàng từ khách chưa đạt mục tiêu",
            description = "Tệp loại CAMPAIGN_OUTCOME, READY ngay, danh sách chốt lúc tạo. Trùng tên → 409 "
                    + "SEGMENT_NAME_DUPLICATE; không đo được / không có khách nào → 400 INVALID_PARAM.")
    @Auditable(actionType = "CREATE", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Tạo tệp KH \"' + #result.name + '\" từ khách chưa đạt mục tiêu của chiến dịch #' + #id")
    public ApiResponse<SegmentDto> createSegment(@PathVariable Long id, @Valid @RequestBody NotConvertedSegmentRequest req) {
        Segment s = service.createSegment(workspace.requireWorkspaceId(), id, req.name(), req.description(),
                CurrentUser.require().username());
        return ApiResponse.ok(SegmentDto.from(s, 0, 0));
    }

    @GetMapping("/export")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(operationId = "notConvertedExport", summary = "Xuất Excel khách chưa đạt mục tiêu (.xlsx, không bọc envelope; số thuê bao đầy đủ)",
            description = "Tối đa " + CampaignGoalOutcomeService.EXPORT_MAX + " dòng (vượt → 400 EXPORT_TOO_LARGE); "
                    + "không đo được / không có khách nào → 400 INVALID_PARAM (JSON envelope).")
    @Auditable(actionType = "EXPORT", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Xuất Excel khách chưa đạt mục tiêu của chiến dịch #' + #id")
    public ResponseEntity<byte[]> export(@PathVariable Long id) {
        Export e = service.export(workspace.requireWorkspaceId(), id);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + e.fileName() + "\"")
                .body(e.content());
    }
}
