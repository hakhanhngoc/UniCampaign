package com.unitel.unicampaign.infra.gateway;

import com.unitel.unicampaign.domain.settings.ConnectionProbe;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.GatewayProtocol;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kiểm tra kết nối gateway thật (chỉ Super Admin gọi được, qua API kiểm tra kết nối của đầu số):
 * <ul>
 *   <li>SMPP 3.4: mở TCP, gửi {@code bind_transceiver}, đọc {@code bind_transceiver_resp} → OK / sai tài khoản / bị từ chối,
 *       rồi {@code unbind} và đóng. Không gửi tin nào.</li>
 *   <li>HTTP: {@code GET} URL (Basic auth nếu có user, Bearer nếu chỉ có mật khẩu/token), không theo redirect.</li>
 *   <li>SOAP sendMT: mở TCP tới host:port của URL, rồi thử {@code GET <url>?WSDL} để báo thêm. Không gửi tin nào.</li>
 * </ul>
 */
@Component
@Slf4j
public class GatewayConnectionProbe implements ConnectionProbe {

    static final int BIND_TRANSCEIVER = 0x00000009;
    static final int BIND_TRANSCEIVER_RESP = 0x80000009;
    static final int UNBIND = 0x00000006;
    static final int GENERIC_NACK = 0x80000000;
    static final int ESME_RINVPASWD = 0x0000000E;
    static final int ESME_RINVSYSID = 0x0000000F;
    private static final byte INTERFACE_VERSION_34 = 0x34;
    /** WSDL của ASMX vài chục KB — đọc tối đa 2 MB là đủ để tìm sendMT. */
    private static final int MAX_WSDL_BYTES = 2 * 1024 * 1024;
    private static final Pattern SEND_MT_ACTION = Pattern.compile("soapAction=\"([^\"]*sendMT)\"");
    /** Gốc tài liệu WSDL: {@code <wsdl:definitions …>} hoặc {@code <definitions …>}. */
    private static final Pattern WSDL_ROOT = Pattern.compile("<(?:\\w+:)?definitions[\\s>]");

    private final Duration timeout;

