package com.unitel.unicampaign.api.audit.dto;

import com.unitel.unicampaign.domain.audit.external.ExternalCall;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.common.Times;

import java.time.OffsetDateTime;

/**
 * Một lần gọi hệ thống ngoài với request / response NGUYÊN VĂN (kể cả mật khẩu, token). Chỉ trả ở chế độ DEV.
 * {@code requestLength} / {@code responseLength} lớn hơn độ dài chuỗi = nội dung đã bị cắt khi lưu.
 */
public record ExternalCallDto(
        Long id,
        ExternalSystem system,
        String operation,
        String method,
        String url,
        String requestHeaders,
        String requestBody,
        Long requestLength,
        Integer responseStatus,
        String responseHeaders,
        String responseBody,
        Long responseLength,
        String error,
        Long durationMs,
        OffsetDateTime startedAt,
        ExternalCallSource source,
        String requestId,
        Long actorId,
        Long workspaceId
) {
    public static ExternalCallDto from(ExternalCall c) {
        return new ExternalCallDto(c.getId(), c.getSystem(), c.getOperation(), c.getMethod(), c.getUrl(),
                c.getRequestHeaders(), c.getRequestBody(), c.getRequestLength(), c.getResponseStatus(),
                c.getResponseHeaders(), c.getResponseBody(), c.getResponseLength(), c.getError(), c.getDurationMs(),
                Times.toOffset(c.getStartedAt()), c.getSource(), c.getRequestId(), c.getActorId(), c.getWorkspaceId());
    }
}
