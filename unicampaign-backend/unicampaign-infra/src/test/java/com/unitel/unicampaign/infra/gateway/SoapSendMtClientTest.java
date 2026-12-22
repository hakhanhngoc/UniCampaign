package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.MtGateway.SendResult;
import com.unitel.unicampaign.domain.settings.MtGateway.SoapTarget;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.infra.audit.RecordingSink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Gateway SOAP giả chạy bằng HttpServer của JDK — không cần mạng ngoài, không gửi tin thật. */
class SoapSendMtClientTest {

    private final SoapSendMtClient client = new SoapSendMtClient(Duration.ofSeconds(3));
    private final RecordingSink sink = new RecordingSink();

    {
        client.setExternalCallSink(sink);
    }

    @Test
    @DisplayName("nội dung ContentType = 1: hex UTF-16 thường, 4 chữ số mỗi ký tự (như mẫu gateway)")
    void utf16Hex() {
        // cùng các đoạn trong Content của request mẫu: "…0020006c00e0…" ("là"), "…00631ee70061…" ("của")
        assertThat(SoapSendMtClient.utf16Hex("27 là")).isEqualTo("003200370020006c00e0");
        assertThat(SoapSendMtClient.utf16Hex("của")).isEqualTo("00631ee70061");
        assertThat(SoapSendMtClient.utf16Hex("ສະ")).isEqualTo("0eaa0eb0");
        assertThat(SoapSendMtClient.utf16Hex("")).isEmpty();
    }

    @Test
    @DisplayName("envelope: AuthHeader + sendMT đủ phần tử theo mẫu (SessionId / ServiceId / Status theo cấu hình), escape XML")
    void envelope() {
        String xml = SoapSendMtClient.envelope("u<1>", "p&\"'", "warning", "7", "2", "Unitel", "8562055551234", "Hi");
        assertThat(xml).contains("<AuthHeader xmlns=\"http://tempuri.org/\">")
                .contains("<Username>u&lt;1&gt;</Username>")
                .contains("<Password>p&amp;&quot;&apos;</Password>")
                .contains("<sendMT xmlns=\"http://tempuri.org/\">")
                .contains("<SessionId>7</SessionId>")
                .contains("<ServiceId>warning</ServiceId>")
                .contains("<Sender>Unitel</Sender>")
                .contains("<Receiver>8562055551234</Receiver>")
                .contains("<ContentType>1</ContentType>")
                .contains("<Content>00480069</Content>")
                .contains("<Status>2</Status>");
        assertThat(xml.indexOf("<SessionId>")).isLessThan(xml.indexOf("<ServiceId>"));
        assertThat(xml.indexOf("<Content>")).isLessThan(xml.indexOf("<Status>"));
    }

    @Test
    @DisplayName("gửi POST text/xml + SOAPAction sendMT; 200 sendMTResponse → OK kèm sendMTResult")
    void sendsAndParsesResult() throws Exception {
        AtomicReference<String> action = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/vasp/Service.asmx", ex -> {
            action.set(ex.getRequestHeaders().getFirst("SOAPAction"));
            contentType.set(ex.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] res = ("<?xml version=\"1.0\" encoding=\"utf-8\"?><soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                    + "<soap:Body><sendMTResponse xmlns=\"http://tempuri.org/\"><sendMTResult>1</sendMTResult></sendMTResponse>"
                    + "</soap:Body></soap:Envelope>").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, res.length);
            ex.getResponseBody().write(res);
            ex.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/vasp/Service.asmx";
            SendResult r = client.sendMt(new SoapTarget(url, "unicamp", "pw", "myvtg", "0", "1"), "Unitel", "8562055551234", "Xin chào");
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.detail()).contains("sendMTResult=1");
            assertThat(r.latencyMs()).isNotNull();
            assertThat(action.get()).isEqualTo("\"http://tempuri.org/sendMT\"");
            assertThat(contentType.get()).isEqualTo("text/xml; charset=utf-8");
            assertThat(body.get()).contains("<Username>unicamp</Username>").contains("<Sender>Unitel</Sender>")
                    .contains("<SessionId>0</SessionId>").contains("<ServiceId>myvtg</ServiceId>").contains("<Status>1</Status>")
                    .contains("<Content>00580069006e00200063006800e0006f</Content>");

            // nhật ký gọi ngoài: request / response nguyên văn, kể cả mật khẩu; ngoài request người dùng → ENGINE
            ExternalCallRecord rec = sink.only();
            assertThat(rec.system()).isEqualTo(ExternalSystem.SMS_SOAP);
            assertThat(rec.operation()).isEqualTo("sendMT");
            assertThat(rec.method()).isEqualTo("POST");
            assertThat(rec.url()).isEqualTo(url);
            assertThat(rec.requestHeaders()).contains("SOAPAction: \"http://tempuri.org/sendMT\"")
                    .contains("Content-Type: text/xml; charset=utf-8");
            assertThat(rec.requestBody()).isEqualTo(body.get()).contains("<Password>pw</Password>");
            assertThat(rec.responseStatus()).isEqualTo(200);
            assertThat(rec.responseBody()).endsWith("<sendMTResult>1</sendMTResult></sendMTResponse></soap:Body></soap:Envelope>");
            assertThat(rec.error()).isNull();
            assertThat(rec.source()).isEqualTo(ExternalCallSource.ENGINE);
            assertThat(rec.requestId()).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("diễn giải: 401 → AUTH_FAILED; SOAP Fault (HTTP 500) → REJECTED kèm faultstring; 200 lạ → PROTOCOL_ERROR")
    void interpret() {
        assertThat(SoapSendMtClient.interpret(401, "", 1).code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        SendResult fault = SoapSendMtClient.interpret(500,
                "<soap:Fault><faultcode>soap:Server</faultcode><faultstring>Sai tài khoản &amp; mật khẩu</faultstring></soap:Fault>", 1);
        assertThat(fault.code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(fault.detail()).isEqualTo("SOAP Fault: Sai tài khoản & mật khẩu");
        assertThat(SoapSendMtClient.interpret(502, "<html>bad gateway</html>", 1).code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(SoapSendMtClient.interpret(200, "<html>ok</html>", 1).code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(SoapSendMtClient.interpret(200, "<sendMTResponse><sendMTResult /></sendMTResponse>", 1).detail())
                .contains("(rỗng)");
        assertThat(SoapSendMtClient.interpret(200, "<sendMTResponse><sendMTResult /></sendMTResponse>", 1).mtResult()).isNull();
        // mã kết quả riêng cho bộ máy gửi: "0" = thành công
        assertThat(SoapSendMtClient.interpret(200, "<sendMTResponse><sendMTResult>0</sendMTResult></sendMTResponse>", 1).mtResult())
                .isEqualTo("0");
    }

    @Test
    @DisplayName("port đóng → REFUSED")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        SendResult r = client.sendMt(new SoapTarget("http://127.0.0.1:" + port + "/vasp/Service.asmx", "u", "p", "s", "0", "1"),
                "Unitel", "8562055551234", "x");
        assertThat(r.code()).isEqualTo(ConnectionTestCode.REFUSED);
    }
}
