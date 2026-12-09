package com.unitel.unicampaign.infra.gateway;

import com.sun.net.httpserver.HttpServer;
import com.unitel.unicampaign.domain.charging.ChargingGateway.Charge;
import com.unitel.unicampaign.domain.charging.ChargingGateway.Result;
import com.unitel.unicampaign.domain.charging.ChargingGateway.Target;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** CGGW giả chạy bằng HttpServer của JDK — không cần mạng ngoài, không đổi số dư thật. */
class CggwSoapClientTest {

    private final CggwSoapClient client = new CggwSoapClient();

    /** Phản hồi giống CGGW thật: SOAP 1.2, phần tử gói tên methodResponse. */
    private static String methodResponse(String ret, String errorCode, String description) {
        return "<?xml version=\"1.0\" ?><S:Envelope xmlns:S=\"http://www.w3.org/2003/05/soap-envelope\"><S:Body>"
                + "<methodResponse xmlns=\"http://vas/com/xsd\"><return>" + ret + "</return><ErrorCode>" + errorCode
                + "</ErrorCode><Description>" + description + "</Description></methodResponse></S:Body></S:Envelope>";
    }

    private static Target target(String url) {
        return new Target(url, "u<1>", "p&\"'", "prov", "svc", Duration.ofSeconds(3), Duration.ofSeconds(3));
    }

    private static Charge charge() {
        return new Charge("8562055551234", "50000", "ModifyBalReturnAllBal", 1, 30, "add promotion",
                "8562055551234_20261209101500123", "20261209101500");
    }

