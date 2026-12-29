package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.ussd.UssdException;
import com.unitel.unicampaign.domain.ussd.UssdException.Kind;
import com.unitel.unicampaign.domain.ussd.UssdGateway;
import com.unitel.unicampaign.infra.audit.CallRecording;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * Gọi USSD Push API theo "Đặc tả API USSD Push" v1.2 (28/12/2026): Basic Auth, JSON UTF-8, chỉ GET / POST, mọi lỗi là
 * {@code {code, message, field}} kèm header {@code X-Request-Id}. Mỗi request tự đặt {@code X-Request-Id} (UUID) để đối
 * soát log hai bên. Tài liệu từ chối trường lạ, nên body chỉ gồm đúng các trường đã đặc tả. Mật khẩu không bao giờ ghi
 * vào log ứng dụng (nhật ký gọi ngoài giữ nguyên văn như các client khác, chỉ API chế độ DEV trả ra).
 */
@Component
public class UssdPushRestClient implements UssdGateway {

    static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final ObjectMapper JSON = new ObjectMapper();
    /** Phản hồi lớn nhất đọc vào (kịch bản tối đa 500 bước, báo cáo tối đa 1.000 lựa chọn — dư nhiều). */
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    /** expiresAt: ISO 8601 có giây và múi giờ, vd 2027-01-15T20:30:00+07:00. */
    static final DateTimeFormatter ISO_OFFSET = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private ExternalCallSink calls = ExternalCallSink.NOOP;

    /** Nhật ký request / response nguyên văn; test dựng bằng {@code new} thì không ghi. */
    @Autowired(required = false)
    public void setExternalCallSink(ExternalCallSink calls) {
        this.calls = calls == null ? ExternalCallSink.NOOP : calls;
    }

    // ───────────── API ─────────────

    @Override
    public ScriptPage listScripts(Target t, String keyword, Integer status, Integer pushType, int page, int size) {
        StringJoiner q = new StringJoiner("&");
        if (keyword != null && !keyword.isBlank()) {
            q.add("keyword=" + enc(keyword.trim()));
        }
        if (status != null) {
            q.add("status=" + status);
        }
        if (pushType != null) {
            q.add("pushType=" + pushType);
        }
        q.add("page=" + page);
        q.add("size=" + size);
        JsonNode root = get(t, "/v1/scripts?" + q, "scripts.list");
        List<ScriptSummary> items = new ArrayList<>();
        for (JsonNode n : array(root, "items")) {
            items.add(new ScriptSummary(n.path("programId").asLong(), text(n, "name"), n.path("pushType").asInt(),
                    n.path("status").asInt()));
        }
        return new ScriptPage(root.path("page").asInt(page), root.path("size").asInt(size), root.path("total").asLong(items.size()),
                items);
    }

    @Override
    public ScriptDetail getScript(Target t, long programId) {
        JsonNode root = get(t, "/v1/scripts/" + programId, "scripts.get");
        List<Window> windows = new ArrayList<>();
        for (JsonNode n : array(root, "windows")) {
            windows.add(new Window(text(n, "from"), text(n, "to"), n.path("status").asInt()));
        }
        List<State> states = new ArrayList<>();
        String content = text(root, "content");
        for (JsonNode n : array(root, "states")) {
            State s = new State(n.path("stateId").asLong(), text(n, "name"), n.path("type").asInt(), intOrNull(n, "charSet"),
                    text(n, "content"), longOrNull(n, "webserviceId"), longOrNull(n, "defaultNextStep"));
            states.add(s);
            if (content == null && s.type() == 0) {
                // bản đầy đủ (SCRIPT_ADMIN) không có "content" ở gốc: tin mở đầu là nội dung của bước type 0
                content = s.content();
            }
        }
        List<Transition> transitions = new ArrayList<>();
        for (JsonNode n : array(root, "transitions")) {
            transitions.add(new Transition(n.path("fromStateId").asLong(), text(n, "input"), n.path("toStateId").asLong()));
        }
        return new ScriptDetail(root.path("programId").asLong(programId), text(root, "name"), root.path("pushType").asInt(),
                root.path("status").asInt(), content, windows, states, transitions);
    }

