package com.unitel.unicampaign.api.admin.dto;

import com.unitel.unicampaign.domain.user.UserStatus;
import jakarta.validation.constraints.NotNull;

public record UserStatusRequest(@NotNull UserStatus status) {
}
