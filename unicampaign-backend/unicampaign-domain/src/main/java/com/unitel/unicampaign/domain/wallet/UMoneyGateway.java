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
    }

    /**
     * SUCCESS: U-Money trả mã thành công (00 / 0 / 00000). FAILED: chắc chắn không cộng tiền (không lấy được token,
     * không kết nối được, U-Money trả mã lỗi). UNKNOWN: đã gửi request nhưng không đọc được kết quả (hết thời gian chờ,
     * đứt kết nối, phản hồi lạ) — có thể đã cộng, đối soát với U-Money bằng merchantTransId.
     */
    enum CreditStatus { SUCCESS, FAILED, UNKNOWN }

    /** {@code httpStatus} null khi không nhận được phản hồi; {@code detail}: diễn giải ngắn, không bao giờ chứa token. */
    record CreditResult(CreditStatus status, Integer httpStatus, String responseCode, String message, String transId,
                        String transDate, String detail, Long latencyMs) {
    }

    /**
     * Lấy token rồi gọi {@code POST {baseUrl}{creditPath}}. Token hết hạn (HTTP 401, mã 99998 hoặc message
     * "Invalid access token") → lấy token mới và gọi lại đúng 1 lần với cùng merchantTransId.
     *
     * @param language Accept-Language gửi U-Money (lo / en)
     */
    CreditResult credit(Target target, String creditPath, String language, CreditRequest request);
}
