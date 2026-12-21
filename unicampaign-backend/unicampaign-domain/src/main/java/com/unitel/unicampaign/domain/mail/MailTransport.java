package com.unitel.unicampaign.domain.mail;

import com.unitel.unicampaign.domain.settings.ConnectionTestCode;

import java.time.Duration;
import java.util.List;

/**
 * Port gửi thư qua SMTP (cài đặt ở unicampaign-infra). Không ném lỗi mạng ra ngoài: mọi kết quả trả về trong
 * {@link Result} để service ghi lại.
 */
public interface MailTransport {

    /** {@code username} null = không đăng nhập. */
    record Server(String host, int port, MailSecurity security, String username, String password, Duration timeout) {
    }

    record Message(String fromAddress, String fromName, List<String> to, String subject, String text) {
    }

    record Result(ConnectionTestCode code, String detail, Long latencyMs) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** Kết nối + (nếu có tài khoản) đăng nhập rồi ngắt — không gửi thư. */
    Result test(Server server);

    Result send(Server server, Message message);
}
