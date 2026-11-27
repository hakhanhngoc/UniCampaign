package com.unitel.unicampaign.api.admin.dto;

import com.unitel.unicampaign.domain.workspace.MemberRole;

import java.util.List;

public record RoleDef(MemberRole code, String name, List<String> permissions) {
}
