package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway;
import com.unitel.unicampaign.infra.audit.CallRecording;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ADA WhatsApp Business API ("WABA API Collection Guide" v2.4) cho bộ máy gửi tin, gửi thử và danh sách template:
 * <ul>
 *   <li>đăng nhập {@code POST {apiUrl}/user/login {email, password}} → token (ADA cho hết hạn sau 24 giờ). Token giữ
 *       trong bộ nhớ theo (apiUrl, email, mật khẩu) tối đa {@link #TOKEN_TTL}; ADA trả {@code errorCode 10002} (token
 *       sai / hết hạn) hoặc HTTP 401 → bỏ token, đăng nhập lại và gọi lại một lần;</li>
 *   <li>{@code GET {apiUrl}/template?pageNo=N} → danh sách template;</li>
 *   <li>{@code POST {apiUrl}/message} tin template → {@code data[0]} là mã tin, khớp với webhook trạng thái giao tin.</li>
 * </ul>
 * Mọi lần gọi được ghi nguyên văn vào nhật ký gọi hệ thống ngoài (V30). Token không bao giờ ghi vào log ứng dụng.
 */
@Component
@Slf4j
public class AdaWhatsAppClient implements WhatsAppGateway {

    static final String LOGIN_PATH = "/user/login";
    static final String MESSAGE_PATH = "/message";
    static final String TEMPLATE_PATH = "/template";
    /** ADA: token sai / hết hạn. */
    static final int ERR_INVALID_TOKEN = 10002;
    /** ADA cho token sống 24 giờ — giữ ít hơn một chút để không dùng token sắp hết hạn. */
    static final Duration TOKEN_TTL = Duration.ofHours(23);
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern BODY_PARAM = Pattern.compile("\\{\\{\\s*(\\d{1,3})\\s*}}");

    private final Duration timeout;
    private final Clock clock;
    private final HttpClient http;
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();

    private ExternalCallSink calls = ExternalCallSink.NOOP;

    private record Token(String value, Instant expiresAt) {
    }

    /** Lỗi đăng nhập: kết quả gửi / lấy template trả về luôn mã + chi tiết này. */
    private record LoginFailure(ConnectionTestCode code, String detail) {
    }

    /** Phản hồi đã đọc của một lần gọi API (sau đăng nhập). */
    record Reply(int status, JsonNode root, String text) {

        int errorCode() {
            return root != null && root.isObject() && root.hasNonNull("errorCode") ? root.path("errorCode").asInt(-1) : 0;
        }

        String message() {
            return root != null && root.isObject() ? root.path("message").asText("").strip() : "";
        }

        boolean tokenRejected() {
            return status == 401 || errorCode() == ERR_INVALID_TOKEN;
        }
    }

    @Autowired
    public AdaWhatsAppClient(@Value("${unicampaign.gateway.send-timeout:PT15S}") Duration timeout) {
        this(timeout, Clock.systemUTC());
    }

