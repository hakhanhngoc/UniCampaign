package com.unitel.unicampaign.domain.campaign;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.WhatsAppMessage;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.pricing.ActionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Hành động WhatsApp của chiến dịch (23/12/2026): JSON, chuẩn hoá khi lưu, kiểm khi gửi duyệt, dựng tin. */
class CampaignWhatsAppTest {

    static CampaignAction wa(String sender, String template, WhatsAppMessage w) {
        return new CampaignAction("w1", ActionType.NOTIFICATION_WHATSAPP, 0, sender, null, null, template, null, null, null,
                null, null, w);
    }

    @Test
    @DisplayName("JSON: đọc / ghi được hành động có whatsapp; JSON cũ (không có whatsapp) vẫn đọc được với whatsapp = null")
    void jsonRoundTrip() throws Exception {
        ObjectMapper json = new ObjectMapper();
        CampaignAction a = wa("UnitelWA", "promo_v1", new WhatsAppMessage("lo", List.of("Anna"), "IMAGE", "https://cdn.la/a.png",
                List.of("X1")));
        CampaignAction back = json.readValue(json.writeValueAsString(a), CampaignAction.class);
        assertThat(back).isEqualTo(a);

        CampaignAction legacy = json.readValue("{\"id\":\"s\",\"type\":\"NOTIFICATION_SMS\",\"delayMinutes\":5,\"senderId\":\"118\","
                + "\"content\":\"hi\"}", CampaignAction.class);
        assertThat(legacy.whatsapp()).isNull();
        assertThat(legacy.delayMinutes()).isEqualTo(5);
        assertThat(legacy.senderId()).isEqualTo("118");
    }

    @Test
    @DisplayName("Chuẩn hoá khi lưu: bỏ khoảng trắng, header type viết hoa, tham số null → chuỗi rỗng, header trống → null")
    void normalize() {
        WhatsAppMessage n = CampaignService.normalizeWhatsApp(new WhatsAppMessage(" lo ", Arrays.asList(" a ", null), "image", "  ",
                null));
        assertThat(n).isEqualTo(new WhatsAppMessage("lo", List.of("a", ""), "IMAGE", null, List.of()));
        assertThat(CampaignService.normalizeWhatsApp(null)).isNull();
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            many.add("p" + i);
        }
        assertThat(CampaignService.normalizeWhatsApp(new WhatsAppMessage("en", many, null, null, null)).params())
                .hasSize(CampaignService.MAX_WA_PARAMS);
    }

    @Test
    @DisplayName("Gửi duyệt: thiếu template / ngôn ngữ, header ảnh thiếu hoặc sai link, tham số trống → lỗi theo trường")
    void validateForSubmit() {
        List<FieldViolation> errors = new ArrayList<>();
        CampaignService.validateWhatsApp(wa("UnitelWA", " ", null), "actionGroups[0].actions[0]", errors);
        assertThat(errors).extracting(FieldViolation::field).containsExactly(
                "actionGroups[0].actions[0].templateId", "actionGroups[0].actions[0].whatsapp.templateLang");

        errors.clear();
        CampaignService.validateWhatsApp(wa("UnitelWA", "promo", new WhatsAppMessage("lo", List.of("a", " "), "VIDEO", null, List.of())),
                "p", errors);
        assertThat(errors).extracting(FieldViolation::field, FieldViolation::messageKey).containsExactly(
                org.assertj.core.groups.Tuple.tuple("p.whatsapp.header", "error.validation.whatsappHeader"),
                org.assertj.core.groups.Tuple.tuple("p.whatsapp.params", "error.validation.whatsappParams"));

        errors.clear();
        CampaignService.validateWhatsApp(wa("UnitelWA", "promo", new WhatsAppMessage("lo", List.of(), "DOCUMENT", "ftp://x", List.of())),
                "p", errors);
        assertThat(errors).extracting(FieldViolation::messageKey).containsExactly("error.validation.urlInvalid");

        errors.clear();
        CampaignService.validateWhatsApp(wa("UnitelWA", "promo", new WhatsAppMessage("lo", List.of("a"), "TEXT", null, List.of("b"))),
                "p", errors);
        assertThat(errors).isEmpty();
    }

    @Test
    @DisplayName("Dựng tin: đủ thông tin → tin template; thiếu brand / template / ngôn ngữ → lý do không gửi được")
    void compose() {
        WhatsAppComposer.Composed ok = WhatsAppComposer.compose(wa(" UnitelWA ", "promo",
                new WhatsAppMessage("lo", List.of("a"), "image", "https://cdn.la/a.png", null)));
        assertThat(ok.ok()).isTrue();
        assertThat(ok.sender()).isEqualTo("UnitelWA");
        assertThat(ok.to("8562055551234").headerType()).isEqualTo("IMAGE");
        assertThat(ok.to("8562055551234").buttonParams()).isEmpty();

        assertThat(WhatsAppComposer.compose(wa(null, "promo", null)).problem()).isEqualTo("Hành động WhatsApp chưa chọn brand");
        assertThat(WhatsAppComposer.compose(wa("B", "", null)).problem()).isEqualTo("Hành động WhatsApp chưa chọn template");
        assertThat(WhatsAppComposer.compose(wa("B", "promo", null)).problem()).isEqualTo("Hành động WhatsApp chưa có ngôn ngữ template");
    }
}
