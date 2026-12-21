package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignDetailDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignRefDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignReportDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignRequest;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignSummaryDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ConditionPreviewRequest;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CostEstimateDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CostEstimateRequest;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.TestSendRequest;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.PermissionGuard;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.api.segment.dto.SegmentDtos.SqlPreviewResponse;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.campaign.CampaignService.TestSendResult;
import com.unitel.unicampaign.domain.campaign.CampaignTestSendService;
import com.unitel.unicampaign.domain.campaign.DashboardService;
import com.unitel.unicampaign.domain.campaign.DashboardService.Range;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Chiến dịch của workspace (header X-Workspace-Id). Quyền: xem CAMPAIGN_VIEW, tạo/nhân bản/bắn thử CAMPAIGN_CREATE,
 * sửa/tạm dừng/tiếp tục CAMPAIGN_UPDATE, huỷ CAMPAIGN_CANCEL (V14), gửi duyệt CAMPAIGN_SUBMIT (kể cả ?submit=true khi
 * lưu), xoá CAMPAIGN_DELETE, báo cáo REPORT_VIEW. Thành viên (MEMBER) chỉ sửa / tạm dừng / tiếp tục / huỷ chiến dịch
 * do mình tạo, ngược lại 403 FORBIDDEN (SRS BR-08.9, BR-20.4 — {@code @perm.ownCampaignsOnly()}).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaigns")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign", description = "Chiến dịch")
public class CampaignController {

    private final CampaignService service;
    private final CampaignTestSendService testSender;
    private final DashboardService dashboard;
    private final CampaignSendStore sends;
    private final WorkspaceContext workspace;
    private final PermissionGuard perm;

