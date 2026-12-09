package com.unitel.unicampaign.infra.gateway;

import com.unitel.unicampaign.domain.charging.ChargingGateway;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import lombok.extern.slf4j.Slf4j;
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
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gọi CGGW (Charging Gateway) qua SOAP. Hai hàm:
 * <ul>
 *   <li>{@code ProcessAuthen(username, password, cmd, providerid)} — chỉ xác thực, dùng cho "Kiểm tra kết nối";</li>
 *   <li>{@code processCharging(...)} — cộng / trừ tài khoản OCS của thuê bao, dùng cho "Cộng thử" và engine (đợt 3).</li>
 * </ul>
 * Request dựng theo mẫu đang chạy ở hệ thống khác của Unitel: SOAP 1.1, phần tử hàm KHÔNG gắn namespace, thứ tự
 * phần tử như mẫu, kèm {@code BalTypeID} / {@code AddDays} (WSDL của CGGW không khai hai phần tử này nhưng mẫu có).
 * SOAPAction lấy theo WSDL ({@code urn:processCharging}, {@code urn:ProcessAuthen}).
 * <p>
 * CGGW trả SOAP 1.2, phần tử gói tên {@code methodResponse} (không đúng tên trong WSDL) → đọc {@code return},
 * {@code ErrorCode}, {@code Description} theo tên, bỏ qua namespace. Ý nghĩa mã chưa được đội CGGW xác nhận:
 * {@code processCharging} chỉ coi là thành công khi {@code return = 0} và {@code ErrorCode} rỗng / 0; mọi giá trị
 * khác báo nguyên văn. {@code ProcessAuthen} với tài khoản thử trả {@code return=202} (09/12/2026, chưa rõ nghĩa).
 */
@Component
@Slf4j
public class CggwSoapClient implements ChargingGateway {

    /** Namespace khai trong envelope mẫu (không dùng cho phần tử nào — giữ cho giống mẫu). */
    static final String SAMPLE_NS = "http://ws.payment.mps.viettel.com/";
    static final String ACTION_CHARGE = "urn:processCharging";
    static final String ACTION_AUTHEN = "urn:ProcessAuthen";
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final Pattern FAULT_11 = Pattern.compile("<(?:\\w+:)?faultstring[^>]*>(.*?)</(?:\\w+:)?faultstring>", Pattern.DOTALL);
    private static final Pattern FAULT_12 = Pattern.compile(
            "<(?:\\w+:)?Reason\\b[^>]*>.*?<(?:\\w+:)?Text\\b[^>]*>(.*?)</(?:\\w+:)?Text>", Pattern.DOTALL);

    @Override
    public Result authenticate(Target t, String cmd) {
        String body = "<ProcessAuthen>"
                + el("username", t.username())
                + el("password", t.password())
                + el("cmd", cmd)
                + el("providerid", t.providerId())
                + "</ProcessAuthen>";
        Result r = call(t, ACTION_AUTHEN, body, false);
        log.info("[CGGW] ProcessAuthen {} → {} {}", t, r.code(), r.detail());
        return r;
    }

    @Override
    public Result charge(Target t, Charge c) {
        Result r = call(t, ACTION_CHARGE, chargeBody(t, c), true);
        log.info("[CGGW] processCharging {} {} {} BalTypeID={} AddDays={} requestId={} → {} {}", t,
                IsdnNormalizer.mask(c.msisdn()), c.amount(), c.balTypeId(), c.addDays(), c.requestId(), r.code(), r.detail());
        return r;
    }

    /** Phần thân {@code processCharging} — đúng thứ tự phần tử của request mẫu. */
    static String chargeBody(Target t, Charge c) {
        return "<processCharging>"
                + el("msisdn", c.msisdn())
                + el("charging", c.amount())
                + el("username", t.username())
                + el("password", t.password())
                + el("reqTime", c.reqTime())
                + el("providerid", t.providerId())
                + el("serviceId", t.serviceId())
                + el("requestId", c.requestId())
                + el("cmd", c.cmd())
                + el("BalTypeID", Integer.toString(c.balTypeId()))
                + el("AddDays", Integer.toString(c.addDays()))
                + el("contents", c.contents())
                + "</processCharging>";
    }

    static String envelope(String body) {
        return "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:ws=\"" + SAMPLE_NS + "\">"
                + "<soapenv:Header/><soapenv:Body>" + body + "</soapenv:Body></soapenv:Envelope>";
    }

