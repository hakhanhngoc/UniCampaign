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

/** Graph API giả bằng HttpServer của JDK trên localhost — không bao giờ gọi Meta thật. */
class WhatsAppCloudProbeTest {

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws java.io.IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    @Test
    @DisplayName("200 → OK, gửi Bearer token tới /{version}/{phoneNumberId}, detail = tên đã xác minh + số hiển thị")
    void ok() throws Exception {
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            auth.set(ex.getRequestHeaders().getFirst("Authorization"));
            path.set(ex.getRequestURI().toString());
            respond(ex, 200, "{\"verified_name\":\"Unitel\",\"display_phone_number\":\"+856 20 5555 0000\",\"id\":\"1234\"}");
        });
        server.start();
        try {
            WhatsAppCloudProbe probe = new WhatsAppCloudProbe(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/", Duration.ofSeconds(3));
            Result r = probe.probe(new Target("v23.0", "1234", "EAAtoken"));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.detail()).isEqualTo("Unitel (+856 20 5555 0000)");
            assertThat(auth.get()).isEqualTo("Bearer EAAtoken");
            assertThat(path.get()).isEqualTo("/v23.0/1234?fields=display_phone_number,verified_name");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Token sai / hết hạn (code 190) → AUTH_FAILED; id không tồn tại (code 100) → REJECTED")
    void graphErrors() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v23.0/1", ex -> respond(ex, 401,
                "{\"error\":{\"message\":\"Error validating access token\",\"type\":\"OAuthException\",\"code\":190}}"));
        server.createContext("/v23.0/2", ex -> respond(ex, 400,
                "{\"error\":{\"message\":\"Unsupported get request\",\"type\":\"GraphMethodException\",\"code\":100}}"));
        server.start();
        try {
            WhatsAppCloudProbe probe = new WhatsAppCloudProbe(
                    "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(3));
            Result bad = probe.probe(new Target("v23.0", "1", "x"));
            assertThat(bad.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(bad.detail()).contains("code=190").contains("Error validating access token");
            Result missing = probe.probe(new Target("v23.0", "2", "x"));
            assertThat(missing.code()).isEqualTo(ConnectionTestCode.REJECTED);
            assertThat(missing.detail()).startsWith("HTTP 400, code=100");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Phản hồi không phải JSON → PROTOCOL_ERROR; thiếu quyền (code 10) → AUTH_FAILED")
    void interpret() {
        assertThat(WhatsAppCloudProbe.interpret(200, "<html>proxy</html>", 5).code())
                .isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(WhatsAppCloudProbe.interpret(502, "", 5).code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(WhatsAppCloudProbe.interpret(403, "{\"error\":{\"message\":\"no perm\",\"code\":10}}", 5).code())
                .isEqualTo(ConnectionTestCode.AUTH_FAILED);
        assertThat(WhatsAppCloudProbe.interpret(500, "{\"error\":{\"message\":\"boom\",\"code\":2}}", 5).code())
                .isEqualTo(ConnectionTestCode.REJECTED);
    }

    @Test
    @DisplayName("Port đóng → REFUSED")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        WhatsAppCloudProbe probe = new WhatsAppCloudProbe("http://127.0.0.1:" + port, Duration.ofSeconds(3));
        assertThat(probe.probe(new Target("v23.0", "1", "x")).code()).isEqualTo(ConnectionTestCode.REFUSED);
    }

    @Test
    @DisplayName("toString của Target không lộ access token")
    void targetHidesToken() {
        assertThat(new Target("v23.0", "1234", "EAAsecret").toString()).doesNotContain("EAAsecret");
    }
}
