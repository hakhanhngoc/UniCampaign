package com.unitel.unicampaign.api.audit.dto;

import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSummary;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.common.Times;

import java.time.OffsetDateTime;

/** Dòng danh sách nhật ký gọi ngoài — không kèm header / thân (xem chi tiết qua {@code /external-calls/{id}}). */
public record ExternalCallSummaryDto(
        Long id,
        ExternalSystem system,
        String operation,
        String method,
        String url,
        Integer responseStatus,
        String error,
        Long durationMs,
        OffsetDateTime startedAt,
        ExternalCallSource source,
        String requestId,
        Long actorId,
        Long workspaceId
) {
    public static ExternalCallSummaryDto from(ExternalCallSummary c) {
        return new ExternalCallSummaryDto(c.id(), c.system(), c.operation(), c.method(), c.url(), c.responseStatus(),
                c.error(), c.durationMs(), Times.toOffset(c.startedAt()), c.source(), c.requestId(), c.actorId(),
                c.workspaceId());
    }
}
