package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.Result;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Máy chủ token U-Money giả chạy bằng HttpServer của JDK — không cần mạng ngoài, không đụng ví thật. */
class UMoneyRestClientTest {

    private final UMoneyRestClient client = new UMoneyRestClient();

    private static Target target(String baseUrl) {
        return new Target(baseUrl, "/ewallet/token", "uc-client", "s3c:r&t", "uc_partner", "p@ss w=1&x",
                Duration.ofSeconds(3), Duration.ofSeconds(3));
    }

    private record Fake(HttpServer server, AtomicReference<String> method, AtomicReference<String> path,
                        AtomicReference<String> auth, AtomicReference<String> contentType,
                        AtomicReference<String> body) implements AutoCloseable {

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static Fake fake(int status, String response) throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            method.set(ex.getRequestMethod());
            path.set(ex.getRequestURI().toString());
            auth.set(ex.getRequestHeaders().getFirst("Authorization"));
            contentType.set(ex.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] res = response.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
            ex.sendResponseHeaders(status, res.length);
            ex.getResponseBody().write(res);
            ex.close();
        });
        server.start();
        return new Fake(server, method, path, auth, contentType, body);
    }

    @Test
    @DisplayName("lấy token: POST form grant_type=password, client id / secret bằng HTTP Basic; OK không lộ token")
    void tokenOk() throws Exception {
        try (Fake f = fake(200, "{\"access_token\":\"eyJ-SECRET-TOKEN\",\"token_type\":\"bearer\",\"expires_in\":3599,"
                + "\"scope\":\"read write\"}")) {
            Result r = client.authenticate(target(f.baseUrl()));

            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.detail()).isEqualTo("Lấy token thành công (token_type=bearer, expires_in=3599 s)")
                    .doesNotContain("eyJ");
            assertThat(r.latencyMs()).isNotNull();
            assertThat(f.method().get()).isEqualTo("POST");
            assertThat(f.path().get()).isEqualTo("/ewallet/token");
            assertThat(f.contentType().get()).startsWith("application/x-www-form-urlencoded");
            assertThat(new String(Base64.getDecoder().decode(f.auth().get().substring("Basic ".length())),
                    StandardCharsets.UTF_8)).isEqualTo("uc-client:s3c:r&t");
            assertThat(f.body().get()).isEqualTo("grant_type=password&username=uc_partner&password=p%40ss+w%3D1%26x");
        }
    }

    @Test
    @DisplayName("token bọc trong data → vẫn nhận ra")
    void wrappedToken() {
        Result r = UMoneyRestClient.interpret(200, "{\"code\":\"00\",\"data\":{\"accessToken\":\"abc\"}}", 3);
        assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
        assertThat(r.detail()).isEqualTo("Lấy token thành công");
    }

    @Test
    @DisplayName("401 sai client → AUTH_FAILED kèm error / error_description")
    void badClient() throws Exception {
        try (Fake f = fake(401, "{\"error\":\"unauthorized\",\"error_description\":\"Bad client credentials\"}")) {
            Result r = client.authenticate(target(f.baseUrl()));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(r.detail()).isEqualTo("HTTP 401: unauthorized — Bad client credentials");
        }
    }

    @Test
    @DisplayName("400 invalid_grant (sai tài khoản đối tác) → AUTH_FAILED; 400 lỗi khác → REJECTED")
    void badGrant() {
        assertThat(UMoneyRestClient.interpret(400, "{\"error\":\"invalid_grant\",\"error_description\":\"Bad credentials\"}", 1)
                .code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        Result other = UMoneyRestClient.interpret(400, "{\"error\":\"unsupported_grant_type\"}", 1);
        assertThat(other.code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(other.detail()).isEqualTo("HTTP 400: unsupported_grant_type");
    }

    @Test
    @DisplayName("200 không có token → PROTOCOL_ERROR kèm message; 200 không phải JSON → PROTOCOL_ERROR")
    void noToken() {
        Result r = UMoneyRestClient.interpret(200, "{\"code\":\"99\",\"message\":\"System busy\"}", 1);
        assertThat(r.code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(r.detail()).isEqualTo("HTTP 200 nhưng phản hồi không có access_token: System busy");
        assertThat(UMoneyRestClient.interpret(200, "<html>login</html>", 1).code())
                .isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(UMoneyRestClient.interpret(200, "{\"error\":\"invalid_client\"}", 1).code())
                .isEqualTo(ConnectionTestCode.AUTH_FAILED);
    }

    @Test
    @DisplayName("HTTP 500 không phải JSON → REJECTED")
    void serverError() throws Exception {
        try (Fake f = fake(500, "Internal Server Error")) {
            Result r = client.authenticate(target(f.baseUrl()));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.REJECTED);
            assertThat(r.detail()).isEqualTo("HTTP 500");
        }
    }

    @Test
    @DisplayName("cổng đóng → REFUSED")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        Result r = client.authenticate(target("http://127.0.0.1:" + port));
        assertThat(r.code()).isEqualTo(ConnectionTestCode.REFUSED);
    }

    @Test
    @DisplayName("địa chỉ sai cú pháp → ERROR, không ném ngoại lệ")
    void badUrl() {
        Result r = client.authenticate(target("http://bad host"));
        assertThat(r.code()).isEqualTo(ConnectionTestCode.ERROR);
        assertThat(r.detail()).startsWith("Cấu hình không hợp lệ");
    }
}