    AdaWhatsAppClient(Duration timeout, Clock clock) {
        this.timeout = timeout;
        this.clock = clock;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** Nhật ký request / response nguyên văn (V30); test dựng bằng {@code new} thì không ghi. */
    @Autowired(required = false)
    public void setExternalCallSink(ExternalCallSink calls) {
        this.calls = calls == null ? ExternalCallSink.NOOP : calls;
    }

    // ───────────── Template ─────────────

    @Override
    public TemplatePage templates(Target t, int pageNo) {
        long start = System.nanoTime();
        int page = Math.max(1, pageNo);
        try {
            Object r = call(t, "template", token -> HttpRequest.newBuilder(URI.create(url(t.apiUrl(), TEMPLATE_PATH) + "?pageNo=" + page))
                    .timeout(timeout)
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .GET()
                    .build(), null);
            if (r instanceof LoginFailure f) {
                return new TemplatePage(f.code(), f.detail(), List.of(), page, 0);
            }
            Reply reply = (Reply) r;
            if (reply.status() != 200 || reply.errorCode() != 0) {
                ConnectionTestCode code = reply.tokenRejected() ? ConnectionTestCode.AUTH_FAILED : ConnectionTestCode.REJECTED;
                return new TemplatePage(code, detail(reply), List.of(), page, 0);
            }
            if (reply.root() == null || !reply.root().isObject()) {
                return new TemplatePage(ConnectionTestCode.PROTOCOL_ERROR, "HTTP 200, phản hồi danh sách template không phải JSON",
                        List.of(), page, 0);
            }
            List<Template> out = new ArrayList<>();
            for (JsonNode n : reply.root().path("data")) {
                if (n.isObject()) {
                    out.add(template(n));
                }
            }
            int pageTotal = reply.root().path("pageTotal").asInt(1);
            return new TemplatePage(ConnectionTestCode.OK, out.size() + " template (trang " + page + "/" + Math.max(1, pageTotal) + ")",
                    out, reply.root().path("pageNo").asInt(page), Math.max(1, pageTotal));
        } catch (Failure e) {
            return new TemplatePage(e.code, e.getMessage(), List.of(), page, 0);
        } finally {
            log.debug("[WA-ADA] lấy template {} trang {} trong {} ms", t, page, elapsed(start));
        }
    }

    /** Một phần tử {@code data[]} của GET /template → {@link Template}. */
    static Template template(JsonNode n) {
        String body = text(n, "body");
        if (body == null) {
            body = text(n, "content");
        }
        String headerType = text(n, "headerType");
        if (headerType == null) {
            headerType = text(n, "header_type");
        }
        JsonNode buttons = n.path("buttons");
        if (buttons.isTextual() && !buttons.asText().isBlank()) {
            try {
                buttons = JSON.readTree(buttons.asText());
            } catch (IOException e) {
                buttons = null;
            }
        }
        List<String> labels = new ArrayList<>();
        int buttonParams = 0;
        if (buttons != null && buttons.isArray()) {
            for (JsonNode b : buttons) {
                String label = text(b, "text");
                if (label == null) {
                    label = text(b, "title");
                }
                if (label != null) {
                    labels.add(label);
                }
                String url = text(b, "url");
                if (url != null && BODY_PARAM.matcher(url).find()) {
                    buttonParams++;
                }
            }
        }
        List<String> examples = new ArrayList<>();
        for (JsonNode p : n.path("bodyParameters")) {
            examples.add(p.asText(""));
        }
        return new Template(text(n, "id"), text(n, "name"), text(n, "language"), upper(text(n, "status")),
                upper(text(n, "category")), upper(headerType), text(n, "header"), body, text(n, "footer"),
                countParams(body), buttonParams, labels, examples);
    }

    /** Số biến của thân template = số {{n}} lớn nhất (Meta đánh số liên tục từ 1). */
    static int countParams(String body) {
        if (body == null) {
            return 0;
        }
        Matcher m = BODY_PARAM.matcher(body);
        int max = 0;
        while (m.find()) {
            max = Math.max(max, Integer.parseInt(m.group(1)));
        }
        return max;
    }

    // ───────────── Gửi tin ─────────────

    @Override
    public SendResult sendTemplate(Target t, TemplateMessage m) {
        return postMessage(t, () -> messageBody(t, m));
    }

    @Override
    public SendResult sendText(Target t, TextMessage m) {
        return postMessage(t, () -> textBody(t, m));
    }

    /** POST {apiUrl}/message với thân dựng sẵn; đăng nhập lại một lần nếu token bị từ chối. */
    private SendResult postMessage(Target t, Supplier<ObjectNode> bodyOf) {
        long start = System.nanoTime();
        String json;
        try {
            json = JSON.writeValueAsString(bodyOf.get());
        } catch (IOException e) {
            return new SendResult(ConnectionTestCode.ERROR, "Không dựng được thân request: " + e.getMessage(), elapsed(start), null, null);
        }
        try {
            Object r = call(t, "message", token -> HttpRequest.newBuilder(URI.create(url(t.apiUrl(), MESSAGE_PATH)))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build(), json);
            if (r instanceof LoginFailure f) {
                return new SendResult(f.code(), f.detail(), elapsed(start), null, null);
            }
            return interpretSend((Reply) r, elapsed(start));
        } catch (Failure e) {
            return new SendResult(e.code, e.getMessage(), elapsed(start), null, null);
        }
    }

    /**
     * Thân POST /message cho tin văn bản (mục "API for Sending Message Non-Template"); {@code channel = FLOW} như ví dụ
     * của tài liệu ("flag for sending message using API to decrease queue latency").
     */
    static ObjectNode textBody(Target t, TextMessage m) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("platform", "WA");
        body.put("from", t.fromNumber());
        body.put("to", m.to());
        body.put("type", "text");
        body.put("text", m.text());
        body.put("channel", "FLOW");
        return body;
    }

