package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.AudienceException;
import com.unitel.unicampaign.domain.audience.AudienceException.Kind;
import com.unitel.unicampaign.domain.audience.Bccs3Gateway;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Gọi BCCS3 Audience API theo "Tài liệu API tích hợp": header {@code x-api-key}, phản hồi bọc {@code {success, data}},
 * {@code POST /audiences/stream} trả {@code application/x-ndjson} (mỗi dòng một JSON). Định dạng chi tiết của
 * {@code data} (tài liệu không ghi) đọc theo bộ Postman của nhà phát triển như LaoAds: danh sách bảng là mảng chuỗi
 * hoặc đối tượng {@code tableName / name}; cột là {@code colName / columnName / name} + {@code dataType / type}; verify
 * là {@code {valid, message}}.
 * <p>
 * Stream không có read-timeout của HttpClient nên dùng watchdog: quá {@code streamIdleTimeout} không có dòng mới thì
 * đóng kết nối → {@link Kind#TIMEOUT}. Lỗi do {@link RowHandler} ném ra (vd vượt giới hạn dòng) đi thẳng ra ngoài, kết
 * nối được đóng. API key không bao giờ ghi log.
 */
@Component
public class Bccs3HttpClient implements Bccs3Gateway {

    static final String API_KEY_HEADER = "x-api-key";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> ROW = new TypeReference<>() {
    };
    private static final int MAX_ERROR_BYTES = 4096;
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "bccs3-stream-watchdog");
        t.setDaemon(true);
        return t;
    });

    /** Chu kỳ watchdog kiểm stream đứng — tách ra để test chạy nhanh. */
    private final Duration watchdogTick;

    public Bccs3HttpClient() {
        this(Duration.ofSeconds(1));
    }

    Bccs3HttpClient(Duration watchdogTick) {
        this.watchdogTick = watchdogTick;
    }

    @Override
    public List<String> tables(Target t) {
        JsonNode data = getJson(t, "/catalog/tables");
        List<String> out = new ArrayList<>();
        if (data.isArray()) {
            for (JsonNode n : data) {
                String name = n.isTextual() ? n.asText() : text(n, "tableName", "name");
                if (name != null && !name.isBlank()) {
                    out.add(name);
                }
            }
        } else {
            throw new AudienceException(Kind.PROTOCOL, "Danh sách bảng không phải mảng JSON");
        }
        return out;
    }

    @Override
    public List<RawColumn> columns(Target t, String table) {
        JsonNode data = getJson(t, "/catalog/tables/" + URLEncoder.encode(table, StandardCharsets.UTF_8).replace("+", "%20")
                + "/columns");
        if (!data.isArray()) {
            throw new AudienceException(Kind.PROTOCOL, "Danh sách cột không phải mảng JSON");
        }
        List<RawColumn> out = new ArrayList<>();
        for (JsonNode n : data) {
            String name = n.isTextual() ? n.asText() : text(n, "colName", "columnName", "name");
            if (name != null && !name.isBlank()) {
                out.add(new RawColumn(name, n.isTextual() ? null : text(n, "dataType", "type")));
            }
        }
        return out;
    }

    @Override
    public Audience.VerifyResult verify(Target t, Audience.Request request) {
        HttpResponse<String> res = send(t, post(t, "/audiences/verify", body(request), "application/json", t.readTimeout()),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode root = parse(res.body());
        if (res.statusCode() == 400 || res.statusCode() == 422) {
            // service từ chối request (bảng / cột / giá trị sai) → không hợp lệ, không phải mất kết nối
            return new Audience.VerifyResult(false, message(root, "HTTP " + res.statusCode()));
        }
        check(res.statusCode(), root);
        if (root.has("success") && !root.path("success").asBoolean(true)) {
            return new Audience.VerifyResult(false, message(root, null));
        }
        JsonNode data = root.has("data") ? root.path("data") : root;
        return new Audience.VerifyResult(data.path("valid").asBoolean(false), text(data, "message", "reason"));
    }

    @Override
    public long stream(Target t, Audience.Request request, RowHandler handler) {
        // thời gian chờ header của stream = thời gian chờ dòng: BCCS3 có thể chạy truy vấn xong mới trả header
        HttpRequest req = post(t, "/audiences/stream", body(request), "application/x-ndjson", t.streamIdleTimeout());
        HttpResponse<InputStream> res = send(t, req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() >= 300) {
            String text;
            try (InputStream in = res.body()) {
                text = new String(in.readNBytes(MAX_ERROR_BYTES), StandardCharsets.UTF_8);
            } catch (IOException e) {
                text = "";
            }
            check(res.statusCode(), parse(text));
        }
        AtomicLong lastLine = new AtomicLong(System.nanoTime());
        AtomicBoolean idleClosed = new AtomicBoolean(false);
        long idleNanos = t.streamIdleTimeout().toNanos();
        InputStream body = res.body();
        long tick = Math.max(10, watchdogTick.toMillis());
        ScheduledFuture<?> guard = WATCHDOG.scheduleAtFixedRate(() -> {
            if (System.nanoTime() - lastLine.get() > idleNanos && idleClosed.compareAndSet(false, true)) {
                try {
                    body.close();                             // readLine() thoát bằng IOException
                } catch (IOException ignored) {
                    // đã đóng
                }
            }
        }, tick, tick, TimeUnit.MILLISECONDS);
        long count = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lastLine.set(System.nanoTime());
                if (line.isBlank()) {
                    continue;
                }
                Map<String, Object> row;
                try {
                    row = JSON.readValue(line, ROW);
                } catch (IOException e) {
                    throw new AudienceException(Kind.PROTOCOL, "Dòng " + (count + 1) + " của stream không phải JSON");
                }
                if (row == null) {
                    throw new AudienceException(Kind.PROTOCOL, "Dòng " + (count + 1) + " của stream không phải JSON");
                }
                handler.row(row);
                count++;
            }
        } catch (IOException e) {
            if (idleClosed.get()) {
                throw new AudienceException(Kind.TIMEOUT, "Stream quá " + t.streamIdleTimeout().toSeconds()
                        + " giây không có dữ liệu (đã đọc " + count + " dòng)", e);
            }
            throw new AudienceException(Kind.UNAVAILABLE, "Stream bị ngắt sau " + count + " dòng: " + e.getMessage(), e);
        } finally {
            guard.cancel(false);
        }
        return count;
    }

    // ───────────── HTTP ─────────────

    private JsonNode getJson(Target t, String path) {
        HttpRequest req = base(t, path, t.readTimeout()).header("Accept", "application/json").GET().build();
        HttpResponse<String> res = send(t, req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        check(res.statusCode(), parse(res.body()));
        JsonNode root;
        try {
            root = res.body() == null || res.body().isBlank() ? null : JSON.readTree(res.body());
        } catch (IOException e) {
            root = null;
        }
        if (root == null) {
            throw new AudienceException(Kind.PROTOCOL, "Phản hồi không phải JSON");
        }
        if (root.has("success") && !root.path("success").asBoolean(true)) {
            throw new AudienceException(Kind.BAD_REQUEST, message(root, "success=false"));
        }
        return root.has("data") ? root.path("data") : root;
    }

    private HttpRequest post(Target t, String path, String json, String accept, Duration timeout) {
        return base(t, path, timeout)
                .header("Content-Type", "application/json")
                .header("Accept", accept)
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
    }

    private static HttpRequest.Builder base(Target t, String path, Duration timeout) {
        URI uri;
        try {
            uri = URI.create(t.baseUrl() + path);
        } catch (IllegalArgumentException e) {
            throw new AudienceException(Kind.UNAVAILABLE, "URL không hợp lệ");
        }
        return HttpRequest.newBuilder(uri).timeout(timeout).header(API_KEY_HEADER, t.apiKey());
    }

    private static <T> HttpResponse<T> send(Target t, HttpRequest req, HttpResponse.BodyHandler<T> handler) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(t.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        try {
            return http.send(req, handler);
        } catch (HttpConnectTimeoutException e) {
            throw new AudienceException(Kind.TIMEOUT, "Quá " + t.connectTimeout().toSeconds() + " giây không kết nối được", e);
        } catch (HttpTimeoutException e) {
            throw new AudienceException(Kind.TIMEOUT, "Quá thời gian chờ BCCS3 phản hồi", e);
        } catch (ConnectException e) {
            throw new AudienceException(Kind.UNAVAILABLE, "Không kết nối được " + req.uri().getHost()
                    + (req.uri().getPort() > 0 ? ":" + req.uri().getPort() : ""), e);
        } catch (IOException e) {
            throw new AudienceException(Kind.UNAVAILABLE, e.getClass().getSimpleName() + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AudienceException(Kind.UNAVAILABLE, "Bị ngắt", e);
        } catch (IllegalArgumentException e) {
            throw new AudienceException(Kind.UNAVAILABLE, "URL không hợp lệ", e);
        }
    }

    static void check(int status, JsonNode root) {
        if (status == 401 || status == 403) {
            throw new AudienceException(Kind.UNAUTHORIZED, "HTTP " + status);
        }
        if (status == 400 || status == 404 || status == 422) {
            throw new AudienceException(Kind.BAD_REQUEST, message(root, "HTTP " + status));
        }
        if (status >= 300) {
            String m = message(root, null);
            throw new AudienceException(Kind.UNAVAILABLE, "HTTP " + status + (m == null ? "" : " " + m));
        }
    }

    // ───────────── JSON ─────────────

    /** JSON gửi verify / stream; {@code conditions} luôn là mảng (tài liệu: không có điều kiện thì gửi []). */
    static String body(Audience.Request request) {
        ObjectNode n = JSON.valueToTree(request);
        if (!n.path("conditions").isArray()) {
            n.set("conditions", JSON.createArrayNode());
        }
        try {
            return JSON.writeValueAsString(n);
        } catch (IOException e) {
            throw new AudienceException(Kind.PROTOCOL, "Không tạo được JSON request", e);
        }
    }

    private static JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return JSON.createObjectNode();
        }
        try {
            JsonNode n = JSON.readTree(body);
            return n == null ? JSON.createObjectNode() : n;
        } catch (IOException e) {
            return JSON.createObjectNode().put("message", body.length() > 300 ? body.substring(0, 300) : body);
        }
    }

    private static String message(JsonNode root, String fallback) {
        String m = text(root, "message", "error", "detail");
        return m == null || m.isBlank() ? fallback : m;
    }

    private static String text(JsonNode n, String... keys) {
        for (String k : keys) {
            JsonNode v = n.get(k);
            if (v != null && !v.isNull() && !v.isContainerNode()) {
                return v.asText();
            }
        }
        return null;
    }
}
