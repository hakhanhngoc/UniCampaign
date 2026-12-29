package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.ussd.UssdException;
import com.unitel.unicampaign.domain.ussd.UssdException.Kind;
import com.unitel.unicampaign.domain.ussd.UssdGateway;
import com.unitel.unicampaign.domain.ussd.UssdGateway.Target;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** USSD Push API giả chạy bằng HttpServer của JDK — không gọi hệ thống USSD thật. */
class UssdPushRestClientTest {

    private static final String PREFIX = "/ussd-push-api";

    private final UssdPushRestClient client = new UssdPushRestClient();
    private final RecordingSink sink = new RecordingSink();

    {
        client.setExternalCallSink(sink);
    }

    private record Seen(String method, String uri, String auth, String contentType, String requestId, String body) {
    }

    private record Fake(HttpServer server, AtomicReference<Seen> seen) implements AutoCloseable {

        Target target() {
            return new Target("http://127.0.0.1:" + server.getAddress().getPort() + PREFIX, "campaign", "s3cret:x",
                    Duration.ofSeconds(5));
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static Fake fake(int status, String json) throws IOException {
        AtomicReference<Seen> seen = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            seen.set(new Seen(ex.getRequestMethod(), ex.getRequestURI().getRawPath()
                    + (ex.getRequestURI().getRawQuery() == null ? "" : "?" + ex.getRequestURI().getRawQuery()),
                    ex.getRequestHeaders().getFirst("Authorization"), ex.getRequestHeaders().getFirst("Content-Type"),
                    ex.getRequestHeaders().getFirst("X-Request-Id"),
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            byte[] b = json.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.getResponseHeaders().add("X-Request-Id", "srv-rid-7");
            ex.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
            if (b.length > 0) {
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(b);
                }
            }
            ex.close();
        });
        server.start();
        return new Fake(server, seen);
    }

    @Test
    @DisplayName("API 01: GET /v1/scripts kèm Basic Auth, từ khoá mã hoá %20, page từ 1; đọc page / total / items")
    void listScripts() throws IOException {
        try (Fake f = fake(200, """
                {"page":2,"size":1,"total":7,"items":[{"programId":10234,"name":"Gói Data 3K","pushType":2,"status":1}]}""")) {
            UssdGateway.ScriptPage p = client.listScripts(f.target(), "Data 3K", 1, 2, 2, 1);

            Seen s = f.seen().get();
            assertThat(s.method()).isEqualTo("GET");
            assertThat(s.uri()).isEqualTo(PREFIX + "/v1/scripts?keyword=Data%203K&status=1&pushType=2&page=2&size=1");
            assertThat(s.auth()).isEqualTo("Basic " + Base64.getEncoder()
                    .encodeToString("campaign:s3cret:x".getBytes(StandardCharsets.UTF_8)));
            assertThat(s.requestId()).isNotBlank();
            assertThat(p.total()).isEqualTo(7);
            assertThat(p.page()).isEqualTo(2);
            assertThat(p.items()).containsExactly(new UssdGateway.ScriptSummary(10234, "Gói Data 3K", 2, 1));
            assertThat(sink.only().system()).isEqualTo(ExternalSystem.USSD_PUSH);
        }
    }

    @Test
    @DisplayName("API 02 bản đầy đủ: không có content ở gốc → tin mở đầu lấy từ bước type 0; đọc bước và chuyển bước")
    void getScriptFull() throws IOException {
        try (Fake f = fake(200, """
                {"programId":10234,"name":"Gói Data 3K","pushType":2,"status":1,
                 "windows":[{"from":"08:00","to":"20:00","status":1}],
                 "states":[{"stateId":1,"name":"Mở đầu","type":0,"charSet":0,"content":"Bấm 1 để đăng ký","webserviceId":null,"defaultNextStep":null},
                           {"stateId":2,"name":"Gọi WS","type":3,"webserviceId":5,"defaultNextStep":3}],
                 "transitions":[{"fromStateId":1,"input":"1","toStateId":2}]}""")) {
            UssdGateway.ScriptDetail d = client.getScript(f.target(), 10234);

            assertThat(f.seen().get().uri()).isEqualTo(PREFIX + "/v1/scripts/10234");
            assertThat(d.content()).isEqualTo("Bấm 1 để đăng ký");
            assertThat(d.windows()).containsExactly(new UssdGateway.Window("08:00", "20:00", 1));
            assertThat(d.states()).hasSize(2);
            assertThat(d.states().get(1).webserviceId()).isEqualTo(5L);
            assertThat(d.states().get(1).charSet()).isNull();
            assertThat(d.transitions()).containsExactly(new UssdGateway.Transition(1, "1", 2));
        }
    }

