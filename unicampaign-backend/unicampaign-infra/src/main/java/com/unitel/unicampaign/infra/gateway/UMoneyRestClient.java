package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * Gọi API ví U-Money. Hiện chỉ lấy token OAuth2 ({@code POST {baseUrl}{tokenPath}}): client id / secret gửi bằng HTTP
 * Basic, thân {@code application/x-www-form-urlencoded} gồm {@code grant_type=password}, {@code username},
 * {@code password} — theo cấu hình mẫu của hệ thống Unitel khác (khối {@code u-money.auth} / {@code u-money.param}).
 * <p>
 * Phản hồi đọc theo kiểu OAuth2: thành công khi có {@code access_token} (tìm cả trong đối tượng lồng, phòng trường hợp
 * U-Money bọc trong {@code data}); lỗi đọc {@code error} / {@code error_description} / {@code message}. Token không bao
 * giờ được ghi log hay trả ra ngoài.
 */
@Component
@Slf4j
public class UMoneyRestClient implements UMoneyGateway {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    /** Mã lỗi OAuth2 (RFC 6749 §5.2) nghĩa là sai client / tài khoản. */
    private static final Set<String> AUTH_ERRORS = Set.of("invalid_client", "invalid_grant", "unauthorized_client",
            "unauthorized", "access_denied");

    @Override
    public Result authenticate(Target t) {
        long start = System.nanoTime();
        Result r;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(t.connectTimeout())
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(t.baseUrl() + t.tokenPath()))
                    .timeout(t.readTimeout())
                    .header("Authorization", basic(t.clientId(), t.clientSecret()))
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(tokenForm(t.username(), t.password()), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
            String text;
            try (InputStream in = res.body()) {
                text = new String(in.readNBytes(MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
            }
            r = interpret(res.statusCode(), text, elapsed(start));
        } catch (HttpConnectTimeoutException e) {
            r = fail(ConnectionTestCode.TIMEOUT, "Quá " + t.connectTimeout().toSeconds() + " giây không kết nối được", start);
        } catch (HttpTimeoutException e) {
            r = fail(ConnectionTestCode.TIMEOUT, "Quá " + t.readTimeout().toSeconds() + " giây U-Money không phản hồi", start);
        } catch (ConnectException e) {
            r = unresolved(e) ? fail(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host", start)
                    : fail(ConnectionTestCode.REFUSED, e.getMessage() == null ? "Connection refused" : e.getMessage(), start);
        } catch (IOException e) {
            r = fail(ConnectionTestCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage(), start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            r = fail(ConnectionTestCode.ERROR, "Bị ngắt", start);
        } catch (IllegalArgumentException e) {
            r = fail(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage(), start);
        }
        log.info("[UMONEY] lấy token {} → {} {}", t, r.code(), r.detail());
        return r;
    }

    static String basic(String clientId, String clientSecret) {
        String raw = clientId + ":" + clientSecret;
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static String tokenForm(String username, String password) {
        return "grant_type=password&username=" + enc(username) + "&password=" + enc(password);
    }

    /**
     * 200 có {@code access_token} → OK (kèm token_type / expires_in nếu có). 401 / 403, hoặc mã lỗi OAuth2 sai client /
     * tài khoản → AUTH_FAILED. 200 không có token, hoặc không phải JSON → PROTOCOL_ERROR. HTTP khác → REJECTED.
     */
    static Result interpret(int status, String body, long latencyMs) {
        JsonNode root;
        try {
            root = body == null || body.isBlank() ? null : JSON.readTree(body);
        } catch (IOException e) {
            root = null;
        }
        boolean json = root != null && root.isObject();
        String error = json ? errorText(root) : "";
        String errorCode = json ? text(root.findValue("error")) : "";

        if (status == 200 && json) {
            JsonNode token = root.findValue("access_token");
            if (token == null) {
                token = root.findValue("accessToken");
            }
            if (token != null && token.isTextual() && !token.asText().isBlank()) {
                List<String> info = new ArrayList<>();
                String type = text(root.findValue("token_type"));
                String expires = text(root.findValue("expires_in"));
                if (!type.isEmpty()) {
                    info.add("token_type=" + type);
                }
                if (!expires.isEmpty()) {
                    info.add("expires_in=" + expires + " s");
                }
                return new Result(ConnectionTestCode.OK,
                        "Lấy token thành công" + (info.isEmpty() ? "" : " (" + String.join(", ", info) + ")"), latencyMs);
            }
            // vài máy chủ trả 200 kèm mã lỗi OAuth2 thay vì 400
            return new Result(AUTH_ERRORS.contains(errorCode) ? ConnectionTestCode.AUTH_FAILED : ConnectionTestCode.PROTOCOL_ERROR,
                    "HTTP 200 nhưng phản hồi không có access_token" + (error.isEmpty() ? "" : ": " + error), latencyMs);
        }
        if (status == 200) {
            return new Result(ConnectionTestCode.PROTOCOL_ERROR, "HTTP 200 nhưng phản hồi không phải JSON", latencyMs);
        }
        String detail = "HTTP " + status + (error.isEmpty() ? "" : ": " + error);
        if (status == 401 || status == 403 || AUTH_ERRORS.contains(errorCode)) {
            return new Result(ConnectionTestCode.AUTH_FAILED, detail, latencyMs);
        }
        return new Result(ConnectionTestCode.REJECTED, detail, latencyMs);
    }

    /** error / error_description / message / description — nối bằng " — ", tối đa 300 ký tự. */
    private static String errorText(JsonNode root) {
        List<String> parts = new ArrayList<>();
        for (String f : List.of("error", "error_description", "message", "description")) {
            String v = text(root.get(f));
            if (!v.isEmpty() && !parts.contains(v)) {
                parts.add(v);
            }
        }
        String s = String.join(" — ", parts);
        return s.length() > 300 ? s.substring(0, 300) : s;
    }

    /** Chữ / số của nút JSON; "" khi không có hoặc là đối tượng / mảng. */
    private static String text(JsonNode n) {
        return n == null || n.isNull() || n.isContainerNode() ? "" : n.asText("").strip();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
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
