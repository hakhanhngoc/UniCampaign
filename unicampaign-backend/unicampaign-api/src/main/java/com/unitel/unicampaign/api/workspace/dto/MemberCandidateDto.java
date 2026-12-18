package com.unitel.unicampaign.api.workspace.dto;

import com.unitel.unicampaign.domain.user.UserStatus;
import com.unitel.unicampaign.domain.workspace.MemberService.Candidate;
import com.unitel.unicampaign.domain.workspace.MemberStatus;

/**
 * Tài khoản khớp username / email / SĐT khi thêm thành viên (SRS BR-14.6): chỉ họ tên, @username, trạng thái tài khoản
 * và tư cách thành viên hiện tại ({@code membership} null = chưa từng là thành viên) — không trả email / SĐT.
 */
public record MemberCandidateDto(String username, String fullName, UserStatus status, MemberStatus membership) {

    public static MemberCandidateDto from(Candidate c) {
        return new MemberCandidateDto(c.user().getUsername(), c.user().getFullName(), c.user().getStatus(),
                c.membership());
    }
}
