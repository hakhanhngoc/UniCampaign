package com.unitel.unicampaign.domain.audit.external;

import java.time.Instant;

/**
 * Một lần gọi hệ thống ngoài, ghi nguyên văn. Phần nào không có thì null (vd không nhận được phản hồi → response*
 * null, {@code error} có nội dung).
 *
 * @param requestHeaders  header do UniCampaign đặt, mỗi dòng {@code Tên: giá trị}
 * @param responseLength  độ dài thật (ký tự) của phần response đã đọc, khi {@code responseBody} chỉ là phần đầu
 *                        (stream BCCS3); null = bằng độ dài {@code responseBody}
 * @param source          {@link ExternalCallSource}
 * @param requestId       X-Request-Id của request người dùng (null khi bộ máy chạy nền)
 */
public record ExternalCallRecord(
        ExternalSystem system,
        String operation,
        String method,
        String url,
        String requestHeaders,
        String requestBody,
        Integer responseStatus,
        String responseHeaders,
        String responseBody,
        Long responseLength,
        String error,
        long durationMs,
        Instant startedAt,
        ExternalCallSource source,
        String requestId,
        Long actorId,
        Long workspaceId
) {
}
