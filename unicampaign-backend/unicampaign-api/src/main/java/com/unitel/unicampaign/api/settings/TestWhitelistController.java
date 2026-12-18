package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.settings.TestWhitelistEntry;
import com.unitel.unicampaign.domain.settings.TestWhitelistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * Whitelist số nội bộ cho bắn tin thử chiến dịch (SRS BR-06.17, UC-21 tab Chính sách gửi chung). Một danh sách chung
 * toàn hệ thống: SUPER_ADMIN thêm / sửa / bật-tắt / xoá; wizard đọc các số đang bật qua {@code /available}.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings/test-whitelist")
@RequiredArgsConstructor
@Tag(name = "test-whitelist", description = "Whitelist số bắn tin thử")
public class TestWhitelistController {

    private final TestWhitelistService service;

    public record WhitelistDto(Long id, String isdn, String note, boolean enabled, OffsetDateTime createdAt,
                               String createdBy, OffsetDateTime updatedAt, String updatedBy) {
        static WhitelistDto from(TestWhitelistEntry e) {
            return new WhitelistDto(e.getId(), e.getIsdn(), e.getNote(), e.isEnabled(), Times.toOffset(e.getCreatedAt()),
                    e.getCreatedBy(), Times.toOffset(e.getUpdatedAt()), e.getUpdatedBy());
        }
    }

    /** Số đang bật, cho wizard chọn: chỉ ISDN và ghi chú. */
    public record AvailableDto(String isdn, String note) {
    }

    /** {@code enabled} vắng: tạo mới = bật, sửa = giữ nguyên. */
    public record WhitelistRequest(@NotBlank @Size(max = 32) String isdn,
                                   @Size(max = TestWhitelistService.NOTE_MAX) String note,
                                   Boolean enabled) {
    }

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Danh sách whitelist bắn thử (cả số đang tắt), sắp theo ISDN")
    public ApiResponse<List<WhitelistDto>> list() {
        return ApiResponse.ok(service.list().stream().map(WhitelistDto::from).toList());
    }

    @GetMapping("/available")
    @WorkspaceScoped
    @PreAuthorize("@perm.has('CAMPAIGN_CREATE')")
    @Operation(summary = "Số đang bật để chọn khi bắn tin thử (wizard bước 6)",
            description = "Cùng quyền với POST /campaigns/test-send.")
    public ApiResponse<List<AvailableDto>> available() {
        return ApiResponse.ok(service.available().stream().map(e -> new AvailableDto(e.getIsdn(), e.getNote())).toList());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Thêm số vào whitelist",
            description = "ISDN chuẩn hoá về 856…; sai định dạng → 400 VALIDATION_ERROR; đã có → 409 TEST_WHITELIST_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "TEST_WHITELIST", entityId = "#result.id",
            summary = "'Thêm số bắn thử ' + #result.isdn")
    public ApiResponse<WhitelistDto> create(@Valid @RequestBody WhitelistRequest req) {
        return ApiResponse.ok(WhitelistDto.from(service.create(req.isdn(), req.note(), req.enabled(),
                CurrentUser.require().username())));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Sửa số / ghi chú / bật-tắt")
    @Auditable(actionType = "UPDATE", entityType = "TEST_WHITELIST", entityId = "#id",
            summary = "'Cập nhật số bắn thử ' + #result.isdn + (#result.enabled ? ' (bật)' : ' (tắt)')")
    public ApiResponse<WhitelistDto> update(@PathVariable Long id, @Valid @RequestBody WhitelistRequest req) {
        return ApiResponse.ok(WhitelistDto.from(service.update(id, req.isdn(), req.note(), req.enabled(),
                CurrentUser.require().username())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Xoá số khỏi whitelist")
    @Auditable(actionType = "DELETE", entityType = "TEST_WHITELIST", entityId = "#id",
            summary = "'Xoá số bắn thử ' + #result.isdn")
    public ApiResponse<WhitelistDto> delete(@PathVariable Long id) {
        return ApiResponse.ok(WhitelistDto.from(service.delete(id, CurrentUser.require().username())));
    }
}
