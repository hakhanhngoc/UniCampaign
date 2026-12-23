package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.WhatsAppMessage;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway.TemplateMessage;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dựng tin template WhatsApp của một hành động — dùng chung cho kiểm khi gửi duyệt ({@link CampaignService}), bắn tin
 * thử ({@link CampaignTestSendService}) và bộ máy gửi ({@link CampaignDispatcher}). Tham số template là giá trị cố
 * định nhập ở wizard (chưa cá nhân hoá theo thuê bao).
 */
public final class WhatsAppComposer {

    /** Header template cần link tệp công khai khi gửi. */
    static final Set<String> MEDIA_HEADERS = Set.of("IMAGE", "VIDEO", "DOCUMENT");

    private WhatsAppComposer() {
    }

    /**
     * @param sender  mã brand trong JSON hành động (đã bỏ khoảng trắng hai đầu; rỗng = chưa chọn)
     * @param problem khác null = tin này không gửi được, nêu lý do
     */
    public record Composed(String sender, String templateName, WhatsAppMessage message, String problem) {

        public boolean ok() {
            return problem == null;
        }

        /** Tin gửi tới {@code isdn} (dạng 856…). */
        public TemplateMessage to(String isdn) {
            WhatsAppMessage w = message;
            return new TemplateMessage(isdn, templateName, w.templateLang(), nz(w.params()),
                    w.headerType(), w.header(), nz(w.buttonParams()));
        }
    }

    public static Composed compose(CampaignAction a) {
        String sender = a.senderId() == null ? "" : a.senderId().trim();
        String template = a.templateId() == null ? "" : a.templateId().strip();
        WhatsAppMessage w = a.whatsapp() == null ? new WhatsAppMessage(null, List.of(), null, null, List.of()) : a.whatsapp();
        String lang = w.templateLang() == null ? "" : w.templateLang().strip();
        String headerType = w.headerType() == null ? null : w.headerType().strip().toUpperCase(Locale.ROOT);
        String problem = null;
        if (sender.isEmpty()) {
            problem = "Hành động WhatsApp chưa chọn brand";
        } else if (template.isEmpty()) {
            problem = "Hành động WhatsApp chưa chọn template";
        } else if (lang.isEmpty()) {
            problem = "Hành động WhatsApp chưa có ngôn ngữ template";
        } else if (headerType != null && MEDIA_HEADERS.contains(headerType) && (w.header() == null || w.header().isBlank())) {
            problem = "Template " + template + " có header " + headerType + " — cần link tệp công khai";
        } else if (nz(w.params()).stream().anyMatch(String::isBlank)) {
            problem = "Template " + template + " còn tham số chưa nhập";
        }
        return new Composed(sender, template,
                new WhatsAppMessage(lang, nz(w.params()), headerType, w.header(), nz(w.buttonParams())), problem);
    }

    private static List<String> nz(List<String> l) {
        return l == null ? List.of() : l.stream().map(s -> s == null ? "" : s).toList();
    }
}
