package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignDetailDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignSummaryDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ChainDecisionRequest;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ChainPackageDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ChainPackageMemberDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ReasonRequest;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignChainService;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.campaign.CampaignService.ChainPackage;
import com.unitel.unicampaign.domain.common.Times;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phê duyệt chiến dịch (CAMPAIGN_APPROVE). Duyệt: chạy ngay nếu lịch NOW / đã tới giờ, ngược lại Lên lịch.
 * Người tạo chiến dịch không tự duyệt / từ chối (403 SELF_APPROVAL_FORBIDDEN), SUPER_ADMIN được miễn (QA DEV-010).
 * <p>
 * Chiến dịch thuộc chuỗi kế thừa được duyệt / từ chối theo gói ({@code /chains/{rootId}}); duyệt / từ chối lẻ → 409
 * CHAIN_LOCKED (MSG-33).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaign-approvals")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign-approval", description = "Phê duyệt chiến dịch")
public class CampaignApprovalController {

    private final CampaignService service;
    private final WorkspaceContext workspace;
    private final CampaignViews views;

    @GetMapping
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Chiến dịch đang chờ duyệt", description = "Chiến dịch thuộc chuỗi có chain.approvalPackageId.")
    public ApiResponse<List<CampaignSummaryDto>> list(@RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size,
                                                      @RequestParam(required = false) String query,
                                                      @RequestParam(required = false) CampaignMode mode) {
        return views.page(service.pendingApprovals(workspace.requireWorkspaceId(), query, mode,
                CampaignViews.sorted(PageParams.of(page, size), null, null)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Duyệt", description = "Người tạo tự duyệt → 403 SELF_APPROVAL_FORBIDDEN (trừ SUPER_ADMIN); "
            + "không ở Chờ duyệt → 409 INVALID_TRANSITION; thuộc gói duyệt chuỗi → 409 CHAIN_LOCKED.")
    @Auditable(actionType = "APPROVE", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Duyệt chiến dịch ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> approve(@PathVariable Long id,
                                                  @RequestBody(required = false) ReasonRequest ignored) {
        AuthUser me = CurrentUser.require();
        return ApiResponse.ok(views.detail(service.approve(workspace.requireWorkspaceId(), id, me.username(),
                me.isSuperAdmin())));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Từ chối (bắt buộc lý do)", description = "Thiếu lý do → 400; người tạo tự từ chối → 403 "
            + "SELF_APPROVAL_FORBIDDEN (trừ SUPER_ADMIN); không ở Chờ duyệt → 409 INVALID_TRANSITION; thuộc gói duyệt "
            + "chuỗi → 409 CHAIN_LOCKED.")
    @Auditable(actionType = "REJECT", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Từ chối chiến dịch ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> reject(@PathVariable Long id, @Valid @RequestBody(required = false) ReasonRequest req) {
        AuthUser me = CurrentUser.require();
        return ApiResponse.ok(views.detail(service.reject(workspace.requireWorkspaceId(), id,
                req == null ? null : req.reason(), me.username(), me.isSuperAdmin())));
    }

    @GetMapping("/chains/{rootId}")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Gói duyệt chuỗi",
            description = "Mọi chiến dịch của chuỗi theo thứ tự cây, độ sâu, lần chạy dự kiến đầu tiên; warnings = tên chiến "
                    + "dịch không còn lần chạy khả thi trước ngày kết thúc của gốc. rootId không phải gốc → 409 CHAIN_LOCKED.")
    public ApiResponse<ChainPackageDto> chainPackage(@PathVariable Long rootId) {
        ChainPackage p = service.chainPackage(workspace.requireWorkspaceId(), rootId);
        Map<Long, Campaign> byId = p.members().stream().collect(Collectors.toMap(Campaign::getId, Function.identity()));
        List<Long> infeasible = p.infeasible().stream().map(Campaign::getId).toList();
        List<ChainPackageMemberDto> members = p.members().stream()
                .map(m -> new ChainPackageMemberDto(views.detail(m), CampaignChainService.depthOf(m, byId),
                        Times.toOffset(p.firstRuns().get(m.getId())), !infeasible.contains(m.getId())))
                .toList();
        return ApiResponse.ok(new ChainPackageDto(p.root().getApprovalPackageId(), p.root().getId(), members,
                p.infeasible().stream().map(Campaign::getName).toList()));
    }

    @PostMapping("/chains/{rootId}/approve")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Duyệt cả gói chuỗi",
            description = "packageId khác gói hiện hành → 409 CHAIN_CHANGED; người tạo của bất kỳ chiến dịch nào trong gói "
                    + "→ 403 SELF_APPROVAL_FORBIDDEN (trừ SUPER_ADMIN); quá ngày kết thúc của gốc → cả chuỗi Đã huỷ, 409.")
    @Auditable(actionType = "APPROVE_CHAIN", entityType = "CAMPAIGN", entityId = "#rootId",
            workspaceId = "#workspaceHeader",
            summary = "'Duyệt gói chuỗi ' + #result.code + ' \"' + #result.name + '\" (' + #result.chain?.chainSize + ' chiến dịch)'")
    public ApiResponse<CampaignDetailDto> approveChain(@PathVariable Long rootId,
                                                       @Valid @RequestBody(required = false) ChainDecisionRequest req) {
        AuthUser me = CurrentUser.require();
        return ApiResponse.ok(views.detail(service.approveChain(workspace.requireWorkspaceId(), rootId,
                req == null ? null : req.packageId(), me.username(), me.isSuperAdmin())));
    }

    @PostMapping("/chains/{rootId}/reject")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Từ chối cả gói chuỗi (bắt buộc lý do)",
            description = "Mọi chiến dịch của chuỗi về Bị từ chối kèm lý do. Lỗi như duyệt gói.")
    @Auditable(actionType = "REJECT_CHAIN", entityType = "CAMPAIGN", entityId = "#rootId",
            workspaceId = "#workspaceHeader",
            summary = "'Từ chối gói chuỗi ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> rejectChain(@PathVariable Long rootId,
                                                      @Valid @RequestBody(required = false) ChainDecisionRequest req) {
        AuthUser me = CurrentUser.require();
        return ApiResponse.ok(views.detail(service.rejectChain(workspace.requireWorkspaceId(), rootId,
                req == null ? null : req.packageId(), req == null ? null : req.reason(), me.username(),
                me.isSuperAdmin())));
    }
}
