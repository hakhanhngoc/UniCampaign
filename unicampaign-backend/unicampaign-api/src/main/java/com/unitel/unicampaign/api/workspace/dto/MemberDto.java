package com.unitel.unicampaign.api.workspace.dto;

import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.workspace.MemberRole;
import com.unitel.unicampaign.domain.workspace.MemberStatus;
import com.unitel.unicampaign.domain.workspace.WorkspaceMember;

import java.time.OffsetDateTime;

public record MemberDto(
        Long id,
        Long userId,
        String username,
        String fullName,
        String email,
        String phone,
        MemberRole role,
        MemberStatus status,
        OffsetDateTime joinedAt
) {
    public static MemberDto from(WorkspaceMember m) {
        AppUser u = m.getUser();
        return new MemberDto(m.getId(), u.getId(), u.getUsername(), u.getFullName(), u.getEmail(), u.getPhone(),
                m.getRole(), m.getStatus(), Times.toOffset(m.getJoinedAt()));
    }
}
