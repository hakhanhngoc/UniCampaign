package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignService.TestSendPlan;
import com.unitel.unicampaign.domain.campaign.CampaignService.TestSendResult;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.settings.MtGateway;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SmsRoute;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bắn tin thử chiến dịch (SRS UC-06 trường 17, BR-06.17). Tin SMS gửi thật qua gateway SOAP sendMT của đầu số đã chọn
 * ({@link MtGateway}, cùng đường "Gửi tin thử" của đầu số); Email / WhatsApp / USSD chưa có gateway gửi nên báo chưa hỗ
 * trợ; quà viễn thông không bao giờ được cộng. Không chạy trong transaction: mỗi tin là một lần gọi ra mạng (tối đa
 * {@code unicampaign.gateway.send-timeout}), DB chỉ được đọc trước đó.
 *
 * <p>Link tracking: chưa có trang chuyển hướng đo click (engine đợt 3), nên tạm thay {@code {{văn bản}}} bằng
 * "văn bản URL" để người nhận thấy và bấm được link; tin thật có thể dài hơn số ký tự wizard đếm.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignTestSendService {

    static final String SENT = "SENT";
    static final String FAILED = "FAILED";

    private final CampaignService campaigns;
    private final SenderNumberService senders;
    private final MtGateway mtGateway;

    /** Một tin cần gửi: nội dung đã thay link; {@code problem} khác null = không gửi được, báo lý do. */
    record Message(Channel channel, String senderId, String text, String problem) {
    }

    public List<TestSendResult> send(long workspaceId, Long campaignId, List<String> isdns, List<ActionGroup> draft,
                                     String actor) {
        TestSendPlan plan = campaigns.testSendPlan(workspaceId, campaignId, isdns, draft);
        List<Message> messages = messages(plan.actions());
        List<TestSendResult> out = new ArrayList<>();
        if (messages.isEmpty()) {
            for (String isdn : plan.isdns()) {
                out.add(new TestSendResult(isdn, Channel.SMS.name(), FAILED, "Chiến dịch chưa có hành động gửi tin nào để gửi thử"));
            }
            return out;
        }
        long smsCount = messages.stream().filter(m -> m.channel() == Channel.SMS).count();
        Map<String, SmsRoute> routes = new HashMap<>();
        for (String isdn : plan.isdns()) {
            int smsNo = 0;
            for (Message m : messages) {
                String ch = m.channel().name();
                if (m.channel() != Channel.SMS) {
                    out.add(new TestSendResult(isdn, ch, FAILED, "Chưa kết nối gateway " + ch + " — gửi thử hiện chỉ hỗ trợ SMS"));
                    continue;
                }
                String prefix = smsCount > 1 ? "Tin " + (++smsNo) + "/" + smsCount + " · " : "";
                if (m.problem() != null) {
                    out.add(new TestSendResult(isdn, ch, FAILED, prefix + m.problem()));
                    continue;
                }
                SmsRoute route = routes.computeIfAbsent(m.senderId().toLowerCase(Locale.ROOT),
                        k -> senders.smsRoute(workspaceId, m.senderId()));
                if (!route.ok()) {
                    out.add(new TestSendResult(isdn, ch, FAILED, prefix + route.problem()));
                    continue;
                }
                MtGateway.SendResult r = mtGateway.sendMt(route.target(), route.code(), isdn, m.text());
                log.info("[TEST-SEND] {} bắn thử chiến dịch {} qua đầu số {} tới {}: {} {}", actor, campaignId, route.code(),
                        IsdnNormalizer.mask(isdn), r.code(), r.detail());
                String detail = r.detail() == null ? "" : " — " + r.detail();
                out.add(r.ok()
                        ? new TestSendResult(isdn, ch, SENT, prefix + "Đã gửi qua đầu số " + route.code() + detail)
                        : new TestSendResult(isdn, ch, FAILED, prefix + "Gửi qua đầu số " + route.code() + " lỗi" + detail));
            }
        }
        return out;
    }

    /** Mỗi hành động nhắn tin một tin; tin trùng (cùng kênh, đầu số, nội dung — vd nhóm A/B giống nhau) chỉ gửi một lần. */
    static List<Message> messages(List<CampaignAction> actions) {
        Map<String, Message> out = new LinkedHashMap<>();
        for (CampaignAction a : actions) {
            Channel ch = CampaignService.channelOf(a.type());
            if (ch == null) {
                continue;
            }
            String sender = a.senderId() == null ? "" : a.senderId().trim();
            String content = a.content() == null ? "" : a.content().strip();
            String text = MessageParams.render(content, a.trackingLinks(), l -> l.url() == null || l.url().isBlank()
                    ? l.text().strip() : l.text().strip() + " " + l.url().strip());
            String problem = null;
            if (ch == Channel.SMS) {
                if (sender.isEmpty()) {
                    problem = "Hành động SMS chưa chọn đầu số";
                } else if (content.isEmpty()) {
                    problem = "Hành động SMS chưa có nội dung";
                } else if (text.length() > SenderNumberService.TEST_SEND_MAX) {
                    problem = "Nội dung sau khi chèn link dài " + text.length() + " ký tự, quá "
                            + SenderNumberService.TEST_SEND_MAX + " ký tự";
                }
            }
            String key = ch + "\u0000" + sender.toLowerCase(Locale.ROOT) + "\u0000" + text;
            out.putIfAbsent(key, new Message(ch, sender, text, problem));
        }
        return new ArrayList<>(out.values());
    }
}