    @Override
    public List<WebserviceSummary> listWebservices(Target t) {
        JsonNode root = get(t, "/v1/webservices", "webservices.list");
        List<WebserviceSummary> out = new ArrayList<>();
        for (JsonNode n : array(root, "items")) {
            out.add(new WebserviceSummary(n.path("webserviceId").asLong(), text(n, "name"), n.path("status").asInt()));
        }
        return out;
    }

    @Override
    public PushResult push(Target t, String campaignId, long programId, String batchId, OffsetDateTime expiresAt,
                           List<String> isdns) {
        ObjectNode body = JSON.createObjectNode();
        body.put("campaignId", campaignId);
        body.put("programId", programId);
        body.put("batchId", batchId);
        body.put("expiresAt", ISO_OFFSET.format(expiresAt));
        ArrayNode arr = body.putArray("isdns");
        isdns.forEach(arr::add);
        JsonNode root = post(t, "/v1/ussd/requests", body.toString(), "ussd.push");
        List<PushItem> items = new ArrayList<>();
        for (JsonNode n : array(root, "items")) {
            items.add(new PushItem(n.path("index").asInt(), longOrNull(n, "queueId"), text(n, "result")));
        }
        return new PushResult(text(root, "campaignId"), root.path("programId").asLong(programId), text(root, "batchId"),
                root.path("receivedCount").asInt(), root.path("insertedCount").asInt(), root.path("duplicateCount").asInt(),
                items);
    }

    @Override
    public Report report(Target t, String campaignId) {
        JsonNode root = get(t, "/v1/ussd/reports?campaignId=" + enc(campaignId), "ussd.report");
        List<ProgramReport> programs = new ArrayList<>();
        for (JsonNode p : array(root, "programs")) {
            List<Menu> menus = new ArrayList<>();
            for (JsonNode m : array(p, "menus")) {
                List<Choice> choices = new ArrayList<>();
                for (JsonNode c : array(m, "choices")) {
                    choices.add(new Choice(text(c, "input"), text(c, "nextStateName"), c.path("totalSubscribers").asLong()));
                }
                menus.add(new Menu(m.path("stateId").asLong(), text(m, "stateName"), choices));
            }
            programs.add(new ProgramReport(p.path("programId").asLong(), text(p, "programName"), menus));
        }
        return new Report(text(root, "campaignId"), root.path("totalPushed").asLong(), root.path("totalResponded").asLong(),
                root.path("totalRegisterSuccess").asLong(), root.path("totalRegisterFailed").asLong(),
                root.path("totalRegisterUnknown").asLong(), programs);
    }

    // ───────────── HTTP ─────────────

    private JsonNode get(Target t, String pathAndQuery, String operation) {
        HttpRequest req = base(t, pathAndQuery).GET().build();
        return exchange(t, req, null, operation);
    }

