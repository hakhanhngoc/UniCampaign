package com.unitel.unicampaign.infra.mail;

import com.unitel.unicampaign.domain.mail.MailSecurity;
import com.unitel.unicampaign.domain.mail.MailTransport;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.io.UnsupportedEncodingException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Gửi thư SMTP bằng {@link JavaMailSenderImpl} dựng mới mỗi lần theo cấu hình trong DB (cấu hình đổi được lúc chạy, và
 * thư ít nên không cần giữ kết nối). Không ném lỗi ra ngoài: lỗi được phân loại thành {@link ConnectionTestCode}.
 */
@Component
@Slf4j
public class SmtpMailTransport implements MailTransport {

    /** Giới hạn đi theo chuỗi nguyên nhân (phòng vòng lặp). */
    private static final int MAX_DEPTH = 10;

    @Override
    public Result test(Server server) {
        long t0 = System.nanoTime();
        try {
            sender(server).testConnection();
            return new Result(ConnectionTestCode.OK, "Kết nối " + server.host() + ":" + server.port()
                    + (server.username() == null ? "" : " và đăng nhập") + " thành công", ms(t0));
        } catch (MessagingException e) {
            return classify(e, t0);
        } catch (RuntimeException e) {
            return classify(e, t0);
        }
    }

    @Override
    public Result send(Server server, Message message) {
        long t0 = System.nanoTime();
        if (message.to() == null || message.to().isEmpty()) {
            return new Result(ConnectionTestCode.ERROR, "Không có người nhận", null);
        }
        try {
            JavaMailSenderImpl sender = sender(server);
            MimeMessage mime = sender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(mime, false, StandardCharsets.UTF_8.name());
            if (message.fromName() == null) {
                h.setFrom(message.fromAddress());
            } else {
                h.setFrom(message.fromAddress(), message.fromName());
            }
            h.setTo(message.to().toArray(String[]::new));
            h.setSubject(message.subject());
            h.setText(message.text(), false);
            sender.send(mime);
            return new Result(ConnectionTestCode.OK, "Đã gửi tới " + String.join(", ", message.to()), ms(t0));
        } catch (MessagingException | UnsupportedEncodingException e) {
            return classify(e, t0);
        } catch (RuntimeException e) {
            return classify(e, t0);
        }
    }

    static JavaMailSenderImpl sender(Server s) {
        JavaMailSenderImpl m = new JavaMailSenderImpl();
        m.setHost(s.host());
        m.setPort(s.port());
        m.setDefaultEncoding(StandardCharsets.UTF_8.name());
        boolean auth = s.username() != null;
        if (auth) {
            m.setUsername(s.username());
            m.setPassword(s.password() == null ? "" : s.password());
        }
        String timeout = Long.toString(s.timeout().toMillis());
        String prefix = s.security() == MailSecurity.SSL ? "mail.smtps." : "mail.smtp.";
        m.setProtocol(s.security() == MailSecurity.SSL ? "smtps" : "smtp");
        Properties p = m.getJavaMailProperties();
        p.setProperty(prefix + "auth", Boolean.toString(auth));
        p.setProperty(prefix + "connectiontimeout", timeout);
        p.setProperty(prefix + "timeout", timeout);
        p.setProperty(prefix + "writetimeout", timeout);
        if (s.security() == MailSecurity.STARTTLS) {
            p.setProperty("mail.smtp.starttls.enable", "true");
            p.setProperty("mail.smtp.starttls.required", "true");
        }
        return m;
    }

    /** Phân loại theo chuỗi nguyên nhân: mạng → TIMEOUT / REFUSED / UNKNOWN_HOST; đăng nhập → AUTH_FAILED; … */
    static Result classify(Throwable e, long t0) {
        Long latency = ms(t0);
        String detail = describe(e);
        int depth = 0;
        for (Throwable x = e; x != null && depth++ < MAX_DEPTH; x = next(x)) {
            if (x instanceof AuthenticationFailedException || x instanceof MailAuthenticationException) {
                return new Result(ConnectionTestCode.AUTH_FAILED, detail, latency);
            }
            if (x instanceof SocketTimeoutException) {
                return new Result(ConnectionTestCode.TIMEOUT, detail, latency);
            }
            if (x instanceof ConnectException) {
                return new Result(ConnectionTestCode.REFUSED, detail, latency);
            }
            if (x instanceof UnknownHostException) {
                return new Result(ConnectionTestCode.UNKNOWN_HOST, detail, latency);
            }
            if (x instanceof SSLException) {
                return new Result(ConnectionTestCode.PROTOCOL_ERROR, detail, latency);
            }
            if (x instanceof SendFailedException) {
                return new Result(ConnectionTestCode.REJECTED, detail, latency);
            }
        }
        if (e instanceof MailSendException || e instanceof MessagingException && e.getMessage() != null
                && e.getMessage().matches("(?s).*\\b[45]\\d\\d\\b.*")) {
            return new Result(ConnectionTestCode.REJECTED, detail, latency);
        }
        return new Result(ConnectionTestCode.ERROR, detail, latency);
    }

    private static Throwable next(Throwable x) {
        if (x instanceof MailSendException mse && !mse.getFailedMessages().isEmpty()) {
            Exception inner = mse.getFailedMessages().values().iterator().next();
            if (inner != x) {
                return inner;
            }
        }
        if (x instanceof MessagingException me && me.getNextException() != null && me.getNextException() != x) {
            return me.getNextException();
        }
        return x.getCause() == x ? null : x.getCause();
    }

    /** Thông điệp gốc sâu nhất có nội dung (SMTP trả lời / lỗi mạng), không lộ mật khẩu. */
    private static String describe(Throwable e) {
        String best = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        int depth = 0;
        for (Throwable x = next(e); x != null && depth++ < MAX_DEPTH; x = next(x)) {
            if (x.getMessage() != null && !x.getMessage().isBlank()) {
                best = x.getClass().getSimpleName() + ": " + x.getMessage();
            }
        }
        best = best.replaceAll("\\s+", " ").trim();
        return best.length() <= 500 ? best : best.substring(0, 500);
    }

    private static Long ms(long t0) {
        return (System.nanoTime() - t0) / 1_000_000;
    }
}