    @Test
    @DisplayName("API 09: POST JSON đúng các trường đặc tả, expiresAt có múi giờ; đọc INSERTED / queueId")
    void push() throws IOException {
        try (Fake f = fake(200, """
                {"campaignId":"CP00007","programId":42,"batchId":"UC-100","receivedCount":1,"insertedCount":1,"duplicateCount":0,
                 "items":[{"index":0,"queueId":9001,"result":"INSERTED"}]}""")) {
            UssdGateway.PushResult r = client.push(f.target(), "CP00007", 42, "UC-100",
                    OffsetDateTime.of(2027, 1, 15, 20, 30, 0, 0, ZoneOffset.ofHours(7)), List.of("8562011111111"));

            Seen s = f.seen().get();
            assertThat(s.method()).isEqualTo("POST");
            assertThat(s.uri()).isEqualTo(PREFIX + "/v1/ussd/requests");
            assertThat(s.contentType()).isEqualTo("application/json");
            assertThat(s.body()).isEqualTo("{\"campaignId\":\"CP00007\",\"programId\":42,\"batchId\":\"UC-100\","
                    + "\"expiresAt\":\"2027-01-15T20:30:00+07:00\",\"isdns\":[\"8562011111111\"]}");
            assertThat(r.insertedCount()).isEqualTo(1);
            assertThat(r.items()).containsExactly(new UssdGateway.PushItem(0, 9001L, "INSERTED"));
        }
    }

    @Test
    @DisplayName("API 10: campaignId mã hoá trong query; đọc tổng và menu / lựa chọn")
    void report() throws IOException {
        try (Fake f = fake(200, """
                {"campaignId":"CP 7","totalPushed":100,"totalResponded":40,"totalRegisterSuccess":30,"totalRegisterFailed":5,
                 "totalRegisterUnknown":5,"programs":[{"programId":42,"programName":"Data","menus":[{"stateId":1,"stateName":"Mở đầu",
                 "choices":[{"input":"1","nextStateName":"Gọi WS","totalSubscribers":35}]}]}]}""")) {
            UssdGateway.Report r = client.report(f.target(), "CP 7");

            assertThat(f.seen().get().uri()).isEqualTo(PREFIX + "/v1/ussd/reports?campaignId=CP%207");
            assertThat(r.totalPushed()).isEqualTo(100);
            assertThat(r.totalRegisterUnknown()).isEqualTo(5);
            assertThat(r.programs().get(0).menus().get(0).choices().get(0).totalSubscribers()).isEqualTo(35);
        }
    }