    /** Thân POST /message theo tài liệu (mục "API for Sending Template Message"). */
    static ObjectNode messageBody(Target t, TemplateMessage m) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("platform", "WA");
        body.put("from", t.fromNumber());
        body.put("to", m.to());
        body.put("type", "template");
        body.put("templateName", m.templateName());
        body.put("templateLang", m.templateLang());
        ArrayNode data = body.putArray("templateData");
        if (m.params() != null) {
            m.params().forEach(p -> data.add(p == null ? "" : p));
        }
        String headerType = adaHeaderType(m.headerType());
        if (headerType != null && m.header() != null && !m.header().isBlank()) {
            body.put("headerType", headerType);
            body.put("header", m.header());
        }
        if (m.buttonParams() != null && !m.buttonParams().isEmpty()) {
            ArrayNode buttons = body.putArray("templateButton");
            m.buttonParams().forEach(p -> buttons.addArray().add(p == null ? "" : p));
        }
        return body;
    }

    /** IMAGE / VIDEO → {@code image} (ADA dùng chung cho ảnh / video), DOCUMENT → {@code document}, TEXT → {@code text}. */
    static String adaHeaderType(String headerType) {
        if (headerType == null) {
            return null;
        }
        return switch (headerType.strip().toUpperCase(Locale.ROOT)) {
            case "IMAGE", "VIDEO" -> "image";
            case "DOCUMENT" -> "document";
            case "TEXT" -> "text";
            default -> null;
        };
    }

    static SendResult interpretSend(Reply r, long latencyMs) {
        if (r.status() == 200 && r.root() != null && r.root().isObject() && r.errorCode() == 0) {
            JsonNode data = r.root().path("data");
            String id = data.isArray() && !data.isEmpty() ? data.get(0).asText(null)
                    : data.isTextual() ? data.asText() : null;
            return new SendResult(ConnectionTestCode.OK, "ADA đã nhận gửi" + (id == null ? " — phản hồi không có mã tin" : ", mã tin " + id),
                    latencyMs, id, 0);
        }
        if (r.status() == 200 && (r.root() == null || !r.root().isObject())) {
            return new SendResult(ConnectionTestCode.PROTOCOL_ERROR, "HTTP 200, phản hồi gửi tin không phải JSON", latencyMs, null, null);
        }
        ConnectionTestCode code = r.tokenRejected() ? ConnectionTestCode.AUTH_FAILED : ConnectionTestCode.REJECTED;
        return new SendResult(code, detail(r) + hint(r.errorCode()), latencyMs, null, r.errorCode() == 0 ? null : r.errorCode());
    }

    /** Giải thích mã lỗi ADA nêu trong tài liệu. */
    static String hint(int errorCode) {
        return switch (errorCode) {
            case 11201 -> " (template chưa có hoặc Meta đang duyệt)";
            case 10702 -> " (số WhatsApp gửi đi chưa đăng ký ở ADA)";
            case 10202 -> " (thiếu tham số)";
            case 10002 -> " (token không hợp lệ)";
            default -> "";
        };
    }

    // ───────────── Gọi có token ─────────────

    @FunctionalInterface
    private interface RequestFactory {
        HttpRequest build(String token);
    }

    /** Lỗi mạng / cấu hình của một lần gọi (đã ghi nhật ký). */
    private static final class Failure extends Exception {
        private final ConnectionTestCode code;

        Failure(ConnectionTestCode code, String detail) {
            super(detail, null, false, false);
            this.code = code;
        }
    }

    /** Lấy token (đăng nhập nếu cần), gọi; token bị từ chối → đăng nhập lại và gọi lại một lần. */
    private Object call(Target t, String operation, RequestFactory factory, String body) throws Failure {
        String key = tokenKey(t);
        for (int attempt = 0; attempt < 2; attempt++) {
            Token token = tokens.get(key);
            if (token == null || !clock.instant().isBefore(token.expiresAt())) {
                Object login = login(t);
                if (login instanceof LoginFailure f) {
                    return f;
                }
                token = (Token) login;
                tokens.put(key, token);
            }
            Reply r = exchange(operation, factory.build(token.value()), body);
            if (r.tokenRejected() && attempt == 0) {
                tokens.remove(key, token);
                log.info("[WA-ADA] token {} bị từ chối (HTTP {}, errorCode={}) — đăng nhập lại", t, r.status(), r.errorCode());
                continue;
            }
            return r;
        }
        throw new IllegalStateException("không tới được");
    }

    /** Đăng nhập: {@link Token} hoặc {@link LoginFailure}. */
    private Object login(Target t) throws Failure {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("email", t.email());
        body.put("password", t.password());
        String json = body.toString();
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(url(t.apiUrl(), LOGIN_PATH)))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException e) {
            throw new Failure(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage());
        }
        Reply r = exchange("user/login", req, json);
        String token = r.status() == 200 && r.errorCode() == 0 ? token(r.root()) : null;
        if (token != null) {
            return new Token(token, clock.instant().plus(TOKEN_TTL));
        }
        if (r.status() == 200 && r.errorCode() == 0) {
            return new LoginFailure(ConnectionTestCode.PROTOCOL_ERROR, "Đăng nhập ADA: phản hồi không có token");
        }
        ConnectionTestCode code = r.status() >= 500 ? ConnectionTestCode.REJECTED : ConnectionTestCode.AUTH_FAILED;
        return new LoginFailure(code, "Đăng nhập ADA lỗi: " + detail(r));
    }

    private Reply exchange(String operation, HttpRequest req, String body) throws Failure {
        CallRecording call = CallRecording.start(calls, ExternalSystem.ADA_WHATSAPP, operation);
        try {
            call.request(req, body);
            HttpResponse<InputStream> res = call.send(http, req, HttpResponse.BodyHandlers.ofInputStream());
            String text = call.readText(res, MAX_RESPONSE_BYTES);
            JsonNode root;
            try {
                root = text == null || text.isBlank() ? null : JSON.readTree(text);
            } catch (IOException e) {
                root = null;
            }
            return new Reply(res.statusCode(), root, text);
        } catch (HttpConnectTimeoutException e) {
            throw new Failure(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không kết nối được ADA");
        } catch (HttpTimeoutException e) {
            throw new Failure(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây ADA không phản hồi");
        } catch (ConnectException e) {
            if (unresolved(e)) {
                throw new Failure(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host ADA");
            }
            throw new Failure(ConnectionTestCode.REFUSED, e.getMessage() == null ? "Connection refused" : e.getMessage());
        } catch (IOException e) {
            if (unresolved(e)) {
                throw new Failure(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host ADA");
            }
            throw new Failure(ConnectionTestCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure(ConnectionTestCode.ERROR, "Bị ngắt");
        } catch (IllegalArgumentException e) {
            call.failed(e);
            throw new Failure(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage());
        } finally {
            call.finish();
        }
    }

    /** Token ở gốc hoặc trong {@code data} (tài liệu không nêu khuôn phản hồi đăng nhập), hoặc {@code data} là chuỗi. */
    static String token(JsonNode root) {
        if (root == null || !root.isObject()) {
            return null;
        }
        for (JsonNode n : new JsonNode[] {root, root.path("data")}) {
            for (String f : new String[] {"token", "accessToken", "access_token"}) {
                if (n.path(f).isTextual() && !n.path(f).asText().isBlank()) {
                    return n.path(f).asText().strip();
                }
            }
        }
        JsonNode data = root.path("data");
        return data.isTextual() && !data.asText().isBlank() ? data.asText().strip() : null;
    }

    /** Khoá token: địa chỉ + email + băm mật khẩu (đổi mật khẩu → đăng nhập lại). */
    static String tokenKey(Target t) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(
                    String.valueOf(t.password()).getBytes(StandardCharsets.UTF_8));
            return url(t.apiUrl(), "") + "\u0000" + String.valueOf(t.email()).toLowerCase(Locale.ROOT) + "\u0000"
                    + HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code https://host/prod/} + {@code /message} → {@code https://host/prod/message}. */
    static String url(String apiUrl, String path) {
        String u = apiUrl == null ? "" : apiUrl.strip();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u + path;
    }

    private static String detail(Reply r) {
        int errorCode = r.errorCode();
        String message = r.message();
        return "HTTP " + r.status() + (errorCode != 0 ? ", errorCode=" + errorCode : "")
                + (message.isEmpty() ? "" : ": " + (message.length() > 300 ? message.substring(0, 300) : message));
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText("").strip();
        return s.isEmpty() ? null : s;
    }

    private static String upper(String s) {
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }

    private static boolean unresolved(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof UnresolvedAddressException || c instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
