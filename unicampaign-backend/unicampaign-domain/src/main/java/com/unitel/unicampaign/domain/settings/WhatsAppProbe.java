package com.unitel.unicampaign.domain.settings;

/**
 * Port kiểm tra kết nối ADA WhatsApp Business API của một brand WhatsApp (V28; cài đặt ở unicampaign-infra: đăng nhập
 * {@code POST {apiUrl}/user/login} bằng email / mật khẩu, nhận token). Không gửi tin. Gọi ra mạng, có thể mất vài giây
 * — không gọi trong transaction.
 */
public interface WhatsAppProbe {

    record Target(String apiUrl, String email, String password) {

        @Override
        public String toString() {
            // không để lộ mật khẩu vào log
            return "Target[" + apiUrl + ", " + email + "]";
        }
    }

    ConnectionProbe.Result probe(Target target);
}