    public GatewayConnectionProbe(@Value("${unicampaign.gateway.probe-timeout:PT5S}") Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public Result probe(Target t) {
        long start = System.nanoTime();
        try {
            Result r = switch (t.protocol()) {
                case HTTP -> http(t, start);
                case SOAP -> soap(t, start);
                case SMPP -> smpp(t, start);
            };
            log.info("[GW-PROBE] {} → {} {}", t, r.code(), r.detail());
            return r;
        } catch (UnknownHostException | UnresolvedAddressException e) {
            return fail(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host", start);
        } catch (SocketTimeoutException | HttpTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không phản hồi", start);
        } catch (ConnectException e) {
            // HttpClient bọc lỗi DNS trong ConnectException (cause UnresolvedAddressException)
            if (unresolved(e)) {
                return fail(ConnectionTestCode.UNKNOWN_HOST, "Không phân giải được host", start);
            }
            return fail(ConnectionTestCode.REFUSED, e.getMessage() == null ? "Connection refused" : e.getMessage(), start);
        } catch (EOFException e) {
            return fail(ConnectionTestCode.PROTOCOL_ERROR, "Gateway đóng kết nối trước khi phản hồi", start);
        } catch (IOException e) {
            return fail(ConnectionTestCode.ERROR, e.getClass().getSimpleName() + ": " + e.getMessage(), start);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail(ConnectionTestCode.ERROR, "Bị ngắt", start);
        } catch (IllegalArgumentException e) {
            return fail(ConnectionTestCode.ERROR, "Cấu hình không hợp lệ: " + e.getMessage(), start);
        }
    }

    // ───────────── SMPP 3.4 ─────────────

    private Result smpp(Target t, long start) throws IOException {
        int ms = (int) timeout.toMillis();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(t.host(), t.port()), ms);
            s.setSoTimeout(ms);
            OutputStream out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());
            out.write(bindTransceiver(t.username(), t.password(), t.systemType(), 1));
            out.flush();
            int[] header = readPdu(in);
            long latency = elapsed(start);
            Result r = interpretBindResponse(header[0], header[1], latency);
            if (r.ok()) {
                try {
                    out.write(header(16, UNBIND, 0, 2));
                    out.flush();
                    readPdu(in);
                } catch (IOException ignored) {
                    // unbind chỉ là dọn dẹp
                }
            }
            return r;
        }
    }

    /** {@code bind_transceiver}: header + system_id, password, system_type, interface_version, addr_ton, addr_npi, address_range. */
    static byte[] bindTransceiver(String systemId, String password, String systemType, int sequence) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        cString(body, systemId);
        cString(body, password);
        cString(body, systemType);
        body.write(INTERFACE_VERSION_34);
        body.write(0); // addr_ton
        body.write(0); // addr_npi
        cString(body, null); // address_range
        byte[] b = body.toByteArray();
        return ByteBuffer.allocate(16 + b.length).put(header(16 + b.length, BIND_TRANSCEIVER, 0, sequence)).put(b).array();
    }

    static Result interpretBindResponse(int commandId, int status, long latencyMs) {
        String hex = String.format("0x%08X", status);
        if (commandId == GENERIC_NACK) {
            return new Result(ConnectionTestCode.PROTOCOL_ERROR, "generic_nack status=" + hex, latencyMs);
        }
        if (commandId != BIND_TRANSCEIVER_RESP) {
            return new Result(ConnectionTestCode.PROTOCOL_ERROR, String.format("PDU lạ command_id=0x%08X", commandId), latencyMs);
        }
        if (status == 0) {
            return new Result(ConnectionTestCode.OK, "bind_transceiver thành công", latencyMs);
        }
        if (status == ESME_RINVPASWD || status == ESME_RINVSYSID) {
            return new Result(ConnectionTestCode.AUTH_FAILED,
                    (status == ESME_RINVPASWD ? "Sai mật khẩu" : "Sai system_id") + " (status=" + hex + ")", latencyMs);
        }
        return new Result(ConnectionTestCode.REJECTED, "bind_transceiver_resp status=" + hex, latencyMs);
    }

    /** Đọc 1 PDU, trả [command_id, command_status]; bỏ qua phần thân. */
    private static int[] readPdu(DataInputStream in) throws IOException {
        int length = in.readInt();
        int commandId = in.readInt();
        int status = in.readInt();
        in.readInt(); // sequence_number
        if (length < 16 || length > 64 * 1024) {
            throw new EOFException("command_length bất thường: " + length);
        }
        in.skipNBytes(length - 16L);
        return new int[]{commandId, status};
    }

    private static byte[] header(int length, int commandId, int status, int sequence) {
        return ByteBuffer.allocate(16).putInt(length).putInt(commandId).putInt(status).putInt(sequence).array();
    }

    private static void cString(ByteArrayOutputStream out, String s) {
        if (s != null) {
            out.writeBytes(s.getBytes(StandardCharsets.US_ASCII));
        }
        out.write(0);
    }

    // ───────────── HTTP ─────────────

    private Result http(Target t, long start) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(t.url())).timeout(timeout).GET();
        if (t.username() != null && !t.username().isBlank()) {
            String token = t.username() + ":" + (t.password() == null ? "" : t.password());
            req.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(token.getBytes(StandardCharsets.UTF_8)));
        } else if (t.password() != null && !t.password().isBlank()) {
            req.header("Authorization", "Bearer " + t.password());
        }
        try {
            HttpResponse<Void> res = client.send(req.build(), HttpResponse.BodyHandlers.discarding());
            return interpretHttpStatus(res.statusCode(), elapsed(start));
        } catch (HttpConnectTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không kết nối được", start);
        }
    }

    // ───────────── SOAP sendMT ─────────────

    /**
     * Gateway SOAP của Unitel chỉ trả lời {@code POST} sendMT — nhận {@code GET} là đóng kết nối, không có WSDL. Nên:
     * <ol>
     *   <li>mở TCP tới host:port của URL: xác nhận server tới được gateway (lỗi hay gặp nhất là firewall chưa mở);</li>
     *   <li>thử {@code GET <url>?WSDL} chỉ để báo thêm — xem {@link #interpretSoap}.</li>
     * </ol>
     * Không gửi tin nên KHÔNG kiểm tra được tài khoản / ServiceId (AuthHeader chỉ được xét khi gọi sendMT) — việc đó
     * là của "Gửi tin thử".
     */
    private Result soap(Target t, long start) throws IOException, InterruptedException {
        URI uri = URI.create(t.url());
        if (uri.getHost() == null) {
            throw new IllegalArgumentException("URL thiếu host");
        }
        int port = uri.getPort() > 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
        String where = uri.getHost() + ":" + port;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(uri.getHost(), port), (int) timeout.toMillis());
        } catch (SocketTimeoutException e) {
            return fail(ConnectionTestCode.TIMEOUT, "Quá " + timeout.toSeconds() + " giây không kết nối được tới " + where,
                    start);
        }
        long latency = elapsed(start);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(wsdlUrl(t.url()))).timeout(timeout).GET().build();
        try {
            HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
            String body;
            try (InputStream in = res.body()) {
                body = new String(in.readNBytes(MAX_WSDL_BYTES), StandardCharsets.UTF_8);
            }
            return interpretSoap(where, res.statusCode(), body, null, latency);
        } catch (HttpTimeoutException e) {
            return interpretSoap(where, null, null, "quá " + timeout.toSeconds() + " giây không trả lời GET", latency);
        } catch (IOException e) {
            // gateway Unitel: "HTTP/1.1 header parser received no bytes" — đóng kết nối ngay khi nhận GET
            return interpretSoap(where, null, null, "đóng kết nối khi nhận GET", latency);
        }
    }

    static String wsdlUrl(String url) {
        return url.contains("?") ? url : url + "?WSDL";
    }

    /**
     * TCP đã kết nối được. Chỉ coi là lỗi khi có bằng chứng chắc chắn sai dịch vụ: trả về WSDL mà không có
     * {@code sendMT} → PROTOCOL_ERROR. Không có WSDL (đóng kết nối, HTTP lỗi, quá giờ, trang khác) vẫn là OK — gateway
     * chỉ nhận POST là chuyện bình thường; detail nói rõ chuyện gì đã xảy ra.
     *
     * @param status  mã HTTP của GET ?WSDL, null nếu không có phản hồi HTTP
     * @param failure lý do khi không có phản hồi HTTP
     */
    static Result interpretSoap(String where, Integer status, String body, String failure, long latencyMs) {
        String reached = "Kết nối được tới " + where;
        String accountNote = "tài khoản / ServiceId chỉ kiểm tra được khi gửi tin thử";
        if (status != null && status == 200 && body != null && WSDL_ROOT.matcher(body).find()) {
            if (!body.contains("sendMT")) {
                return new Result(ConnectionTestCode.PROTOCOL_ERROR,
                        reached + " nhưng WSDL không có hàm sendMT — kiểm tra lại URL", latencyMs);
            }
            Matcher m = SEND_MT_ACTION.matcher(body);
            String action = m.find() ? m.group(1) : null;
            String detail = reached + ", WSDL có hàm sendMT — " + accountNote;
            if (action != null && !action.equals(SoapSendMtClient.SOAP_ACTION)) {
                detail += "; soapAction trong WSDL là " + action + ", khác " + SoapSendMtClient.SOAP_ACTION
                        + " UniCampaign gửi";
            }
            return new Result(ConnectionTestCode.OK, detail, latencyMs);
        }
        String why = failure != null ? failure : status == 200 ? "phản hồi không phải WSDL" : "HTTP " + status;
        return new Result(ConnectionTestCode.OK,
                reached + "; gateway không cung cấp WSDL (" + why + ") — " + accountNote, latencyMs);
    }

    static Result interpretHttpStatus(int status, long latencyMs) {
        String detail = "HTTP " + status;
        if (status == 401 || status == 403) {
            return new Result(ConnectionTestCode.AUTH_FAILED, detail, latencyMs);
        }
        // 405: endpoint có thật nhưng không nhận GET (thường chỉ nhận POST gửi tin) — vẫn coi là kết nối được
        if (status < 400 || status == 405) {
            return new Result(ConnectionTestCode.OK, detail, latencyMs);
        }
        return new Result(ConnectionTestCode.REJECTED, detail, latencyMs);
    }

    // ───────────── chung ─────────────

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
