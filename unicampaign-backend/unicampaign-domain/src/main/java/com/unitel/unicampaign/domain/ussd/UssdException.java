package com.unitel.unicampaign.domain.ussd;

/**
 * Lỗi khi gọi USSD Push API. {@code code} / {@code field} là của USSD ({@code {code, message, field}}, message tiếng
 * Anh), {@code requestId} là header {@code X-Request-Id} để gửi đội USSD tra log. Không bao giờ chứa mật khẩu.
 */
public class UssdException extends RuntimeException {

    public enum Kind {
        /** HTTP 401 — sai tài khoản / mật khẩu, tài khoản bị khoá. */
        UNAUTHORIZED,
        /** HTTP 403 — tài khoản thiếu quyền, hoặc gọi từ IP chưa đăng ký. */
        FORBIDDEN,
        /** HTTP 404 SCRIPT_NOT_FOUND / WS_NOT_FOUND. */
        NOT_FOUND,
        /** HTTP 4xx khác (VALIDATION_ERROR, SCRIPT_INACTIVE, EXPIRED_BATCH…) — USSD từ chối request. */
        REJECTED,
        /** Hết thời gian chờ kết nối / phản hồi — có thể USSD đã nhận. */
        TIMEOUT,
        /** Không kết nối được (từ chối kết nối, sai host) — chắc chắn USSD chưa nhận. */
        UNREACHABLE,
        /** HTTP 5xx (INTERNAL_ERROR, SERVICE_UNAVAILABLE). */
        SERVER_ERROR,
        /** Phản hồi không đọc được. */
        PROTOCOL
    }

    private final Kind kind;
    private final Integer httpStatus;
    private final String code;
    private final String field;
    private final String requestId;

    public UssdException(Kind kind, Integer httpStatus, String code, String message, String field, String requestId) {
        super(message);
        this.kind = kind;
        this.httpStatus = httpStatus;
        this.code = code;
        this.field = field;
        this.requestId = requestId;
    }

    public UssdException(Kind kind, String message) {
        this(kind, null, null, message, null, null);
    }

    public Kind kind() {
        return kind;
    }

    public Integer httpStatus() {
        return httpStatus;
    }

    /** Mã lỗi USSD (VALIDATION_ERROR, SCRIPT_INACTIVE…); null khi không nhận được phản hồi JSON. */
    public String code() {
        return code;
    }

    public String field() {
        return field;
    }

    public String requestId() {
        return requestId;
    }

    /** Một dòng để ghi log / lưu vào kết quả gửi: "HTTP 409 SCRIPT_INACTIVE: Script is disabled (field programId, X-Request-Id …)". */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        if (httpStatus != null) {
            sb.append("HTTP ").append(httpStatus).append(' ');
        }
        if (code != null) {
            sb.append(code).append(": ");
        }
        sb.append(getMessage() == null ? kind.name() : getMessage());
        if (field != null || requestId != null) {
            sb.append(" (");
            if (field != null) {
                sb.append("field ").append(field);
            }
            if (requestId != null) {
                sb.append(field != null ? ", " : "").append("X-Request-Id ").append(requestId);
            }
            sb.append(')');
        }
        return sb.toString();
    }
}
