package com.unitel.unicampaign.infra.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.wallet.UMoneyGateway;
import com.unitel.unicampaign.infra.audit.CallRecording;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Gọi API ví U-Money: cộng tiền ({@code creditAccount}, xem {@link #credit}) và lấy token OAuth2
 * ({@code POST {baseUrl}{tokenPath}}): client id / secret gửi bằng HTTP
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

    private ExternalCallSink calls = ExternalCallSink.NOOP;

    /** Nhật ký request / response nguyên văn (V30); test dựng bằng {@code new} thì không ghi. */
    @Autowired(required = false)
    public void setExternalCallSink(ExternalCallSink calls) {
        this.calls = calls == null ? ExternalCallSink.NOOP : calls;
    }

    @Override
    public Result authenticate(Target t) {
        Result r = fetchToken(t).result();
        log.info("[UMONEY] lấy token {} → {} {}", t, r.code(), r.detail());
        return r;
    }

    /** token = null khi không lấy được (lý do trong result). */
    record TokenFetch(String token, Result result) {
    }

    private static HttpClient http(Target t) {
        return HttpClient.newBuilder()
                .connectTimeout(t.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    TokenFetch fetchToken(Target t) {
        long start = System.nanoTime();
        CallRecording call = CallRecording.start(calls, ExternalSystem.UMONEY, "token");
        try {
            String form = tokenForm(t.username(), t.password());
            HttpRequest req = HttpRequest.newBuilder(URI.create(t.baseUrl() + t.tokenPath()))
                    .timeout(t.readTimeout())
                    .header("Authorization", basic(t.clientId(), t.clientSecret()))
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                    .build();
            call.request(req, form);
            HttpResponse<InputStream> res = call.send(http(t), req, HttpResponse.BodyHandlers.ofInputStream());
            String text = call.readText(res, MAX_RESPONSE_BYTES);
            Result r = interpret(res.statusCode(), text, elapsed(start));
            return new TokenFetch(r.ok() ? accessToken(text) : null, r);
        } catch (Exception e) {
            call.failed(e);
            return new TokenFetch(null, failure(e, t, start));
        } finally {
            call.finish();
        }
    }

    /** Lỗi khi gọi U-Money → kết quả kiểm tra kết nối. */
    private static Result failure(Exception ex, Target t, long start) {
        Result r;
        try {
            throw ex;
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
        } catch (Exception e) {
            r = fail(ConnectionTestCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage(), start);
        }
        return r;
    }

    private static String accessToken(String body) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode token = root.findValue("access_token");
            if (token == null) {
                token = root.findValue("accessToken");
            }
            return token == null ? null : token.asText();
        } catch (IOException e) {
            return null;
        }
    }

    // ───────────── Cộng tiền (creditAccount) ─────────────

    /** Mã thành công U-Money đang trả (tài liệu chưa chốt mã chuẩn). */
    static final Set<String> CREDIT_SUCCESS = Set.of("00", "0", "00000");
    /**
     * Mã U-Money trả khi từ chối mà chưa cộng tiền và nên gửi lại: token hết hạn, và (thấy trên môi trường thật
     * 23/12/2026) "service config not found" ở lần cộng đầu tiên vào một số — lần sau vào cùng số thì thành công.
     */
    static final String RETRY_CODE = "99998";
    /** merchantTransDate: yyyyMMddHHmmss giờ Lào. */
    private static final DateTimeFormatter TRANS_DATE = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Override
    public CreditResult credit(Target t, String creditPath, String language, CreditRequest req) {
        long start = System.nanoTime();
        CreditRequest sent = req;
        CreditAttempt first = null;
        CreditResult r;
        TokenFetch tf = fetchToken(t);
        if (tf.token() == null) {
            r = new CreditResult(CreditStatus.FAILED, null, null, null, null, null,
                    "Không lấy được token: " + tf.result().detail(), elapsed(start));
        } else {
            r = postCredit(t, creditPath, language, req, tf.token(), start);
            if (r.status() == CreditStatus.FAILED && retryable(r)) {
                // U-Money đã từ chối rõ ràng → chưa cộng tiền. U-Money lưu cả mã của lần bị từ chối (gửi lại mã cũ → 10130
                // "Transaction Id duplicate"), nên gửi lại 1 lần với merchantTransId mới, kèm token mới.
                first = new CreditAttempt(req.merchantTransId(), req.merchantTransDate(), r.httpStatus(), r.responseCode(),
                        r.message(), r.detail());
                sent = req.withTransId(UUID.randomUUID().toString(), TRANS_DATE.format(ZonedDateTime.now(Times.ZONE)));
                TokenFetch again = fetchToken(t);
                CreditResult second = again.token() == null
                        ? new CreditResult(CreditStatus.FAILED, null, null, null, null, null,
                        "Không lấy được token mới: " + again.result().detail(), elapsed(start))
                        : postCredit(t, creditPath, language, sent, again.token(), start);
                r = new CreditResult(second.status(), second.httpStatus(), second.responseCode(), second.message(),
                        second.transId(), second.transDate(), "Lần 1 bị từ chối (" + first.detail()
                        + ") → gửi lại với merchantTransId mới: " + second.detail(), second.latencyMs());
            }
        }
        log.info("[UMONEY] cộng tiền {} Kip vào {} (merchantService={}, merchantTransId={}{}) → {} code={} transId={} {}",
                req.amount(), req.phoneNumber(), req.merchantService(), sent.merchantTransId(),
                first == null ? "" : ", lần 1 " + first.merchantTransId() + " bị từ chối", r.status(),
                r.responseCode(), r.transId(), r.detail());
        return r.sentAs(sent, first);
    }

    private static boolean retryable(CreditResult r) {
        return RETRY_CODE.equals(r.responseCode()) || Integer.valueOf(401).equals(r.httpStatus())
                || (r.message() != null && r.message().toLowerCase().contains("invalid access token"));
    }

    private CreditResult postCredit(Target t, String creditPath, String language, CreditRequest req, String token,
                                    long start) {
        CallRecording call = CallRecording.start(calls, ExternalSystem.UMONEY, "creditAccount");
        try {
            String json = creditBody(req);
            HttpRequest httpReq = HttpRequest.newBuilder(URI.create(t.baseUrl() + creditPath))
                    .timeout(t.readTimeout())
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Accept", "application/json")
                    .header("Accept-Language", language)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            call.request(httpReq, json);
            HttpResponse<InputStream> res = call.send(http(t), httpReq, HttpResponse.BodyHandlers.ofInputStream());
            return interpretCredit(res.statusCode(), call.readText(res, MAX_RESPONSE_BYTES), elapsed(start));
        } catch (HttpConnectTimeoutException e) {
            return creditFail(CreditStatus.FAILED, "Quá " + t.connectTimeout().toSeconds() + " giây không kết nối được", start);
        } catch (HttpTimeoutException e) {
            return creditFail(CreditStatus.UNKNOWN, "Quá " + t.readTimeout().toSeconds()
                    + " giây U-Money không phản hồi — có thể đã cộng tiền, đối soát bằng merchantTransId", start);
        } catch (ConnectException e) {
            return creditFail(CreditStatus.FAILED, unresolved(e) ? "Không phân giải được host"
                    : "Không kết nối được: " + (e.getMessage() == null ? "Connection refused" : e.getMessage()), start);
        } catch (IOException e) {
            return creditFail(CreditStatus.UNKNOWN, e.getClass().getSimpleName() + ": " + e.getMessage()
                    + " — có thể đã cộng tiền, đối soát bằng merchantTransId", start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return creditFail(CreditStatus.UNKNOWN, "Bị ngắt khi chờ U-Money — đối soát bằng merchantTransId", start);
        } catch (IllegalArgumentException e) {
            call.failed(e);
            return creditFail(CreditStatus.FAILED, "Cấu hình không hợp lệ: " + e.getMessage(), start);
        } finally {
            call.finish();
        }
    }

    static String creditBody(CreditRequest req) {
        var node = JSON.createObjectNode();
        node.put("phoneNumber", req.phoneNumber());
        node.put("merchantService", req.merchantService());
        node.put("amount", req.amount());
        node.put("merchantTransId", req.merchantTransId());
        node.put("merchantTransDate", req.merchantTransDate());
        node.put("content", req.content());
        return node.toString();
    }

    /**
     * Có responseCode: 00 / 0 / 00000 với HTTP 2xx → SUCCESS, mã khác → FAILED. Không có responseCode: HTTP 401 / 4xx →
     * FAILED (request bị từ chối), HTTP 2xx / 5xx hoặc thân không phải JSON → UNKNOWN (không biết U-Money đã cộng hay chưa).
     */
    static CreditResult interpretCredit(int status, String body, long latencyMs) {
        JsonNode root;
        try {
            root = body == null || body.isBlank() ? null : JSON.readTree(body);
        } catch (IOException e) {
            root = null;
        }
        boolean json = root != null && root.isObject();
        String code = json ? text(root.findValue("responseCode")) : "";
        String message = json ? text(root.findValue("message")) : "";
        String transId = json ? text(root.findValue("transId")) : "";
        String transDate = json ? text(root.findValue("transDate")) : "";
        boolean http2xx = status >= 200 && status < 300;
        if (!code.isEmpty()) {
            boolean ok = http2xx && CREDIT_SUCCESS.contains(code);
            String detail = (ok ? "Cộng tiền thành công" : "U-Money trả mã " + code) + (message.isEmpty() ? "" : ": " + message)
                    + (http2xx ? "" : " (HTTP " + status + ")");
            return new CreditResult(ok ? CreditStatus.SUCCESS : CreditStatus.FAILED, status, code, nz(message), nz(transId),
                    nz(transDate), truncate(detail, 300), latencyMs);
        }
        String error = json ? errorText(root) : "";
        if (status >= 400 && status < 500) {
            return new CreditResult(CreditStatus.FAILED, status, null, nz(error), null, null,
                    "HTTP " + status + (error.isEmpty() ? "" : ": " + error), latencyMs);
        }
        return new CreditResult(CreditStatus.UNKNOWN, status, null, nz(error), nz(transId), nz(transDate),
                "HTTP " + status + (json ? " không có responseCode" : " — phản hồi không phải JSON")
                        + " — không rõ đã cộng tiền chưa, đối soát bằng merchantTransId", latencyMs);
    }

    private static CreditResult creditFail(CreditStatus status, String detail, long start) {
        return new CreditResult(status, null, null, null, null, null, detail, elapsed(start));
    }

    private static String nz(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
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
