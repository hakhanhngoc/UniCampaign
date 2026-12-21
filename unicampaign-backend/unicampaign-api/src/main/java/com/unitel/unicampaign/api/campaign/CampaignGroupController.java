package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.AddCampaignsRequest;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.AddCampaignsResultDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignGroupDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignSummaryDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.GroupDeleteResultDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.GroupOptionDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.GroupRequest;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.GroupTreeDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.TreeNodeDto;
import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.PermissionGuard;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.ChainInfo;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignGroup;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.AddResult;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.DeleteResult;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.GroupStats;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.Tree;
import com.unitel.unicampaign.domain.campaign.CampaignGroupService.TreeNode;
import com.unitel.unicampaign.domain.common.Times;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Nhóm chiến dịch của workspace (đặc tả "Nhóm chiến dịch &amp; Chuỗi chiến dịch kế thừa", mục 3–4): xem CAMPAIGN_VIEW,
 * tạo CAMPAIGN_CREATE, sửa / thêm / gỡ chiến dịch CAMPAIGN_UPDATE, xoá CAMPAIGN_DELETE. Thành viên chỉ thêm / gỡ chiến
 * dịch do mình tạo ({@code @perm.ownCampaignsOnly()}).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaign-groups")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign-group", description = "Nhóm chiến dịch")
public class CampaignGroupController {

    private static final int MAX_OPTIONS = 200;

    private final CampaignGroupService groups;
    private final WorkspaceContext workspace;
    private final PermissionGuard perm;
    private final CampaignViews views;

