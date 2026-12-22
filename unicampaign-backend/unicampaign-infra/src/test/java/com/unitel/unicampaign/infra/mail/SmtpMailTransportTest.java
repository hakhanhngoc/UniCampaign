package com.unitel.unicampaign.infra.mail;

import com.unitel.unicampaign.domain.mail.MailSecurity;
import com.unitel.unicampaign.domain.mail.MailTransport;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import org.junit.jupiter.api.AfterEach;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.infra.audit.RecordingSink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Máy chủ SMTP giả bằng ServerSocket — test không bao giờ gửi tới máy chủ mail thật. */
class SmtpMailTransportTest {

    /** Máy chủ SMTP tối giản: EHLO / AUTH PLAIN|LOGIN / MAIL / RCPT / DATA / QUIT, ghi lại lệnh và nội dung thư. */
    static final class FakeSmtp implements AutoCloseable {
        final ServerSocket server;
        final Thread thread;
        final List<String> commands = Collections.synchronizedList(new ArrayList<>());
        final StringBuilder data = new StringBuilder();
        volatile String authReply = "235 2.7.0 Authentication successful";
        volatile String rcptReply = "250 2.1.5 Ok";
        volatile boolean silent;

        FakeSmtp() throws IOException {
            server = new ServerSocket(0);
            thread = new Thread(this::serve, "fake-smtp");
            thread.setDaemon(true);
            thread.start();
        }

        int port() {
            return server.getLocalPort();
        }

