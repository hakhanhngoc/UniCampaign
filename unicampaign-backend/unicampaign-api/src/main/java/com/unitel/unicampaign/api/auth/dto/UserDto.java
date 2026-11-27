package com.unitel.unicampaign.api.auth.dto;

import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.user.UserStatus;

import java.time.OffsetDateTime;

public record UserDto(
        Long id,
        String username,
        String fullName,
        String email,
        String phone,
        SystemRole systemRole,
        UserStatus status,
        OffsetDateTime lastLoginAt,
        OffsetDateTime createdAt
) {
    public static UserDto from(AppUser u) {
        return new UserDto(u.getId(), u.getUsername(), u.getFullName(), u.getEmail(), u.getPhone(),
                u.getSystemRole(), u.getStatus(), Times.toOffset(u.getLastLoginAt()), Times.toOffset(u.getCreatedAt()));
    }
}
