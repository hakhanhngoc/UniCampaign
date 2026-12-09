package com.unitel.unicampaign.domain.settings;

/**
 * Port gửi một tin MT qua gateway SOAP {@code sendMT} (cài đặt thật ở unicampaign-infra). Hiện chỉ dùng cho
 * "Gửi tin thử" của đầu số; engine gửi tin (đợt 3) sẽ dùng lại. Gọi ra mạng — không gọi trong transaction.
 */
public interface MtGateway {

    /**
     * Cấu hình đã lưu của đầu số. {@code sessionId} / {@code status} là giá trị phần tử {@code SessionId} /
     * {@code Status} của sendMT (chuỗi chữ số, mặc định "0" / "1").
     */
    record SoapTarget(String url, String username, String password, String serviceId, String sessionId,
                      String status) {

        @Override
        public String toString() {
            // không để lộ mật khẩu vào log
            return "SoapTarget[" + url + ", user=" + username + ", serviceId=" + serviceId + ", sessionId=" + sessionId
                    + ", status=" + status + "]";
        }
    }

    /**
     * Kết quả gửi. {@code OK} = gateway nhận yêu cầu (HTTP 200, không có SOAP Fault); {@code detail} kèm giá trị
     * {@code sendMTResult} gateway trả về — ý nghĩa mã do gateway quy định.
     */
    record SendResult(ConnectionTestCode code, String detail, Long latencyMs) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /**
     * @param sender   brandname / đầu số gửi (mã đầu số, giữ hoa thường)
     * @param receiver số thuê bao đã chuẩn hoá dạng 856…
     * @param content  nội dung tin (Unicode)
     */
    SendResult sendMt(SoapTarget target, String sender, String receiver, String content);
}
