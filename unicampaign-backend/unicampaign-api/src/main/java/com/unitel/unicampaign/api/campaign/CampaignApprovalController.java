package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignDetailDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignSummaryDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ReasonRequest;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignService;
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

/**
 * Phê duyệt chiến dịch (CAMPAIGN_APPROVE). Duyệt: chạy ngay nếu lịch NOW / đã tới giờ, ngược lại Lên lịch.
 * Người tạo chiến dịch không tự duyệt / từ chối (403 SELF_APPROVAL_FORBIDDEN), SUPER_ADMIN được miễn (QA DEV-010).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaign-approvals")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign-approval", description = "Phê duyệt chiến dịch")
public class CampaignApprovalController {

    private final CampaignService service;
    private final WorkspaceContext workspace;

    @GetMapping
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Chiến dịch đang chờ duyệt")
    public ApiResponse<List<CampaignSummaryDto>> list(@RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size,
                                                      @RequestParam(required = false) String query,
                                                      @RequestParam(required = false) CampaignMode mode) {
        return ApiResponse.page(service.pendingApprovals(workspace.requireWorkspaceId(), query, mode,
                PageParams.of(page, size)), CampaignSummaryDto::from);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Duyệt", description = "Người tạo tự duyệt → 403 SELF_APPROVAL_FORBIDDEN (trừ SUPER_ADMIN); "
            + "không ở Chờ duyệt → 409 INVALID_TRANSITION.")
    @Auditable(actionType = "APPROVE", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Duyệt chiến dịch ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> approve(@PathVariable Long id,
                                                  @RequestBody(required = false) ReasonRequest ignored) {
        AuthUser me = CurrentUser.require();
        Campaign c = service.approve(workspace.requireWorkspaceId(), id, me.username(), me.isSuperAdmin());
        return ApiResponse.ok(CampaignDetailDto.from(c, service.excludedCampaigns(c), service.goalCategoryOf(c).orElse(null)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@perm.has('CAMPAIGN_APPROVE')")
    @Operation(summary = "Từ chối (bắt buộc lý do)", description = "Thiếu lý do → 400; người tạo tự từ chối → 403 "
            + "SELF_APPROVAL_FORBIDDEN (trừ SUPER_ADMIN); không ở Chờ duyệt → 409 INVALID_TRANSITION.")
    @Auditable(actionType = "REJECT", entityType = "CAMPAIGN", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Từ chối chiến dịch ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<CampaignDetailDto> reject(@PathVariable Long id, @Valid @RequestBody(required = false) ReasonRequest req) {
        AuthUser me = CurrentUser.require();
        Campaign c = service.reject(workspace.requireWorkspaceId(), id, req == null ? null : req.reason(), me.username(),
                me.isSuperAdmin());
        return ApiResponse.ok(CampaignDetailDto.from(c, service.excludedCampaigns(c), service.goalCategoryOf(c).orElse(null)));
    }
}
