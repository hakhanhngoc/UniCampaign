package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WhatsAppWebhookServiceTest {

    static final String TOKEN = "0123456789abcdef0123456789abcdef";

    @Mock SenderNumberRepository senders;
    @Mock CampaignSendStore sends;

    final List<ExternalCallRecord> calls = new ArrayList<>();
    WhatsAppWebhookService service;

    @BeforeEach
    void setUp() {
        service = new WhatsAppWebhookService(senders, sends, calls::add);
    }

    void brand() {
        SenderNumber s = new SenderNumber();
        s.setId(1L);
        s.setCode("UnitelWA");
        s.setChannel(Channel.WHATSAPP);
        when(senders.findByWaWebhookToken(TOKEN)).thenReturn(Optional.of(s));
    }

    static String status(String id, String status) {
        return "{\"accountName\":\"WABA_BIZ\",\"accountNo\":\"6285692\",\"data\":{\"contacts\":[{\"wa_id\":\"918983\"}],"
                + "\"custNo\":\"8562055551234\",\"id\":\"" + id + "\",\"status\":\"" + status + "\","
                + "\"timestamp\":\"2026-08-27 16:54:14\"},\"eventType\":\"MessageStatus\",\"platform\":\"WA\"}";
    }

    @Test
    @DisplayName("MessageStatus delivered → cập nhật trạng thái giao tin theo mã tin; ghi nguyên văn vào nhật ký (nguồn INBOUND)")
    void deliveryStatus() {
        brand();
        when(sends.updateDelivery(eq("WHATSAPP"), eq("m-1"), eq("DELIVERED"), any())).thenReturn(1);
        String body = status("m-1", "delivered");

        var o = service.handle(TOKEN, body, "/api/v1/webhooks/ada/" + TOKEN, "content-type: application/json");

        assertThat(o.event()).isEqualTo("MessageStatus");
        assertThat(o.updated()).isEqualTo(1);
        assertThat(calls).singleElement().satisfies(r -> {
            assertThat(r.system()).isEqualTo(ExternalSystem.ADA_WHATSAPP);
            assertThat(r.source()).isEqualTo(ExternalCallSource.INBOUND);
            assertThat(r.requestBody()).isEqualTo(body);
            assertThat(r.responseStatus()).isEqualTo(200);
            assertThat(r.operation()).isEqualTo("webhook MessageStatus");
        });
    }

    @Test
    @DisplayName("Sự kiện khác (tin đến, trạng thái template), trạng thái lạ, JSON hỏng → 200, không cập nhật gì")
    void ignoredEvents() {
        brand();
        assertThat(service.handle(TOKEN, "{\"eventType\":\"Message\",\"fromNo\":\"856\",\"text\":\"hi\"}", "/p", "").event())
                .isEqualTo("Message");
        assertThat(service.handle(TOKEN, "{\"templates\":[],\"type\":\"TEMPLATE_STATUS\"}", "/p", "").event())
                .isEqualTo("TEMPLATE_STATUS");
        assertThat(service.handle(TOKEN, status("m-1", "deleted"), "/p", "").updated()).isZero();
        assertThat(service.handle(TOKEN, "not json", "/p", "").event()).isNull();
        verify(sends, never()).updateDelivery(anyString(), anyString(), anyString(), any());
        assertThat(calls).hasSize(4);
    }

    @Test
    @DisplayName("Khoá sai / không phải brand WhatsApp → 404, không ghi gì")
    void unknownToken() {
        when(senders.findByWaWebhookToken("sai")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.handle("sai", status("m", "read"), "/p", ""))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND));
        SenderNumber sms = new SenderNumber();
        sms.setChannel(Channel.SMS);
        when(senders.findByWaWebhookToken(TOKEN)).thenReturn(Optional.of(sms));
        assertThatThrownBy(() -> service.handle(TOKEN, status("m", "read"), "/p", "")).isInstanceOf(UniCampaignException.class);
        assertThat(calls).isEmpty();
        verify(sends, never()).updateDelivery(anyString(), anyString(), anyString(), any());
    }
}
