package com.unitel.unicampaign.api.audit.dto;

import com.unitel.unicampaign.domain.audit.external.AuditMode;

/** Chế độ nhật ký đang chạy (biến môi trường UNICAMPAIGN_AUDIT_MODE). */
public record AuditModeDto(AuditMode mode) {
}
