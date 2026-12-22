package com.unitel.unicampaign.domain.audience;

/** Lỗi khi gọi Audience API; {@link Bccs3SourceService} đổi sang UniCampaignException (400 / 503) theo {@link Kind}. */
public class AudienceException extends RuntimeException {

    public enum Kind {
        /** Service trả 401 / 403 — API key sai. */
        UNAUTHORIZED,
        /** Service trả 400 / 404 / 422 — request không hợp lệ (bảng / cột không tồn tại…). */
        BAD_REQUEST,
        /** Hết thời gian chờ kết nối / phản hồi, hoặc stream quá lâu không có dòng mới. */
        TIMEOUT,
        /** Không kết nối được, service lỗi 5xx, cấu hình URL sai. */
        UNAVAILABLE,
        /** Phản hồi sai định dạng (JSON / NDJSON hỏng). */
        PROTOCOL
    }

    private final Kind kind;

    public AudienceException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public AudienceException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
