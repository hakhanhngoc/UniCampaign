package com.unitel.unicampaign.api.workspace.dto;

import com.unitel.unicampaign.domain.workspace.WorkspaceStatus;
import jakarta.validation.constraints.NotNull;

public record WorkspaceStatusRequest(@NotNull WorkspaceStatus status) {
}
