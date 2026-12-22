package com.unitel.unicampaign.domain.audit.external;

import java.time.Instant;

/**
 * Bộ lọc nhật ký gọi ngoài; null = không lọc.
 *
 * @param failed true = chỉ lần gọi lỗi (có lỗi mạng hoặc HTTP ≥ 400); false = chỉ lần gọi có phản hồi &lt; 400
 * @param text   tìm "chứa" (phân biệt hoa thường) trong URL, request và response — vd số thuê bao, merchantTransId
 */
public record ExternalCallFilter(ExternalSystem system, ExternalCallSource source, Boolean failed, String text,
                                 Instant from, Instant to) {
}
