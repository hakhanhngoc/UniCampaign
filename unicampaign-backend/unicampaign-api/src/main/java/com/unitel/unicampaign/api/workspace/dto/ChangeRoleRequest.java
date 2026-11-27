package com.unitel.unicampaign.api.workspace.dto;

import com.unitel.unicampaign.domain.workspace.MemberRole;
import jakarta.validation.constraints.NotNull;

public record ChangeRoleRequest(@NotNull MemberRole role) {
}