    private JsonNode post(Target t, String path, String json, String operation) {
        HttpRequest req = base(t, path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return exchange(t, req, json, operation);
    }

    private static HttpRequest.Builder base(Target t, String pathAndQuery) {
        URI uri;
        try {
            uri = URI.create(t.baseUrl() + pathAndQuery);
        } catch (IllegalArgumentException e) {
            throw new UssdException(Kind.UNREACHABLE, "URL không hợp lệ");
        }
        String basic = Base64.getEncoder().encodeToString((t.username() + ":" + t.password()).getBytes(StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(uri)
                .timeout(t.timeout())
                .header("Authorization", "Basic " + basic)
                .header("Accept", "application/json")
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString());
    }

    private JsonNode exchange(Target t, HttpRequest req, String body, String operation) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(t.timeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        CallRecording call = CallRecording.start(calls, ExternalSystem.USSD_PUSH, operation).request(req, body);
        String requestId = req.headers().firstValue(REQUEST_ID_HEADER).orElse(null);
        try {
            HttpResponse<byte[]> res = call.send(http, req, HttpResponse.BodyHandlers.ofByteArray());
            byte[] raw = res.body() == null ? new byte[0] : res.body();
            String text = new String(raw, 0, Math.min(raw.length, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
            call.responseBody(text);
            String rid = res.headers().firstValue(REQUEST_ID_HEADER).orElse(requestId);
            JsonNode root = parse(text);
            int status = res.statusCode();
            if (status >= 200 && status < 300) {
                if (root == null || !root.isObject()) {
                    throw new UssdException(Kind.PROTOCOL, status, null, "Phản hồi không phải JSON object", null, rid);
                }
                return root;
            }
            throw error(status, root, rid);
        } catch (HttpConnectTimeoutException e) {
            throw new UssdException(Kind.TIMEOUT, null, null,
                    "Quá " + t.timeout().toSeconds() + " giây không kết nối được", null, requestId);
        } catch (HttpTimeoutException e) {
            throw new UssdException(Kind.TIMEOUT, null, null,
                    "Quá " + t.timeout().toSeconds() + " giây không phản hồi", null, requestId);
        } catch (ConnectException e) {
            boolean unresolved = unresolved(e);
            throw new UssdException(Kind.UNREACHABLE, null, unresolved ? "UNKNOWN_HOST" : null,
                    unresolved ? "Không phân giải được host" : "Không kết nối được " + req.uri().getHost()
                            + (req.uri().getPort() > 0 ? ":" + req.uri().getPort() : ""), null, requestId);
        } catch (IOException e) {
            throw new UssdException(Kind.SERVER_ERROR, null, null, e.getClass().getSimpleName() + ": " + e.getMessage(),
                    null, requestId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UssdException(Kind.UNREACHABLE, null, null, "Bị ngắt", null, requestId);
        } catch (IllegalArgumentException e) {
            throw new UssdException(Kind.UNREACHABLE, null, null, "URL không hợp lệ", null, requestId);
        } finally {
            call.finish();
        }
    }

    /** Lỗi HTTP → {@link UssdException} theo bảng mã lỗi của tài liệu (mục 3 và Phụ lục A). */
    static UssdException error(int status, JsonNode root, String requestId) {
        String code = root == null ? null : text(root, "code");
        String message = root == null ? null : text(root, "message");
        String field = root == null ? null : text(root, "field");
        String msg = message != null ? message : "HTTP " + status;
        Kind kind;
        if (status == 401) {
            kind = Kind.UNAUTHORIZED;
        } else if (status == 403) {
            kind = Kind.FORBIDDEN;
        } else if (status == 404 && code != null && code.endsWith("_NOT_FOUND")) {
            kind = Kind.NOT_FOUND;
        } else if (status >= 500) {
            kind = Kind.SERVER_ERROR;
        } else {
            kind = Kind.REJECTED;
        }
        return new UssdException(kind, status, code, msg, field, requestId);
    }

    // ───────────── JSON ─────────────

    private static JsonNode parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(text);
        } catch (IOException e) {
            return null;
        }
    }

    private static Iterable<JsonNode> array(JsonNode n, String field) {
        JsonNode a = n == null ? null : n.get(field);
        return a != null && a.isArray() ? a : List.of();
    }

    static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static Integer intOrNull(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() || !v.canConvertToInt() ? null : v.asInt();
    }

    private static Long longOrNull(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() || !v.isNumber() ? null : v.asLong();
    }

    /** Mã hoá URL kiểu RFC 3986 (dấu cách thành %20, không phải "+"). */
    static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static boolean unresolved(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof UnresolvedAddressException || c instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }
}