    private record Fake(HttpServer server, AtomicReference<String> path, AtomicReference<String> action,
                        AtomicReference<String> body) implements AutoCloseable {

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/vcgw?wsdl";
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static Fake fake(int status, String response) throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> action = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            path.set(ex.getRequestURI().toString());
            action.set(ex.getRequestHeaders().getFirst("SOAPAction"));
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] res = response.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/soap+xml; charset=utf-8");
            ex.sendResponseHeaders(status, res.length);
            ex.getResponseBody().write(res);
            ex.close();
        });
        server.start();
        return new Fake(server, path, action, body);
    }

    @Test
    @DisplayName("processCharging: phần tử không namespace, đúng thứ tự mẫu, kèm BalTypeID / AddDays, escape XML")
    void chargeBody() {
        String xml = CggwSoapClient.envelope(CggwSoapClient.chargeBody(target("http://x/vcgw"), charge()));
        assertThat(xml).startsWith("<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\"")
                .contains("<soapenv:Body><processCharging><msisdn>8562055551234</msisdn><charging>50000</charging>"
                        + "<username>u&lt;1&gt;</username><password>p&amp;&quot;&apos;</password>"
                        + "<reqTime>20261209101500</reqTime><providerid>prov</providerid><serviceId>svc</serviceId>"
                        + "<requestId>8562055551234_20261209101500123</requestId><cmd>ModifyBalReturnAllBal</cmd>"
                        + "<BalTypeID>1</BalTypeID><AddDays>30</AddDays><contents>add promotion</contents>"
                        + "</processCharging></soapenv:Body>");
    }

    @Test
    @DisplayName("URL dạng …?wsdl → POST tới địa chỉ service (bỏ ?wsdl)")
    void endpoint() {
        assertThat(CggwSoapClient.endpoint("http://h:8888/vcgw?wsdl")).isEqualTo("http://h:8888/vcgw");
        assertThat(CggwSoapClient.endpoint("http://h:8888/vcgw?WSDL ")).isEqualTo("http://h:8888/vcgw");
        assertThat(CggwSoapClient.endpoint("http://h:8888/vcgw")).isEqualTo("http://h:8888/vcgw");
    }

    @Test
    @DisplayName("cộng thành công: POST /vcgw + SOAPAction urn:processCharging; SOAP 1.2 return=0 → OK")
    void chargeOk() throws Exception {
        try (Fake f = fake(200, methodResponse("0", "", "Success"))) {
            Result r = client.charge(target(f.url()), charge());

            assertThat(f.path().get()).isEqualTo("/vcgw");
            assertThat(f.action().get()).isEqualTo("\"urn:processCharging\"");
            assertThat(f.body().get()).contains("<processCharging>").contains("<BalTypeID>1</BalTypeID>");
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.returnValue()).isEqualTo("0");
            assertThat(r.errorCode()).isEmpty();
            assertThat(r.description()).isEqualTo("Success");
            assertThat(r.detail()).contains("return=0").contains("ErrorCode=(rỗng)").contains("Description=Success");
        }
    }

    @Test
    @DisplayName("return khác 0 hoặc có ErrorCode → REJECTED, báo nguyên văn")
    void chargeRejected() throws Exception {
        try (Fake f = fake(200, methodResponse("202", "", ""))) {
            Result r = client.charge(target(f.url()), charge());
            assertThat(r.code()).isEqualTo(ConnectionTestCode.REJECTED);
            assertThat(r.detail()).isEqualTo("CGGW không chấp nhận: return=202, ErrorCode=(rỗng)");
        }
        try (Fake f = fake(200, methodResponse("0", "E12", "Not enough balance"))) {
            Result r = client.charge(target(f.url()), charge());
            assertThat(r.code()).isEqualTo(ConnectionTestCode.REJECTED);
            assertThat(r.errorCode()).isEqualTo("E12");
        }
    }

    @Test
    @DisplayName("ProcessAuthen: SOAPAction urn:ProcessAuthen; có return → OK kèm mã nguyên văn (chưa rõ nghĩa)")
    void authenticate() throws Exception {
        try (Fake f = fake(200, methodResponse("202", "", ""))) {
            Result r = client.authenticate(target(f.url()), "ModifyBalReturnAllBal");

            assertThat(f.action().get()).isEqualTo("\"urn:ProcessAuthen\"");
            assertThat(f.body().get()).contains("<ProcessAuthen><username>u&lt;1&gt;</username>"
                    + "<password>p&amp;&quot;&apos;</password><cmd>ModifyBalReturnAllBal</cmd>"
                    + "<providerid>prov</providerid></ProcessAuthen>");
            assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
            assertThat(r.returnValue()).isEqualTo("202");
            assertThat(r.detail()).contains("return=202").contains("chưa được CGGW xác nhận");
        }
    }

    @Test
    @DisplayName("SOAP Fault 1.1 / 1.2 → REJECTED; HTTP lỗi → REJECTED; 401 → AUTH_FAILED; thiếu return → PROTOCOL_ERROR")
    void errors() {
        assertThat(CggwSoapClient.interpret(500, "<soapenv:Fault><faultcode>x</faultcode><faultstring>Bad &amp; wrong</faultstring>"
                + "</soapenv:Fault>", 1, true).detail()).isEqualTo("SOAP Fault: Bad & wrong");
        Result f12 = CggwSoapClient.interpret(500, "<S:Fault><S:Code><S:Value>S:Receiver</S:Value></S:Code><S:Reason>"
                + "<S:Text xml:lang=\"en\">Unknown operation</S:Text></S:Reason></S:Fault>", 1, true);
        assertThat(f12.code()).isEqualTo(ConnectionTestCode.REJECTED);
        assertThat(f12.detail()).isEqualTo("SOAP Fault: Unknown operation");
        assertThat(CggwSoapClient.interpret(503, "busy", 1, true).detail()).isEqualTo("HTTP 503");
        assertThat(CggwSoapClient.interpret(401, "", 1, false).code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        assertThat(CggwSoapClient.interpret(200, "<html>ok</html>", 1, false).code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
        assertThat(CggwSoapClient.interpret(200, "<r><return/></r>", 1, true).returnValue()).isEmpty();
    }

    @Test
    @DisplayName("cổng đóng → REFUSED")
    void refused() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        Result r = client.authenticate(target("http://127.0.0.1:" + port + "/vcgw"), "ModifyBalReturnAllBal");
        assertThat(r.code()).isEqualTo(ConnectionTestCode.REFUSED);
    }
}
