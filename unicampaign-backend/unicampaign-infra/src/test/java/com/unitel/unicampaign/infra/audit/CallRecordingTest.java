package com.unitel.unicampaign.infra.audit;

import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallRecordingTest {

    private final RecordingSink sink = new RecordingSink();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("trong request người dùng (MDC có requestId) → USER, giữ requestId / userId / workspaceId để nối với audit")
    void userContextFromMdc() {
        MDC.put("requestId", "req-123");
        MDC.put("userId", "7");
        MDC.put("workspaceId", "3");
        CallRecording.start(sink, ExternalSystem.CGGW, "ProcessAuthen").request("POST", "http://x", "A: 1", "<b/>").finish();

        ExternalCallRecord r = sink.only();
        assertThat(r.source()).isEqualTo(ExternalCallSource.USER);
        assertThat(r.requestId()).isEqualTo("req-123");
        assertThat(r.actorId()).isEqualTo(7L);
        assertThat(r.workspaceId()).isEqualTo(3L);
        assertThat(r.startedAt()).isNotNull();
        assertThat(r.durationMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    @DisplayName("ngoài request (bộ máy chạy nền) → ENGINE, không requestId; finish() gọi lại không ghi thêm")
    void engineWithoutMdc() {
        CallRecording c = CallRecording.start(sink, ExternalSystem.SMS_SOAP, "sendMT");
        c.finish();
        c.finish();
        assertThat(sink.only().source()).isEqualTo(ExternalCallSource.ENGINE);
        assertThat(sink.only().requestId()).isNull();
    }

    @Test
    @DisplayName("gửi lỗi mạng → ghi lớp + thông điệp lỗi, ném lại nguyên ngoại lệ cho client xử lý")
    void sendFailureRecordedAndRethrown() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/x"))
                .header("X-Key", "s3cret").POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        CallRecording c = CallRecording.start(sink, ExternalSystem.UMONEY, "token").request(req, "{}");
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThatThrownBy(() -> c.send(client, req, HttpResponse.BodyHandlers.ofString()))
                    .isInstanceOf(ConnectException.class);
        }
        c.finish();
        ExternalCallRecord r = sink.only();
        assertThat(r.error()).startsWith("java.net.ConnectException");
        assertThat(r.responseStatus()).isNull();
        assertThat(r.requestHeaders()).isEqualTo("X-Key: s3cret");
        assertThat(r.method()).isEqualTo("POST");
    }

    @Test
    @DisplayName("hexDump: 16 byte mỗi dòng, có offset, chữ hoa")
    void hexDump() {
        byte[] b = new byte[18];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) (i * 15);
        }
        assertThat(CallRecording.hexDump(b)).isEqualTo(
                "0000  00 0F 1E 2D 3C 4B 5A 69 78 87 96 A5 B4 C3 D2 E1\n0010  F0 FF");
        assertThat(CallRecording.hexDump(new byte[0])).isEmpty();
    }

    @Test
    @DisplayName("sink ném lỗi → finish() nuốt, không làm hỏng lần gọi thật")
    void sinkFailureSwallowed() {
        CallRecording.start(r -> {
            throw new IllegalStateException("DB hỏng");
        }, ExternalSystem.SMTP, "send").finish();
    }
}
