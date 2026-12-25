package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.SendResult;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.Target;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.Template;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.TemplateMessage;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.TemplatePage;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.TextMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** ADA giả chạy bằng HttpServer của JDK — không gọi ADA thật. */
class AdaWhatsAppClientTest {

    /** Một request ADA giả nhận: "METHOD /path?query" + Authorization + thân. */
    record Seen(String line, String auth, String body) {
    }

    /** ADA giả: {@code handler} trả [mã HTTP, thân] theo request. */
    static final class Fake implements AutoCloseable {
        final HttpServer server;
        final List<Seen> seen = new CopyOnWriteArrayList<>();

        Fake(Function<Seen, Object[]> handler) throws IOException {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", ex -> respond(ex, handler));
            server.start();
        }

        private void respond(HttpExchange ex, Function<Seen, Object[]> handler) throws IOException {
            Seen s = new Seen(ex.getRequestMethod() + " " + ex.getRequestURI(), ex.getRequestHeaders().getFirst("Authorization"),
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            seen.add(s);
            Object[] r = handler.apply(s);
            byte[] b = ((String) r[1]).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders((Integer) r[0], b.length);
            ex.getResponseBody().write(b);
            ex.close();
        }

        Target target() {
            return new Target("http://127.0.0.1:" + server.getAddress().getPort() + "/prod/", "ops@example.com", "pw", "8562094068888");
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    static final String LOGIN_OK = "{\"status\":200,\"errorCode\":0,\"message\":\"Success\",\"data\":{\"token\":\"tok-1\"}}";
    static final String SEND_OK = "{\"status\":200,\"errorCode\":0,\"message\":\"Success\",\"data\":[\"63684fe8-a93a-491e-a6f4-b20e5152500e\"]}";

    static Object[] ok(String body) {
        return new Object[] {200, body};
    }

    @Test
    @DisplayName("gửi tin văn bản: POST /message type=text đúng khuôn tài liệu (tin không template, channel FLOW); ADA nhận → OK kèm mã tin")
    void sendsText() throws Exception {
        try (Fake f = new Fake(s -> s.line().endsWith("/user/login") ? ok(LOGIN_OK) : ok(SEND_OK))) {
            SendResult r = new AdaWhatsAppClient(Duration.ofSeconds(3)).sendText(f.target(),
                    new TextMessage("8562055551234", "Xin chào \"Unitel\"\nDòng 2"));

            assertThat(r.ok()).isTrue();
            assertThat(r.messageId()).isEqualTo("63684fe8-a93a-491e-a6f4-b20e5152500e");
            assertThat(f.seen).extracting(Seen::line).containsExactly("POST /prod/user/login", "POST /prod/message");
            assertThat(f.seen.get(1).auth()).isEqualTo("Bearer tok-1");
            assertThat(f.seen.get(1).body()).isEqualTo("{\"platform\":\"WA\",\"from\":\"8562094068888\",\"to\":\"8562055551234\","
                    + "\"type\":\"text\",\"text\":\"Xin chào \\\"Unitel\\\"\\nDòng 2\",\"channel\":\"FLOW\"}");
        }
    }

    @Test
    @DisplayName("gửi template: đăng nhập rồi POST /message đúng khuôn tài liệu (Bearer token, header ảnh, templateButton); ADA nhận → OK kèm mã tin; token dùng lại cho lần sau")
    void sendsTemplateAndReusesToken() throws Exception {
        try (Fake f = new Fake(s -> s.line().endsWith("/user/login") ? ok(LOGIN_OK) : ok(SEND_OK))) {
            List<ExternalCallRecord> calls = new CopyOnWriteArrayList<>();
            AdaWhatsAppClient client = new AdaWhatsAppClient(Duration.ofSeconds(3));
            client.setExternalCallSink(calls::add);
            TemplateMessage m = new TemplateMessage("8562055551234", "promo_v1", "lo", List.of("Anna", "5GB"), "VIDEO",
                    "https://cdn.la/v.mp4", List.of("ABC"));

            SendResult r = client.sendTemplate(f.target(), m);
            client.sendTemplate(f.target(), m);

            assertThat(r.ok()).isTrue();
            assertThat(r.messageId()).isEqualTo("63684fe8-a93a-491e-a6f4-b20e5152500e");
            assertThat(f.seen).extracting(Seen::line).containsExactly("POST /prod/user/login", "POST /prod/message", "POST /prod/message");
            assertThat(f.seen.get(0).body()).isEqualTo("{\"email\":\"ops@example.com\",\"password\":\"pw\"}");
            assertThat(f.seen.get(1).auth()).isEqualTo("Bearer tok-1");
            assertThat(f.seen.get(1).body()).isEqualTo("{\"platform\":\"WA\",\"from\":\"8562094068888\",\"to\":\"8562055551234\","
                    + "\"type\":\"template\",\"templateName\":\"promo_v1\",\"templateLang\":\"lo\",\"templateData\":[\"Anna\",\"5GB\"],"
                    + "\"headerType\":\"image\",\"header\":\"https://cdn.la/v.mp4\",\"templateButton\":[[\"ABC\"]]}");
            assertThat(calls).extracting(ExternalCallRecord::operation).containsExactly("user/login", "message", "message");
        }
    }

    @Test
    @DisplayName("token bị từ chối (errorCode 10002) → đăng nhập lại và gửi lại đúng một lần")
    void relogsInOnInvalidToken() throws Exception {
        AtomicInteger logins = new AtomicInteger();
        AtomicInteger sends = new AtomicInteger();
        try (Fake f = new Fake(s -> {
            if (s.line().endsWith("/user/login")) {
                return ok("{\"status\":200,\"errorCode\":0,\"data\":{\"token\":\"tok-" + logins.incrementAndGet() + "\"}}");
            }
            return sends.incrementAndGet() == 1
                    ? new Object[] {400, "{\"status\":400,\"errorCode\":10002,\"message\":\"Invalid access token : signature is invalid\"}"}
                    : ok(SEND_OK);
        })) {
            SendResult r = new AdaWhatsAppClient(Duration.ofSeconds(3)).sendTemplate(f.target(),
                    new TemplateMessage("8562055551234", "promo", "en", List.of(), null, null, List.of()));
            assertThat(r.ok()).isTrue();
            assertThat(f.seen).extracting(Seen::auth).containsExactly(null, "Bearer tok-1", null, "Bearer tok-2");
        }
    }

    @Test
    @DisplayName("token hết hạn sau 23 giờ → đăng nhập lại")
    void tokenExpires() throws Exception {
        Instant[] now = {Instant.parse("2026-12-23T00:00:00Z")};
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now[0]; }
        };
        try (Fake f = new Fake(s -> s.line().endsWith("/user/login") ? ok(LOGIN_OK) : ok(SEND_OK))) {
            AdaWhatsAppClient client = new AdaWhatsAppClient(Duration.ofSeconds(3), clock);
            TemplateMessage m = new TemplateMessage("856", "t", "en", List.of(), null, null, List.of());
            client.sendTemplate(f.target(), m);
            now[0] = now[0].plus(Duration.ofHours(23));
            client.sendTemplate(f.target(), m);
            assertThat(f.seen).extracting(Seen::line).filteredOn(l -> l.endsWith("/user/login")).hasSize(2);
        }
    }

