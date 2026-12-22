package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.Audience.Condition;
import com.unitel.unicampaign.domain.audience.Audience.DataType;
import com.unitel.unicampaign.domain.audience.Audience.Logical;
import com.unitel.unicampaign.domain.audience.Audience.Operator;
import com.unitel.unicampaign.domain.audience.Audience.SelectedColumn;
import com.unitel.unicampaign.domain.audience.AudienceException;
import com.unitel.unicampaign.domain.audience.AudienceException.Kind;
import com.unitel.unicampaign.domain.audience.Bccs3Gateway.RawColumn;
import com.unitel.unicampaign.domain.audience.Bccs3Gateway.Target;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.infra.audit.RecordingSink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BCCS3 Audience API giả chạy bằng HttpServer của JDK — không cần mạng ngoài, không gọi BCCS3 thật. */
class Bccs3HttpClientTest {

    private static final String PREFIX = "/api/v1/internal/bbcs3";
    private static final String KEY = "test-key-123";

    private final Bccs3HttpClient client = new Bccs3HttpClient(Duration.ofMillis(50));
    private final RecordingSink sink = new RecordingSink();

    {
        client.setExternalCallSink(sink);
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange ex) throws IOException;
    }

    private record Fake(HttpServer server, AtomicReference<String> method, AtomicReference<String> path,
                        AtomicReference<String> apiKey, AtomicReference<String> accept,
                        AtomicReference<String> body) implements AutoCloseable {

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + PREFIX;
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static Fake fake(Handler handler) throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> apiKey = new AtomicReference<>();
        AtomicReference<String> accept = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            method.set(ex.getRequestMethod());
            path.set(ex.getRequestURI().getRawPath());
            apiKey.set(ex.getRequestHeaders().getFirst("x-api-key"));
            accept.set(ex.getRequestHeaders().getFirst("Accept"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                handler.handle(ex);
            } finally {
                ex.close();
            }
        });
        server.start();
        return new Fake(server, method, path, apiKey, accept, body);
    }

    private static Handler json(int status, String response) {
        return ex -> {
            byte[] res = response.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
            ex.sendResponseHeaders(status, res.length);
            ex.getResponseBody().write(res);
        };
    }

    private static Target target(String baseUrl) {
        return new Target(baseUrl, KEY, Duration.ofSeconds(3), Duration.ofSeconds(3), Duration.ofSeconds(3));
    }

    private static Audience.Request request(List<Condition> conditions) {
        return new Audience.Request("subscriber_info",
                List.of(new SelectedColumn("isdn", DataType.STRING, Audience.PHONE),
                        new SelectedColumn("province", DataType.STRING, null)),
                conditions);
    }

    @Test
    @DisplayName("danh sách bảng: GET catalog/tables kèm x-api-key, đọc mảng chuỗi lẫn đối tượng tableName / name")
    void tables() throws Exception {
        try (Fake f = fake(json(200, "{\"success\":true,\"data\":[\"subscriber_info\",{\"tableName\":\"cdr_daily\"},"
                + "{\"name\":\"vas\"}]}"))) {
            List<String> tables = client.tables(target(f.baseUrl()));

            assertThat(tables).containsExactly("subscriber_info", "cdr_daily", "vas");
            assertThat(f.method().get()).isEqualTo("GET");
            assertThat(f.path().get()).isEqualTo(PREFIX + "/catalog/tables");
            assertThat(f.apiKey().get()).isEqualTo(KEY);
        }
    }

    @Test
    @DisplayName("danh sách cột: tên bảng mã hoá trên URL, đọc colName / columnName + dataType / type")
    void columns() throws Exception {
        try (Fake f = fake(json(200, "{\"success\":true,\"data\":[{\"colName\":\"isdn\",\"dataType\":\"varchar(20)\"},"
                + "{\"columnName\":\"age\",\"type\":\"int\"}]}"))) {
            List<RawColumn> cols = client.columns(target(f.baseUrl()), "db.sub info");

            assertThat(cols).containsExactly(new RawColumn("isdn", "varchar(20)"), new RawColumn("age", "int"));
            assertThat(f.path().get()).isEqualTo(PREFIX + "/catalog/tables/db.sub%20info/columns");
        }
    }

    @Test
    @DisplayName("success=false → BAD_REQUEST kèm message của service; data không phải mảng → PROTOCOL")
    void envelopeErrors() throws Exception {
        try (Fake f = fake(json(200, "{\"success\":false,\"message\":\"Table not allowed\"}"))) {
            assertThatThrownBy(() -> client.tables(target(f.baseUrl())))
                    .isInstanceOfSatisfying(AudienceException.class, e -> {
                        assertThat(e.kind()).isEqualTo(Kind.BAD_REQUEST);
                        assertThat(e.getMessage()).isEqualTo("Table not allowed");
                    });
        }
        try (Fake f = fake(json(200, "{\"success\":true,\"data\":{\"x\":1}}"))) {
            assertThatThrownBy(() -> client.tables(target(f.baseUrl())))
                    .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.PROTOCOL));
        }
        try (Fake f = fake(json(200, "<html>proxy</html>"))) {
            assertThatThrownBy(() -> client.tables(target(f.baseUrl())))
                    .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.PROTOCOL));
        }
    }

    @Test
    @DisplayName("401 / 403 → UNAUTHORIZED; 500 → UNAVAILABLE; 404 → BAD_REQUEST")
    void httpErrors() throws Exception {
        for (int status : new int[]{401, 403}) {
            try (Fake f = fake(json(status, "{\"message\":\"Invalid API key\"}"))) {
                assertThatThrownBy(() -> client.tables(target(f.baseUrl())))
                        .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNAUTHORIZED));
            }
        }
        try (Fake f = fake(json(500, "{\"message\":\"db down\"}"))) {
            assertThatThrownBy(() -> client.tables(target(f.baseUrl())))
                    .isInstanceOfSatisfying(AudienceException.class, e -> {
                        assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE);
                        assertThat(e.getMessage()).isEqualTo("HTTP 500 db down");
                    });
        }
        try (Fake f = fake(json(404, "{\"message\":\"Table not found\"}"))) {
            assertThatThrownBy(() -> client.columns(target(f.baseUrl()), "nope"))
                    .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.BAD_REQUEST));
        }
    }

    @Test
    @DisplayName("verify: POST JSON đúng định dạng tài liệu (conditions luôn là mảng), đọc data.valid / message")
    void verifyValid() throws Exception {
        try (Fake f = fake(json(200, "{\"success\":true,\"data\":{\"valid\":true,\"message\":\"OK\"}}"))) {
            Audience.VerifyResult r = client.verify(target(f.baseUrl()), request(null));

            assertThat(r.valid()).isTrue();
            assertThat(r.message()).isEqualTo("OK");
            assertThat(f.method().get()).isEqualTo("POST");
            assertThat(f.path().get()).isEqualTo(PREFIX + "/audiences/verify");
            assertThat(f.body().get())
                    .contains("\"tableName\":\"subscriber_info\"")
                    .contains("{\"columnName\":\"isdn\",\"dataType\":\"STRING\",\"targetField\":\"PHONE\"}")
                    .contains("\"conditions\":[]");
        }
    }

    @Test
    @DisplayName("verify: điều kiện gửi operator / logicalOperator; 400 / 422 → valid=false kèm lý do, không ném lỗi")
    void verifyRejected() throws Exception {
        List<Condition> conds = List.of(
                new Condition("age", Operator.GREATER_THAN, DataType.INT, Logical.AND, "18"),
                new Condition("province", Operator.IS, DataType.STRING, null, "VTE"));
        for (int status : new int[]{400, 422}) {
            try (Fake f = fake(json(status, "{\"success\":false,\"message\":\"Column age not found\"}"))) {
                Audience.VerifyResult r = client.verify(target(f.baseUrl()), request(conds));

                assertThat(r.valid()).isFalse();
                assertThat(r.message()).isEqualTo("Column age not found");
                assertThat(f.body().get())
                        .contains("{\"columnName\":\"age\",\"operator\":\"GREATER_THAN\",\"dataType\":\"INT\","
                                + "\"logicalOperator\":\"AND\",\"value\":\"18\"}")
                        .contains("{\"columnName\":\"province\",\"operator\":\"IS\",\"dataType\":\"STRING\",\"value\":\"VTE\"}");
            }
        }
    }

    @Test
    @DisplayName("stream: Accept application/x-ndjson, mỗi dòng một JSON, bỏ dòng trống, trả số dòng đã đọc")
    void streamOk() throws Exception {
        String ndjson = "{\"PHONE\":\"2091234567\",\"province\":\"VTE\"}\n\n{\"PHONE\":8562099998888}\r\n{\"PHONE\":null}\n";
        try (Fake f = fake(json(200, ndjson))) {
            List<Map<String, Object>> rows = new ArrayList<>();
            long n = client.stream(target(f.baseUrl()), request(List.of()), rows::add);

            assertThat(n).isEqualTo(3);
            assertThat(rows).hasSize(3);
            assertThat(rows.get(0)).containsEntry("PHONE", "2091234567").containsEntry("province", "VTE");
            assertThat(rows.get(1).get("PHONE")).isEqualTo(8562099998888L);
            assertThat(f.path().get()).isEqualTo(PREFIX + "/audiences/stream");
            assertThat(f.accept().get()).isEqualTo("application/x-ndjson");
            assertThat(f.apiKey().get()).isEqualTo(KEY);

            // nhật ký: stream nguyên văn từng byte (giữ cả \r\n và dòng trống), x-api-key không che
            ExternalCallRecord rec = sink.only();
            assertThat(rec.system()).isEqualTo(ExternalSystem.BCCS3);
            assertThat(rec.operation()).isEqualTo("audiences/stream");
            assertThat(rec.requestHeaders()).contains("x-api-key: " + KEY);
            assertThat(rec.requestBody()).isEqualTo(f.body().get());
            assertThat(rec.responseBody()).isEqualTo(ndjson);
            assertThat(rec.responseLength()).isEqualTo((long) ndjson.getBytes(StandardCharsets.UTF_8).length);
        }
    }

    @Test
    @DisplayName("stream: dòng NDJSON hỏng → PROTOCOL nêu số dòng, các dòng trước vẫn đã giao cho handler")
    void streamMalformedLine() throws Exception {
        try (Fake f = fake(json(200, "{\"PHONE\":\"2091234567\"}\n{\"PHONE\": 2091\n{\"PHONE\":\"2097654321\"}\n"))) {
            List<Map<String, Object>> rows = new ArrayList<>();
            assertThatThrownBy(() -> client.stream(target(f.baseUrl()), request(List.of()), rows::add))
                    .isInstanceOfSatisfying(AudienceException.class, e -> {
                        assertThat(e.kind()).isEqualTo(Kind.PROTOCOL);
                        assertThat(e.getMessage()).contains("Dòng 2");
                    });
            assertThat(rows).hasSize(1);
        }
    }

    @Test
    @DisplayName("stream: 401 / 403 → UNAUTHORIZED, 422 → BAD_REQUEST (không đọc như NDJSON)")
    void streamHttpErrors() throws Exception {
        try (Fake f = fake(json(403, "{\"message\":\"forbidden\"}"))) {
            assertThatThrownBy(() -> client.stream(target(f.baseUrl()), request(List.of()), r -> { }))
                    .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNAUTHORIZED));
        }
        try (Fake f = fake(json(422, "{\"message\":\"bad operator\"}"))) {
            assertThatThrownBy(() -> client.stream(target(f.baseUrl()), request(List.of()), r -> { }))
                    .isInstanceOfSatisfying(AudienceException.class, e -> {
                        assertThat(e.kind()).isEqualTo(Kind.BAD_REQUEST);
                        assertThat(e.getMessage()).isEqualTo("bad operator");
                    });
        }
    }

    @Test
    @DisplayName("stream: lỗi do handler ném ra (vd vượt giới hạn dòng) đi thẳng ra ngoài, không bị đổi thành AudienceException")
    void streamHandlerErrorPropagates() throws Exception {
        try (Fake f = fake(json(200, "{\"PHONE\":\"1\"}\n{\"PHONE\":\"2\"}\n"))) {
            assertThatThrownBy(() -> client.stream(target(f.baseUrl()), request(List.of()), r -> {
                throw new IllegalStateException("dừng");
            })).isInstanceOf(IllegalStateException.class).hasMessage("dừng");
        }
    }

    @Test
    @DisplayName("stream đứng quá streamIdleTimeout không có dòng mới → watchdog đóng kết nối, TIMEOUT")
    void streamIdleTimeout() throws Exception {
        try (Fake f = fake(ex -> {
            ex.getResponseHeaders().set("Content-Type", "application/x-ndjson");
            ex.sendResponseHeaders(200, 0);                    // chunked
            OutputStream out = ex.getResponseBody();
            out.write("{\"PHONE\":\"2091234567\"}\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                Thread.sleep(3000);                            // đứng, không gửi thêm dòng
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        })) {
            Target t = new Target(f.baseUrl(), KEY, Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofMillis(300));
            List<Map<String, Object>> rows = new ArrayList<>();
            long start = System.nanoTime();
            assertThatThrownBy(() -> client.stream(t, request(List.of()), rows::add))
                    .isInstanceOfSatisfying(AudienceException.class, e -> {
                        assertThat(e.kind()).isEqualTo(Kind.TIMEOUT);
                        assertThat(e.getMessage()).contains("đã đọc 1 dòng");
                    });
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(2500));
            assertThat(rows).hasSize(1);
        }
    }

    @Test
    @DisplayName("service không phản hồi trong readTimeout → TIMEOUT")
    void readTimeout() throws Exception {
        try (Fake f = fake(ex -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        })) {
            Target t = new Target(f.baseUrl(), KEY, Duration.ofSeconds(2), Duration.ofMillis(300), Duration.ofSeconds(2));
            assertThatThrownBy(() -> client.tables(t))
                    .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.TIMEOUT));
        }
    }

    @Test
    @DisplayName("cổng không có service → UNAVAILABLE (không kết nối được)")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        Target t = target("http://127.0.0.1:" + port + PREFIX);
        assertThatThrownBy(() -> client.tables(t))
                .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isIn(Kind.UNAVAILABLE, Kind.TIMEOUT));
    }

    @Test
    @DisplayName("API key không xuất hiện khi in Target ra log")
    void targetHidesKey() {
        assertThat(target("http://host:8082" + PREFIX).toString()).doesNotContain(KEY);
    }
}
