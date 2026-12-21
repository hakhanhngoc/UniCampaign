package com.unitel.unicampaign.domain.wallet;

import com.unitel.unicampaign.domain.settings.ConnectionTestCode;

import java.time.Duration;

/**
 * Port gọi API ví U-Money — cài đặt thật ở unicampaign-infra. Hiện chỉ có "Kiểm tra kết nối" = lấy token OAuth2
 * (không chuyển tiền). Cộng tiền vào ví ({@code creditAccount}) chưa làm: chưa có tài liệu định dạng request / phản hồi.
 * Gọi ra mạng — không gọi trong transaction.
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
}
