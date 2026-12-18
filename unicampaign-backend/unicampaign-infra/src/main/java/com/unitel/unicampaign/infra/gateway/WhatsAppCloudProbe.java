package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.domain.settings.ConnectionProbe.Result;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.WhatsAppProbe;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Kiểm tra kết nối WhatsApp Cloud API của Meta (V19): {@code GET {graph-url}/{apiVersion}/{phoneNumberId}
 * ?fields=display_phone_number,verified_name} với {@code Authorization: Bearer <access token>}. Chỉ đọc thông tin số
 * điện thoại doanh nghiệp, không gửi tin nào. Lỗi Graph API trả JSON {@code {"error":{"message","type","code"}}};
 * mã 190 = token hết hạn / sai.
 */
@Component
@Slf4j
public class WhatsAppCloudProbe implements WhatsAppProbe {

    /** OAuthException: token hết hạn, bị thu hồi hoặc sai. */
    static final int GRAPH_INVALID_TOKEN = 190;
    /** Thiếu quyền (10, 200–299). */
    static final int GRAPH_PERMISSION = 10;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String graphUrl;
    private final Duration timeout;

    public WhatsAppCloudProbe(@Value("${unicampaign.gateway.whatsapp-graph-url:https://graph.facebook.com}") String graphUrl,
                              @Value("${unicampaign.gateway.probe-timeout:PT5S}") Duration timeout) {
        this.graphUrl = graphUrl.endsWith("/") ? graphUrl.substring(0, graphUrl.length() - 1) : graphUrl;
        this.timeout = timeout;
    }

    @Override
    public Result probe(Target t) {
        long start = System.nanoTime();
        try {
            URI uri = URI.create(graphUrl + "/" + enc(t.apiVersion()) + "/" + enc(t.phoneNumberId())
                    + "?fields=display_phone_number,verified_name");
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(timeout)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(timeout)
                    .header("Authorization", "Bearer " + t.accessToken())
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Result r = interpret(res.statusCode(), res.body(), elapsed(start));
            log.info("[WA-PROBE] {} → {} {}", t, r.code(), r.detail());
            return r;
        } catch (HttpTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không phản hồi", start);
        } catch (ConnectException e) {
            if (e.getCause() instanceof UnresolvedAddressException) {
                return fail(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host Graph API", start);
            }
            return fail(ConnectionTestCode.REFUSED, e.getMessage() == null ? "Connection refused" : e.getMessage(), start);
        } catch (IOException e) {
            return fail(ConnectionTestCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage(), start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail(ConnectionTestCode.ERROR, "Bị ngắt", start);
        } catch (IllegalArgumentException e) {
            return fail(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage(), start);
        }
    }

    /** 200 → OK kèm tên đã xác minh + số hiển thị; lỗi Graph API đọc từ JSON {@code error}. */
    static Result interpret(int status, String body, long latencyMs) {
        JsonNode root;
        try {
            root = body == null || body.isBlank() ? null : JSON.readTree(body);
        } catch (IOException e) {
            root = null;
        }
        if (root == null || !root.isObject()) {
            return new Result(ConnectionTestCode.PROTOCOL_ERROR, "HTTP " + status + ", phản hồi không phải JSON của Graph API",
                    latencyMs);
        }
        if (status == 200 && !root.has("error")) {
            String name = root.path("verified_name").asText("");
            String phone = root.path("display_phone_number").asText("");
            String detail = (name + (phone.isEmpty() ? "" : " (" + phone + ")")).trim();
            return new Result(ConnectionTestCode.OK, detail.isEmpty() ? "Graph API trả thông tin số" : detail, latencyMs);
        }
        JsonNode err = root.path("error");
        int code = err.path("code").asInt(-1);
        String message = err.path("message").asText("");
        String detail = "HTTP " + status + (code >= 0 ? ", code=" + code : "") + (message.isEmpty() ? "" : ": " + message);
        if (status == 401 || code == GRAPH_INVALID_TOKEN || code == GRAPH_PERMISSION || (code >= 200 && code < 300)
                || "OAuthException".equals(err.path("type").asText("")) && status == 403) {
            return new Result(ConnectionTestCode.AUTH_FAILED, detail, latencyMs);
        }
        return new Result(ConnectionTestCode.REJECTED, detail, latencyMs);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static Result fail(ConnectionTestCode code, String detail, long start) {
        return new Result(code, detail, elapsed(start));
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
