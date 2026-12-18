package com.unitel.unicampaign.api.workspace.dto;

import com.unitel.unicampaign.api.common.PhoneNumber;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * PUT /workspaces/{id}: ghi đè toàn bộ — field null/rỗng sẽ xoá giá trị cũ (trừ name bắt buộc).
 * Độ dài và định dạng theo SRS BR-13.3; tên duy nhất toàn hệ thống (BR-13.2) kiểm ở service.
 */
public record WorkspaceUpdateRequest(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 1000) String description,
        @Size(max = 255) String contactName,
        @Email @Size(max = 255) String contactEmail,
        @Size(max = 32) @PhoneNumber String contactPhone
) {
}