    @GetMapping
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Danh sách chiến dịch (mới nhất trước)", description = "query tìm theo tên hoặc mã.")
    public ApiResponse<List<CampaignSummaryDto>> list(@RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size,
                                                      @RequestParam(required = false) String query,
                                                      @RequestParam(required = false) CampaignStatus status,
                                                      @RequestParam(required = false) CampaignMode mode,
                                                      @RequestParam(required = false) Long groupId) {
        return ApiResponse.page(service.search(ws(), query, status, mode, groupId, PageParams.of(page, size)),
                CampaignSummaryDto::from);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Chi tiết chiến dịch")
    public ApiResponse<CampaignDetailDto> get(@PathVariable Long id) {
        return ApiResponse.ok(detail(service.get(ws(), id)));
    }

    @GetMapping("/{id}/report")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(summary = "Báo cáo chiến dịch",
            description = "from..to như dashboard (giờ Lào, tính cả hai đầu, mặc định 7 ngày gần nhất, tối đa 365 ngày); "
                    + "timeseries mỗi ngày một điểm (số tin SMS gửi thành công). Đã gửi / lỗi / tỉ lệ gửi của nhóm lấy từ bộ "
                    + "máy gửi SMS; báo nhận, mở, click, chuyển đổi, chi phí thực tế chưa có nguồn = 0.")
    public ApiResponse<CampaignReportDto> report(
            @PathVariable Long id,
            @Parameter(description = "Từ ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @Parameter(description = "Đến ngày yyyy-MM-dd") @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        Range range = Range.of(from, to, 7, DashboardService.REPORT_MAX_DAYS);
        Campaign c = service.get(ws(), id);
        return ApiResponse.ok(CampaignReportDto.of(c, dashboard.campaignTrend(c.getId(), range), sends.counts(c.getId()),
                sends.reachedByGroup(c.getId())));
    }

    @PostMapping
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE') and (!#submit or @perm.has('CAMPAIGN_SUBMIT'))")
    @Operation(summary = "Tạo chiến dịch (Nháp, hoặc gửi duyệt luôn với ?submit=true)",
            description = "Tên trùng trong workspace → 409 CAMPAIGN_NAME_DUPLICATE. TEST cần testLimit "
                    + "1..testModeMaxCustomers (cấu hình hệ thống, mặc định 1000), EVENT cần eventTemplate → thiếu: 400. Gửi duyệt cần tệp READY, ít nhất 1 nhóm có hành động, tổng phân bổ "
                    + "100%, hành động SMS có đầu số đang bật → nếu thiếu: 400 kèm errors.")
    @Auditable(actionType = "CREATE", actionTypeExpr = "#submit ? 'SUBMIT' : 'CREATE'", entityType = "CAMPAIGN",
            workspaceId = "#workspaceHeader", summary = "(#submit ? 'Tạo và gửi duyệt ' : 'Tạo nháp ') + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> create(@Valid @RequestBody CampaignRequest req,
                                                 @RequestParam(defaultValue = "false") boolean submit) {
        return ApiResponse.ok(detail(service.create(ws(), req.toCommand(), submit, actor())));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE') and (!#submit or @perm.has('CAMPAIGN_SUBMIT'))")
    @Operation(summary = "Sửa chiến dịch Nháp / Bị từ chối (tuỳ chọn gửi duyệt luôn)",
            description = "Trạng thái khác → 409 CAMPAIGN_LOCKED. Đổi sang tên đã có → 409 CAMPAIGN_NAME_DUPLICATE.")
    @Auditable(actionType = "UPDATE", actionTypeExpr = "#submit ? 'SUBMIT' : 'UPDATE'", entityType = "CAMPAIGN",
            entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "(#submit ? 'Sửa và gửi duyệt ' : 'Cập nhật ') + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> update(@PathVariable Long id, @Valid @RequestBody CampaignRequest req,
                                                 @RequestParam(defaultValue = "false") boolean submit) {
        return ApiResponse.ok(detail(service.update(ws(), id, req.toCommand(), submit, actor(), perm.ownCampaignsOnly())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_DELETE')")
    @Operation(summary = "Xoá chiến dịch Nháp / Bị từ chối / Đã huỷ", description = "Trạng thái khác → 409 CAMPAIGN_LOCKED.")
    @Auditable(actionType = "DELETE", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Xoá chiến dịch id=' + #id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(ws(), id, actor());
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("@perm.has('CAMPAIGN_SUBMIT')")
    @Operation(summary = "Gửi duyệt (Nháp / Bị từ chối → Chờ duyệt)")
    @Auditable(actionType = "SUBMIT", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Gửi duyệt ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> submit(@PathVariable Long id) {
        return ApiResponse.ok(detail(service.submit(ws(), id, actor())));
    }

    @PostMapping("/{id}/pause")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Tạm dừng (Đang chạy → Tạm dừng)")
    @Auditable(actionType = "PAUSE", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Tạm dừng ' + #result.code")
    public ApiResponse<CampaignDetailDto> pause(@PathVariable Long id) {
        return ApiResponse.ok(detail(service.pause(ws(), id, actor(), perm.ownCampaignsOnly())));
    }

    @PostMapping("/{id}/resume")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Tiếp tục (Tạm dừng → Đang chạy)")
    @Auditable(actionType = "RESUME", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Tiếp tục ' + #result.code")
    public ApiResponse<CampaignDetailDto> resume(@PathVariable Long id) {
        return ApiResponse.ok(detail(service.resume(ws(), id, actor(), perm.ownCampaignsOnly())));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("@perm.has('CAMPAIGN_CANCEL')")
    @Operation(summary = "Huỷ (Chờ duyệt / Lên lịch / Đang chạy / Tạm dừng → Đã huỷ)")
    @Auditable(actionType = "CANCEL", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Huỷ ' + #result.code")
    public ApiResponse<CampaignDetailDto> cancel(@PathVariable Long id) {
        return ApiResponse.ok(detail(service.cancel(ws(), id, actor(), perm.ownCampaignsOnly())));
    }

    @PostMapping("/{id}/duplicate")
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE')")
    @Operation(summary = "Nhân bản thành chiến dịch Nháp mới",
            description = "Tên mới \"X (bản sao)\", đã có thì \"X (bản sao 2)\", \"X (bản sao 3)\"…")
    @Auditable(actionType = "CREATE", entityType = "CAMPAIGN", workspaceId = "#workspaceHeader",
            summary = "'Nhân bản chiến dịch id=' + #id + ' → ' + #result?.code")
    public ApiResponse<CampaignDetailDto> duplicate(@PathVariable Long id) {
        return ApiResponse.ok(detail(service.duplicate(ws(), id, actor())));
    }

    @PostMapping("/test-send")
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE')")
    @Operation(summary = "Bắn tin thử tới tối đa 20 ISDN",
            description = "Mọi số phải nằm trong whitelist bắn thử đang bật (/settings/test-whitelist), không thì 400 "
                    + "TEST_ISDN_NOT_ALLOWED cho cả yêu cầu. Nội dung: actionGroups đang soạn, vắng thì chiến dịch đã lưu "
                    + "(campaignId). SMS gửi thật qua gateway SOAP sendMT của đầu số đã chọn (SENT / FAILED kèm lý do cho "
                    + "từng số × tin); Email / WhatsApp / USSD trả FAILED (chưa có gateway); quà viễn thông không được cộng.")
    @Auditable(actionType = "TEST_SEND", entityType = "CAMPAIGN", entityId = "#req.campaignId()",
            workspaceId = "#workspaceHeader", summary = "'Bắn tin thử chiến dịch tới ' + #req.isdns().size() + ' số'")
    public ApiResponse<List<TestSendResult>> testSend(@Valid @RequestBody TestSendRequest req) {
        return ApiResponse.ok(testSender.send(ws(), req.campaignId(), req.isdns(), req.actionGroups(), actor()));
    }

    @GetMapping("/exclusion-candidates")
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE') or @perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Chiến dịch Đang chạy để chọn làm Chiến dịch loại trừ",
            description = "SRS UC-06 trường 8, BR-06.11: chiến dịch Đang chạy của mọi workspace, tìm theo tên / mã (query), "
                    + "bỏ chiến dịch excludeId (đang sửa), mới bắt đầu trước, tối đa 20. Chỉ trả thông tin nhận diện.")
    public ApiResponse<List<CampaignRefDto>> exclusionCandidates(@RequestParam(required = false) String query,
                                                                 @RequestParam(required = false) Long excludeId) {
        ws();
        return ApiResponse.ok(service.exclusionCandidates(query, excludeId, 20).stream().map(CampaignRefDto::from).toList());
    }

    @PostMapping("/cost-estimate")
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE') or @perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Xem trước chi phí dự kiến cho wizard (không lưu)",
            description = "Cùng công thức với lúc lưu (SRS BR-06.6): Σ nhóm không đối chứng [(KH × % / 100) × Σ(đơn giá × "
                    + "số tin SMS ghép × số kỳ lặp) + phí theo thời hạn], theo bảng giá đang áp dụng. Thân = CampaignInput "
                    + "(chỉ đọc segmentId, mode, testLimit, type, actionGroups, schedule). Tệp không thuộc workspace → 404.")
    public ApiResponse<CostEstimateDto> costEstimate(@Valid @RequestBody CostEstimateRequest req) {
        return ApiResponse.ok(CostEstimateDto.from(service.estimate(ws(), req.toQuery())));
    }

    @PostMapping("/conditions/sql-preview")
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE') or @perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Xem SQL của điều kiện hành trình (điều kiện gửi / điều kiện đạt mục tiêu)",
            description = "Câu SELECT trên lads_subscriber_snapshot với giá trị điền sẵn; thuộc tính sự kiện thành EXISTS "
                    + "trên bảng staging, mốc bắt đầu hành trình hiện là :journey_start. Không truy vấn DB. Điều kiện sai → "
                    + "400 kèm từng trường.")
    public ApiResponse<SqlPreviewResponse> conditionSqlPreview(@Valid @RequestBody ConditionPreviewRequest req) {
        ws();
        return ApiResponse.ok(new SqlPreviewResponse(SegmentSqlBuilder.previewJourney(req.conditions())));
    }

    private CampaignDetailDto detail(Campaign c) {
        return CampaignDetailDto.from(c, service.excludedCampaigns(c), service.goalCategoryOf(c).orElse(null));
    }

    private long ws() {
        return workspace.requireWorkspaceId();
    }

    private static String actor() {
        return CurrentUser.require().username();
    }
}
