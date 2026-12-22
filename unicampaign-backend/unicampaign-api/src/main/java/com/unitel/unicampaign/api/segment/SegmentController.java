package com.unitel.unicampaign.api.segment;

import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.AudienceAvailabilityDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.AudienceColumnDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.AudienceSegmentRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.AudienceVerifyDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.BulkDeleteRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.CreateSegmentRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.EstimateRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.EstimateResponse;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.RebuildSegmentRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentAttributeDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SegmentMemberDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SqlPreviewResponse;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SubscriberSnapshotDto;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SubtractEstimateRequest;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SubtractSegmentRequest;
import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.AudienceRequests;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService;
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

/**
 * Tệp khách hàng của workspace (header X-Workspace-Id). Đọc: SEGMENT_VIEW (danh sách thêm CAMPAIGN_CREATE / UPDATE cho
 * wizard); tạo / import / xoá / ước tính / lưu trữ / khôi phục / tạo lại: SEGMENT_MANAGE.
 */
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
    private final SubscriberSnapshotService snapshots;
    private final Bccs3SourceService bccs3;

    @GetMapping("/segment-attributes")
    @Operation(summary = "Danh sách thuộc tính lọc tệp QUERY",
            description = "Cột của ảnh chụp thuê bao (lads_subscriber_snapshot). options: tối đa 200 giá trị phổ biến nhất "
                    + "của ngày dữ liệu mới nhất cho thuộc tính dạng danh sách (tỉnh, gói…); chưa có dữ liệu → không có options. "
                    + "scope=JOURNEY: thêm thuộc tính sự kiện (group / dataType EVENT, vd vas_registered) — chỉ dùng "
                    + "cho điều kiện hành trình chiến dịch (điều kiện gửi từng bước, điều kiện đạt mục tiêu).")
    public ApiResponse<List<SegmentAttributeDto>> attributes(@RequestParam(required = false) String scope) {
        Map<String, List<String>> options;
        try {
            options = snapshots.latestOptions();
        } catch (RuntimeException e) {
            options = Map.of();                         // CSDL chưa sẵn sàng: vẫn trả danh sách thuộc tính, nhập tự do
        }
        Map<String, List<String>> opts = options;
        Stream<SegmentAttributeDto> attrs = Arrays.stream(SegmentAttribute.values())
                .map(a -> SegmentAttributeDto.from(a, opts.get(a.field())));
        if ("JOURNEY".equalsIgnoreCase(scope)) {
            attrs = Stream.concat(attrs, Arrays.stream(EventAttribute.values()).map(SegmentAttributeDto::from));
        }
        return ApiResponse.ok(attrs.toList());
    }

    @GetMapping("/segments/subscriber-snapshot")
    @PreAuthorize("@perm.has('SEGMENT_VIEW') or @perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Nguồn dữ liệu của tệp Từ thuộc tính",
            description = "Ngày ảnh chụp thuê bao mới nhất mà ước tính / dựng tệp đọc, và số thuê bao của ngày đó. "
                    + "Chưa có dữ liệu → day, rowCount null (ước tính và dựng tệp ra 0).")
    public ApiResponse<SubscriberSnapshotDto> subscriberSnapshot() {
        return ApiResponse.ok(snapshots.latest()
                .map(d -> new SubscriberSnapshotDto(d.day(), d.rowCount()))
                .orElse(new SubscriberSnapshotDto(null, null)));
    }

    @GetMapping("/segments")
    // SEGMENT_VIEW (SRS BR-20.3). Wizard chiến dịch (UC-06 bước 2) cũng đọc danh sách này để chọn tệp Sẵn sàng, nên người
    // tạo / sửa chiến dịch đọc được kể cả khi ma trận bỏ SEGMENT_VIEW (SRS không nói — Q20.2, tạm làm).
    @PreAuthorize("@perm.has('SEGMENT_VIEW') or @perm.has('CAMPAIGN_CREATE') or @perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Danh sách tệp (mới nhất trước)")
    public ApiResponse<List<SegmentDto>> list(@RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size,
                                              @RequestParam(required = false) String query,
                                              @RequestParam(required = false) SegmentType type,
                                              @RequestParam(required = false) SegmentStatus status) {
        Page<Segment> p = service.search(workspace.requireWorkspaceId(), query, type, status, PageParams.of(page, size));
        List<Long> ids = p.getContent().stream().map(Segment::getId).toList();
        Map<Long, Long> refs = service.campaignRefs(ids);
        Map<Long, Long> active = service.activeCampaignRefs(ids);
        return ApiResponse.page(p, s -> SegmentDto.from(s, refs.getOrDefault(s.getId(), 0L),
                active.getOrDefault(s.getId(), 0L)));
    }

    @GetMapping("/segments/{id}")
    @PreAuthorize("@perm.has('SEGMENT_VIEW')")
    @Operation(summary = "Chi tiết tệp")
    public ApiResponse<SegmentDto> get(@PathVariable Long id) {
        return ApiResponse.ok(dto(service.get(workspace.requireWorkspaceId(), id)));
    }

    @GetMapping("/segments/{id}/members")
    @PreAuthorize("@perm.has('SEGMENT_VIEW')")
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
        // Kiểm tên trước khi đọc file: tên sai thì khỏi parse file lớn (SegmentService kiểm lại khi lưu)
        if (name == null || name.isBlank() || name.trim().length() > SegmentService.NAME_MAX) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.segmentName",
                    "Tên tệp bắt buộc, tối đa " + SegmentService.NAME_MAX + " ký tự");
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
    @Operation(summary = "Ước tính số thuê bao thoả điều kiện",
            description = "Đếm trên ngày dữ liệu thuê bao mới nhất (snapshotDay); chưa nạp ngày nào → 0, không có snapshotDay.")
    public ApiResponse<EstimateResponse> estimate(@Valid @RequestBody EstimateRequest req) {
        workspace.requireWorkspaceId();
        SegmentService.Estimate e = service.estimate(req.conditions());
        return ApiResponse.ok(new EstimateResponse(e.count(), e.snapshotDay()));
    }

    @PostMapping("/segments/subtract")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Tạo tệp bằng phép trừ tệp (A − B)",
            description = "SRS UC-11, BR-11.4: thuê bao của tệp gốc A không thuộc tệp loại trừ B nào. Trả về SUBTRACT BUILDING; "
                    + "danh sách dựng nền rồi READY / FAILED, độc lập với A và B. Thiếu A / B, B trùng A, quá "
                    + SegmentService.SUBTRACT_MAX_EXCLUDES + " tệp B → 400; tệp không thuộc workspace → 404; tệp chưa READY → 409 "
                    + "SEGMENT_NOT_READY.")
    @Auditable(actionType = "CREATE", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Tạo tệp KH \"' + #result.name + '\" (phép trừ tệp)'")
    public ApiResponse<SegmentDto> createSubtract(@Valid @RequestBody SubtractSegmentRequest req) {
        return ApiResponse.ok(dto(service.createSubtract(workspace.requireWorkspaceId(), req.name(), req.description(),
                req.baseSegmentId(), req.excludeSegmentIds(), CurrentUser.require().username())));
    }

    @PostMapping("/segments/subtract/estimate")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Ước tính số thuê bao còn lại của phép trừ tệp (A − B)", description = "Kiểm A / B như khi tạo.")
    public ApiResponse<EstimateResponse> estimateSubtract(@Valid @RequestBody SubtractEstimateRequest req) {
        return ApiResponse.ok(new EstimateResponse(service.estimateSubtract(workspace.requireWorkspaceId(),
                req.baseSegmentId(), req.excludeSegmentIds())));
    }

    @PostMapping("/segments/sql-preview")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Xem câu SQL của điều kiện lọc",
            description = "Cùng body với /segments/estimate. Trả câu SELECT trên lads_subscriber_snapshot (ngày dữ liệu mới nhất hiện là "
                    + ":snapshot_day) với giá trị điền sẵn để đọc — khi chạy thật BE luôn bind tham số. Không truy vấn DB. Điều kiện sai → 400 kèm từng trường.")
    public ApiResponse<SqlPreviewResponse> sqlPreview(@Valid @RequestBody EstimateRequest req) {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(new SqlPreviewResponse(service.previewSql(req.conditions())));
    }

    // ───── Nguồn BCCS3 Audience API (tệp AUDIENCE) ─────

    @GetMapping("/segments/audience/bccs3/availability")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Nguồn BCCS3 có dùng được để tạo tệp không",
            description = "configured: SUPER_ADMIN đã lưu cấu hình (Dữ liệu thuê bao → Kết nối BCCS3); enabled: đang bật.")
    public ApiResponse<AudienceAvailabilityDto> audienceAvailability() {
        workspace.requireWorkspaceId();
        Bccs3SourceService.Availability a = bccs3.availability();
        return ApiResponse.ok(new AudienceAvailabilityDto(a.configured(), a.enabled()));
    }

    @GetMapping("/segments/audience/bccs3/tables")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Danh sách bảng BCCS3 (GET /catalog/tables)",
            description = "Chưa cấu hình / đang tắt → 400 BCCS3_NOT_CONFIGURED; BCCS3 lỗi / từ chối API key → 503 BCCS3_UNAVAILABLE.")
    public ApiResponse<List<String>> audienceTables() {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(bccs3.tables());
    }

    @GetMapping("/segments/audience/bccs3/tables/{table}/columns")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Cột của một bảng BCCS3 (GET /catalog/tables/{table}/columns)",
            description = "dataType đã chuẩn hoá về BOOLEAN / INT / LONG / DOUBLE / DATE / STRING. Tên bảng sai định dạng → 400.")
    public ApiResponse<List<AudienceColumnDto>> audienceColumns(@PathVariable String table) {
        workspace.requireWorkspaceId();
        return ApiResponse.ok(bccs3.columns(table).stream().map(c -> new AudienceColumnDto(c.name(), c.dataType())).toList());
    }

    @PostMapping("/segments/audience/bccs3/verify")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Kiểm tra điều kiện với BCCS3 (POST /audiences/verify)",
            description = "Kiểm cục bộ trước (sai → 400 VALIDATION_ERROR kèm trường request.*), rồi hỏi BCCS3: valid = false kèm "
                    + "lý do khi BCCS3 từ chối. BCCS3 không trả số lượng thuê bao.")
    public ApiResponse<AudienceVerifyDto> audienceVerify(@Valid @RequestBody AudienceRequests.RawRequest req) {
        workspace.requireWorkspaceId();
        Audience.VerifyResult r = bccs3.verify(req);
        return ApiResponse.ok(new AudienceVerifyDto(r.valid(), r.message()));
    }

    @PostMapping("/segments/audience")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Tạo tệp từ BCCS3 Audience API",
            description = "Kiểm cục bộ + verify với BCCS3 (BCCS3 từ chối → 400 VALIDATION_ERROR trường request) rồi lưu tệp "
                    + "AUDIENCE BUILDING; danh sách stream từ BCCS3 nạp nền → READY / FAILED. Tên trùng → 409.")
    @Auditable(actionType = "CREATE", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Tạo tệp KH \"' + #result.name + '\" (BCCS3)'")
    public ApiResponse<SegmentDto> createAudience(@Valid @RequestBody AudienceSegmentRequest req) {
        long ws = workspace.requireWorkspaceId();
        // gọi BCCS3 ngoài transaction; SegmentService kiểm tên trùng lúc lưu
        Audience.Request request = bccs3.requireValid(req.request());
        return ApiResponse.ok(dto(service.createAudience(ws, req.name(), req.description(), request,
                CurrentUser.require().username())));
    }

    @PostMapping("/segments/bulk-delete")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Xoá nhiều tệp", description = "Tệp không tồn tại hoặc đang được chiến dịch dùng → nằm trong failed.")
    @Auditable(actionType = "DELETE", entityType = "SEGMENT", workspaceId = "#workspaceHeader",
            summary = "'Xoá ' + #result.deleted + ' tệp KH'")
    public ApiResponse<BulkDeleteResult> bulkDelete(@Valid @RequestBody BulkDeleteRequest req) {
        return ApiResponse.ok(service.bulkDelete(workspace.requireWorkspaceId(), req.ids(), CurrentUser.require().username()));
    }

    @PostMapping("/segments/{id}/archive")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Lưu trữ tệp (READY → ARCHIVED)",
            description = "SRS BR-10.3: còn chiến dịch chưa kết thúc (Nháp, Chờ duyệt, Bị từ chối, Đã lên lịch, Đang chạy, "
                    + "Tạm dừng) dùng tệp → 409 SEGMENT_IN_USE; tệp không READY → 409 INVALID_TRANSITION.")
    @Auditable(actionType = "ARCHIVE", entityType = "SEGMENT", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Lưu trữ tệp KH \"' + #result.name + '\"'")
    public ApiResponse<SegmentDto> archive(@PathVariable Long id) {
        return ApiResponse.ok(dto(service.archive(workspace.requireWorkspaceId(), id, CurrentUser.require().username())));
    }

    @PostMapping("/segments/{id}/unarchive")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Khôi phục tệp đã lưu trữ (ARCHIVED → READY)", description = "Tệp không ARCHIVED → 409 INVALID_TRANSITION.")
    @Auditable(actionType = "UNARCHIVE", entityType = "SEGMENT", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Khôi phục tệp KH \"' + #result.name + '\"'")
    public ApiResponse<SegmentDto> unarchive(@PathVariable Long id) {
        return ApiResponse.ok(dto(service.unarchive(workspace.requireWorkspaceId(), id, CurrentUser.require().username())));
    }

    @PostMapping("/segments/{id}/rebuild")
    @PreAuthorize("@perm.has('SEGMENT_MANAGE')")
    @Operation(summary = "Tạo lại tệp QUERY / SUBTRACT / AUDIENCE thất bại",
            description = "SRS BR-12.2: dựng lại tại chỗ (cùng tệp, không tạo bản ghi mới) → BUILDING rồi READY / FAILED. "
                    + "QUERY: body tuỳ chọn {conditions} thay điều kiện trước khi dựng; vắng mặt = điều kiện đã lưu. SUBTRACT: "
                    + "bỏ qua body, tệp A / B phải còn và READY (404 / 409 như khi tạo). AUDIENCE: bỏ qua body, nạp lại từ BCCS3 "
                    + "với request đã lưu. Tệp khác hoặc không FAILED → 409 "
                    + "INVALID_TRANSITION.")
    @Auditable(actionType = "UPDATE", entityType = "SEGMENT", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Tạo lại tệp KH \"' + #result.name + '\"'")
    public ApiResponse<SegmentDto> rebuild(@PathVariable Long id,
                                           @Valid @RequestBody(required = false) RebuildSegmentRequest req) {
        return ApiResponse.ok(dto(service.rebuild(workspace.requireWorkspaceId(), id, req == null ? null : req.conditions(),
                CurrentUser.require().username())));
    }

    private SegmentDto dto(Segment s) {
        List<Long> ids = List.of(s.getId());
        return SegmentDto.from(s, service.campaignRefs(ids).getOrDefault(s.getId(), 0L),
                service.activeCampaignRefs(ids).getOrDefault(s.getId(), 0L));
    }
}
