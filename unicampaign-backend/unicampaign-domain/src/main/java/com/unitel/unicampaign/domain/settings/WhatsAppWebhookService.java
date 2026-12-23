package com.unitel.unicampaign.domain.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.Locale;

/**
 * Webhook ADA WhatsApp ("WABA API Collection Guide" v2.4, mục Handle Message Delivery Status) — V31. ADA gọi URL đặt ở
 * ADA BMP (Channel → Link WhatsApp → Webhook URL) mỗi khi có sự kiện; UniCampaign chỉ dùng {@code eventType
 * "MessageStatus"}: {@code data.id} là mã tin đã nhận khi gửi, {@code data.status} là sent / delivered / read / failed /
 * accepted. Tin nhắn đến, ticket, trạng thái duyệt template: nhận (200) rồi bỏ qua.
 * <p>
 * ADA không ký webhook, nên URL mang khoá bí mật riêng của brand ({@code WA_WEBHOOK_TOKEN}); sai khoá → 404. Mỗi lần
 * gọi vào được ghi nguyên văn vào nhật ký gọi hệ thống ngoài (nguồn INBOUND).
 */
@Service
@Slf4j
public class WhatsAppWebhookService {

    /** Độ dài tối đa thân webhook đọc vào (tin đến có thể kèm văn bản dài). */
    public static final int MAX_BODY = 256 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final SenderNumberRepository senders;
    private final CampaignSendStore sends;
    private final ExternalCallSink calls;

    @Autowired
    public WhatsAppWebhookService(SenderNumberRepository senders, CampaignSendStore sends,
                                  ObjectProvider<ExternalCallSink> calls) {
        this(senders, sends, calls.getIfAvailable(() -> ExternalCallSink.NOOP));
    }

    WhatsAppWebhookService(SenderNumberRepository senders, CampaignSendStore sends, ExternalCallSink calls) {
        this.senders = senders;
        this.sends = sends;
        this.calls = calls;
    }

    /**
     * @param event   {@code eventType} (hoặc {@code type}) của payload; null = không đọc được
     * @param updated số tin được cập nhật trạng thái giao tin (0 = không khớp tin nào / trạng thái không tiến / bỏ qua)
     */
    public record Outcome(String event, String messageId, String status, int updated) {
    }

    /**
     * Xử lý một lần gọi webhook. Khoá không thuộc brand WhatsApp nào → 404 (không ghi gì).
     *
     * @param path    đường dẫn đã gọi (ghi nhật ký)
     * @param headers header request, mỗi dòng {@code Tên: giá trị} (ghi nhật ký)
     */
    public Outcome handle(String token, String body, String path, String headers) {
        long t0 = System.nanoTime();
        Instant now = Instant.now();
        SenderNumber brand = token == null || token.isBlank() ? null
                : senders.findByWaWebhookToken(token.strip()).filter(s -> s.getChannel() == Channel.WHATSAPP).orElse(null);
        if (brand == null) {
            throw UniCampaignException.notFound("error.notFound.webhook", "Không tìm thấy webhook", token);
        }
        Outcome out;
        String error = null;
        try {
            out = process(body, now);
        } catch (RuntimeException e) {
            log.warn("[WA-HOOK] brand {} — xử lý webhook lỗi: {}", brand.getCode(), e.toString());
            error = e.getClass().getName() + ": " + e.getMessage();
            out = new Outcome(null, null, null, 0);
        }
        try {
            calls.record(new ExternalCallRecord(ExternalSystem.ADA_WHATSAPP, "webhook " + (out.event() == null ? "?" : out.event()),
                    "POST", path, headers, body, 200, null,
                    "{\"event\":" + quote(out.event()) + ",\"messageId\":" + quote(out.messageId()) + ",\"status\":"
                            + quote(out.status()) + ",\"updated\":" + out.updated() + "}",
                    null, error, (System.nanoTime() - t0) / 1_000_000, now, ExternalCallSource.INBOUND, null, null, null));
        } catch (RuntimeException ignored) {
            // nhật ký hỏng không được làm hỏng webhook
        }
        if (out.updated() > 0 || out.status() != null) {
            log.info("[WA-HOOK] brand {} — {} tin {} → {} ({} dòng)", brand.getCode(), out.event(), out.messageId(),
                    out.status(), out.updated());
        }
        return out;
    }

    Outcome process(String body, Instant now) {
        JsonNode root;
        try {
            root = body == null || body.isBlank() ? null : JSON.readTree(body);
        } catch (IOException e) {
            return new Outcome(null, null, null, 0);
        }
        if (root == null || !root.isObject()) {
            return new Outcome(null, null, null, 0);
        }
        String event = text(root, "eventType");
        if (event == null) {
            event = text(root, "type");
        }
        if (!"MessageStatus".equalsIgnoreCase(event)) {
            return new Outcome(event, null, null, 0);
        }
        JsonNode data = root.path("data");
        String id = text(data, "id");
        String status = text(data, "status");
        String normalized = status == null ? null : status.toUpperCase(Locale.ROOT);
        if (id == null || normalized == null || !CampaignSendStore.DELIVERY_STATUSES.contains(normalized)) {
            return new Outcome(event, id, normalized, 0);
        }
        int n = sends.updateDelivery(Channel.WHATSAPP.name(), id, normalized, now);
        return new Outcome(event, id, normalized, n);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || v.isNull() || v.isContainerNode()) {
            return null;
        }
        String s = v.asText("").strip();
        return s.isEmpty() ? null : s;
    }

    private static String quote(String s) {
        if (s == null) {
            return "null";
        }
        try {
            return JSON.writeValueAsString(s);
        } catch (IOException e) {
            return "null";
        }
    }
}
