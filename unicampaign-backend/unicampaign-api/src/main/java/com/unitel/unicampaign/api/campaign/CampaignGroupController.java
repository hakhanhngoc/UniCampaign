package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignGroupDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CreateGroupRequest;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.campaign.CampaignService.GroupView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Nhóm chiến dịch của workspace: xem CAMPAIGN_VIEW, tạo CAMPAIGN_CREATE. */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaign-groups")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign-group", description = "Nhóm chiến dịch")
public class CampaignGroupController {

    private final CampaignService service;
    private final WorkspaceContext workspace;

    @GetMapping
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Danh sách nhóm kèm số chiến dịch / đang chạy")
    public ApiResponse<List<CampaignGroupDto>> list() {
        return ApiResponse.ok(service.groups(workspace.requireWorkspaceId()).stream().map(CampaignGroupDto::from).toList());
    }

    @PostMapping
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE')")
    @Operation(summary = "Tạo nhóm", description = "Trùng tên trong workspace → 409 GROUP_NAME_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "CAMPAIGN_GROUP", workspaceId = "#workspaceHeader",
            summary = "'Tạo nhóm chiến dịch \"' + #result.name + '\"'")
    public ApiResponse<CampaignGroupDto> create(@Valid @RequestBody CreateGroupRequest req) {
        return ApiResponse.ok(CampaignGroupDto.from(new GroupView(service.createGroup(workspace.requireWorkspaceId(),
                req.name(), CurrentUser.require().username()), 0, 0)));
    }
}