    /** URL cấu hình có thể là địa chỉ WSDL ({@code …/vcgw?wsdl}) — POST tới địa chỉ service, bỏ {@code ?wsdl}. */
    static String endpoint(String url) {
        String u = url.strip();
        return u.toLowerCase(Locale.ROOT).endsWith("?wsdl") ? u.substring(0, u.length() - 5) : u;
    }

    private Result call(Target t, String action, String body, boolean charging) {
        long start = System.nanoTime();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(t.connectTimeout())
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint(t.url())))
                    .timeout(t.readTimeout())
                    .header("Content-Type", "text/xml; charset=utf-8")
                    .header("SOAPAction", "\"" + action + "\"")
                    .POST(HttpRequest.BodyPublishers.ofString(envelope(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
            String text;
            try (InputStream in = res.body()) {
                text = new String(in.readNBytes(MAX_RESPONSE_BYTES), StandardCharsets.UTF_8);
            }
            return interpret(res.statusCode(), text, elapsed(start), charging);
        } catch (HttpConnectTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + t.connectTimeout().toSeconds() + " giây không kết nối được", start);
        } catch (HttpTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + t.readTimeout().toSeconds() + " giây CGGW không phản hồi", start);
        } catch (ConnectException e) {
            if (unresolved(e)) {
                return fail(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host", start);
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

    /**
     * 401 / 403 → AUTH_FAILED; SOAP Fault (1.1 faultstring / 1.2 Reason) → REJECTED; HTTP khác 200 → REJECTED; 200 không
     * có phần tử {@code return} → PROTOCOL_ERROR. Còn lại:
     * <ul>
     *   <li>ProcessAuthen: OK (CGGW đã trả lời) kèm nguyên văn mã — ý nghĩa {@code return} chưa được xác nhận;</li>
     *   <li>processCharging: OK khi {@code return = 0} và {@code ErrorCode} rỗng / 0, ngược lại REJECTED kèm nguyên văn.</li>
     * </ul>
     */
    static Result interpret(int status, String body, long latencyMs, boolean charging) {
        String text = body == null ? "" : body;
        if (status == 401 || status == 403) {
            return new Result(ConnectionTestCode.AUTH_FAILED, "HTTP " + status, latencyMs, null, null, null);
        }
        String fault = firstGroup(FAULT_11, text);
        if (fault == null) {
            fault = firstGroup(FAULT_12, text);
        }
        if (fault != null) {
            return new Result(ConnectionTestCode.REJECTED, "SOAP Fault: " + unxml(fault.strip()), latencyMs, null, null, null);
        }
        if (status != 200) {
            return new Result(ConnectionTestCode.REJECTED, "HTTP " + status, latencyMs, null, null, null);
        }
        String ret = element(text, "return");
        if (ret == null) {
            return new Result(ConnectionTestCode.PROTOCOL_ERROR, "Phản hồi của CGGW không có phần tử return", latencyMs,
                    null, null, null);
        }
        String errorCode = element(text, "ErrorCode");
        String description = element(text, "Description");
        String raw = "return=" + show(ret) + ", ErrorCode=" + show(errorCode)
                + (description == null || description.isEmpty() ? "" : ", Description=" + description);
        if (!charging) {
            return new Result(ConnectionTestCode.OK, "CGGW đã trả lời ProcessAuthen: " + raw
                    + " (ý nghĩa mã chưa được CGGW xác nhận — tài khoản chỉ chắc đúng khi cộng thử thành công)",
                    latencyMs, ret, errorCode, description);
        }
        boolean success = "0".equals(ret) && (errorCode == null || errorCode.isEmpty() || "0".equals(errorCode));
        return new Result(success ? ConnectionTestCode.OK : ConnectionTestCode.REJECTED,
                (success ? "CGGW chấp nhận: " : "CGGW không chấp nhận: ") + raw, latencyMs, ret, errorCode, description);
    }

    private static String firstGroup(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** Nội dung phần tử đầu tiên tên {@code name} (bỏ qua namespace); null nếu không có, "" nếu rỗng / tự đóng. */
    static String element(String xml, String name) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + name + "(?:\\s[^>]*)?(?:/>|>(.*?)</(?:\\w+:)?" + name + ">)", Pattern.DOTALL)
                .matcher(xml);
        if (!m.find()) {
            return null;
        }
        return m.group(1) == null ? "" : unxml(m.group(1).strip());
    }

    private static String show(String v) {
        return v == null ? "(không có)" : v.isEmpty() ? "(rỗng)" : v;
    }

    static String el(String name, String value) {
        return "<" + name + ">" + SoapSendMtClient.xml(value) + "</" + name + ">";
    }

    private static String unxml(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&");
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
        return new Result(code, detail, elapsed(start), null, null, null);
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
