package com.unitel.unicampaign.domain.wallet;

import com.unitel.unicampaign.domain.settings.ConnectionTestCode;

import java.time.Duration;

/**
 * Port gọi API ví U-Money — cài đặt thật ở unicampaign-infra: lấy token OAuth2 ("Kiểm tra kết nối", không chuyển tiền)
 * và cộng tiền vào ví thuê bao ({@code creditAccount}, theo UMoney_CreditAccount_Guide v1.0 ngày 04/12/2026: trừ ví
 * merchant {@code merchantService}, cộng ví thuê bao). Gọi ra mạng — không gọi trong transaction.
 */
public interface UMoneyGateway {

    /** Cấu hình đã lưu, client secret và mật khẩu đã giải mã. */
    record Target(String baseUrl, String tokenPath, String clientId, String clientSecret, String username,
                  String password, Duration connectTimeout, Duration readTimeout) {

        @Override
        public String toString() {
            // không để lộ client secret / mật khẩu vào log
            return "UMoneyTarget[" + baseUrl + tokenPath + ", client=" + clientId + ", user=" + username + "]";
        }
    }

    /** Kết quả; {@code detail} không bao giờ chứa token. */
    record Result(ConnectionTestCode code, String detail, Long latencyMs) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** Lấy token (OAuth2 {@code grant_type=password}) — chỉ đăng nhập, không đổi số dư ví nào. */
    Result authenticate(Target target);

    /**
     * Thân request {@code creditAccount}. {@code phoneNumber} dạng 856…, {@code amount} tính bằng Kip,
     * {@code merchantTransId} chống cộng trùng (gọi lại với cùng mã thì U-Money không cộng lần nữa),
     * {@code merchantTransDate} dạng yyyyMMddHHmmss giờ Lào.
     */
    record CreditRequest(String phoneNumber, String merchantService, long amount, String merchantTransId,
                         String merchantTransDate, String content) {

        /** Cùng nội dung, mã giao dịch khác — dùng khi gửi lại sau một lần U-Money đã từ chối. */
        public CreditRequest withTransId(String newTransId, String newTransDate) {
            return new CreditRequest(phoneNumber, merchantService, amount, newTransId, newTransDate, content);
        }
    }

    /** Lần gọi đầu bị U-Money từ chối rõ ràng, trước khi gửi lại với merchantTransId mới. */
    record CreditAttempt(String merchantTransId, String merchantTransDate, Integer httpStatus, String responseCode,
                         String message, String detail) {
    }

    /**
     * SUCCESS: U-Money trả mã thành công (00 / 0 / 00000). FAILED: chắc chắn không cộng tiền (không lấy được token,
     * không kết nối được, U-Money trả mã lỗi). UNKNOWN: đã gửi request nhưng không đọc được kết quả (hết thời gian chờ,
     * đứt kết nối, phản hồi lạ) — có thể đã cộng, đối soát với U-Money bằng merchantTransId.
     */
    enum CreditStatus { SUCCESS, FAILED, UNKNOWN }

    /**
     * {@code httpStatus} null khi không nhận được phản hồi; {@code detail}: diễn giải ngắn, không bao giờ chứa token.
     * {@code merchantTransId} / {@code merchantTransDate}: của lần gọi cuối cùng (null = đúng như request truyền vào);
     * {@code firstAttempt}: lần gọi đầu bị từ chối khi đã gửi lại (null = không gửi lại).
     */
    record CreditResult(CreditStatus status, Integer httpStatus, String responseCode, String message, String transId,
                        String transDate, String detail, Long latencyMs, String merchantTransId,
                        String merchantTransDate, CreditAttempt firstAttempt) {

        public CreditResult(CreditStatus status, Integer httpStatus, String responseCode, String message, String transId,
                            String transDate, String detail, Long latencyMs) {
            this(status, httpStatus, responseCode, message, transId, transDate, detail, latencyMs, null, null, null);
        }

        /** Gắn mã giao dịch thật sự đã gửi ở lần cuối và lần đầu bị từ chối (nếu có). */
        public CreditResult sentAs(CreditRequest sent, CreditAttempt first) {
            return new CreditResult(status, httpStatus, responseCode, message, transId, transDate, detail, latencyMs,
                    sent.merchantTransId(), sent.merchantTransDate(), first);
        }
    }

    /**
     * Lấy token rồi gọi {@code POST {baseUrl}{creditPath}}. U-Money từ chối rõ ràng bằng HTTP 401, mã 99998 (token hết
     * hạn, hay gặp cả "service config not found" ở lần cộng đầu tiên vào một số) hoặc message "Invalid access token" →
     * chưa cộng tiền; lấy token mới và gửi lại đúng 1 lần với merchantTransId MỚI (U-Money lưu cả mã của lần bị từ chối,
     * gửi lại mã cũ sẽ nhận 10130 "Transaction Id duplicate").
     *
     * @param language Accept-Language gửi U-Money (lo / en)
     */
    CreditResult credit(Target target, String creditPath, String language, CreditRequest request);
}
