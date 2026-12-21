package com.unitel.unicampaign.domain.mail;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.CampaignRepository;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.Counts;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.FailureReason;
import com.unitel.unicampaign.domain.notification.CampaignNotice;
import com.unitel.unicampaign.domain.notification.NotificationType;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.user.UserStatus;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Email cảnh báo chiến dịch cho người tạo và người duyệt (yêu cầu 21/12/2026, mục 4; thay "không gửi email" của
 * SRS BR-23.4). Hai loại thư, đều xếp vào LADS_MAIL_OUTBOX rồi job gửi ({@link #deliverDue}), để máy chủ mail chậm /
 * lỗi không chặn thao tác chiến dịch hay bộ máy gửi tin:
 * <ul>
 *   <li>Tin gửi lỗi: {@link #collectFailures} (job mỗi phút) gom tin FAILED mới của từng chiến dịch thành một thư,
 *       mỗi chiến dịch tối đa một thư mỗi {@code failureIntervalMinutes} (mặc định 60). Thư đầu tiên đi ngay khi có
 *       lỗi; các lỗi sau gom tới hết khoảng. Không xét lỗi cũ hơn 24 giờ (vd vừa bật gửi mail).</li>
 *   <li>Hết thời gian chạy: chiến dịch chuyển COMPLETED (sự kiện {@link NotificationType#CAMPAIGN_COMPLETED}) → một thư
 *       kèm kết quả gửi tin. Mỗi chiến dịch một thư.</li>
 * </ul>
 * Người nhận = người tạo + người duyệt gần nhất (lịch sử APPROVE), tài khoản đang hoạt động và có email hợp lệ. Không
 * có ai → thư ghi SKIPPED (vẫn giữ mốc tổng hợp). Chưa cấu hình / đang tắt → không xếp thư.
 */
@Service
@Slf4j
public class CampaignMailAlerts {

    static final Duration LOOKBACK = Duration.ofHours(24);
    static final int MAX_ATTEMPTS = 3;
    static final Duration RETRY_STEP = Duration.ofMinutes(5);
    static final int TOP_REASONS = 5;
    static final int REASON_MAX = 200;

    private final MailSettingRepository settings;
    private final MailOutboxRepository outbox;
    private final MailSettingService settingService;
    private final MailTransport transport;
    private final CampaignRepository campaigns;
    private final CampaignSendStore sends;
    private final AppUserRepository users;
    private final WorkspaceRepository workspaces;
    private final MessageSource messages;
    private final TransactionTemplate tx;
    private final TransactionTemplate requiresNew;

    public CampaignMailAlerts(MailSettingRepository settings, MailOutboxRepository outbox, MailSettingService settingService,
                              MailTransport transport, CampaignRepository campaigns, CampaignSendStore sends,
                              AppUserRepository users, WorkspaceRepository workspaces, MessageSource messages,
                              PlatformTransactionManager txManager) {
        this.settings = settings;
        this.outbox = outbox;
        this.settingService = settingService;
        this.transport = transport;
        this.campaigns = campaigns;
        this.sends = sends;
        this.users = users;
        this.workspaces = workspaces;
        this.messages = messages;
        this.tx = new TransactionTemplate(txManager);
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ───────────── Hết thời gian chạy ─────────────

    /** Sau khi giao dịch chuyển COMPLETED đã commit, trong giao dịch riêng. Lỗi chỉ ghi log. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCampaignNotice(CampaignNotice e) {
        if (e.type() != NotificationType.CAMPAIGN_COMPLETED || e.campaign().getId() == null) {
            return;
        }
        long id = e.campaign().getId();
        try {
            requiresNew.executeWithoutResult(s -> enqueueCompleted(id, Instant.now()));
        } catch (RuntimeException ex) {
            log.warn("[MAIL] không xếp được thư kết thúc cho chiến dịch id={}: {}", id, ex.toString());
        }
    }

    /** @return true = đã xếp một thư */
    boolean enqueueCompleted(long campaignId, Instant now) {
        MailSetting s = active();
        if (s == null || !s.isAlertCompleted() || outbox.existsByCampaignIdAndKind(campaignId, MailKind.CAMPAIGN_COMPLETED)) {
            return false;
        }
        Campaign c = campaigns.findById(campaignId).orElse(null);
        if (c == null) {
            return false;
        }
        Locale locale = MailSettingService.locale(s.getLanguage());
        Counts n = sends.counts(campaignId);
        String ended = MailSettingService.LAO_TIME.format(c.getEndAt() != null && c.getEndAt().isBefore(now) ? c.getEndAt() : now);
        List<String> body = new ArrayList<>();
        body.add(msg(locale, "mail.completed.intro", c.getCode(), c.getName(), workspace(c), ended));
        body.add("");
        body.add(msg(locale, "mail.totals.completed", num(locale, n.sent()), num(locale, n.failed()),
                num(locale, n.skipped() + n.pending())));
        MailOutbox m = draft(s, c, MailKind.CAMPAIGN_COMPLETED, msg(locale, "mail.completed.subject", c.getCode(), c.getName()),
                finish(s, c, locale, body), now);
        outbox.save(m);
        log.info("[MAIL] xếp thư kết thúc {} → {}", c.getCode(), m.getStatus() == MailStatus.SKIPPED ? "không có người nhận" : m.getRecipients());
        return true;
    }

    // ───────────── Tin gửi lỗi ─────────────

    /** Job gọi mỗi phút. @return số thư báo lỗi vừa xếp */
    public int collectFailures(Instant now) {
        MailSetting s = active();
        if (s == null || !s.isAlertFailure()) {
            return 0;
        }
        Instant floor = now.minus(LOOKBACK);
        int queued = 0;
        for (Long id : sends.campaignsWithFailures(floor, now)) {
            try {
                if (Boolean.TRUE.equals(tx.execute(st -> enqueueFailures(id, s, floor, now)))) {
                    queued++;
                }
            } catch (RuntimeException e) {
                log.warn("[MAIL] không xếp được thư báo lỗi cho chiến dịch id={}: {}", id, e.toString());
            }
        }
        return queued;
    }

    boolean enqueueFailures(long campaignId, MailSetting s, Instant floor, Instant now) {
        MailOutbox last = outbox.findFirstByCampaignIdAndKindOrderByCreatedAtDescIdDesc(campaignId, MailKind.CAMPAIGN_SEND_FAILED)
                .orElse(null);
        if (last != null && last.getCreatedAt().plus(Duration.ofMinutes(s.getFailureIntervalMinutes())).isAfter(now)) {
            return false;
        }
        Instant from = last == null || last.getPeriodTo() == null || last.getPeriodTo().isBefore(floor) ? floor : last.getPeriodTo();
        long failed = sends.failedBetween(campaignId, from, now);
        if (failed == 0) {
            return false;
        }
        Campaign c = campaigns.findById(campaignId).orElse(null);
        if (c == null) {
            return false;
        }
        Locale locale = MailSettingService.locale(s.getLanguage());
        Counts n = sends.counts(campaignId);
        // khoảng hiển thị bắt đầu từ tin lỗi đầu tiên (lần đầu "from" là mốc 24 giờ trước, không có nghĩa với người đọc)
        Instant first = sends.firstFailedAt(campaignId, from, now);
        Instant shownFrom = first == null || last != null ? from : first;
        List<String> body = new ArrayList<>();
        body.add(msg(locale, "mail.failed.intro", c.getCode(), c.getName(), workspace(c), num(locale, failed),
                MailSettingService.LAO_TIME.format(shownFrom), MailSettingService.LAO_TIME.format(now)));
        body.add("");
        body.add(msg(locale, "mail.failed.reasons"));
        for (FailureReason r : sends.topFailureReasons(campaignId, from, now, TOP_REASONS)) {
            body.add(msg(locale, "mail.failed.reason", num(locale, r.count()), MailSettingService.truncate(r.detail(), REASON_MAX)));
        }
        body.add("");
        body.add(msg(locale, "mail.totals.running", num(locale, n.sent()), num(locale, n.failed()), num(locale, n.pending()),
                num(locale, n.skipped())));
        body.add(msg(locale, "mail.failed.interval", num(locale, s.getFailureIntervalMinutes())));
        MailOutbox m = draft(s, c, MailKind.CAMPAIGN_SEND_FAILED,
                msg(locale, "mail.failed.subject", c.getCode(), c.getName(), num(locale, failed)), finish(s, c, locale, body), now);
        m.setPeriodFrom(from);
        m.setPeriodTo(now);
        m.setFailedCount(failed);
        outbox.save(m);
        log.info("[MAIL] xếp thư báo {} tin lỗi của {} → {}", failed, c.getCode(),
                m.getStatus() == MailStatus.SKIPPED ? "không có người nhận" : m.getRecipients());
        return true;
    }

    // ───────────── Gửi ─────────────

    /** Job gọi mỗi phút: gửi thư tới hạn. Lỗi → thử lại sau 5, 10 phút; hết {@value #MAX_ATTEMPTS} lần → FAILED. */
    public int deliverDue(Instant now) {
        List<MailOutbox> due = outbox.findTop20ByStatusAndNextAtLessThanEqualOrderByNextAtAscIdAsc(MailStatus.PENDING, now);
        if (due.isEmpty()) {
            return 0;
        }
        MailSetting s = settings.findById(MailSetting.SINGLETON_ID).orElse(null);
        MailTransport.Server server = null;
        MailTransport.Result serverProblem = null;
        if (s != null && s.isEnabled()) {
            try {
                server = settingService.server(s);
            } catch (IllegalStateException e) {
                serverProblem = MailSettingService.undecryptable();
            }
        }
        for (MailOutbox m : due) {
            if (s == null || !s.isEnabled()) {
                m.setStatus(MailStatus.SKIPPED);
                m.setLastError("Đã tắt gửi email cảnh báo");
                outbox.save(m);
                continue;
            }
            MailTransport.Result r = serverProblem != null ? serverProblem
                    : transport.send(server, new MailTransport.Message(s.getFromAddress(), s.getFromName(),
                    recipients(m.getRecipients()), m.getSubject(), m.getBody()));
            Instant done = Instant.now();
            m.setAttempts(m.getAttempts() + 1);
            if (r.ok()) {
                m.setStatus(MailStatus.SENT);
                m.setSentAt(done);
                m.setLastError(null);
            } else {
                m.setLastError(MailSettingService.truncate(r.code() + (r.detail() == null ? "" : ": " + r.detail()), 500));
                if (m.getAttempts() >= MAX_ATTEMPTS) {
                    m.setStatus(MailStatus.FAILED);
                } else {
                    m.setNextAt(now.plus(RETRY_STEP.multipliedBy(m.getAttempts())));
                }
            }
            outbox.save(m);
            log.info("[MAIL] thư {} #{} ({}) lần {}: {} {}", m.getKind(), m.getId(), m.getRecipients(), m.getAttempts(),
                    r.code(), r.detail());
        }
        return due.size();
    }

    // ───────────── Dựng thư ─────────────

    private MailSetting active() {
        return settings.findById(MailSetting.SINGLETON_ID).filter(MailSetting::isEnabled).orElse(null);
    }

    private MailOutbox draft(MailSetting s, Campaign c, MailKind kind, String subject, String body, Instant now) {
        MailOutbox m = new MailOutbox();
        m.setKind(kind);
        m.setCampaignId(c.getId());
        m.setWorkspaceId(c.getWorkspaceId());
        m.setSubject(MailSettingService.truncate(subject, 500));
        m.setBody(body);
        m.setCreatedAt(now);
        m.setNextAt(now);
        Set<String> to = recipientsOf(c);
        if (to.isEmpty()) {
            m.setStatus(MailStatus.SKIPPED);
            m.setLastError("Người tạo và người duyệt chưa có email (hoặc tài khoản đã bị khoá)");
        } else {
            m.setStatus(MailStatus.PENDING);
            m.setRecipients(String.join(",", to));
        }
        return m;
    }

    private String finish(MailSetting s, Campaign c, Locale locale, List<String> lines) {
        List<String> out = new ArrayList<>(lines);
        if (s.getAppUrl() != null) {
            out.add("");
            out.add(msg(locale, "mail.link", s.getAppUrl() + "/campaigns/" + c.getId()));
        }
        out.add("");
        out.add("—");
        out.add(msg(locale, "mail.footer"));
        return String.join("\n", out);
    }

    /** Email của người tạo và người duyệt gần nhất: tài khoản ACTIVE, địa chỉ hợp lệ, không trùng (không phân biệt hoa thường). */
    Set<String> recipientsOf(Campaign c) {
        List<String> usernames = new ArrayList<>();
        if (c.getCreatedBy() != null) {
            usernames.add(c.getCreatedBy());
        }
        String approver = lastApprover(c.getHistory());
        if (approver != null) {
            usernames.add(approver);
        }
        Set<String> seen = new LinkedHashSet<>();
        Set<String> out = new LinkedHashSet<>();
        for (String u : usernames) {
            users.findByUsername(u)
                    .filter(a -> a.getStatus() == UserStatus.ACTIVE)
                    .map(AppUser::getEmail)
                    .map(String::trim)
                    .filter(MailSettingService::validEmail)
                    .filter(e -> seen.add(e.toLowerCase(Locale.ROOT)))
                    .ifPresent(out::add);
        }
        return out;
    }

    static String lastApprover(List<HistoryEntry> history) {
        if (history == null) {
            return null;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            HistoryEntry h = history.get(i);
            if (h != null && "APPROVE".equals(h.action()) && h.actor() != null && !h.actor().isBlank()) {
                return h.actor();
            }
        }
        return null;
    }

    static List<String> recipients(String csv) {
        return csv == null || csv.isBlank() ? List.of()
                : Arrays.stream(csv.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    private String workspace(Campaign c) {
        return workspaces.findById(c.getWorkspaceId()).map(w -> w.getCode()).orElse("#" + c.getWorkspaceId());
    }

    private String msg(Locale locale, String key, Object... args) {
        return messages.getMessage(key, args.length == 0 ? null : args, key, locale);
    }

    private static String num(Locale locale, long n) {
        return NumberFormat.getIntegerInstance(locale).format(n);
    }
}
