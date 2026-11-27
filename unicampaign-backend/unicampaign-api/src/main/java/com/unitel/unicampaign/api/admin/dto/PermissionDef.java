package com.unitel.unicampaign.api.admin.dto;

import com.unitel.unicampaign.domain.permission.PermissionGroup;

public record PermissionDef(String code, PermissionGroup group, String description) {
}
