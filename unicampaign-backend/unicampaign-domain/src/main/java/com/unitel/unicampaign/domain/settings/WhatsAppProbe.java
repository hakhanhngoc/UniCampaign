package com.unitel.unicampaign.domain.settings;

/**
 * Port kiểm tra kết nối WhatsApp Cloud API của một brand WhatsApp (V19; cài đặt ở unicampaign-infra: GET Graph API
 * {@code /{apiVersion}/{phoneNumberId}} với access token). Chỉ đọc thông tin số, không gửi tin. Gọi ra mạng, có thể mất
 * vài giây — không gọi trong transaction.
 */
public interface WhatsAppProbe {

    record Target(String apiVersion, String phoneNumberId, String accessToken) {

        @Override
        public String toString() {
            // không để lộ access token vào log
            return "Target[" + apiVersion + "/" + phoneNumberId + "]";
        }
    }

    ConnectionProbe.Result probe(Target target);
}