    @Test
    @DisplayName("Lỗi HTTP → Kind theo bảng mã: 401, 403, 404 SCRIPT_NOT_FOUND, 409 SCRIPT_INACTIVE, 503; giữ code / field / X-Request-Id")
    void errors() throws IOException {
        record Case(int status, String json, Kind kind) {
        }
        List<Case> cases = List.of(
                new Case(401, "{\"code\":\"UNAUTHORIZED\",\"message\":\"Bad credentials\"}", Kind.UNAUTHORIZED),
                new Case(403, "{\"code\":\"FORBIDDEN\",\"message\":\"IP not allowed\"}", Kind.FORBIDDEN),
                new Case(404, "{\"code\":\"SCRIPT_NOT_FOUND\",\"message\":\"Script not found\"}", Kind.NOT_FOUND),
                new Case(404, "", Kind.REJECTED),
                new Case(409, "{\"code\":\"SCRIPT_INACTIVE\",\"message\":\"Script is disabled\",\"field\":\"programId\"}", Kind.REJECTED),
                new Case(503, "{\"code\":\"SERVICE_UNAVAILABLE\",\"message\":\"Try later\"}", Kind.SERVER_ERROR));
        for (Case c : cases) {
            try (Fake f = fake(c.status(), c.json())) {
                assertThatThrownBy(() -> client.getScript(f.target(), 1))
                        .as("HTTP %d %s", c.status(), c.json())
                        .isInstanceOfSatisfying(UssdException.class, e -> {
                            assertThat(e.kind()).isEqualTo(c.kind());
                            assertThat(e.httpStatus()).isEqualTo(c.status());
                            assertThat(e.requestId()).isEqualTo("srv-rid-7");
                        });
            }
        }
        try (Fake f = fake(409, "{\"code\":\"SCRIPT_INACTIVE\",\"message\":\"Script is disabled\",\"field\":\"programId\"}")) {
            assertThatThrownBy(() -> client.getScript(f.target(), 1)).isInstanceOfSatisfying(UssdException.class, e ->
                    assertThat(e.describe()).isEqualTo(
                            "HTTP 409 SCRIPT_INACTIVE: Script is disabled (field programId, X-Request-Id srv-rid-7)"));
        }
    }

    @Test
    @DisplayName("API 03: bước bỏ trường null (webserviceId chỉ ở type 3), nhánh rỗng vẫn gửi []; đọc programId và stateIdMap")
    void createScript() throws IOException {
        try (Fake f = fake(201, """
                {"programId":336,"status":1,"stateIdMap":[{"tempId":-1,"stateId":953},{"tempId":-2,"stateId":954}]}""")) {
            UssdGateway.ScriptSaveResult r = client.createScript(f.target(), new UssdGateway.ScriptInput("Đăng ký", 2, 1,
                    List.of(new UssdGateway.Window("08:00", "20:00", 1)),
                    List.of(new UssdGateway.StateInput(-1, "Mời", 0, null, "1. Đăng ký", null, null),
                            new UssdGateway.StateInput(-2, "Gọi WS", 3, 2, null, 118L, -1L)),
                    List.of(new UssdGateway.Transition(-1, "1", -2))));

            Seen s = f.seen().get();
            assertThat(s.method()).isEqualTo("POST");
            assertThat(s.uri()).isEqualTo(PREFIX + "/v1/scripts");
            assertThat(s.body()).isEqualTo("{\"name\":\"Đăng ký\",\"pushType\":2,\"status\":1,"
                    + "\"windows\":[{\"from\":\"08:00\",\"to\":\"20:00\",\"status\":1}],"
                    + "\"states\":[{\"stateId\":-1,\"name\":\"Mời\",\"type\":0,\"content\":\"1. Đăng ký\"},"
                    + "{\"stateId\":-2,\"name\":\"Gọi WS\",\"type\":3,\"charSet\":2,\"webserviceId\":118,\"defaultNextStep\":-1}],"
                    + "\"transitions\":[{\"fromStateId\":-1,\"input\":\"1\",\"toStateId\":-2}]}");
            assertThat(r.programId()).isEqualTo(336);
            assertThat(r.stateIdMap()).containsExactly(new UssdGateway.StateIdMap(-1, 953), new UssdGateway.StateIdMap(-2, 954));
        }
    }

    @Test
    @DisplayName("API 04 dạng 1: chỉ gửi {status}; đọc skippedCount. Sửa nội dung gọi /v1/scripts/{id}/update")
    void scriptStatusAndUpdate() throws IOException {
        try (Fake f = fake(200, "{\"programId\":334,\"status\":0,\"skippedCount\":2,\"stateIdMap\":[]}")) {
            UssdGateway.ScriptSaveResult r = client.setScriptStatus(f.target(), 334, 0);
            assertThat(f.seen().get().uri()).isEqualTo(PREFIX + "/v1/scripts/334/update");
            assertThat(f.seen().get().body()).isEqualTo("{\"status\":0}");
            assertThat(r.skippedCount()).isEqualTo(2);

            client.updateScript(f.target(), 334, new UssdGateway.ScriptInput("A", 1, 0, List.of(),
                    List.of(new UssdGateway.StateInput(939, "Nội dung", 0, null, "Xin chào", null, null)), List.of()));
            assertThat(f.seen().get().uri()).isEqualTo(PREFIX + "/v1/scripts/334/update");
            assertThat(f.seen().get().body()).contains("\"stateId\":939").contains("\"transitions\":[]");
        }
    }

