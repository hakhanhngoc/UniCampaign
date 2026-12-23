package com.unitel.unicampaign.api.workspace;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.api.workspace.dto.AddMemberRequest;
import com.unitel.unicampaign.api.workspace.dto.ChangeRoleRequest;
import com.unitel.unicampaign.api.workspace.dto.MemberCandidateDto;
import com.unitel.unicampaign.api.workspace.dto.MemberDto;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.workspace.MemberRole;
import com.unitel.unicampaign.domain.workspace.MemberService;
import com.unitel.unicampaign.domain.workspace.MemberStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

import java.util.List;

/**
 * Contract §5 — thành viên 🏢. {@code {id}} trong path phải trùng header X-Workspace-Id
 * (lệch → 400 INVALID_PARAM; thiếu header → 400 WORKSPACE_REQUIRED).
 * Quyền (QA DEV-003, PO 28/11/2026): thêm = MEMBER_ADD; đổi vai trò / gỡ = MEMBER_MANAGE.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/workspaces/{id}/members")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "member", description = "Thành viên workspace")
public class MemberController {

    private final MemberService memberService;

    @GetMapping
    @PreAuthorize("@perm.hasForPath(#id, 'WORKSPACE_VIEW')")
    @Operation(summary = "Danh sách thành viên", description = "query tìm theo tên/username/email; "
            + "không truyền status → trả cả ACTIVE và REVOKED.")
    public ApiResponse<List<MemberDto>> list(@PathVariable Long id,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size,
                                             @RequestParam(required = false) String query,
                                             @RequestParam(required = false) MemberRole role,
                                             @RequestParam(required = false) MemberStatus status) {
        return ApiResponse.page(memberService.list(id, query, role, status, PageParams.of(page, size)),
                MemberDto::from);
    }

    @GetMapping("/candidates")
    @PreAuthorize("@perm.hasForPath(#id, 'MEMBER_ADD')")
    @Operation(summary = "Tài khoản khớp username / email / SĐT (để chọn khi thêm thành viên)",
            description = "Cùng thứ tự khớp với POST: Username → Email (không phân biệt hoa thường) → SĐT. Dùng khi POST "
                    + "trả 409 MEMBER_IDENTIFIER_AMBIGUOUS để người dùng chọn đúng @username (SRS BR-14.6). "
                    + "Tối đa 20 dòng; không khớp → danh sách rỗng. Không trả email / SĐT.")
    public ApiResponse<List<MemberCandidateDto>> candidates(@PathVariable Long id, @RequestParam String identifier) {
        return ApiResponse.ok(memberService.candidates(id, identifier).stream().map(MemberCandidateDto::from).toList());
    }

    @GetMapping("/user-options")
    @PreAuthorize("@perm.hasForPath(#id, 'MEMBER_ADD')")
    @Operation(summary = "Tìm tài khoản theo họ tên / username (ô chọn người dùng khi thêm thành viên)",
            description = "query chứa trong họ tên hoặc username, không phân biệt hoa thường; trống = mọi tài khoản. "
                    + "Xếp theo họ tên, tối đa 20 dòng; kèm trạng thái tài khoản và tư cách thành viên ở workspace. "
                    + "Không trả email / SĐT.")
    public ApiResponse<List<MemberCandidateDto>> userOptions(@PathVariable Long id,
                                                             @RequestParam(required = false) String query) {
        return ApiResponse.ok(memberService.search(id, query).stream().map(MemberCandidateDto::from).toList());
    }

    @PostMapping
    @PreAuthorize("@perm.hasForPath(#id, 'MEMBER_ADD')")
    @Operation(summary = "Thêm thành viên", description = "404 USER_NOT_FOUND, 409 MEMBER_DUPLICATE, "
            + "403 OWNER_ONLY (gán OWNER khi không phải OWNER).")
    @Auditable(actionType = "CREATE", entityType = "MEMBER", workspaceId = "#id",
            summary = "'Thêm thành viên ' + #result.username + ' với vai trò ' + #result.role")
    public ApiResponse<MemberDto> add(@PathVariable Long id, @Valid @RequestBody AddMemberRequest req) {
        return ApiResponse.ok(MemberDto.from(memberService.add(CurrentUser.require(), id, req.identifier(),
                req.role())));
    }

    @PutMapping("/{memberId}/role")
    @PreAuthorize("@perm.hasForPath(#id, 'MEMBER_MANAGE')")
    @Operation(summary = "Đổi vai trò thành viên", description = "400 CANNOT_CHANGE_SELF, 403 OWNER_ONLY.")
    @Auditable(actionType = "CHANGE_ROLE", entityType = "MEMBER", entityId = "#memberId", workspaceId = "#id",
            summary = "'Đổi vai trò ' + #result.username + ' thành ' + #result.role")
    public ApiResponse<MemberDto> changeRole(@PathVariable Long id, @PathVariable Long memberId,
                                             @Valid @RequestBody ChangeRoleRequest req) {
        return ApiResponse.ok(MemberDto.from(memberService.changeRole(CurrentUser.require(), id, memberId,
                req.role())));
    }

    @DeleteMapping("/{memberId}")
    @PreAuthorize("@perm.hasForPath(#id, 'MEMBER_MANAGE')")
    @Operation(summary = "Gỡ thành viên (status → REVOKED)",
            description = "400 CANNOT_REMOVE_OWNER / CANNOT_REMOVE_SELF.")
    @Auditable(actionType = "DELETE", entityType = "MEMBER", entityId = "#memberId", workspaceId = "#id",
            summary = "'Gỡ thành viên (memberId=' + #memberId + ')'")
    public ApiResponse<Void> remove(@PathVariable Long id, @PathVariable Long memberId) {
        memberService.remove(CurrentUser.require(), id, memberId);
        return ApiResponse.ok();
    }
}
