package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.contact.ContactGuard;
import com.unitel.unicampaign.domain.contact.ContactPolicy;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.SilentHours;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.SendRow;
import com.unitel.unicampaign.domain.charging.CggwGift;
import com.unitel.unicampaign.domain.charging.ChargingGateway;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuoteService;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.MtGateway;
import com.unitel.unicampaign.domain.settings.NotificationSetting;
import com.unitel.unicampaign.domain.settings.NotificationSettingService;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SenderPolicy;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SmsRoute;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WaRoute;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway;
import com.unitel.unicampaign.domain.ussd.UssdException;
import com.unitel.unicampaign.domain.ussd.UssdGateway;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Bộ máy gửi tin chiến dịch: SMS qua gateway SOAP sendMT của đầu số ({@link MtGateway}, 19/12/2026), WhatsApp qua
 * ADA WhatsApp Business API của brand ({@link WhatsAppGateway}, tin template — 23/12/2026) và cộng tài nguyên qua CGGW
 * {@code processCharging} ({@link ChargingGatewayService}, BalTypeID theo {@link CggwGift} — 28/12/2026).
 * Hai bước, đều do job nền ở unicampaign-infra gọi:
 * <ol>
 *   <li>{@link #planDue}: chiến dịch STATIC vừa RUNNING được lập danh sách gửi một lần — thuê bao của tệp (Thử nghiệm:
 *       mẫu ngẫu nhiên {@code testLimit} số, cố định theo chiến dịch) chia vào các nhóm theo % (nhóm đối chứng không nhận), mỗi hành động SMS / WhatsApp / cộng tài nguyên của nhóm một
 *       dòng, hạn gửi = lúc lập + "chờ X phút" (nhóm tuần tự cộng dồn các bước trước).</li>
 *   <li>{@link #dispatchDue}: lấy tin tới hạn của chiến dịch đang RUNNING (tạm dừng thì chờ), kiểm rồi gửi, ghi kết quả.</li>
 * </ol>
 * Quy tắc khi gửi: chế độ WHITELIST (mặc định) chỉ gửi số đang bật trong whitelist bắn thử; số thuộc tệp của chiến dịch
 * loại trừ còn chạy → bỏ qua; khung giờ không gửi của chiến dịch và của đầu số (hoặc cấu hình chung) → dời tới hết
 * khung; hạn mức ngày của đầu số → dời sang 00:00 hôm sau (giờ Lào); TPS mỗi đầu số; lỗi chưa tới được gateway
 * (từ chối kết nối / sai địa chỉ) → gửi lại theo số lần và khoảng cách cấu hình; {@code sendMTResult} khác 0 → lỗi,
 * không gửi lại (chưa rõ nghĩa mã). WhatsApp: ADA nhận gửi ({@code errorCode 0}) → SENT, lưu mã tin để webhook trạng
 * thái giao tin cập nhật "đã nhận"; ADA từ chối (template chưa duyệt, sai số gửi…) → lỗi, không gửi lại.
 *
 * <p>Cộng tài nguyên (CGGW, {@code CHANNEL = 'CGGW'}): cùng whitelist, chiến dịch loại trừ, danh sách không gửi / số ngoài
 * Unitel / rời mạng và khung giờ không gửi của chiến dịch; không áp Frequency Cap, khung giờ / hạn mức của đầu số.
 * CGGW tắt hoặc chưa cấu hình → lỗi, không gọi, không tính phí. {@code ErrorCode} 0 / {@code 0|số dư} → SENT; CGGW từ
 * chối (mã trong {@code ErrorCode}, hoặc {@code return} khi ErrorCode rỗng) → lỗi, không gửi lại; chưa kết nối được
 * (từ chối kết nối / sai địa chỉ) → gửi lại theo cấu hình chung; hết thời gian chờ → lỗi, không gửi lại (có thể CGGW đã
 * cộng). AddDays = hạn dùng của hành động (mặc định {@value ChargingGatewayService#DEFAULT_ADD_DAYS}), Cộng tiền TK
 * chính gửi 0. Hai lượt cộng liên tiếp cho cùng một số cách nhau ít nhất sang giây kế tiếp — CGGW từ chối (201) bộ
 * (msisdn, reqTime, providerid, serviceId, cmd, charging) trùng trong 2 giờ.
 *
 * <p>Đã chi và tự dừng (V34, SRS BR-06.16): mỗi tin đẩy tới gateway ghi đơn giá × số tin SMS ghép theo Bảng giá đang
 * áp dụng lúc gửi; lỗi sau khi hết số lần gửi lại tính 0 nếu bật Hoàn tài nguyên. Trước khi gửi, chiến dịch có Ngân sách
 * tối đa mà Đã chi đã chạm ngân sách, hoặc cộng tin này sẽ vượt → chiến dịch tự dừng ({@link CampaignService#stopOnBudget})
 * và tin bị bỏ qua — Đã chi không bao giờ vượt ngân sách.
 *
 * <p>USSD Push (đợt 1, "Đặc tả API USSD Push" v1.2): mỗi lượt một lần gọi API 09 với đúng một số, {@code programId} =
 * kịch bản của hành động (lưu ở templateId), {@code campaignId} = mã chiến dịch (báo cáo API 10 theo mã này),
 * {@code batchId} = {@code UC-<id dòng gửi>} — USSD coi cùng batchId là một lô, nên gửi lại sau khi hết thời gian chờ /
 * mất kết nối / USSD lỗi 5xx không làm thuê bao nhận hai lần; {@code expiresAt} = ngày kết thúc chiến dịch (chưa có
 * hoặc đã qua → sau {@value #USSD_DEFAULT_TTL_HOURS} giờ). Cùng whitelist, chiến dịch loại trừ, chống làm phiền và
 * khung giờ không gửi của chiến dịch / cấu hình chung; khung giờ của kịch bản do USSD tự chờ. INSERTED / DUPLICATE →
 * SENT (đã vào hàng chờ USSD); USSD từ chối (4xx) → lỗi, không gửi lại.
 *
 * <p>Tạm làm (P10 trong docs/tinh_nang_bo_sung.md): lịch Theo chu kỳ chỉ gửi một lần cho mỗi thuê bao × hành động;
 * Cộng tiền U-Money, điều kiện gửi theo hành trình, mục tiêu chưa được xử lý.
 */
@Slf4j
@Service
public class CampaignDispatcher {

    /** Chế độ gửi ({@code unicampaign.dispatch.mode}). */
    public enum Mode { OFF, WHITELIST, ALL }

    /** Kênh bộ máy đã gửi được — hành động kênh khác chưa được lập danh sách gửi. */
    public static final java.util.Set<Channel> DISPATCHED = java.util.EnumSet.of(Channel.SMS, Channel.WHATSAPP, Channel.USSD);

    /** Hạn gửi USSD khi chiến dịch không có ngày kết thúc (hoặc đã qua). */
    static final int USSD_DEFAULT_TTL_HOURS = 24;
    /** Khoá TPS của USSD Push (không có đầu số). */
    static final String USSD_SENDER_KEY = "USSD:push";

    /** Lỗi chắc chắn chưa tới được gateway — gửi lại không làm khách nhận hai lần. */
    /** Phần thời gian của requestId lượt cộng CGGW (giờ Lào), như cộng thử. */
    private static final java.time.format.DateTimeFormatter REQ_ID_TIME =
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(Times.ZONE);

    static final List<ConnectionTestCode> RETRYABLE = List.of(ConnectionTestCode.REFUSED, ConnectionTestCode.UNKNOWN_HOST);

    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final CampaignRepository campaigns;
    private final CampaignSendStore store;
    private final SenderNumberService senders;
    private final NotificationSettingService settings;
    private final MtGateway mtGateway;
    private final WhatsAppGateway whatsApp;
    private final PriceQuoteService priceQuotes;
    private final CampaignService campaignService;
    private final TransactionTemplate tx;
    private final Mode mode;
    private final int batchSize;
    private final int defaultTps;
    private final Sleeper sleeper;
    private final ContactGuard guard;
    private final ChargingGatewayService charging;
    private final UssdGatewayService ussdService;
    private final UssdGateway ussd;
    /** Lần gửi gần nhất của mỗi đầu số (nanoTime) — giữ TPS; job chạy một luồng nên không cần đồng bộ. */
    private final Map<String, Long> lastSend = new HashMap<>();

    @Autowired
    public CampaignDispatcher(CampaignRepository campaigns, CampaignSendStore store, SenderNumberService senders,
                              NotificationSettingService settings, MtGateway mtGateway, WhatsAppGateway whatsApp,
                              PriceQuoteService priceQuotes, @Lazy CampaignService campaignService, ContactGuard guard,
                              ChargingGatewayService charging, UssdGatewayService ussdService, UssdGateway ussd,
                              PlatformTransactionManager txManager,
                              @Value("${unicampaign.dispatch.mode:WHITELIST}") String mode,
                              @Value("${unicampaign.dispatch.batch-size:50}") int batchSize,
                              @Value("${unicampaign.dispatch.default-tps:10}") int defaultTps) {
        this(campaigns, store, senders, settings, mtGateway, whatsApp, priceQuotes, campaignService, guard, charging,
                ussdService, ussd, new TransactionTemplate(txManager), parseMode(mode), batchSize,
                defaultTps, Thread::sleep);
    }

    CampaignDispatcher(CampaignRepository campaigns, CampaignSendStore store, SenderNumberService senders,
                       NotificationSettingService settings, MtGateway mtGateway, WhatsAppGateway whatsApp,
                       PriceQuoteService priceQuotes, CampaignService campaignService, ContactGuard guard,
                       ChargingGatewayService charging, UssdGatewayService ussdService, UssdGateway ussd,
                       TransactionTemplate tx, Mode mode,
                       int batchSize, int defaultTps, Sleeper sleeper) {
        this.campaigns = campaigns;
        this.store = store;
        this.senders = senders;
        this.settings = settings;
        this.mtGateway = mtGateway;
        this.whatsApp = whatsApp;
        this.priceQuotes = priceQuotes;
        this.campaignService = campaignService;
        this.guard = guard;
        this.charging = charging;
        this.ussdService = ussdService;
        this.ussd = ussd;
        this.tx = tx;
        this.mode = mode;
        this.batchSize = Math.max(1, batchSize);
        this.defaultTps = Math.max(1, defaultTps);
        this.sleeper = sleeper;
    }

    static Mode parseMode(String s) {
        try {
            return Mode.valueOf(s == null ? "" : s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warn("[DISPATCH] unicampaign.dispatch.mode='{}' không hợp lệ — dùng WHITELIST", s);
            return Mode.WHITELIST;
        }
    }

    public Mode mode() {
        return mode;
    }

    /** BE vừa khởi động: tin còn SENDING của lần chạy trước → FAILED (không gửi lại). */
    public int recoverInterrupted(Instant now) {
        return store.failInterrupted(now);
    }

    // ── Bước 1: lập danh sách gửi ──────────────────────────────────────────────────────────────────────────────

    /** @return số tin mới được thêm vào danh sách gửi */
    public int planDue(Instant now) {
        if (mode == Mode.OFF) {
            return 0;
        }
        int total = 0;
        for (Long id : store.campaignsToPlan()) {
            try {
                Integer n = tx.execute(s -> planOne(id, now));
                total += n == null ? 0 : n;
            } catch (RuntimeException e) {
                log.warn("[DISPATCH] lập danh sách gửi chiến dịch id={} lỗi: {}", id, e.getMessage());
            }
        }
        return total;
    }

    int planOne(long id, Instant now) {
        Campaign c = campaigns.findById(id).orElse(null);
        if (c == null || c.getStatus() != CampaignStatus.RUNNING) {
            return 0;
        }
        int rows = 0;
        if (c.getSegment() != null) {
            Long limit = c.getMode() == CampaignMode.TEST && c.getTestLimit() != null ? Long.valueOf(c.getTestLimit()) : null;
            List<ActionGroup> groups = c.getActionGroups() == null ? List.of() : c.getActionGroups();
            int lo = 0;
            for (int gi = 0; gi < groups.size(); gi++) {
                ActionGroup g = groups.get(gi);
                int hi = Math.min(100, lo + Math.max(0, g.allocationPercent()));
                if (!g.isControl() && g.actions() != null && hi > lo) {
                    boolean sequential = g.mode() != GroupMode.PARALLEL;
                    long offset = 0;
                    for (int ai = 0; ai < g.actions().size(); ai++) {
                        CampaignAction a = g.actions().get(ai);
                        if (a == null) {
                            continue;
                        }
                        long at = sequential ? offset + Math.max(0, a.delayMinutes()) : Math.max(0, a.delayMinutes());
                        if (sequential) {
                            offset = at;
                        }
                        String channel = sendChannel(a.type());
                        if (channel != null) {
                            rows += store.plan(c.getId(), c.getWorkspaceId(), c.getSegment().getId(), limit, lo, hi,
                                    g.id(), actionKey(gi, ai, a), ai + 1, channel, now.plus(Duration.ofMinutes(at)),
                                    now);
                        }
                    }
                }
                lo = hi;
            }
        }
        store.markPlanned(c.getId(), now);
        log.info("[DISPATCH] {} lập danh sách gửi: {} lượt SMS / WhatsApp / USSD / cộng CGGW (chế độ {})", c.getCode(), rows, mode);
        return rows;
    }

    /** Kênh ghi vào danh sách gửi của loại hành động: SMS / WHATSAPP, {@code CGGW} với hành động cộng tài nguyên; null = bộ máy chưa xử lý. */
    static String sendChannel(ActionType type) {
        Channel ch = CampaignService.channelOf(type);
        if (DISPATCHED.contains(ch)) {
            return ch.name();
        }
        return CggwGift.isGift(type) ? CggwGift.SEND_CHANNEL : null;
    }

    /** Hành động bộ máy lập danh sách gửi (tin nhắn hoặc cộng tài nguyên). */
    public static boolean dispatched(ActionType type) {
        return sendChannel(type) != null;
    }

    /** Khoá hành động trong danh sách gửi: id FE sinh, thiếu thì theo vị trí nhóm / bước. */
    public static String actionKey(int groupIndex, int actionIndex, CampaignAction a) {
        return a.id() != null && !a.id().isBlank() ? a.id() : "g" + groupIndex + "a" + actionIndex;
    }

    // ── Bước 2: gửi ─────────────────────────────────────────────────────────────────────────────────────────────

    /** @return số tin đã xử lý trong lượt này (gửi / lỗi / bỏ qua / dời lịch) */
    public int dispatchDue(Instant now) {
        if (mode == Mode.OFF) {
            return 0;
        }
        store.skipFinished(now);
        List<SendRow> rows = store.claimDue(now, batchSize);
        if (rows.isEmpty()) {
            return 0;
        }
        Round round = new Round(settings.get(), CampaignCostCalculator.PriceTable.of(priceQuotes.active()), guard.policy());
        Map<Long, Campaign> byId = new HashMap<>();
        for (SendRow r : rows) {
            try {
                Campaign c = byId.computeIfAbsent(r.campaignId(), id -> campaigns.findById(id).orElse(null));
                process(r, c, round);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                store.reschedule(r.id(), Instant.now(), r.attempts(), null, null, "BE đang dừng — gửi ở lượt sau", Instant.now());
                return rows.size();
            } catch (RuntimeException e) {
                log.warn("[DISPATCH] tin id={} lỗi: {}", r.id(), e.toString());
                store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null, "Lỗi xử lý: " + e.getMessage(),
                        null, Instant.now());
            }
        }
        return rows.size();
    }

    /** Dữ liệu dùng chung trong một lượt gửi: cấu hình chung, bảng giá, đầu số, Đã chi của từng chiến dịch. */
    private static final class Round {
        final NotificationSetting global;
        final CampaignCostCalculator.PriceTable prices;
        final ContactPolicy policy;
        final Map<String, SmsRoute> routes = new HashMap<>();
        final Map<String, WaRoute> waRoutes = new HashMap<>();
        final Map<String, Long> sentToday = new HashMap<>();
        final Map<Long, BigDecimal> spent = new HashMap<>();
        /** Chiến dịch vừa tự dừng trong lượt này → mọi tin còn lại của nó bị bỏ qua. */
        final Map<Long, String> stopped = new HashMap<>();
        /** Cấu hình CGGW đọc một lần mỗi lượt (lượt đầu có hành động cộng tài nguyên). */
        ChargingGatewayService.EngineTarget cggw;
        /** Cấu hình USSD Push đọc một lần mỗi lượt (lượt đầu có hành động USSD). */
        UssdGatewayService.EngineTarget ussd;
        /** Giây (epoch) của lượt cộng CGGW gần nhất cho mỗi số — tránh trùng reqTime. */
        final Map<String, Long> lastChargeSecond = new HashMap<>();

        Round(NotificationSetting global, CampaignCostCalculator.PriceTable prices, ContactPolicy policy) {
            this.global = global;
            this.prices = prices;
            this.policy = policy;
        }
    }

    private void process(SendRow r, Campaign c, Round round) throws InterruptedException {
        NotificationSetting global = round.global;
        Instant now = Instant.now();
        CampaignAction a = c == null ? null : findAction(c, r.actionId());
        if (a == null) {
            store.finish(r.id(), CampaignSendStore.SKIPPED, r.attempts(), null, null,
                    "Hành động không còn trong chiến dịch", null, now);
            return;
        }
        if (round.stopped.containsKey(c.getId())) {
            store.finish(r.id(), CampaignSendStore.SKIPPED, r.attempts(), null, null, round.stopped.get(c.getId()), null, now);
            return;
        }
        if (CampaignService.channelOf(a.type()) == Channel.WHATSAPP) {
            processWhatsApp(r, c, a, round, now);
            return;
        }
        if (CggwGift.isGift(a.type())) {
            processGift(r, c, a, round, now);
            return;
        }
        if (CampaignService.channelOf(a.type()) == Channel.USSD) {
            processUssd(r, c, a, round, now);
            return;
        }
        SmsComposer.Composed m = SmsComposer.compose(a);
        if (!m.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null, m.problem(), null, now);
            return;
        }
        if (!eligible(r, c, round, now)) {
            return;
        }
        BigDecimal cost = CampaignCostCalculator.messageCost(a, round.prices);
        if (!withinBudget(r, c, cost, round, now)) {
            return;
        }
        SmsRoute route = round.routes.computeIfAbsent(c.getWorkspaceId() + "\u0000" + m.sender().toLowerCase(Locale.ROOT),
                k -> senders.smsRoute(c.getWorkspaceId(), m.sender()));
        if (!route.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), route.code(), null, route.problem(), null, now);
            return;
        }
        SenderPolicy p = route.policy() == null ? SenderPolicy.NONE : route.policy();
        String senderKey = Channel.SMS.name() + ":" + route.code().toLowerCase(Locale.ROOT);
        if (!admit(r, c, now, global, Channel.SMS, route.code(), p, senderKey, round.sentToday)) {
            return;
        }
        MtGateway.SendResult res = mtGateway.sendMt(route.target(), route.code(), r.isdn(), m.text());
        int attempts = r.attempts() + 1;
        Instant done = Instant.now();
        log.info("[DISPATCH] {} tin {} qua {} tới {}: {} {}", c.getCode(), r.id(), route.code(), mask(r.isdn()),
                res.code(), res.detail());
        if (res.ok() && "0".equals(res.mtResult())) {
            store.finish(r.id(), CampaignSendStore.SENT, attempts, route.code(), res.mtResult(), res.detail(), done, done);
            round.sentToday.computeIfPresent(senderKey, (k, v) -> v + 1);
            charge(r, c, a, cost, true, round);
        } else if (res.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, attempts, route.code(), res.mtResult(),
                    "Gateway trả sendMTResult=" + Objects.requireNonNullElse(res.mtResult(), "(rỗng)")
                            + " (khác 0, chưa rõ nghĩa) — không gửi lại", null, done);
            charge(r, c, a, cost, false, round);
        } else if (failOrRetry(r, attempts, done, route.code(), res.code(), res.code().name(), res.detail(), p, global)) {
            charge(r, c, a, cost, false, round);
        }
    }

    /** Tin template WhatsApp qua ADA (V31). */
    private void processWhatsApp(SendRow r, Campaign c, CampaignAction a, Round round, Instant now)
            throws InterruptedException {
        NotificationSetting global = round.global;
        WhatsAppComposer.Composed m = WhatsAppComposer.compose(a);
        if (!m.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null, m.problem(), null, now);
            return;
        }
        if (!eligible(r, c, round, now)) {
            return;
        }
        BigDecimal cost = CampaignCostCalculator.messageCost(a, round.prices);
        if (!withinBudget(r, c, cost, round, now)) {
            return;
        }
        WaRoute route = round.waRoutes.computeIfAbsent(c.getWorkspaceId() + "\u0000" + m.sender().toLowerCase(Locale.ROOT),
                k -> senders.waRoute(c.getWorkspaceId(), m.sender()));
        if (!route.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), route.code(), null, route.problem(), null, now);
            return;
        }
        SenderPolicy p = route.policy() == null ? SenderPolicy.NONE : route.policy();
        String senderKey = Channel.WHATSAPP.name() + ":" + route.code().toLowerCase(Locale.ROOT);
        if (!admit(r, c, now, global, Channel.WHATSAPP, route.code(), p, senderKey, round.sentToday)) {
            return;
        }
        WhatsAppGateway.SendResult res = whatsApp.sendTemplate(route.target(), m.to(r.isdn()));
        int attempts = r.attempts() + 1;
        Instant done = Instant.now();
        log.info("[DISPATCH] {} tin {} WhatsApp qua {} tới {} (template {}): {} {}", c.getCode(), r.id(), route.code(),
                mask(r.isdn()), m.templateName(), res.code(), res.detail());
        if (res.ok()) {
            store.finish(r.id(), CampaignSendStore.SENT, attempts, route.code(), "0", res.detail(), done, res.messageId(), done);
            round.sentToday.computeIfPresent(senderKey, (k, v) -> v + 1);
            charge(r, c, a, cost, true, round);
        } else {
            String resultCode = res.errorCode() != null ? String.valueOf(res.errorCode()) : res.code().name();
            if (failOrRetry(r, attempts, done, route.code(), res.code(), resultCode, res.detail(), p, global)) {
                charge(r, c, a, cost, false, round);
            }
        }
    }

    /** Cộng tài nguyên qua CGGW {@code processCharging} (28/12/2026) — đổi số dư thật của thuê bao. */
    private void processGift(SendRow r, Campaign c, CampaignAction a, Round round, Instant now) throws InterruptedException {
        int balTypeId = CggwGift.balTypeId(a.type());
        Long amount = giftAmount(a);
        if (amount == null) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null,
                    "Số lượng phải là số nguyên từ 1 đến " + CggwGift.MAX_AMOUNT + " (hiện " + plain(a.amount()) + ")", null, now);
            return;
        }
        if (!eligible(r, c, round, now, false)) {
            return;
        }
        Instant quietUntil = silentUntil(now, c.getSchedule() == null ? null : c.getSchedule().silentHours());
        if (quietUntil != null) {
            store.reschedule(r.id(), quietUntil, r.attempts(), null, null,
                    "Khung giờ không gửi của chiến dịch — dời tới " + hhmm(quietUntil), now);
            return;
        }
        if (round.cggw == null) {
            round.cggw = charging.engineTarget();
        }
        if (!round.cggw.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null, round.cggw.problem(), null, now);
            return;
        }
        BigDecimal cost = CampaignCostCalculator.messageCost(a, round.prices);
        if (!withinBudget(r, c, cost, round, now)) {
            return;
        }
        pace(CggwGift.SEND_CHANNEL, defaultTps);
        Instant at = nextChargeSecond(r.isdn(), round);
        int addDays = a.type() == ActionType.ADD_MONEY ? 0
                : a.validityDays() != null && a.validityDays() > 0 ? a.validityDays() : ChargingGatewayService.DEFAULT_ADD_DAYS;
        String requestId = r.isdn() + "_" + REQ_ID_TIME.format(at) + "_" + r.id();
        ChargingGateway.Result res = charging.engineCharge(round.cggw, r.isdn(), balTypeId, amount, addDays,
                CggwGift.contents(c.getCode(), a.type()), requestId, at);
        int attempts = r.attempts() + 1;
        Instant done = Instant.now();
        String code = cggwCode(res);
        log.info("[DISPATCH] {} lượt {} cộng CGGW {} BalTypeID={} AddDays={} cho {} (requestId={}): {} {}", c.getCode(),
                r.id(), amount, balTypeId, addDays, mask(r.isdn()), requestId, res.code(), res.detail());
        String detail = "BalTypeID " + balTypeId + " · " + res.detail();
        if (res.ok()) {
            store.finish(r.id(), CampaignSendStore.SENT, attempts, null, code, detail, done, done);
            charge(r, c, a, cost, true, round);
        } else if (failOrRetry(r, attempts, done, null, res.code(), code, detail, SenderPolicy.NONE, round.global)) {
            charge(r, c, a, cost, false, round);
        }
    }

    /** USSD Push API 09 (đợt 1) — một số mỗi lượt, batchId theo dòng gửi nên gửi lại không trùng. */
    private void processUssd(SendRow r, Campaign c, CampaignAction a, Round round, Instant now) throws InterruptedException {
        Long programId = UssdGatewayService.programIdOf(a.templateId());
        if (programId == null) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null, "Hành động USSD chưa chọn kịch bản",
                    null, now);
            return;
        }
        if (!eligible(r, c, round, now)) {
            return;
        }
        if (round.ussd == null) {
            round.ussd = ussdService.engineTarget();
        }
        if (!round.ussd.ok()) {
            store.finish(r.id(), CampaignSendStore.FAILED, r.attempts(), null, null, round.ussd.problem(), null, now);
            return;
        }
        BigDecimal cost = CampaignCostCalculator.messageCost(a, round.prices);
        if (!withinBudget(r, c, cost, round, now)) {
            return;
        }
        if (!admit(r, c, now, round.global, Channel.USSD, null, SenderPolicy.NONE, USSD_SENDER_KEY, round.sentToday)) {
            return;
        }
        String batchId = ussdBatchId(r.id());
        OffsetDateTime expiresAt = ussdExpiresAt(c, Instant.now());
        int attempts = r.attempts() + 1;
        String code = "P" + programId;
        try {
            UssdGateway.PushResult res = ussd.push(round.ussd.target(), c.getCode(), programId, batchId, expiresAt,
                    List.of(r.isdn()));
            Instant done = Instant.now();
            UssdGateway.PushItem item = res.items() == null || res.items().isEmpty() ? null : res.items().get(0);
            String result = item == null || item.result() == null
                    ? (res.insertedCount() > 0 ? "INSERTED" : res.duplicateCount() > 0 ? "DUPLICATE" : null) : item.result();
            log.info("[DISPATCH] {} lượt {} USSD kịch bản {} tới {} (batchId={}): {}", c.getCode(), r.id(), programId,
                    mask(r.isdn()), batchId, result);
            if ("INSERTED".equals(result) || "DUPLICATE".equals(result)) {
                String detail = "Đã vào hàng chờ USSD (kịch bản " + programId + ", batchId " + batchId
                        + (item != null && item.queueId() != null ? ", queueId " + item.queueId() : "") + ")"
                        + ("DUPLICATE".equals(result) ? " — lô đã gửi từ trước" : "");
                store.finish(r.id(), CampaignSendStore.SENT, attempts, code, result, detail, done, done);
                charge(r, c, a, cost, true, round);
            } else {
                store.finish(r.id(), CampaignSendStore.FAILED, attempts, code, result,
                        "USSD không nhận số (" + Objects.requireNonNullElse(result, "không có kết quả") + ") — không gửi lại",
                        null, done);
                charge(r, c, a, cost, false, round);
            }
        } catch (UssdException e) {
            Instant done = Instant.now();
            String resultCode = e.code() != null ? e.code() : e.httpStatus() != null ? "HTTP " + e.httpStatus() : e.kind().name();
            resultCode = resultCode.length() > 32 ? resultCode.substring(0, 32) : resultCode;
            log.info("[DISPATCH] {} lượt {} USSD kịch bản {} tới {} (batchId={}) lỗi: {}", c.getCode(), r.id(), programId,
                    mask(r.isdn()), batchId, e.describe());
            if (failOrRetry(r, attempts, done, code, ussdRetryable(e), resultCode, e.describe(), SenderPolicy.NONE,
                    round.global)) {
                charge(r, c, a, cost, false, round);
            }
        }
    }

    /** batchId gửi USSD: theo dòng gửi — gửi lại cùng dòng là cùng lô (USSD trả DUPLICATE, không gửi thêm). */
    static String ussdBatchId(long sendRowId) {
        return "UC-" + sendRowId;
    }

    /** Hạn gửi USSD: ngày kết thúc chiến dịch nếu còn ở tương lai, ngược lại {@code now} + {@value #USSD_DEFAULT_TTL_HOURS} giờ. */
    static OffsetDateTime ussdExpiresAt(Campaign c, Instant now) {
        Instant end = c.getEndAt();
        Instant at = end != null && end.isAfter(now.plusSeconds(60)) ? end : now.plus(Duration.ofHours(USSD_DEFAULT_TTL_HOURS));
        return at.atZone(Times.ZONE).toOffsetDateTime().withNano(0);
    }

    /** Lỗi USSD gửi lại được: hết thời gian chờ, không kết nối được, USSD lỗi 5xx — batchId giữ nguyên nên không trùng. */
    static boolean ussdRetryable(UssdException e) {
        return e.kind() == UssdException.Kind.TIMEOUT || e.kind() == UssdException.Kind.UNREACHABLE
                || e.kind() == UssdException.Kind.SERVER_ERROR;
    }

    /** Số lượng gửi CGGW: số nguyên 1..{@value CggwGift#MAX_AMOUNT}; sai → null. */
    static Long giftAmount(CampaignAction a) {
        BigDecimal v = a.amount();
        if (v == null || v.signum() <= 0 || v.stripTrailingZeros().scale() > 0
                || v.compareTo(BigDecimal.valueOf(CggwGift.MAX_AMOUNT)) > 0) {
            return null;
        }
        return v.longValueExact();
    }

    private static String plain(BigDecimal v) {
        return v == null ? "trống" : v.stripTrailingZeros().toPlainString();
    }

    /** Mã kết quả CGGW lưu vào RESULT_CODE (≤ 32 ký tự): ErrorCode, rỗng thì return, không có phản hồi thì mã kết nối. */
    static String cggwCode(ChargingGateway.Result res) {
        String v = res.errorCode() != null && !res.errorCode().isBlank() ? res.errorCode().trim()
                : res.returnValue() != null && !res.returnValue().isBlank() ? res.returnValue().trim() : res.code().name();
        return v.length() > 32 ? v.substring(0, 32) : v;
    }

    /** Lúc gửi reqTime cho {@code isdn}: lượt trước cho cùng số rơi cùng giây → chờ sang giây kế tiếp. */
    private Instant nextChargeSecond(String isdn, Round round) throws InterruptedException {
        Instant at = Instant.now();
        Long last = round.lastChargeSecond.get(isdn);
        if (last != null && at.getEpochSecond() <= last) {
            long waitMs = (last + 1) * 1000 - at.toEpochMilli() + 5;
            if (waitMs > 0) {
                sleeper.sleep(waitMs);
            }
            at = Instant.ofEpochSecond(Math.max(last + 1, Instant.now().getEpochSecond()));
        }
        round.lastChargeSecond.put(isdn, at.getEpochSecond());
        return at;
    }

    /**
     * Whitelist (chế độ WHITELIST), chiến dịch loại trừ và quy tắc chống làm phiền ({@link ContactGuard}): không được gửi
     * → ghi SKIPPED, trả false.
     */
    private boolean eligible(SendRow r, Campaign c, Round round, Instant now) {
        return eligible(r, c, round, now, true);
    }

    /** {@code message} = false: lượt cộng CGGW — không áp Frequency Cap ({@link ContactGuard#skipReason(String, ContactPolicy, Instant, boolean)}). */
    private boolean eligible(SendRow r, Campaign c, Round round, Instant now, boolean message) {
        if (mode == Mode.WHITELIST && !store.whitelisted(r.isdn())) {
            store.finish(r.id(), CampaignSendStore.SKIPPED, r.attempts(), null, null,
                    "Chưa bật gửi cho mọi thuê bao — hiện chỉ gửi tới số trong whitelist bắn thử", null, now);
            return false;
        }
        String excluded = store.excludedBy(r.isdn(), c.getExcludeCampaignIds());
        if (excluded != null) {
            store.finish(r.id(), CampaignSendStore.SKIPPED, r.attempts(), null, null,
                    "Thuộc tệp của chiến dịch loại trừ " + excluded + " đang chạy", null, now);
            return false;
        }
        String blocked = message ? guard.skipReason(r.isdn(), round.policy, now) : guard.skipReason(r.isdn(), round.policy, now, false);
        if (blocked != null) {
            store.finish(r.id(), CampaignSendStore.SKIPPED, r.attempts(), null, null, blocked, null, now);
            return false;
        }
        return true;
    }

    /**
     * Khung giờ không gửi (chiến dịch + đầu số / cấu hình chung) và hạn mức ngày của đầu số: chưa được gửi → dời lịch,
     * trả false; được gửi → chờ đủ khoảng cách TPS rồi trả true.
     */
    private boolean admit(SendRow r, Campaign c, Instant now, NotificationSetting global, Channel channel, String code,
                          SenderPolicy p, String senderKey, Map<String, Long> sentToday) throws InterruptedException {
        boolean senderQuiet = p.silentEnabled() != null ? p.silentEnabled() : global.isSilentHoursEnabled();
        Instant quietUntil = later(silentUntil(now, c.getSchedule() == null ? null : c.getSchedule().silentHours()),
                senderQuiet ? silentUntil(now, or(p.silentFrom(), global.getSilentFrom()), or(p.silentTo(), global.getSilentTo()))
                        : null);
        if (quietUntil != null) {
            store.reschedule(r.id(), quietUntil, r.attempts(), code, null,
                    "Khung giờ không gửi — dời tới " + hhmm(quietUntil), now);
            return false;
        }
        if (p.dailyLimit() != null && p.dailyLimit() > 0) {
            long used = sentToday.computeIfAbsent(senderKey, k -> store.sentBySenderSince(channel.name(), code, startOfDay(now)));
            if (used >= p.dailyLimit()) {
                store.reschedule(r.id(), startOfDay(now).plus(Duration.ofDays(1)), r.attempts(), code, null,
                        "Đầu số " + code + " đã đạt hạn mức " + p.dailyLimit() + " tin/ngày — dời sang ngày sau", now);
                return false;
            }
        }
        pace(senderKey, p.tps() != null && p.tps() > 0 ? p.tps() : defaultTps);
        return true;
    }

    /** Lỗi chưa tới được gateway và còn lượt → gửi lại theo chính sách (trả false); còn lại → FAILED (trả true). */
    private boolean failOrRetry(SendRow r, int attempts, Instant done, String code, ConnectionTestCode resCode, String resultCode,
                             String detail, SenderPolicy p, NotificationSetting global) {
        return failOrRetry(r, attempts, done, code, RETRYABLE.contains(resCode), resultCode, detail, p, global);
    }

    private boolean failOrRetry(SendRow r, int attempts, Instant done, String code, boolean retryable, String resultCode,
                             String detail, SenderPolicy p, NotificationSetting global) {
        int retryMax = Math.max(0, p.retryMax() != null ? p.retryMax() : global.getRetryMaxAttempts());
        int interval = Math.max(1, p.retryIntervalMin() != null ? p.retryIntervalMin() : global.getRetryIntervalMinutes());
        if (retryable && attempts <= retryMax) {
            Instant next = done.plus(Duration.ofMinutes(interval));
            store.reschedule(r.id(), next, attempts, code, resultCode,
                    detail + " — gửi lại lúc " + hhmm(next) + " (lần " + (attempts + 1) + "/" + (retryMax + 1) + ")", done);
            return false;
        }
        store.finish(r.id(), CampaignSendStore.FAILED, attempts, code, resultCode, detail, null, done);
        return true;
    }

    /**
     * Ngân sách tối đa (BR-06.16): chiến dịch có ngân sách &gt; 0 mà Đã chi đã chạm ngân sách, hoặc cộng {@code cost} của
     * tin này sẽ vượt → tự dừng chiến dịch, tin này bị bỏ qua, trả false.
     */
    private boolean withinBudget(SendRow r, Campaign c, BigDecimal cost, Round round, Instant now) {
        BigDecimal max = c.getBudgetMax();
        if (max == null || max.signum() <= 0) {
            return true;
        }
        BigDecimal spent = round.spent.computeIfAbsent(c.getId(), store::spent);
        if (spent.compareTo(max) < 0 && spent.add(cost).compareTo(max) <= 0) {
            return true;
        }
        String note = CampaignService.budgetStopNote(spent, max);
        round.stopped.put(c.getId(), note);
        campaignService.stopOnBudget(c.getId(), spent, max);
        store.finish(r.id(), CampaignSendStore.SKIPPED, r.attempts(), null, null, note, null, now);
        return false;
    }

    /**
     * Ghi chi phí của tin đã đẩy tới gateway (V34): gửi thành công → {@code cost}; lỗi sau khi hết số lần gửi lại → 0 nếu
     * bật Hoàn tài nguyên, ngược lại {@code cost}. Cộng vào Đã chi của lượt để xét ngân sách cho tin kế tiếp.
     */
    private void charge(SendRow r, Campaign c, CampaignAction a, BigDecimal cost, boolean sent, Round round) {
        BigDecimal charged = sent || !round.global.isRefundOnFailure() ? cost : BigDecimal.ZERO;
        store.charge(r.id(), round.prices.of(a.type()).unit(), CampaignCostCalculator.smsParts(a), charged);
        round.spent.computeIfPresent(c.getId(), (k, v) -> v.add(charged));
    }

    static CampaignAction findAction(Campaign c, String key) {
        List<ActionGroup> groups = c.getActionGroups() == null ? List.of() : c.getActionGroups();
        for (int gi = 0; gi < groups.size(); gi++) {
            List<CampaignAction> actions = groups.get(gi).actions() == null ? List.of() : groups.get(gi).actions();
            for (int ai = 0; ai < actions.size(); ai++) {
                CampaignAction a = actions.get(ai);
                if (a != null && actionKey(gi, ai, a).equals(key)) {
                    return a;
                }
            }
        }
        return null;
    }

    private void pace(String senderKey, int tps) throws InterruptedException {
        long gapNanos = 1_000_000_000L / tps;
        Long last = lastSend.get(senderKey);
        if (last != null) {
            long wait = last + gapNanos - System.nanoTime();
            if (wait > 0) {
                sleeper.sleep(Math.max(1, wait / 1_000_000));
            }
        }
        lastSend.put(senderKey, System.nanoTime());
    }

    /** Khung giờ không gửi {@code from}–{@code to} (HH:mm, giờ Lào, có thể qua nửa đêm): đang trong khung → lúc hết khung. */
    static Instant silentUntil(Instant now, String from, String to) {
        LocalTime f = time(from);
        LocalTime t = time(to);
        if (f == null || t == null || f.equals(t)) {
            return null;
        }
        ZonedDateTime z = now.atZone(Times.ZONE);
        LocalTime cur = z.toLocalTime();
        boolean inside = f.isBefore(t) ? !cur.isBefore(f) && cur.isBefore(t) : !cur.isBefore(f) || cur.isBefore(t);
        if (!inside) {
            return null;
        }
        ZonedDateTime end = z.with(t).withSecond(0).withNano(0);
        if (!end.isAfter(z)) {
            end = end.plusDays(1);
        }
        return end.toInstant();
    }

    static Instant silentUntil(Instant now, SilentHours h) {
        return h == null || !h.enabled() ? null : silentUntil(now, h.from(), h.to());
    }

    /** 00:00 giờ Lào của ngày chứa {@code now}. */
    public static Instant startOfDay(Instant now) {
        return now.atZone(Times.ZONE).toLocalDate().atStartOfDay(Times.ZONE).toInstant();
    }

    private static String or(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    private static Instant later(Instant a, Instant b) {
        return a == null ? b : b == null ? a : a.isAfter(b) ? a : b;
    }

    private static LocalTime time(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(s.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String hhmm(Instant i) {
        ZonedDateTime z = i.atZone(Times.ZONE);
        return String.format("%02d:%02d %02d/%02d", z.getHour(), z.getMinute(), z.getDayOfMonth(), z.getMonthValue());
    }

    static String mask(String isdn) {
        return isdn == null || isdn.length() <= 8 ? isdn
                : isdn.substring(0, 5) + "x".repeat(isdn.length() - 8) + isdn.substring(isdn.length() - 3);
    }
}
