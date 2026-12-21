package com.unitel.unicampaign.domain.common;

import lombok.Getter;

import java.util.List;

/**
 * Exception nghiệp vụ duy nhất của UniCampaign. GlobalExceptionHandler map sang envelope:
 * HTTP status = {@link ErrorCode#httpStatus()}, statusCode = {@link ErrorCode#name()},
 * message = dịch {@link #getMessageKey()} theo Accept-Language (fallback {@link #getMessage()} — tiếng Việt).
 */
@Getter
public class UniCampaignException extends RuntimeException {

    private final ErrorCode code;
    private final String messageKey;
    private final transient Object[] args;
    private final transient List<FieldViolation> errors;

    public UniCampaignException(ErrorCode code, String defaultMessage, Object... args) {
        this(code, code.messageKey(), defaultMessage, List.of(), args);
    }

    private UniCampaignException(ErrorCode code, String messageKey, String defaultMessage,
                            List<FieldViolation> errors, Object... args) {
        super(defaultMessage);
        this.code = code;
        this.messageKey = messageKey;
        this.args = args == null ? new Object[0] : args;
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    /** Dùng message key riêng (khác {@code error.<MÃ>}) nhưng giữ nguyên statusCode. */
    public static UniCampaignException withKey(ErrorCode code, String messageKey, String defaultMessage,
                                          Object... args) {
        return new UniCampaignException(code, messageKey, defaultMessage, List.of(), args);
    }

    /** Mã nghiệp vụ riêng kèm danh sách field lỗi (vd gửi duyệt chuỗi: lỗi của từng chiến dịch). */
    public static UniCampaignException withErrors(ErrorCode code, String messageKey, String defaultMessage,
                                                  List<FieldViolation> errors, Object... args) {
        return new UniCampaignException(code, messageKey, defaultMessage, errors, args);
    }

    /** 400 VALIDATION_ERROR kèm danh sách field lỗi. */
    public static UniCampaignException validation(List<FieldViolation> errors) {
        return new UniCampaignException(ErrorCode.VALIDATION_ERROR, ErrorCode.VALIDATION_ERROR.messageKey(),
                "Dữ liệu nhập không hợp lệ", errors);
    }

    /** 404 NOT_FOUND với message key cụ thể theo loại đối tượng, vd {@code error.notFound.workspace}. */
    public static UniCampaignException notFound(String messageKey, String defaultMessage, Object... args) {
        return new UniCampaignException(ErrorCode.NOT_FOUND, messageKey, defaultMessage, List.of(), args);
    }
}