    @GetMapping
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Danh sách nhóm (phân trang)",
            description = "query tìm theo tên (không phân biệt hoa thường, dấu); sort = createdAt (mặc định) | name, dir = "
                    + "desc (mặc định) | asc. Mỗi nhóm kèm số chiến dịch theo trạng thái và có chuỗi chưa kết thúc không.")
    public ApiResponse<List<CampaignGroupDto>> list(@RequestParam(required = false) Integer page,
                                                    @RequestParam(required = false) Integer size,
                                                    @RequestParam(required = false) String query,
                                                    @RequestParam(required = false) String sort,
                                                    @RequestParam(required = false) String dir) {
        return ApiResponse.page(groups.search(ws(), query, sorted(PageParams.of(page, size), sort, dir)),
                CampaignGroupDto::from);
    }

    @GetMapping("/options")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Nhóm để chọn (bộ lọc, trường Nhóm ở wizard)", description = "Mới tạo trước, tối đa limit (≤ 200).")
    public ApiResponse<List<GroupOptionDto>> options(@RequestParam(required = false) String query,
                                                     @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(groups.options(ws(), query, Math.max(1, Math.min(limit, MAX_OPTIONS))).stream()
                .map(g -> new GroupOptionDto(g.getId(), g.getName())).toList());
    }

    @PostMapping
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE')")
    @Operation(summary = "Tạo nhóm",
            description = "Tên trống / quá 255 ký tự, mô tả quá 500 → 400; trùng tên nhóm đang hoạt động (không phân biệt "
                    + "hoa thường, dấu) → 409 GROUP_NAME_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "CAMPAIGN_GROUP", workspaceId = "#workspaceHeader",
            summary = "'Tạo nhóm chiến dịch \"' + #result.name + '\"'")
    public ApiResponse<CampaignGroupDto> create(@RequestBody GroupRequest req) {
        CampaignGroup g = groups.create(ws(), req.name(), req.description(), actor());
        return ApiResponse.ok(CampaignGroupDto.from(new GroupStats(g, new EnumMap<>(CampaignStatus.class), false)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Chi tiết nhóm", description = "Không có / đã xoá → 404.")
    public ApiResponse<CampaignGroupDto> get(@PathVariable Long id) {
        return ApiResponse.ok(CampaignGroupDto.from(groups.get(ws(), id)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Sửa tên / mô tả nhóm", description = "Không đụng chiến dịch trong nhóm. Lỗi như tạo nhóm.")
    @Auditable(actionType = "UPDATE", entityType = "CAMPAIGN_GROUP", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Sửa nhóm chiến dịch \"' + #result.name + '\"'")
    public ApiResponse<CampaignGroupDto> update(@PathVariable Long id, @RequestBody GroupRequest req) {
        return ApiResponse.ok(CampaignGroupDto.from(groups.update(ws(), id, req.name(), req.description(), actor())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@perm.has('CAMPAIGN_DELETE')")
    @Operation(summary = "Xoá nhóm",
            description = "Mọi chiến dịch về \"Không thuộc nhóm\", chiến dịch không bị xoá. Còn chuỗi chưa kết thúc → 409 "
                    + "GROUP_HAS_ACTIVE_CHAIN.")
    @Auditable(actionType = "DELETE", entityType = "CAMPAIGN_GROUP", entityId = "#id", workspaceId = "#workspaceHeader",
            summary = "'Xoá nhóm chiến dịch \"' + #result.name + '\", gỡ ' + #result.ungrouped + ' chiến dịch khỏi nhóm'")
    public ApiResponse<GroupDeleteResultDto> delete(@PathVariable Long id) {
        DeleteResult r = groups.delete(ws(), id, actor());
        return ApiResponse.ok(new GroupDeleteResultDto(r.group().getId(), r.group().getName(), r.ungrouped()));
    }

    @GetMapping("/{id}/tree")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Cây chiến dịch của nhóm",
            description = "Phân trang theo dòng cấp cao nhất (gốc của chuỗi và chiến dịch độc lập, mới tạo trước); chiến "
                    + "dịch kế thừa đi cùng gốc. query giữ nguyên nhánh chứa chiến dịch khớp (match = true ở dòng khớp).")
    public ApiResponse<GroupTreeDto> tree(@PathVariable Long id,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size,
                                          @RequestParam(required = false) String query) {
        Pageable p = PageParams.of(page, size);
        Tree t = groups.tree(ws(), id, query, p.getPageNumber(), p.getPageSize(), Instant.now());
        return ApiResponse.ok(new GroupTreeDto(CampaignGroupDto.from(t.group()),
                t.items().stream().map(n -> node(n, t.chainInfo())).toList(), t.totalItems(), t.totalPages(), t.page(),
                t.size(), t.chainCount(), t.independentCount(), t.inheritBlocked()));
    }

    @GetMapping("/{id}/candidates")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Chiến dịch có sẵn thêm được vào nhóm",
            description = "Chiến dịch độc lập chưa thuộc nhóm nào, mọi trạng thái; status lặp lại được.")
    public ApiResponse<List<CampaignSummaryDto>> candidates(@PathVariable Long id,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size,
                                                            @RequestParam(required = false) String query,
                                                            @RequestParam(required = false) List<CampaignStatus> status) {
        return views.page(groups.candidates(ws(), id, query, status,
                CampaignViews.sorted(PageParams.of(page, size), null, null)));
    }

    @PostMapping("/{id}/campaigns")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Thêm chiến dịch có sẵn vào nhóm",
            description = "Tối đa 100 id mỗi lần; không chọn gì → 400. Bỏ qua (skipped) chiến dịch đã thuộc nhóm khác, "
                    + "thuộc chuỗi, không còn, hoặc không do mình tạo (Thành viên).")
    @Auditable(actionType = "ADD_TO_GROUP", entityType = "CAMPAIGN_GROUP", entityId = "#id",
            workspaceId = "#workspaceHeader",
            summary = "'Thêm ' + #result.added + '/' + #result.requested + ' chiến dịch vào nhóm id=' + #id")
    public ApiResponse<AddCampaignsResultDto> addCampaigns(@PathVariable Long id, @RequestBody AddCampaignsRequest req) {
        AddResult r = groups.addCampaigns(ws(), id, req == null ? null : req.campaignIds(), actor(),
                perm.ownCampaignsOnly());
        return ApiResponse.ok(new AddCampaignsResultDto(r.requested(), r.added().size(), r.skipped()));
    }

    @DeleteMapping("/{id}/campaigns/{campaignId}")
    @PreAuthorize("@perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Gỡ chiến dịch độc lập khỏi nhóm",
            description = "Nhóm không còn → 404; chiến dịch không thuộc nhóm → 409 CONFLICT; thuộc chuỗi → 409 "
                    + "CHAIN_LOCKED; Thành viên gỡ chiến dịch không do mình tạo → 403.")
    @Auditable(actionType = "REMOVE_FROM_GROUP", entityType = "CAMPAIGN", entityId = "#campaignId",
            workspaceId = "#workspaceHeader",
            summary = "'Gỡ ' + #result.code + ' \"' + #result.name + '\" khỏi nhóm id=' + #id")
    public ApiResponse<CampaignSummaryDto> removeCampaign(@PathVariable Long id, @PathVariable Long campaignId) {
        return ApiResponse.ok(CampaignSummaryDto.from(groups.removeCampaign(ws(), id, campaignId, actor(),
                perm.ownCampaignsOnly())));
    }

    private static TreeNodeDto node(TreeNode n, Map<Long, ChainInfo> info) {
        return new TreeNodeDto(CampaignSummaryDto.from(n.campaign(), info), n.role(), n.depth(), n.chainSize(),
                Times.toOffset(n.firstRunAt()), n.match(), n.children().stream().map(k -> node(k, info)).toList());
    }

    /** Thứ tự danh sách nhóm: createdAt (mặc định) | name; hoà thì id giảm dần. */
    private static Pageable sorted(Pageable p, String sort, String dir) {
        String field = "name".equals(sort) ? "nameNormalized" : "createdAt";
        Sort.Direction d = "asc".equalsIgnoreCase(dir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return PageRequest.of(p.getPageNumber(), p.getPageSize(), Sort.by(d, field).and(Sort.by(Sort.Direction.DESC, "id")));
    }

    private long ws() {
        return workspace.requireWorkspaceId();
    }

    private static String actor() {
        return CurrentUser.require().username();
    }
}
