package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.CreditRequest;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.CreditResult;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.CreditStatus;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.Result;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway.Target;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.infra.audit.RecordingSink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Máy chủ token U-Money giả chạy bằng HttpServer của JDK — không cần mạng ngoài, không đụng ví thật. */
class UMoneyRestClientTest {

    private final UMoneyRestClient client = new UMoneyRestClient();
    private final RecordingSink sink = new RecordingSink();

    {
        client.setExternalCallSink(sink);
    }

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

    // ───────────── Cộng tiền (creditAccount) ─────────────

    /** Một request creditAccount máy chủ giả nhận được. */
    private record CreditCall(String auth, String language, String body) {
    }

    /**
     * U-Money giả: /ewallet/token trả token "tok-1", "tok-2"… (hoặc tokenStatus lỗi), creditAccount trả lần lượt các
     * phản hồi trong {@code credits} ({status, body}); delayMs > 0 = chờ trước khi trả lời (giả hết thời gian chờ).
     */
    private record CreditFake(HttpServer server, AtomicInteger tokens, List<CreditCall> calls) implements AutoCloseable {

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static CreditFake creditFake(int tokenStatus, long delayMs, Object[]... credits) throws Exception {
        AtomicInteger tokens = new AtomicInteger();
        List<CreditCall> calls = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/ewallet/token", ex -> {
            ex.getRequestBody().readAllBytes();
            String res = tokenStatus == 200 ? "{\"access_token\":\"tok-" + tokens.incrementAndGet()
                    + "\",\"token_type\":\"bearer\",\"expires_in\":3599}" : "{\"error\":\"invalid_client\"}";
            reply(ex, tokenStatus, res);
        });
        server.createContext("/api/v1.0/partner/creditAccount", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int i = calls.size();
            calls.add(new CreditCall(ex.getRequestHeaders().getFirst("Authorization"),
                    ex.getRequestHeaders().getFirst("Accept-Language"), body));
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Object[] r = credits[Math.min(i, credits.length - 1)];
            reply(ex, (Integer) r[0], (String) r[1]);
        });
        server.start();
        return new CreditFake(server, tokens, calls);
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws java.io.IOException {
        byte[] res = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        ex.sendResponseHeaders(status, res.length);
        ex.getResponseBody().write(res);
        ex.close();
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final CreditRequest REQ = new CreditRequest("8562092483696", "PROMOTION_MYUNITEL", 10000,
            "3f6c1a52-8b1e-4c7a-9d0e-2a4b6c8d0e1f", "20261222103000", "Thử cộng tiền");
    private static final String OK_BODY = "{\"responseCode\":\"00\",\"message\":\"Success\",\"timestamp\":\"t\","
            + "\"transId\":\"UM-889\",\"transDate\":\"20261222103001\"}";

    @Test
    @DisplayName("cộng tiền: lấy token rồi POST JSON creditAccount với Bearer + Accept-Language; mã 00 → SUCCESS")
    void creditOk() throws Exception {
        try (CreditFake f = creditFake(200, 0, new Object[]{200, OK_BODY})) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "lo", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.SUCCESS);
            assertThat(r.merchantTransId()).isEqualTo(REQ.merchantTransId());
            assertThat(r.firstAttempt()).isNull();
            assertThat(r.httpStatus()).isEqualTo(200);
            assertThat(r.responseCode()).isEqualTo("00");
            assertThat(r.transId()).isEqualTo("UM-889");
            assertThat(r.transDate()).isEqualTo("20261222103001");
            assertThat(r.detail()).isEqualTo("Cộng tiền thành công: Success").doesNotContain("tok-");
            assertThat(f.calls()).hasSize(1);
            CreditCall c = f.calls().get(0);
            assertThat(c.auth()).isEqualTo("Bearer tok-1");
            assertThat(c.language()).isEqualTo("lo");
            assertThat(c.body()).isEqualTo("{\"phoneNumber\":\"8562092483696\",\"merchantService\":\"PROMOTION_MYUNITEL\","
                    + "\"amount\":10000,\"merchantTransId\":\"3f6c1a52-8b1e-4c7a-9d0e-2a4b6c8d0e1f\","
                    + "\"merchantTransDate\":\"20261222103000\",\"content\":\"Thử cộng tiền\"}");

            // nhật ký: 2 lần gọi (token, creditAccount), nguyên văn — kể cả client secret, mật khẩu, Bearer token
            assertThat(sink.records).extracting(ExternalCallRecord::operation).containsExactly("token", "creditAccount");
            ExternalCallRecord token = sink.records.get(0);
            assertThat(token.system()).isEqualTo(ExternalSystem.UMONEY);
            assertThat(token.requestHeaders()).contains("Authorization: Basic "
                    + java.util.Base64.getEncoder().encodeToString("uc-client:s3c:r&t".getBytes(StandardCharsets.UTF_8)));
            assertThat(token.requestBody()).contains("password=p%40ss+w%3D1%26x");
            assertThat(token.responseBody()).contains("\"access_token\":\"tok-1\"");
            ExternalCallRecord credit = sink.records.get(1);
            assertThat(credit.requestHeaders()).contains("Authorization: Bearer tok-1").contains("Accept-Language: lo");
            assertThat(credit.requestBody()).isEqualTo(c.body());
            assertThat(credit.responseStatus()).isEqualTo(200);
            assertThat(credit.responseBody()).isEqualTo(OK_BODY);
            assertThat(credit.responseHeaders()).contains("application/json;charset=UTF-8");
        }
    }

    @Test
    @DisplayName("token hết hạn (401 / 99998) → lấy token mới, gửi lại đúng 1 lần với merchantTransId mới")
    void creditTokenExpiredRetriesOnce() throws Exception {
        try (CreditFake f = creditFake(200, 0,
                new Object[]{401, "{\"responseCode\":\"99998\",\"message\":\"Invalid access token\"}"},
                new Object[]{200, OK_BODY})) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "en", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.SUCCESS);
            assertThat(f.tokens().get()).isEqualTo(2);
            assertThat(f.calls()).extracting(CreditCall::auth).containsExactly("Bearer tok-1", "Bearer tok-2");
            JsonNode first = JSON.readTree(f.calls().get(0).body());
            JsonNode second = JSON.readTree(f.calls().get(1).body());
            assertThat(first.get("merchantTransId").asText()).isEqualTo(REQ.merchantTransId());
            assertThat(second.get("merchantTransId").asText()).isNotEqualTo(REQ.merchantTransId())
                    .isEqualTo(r.merchantTransId());
            assertThat(r.firstAttempt().httpStatus()).isEqualTo(401);
        }
    }

    /**
     * U-Money giả theo hành vi thấy trên môi trường thật (23/12/2026): lưu mọi merchantTransId nhận được (kể cả lần bị
     * từ chối) và trả 10130 khi gặp lại; lần đầu cộng vào một số trả 99998 "service config not found", lần sau 00000.
     */
    private static CreditFake firstCreditFailsFake() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        AtomicInteger tokens = new AtomicInteger();
        List<CreditCall> calls = new CopyOnWriteArrayList<>();
        Set<String> seenIds = ConcurrentHashMap.newKeySet();
        Set<String> seenPhones = ConcurrentHashMap.newKeySet();
        server.createContext("/ewallet/token", ex -> {
            ex.getRequestBody().readAllBytes();
            reply(ex, 200, "{\"access_token\":\"tok-" + tokens.incrementAndGet() + "\",\"token_type\":\"bearer\"}");
        });
        server.createContext("/api/v1.0/partner/creditAccount", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(new CreditCall(ex.getRequestHeaders().getFirst("Authorization"),
                    ex.getRequestHeaders().getFirst("Accept-Language"), body));
            JsonNode req = JSON.readTree(body);
            if (!seenIds.add(req.get("merchantTransId").asText())) {
                reply(ex, 200, "{\"responseCode\":\"10130\",\"message\":\"Transaction Id duplicate\"}");
            } else if (seenPhones.add(req.get("phoneNumber").asText())) {
                reply(ex, 200, "{\"responseCode\":\"99998\",\"message\":\"service config not found\"}");
            } else {
                reply(ex, 200, "{\"responseCode\":\"00000\",\"message\":\"Transaction is successful\","
                        + "\"transId\":\"CN261223.0930.B22576\",\"transDate\":\"20261223093030\"}");
            }
        });
        server.start();
        return new CreditFake(server, tokens, calls);
    }

    @Test
    @DisplayName("lần đầu U-Money trả 99998 service config not found, lần sau 00000 → gửi lại với merchantTransId mới, SUCCESS")
    void creditFirstAttemptRejectedThenSucceeds() throws Exception {
        try (CreditFake f = firstCreditFailsFake()) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "en", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.SUCCESS);
            assertThat(r.responseCode()).isEqualTo("00000");
            assertThat(r.transId()).isEqualTo("CN261223.0930.B22576");
            assertThat(f.calls()).hasSize(2);
            JsonNode first = JSON.readTree(f.calls().get(0).body());
            JsonNode second = JSON.readTree(f.calls().get(1).body());
            // cùng số, số tiền, merchantService, nội dung; chỉ mã giao dịch khác
            assertThat(second.get("phoneNumber")).isEqualTo(first.get("phoneNumber"));
            assertThat(second.get("amount")).isEqualTo(first.get("amount"));
            assertThat(second.get("merchantService")).isEqualTo(first.get("merchantService"));
            assertThat(second.get("content")).isEqualTo(first.get("content"));
            assertThat(second.get("merchantTransId").asText()).isNotEqualTo(REQ.merchantTransId());
            assertThat(second.get("merchantTransDate").asText()).matches("\\d{14}");
            // kết quả: mã giao dịch của lần cuối + lần đầu bị từ chối
            assertThat(r.merchantTransId()).isEqualTo(second.get("merchantTransId").asText());
            assertThat(r.merchantTransDate()).isEqualTo(second.get("merchantTransDate").asText());
            assertThat(r.firstAttempt().merchantTransId()).isEqualTo(REQ.merchantTransId());
            assertThat(r.firstAttempt().merchantTransDate()).isEqualTo(REQ.merchantTransDate());
            assertThat(r.firstAttempt().responseCode()).isEqualTo("99998");
            assertThat(r.firstAttempt().message()).isEqualTo("service config not found");
            assertThat(r.detail()).contains("Lần 1 bị từ chối").contains("99998").contains("service config not found")
                    .contains("gửi lại với merchantTransId mới").contains("Cộng tiền thành công");
        }
    }

    @Test
    @DisplayName("lần gửi lại vẫn bị từ chối → FAILED, kết quả hiện cả lỗi lần đầu và lỗi lần gửi lại, không gọi lần thứ ba")
    void creditRetryAlsoRejected() throws Exception {
        try (CreditFake f = creditFake(200, 0,
                new Object[]{200, "{\"responseCode\":\"99998\",\"message\":\"service config not found\"}"},
                new Object[]{200, "{\"responseCode\":\"10119\",\"message\":\"ERROR - No data found\"}"})) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "en", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.FAILED);
            assertThat(r.responseCode()).isEqualTo("10119");
            assertThat(r.firstAttempt().responseCode()).isEqualTo("99998");
            assertThat(r.detail()).contains("service config not found").contains("No data found");
            assertThat(f.calls()).hasSize(2);
        }
    }

    @Test
    @DisplayName("token vẫn hết hạn sau lần gọi lại → FAILED, không gọi lần thứ ba")
    void creditTokenExpiredTwice() throws Exception {
        try (CreditFake f = creditFake(200, 0, new Object[]{401, "{\"error\":\"unauthorized\"}"})) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "lo", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.FAILED);
            assertThat(r.httpStatus()).isEqualTo(401);
            assertThat(f.calls()).hasSize(2);
        }
    }

    @Test
    @DisplayName("U-Money trả mã lỗi khác → FAILED kèm mã và message, không gọi lại")
    void creditRejected() throws Exception {
        try (CreditFake f = creditFake(200, 0,
                new Object[]{200, "{\"responseCode\":\"E0102\",\"message\":\"Insufficient merchant balance\"}"})) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "lo", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.FAILED);
            assertThat(r.responseCode()).isEqualTo("E0102");
            assertThat(r.detail()).isEqualTo("U-Money trả mã E0102: Insufficient merchant balance");
            assertThat(f.calls()).hasSize(1);
        }
    }

    @Test
    @DisplayName("không lấy được token → FAILED, không gọi creditAccount")
    void creditNoToken() throws Exception {
        try (CreditFake f = creditFake(401, 0, new Object[]{200, OK_BODY})) {
            CreditResult r = client.credit(target(f.baseUrl()), "/api/v1.0/partner/creditAccount", "lo", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.FAILED);
            assertThat(r.detail()).startsWith("Không lấy được token: HTTP 401");
            assertThat(f.calls()).isEmpty();
        }
    }

    @Test
    @DisplayName("U-Money không trả lời kịp → UNKNOWN (có thể đã cộng), không gọi lại")
    void creditTimeoutIsUnknown() throws Exception {
        try (CreditFake f = creditFake(200, 2500, new Object[]{200, OK_BODY})) {
            Target t = new Target(f.baseUrl(), "/ewallet/token", "uc-client", "s", "u", "p",
                    Duration.ofSeconds(3), Duration.ofSeconds(1));
            CreditResult r = client.credit(t, "/api/v1.0/partner/creditAccount", "lo", REQ);

            assertThat(r.status()).isEqualTo(CreditStatus.UNKNOWN);
            assertThat(r.detail()).contains("merchantTransId");
            assertThat(f.calls()).hasSize(1);
        }
    }

    @Test
    @DisplayName("diễn giải phản hồi creditAccount không có responseCode: 4xx → FAILED, 2xx / 5xx / không phải JSON → UNKNOWN")
    void interpretCreditWithoutCode() {
        assertThat(UMoneyRestClient.interpretCredit(400, "{\"message\":\"Bad request\"}", 1).status())
                .isEqualTo(CreditStatus.FAILED);
        assertThat(UMoneyRestClient.interpretCredit(500, "", 1).status()).isEqualTo(CreditStatus.UNKNOWN);
        assertThat(UMoneyRestClient.interpretCredit(200, "<html>ok</html>", 1).status()).isEqualTo(CreditStatus.UNKNOWN);
        assertThat(UMoneyRestClient.interpretCredit(200, "{\"responseCode\":\"0\"}", 1).status())
                .isEqualTo(CreditStatus.SUCCESS);
        assertThat(UMoneyRestClient.interpretCredit(200, "{\"responseCode\":\"00000\"}", 1).status())
                .isEqualTo(CreditStatus.SUCCESS);
    }
}