    @Test
    @DisplayName("API 07 / 08: KEEP bỏ cả hai trường tài khoản, SET gửi cả hai, CLEAR gửi null; SOAP gửi responseType null")
    void webserviceBodies() throws IOException {
        try (Fake f = fake(201, "{\"webserviceId\":118,\"status\":1}")) {
            UssdGateway.WebserviceSaveResult r = client.createWebservice(f.target(), new UssdGateway.WebserviceInput("Đăng ký 50K", 1,
                    "http://vas/register", 1, null, "responseCode", 5000, "<r>#msisdn#</r>", null,
                    UssdGateway.Credentials.SET, "enc-u", "enc-p"));
            assertThat(f.seen().get().uri()).isEqualTo(PREFIX + "/v1/webservices");
            assertThat(f.seen().get().body()).isEqualTo("{\"name\":\"Đăng ký 50K\",\"status\":1,\"url\":\"http://vas/register\","
                    + "\"webserviceType\":1,\"responseType\":null,\"errorCodeTag\":\"responseCode\",\"timeout\":5000,"
                    + "\"template\":\"<r>#msisdn#</r>\",\"header\":null,\"username\":\"enc-u\",\"password\":\"enc-p\"}");
            assertThat(r.webserviceId()).isEqualTo(118);

            client.updateWebservice(f.target(), 118, new UssdGateway.WebserviceInput("X", 1, "http://vas/r", 2, 1, "result.code",
                    3000, null, "Content-Type: application/json", UssdGateway.Credentials.KEEP, "ignored", "ignored"));
            assertThat(f.seen().get().uri()).isEqualTo(PREFIX + "/v1/webservices/118/update");
            assertThat(f.seen().get().body()).doesNotContain("username").doesNotContain("password").contains("\"responseType\":1");

            client.updateWebservice(f.target(), 118, new UssdGateway.WebserviceInput("X", 1, "http://vas/r", 1, null, "c", 3000,
                    null, null, UssdGateway.Credentials.CLEAR, null, null));
            assertThat(f.seen().get().body()).endsWith("\"username\":null,\"password\":null}");

            client.setWebserviceStatus(f.target(), 118, 0);
            assertThat(f.seen().get().body()).isEqualTo("{\"status\":0}");
        }
    }

    @Test
    @DisplayName("API 06: đọc đủ cấu hình Webservice (url, loại, mẫu gọi, header)")
    void listWebservices() throws IOException {
        try (Fake f = fake(200, """
                {"items":[{"webserviceId":120,"name":"Tra cứu","status":0,"url":"http://vas/lookup","webserviceType":2,
                 "responseType":1,"errorCodeTag":"result.code","timeout":3000,"template":"{}","header":"Content-Type: application/json"}]}""")) {
            assertThat(client.listWebservices(f.target())).containsExactly(new UssdGateway.WebserviceSummary(120, "Tra cứu", 0,
                    "http://vas/lookup", 2, 1, "result.code", 3000, "{}", "Content-Type: application/json"));
        }
    }

    @Test
    @DisplayName("200 nhưng không phải JSON → PROTOCOL; cổng đóng → UNREACHABLE (gửi lại được)")
    void protocolAndUnreachable() throws IOException {
        try (Fake f = fake(200, "<html>proxy</html>")) {
            assertThatThrownBy(() -> client.listWebservices(f.target()))
                    .isInstanceOfSatisfying(UssdException.class, e -> assertThat(e.kind()).isEqualTo(Kind.PROTOCOL));
        }
        int port;
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = ss.getLocalPort();
        }
        Target closed = new Target("http://127.0.0.1:" + port + PREFIX, "u", "p", Duration.ofSeconds(2));
        assertThatThrownBy(() -> client.listWebservices(closed))
                .isInstanceOfSatisfying(UssdException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNREACHABLE));
    }
}
