package com.unitel.unicampaign.domain.settings;

import java.util.List;

/**
 * Port gửi tin WhatsApp qua ADA WhatsApp Business API ("WABA API Collection Guide" v2.4; cài đặt ở unicampaign-infra):
 * đăng nhập {@code POST {apiUrl}/user/login} lấy token (giữ trong bộ nhớ tới gần hết 24 giờ), lấy danh sách template
 * {@code GET {apiUrl}/template?pageNo=N}, gửi tin template {@code POST {apiUrl}/message}. Tin chiến dịch luôn là tin
 * template: tin thường (text / media) chỉ gửi được trong phiên 24 giờ sau khi khách nhắn tới. Gọi ra mạng — không gọi
 * trong transaction.
 */
public interface WhatsAppGateway {

    /** Kết nối đã lưu của brand: {@code fromNumber} = số WhatsApp doanh nghiệp đã đăng ký ở ADA (tham số from). */
    record Target(String apiUrl, String email, String password, String fromNumber) {

        @Override
        public String toString() {
            // không để lộ mật khẩu vào log
            return "Target[" + apiUrl + ", " + email + ", from=" + fromNumber + "]";
        }
    }

    /**
     * Một template trên ADA. {@code bodyParams} = số biến {{n}} của thân, {@code buttonParams} = số nút có phần động
     * (nút URL có {{1}}); {@code headerType} = IMAGE / VIDEO / DOCUMENT / TEXT / null; {@code buttons} = nhãn các nút.
     */
    record Template(String id, String name, String language, String status, String category, String headerType,
                    String header, String body, String footer, int bodyParams, int buttonParams, List<String> buttons,
                    List<String> bodyExamples) {
    }

    /** Một trang template. {@code code} khác OK → {@code detail} nói lỗi, {@code templates} rỗng. */
    record TemplatePage(ConnectionTestCode code, String detail, List<Template> templates, int pageNo, int pageTotal) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /**
     * Tin template. {@code to} = số thuê bao dạng mã quốc gia (856…); {@code params} = templateData;
     * {@code headerType} theo ADA ({@code image} cho ảnh / video, {@code document}, {@code text}) hoặc null;
     * {@code buttonParams} = phần động của từng nút ({@code templateButton = [[p1], [p2]…]}).
     */
    record TemplateMessage(String to, String templateName, String templateLang, List<String> params, String headerType,
                           String header, List<String> buttonParams) {
    }

    /**
     * Tin văn bản thường ({@code type = text}, mục "API for Sending Message Non-Template"): không cần template nhưng
     * WhatsApp chỉ giao khi người nhận đã nhắn tới số doanh nghiệp trong 24 giờ qua — ADA vẫn nhận gửi, lỗi ngoài phiên
     * về qua webhook. Chỉ dùng để gửi thử.
     */
    record TextMessage(String to, String text) {
    }

    /**
     * Kết quả gửi. {@code OK} = ADA nhận gửi ({@code status 200, errorCode 0}) — {@code messageId} = data[0], dùng để
     * khớp webhook trạng thái giao tin. {@code REJECTED} = ADA từ chối ({@code errorCode} kèm theo: 11201 template chưa
     * có / đang duyệt, 10702 sai số gửi, 10202 thiếu tham số…); {@code AUTH_FAILED} = đăng nhập lỗi. Lỗi mạng như
     * {@link ConnectionTestCode}.
     */
    record SendResult(ConnectionTestCode code, String detail, Long latencyMs, String messageId, Integer errorCode) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    TemplatePage templates(Target target, int pageNo);

    SendResult sendTemplate(Target target, TemplateMessage message);

    SendResult sendText(Target target, TextMessage message);
}
