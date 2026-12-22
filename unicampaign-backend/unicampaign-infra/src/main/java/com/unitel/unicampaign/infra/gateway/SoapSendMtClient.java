package com.unitel.unicampaign.infra.gateway;

import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.MtGateway;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gửi tin MT qua web service SOAP {@code sendMT} của SMS gateway Unitel (ASMX, namespace {@code http://tempuri.org/}).
 * Request dựng theo mẫu gateway: {@code AuthHeader} (Username / Password) ở SOAP header; {@code SessionId},
 * {@code ServiceId}, {@code Status} lấy từ cấu hình đầu số (mặc định SessionId 0, Status 1); {@code ContentType = 1}
 * cố định vì nội dung luôn mã hoá hex UTF-16BE (4 chữ số hex mỗi ký tự — gửi được tiếng Lào / Việt).
 * <p>
 * {@code SOAPAction} gửi {@value #SOAP_ACTION} (chuẩn ASMX: namespace + tên hàm) — gateway SMS Unitel nhận và giao
 * tin với giá trị này (sendMTResult=0, 09/12/2026).
 */
@Component
@Slf4j
public class SoapSendMtClient implements MtGateway {

    static final String NS = "http://tempuri.org/";
    static final String SOAP_ACTION = NS + "sendMT";
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final Pattern FAULT = Pattern.compile("<(?:\\w+:)?faultstring[^>]*>(.*?)</(?:\\w+:)?faultstring>", Pattern.DOTALL);
    private static final Pattern RESULT = Pattern.compile("<(?:\\w+:)?sendMTResult[^>]*?(?:/>|>(.*?)</(?:\\w+:)?sendMTResult>)", Pattern.DOTALL);

    private final Duration timeout;
    private ExternalCallSink calls = ExternalCallSink.NOOP;

    public SoapSendMtClient(@Value("${unicampaign.gateway.send-timeout:PT15S}") Duration timeout) {
        this.timeout = timeout;
    }

    /** Nhật ký request / response nguyên văn (V30); test dựng bằng {@code new} thì không ghi. */
    @Autowired(required = false)
    public void setExternalCallSink(ExternalCallSink calls) {
        this.calls = calls == null ? ExternalCallSink.NOOP : calls;
    }

    @Override
    public SendResult sendMt(SoapTarget t, String sender, String receiver, String content) {
        long start = System.nanoTime();
        CallRecording call = CallRecording.start(calls, ExternalSystem.SMS_SOAP, "sendMT");
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(timeout)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            String envelope = envelope(t.username(), t.password(), t.serviceId(), t.sessionId(), t.status(), sender,
                    receiver, content);
            byte[] body = envelope.getBytes(StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create(t.url()))
                    .timeout(timeout)
                    .header("Content-Type", "text/xml; charset=utf-8")
                    .header("SOAPAction", "\"" + SOAP_ACTION + "\"")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            call.request(req, envelope);
            HttpResponse<InputStream> res = call.send(client, req, HttpResponse.BodyHandlers.ofInputStream());
            String text = call.readText(res, MAX_RESPONSE_BYTES);
            SendResult r = interpret(res.statusCode(), text, elapsed(start));
            log.info("[SOAP-MT] {} → {}: {} {}", t, maskIsdn(receiver), r.code(), r.detail());
            return r;
        } catch (HttpConnectTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không kết nối được", start);
        } catch (HttpTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không phản hồi", start);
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
            call.failed(e);
            return fail(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage(), start);
        } finally {
            call.finish();
        }
    }

    /** SOAP 1.1 envelope của {@code sendMT} — giữ đúng thứ tự phần tử như mẫu gateway. */
    static String envelope(String username, String password, String serviceId, String sessionId, String status,
                           String sender, String receiver, String content) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<soap:Envelope xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                + " xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\""
                + " xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">\n"
                + "  <soap:Header>\n"
                + "    <AuthHeader xmlns=\"" + NS + "\">\n"
                + "      <Username>" + xml(username) + "</Username>\n"
                + "      <Password>" + xml(password) + "</Password>\n"
                + "    </AuthHeader>\n"
                + "  </soap:Header>\n"
                + "  <soap:Body>\n"
                + "    <sendMT xmlns=\"" + NS + "\">\n"
                + "      <SessionId>" + xml(sessionId) + "</SessionId>\n"
                + "      <ServiceId>" + xml(serviceId) + "</ServiceId>\n"
                + "      <Sender>" + xml(sender) + "</Sender>\n"
                + "      <Receiver>" + xml(receiver) + "</Receiver>\n"
                + "      <ContentType>1</ContentType>\n"
                + "      <Content>" + utf16Hex(content) + "</Content>\n"
                + "      <Status>" + xml(status) + "</Status>\n"
                + "    </sendMT>\n"
                + "  </soap:Body>\n"
                + "</soap:Envelope>";
    }

    /** Mỗi đơn vị UTF-16 → 4 chữ số hex thường ("Là" → "004c00e0"), như ContentType = 1 của gateway. */
    static String utf16Hex(String s) {
        StringBuilder out = new StringBuilder(s == null ? 0 : s.length() * 4);
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                out.append(String.format("%04x", (int) s.charAt(i)));
            }
        }
        return out.toString();
    }

    static String xml(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * 401 / 403 → AUTH_FAILED; SOAP Fault (ASMX trả HTTP 500) → REJECTED kèm faultstring; HTTP khác 200 → REJECTED;
     * 200 có {@code sendMTResponse} → OK kèm {@code sendMTResult} (ý nghĩa mã do gateway quy định).
     */
    static SendResult interpret(int status, String body, long latencyMs) {
        if (status == 401 || status == 403) {
            return new SendResult(ConnectionTestCode.AUTH_FAILED, "HTTP " + status, latencyMs);
        }
        String text = body == null ? "" : body;
        Matcher fault = FAULT.matcher(text);
        if (fault.find()) {
            return new SendResult(ConnectionTestCode.REJECTED, "SOAP Fault: " + unxml(fault.group(1).strip()), latencyMs);
        }
        if (status != 200) {
            return new SendResult(ConnectionTestCode.REJECTED, "HTTP " + status, latencyMs);
        }
        if (!text.contains("sendMTResponse")) {
            return new SendResult(ConnectionTestCode.PROTOCOL_ERROR, "Phản hồi không phải sendMTResponse", latencyMs);
        }
        Matcher result = RESULT.matcher(text);
        String value = result.find() && result.group(1) != null ? unxml(result.group(1).strip()) : "";
        return new SendResult(ConnectionTestCode.OK, "Gateway đã nhận yêu cầu, sendMTResult=" + (value.isEmpty() ? "(rỗng)" : value),
                latencyMs, value.isEmpty() ? null : value);
    }

    private static String unxml(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    private static String maskIsdn(String isdn) {
        return isdn == null || isdn.length() <= 8 ? isdn
                : isdn.substring(0, 5) + "x".repeat(isdn.length() - 8) + isdn.substring(isdn.length() - 3);
    }

    private static boolean unresolved(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof UnresolvedAddressException || c instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }

    private static SendResult fail(ConnectionTestCode code, String detail, long start) {
        return new SendResult(code, detail, elapsed(start));
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
