package com.unitel.unicampaign.domain.charging;

import com.unitel.unicampaign.domain.settings.ConnectionTestCode;

import java.time.Duration;

/**
 * Port gọi CGGW (Charging Gateway, web service SOAP) — cài đặt thật ở unicampaign-infra. Hiện dùng cho "Kiểm tra
 * kết nối" và "Cộng thử" ở màn cấu hình; engine thực thi hành động viễn thông (đợt 3) sẽ dùng lại {@link #charge}.
 * Gọi ra mạng — không gọi trong transaction.
 */
public interface ChargingGateway {

    /** Cấu hình đã lưu, mật khẩu đã giải mã. */
    record Target(String url, String username, String password, String providerId, String serviceId,
                  Duration connectTimeout, Duration readTimeout) {

        @Override
        public String toString() {
            // không để lộ mật khẩu vào log
            return "CggwTarget[" + url + ", user=" + username + ", providerId=" + providerId + ", serviceId="
                    + serviceId + "]";
        }
    }

    /**
     * Một lần {@code processCharging}.
     *
     * @param msisdn    số thuê bao 856…
     * @param amount    giá trị phần tử {@code charging} (số nguyên; đơn vị theo loại tài khoản — CGGW / OCS quy định)
     * @param balTypeId loại tài khoản OCS ({@code BalTypeID})
     * @param addDays   số ngày cộng thêm hạn dùng ({@code AddDays})
     * @param requestId mã yêu cầu duy nhất do UniCampaign sinh
     * @param reqTime   yyyyMMddHHmmss (giờ Lào)
     */
    record Charge(String msisdn, String amount, String cmd, int balTypeId, int addDays, String contents,
                  String requestId, String reqTime) {
    }

    /**
     * Kết quả. {@code returnValue} / {@code errorCode} / {@code description} là nguyên văn các phần tử {@code return},
     * {@code ErrorCode}, {@code Description} CGGW trả về (null nếu không có phản hồi hợp lệ).
     */
    record Result(ConnectionTestCode code, String detail, Long latencyMs, String returnValue, String errorCode,
                  String description) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** {@code ProcessAuthen} — chỉ xác thực, không đổi số dư. */
    Result authenticate(Target target, String cmd);

    /** {@code processCharging} — đổi số dư thật của thuê bao. */
    Result charge(Target target, Charge charge);
}
