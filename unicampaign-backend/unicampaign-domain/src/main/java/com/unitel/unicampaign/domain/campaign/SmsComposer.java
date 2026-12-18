package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.settings.SenderNumberService;

/**
 * Dựng nội dung tin thật của một hành động nhắn tin — dùng chung cho bắn tin thử ({@link CampaignTestSendService}) và
 * bộ máy gửi ({@link CampaignDispatcher}).
 *
 * <p>Link tracking: chưa có trang chuyển hướng đo click, nên tạm thay {@code {{văn bản}}} bằng "văn bản URL" để người
 * nhận thấy và bấm được link (tạm làm 19/12, P9 trong docs/tinh_nang_bo_sung.md); tin thật vì vậy dài hơn số ký tự
 * wizard đếm.
 */
public final class SmsComposer {

    /** Trần độ dài tin SMS sau khi chèn link (3 phần tin dài), như "Gửi tin thử" của đầu số. */
    public static final int MAX_LENGTH = SenderNumberService.TEST_SEND_MAX;

    private SmsComposer() {
    }

    /**
     * @param sender  mã đầu số trong JSON hành động (đã bỏ khoảng trắng hai đầu; rỗng = chưa chọn)
     * @param text    nội dung đã thay link
     * @param problem khác null = tin SMS này không gửi được, nêu lý do (chỉ kiểm cho SMS)
     */
    public record Composed(String sender, String text, String problem) {
        public boolean ok() {
            return problem == null;
        }
    }

    public static Composed compose(CampaignAction a) {
        String sender = a.senderId() == null ? "" : a.senderId().trim();
        String content = a.content() == null ? "" : a.content().strip();
        String text = MessageParams.render(content, a.trackingLinks(), l -> l.url() == null || l.url().isBlank()
                ? l.text().strip() : l.text().strip() + " " + l.url().strip());
        String problem = null;
        if (CampaignService.channelOf(a.type()) == CampaignEnums.Channel.SMS) {
            if (sender.isEmpty()) {
                problem = "Hành động SMS chưa chọn đầu số";
            } else if (content.isEmpty()) {
                problem = "Hành động SMS chưa có nội dung";
            } else if (text.length() > MAX_LENGTH) {
                problem = "Nội dung sau khi chèn link dài " + text.length() + " ký tự, quá " + MAX_LENGTH + " ký tự";
            }
        }
        return new Composed(sender, text, problem);
    }
}
