package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.settings.ConnectionProbe.Result;
import com.unitel.unicampaign.domain.settings.ConnectionProbe.Target;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.GatewayProtocol;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.infra.audit.CallRecording;
import com.unitel.unicampaign.infra.audit.RecordingSink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Gateway giả chạy trên localhost (SMPP bằng ServerSocket, HTTP bằng HttpServer của JDK) — không cần mạng ngoài. */
class GatewayConnectionProbeTest {

    private final GatewayConnectionProbe probe = new GatewayConnectionProbe(Duration.ofSeconds(3));
    private final RecordingSink sink = new RecordingSink();

    {
        probe.setExternalCallSink(sink);
    }

    @Test
    @DisplayName("PDU bind_transceiver đúng định dạng SMPP 3.4")
    void bindPduLayout() {
        byte[] pdu = GatewayConnectionProbe.bindTransceiver("sys", "pw", null, 7);
        ByteBuffer b = ByteBuffer.wrap(pdu);
        assertThat(b.getInt()).isEqualTo(pdu.length);
        assertThat(b.getInt()).isEqualTo(0x00000009);
        assertThat(b.getInt()).isZero();
        assertThat(b.getInt()).isEqualTo(7);
        // "sys\0" "pw\0" "\0"(system_type) 0x34 ton npi "\0"(address_range)
        byte[] body = new byte[pdu.length - 16];
        b.get(body);
        assertThat(body).containsExactly('s', 'y', 's', 0, 'p', 'w', 0, 0, 0x34, 0, 0, 0);
    }

    @Test
    @DisplayName("SMPP: bind thành công → OK; sai mật khẩu → AUTH_FAILED; gateway nhận đúng system_id/password")
    void smppBind() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        try (FakeSmsc ok = new FakeSmsc(0, seen)) {
            Result r = probe.probe(new Target(GatewayProtocol.SMPP, "127.0.0.1", ok.port(), null, null, "unicamp", "pw"));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.latencyMs()).isNotNull();
            assertThat(seen.get()).isEqualTo("unicamp/pw");

