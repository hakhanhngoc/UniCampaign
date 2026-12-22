package com.unitel.unicampaign.infra.mail;

import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.mail.MailSecurity;
import com.unitel.unicampaign.domain.mail.MailTransport;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.infra.audit.CallRecording;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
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

    private ExternalCallSink calls = ExternalCallSink.NOOP;

    /** Nhật ký request / response nguyên văn (V30); test dựng bằng {@code new} thì không ghi. */
    @Autowired(required = false)
    public void setExternalCallSink(ExternalCallSink calls) {
        this.calls = calls == null ? ExternalCallSink.NOOP : calls;
    }

    @Override
    public Result test(Server server) {
        long t0 = System.nanoTime();
        CallRecording call = CallRecording.start(calls, ExternalSystem.SMTP, "testConnection");
        ByteArrayOutputStream transcript = new ByteArrayOutputStream();
        try {
            JavaMailSenderImpl sender = sender(server);
            call.request("SMTP", url(server), null, null);
            debugTo(sender, transcript);
            sender.testConnection();
            return new Result(ConnectionTestCode.OK, "Kết nối " + server.host() + ":" + server.port()
                    + (server.username() == null ? "" : " và đăng nhập") + " thành công", ms(t0));
        } catch (MessagingException e) {
            call.failed(e);
            return classify(e, t0);
        } catch (RuntimeException e) {
            call.failed(e);
            return classify(e, t0);
        } finally {
            call.responseBody(transcript.toString(StandardCharsets.UTF_8)).finish();
        }
    }

    @Override
    public Result send(Server server, Message message) {
        long t0 = System.nanoTime();
        if (message.to() == null || message.to().isEmpty()) {
            return new Result(ConnectionTestCode.ERROR, "Không có người nhận", null);
        }
        CallRecording call = CallRecording.start(calls, ExternalSystem.SMTP, "send");
        ByteArrayOutputStream transcript = new ByteArrayOutputStream();
        try {
            JavaMailSenderImpl sender = sender(server);
            debugTo(sender, transcript);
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
            mime.saveChanges();
            call.request("SMTP", url(server), null, raw(mime));
            sender.send(mime);
            return new Result(ConnectionTestCode.OK, "Đã gửi tới " + String.join(", ", message.to()), ms(t0));
        } catch (MessagingException | UnsupportedEncodingException e) {
            call.failed(e);
            return classify(e, t0);
        } catch (RuntimeException e) {
            call.failed(e);
            return classify(e, t0);
        } finally {
            call.responseBody(transcript.toString(StandardCharsets.UTF_8)).finish();
        }
    }

    /**
     * Bật debug của Jakarta Mail vào {@code out}: đó là toàn bộ hội thoại SMTP nguyên văn (lệnh client gửi + dòng
     * server trả, kể cả AUTH và DATA) — ghi làm "response" của nhật ký gọi ngoài.
     */
    private static void debugTo(JavaMailSenderImpl sender, ByteArrayOutputStream out) {
        Session session = sender.getSession();
        session.setDebugOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        session.setDebug(true);
    }

    /** Thư MIME đúng như gửi đi (header + thân đã mã hoá). */
    private static String raw(MimeMessage mime) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            mime.writeTo(b);
            return b.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static String url(Server s) {
        return (s.security() == MailSecurity.SSL ? "smtps://" : "smtp://") + s.host() + ":" + s.port()
                + (s.security() == MailSecurity.STARTTLS ? " (STARTTLS)" : "");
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
