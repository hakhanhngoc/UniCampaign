package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.settings.ConnectionProbe.Result;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.WhatsAppProbe;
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
import java.time.Duration;

/**
 * Kiểm tra kết nối ADA WhatsApp Business API (V28, theo "WABA API Collection Guide" v2.4 của ADA): đăng nhập
 * {@code POST {apiUrl}/user/login} với {@code {"email","password"}} — thành công thì ADA cấp token (hết hạn sau 24 giờ).
 * Không gửi tin, không giữ token. Tài liệu không mô tả phản hồi của API đăng nhập, nên: HTTP 200 và {@code errorCode}
 * không có / bằng 0 là thành công; lỗi đọc theo khuôn phản hồi lỗi chung của ADA {@code {"status","errorCode","message"}}.
 * Token không bao giờ được ghi log hay trả ra ngoài.
 */
@Component
@Slf4j
public class AdaWhatsAppProbe implements WhatsAppProbe {

    static final String LOGIN_PATH = "/user/login";
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Duration timeout;

    private ExternalCallSink calls = ExternalCallSink.NOOP;

    /** Nhật ký request / response nguyên văn (V30); test dựng bằng {@code new} thì không ghi. */
    @Autowired(required = false)
    public void setExternalCallSink(ExternalCallSink calls) {
        this.calls = calls == null ? ExternalCallSink.NOOP : calls;
    }

    public AdaWhatsAppProbe(@Value("${unicampaign.gateway.probe-timeout:PT5S}") Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public Result probe(Target t) {
        long start = System.nanoTime();
        CallRecording call = CallRecording.start(calls, ExternalSystem.ADA_WHATSAPP, "user/login");
        try (HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()) {
            ObjectNode body = JsonNodeFactory.instance.objectNode();
            body.put("email", t.email());
            body.put("password", t.password());
            String json = JSON.writeValueAsString(body);
            HttpRequest req = HttpRequest.newBuilder(URI.create(loginUrl(t.apiUrl())))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            call.request(req, json);
            HttpResponse<InputStream> res = call.send(client, req, HttpResponse.BodyHandlers.ofInputStream());
            String text = call.readText(res, MAX_RESPONSE_BYTES);
            Result r = interpret(res.statusCode(), text, elapsed(start));
            log.info("[WA-ADA] đăng nhập {} → {} {}", t, r.code(), r.detail());
            return r;
        } catch (HttpConnectTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không kết nối được ADA", start);
        } catch (HttpTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây ADA không phản hồi", start);
        } catch (ConnectException e) {
            if (unresolved(e)) {
                return fail(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host ADA", start);
            }
            return fail(ConnectionTestCode.REFUSED, e.getMessage() == null ? "Connection refused" : e.getMessage(), start);
        } catch (IOException e) {
            return fail(ConnectionTestCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage(), start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail(ConnectionTestCode.ERROR, "Bị ngắt", start);
        } catch (IllegalArgumentException e) {
            call.failed(e);
            return fail(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage(), start);
        } finally {
            call.finish();
        }
    }

    /** {@code https://host/prod} hoặc {@code https://host/prod/} → {@code https://host/prod/user/login}. */
    static String loginUrl(String apiUrl) {
        String u = apiUrl.strip();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u + LOGIN_PATH;
    }

    /**
     * 200 + {@code errorCode} không có / 0 → OK; 4xx (API đăng nhập chỉ nhận email / mật khẩu) hoặc 200 kèm
     * {@code errorCode} khác 0 → AUTH_FAILED; HTTP khác → REJECTED; 200 không phải JSON → PROTOCOL_ERROR. Chi tiết chỉ
     * gồm mã + {@code message} của ADA, không bao giờ có token.
     */
    static Result interpret(int status, String body, long latencyMs) {
        JsonNode root;
        try {
            root = body == null || body.isBlank() ? null : JSON.readTree(body);
        } catch (IOException e) {
            root = null;
        }
        boolean json = root != null && root.isObject();
        int errorCode = json && root.hasNonNull("errorCode") ? root.path("errorCode").asInt(-1) : 0;
        String message = json ? root.path("message").asText("").strip() : "";
        if (status == 200) {
            if (!json) {
                return new Result(ConnectionTestCode.PROTOCOL_ERROR, "HTTP 200, phản hồi đăng nhập không phải JSON", latencyMs);
            }
            if (errorCode == 0) {
                return new Result(ConnectionTestCode.OK, "Đăng nhập ADA thành công"
                        + (hasToken(root) ? " — đã nhận token (hết hạn sau 24 giờ)" : " — phản hồi không thấy trường token"),
                        latencyMs);
            }
            return new Result(ConnectionTestCode.AUTH_FAILED, detail(status, errorCode, message), latencyMs);
        }
        if (status >= 400 && status < 500) {
            return new Result(ConnectionTestCode.AUTH_FAILED, detail(status, errorCode, message), latencyMs);
        }
        return new Result(ConnectionTestCode.REJECTED, detail(status, errorCode, message), latencyMs);
    }

    private static String detail(int status, int errorCode, String message) {
        return "HTTP " + status + (errorCode != 0 ? ", errorCode=" + errorCode : "")
                + (message.isEmpty() ? "" : ": " + (message.length() > 300 ? message.substring(0, 300) : message));
    }

    /** Token có thể nằm ở gốc hoặc trong {@code data} (tài liệu không nêu khuôn phản hồi). */
    private static boolean hasToken(JsonNode root) {
        for (JsonNode n : new JsonNode[] {root, root.path("data")}) {
            for (String f : new String[] {"token", "accessToken", "access_token"}) {
                if (n.path(f).isTextual() && !n.path(f).asText().isBlank()) {
                    return true;
                }
            }
        }
        return root.path("data").isTextual() && !root.path("data").asText().isBlank();
    }

    private static boolean unresolved(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof UnresolvedAddressException || c instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }

    private static Result fail(ConnectionTestCode code, String detail, long start) {
        return new Result(code, detail, elapsed(start));
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