    @Test
    @DisplayName("ADA từ chối: 11201 template chưa có → REJECTED kèm giải thích; sai đăng nhập → AUTH_FAILED, không gọi /message")
    void rejections() throws Exception {
        try (Fake f = new Fake(s -> s.line().endsWith("/user/login") ? ok(LOGIN_OK)
                : new Object[] {400, "{\"status\":400,\"errorCode\":11201,\"message\":\"Template not exist\"}"})) {
            SendResult r = new AdaWhatsAppClient(Duration.ofSeconds(3)).sendTemplate(f.target(),
                    new TemplateMessage("856", "missing", "en", List.of(), null, null, List.of()));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.REJECTED);
            assertThat(r.errorCode()).isEqualTo(11201);
            assertThat(r.detail()).isEqualTo("HTTP 400, errorCode=11201: Template not exist (template chưa có hoặc Meta đang duyệt)");
        }
        try (Fake f = new Fake(s -> new Object[] {400, "{\"status\":400,\"errorCode\":10001,\"message\":\"Invalid email or password\"}"})) {
            SendResult r = new AdaWhatsAppClient(Duration.ofSeconds(3)).sendTemplate(f.target(),
                    new TemplateMessage("856", "t", "en", List.of(), null, null, List.of()));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(r.detail()).contains("Invalid email or password");
            assertThat(f.seen).hasSize(1);
        }
    }