            // nhật ký: PDU gửi / nhận dạng hex nguyên văn (có cả password), rồi unbind
            assertThat(sink.records).extracting(ExternalCallRecord::operation).containsExactly("bind_transceiver", "unbind");
            ExternalCallRecord bind = sink.records.get(0);
            assertThat(bind.system()).isEqualTo(ExternalSystem.SMPP);
            assertThat(bind.url()).isEqualTo("smpp://127.0.0.1:" + ok.port());
            assertThat(bind.requestBody()).isEqualTo(CallRecording.hexDump(
                    GatewayConnectionProbe.bindTransceiver("unicamp", "pw", null, 1)));
            assertThat(bind.requestBody()).contains("70 77 00"); // "pw\0"
            // bind_transceiver_resp: length 21, command 0x80000009, status 0, seq 1, "SMSC\0"
            assertThat(bind.responseBody()).isEqualTo("0000  00 00 00 15 80 00 00 09 00 00 00 00 00 00 00 01\n0010  53 4D 53 43 00");
            assertThat(sink.records.get(1).responseBody()).isEqualTo("0000  00 00 00 10 80 00 00 06 00 00 00 00 00 00 00 02");
        }
        try (FakeSmsc bad = new FakeSmsc(0x0000000E, seen)) {
            Result r = probe.probe(new Target(GatewayProtocol.SMPP, "127.0.0.1", bad.port(), null, null, "unicamp", "x"));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(r.detail()).contains("0x0000000E");
        }
    }

    @Test
    @DisplayName("SMPP: port đóng → REFUSED")
    void smppRefused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        Result r = probe.probe(new Target(GatewayProtocol.SMPP, "127.0.0.1", port, null, null, "unicamp", "pw"));
        assertThat(r.code()).isEqualTo(ConnectionTestCode.REFUSED);
    }

    @Test
    @DisplayName("HTTP: 200 → OK (gửi Basic auth); 401 → AUTH_FAILED; 500 → REJECTED")
    void http() throws Exception {
        AtomicReference<String> auth = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/ok", ex -> {
            auth.set(ex.getRequestHeaders().getFirst("Authorization"));
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        server.createContext("/denied", ex -> {
            ex.sendResponseHeaders(401, -1);
            ex.close();
        });
        server.createContext("/boom", ex -> {
            ex.sendResponseHeaders(500, -1);
            ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Result ok = probe.probe(new Target(GatewayProtocol.HTTP, null, null, null, base + "/ok", "u", "p"));
            assertThat(ok.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(auth.get()).isEqualTo("Basic dTpw");
            assertThat(probe.probe(new Target(GatewayProtocol.HTTP, null, null, null, base + "/denied", null, "tok")).code())
                    .isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(probe.probe(new Target(GatewayProtocol.HTTP, null, null, null, base + "/boom", null, null)).code())
                    .isEqualTo(ConnectionTestCode.REJECTED);
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("SOAP: TCP được + WSDL có sendMT → OK; WSDL thiếu sendMT → PROTOCOL_ERROR; 404 vẫn OK (báo không có WSDL)")
    void soapWsdl() throws Exception {
        AtomicReference<String> query = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/vasp/Service.asmx", ex -> {
            query.set(ex.getRequestURI().getQuery());
            byte[] wsdl = ("<wsdl:definitions xmlns:wsdl=\"http://schemas.xmlsoap.org/wsdl/\"><wsdl:operation name=\"sendMT\">"
                    + "<soap:operation soapAction=\"http://tempuri.org/sendMT\" style=\"document\" /></wsdl:operation>"
                    + "</wsdl:definitions>").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, wsdl.length);
            ex.getResponseBody().write(wsdl);
            ex.close();
        });
        server.createContext("/other.asmx", ex -> {
            byte[] wsdl = "<wsdl:definitions><wsdl:operation name=\"receiverMO\"/></wsdl:definitions>".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, wsdl.length);
            ex.getResponseBody().write(wsdl);
            ex.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            String base = "http://127.0.0.1:" + port;
            Result ok = probe.probe(new Target(GatewayProtocol.SOAP, null, null, null, base + "/vasp/Service.asmx", "u", "p"));
            assertThat(ok.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(ok.detail()).contains("Kết nối được tới 127.0.0.1:" + port).contains("WSDL có hàm sendMT")
                    .doesNotContain("khác");
            assertThat(query.get()).isEqualTo("WSDL");
            Result other = probe.probe(new Target(GatewayProtocol.SOAP, null, null, null, base + "/other.asmx", "u", "p"));
            assertThat(other.code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
            assertThat(other.detail()).contains("không có hàm sendMT");
            Result missing = probe.probe(new Target(GatewayProtocol.SOAP, null, null, null, base + "/missing.asmx", "u", "p"));
            assertThat(missing.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(missing.detail()).contains("không cung cấp WSDL (HTTP 404)");
        } finally {
            server.stop(0);
        }
        assertThat(GatewayConnectionProbe.interpretSoap("h:1", 200,
                "<definitions><soap:operation soapAction=\"urn:gw#sendMT\"/></definitions>", null, 1).detail())
                .contains("urn:gw#sendMT");
        assertThat(GatewayConnectionProbe.interpretSoap("h:1", 200, "<html>ok</html>", null, 1).detail())
                .contains("phản hồi không phải WSDL");
        assertThat(GatewayConnectionProbe.wsdlUrl("http://h/s.asmx?wsdl")).isEqualTo("http://h/s.asmx?wsdl");
    }

    @Test
    @DisplayName("SOAP: gateway chỉ nhận POST, đóng kết nối khi nhận GET (như gateway SMS Unitel) → vẫn OK, nói rõ không có WSDL")
    void soapPostOnlyGateway() throws Exception {
        try (ServerSocket gw = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                while (!gw.isClosed()) {
                    try (Socket s = gw.accept()) {
                        s.setSoTimeout(500);
                        s.getInputStream().read(new byte[512]); // đọc request rồi đóng, không trả byte nào
                    } catch (Exception ignored) {
                        // kết nối TCP thuần của probe đóng trước khi gửi gì — bỏ qua
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            Result r = probe.probe(new Target(GatewayProtocol.SOAP, null, null, null,
                    "http://127.0.0.1:" + gw.getLocalPort() + "/vasp/Service.asmx", "unicamp", "pw"));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.detail()).contains("Kết nối được tới 127.0.0.1:" + gw.getLocalPort())
                    .contains("không cung cấp WSDL (đóng kết nối khi nhận GET)")
                    .contains("chỉ kiểm tra được khi gửi tin thử");
            assertThat(r.latencyMs()).isNotNull();
        }
    }

    @Test
    @DisplayName("SOAP: cổng đóng → REFUSED (không thử GET nữa)")
    void soapUnreachable() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        assertThat(probe.probe(new Target(GatewayProtocol.SOAP, null, null, null,
                "http://127.0.0.1:" + port + "/vasp/Service.asmx", "u", "p")).code()).isEqualTo(ConnectionTestCode.REFUSED);
    }

    @Test
    @DisplayName("diễn giải phản hồi: generic_nack / PDU lạ → PROTOCOL_ERROR; status khác → REJECTED; HTTP 405 vẫn OK")
    void interpret() {
        assertThat(GatewayConnectionProbe.interpretBindResponse(0x80000000, 3, 1).code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(GatewayConnectionProbe.interpretBindResponse(0x80000004, 0, 1).code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(GatewayConnectionProbe.interpretBindResponse(0x80000009, 0x0F, 1).code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        assertThat(GatewayConnectionProbe.interpretBindResponse(0x80000009, 0x0D, 1).code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(GatewayConnectionProbe.interpretHttpStatus(405, 1).code()).isEqualTo(ConnectionTestCode.OK);
        assertThat(GatewayConnectionProbe.interpretHttpStatus(404, 1).code()).isEqualTo(ConnectionTestCode.REJECTED);
    }

    /** SMSC giả: nhận bind_transceiver, ghi lại system_id/password, trả bind_transceiver_resp với status cho trước. */
    private static final class FakeSmsc implements AutoCloseable {
        private final ServerSocket server;
        private final Thread thread;

        FakeSmsc(int status, AtomicReference<String> seen) throws Exception {
            server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
            thread = new Thread(() -> {
                try (Socket s = server.accept()) {
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    DataOutputStream out = new DataOutputStream(s.getOutputStream());
                    int len = in.readInt();
                    int cmd = in.readInt();
                    in.readInt();
                    int seq = in.readInt();
                    byte[] body = new byte[len - 16];
                    in.readFully(body);
                    if (cmd == 0x00000009) {
                        String[] parts = new String(body, StandardCharsets.US_ASCII).split("\0", -1);
                        seen.set(parts[0] + "/" + parts[1]);
                    }
                    byte[] sysId = "SMSC\0".getBytes(StandardCharsets.US_ASCII);
                    out.writeInt(16 + sysId.length);
                    out.writeInt(0x80000009);
                    out.writeInt(status);
                    out.writeInt(seq);
                    out.write(sysId);
                    out.flush();
                    if (status == 0 && in.readInt() > 0) { // unbind
                        in.readInt();
                        in.readInt();
                        int unbindSeq = in.readInt();
                        out.writeInt(16);
                        out.writeInt(0x80000006);
                        out.writeInt(0);
                        out.writeInt(unbindSeq);
                        out.flush();
                    }
                } catch (Exception ignored) {
                    // kết thúc test
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        int port() {
            return server.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            server.close();
            thread.join(2000);
        }
    }
}
