package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.settings.GoalCategory;
import com.unitel.unicampaign.domain.settings.GoalCategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Danh mục "Mục tiêu chuẩn" (SRS UC-21 tab Chính sách gửi chung, UC-06 trường 15, BR-04.5). Chung toàn hệ thống:
 * SUPER_ADMIN thêm / sửa / bật-tắt, không xoá; wizard đọc danh mục đang bật qua {@code /available}.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/goal-categories")
@RequiredArgsConstructor
@Tag(name = "goal-categories", description = "Danh mục Mục tiêu chuẩn")
public class GoalCategoryController {

    private final GoalCategoryService service;

    public record GoalCategoryDto(Long id, String code, String name, String description, boolean enabled,
                                  OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt, String updatedBy) {
        static GoalCategoryDto from(GoalCategory g) {
            return new GoalCategoryDto(g.getId(), g.getCode(), g.getName(), g.getDescription(), g.isEnabled(),
                    Times.toOffset(g.getCreatedAt()), g.getCreatedBy(), Times.toOffset(g.getUpdatedAt()), g.getUpdatedBy());
        }
    }

    /** Danh mục đang bật, cho wizard chọn. */
    public record AvailableDto(Long id, String code, String name, String description) {
    }

    /** Thêm mới: {@code code} bắt buộc; {@code enabled} vắng = bật. Mã sai dạng → 400 ở service. */
    public record CreateRequest(@Size(max = 64) String code,
                                @Size(max = 200) String name,
                                @Size(max = GoalCategoryService.DESCRIPTION_MAX) String description,
                                Boolean enabled) {
    }

    /** Sửa: mã không đổi; {@code enabled} vắng = giữ nguyên. */
    public record UpdateRequest(@Size(max = 200) String name,
                                @Size(max = GoalCategoryService.DESCRIPTION_MAX) String description,
                                Boolean enabled) {
    }

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Danh mục Mục tiêu chuẩn (cả mục đang tắt), theo thứ tự tạo")
    public ApiResponse<List<GoalCategoryDto>> list() {
        return ApiResponse.ok(service.list().stream().map(GoalCategoryDto::from).toList());
    }

    @GetMapping("/available")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE') or @perm.has('CAMPAIGN_UPDATE')")
    @Operation(summary = "Mục tiêu chuẩn đang bật để chọn ở wizard bước 5")
    public ApiResponse<List<AvailableDto>> available() {
        return ApiResponse.ok(service.available().stream()
                .map(g -> new AvailableDto(g.getId(), g.getCode(), g.getName(), g.getDescription())).toList());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Thêm mục tiêu chuẩn",
            description = "Mã chữ in hoa / số / _ (tự viết hoa), tối đa 32; tên ≤ 100. Mã hoặc tên trùng → 409 GOAL_CATEGORY_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "GOAL_CATEGORY", entityId = "#result.id",
            summary = "'Thêm mục tiêu chuẩn ' + #result.code + ' \"' + #result.name + '\"'")
    public ApiResponse<GoalCategoryDto> create(@Valid @RequestBody CreateRequest req) {
        return ApiResponse.ok(GoalCategoryDto.from(service.create(req.code(), req.name(), req.description(),
                req.enabled(), CurrentUser.require().username())));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Sửa tên / mô tả / bật-tắt (mã không đổi)",
            description = "Tắt chỉ ẩn khỏi wizard; chiến dịch đã gắn vẫn giữ.")
    @Auditable(actionType = "UPDATE", entityType = "GOAL_CATEGORY", entityId = "#id",
            summary = "'Cập nhật mục tiêu chuẩn ' + #result.code + (#result.enabled ? ' (bật)' : ' (tắt)')")
    public ApiResponse<GoalCategoryDto> update(@PathVariable Long id, @Valid @RequestBody UpdateRequest req) {
        return ApiResponse.ok(GoalCategoryDto.from(service.update(id, req.name(), req.description(), req.enabled(),
                CurrentUser.require().username())));
    }
}