    @Test
    @DisplayName("lỗi mạng: cổng đóng → REFUSED (bộ máy gửi lại được)")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        SendResult r = new AdaWhatsAppClient(Duration.ofSeconds(2)).sendTemplate(
                new Target("http://127.0.0.1:" + port + "/prod", "e@x.la", "pw", "856"),
                new TemplateMessage("856", "t", "en", List.of(), null, null, List.of()));
        assertThat(r.code()).isEqualTo(ConnectionTestCode.REFUSED);
    }

    @Test
    @DisplayName("danh sách template: GET /template?pageNo=N, đọc tên / ngôn ngữ / trạng thái / header / số tham số thân và nút")
    void templates() throws Exception {
        String page = "{\"status\":200,\"message\":\"Success\",\"data\":[{\"id\":\"b5b2\",\"wabaId\":\"2167\",\"name\":\"promo_v1\","
                + "\"content\":\"Hi {{1}}\\n\\nYour {{2}} gift\",\"body\":\"Hi {{1}}\\n\\nYour {{2}} gift\","
                + "\"header\":\"https://x/y\",\"headerType\":\"IMAGE\",\"footer\":\"\",\"status\":\"APPROVED\",\"category\":\"MARKETING\","
                + "\"language\":\"lo\",\"buttons\":[{\"type\":\"URL\",\"text\":\"Mở\",\"url\":\"https://u.la/{{1}}\"},"
                + "{\"type\":\"QUICK_REPLY\",\"text\":\"Dừng\"}],\"bodyParameters\":[\"Customer\",\"dw\"]}],"
                + "\"pageNo\":2,\"pageSize\":10,\"pageTotal\":3,\"totalRecord\":21}";
        try (Fake f = new Fake(s -> s.line().endsWith("/user/login") ? ok(LOGIN_OK) : ok(page))) {
            TemplatePage p = new AdaWhatsAppClient(Duration.ofSeconds(3)).templates(f.target(), 2);
            assertThat(f.seen.get(1).line()).isEqualTo("GET /prod/template?pageNo=2");
            assertThat(p.ok()).isTrue();
            assertThat(p.pageTotal()).isEqualTo(3);
            Template t = p.templates().get(0);
            assertThat(t.name()).isEqualTo("promo_v1");
            assertThat(t.language()).isEqualTo("lo");
            assertThat(t.status()).isEqualTo("APPROVED");
            assertThat(t.headerType()).isEqualTo("IMAGE");
            assertThat(t.footer()).isNull();
            assertThat(t.bodyParams()).isEqualTo(2);
            assertThat(t.buttonParams()).isEqualTo(1);
            assertThat(t.buttons()).containsExactly("Mở", "Dừng");
            assertThat(t.bodyExamples()).containsExactly("Customer", "dw");
        }
        assertThat(AdaWhatsAppClient.countParams("no params")).isZero();
        assertThat(AdaWhatsAppClient.adaHeaderType("document")).isEqualTo("document");
        assertThat(AdaWhatsAppClient.adaHeaderType("LOCATION")).isNull();
    }
}
