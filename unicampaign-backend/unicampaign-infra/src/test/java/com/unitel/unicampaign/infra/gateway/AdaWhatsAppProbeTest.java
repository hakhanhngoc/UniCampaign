package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.settings.ConnectionProbe.Result;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.WhatsAppProbe.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** ADA giả chạy bằng HttpServer của JDK — không gọi ADA thật. */
class AdaWhatsAppProbeTest {

    private final AdaWhatsAppProbe probe = new AdaWhatsAppProbe(Duration.ofSeconds(3));

    private record Fake(HttpServer server, AtomicReference<String> request) implements AutoCloseable {

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/prod/";
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static Fake fake(int status, String response) throws Exception {
        AtomicReference<String> request = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            request.set(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + ex.getRequestHeaders().getFirst("Content-Type")
                    + " " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] res = response.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(status, res.length);
            ex.getResponseBody().write(res);
            ex.close();
        });
        server.start();
        return new Fake(server, request);
    }

    @Test
    @DisplayName("đăng nhập thành công: POST {apiUrl}/user/login JSON email + mật khẩu; có token → OK, chi tiết không lộ token")
    void loginOk() throws Exception {
        try (Fake f = fake(200, "{\"status\":200,\"errorCode\":0,\"message\":\"Success\",\"data\":{\"token\":\"eyJsecret\"}}")) {
            Result r = probe.probe(new Target(f.url(), "ops@example.com", "p\"w"));

            assertThat(f.request().get()).isEqualTo("POST /prod/user/login application/json "
                    + "{\"email\":\"ops@example.com\",\"password\":\"p\\\"w\"}");
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.detail()).contains("đã nhận token").doesNotContain("eyJsecret");
        }
    }

    @Test
    @DisplayName("sai tài khoản: 4xx hoặc 200 kèm errorCode khác 0 → AUTH_FAILED kèm message của ADA")
    void authFailed() throws Exception {
        try (Fake f = fake(400, "{\"status\":400,\"errorCode\":10001,\"message\":\"Invalid email or password\"}")) {
            Result r = probe.probe(new Target(f.url(), "ops@example.com", "bad"));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(r.detail()).isEqualTo("HTTP 400, errorCode=10001: Invalid email or password");
        }
        Result r200 = AdaWhatsAppProbe.interpret(200, "{\"status\":400,\"errorCode\":10002,\"message\":\"Invalid access token\"}", 1);
        assertThat(r200.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
    }

    @Test
    @DisplayName("200 không có token vẫn OK (tài liệu không nêu khuôn phản hồi); 200 không phải JSON → PROTOCOL_ERROR; 5xx → REJECTED")
    void otherResponses() {
        assertThat(AdaWhatsAppProbe.interpret(200, "{\"message\":\"ok\"}", 1).detail()).contains("không thấy trường token");
        assertThat(AdaWhatsAppProbe.interpret(200, "{\"accessToken\":\"x\"}", 1).detail()).contains("đã nhận token");
        assertThat(AdaWhatsAppProbe.interpret(200, "<html/>", 1).code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        Result r503 = AdaWhatsAppProbe.interpret(503, "busy", 1);
        assertThat(r503.code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(r503.detail()).isEqualTo("HTTP 503");
    }

    @Test
    @DisplayName("đường dẫn đăng nhập: bỏ / thừa ở cuối địa chỉ gốc")
    void loginUrl() {
        assertThat(AdaWhatsAppProbe.loginUrl("https://h/prod")).isEqualTo("https://h/prod/user/login");
        assertThat(AdaWhatsAppProbe.loginUrl(" https://h/prod// ")).isEqualTo("https://h/prod/user/login");
    }

    @Test
    @DisplayName("cổng đóng → REFUSED; Target.toString không lộ mật khẩu")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        Target t = new Target("http://127.0.0.1:" + port + "/prod", "ops@example.com", "secret");
        assertThat(probe.probe(t).code()).isEqualTo(ConnectionTestCode.REFUSED);
        assertThat(t.toString()).doesNotContain("secret");
    }
}
