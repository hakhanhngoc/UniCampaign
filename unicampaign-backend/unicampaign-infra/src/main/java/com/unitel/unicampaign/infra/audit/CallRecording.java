package com.unitel.unicampaign.infra.audit;

import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import org.slf4j.MDC;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Ghi một lần gọi hệ thống ngoài: tạo bằng {@link #start} trên luồng gọi (lấy requestId / user / workspace từ MDC lúc
 * đó), điền request, gọi qua {@link #send} / {@link #readText} (tự ghi phản hồi hoặc lỗi), cuối cùng {@link #finish}
 * trong {@code finally}. Không bao giờ ném lỗi của chính nó ra ngoài.
 * <p>
 * Nội dung giữ NGUYÊN VĂN — không che mật khẩu / token (người dùng chọn 22/12/2026); chỉ API ở chế độ DEV mới trả ra.
 * Header request là những header UniCampaign đặt; Host / Content-Length / User-Agent do JDK HttpClient tự thêm không
 * nằm trong {@link HttpRequest#headers()} nên không có ở đây.
 */
public final class CallRecording {

    /** Khoá MDC do các filter của module web đặt (RequestIdFilter / JwtAuthenticationFilter / WorkspaceHeaderFilter). */
    static final String MDC_REQUEST_ID = "requestId";
    static final String MDC_USER_ID = "userId";
    static final String MDC_WORKSPACE_ID = "workspaceId";

    private final ExternalCallSink sink;
    private final ExternalSystem system;
    private final String operation;
    private final Instant startedAt = Instant.now();
    private final long t0 = System.nanoTime();
    private final String requestId;
    private final Long actorId;
    private final Long workspaceId;

    private String method;
    private String url;
    private String requestHeaders;
    private String requestBody;
    private Integer responseStatus;
    private String responseHeaders;
    private String responseBody;
    private Long responseLength;
    private String error;
    private boolean finished;

    private CallRecording(ExternalCallSink sink, ExternalSystem system, String operation) {
        this.sink = sink == null ? ExternalCallSink.NOOP : sink;
        this.system = system;
        this.operation = operation;
        this.requestId = blankToNull(MDC.get(MDC_REQUEST_ID));
        this.actorId = parseLong(MDC.get(MDC_USER_ID));
        this.workspaceId = parseLong(MDC.get(MDC_WORKSPACE_ID));
    }

    public static CallRecording start(ExternalCallSink sink, ExternalSystem system, String operation) {
        return new CallRecording(sink, system, operation);
    }

    /** Request HTTP: method, URL, header đã đặt và thân (chuỗi đúng như đã gửi; null nếu không có thân). */
    public CallRecording request(HttpRequest req, String body) {
        this.method = req.method();
        this.url = req.uri().toString();
        this.requestHeaders = headers(req.headers());
        this.requestBody = body;
        return this;
    }

    /** Request không phải HTTP (SMPP, SMTP…). */
    public CallRecording request(String method, String url, String headers, String body) {
        this.method = method;
        this.url = url;
        this.requestHeaders = headers;
        this.requestBody = body;
        return this;
    }

    /** Gửi và ghi mã + header phản hồi; lỗi mạng được ghi rồi ném lại nguyên vẹn để client xử lý như cũ. */
    public <T> HttpResponse<T> send(HttpClient client, HttpRequest req, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        try {
            HttpResponse<T> res = client.send(req, handler);
            response(res.statusCode(), headers(res.headers()));
            if (res.body() instanceof String s) {
                responseBody(s);
            } else if (res.body() instanceof byte[] b) {
                responseBody(new String(b, StandardCharsets.UTF_8));
            }
            return res;
        } catch (IOException | InterruptedException | RuntimeException e) {
            failed(e);
            throw e;
        }
    }

    /** Đọc tối đa {@code maxBytes} byte của thân phản hồi (UTF-8) như client vẫn làm, và ghi lại đúng phần đã đọc. */
    public String readText(HttpResponse<InputStream> res, int maxBytes) throws IOException {
        try (InputStream in = res.body()) {
            String text = new String(in.readNBytes(maxBytes), StandardCharsets.UTF_8);
            responseBody(text);
            return text;
        } catch (IOException | RuntimeException e) {
            failed(e);
            throw e;
        }
    }

    public CallRecording response(Integer status, String headers) {
        this.responseStatus = status;
        this.responseHeaders = headers;
        return this;
    }

    public CallRecording responseBody(String body) {
        this.responseBody = body;
        return this;
    }

    /** Độ dài thật của phản hồi khi {@link #responseBody} chỉ giữ phần đầu (stream). */
    public CallRecording responseLength(long length) {
        this.responseLength = length;
        return this;
    }

    /** Ghi lỗi: tên lớp + thông điệp của cả chuỗi nguyên nhân. */
    public CallRecording failed(Throwable e) {
        if (e == null) {
            return this;
        }
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (Throwable x = e; x != null && depth < 8; x = x.getCause() == x ? null : x.getCause(), depth++) {
            if (!sb.isEmpty()) {
                sb.append("\nCaused by: ");
            }
            sb.append(x.getClass().getName());
            if (x.getMessage() != null) {
                sb.append(": ").append(x.getMessage());
            }
        }
        this.error = sb.toString();
        return this;
    }

    public CallRecording failed(String message) {
        this.error = message;
        return this;
    }

    /** Gửi bản ghi đi (một lần; gọi lại không làm gì). */
    public void finish() {
        if (finished) {
            return;
        }
        finished = true;
        try {
            sink.record(new ExternalCallRecord(system, operation, method, url, requestHeaders, requestBody,
                    responseStatus, responseHeaders, responseBody, responseLength, error,
                    (System.nanoTime() - t0) / 1_000_000, startedAt,
                    requestId == null ? ExternalCallSource.ENGINE : ExternalCallSource.USER,
                    requestId, actorId, workspaceId));
        } catch (RuntimeException ignored) {
            // nhật ký hỏng không được làm hỏng lần gọi thật
        }
    }

    /** Mỗi giá trị một dòng {@code Tên: giá trị}, giữ thứ tự của JDK (tên header đã chuẩn hoá chữ thường). */
    public static String headers(HttpHeaders h) {
        if (h == null) {
            return null;
        }
        return h.map().entrySet().stream()
                .flatMap(e -> e.getValue().stream().map(v -> e.getKey() + ": " + v))
                .collect(Collectors.joining("\n"));
    }

    public static String headers(Map<String, List<String>> h) {
        return h.entrySet().stream()
                .flatMap(e -> e.getValue().stream().map(v -> e.getKey() + ": " + v))
                .collect(Collectors.joining("\n"));
    }

    /** Byte nhị phân (PDU SMPP) → hex, 16 byte mỗi dòng, có cột offset. */
    public static String hexDump(byte[] b) {
        if (b == null) {
            return null;
        }
        HexFormat hex = HexFormat.of().withUpperCase();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i += 16) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(String.format("%04X  ", i));
            int end = Math.min(b.length, i + 16);
            for (int j = i; j < end; j++) {
                sb.append(hex.toHexDigits(b[j]));
                if (j + 1 < end) {
                    sb.append(' ');
                }
            }
        }
        return sb.toString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static Long parseLong(String s) {
        try {
            return s == null || s.isBlank() ? null : Long.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