        private void serve() {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    handle(s);
                } catch (IOException e) {
                    return;
                }
            }
        }

        private void handle(Socket s) throws IOException {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            OutputStream out = s.getOutputStream();
            if (silent) {
                // không chào: client phải hết thời gian chờ
                in.readLine();
                return;
            }
            send(out, "220 fake.smtp ESMTP");
            String line;
            while ((line = in.readLine()) != null) {
                commands.add(line);
                String up = line.toUpperCase();
                if (up.startsWith("EHLO")) {
                    send(out, "250-fake.smtp\r\n250-AUTH PLAIN LOGIN\r\n250 8BITMIME");
                } else if (up.startsWith("AUTH PLAIN")) {
                    String arg = line.length() > 10 ? line.substring(10).trim() : "";
                    if (arg.isEmpty()) {
                        send(out, "334 ");
                        arg = in.readLine();
                    }
                    commands.add("PLAIN:" + new String(Base64.getDecoder().decode(arg), StandardCharsets.UTF_8));
                    send(out, authReply);
                } else if (up.startsWith("AUTH LOGIN")) {
                    send(out, "334 VXNlcm5hbWU6");
                    String u = new String(Base64.getDecoder().decode(in.readLine()), StandardCharsets.UTF_8);
                    send(out, "334 UGFzc3dvcmQ6");
                    String p = new String(Base64.getDecoder().decode(in.readLine()), StandardCharsets.UTF_8);
                    commands.add("PLAIN:\u0000" + u + "\u0000" + p);
                    send(out, authReply);
                } else if (up.startsWith("MAIL FROM")) {
                    send(out, "250 2.1.0 Ok");
                } else if (up.startsWith("RCPT TO")) {
                    send(out, rcptReply);
                } else if (up.equals("DATA")) {
                    send(out, "354 End data with <CR><LF>.<CR><LF>");
                    String d;
                    while ((d = in.readLine()) != null && !d.equals(".")) {
                        synchronized (data) {
                            data.append(d).append('\n');
                        }
                    }
                    send(out, "250 2.0.0 Ok: queued");
                } else if (up.equals("QUIT")) {
                    send(out, "221 2.0.0 Bye");
                    return;
                } else if (up.equals("RSET") || up.equals("NOOP")) {
                    send(out, "250 2.0.0 Ok");
                } else {
                    send(out, "502 5.5.2 Command not recognized");
                }
            }
        }

        private static void send(OutputStream out, String reply) throws IOException {
            out.write((reply + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        String data() {
            synchronized (data) {
                return data.toString();
            }
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }

    final SmtpMailTransport transport = new SmtpMailTransport();
    final RecordingSink sink = new RecordingSink();

    {
        transport.setExternalCallSink(sink);
    }
    FakeSmtp smtp;

    @AfterEach
    void tearDown() throws IOException {
        if (smtp != null) {
            smtp.close();
        }
    }

    private MailTransport.Server server(String username, String password) {
        return new MailTransport.Server("127.0.0.1", smtp.port(), MailSecurity.NONE, username, password, Duration.ofSeconds(3));
    }

    private static MailTransport.Message message(String... to) {
        return new MailTransport.Message("noreply@unitel.com.la", "UniCampaign", List.of(to),
                "[UniCampaign] CP00024 – Test 3: 12 tin gửi lỗi", "Chiến dịch có 12 tin gửi lỗi.\nNguyên nhân chính: TIMEOUT");
    }

    @Test
    @DisplayName("gửi thư: đăng nhập, gửi tới mọi người nhận, tiêu đề / nội dung tiếng Việt giữ nguyên UTF-8")
    void sends() throws Exception {
        smtp = new FakeSmtp();
        MailTransport.Result r = transport.send(server("mailer", "s3cret"), message("a@unitel.la", "b@unitel.la"));

        assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
        assertThat(smtp.commands).anyMatch(c -> c.equals("PLAIN:\u0000mailer\u0000s3cret"));
        assertThat(smtp.commands).anyMatch(c -> c.startsWith("MAIL FROM:<noreply@unitel.com.la>"));
        assertThat(smtp.commands).anyMatch(c -> c.startsWith("RCPT TO:<a@unitel.la>"));
        assertThat(smtp.commands).anyMatch(c -> c.startsWith("RCPT TO:<b@unitel.la>"));
        String data = smtp.data();
        assertThat(data).contains("Subject: =?UTF-8?");
        assertThat(data).contains("charset=UTF-8");
        // tiêu đề dài bị gập thành nhiều dòng (dòng tiếp theo bắt đầu bằng khoảng trắng)
        StringBuilder subject = new StringBuilder();
        boolean in = false;
        for (String l : data.lines().toList()) {
            if (l.startsWith("Subject: ")) {
                subject.append(l.substring(9));
                in = true;
            } else if (in && (l.startsWith(" ") || l.startsWith("\t"))) {
                subject.append(l);
            } else {
                in = false;
            }
        }
        String decoded = jakarta.mail.internet.MimeUtility.decodeText(jakarta.mail.internet.MimeUtility.unfold(subject.toString()));
        assertThat(decoded).isEqualTo("[UniCampaign] CP00024 – Test 3: 12 tin gửi lỗi");

        // nhật ký gọi ngoài: thư MIME đúng như gửi + toàn bộ hội thoại SMTP (kể cả AUTH) làm response
        ExternalCallRecord rec = sink.only();
        assertThat(rec.system()).isEqualTo(ExternalSystem.SMTP);
        assertThat(rec.operation()).isEqualTo("send");
        assertThat(rec.requestBody()).contains("Subject: =?UTF-8?").contains("To: a@unitel.la, b@unitel.la");
        assertThat(rec.responseBody()).contains("MAIL FROM:<noreply@unitel.com.la>").contains("RCPT TO:<b@unitel.la>")
                .contains("AUTH PLAIN").contains("250");
        assertThat(rec.error()).isNull();
    }

    @Test
    @DisplayName("không có tài khoản → không gửi AUTH")
    void noAuth() throws Exception {
        smtp = new FakeSmtp();
        MailTransport.Result r = transport.send(server(null, null), message("a@unitel.la"));
        assertThat(r.ok()).isTrue();
        assertThat(smtp.commands).noneMatch(c -> c.startsWith("AUTH"));
    }

    @Test
    @DisplayName("kiểm tra kết nối: đăng nhập được → OK; sai mật khẩu (535) → AUTH_FAILED; không gửi thư")
    void testConnection() throws Exception {
        smtp = new FakeSmtp();
        assertThat(transport.test(server("mailer", "s3cret")).code()).isEqualTo(ConnectionTestCode.OK);
        smtp.authReply = "535 5.7.8 Authentication credentials invalid";
        assertThat(transport.test(server("mailer", "wrong")).code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        assertThat(smtp.commands).noneMatch(c -> c.startsWith("MAIL FROM"));
    }

    @Test
    @DisplayName("máy chủ từ chối người nhận (550) → REJECTED")
    void recipientRejected() throws Exception {
        smtp = new FakeSmtp();
        smtp.rcptReply = "550 5.1.1 User unknown";
        MailTransport.Result r = transport.send(server(null, null), message("ghost@unitel.la"));
        assertThat(r.code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(r.detail()).contains("550");
    }

    @Test
    @DisplayName("cổng đóng → REFUSED; máy chủ im lặng → TIMEOUT")
    void networkErrors() throws Exception {
        int closed;
        try (ServerSocket s = new ServerSocket(0)) {
            closed = s.getLocalPort();
        }
        MailTransport.Server refused = new MailTransport.Server("127.0.0.1", closed, MailSecurity.NONE, null, null,
                Duration.ofSeconds(2));
        assertThat(transport.test(refused).code()).isEqualTo(ConnectionTestCode.REFUSED);

        smtp = new FakeSmtp();
        smtp.silent = true;
        MailTransport.Server silent = new MailTransport.Server("127.0.0.1", smtp.port(), MailSecurity.NONE, null, null,
                Duration.ofSeconds(1));
        assertThat(transport.test(silent).code()).isEqualTo(ConnectionTestCode.TIMEOUT);
    }

    @Test
    @DisplayName("STARTTLS bắt buộc mà máy chủ không hỗ trợ → lỗi, không gửi thư không mã hoá")
    void starttlsRequired() throws Exception {
        smtp = new FakeSmtp();
        MailTransport.Server tls = new MailTransport.Server("127.0.0.1", smtp.port(), MailSecurity.STARTTLS, null, null,
                Duration.ofSeconds(3));
        MailTransport.Result r = transport.send(tls, message("a@unitel.la"));
        assertThat(r.ok()).isFalse();
        assertThat(smtp.commands).noneMatch(c -> c.startsWith("MAIL FROM"));
    }
}
