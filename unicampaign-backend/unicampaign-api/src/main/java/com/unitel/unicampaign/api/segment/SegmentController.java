package com.unitel.unicampaign.api.segment;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.BulkDeleteRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.CreateSegmentRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.EstimateRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.EstimateResponse;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentAttributeDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentMemberDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SqlPreviewResponse;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.EventAttribute;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentAttribute;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.segment.SegmentImportTemplate;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.domain.segment.SegmentService.BulkDeleteResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Tệp khách hàng của workspace (header X-Workspace-Id). Đọc: CAMPAIGN_VIEW; tạo/import/xoá/ước tính: SEGMENT_MANAGE. */
@RestController
@RequestMapping(ApiPaths.V1)
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "segment", description = "Tệp khách hàng")
public class SegmentController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final SegmentService service;
    private final WorkspaceContext workspace;

    @GetMapping("/segment-attributes")
    @Operation(summary = "Danh sách thuộc tính lọc tệp QUERY",
            description = "scope=JOURNEY: thêm thuộc tính sự kiện (group / dataType EVENT, vd vas_registered) — chỉ dùng "
                    + "cho điều kiện hành trình chiến dịch (điều kiện gửi từng bước, điều kiện đạt mục tiêu).")
    public ApiResponse<List<SegmentAttributeDto>> attributes(@RequestParam(required = false) String scope) {
        Stream<SegmentAttributeDto> attrs = Arrays.stream(SegmentAttribute.values()).map(SegmentAttributeDto::from);
        if ("JOURNEY".equalsIgnoreCase(scope)) {
            attrs = Stream.concat(attrs, Arrays.stream(EventAttribute.values()).map(SegmentAttributeDto::from));
        }
        return ApiResponse.ok(attrs.toList());
    }

    @GetMapping("/segments")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Danh sách tệp (mới nhất trước)")
    public ApiResponse<List<SegmentDto>> list(@RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size,
                                              @RequestParam(required = false) String query,
                                              @RequestParam(required = false) SegmentType type,
                                              @RequestParam(required = false) SegmentStatus status) {
        Page<Segment> p = service.search(workspace.requireWorkspaceId(), query, type, status, PageParams.of(page, size));
        Map<Long, Long> refs = service.campaignRefs(p.getContent().stream().map(Segment::getId).toList());
        return ApiResponse.page(p, s -> SegmentDto.from(s, refs.getOrDefault(s.getId(), 0L)));
    }

    @GetMapping("/segments/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Chi tiết tệp")
    public ApiResponse<SegmentDto> get(@PathVariable Long id) {
        return ApiResponse.ok(dto(service.get(workspace.requireWorkspaceId(), id)));
    }

    @GetMapping("/segments/{id}/members")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Thành viên tệp (số điện thoại đã che)", description = "Tệp chưa READY → 409 SEGMENT_NOT_READY.")
    public ApiResponse<List<SegmentMemberDto>> members(@PathVariable Long id,
                                                       @RequestParam(required = false) Integer page,
                                                       @RequestParam(required = false) Integer size) {
        return ApiResponse.page(service.members(workspace.requireWorkspaceId(), id, PageParams.of(page, size)),
                SegmentMemberDto::from);
    }

    @PostMapping("/segments")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Tạo tệp QUERY (theo điều kiện)",
            description = "Trả về BUILDING; danh sách thuê bao được dựng nền rồi chuyển READY/FAILED. "
                    + "Tệp FILE dùng POST /segments/import.")
    @Auditable(actionType = "CREATE", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Tạo tệp KH \"' + #result.name + '\"'")
    public ApiResponse<SegmentDto> create(@Valid @RequestBody CreateSegmentRequest req) {
        if (req.type() != SegmentType.QUERY) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.segmentType",
                    "Tệp " + req.type() + " không tạo được qua API này (tệp FILE dùng POST /segments/import)", req.type().name());
        }
        return ApiResponse.ok(dto(service.createQuery(workspace.requireWorkspaceId(), req.name(), req.description(),
                req.conditions(), CurrentUser.require().username())));
    }

    @PostMapping(value = "/segments/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Tạo tệp FILE từ file tải lên (.xlsx / .xls / .csv, tối đa 10MB)",
            description = "Lấy cột có tiêu đề ISDN/phone/sdt…, không có thì cột đầu. Số chuẩn hoá về 856…, trùng bỏ qua. "
                    + "Không có số hợp lệ nào → 400 SEGMENT_FILE_INVALID.")
    @Auditable(actionType = "IMPORT", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Import tệp KH \"' + #result.name + '\" (' + #result.totalUsers + ' thuê bao)'")
    public ApiResponse<SegmentDto> importFile(@RequestParam String name,
                                              @RequestParam(required = false) String description,
                                              @RequestPart("file") MultipartFile file) throws IOException {
        if (name == null || name.isBlank() || name.length() > 255) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.segmentName",
                    "Tên tệp bắt buộc, tối đa 255 ký tự");
        }
        if (file.isEmpty()) {
            throw new UniCampaignException(ErrorCode.SEGMENT_FILE_INVALID, "File rỗng");
        }
        try (InputStream in = file.getInputStream()) {
            return ApiResponse.ok(dto(service.importFile(workspace.requireWorkspaceId(), name, description,
                    file.getOriginalFilename(), in, CurrentUser.require().username())));
        }
    }

    @GetMapping("/segments/import-template")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Tải file mẫu import tệp khách hàng (.xlsx, không bọc envelope)",
            description = "Sheet đầu, dòng 1 tiêu đề ISDN, 2 số mẫu hợp lệ — import nguyên file → 2 thuê bao.")
    public ResponseEntity<byte[]> importTemplate() {
        workspace.requireWorkspaceId();
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + SegmentImportTemplate.FILE_NAME)
                .body(SegmentImportTemplate.xlsx());
    }

    @PostMapping("/segments/estimate")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Ước tính số thuê bao thoả điều kiện")
    public ApiResponse<EstimateResponse> estimate(@Valid @RequestBody EstimateRequest req) {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(new EstimateResponse(service.estimate(req.conditions())));
    }

    @PostMapping("/segments/sql-preview")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Xem câu SQL của điều kiện lọc",
            description = "Cùng body với /segments/estimate. Trả câu SELECT trên LADS_SUBSCRIBER_PROFILE với giá trị điền "
                    + "sẵn để đọc — khi chạy thật BE luôn bind tham số. Không truy vấn DB. Điều kiện sai → 400 kèm từng trường.")
    public ApiResponse<SqlPreviewResponse> sqlPreview(@Valid @RequestBody EstimateRequest req) {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(new SqlPreviewResponse(service.previewSql(req.conditions())));
    }

    @PostMapping("/segments/bulk-delete")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Xoá nhiều tệp", description = "Tệp không tồn tại hoặc đang được chiến dịch dùng → nằm trong failed.")
    @Auditable(actionType = "DELETE", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Xoá ' + #result.deleted + ' tệp KH'")
    public ApiResponse<BulkDeleteResult> bulkDelete(@Valid @RequestBody BulkDeleteRequest req) {
        return ApiResponse.ok(service.bulkDelete(workspace.requireWorkspaceId(), req.ids(), CurrentUser.require().username()));
    }

    private SegmentDto dto(Segment s) {
        return SegmentDto.from(s, service.campaignRefs(List.of(s.getId())).getOrDefault(s.getId(), 0L));
    }
}
