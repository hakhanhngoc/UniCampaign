package com.unitel.unicampaign.api.workspace.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * SRS BR-18.3: {@code code} 2–32 ký tự chữ/số/_/-, lưu chữ HOA, không đổi sau khi tạo; tên 1–255; mô tả ≤ 1000;
 * username chủ sở hữu 1–64. Mã và tên duy nhất toàn hệ thống (BR-18.2) kiểm ở service.
 */
public record WorkspaceCreateRequest(
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{2,32}$") String code,
        @NotBlank @Size(max = 255) String name,
        @Size(max = 1000) String description,
        @NotBlank @Size(max = 64) String ownerUsername
) {
}
