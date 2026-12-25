package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.campaign.CampaignDispatcher;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.workspace.Workspace;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Đầu số gửi tin: CRUD + cấu hình riêng (kết nối, phạm vi workspace, chính sách gửi) — chuyển từ LaoAds (commit fc8d3c9).
 * Từ V19 mỗi bản ghi một kênh, cố định sau khi tạo: SMS (gateway SMPP / HTTP / SOAP, loại đầu số ngắn hoặc brandname),
 * USSD (đầu số ngắn, chưa có kết nối), WhatsApp (brand, ADA WhatsApp Business API — V28). Ghi: SUPER_ADMIN (kiểm tra ở
 * controller). Mật khẩu gateway và mật khẩu ADA lưu mã hoá, không bao giờ trả ra ngoài.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SenderNumberService {

    /** Số mã chiến dịch tối đa nêu trong thông báo SENDER_IN_USE. */
    static final int IN_USE_PREVIEW = 5;
    static final Pattern SENDER_CODE = Pattern.compile("^[A-Za-z0-9_]{2,32}$");
    private static final Pattern HH_MM = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");
    private static final Pattern HOST = Pattern.compile("^[A-Za-z0-9.\\-:\\[\\]]{1,255}$");
    /** Mật khẩu SMPP tối đa (chuẩn 3.4 là 8 — xem kiểm tra ở {@code validate}). */
    static final int SMPP_PASSWORD_MAX = 64;
    /** SOAP sendMT: SessionId / Status là số nguyên không âm; bỏ trống = giá trị mặc định (như request mẫu của gateway). */
    private static final Pattern SOAP_SESSION_ID = Pattern.compile("^\\d{1,19}$");
    private static final Pattern SOAP_STATUS = Pattern.compile("^\\d{1,9}$");
    static final String SOAP_SESSION_ID_DEFAULT = "0";
    static final String SOAP_STATUS_DEFAULT = "1";
    /** ADA WhatsApp: WABA ID là dãy số Meta cấp. */
    private static final Pattern WA_ID = Pattern.compile("^\\d{1,32}$");
    /** ADA WhatsApp: số WhatsApp doanh nghiệp (from) dạng mã quốc gia, chỉ chữ số. */
    private static final Pattern WA_FROM = Pattern.compile("^\\d{8,15}$");
    private static final Pattern WA_EMAIL = Pattern.compile(
            "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+$");
    /** Địa chỉ gốc ADA theo "WABA API Collection Guide" v2.4 — dùng khi bỏ trống. */
    static final String WA_API_URL_DEFAULT = "https://bizmsgapi.ada-asia.com/prod";
    static final int WA_API_URL_MAX = 500;
    static final int WA_EMAIL_MAX = 254;
    static final int WA_PASSWORD_MAX = 256;

    // ───── Đầu vào (controller map từ request) ─────

    /**
     * protocol: NONE | SMPP | HTTP | SOAP. password: null/rỗng = giữ; khác rỗng = thay; clearPassword = xoá.
     * serviceId / sessionId / mtStatus: chỉ dùng cho SOAP sendMT (phần tử ServiceId / SessionId / Status).
     */
    public record GatewayInput(String protocol, String host, Integer port, String systemType, String url,
                               String username, String password, boolean clearPassword, Integer tps, String serviceId,
                               String sessionId, String mtStatus) {

        public static final GatewayInput NONE = new GatewayInput("NONE", null, null, null, null, null, null, false, null,
                null, null, null);
    }

    public record PolicyInput(Integer retryMaxAttempts, Integer retryIntervalMinutes, Boolean silentHoursEnabled,
                              String silentFrom, String silentTo, Long dailyLimit) {

        public static final PolicyInput INHERIT = new PolicyInput(null, null, null, null, null, null);
    }

    /**
     * ADA WhatsApp Business API. email / fromNumber / WABA ID / mật khẩu mới đều trống = chưa cấu hình kết nối.
     * password: null/rỗng = giữ; khác rỗng = thay; clearPassword = xoá. apiUrl trống = {@value #WA_API_URL_DEFAULT}.
     */
    public record WhatsAppInput(String apiUrl, String email, String password, boolean clearPassword, String fromNumber,
                                String businessAccountId) {

        public static final WhatsAppInput NONE = new WhatsAppInput(null, null, null, false, null, null);
    }

    /**
     * channel: SMS | USSD | WHATSAPP, chỉ đọc khi tạo (sửa giữ kênh đã lưu). kind: chỉ SMS chọn được; USSD luôn đầu số
     * ngắn, WhatsApp luôn brand (BR-21.2). gateway: chỉ SMS; whatsapp: chỉ WHATSAPP.
     */
    public record SenderInput(String code, SenderKind kind, String description, boolean enabled, String channel,
                              boolean allWorkspaces, List<Long> workspaceIds, GatewayInput gateway,
                              WhatsAppInput whatsapp, PolicyInput policy) {
    }

    public record TestOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant testedAt) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** Kết quả "Gửi tin thử": receiver = số đã chuẩn hoá (856…). */
    public record TestSendOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant sentAt, String receiver) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** Độ dài tối đa nội dung tin thử — như giới hạn tin SMS của wizard chiến dịch. */
    public static final int TEST_SEND_MAX = 459;

    private final SenderNumberRepository repo;
    private final WorkspaceRepository workspaceRepo;
    private final CampaignService campaignService;
    private final SecretCipher cipher;
    private final ConnectionProbe probe;
    private final MtGateway mtGateway;
    private final WhatsAppProbe whatsAppProbe;
    private final CampaignSendStore sends;
    private final WhatsAppGateway whatsApp;

    // ───────────── Đọc ─────────────

    @Transactional(readOnly = true)
    public List<SenderNumber> list() {
        return repo.findAllByOrderByIdAsc();
    }

    @Transactional(readOnly = true)
    public SenderNumber get(long id) {
        return repo.findById(id).orElseThrow(() -> notFound(id));
    }

    /** Đầu số workspace được dùng cho kênh (null = mọi kênh): đang bật + trong phạm vi + đúng kênh. */
    @Transactional(readOnly = true)
    public List<SenderNumber> available(long workspaceId, Channel channel) {
        return repo.findAllByOrderByIdAsc().stream()
                .filter(SenderNumber::isEnabled)
                .filter(s -> s.allowedFor(workspaceId))
                .filter(s -> channel == null || s.getChannel() == channel)
                .toList();
    }

    /**
     * Số tin chiến dịch gửi thành công trong ngày (giờ Lào, từ 00:00) theo đầu số, khoá {@link #sentKey}. Chỉ đếm tin
     * của bộ máy gửi chiến dịch ({@code LADS_CAMPAIGN_SEND}); bắn tin thử không tính.
     */
    @Transactional(readOnly = true)
    public Map<String, Long> sentToday() {
        return sends.sentBySenderSince(CampaignDispatcher.startOfDay(Instant.now()));
    }

    /** Khoá của {@link #sentToday}: cùng mã có thể có ở mỗi kênh một dòng, mã so không phân biệt hoa thường. */
    public static String sentKey(Channel channel, String code) {
        return channel.name() + ":" + (code == null ? "" : code.toLowerCase(Locale.ROOT));
    }

    // ───────────── Ghi ─────────────

    @Transactional
    public SenderNumber create(SenderInput in, String actor) {
        SenderNumber s = new SenderNumber();
        apply(s, in, true);
        s.setCreatedAt(Instant.now());
        s.setCreatedBy(actor);
        SenderNumber saved = repo.save(s);
        log.info("[SENDER] {} thêm đầu số {} {} ({})", actor, saved.getChannel(), saved.getCode(), saved.getKind());
        return saved;
    }

    @Transactional
    public SenderNumber update(long id, SenderInput in, String actor) {
        SenderNumber s = get(id);
        apply(s, in, false);
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        return s;
    }

    @Transactional
    public SenderNumber setEnabled(long id, boolean enabled, String actor) {
        SenderNumber s = get(id);
        s.setEnabled(enabled);
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        return s;
    }

    /**
     * Xoá đầu số. Còn chiến dịch chưa kết thúc / huỷ dùng đầu số → 409 SENDER_IN_USE (nêu mã chiến dịch);
     * khi đó tắt đầu số thay vì xoá. Chiến dịch đã kết thúc vẫn giữ mã đầu số trong JSON hành động.
     */
    @Transactional
    public SenderNumber delete(long id, String actor) {
        SenderNumber s = get(id);
        List<String> used = campaignService.codesUsingSender(s.getCode(), s.getChannel());
        if (!used.isEmpty()) {
            String preview = String.join(", ", used.subList(0, Math.min(IN_USE_PREVIEW, used.size())))
                    + (used.size() > IN_USE_PREVIEW ? " (+" + (used.size() - IN_USE_PREVIEW) + ")" : "");
            throw new UniCampaignException(ErrorCode.SENDER_IN_USE, "Đầu số đang được dùng ở chiến dịch " + preview, preview);
        }
        repo.delete(s);
        log.info("[SENDER] {} xoá đầu số {}", actor, s.getCode());
        return s;
    }

    /**
     * Kiểm tra kết nối theo cấu hình ĐÃ LƯU, lưu kết quả vào đầu số. Không chạy trong transaction vì gọi ra mạng
     * (tối đa vài giây); đọc và ghi là hai lần gọi repository riêng.
     */
    public TestOutcome testConnection(long id, String actor) {
        SenderNumber s = repo.findById(id).orElseThrow(() -> notFound(id));
        ConnectionProbe.Result r = switch (s.getChannel()) {
            case SMS -> probeSms(s);
            case WHATSAPP -> probeWhatsApp(s);
            default -> throw UniCampaignException.validation(List.of(new FieldViolation("channel",
                    "error.validation.ussdNoConnection", "USSD chưa hỗ trợ cấu hình kết nối")));
        };
        Instant now = Instant.now();
        s.setGwTestAt(now);
        s.setGwTestOk(r.ok());
        s.setGwTestCode(r.code());
        s.setGwTestDetail(truncate(r.detail(), 500));
        s.setGwTestLatencyMs(r.latencyMs());
        repo.save(s);
        log.info("[SENDER] {} kiểm tra kết nối đầu số {}: {} {}", actor, s.getCode(), r.code(), r.detail());
        return new TestOutcome(r.code(), r.detail(), r.latencyMs(), now);
    }

    /**
     * Gửi một tin thật tới một số thuê bao qua gateway ĐÃ LƯU của đầu số, để xác nhận đầu-cuối (tin đến máy).
     * Hiện chỉ hỗ trợ SOAP sendMT; nguồn gửi (Sender) là mã đầu số. Không chạy trong transaction (gọi ra mạng),
     * không ghi DB — nhật ký thao tác ghi lại lần gửi.
     */
    public TestSendOutcome testSend(long id, String isdn, String content, String actor) {
        SenderNumber s = repo.findById(id).orElseThrow(() -> notFound(id));
        List<FieldViolation> errors = new ArrayList<>();
        if (s.getGwProtocol() != GatewayProtocol.SOAP) {
            errors.add(new FieldViolation("gateway.protocol", "error.validation.testSendSoapOnly",
                    "Gửi tin thử hiện chỉ hỗ trợ kết nối SOAP sendMT"));
        }
        Optional<String> receiver = IsdnNormalizer.normalize(isdn);
        if (receiver.isEmpty()) {
            String raw = isdn == null ? "" : isdn.trim();
            errors.add(new FieldViolation("isdn", "error.validation.isdn", "Số thuê bao không hợp lệ: " + raw, raw));
        }
        String text = content == null ? "" : content.strip();
        if (text.isEmpty()) {
            errors.add(required("content"));
        } else if (text.length() > TEST_SEND_MAX) {
            errors.add(maxLength("content", TEST_SEND_MAX));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        String password;
        try {
            password = cipher.decrypt(s.getGwPasswordEnc());
        } catch (IllegalStateException e) {
            return new TestSendOutcome(ConnectionTestCode.ERROR, "Không giải mã được mật khẩu đã lưu — nhập lại mật khẩu",
                    null, Instant.now(), receiver.get());
        }
        MtGateway.SendResult r = mtGateway.sendMt(soapTarget(s, password), s.getCode(), receiver.get(), text);
        log.info("[SENDER] {} gửi tin thử qua đầu số {} tới {}: {} {}", actor, s.getCode(),
                IsdnNormalizer.mask(receiver.get()), r.code(), r.detail());
        return new TestSendOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), Instant.now(), receiver.get());
    }

    /**
     * Đường gửi SMS của một chiến dịch: {@code target} có sẵn thì gọi {@link MtGateway#sendMt} được (ngoài transaction),
     * không thì {@code problem} nói vì sao. {@code code} là mã đầu số đã lưu (hoa thường đúng — nguồn gửi lấy từ đây,
     * không từ JSON hành động).
     */
    public record SmsRoute(String code, MtGateway.SoapTarget target, String problem, SenderPolicy policy) {

        public SmsRoute(String code, MtGateway.SoapTarget target, String problem) {
            this(code, target, problem, SenderPolicy.NONE);
        }

        public boolean ok() {
            return problem == null;
        }
    }

    /**
     * Chính sách riêng của đầu số (V7): null = theo cấu hình chung {@code LADS_NOTIFICATION_SETTING}; {@code dailyLimit}
     * null = không giới hạn; {@code tps} null = mặc định của bộ máy gửi.
     */
    public record SenderPolicy(Integer retryMax, Integer retryIntervalMin, Boolean silentEnabled, String silentFrom,
                               String silentTo, Long dailyLimit, Integer tps) {
        public static final SenderPolicy NONE = new SenderPolicy(null, null, null, null, null, null, null);

        static SenderPolicy of(SenderNumber s) {
            return new SenderPolicy(s.getRetryMax(), s.getRetryIntervalMin(), s.getSilentEnabled(), s.getSilentFrom(),
                    s.getSilentTo(), s.getDailyLimit(), s.getGwTps());
        }
    }

    /**
     * Tra đầu số SMS mã {@code code} (không phân biệt hoa thường, như kiểm khi gửi duyệt) đang bật và workspace được
     * dùng, rồi chuẩn bị kết nối SOAP sendMT — hiện là đường gửi duy nhất (SMPP / HTTP mới kiểm kết nối được).
     * Dùng cho bắn tin thử và bộ máy gửi tin chiến dịch; chỉ đọc DB, không gọi ra mạng.
     */
    @Transactional(readOnly = true)
    public SmsRoute smsRoute(long workspaceId, String code) {
        String c = code == null ? "" : code.trim();
        Optional<SenderNumber> found = repo.findAllByOrderByIdAsc().stream()
                .filter(s -> s.supports(Channel.SMS) && s.getCode().equalsIgnoreCase(c))
                .filter(s -> s.isEnabled() && s.allowedFor(workspaceId))
                .findFirst();
        if (found.isEmpty()) {
            return new SmsRoute(c, null, "Đầu số " + c + " không có, đang tắt hoặc không dùng được cho workspace này");
        }
        SenderNumber s = found.get();
        if (s.getGwProtocol() != GatewayProtocol.SOAP || s.getGwUrl() == null || s.getGwUrl().isBlank()) {
            return new SmsRoute(s.getCode(), null, "Đầu số " + s.getCode()
                    + " chưa kết nối gateway SOAP sendMT — gửi thử hiện chỉ hỗ trợ kết nối SOAP");
        }
        try {
            return new SmsRoute(s.getCode(), soapTarget(s, cipher.decrypt(s.getGwPasswordEnc())), null, SenderPolicy.of(s));
        } catch (IllegalStateException e) {
            return new SmsRoute(s.getCode(), null, "Không giải mã được mật khẩu gateway của đầu số " + s.getCode()
                    + " — SUPER_ADMIN cần nhập lại mật khẩu");
        }
    }

    private static MtGateway.SoapTarget soapTarget(SenderNumber s, String password) {
        return new MtGateway.SoapTarget(s.getGwUrl(), s.getGwUsername(), password, s.getGwServiceId(),
                Objects.requireNonNullElse(s.getGwSessionId(), SOAP_SESSION_ID_DEFAULT),
                Objects.requireNonNullElse(s.getGwMtStatus(), SOAP_STATUS_DEFAULT));
    }

    // ───────────── WhatsApp (ADA) — V31 ─────────────

    /** Số trang template tối đa đọc một lần (ADA trả 10 template / trang). */
    static final int WA_TEMPLATE_PAGES_MAX = 30;
    /** Độ dài tối đa một tham số tin WhatsApp (thân / nút / header). */
    static final int WA_PARAM_MAX = 1024;

    /**
     * Đường gửi WhatsApp của chiến dịch: {@code target} có sẵn thì gọi {@link WhatsAppGateway} được (ngoài transaction),
     * không thì {@code problem} nói vì sao. {@code code} là mã brand đã lưu.
     */
    public record WaRoute(String code, WhatsAppGateway.Target target, String problem, SenderPolicy policy) {

        public boolean ok() {
            return problem == null;
        }
    }

    /** Kết quả "Gửi thử WhatsApp" của brand: {@code messageId} = mã tin ADA trả (khớp webhook trạng thái giao tin). */
    public record WaTestSendOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant sentAt, String receiver,
                                    String messageId) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** Độ dài tối đa của tin văn bản WhatsApp (giới hạn của WhatsApp: 4096 ký tự). */
    static final int WA_TEXT_MAX = 4096;

    /**
     * Tin thử WhatsApp. {@code type} = TEMPLATE (mặc định khi trống: template + ngôn ngữ + tham số như hành động WhatsApp
     * của chiến dịch) hoặc TEXT ({@code text} = tin văn bản thường, chỉ tới được người đã nhắn tới số doanh nghiệp trong
     * 24 giờ qua).
     */
    public record WaTestSendInput(String isdn, String type, String templateName, String templateLang, List<String> params,
                                  String headerType, String header, List<String> buttonParams, String text) {

        /** Tin template (như trước khi có tin văn bản). */
        public static WaTestSendInput template(String isdn, String templateName, String templateLang, List<String> params,
                                               String headerType, String header, List<String> buttonParams) {
            return new WaTestSendInput(isdn, "TEMPLATE", templateName, templateLang, params, headerType, header, buttonParams, null);
        }

        /** Tin văn bản thường. */
        public static WaTestSendInput text(String isdn, String text) {
            return new WaTestSendInput(isdn, "TEXT", null, null, null, null, null, null, text);
        }
    }

    /**
     * Tra brand WhatsApp mã {@code code} (không phân biệt hoa thường) đang bật và workspace được dùng, rồi chuẩn bị kết
     * nối ADA. Chỉ đọc DB, không gọi ra mạng.
     */
    @Transactional(readOnly = true)
    public WaRoute waRoute(long workspaceId, String code) {
        String c = code == null ? "" : code.trim();
        Optional<SenderNumber> found = repo.findAllByOrderByIdAsc().stream()
                .filter(s -> s.getChannel() == Channel.WHATSAPP && s.getCode().equalsIgnoreCase(c))
                .filter(s -> s.isEnabled() && s.allowedFor(workspaceId))
                .findFirst();
        if (found.isEmpty()) {
            return new WaRoute(c, null, "Brand WhatsApp " + c + " không có, đang tắt hoặc không dùng được cho workspace này",
                    SenderPolicy.NONE);
        }
        return waRoute(found.get());
    }

    private WaRoute waRoute(SenderNumber s) {
        if (s.getWaEmail() == null || s.getWaPasswordEnc() == null || s.getWaFromNumber() == null) {
            return new WaRoute(s.getCode(), null, "Brand WhatsApp " + s.getCode() + " chưa cấu hình kết nối ADA",
                    SenderPolicy.NONE);
        }
        try {
            return new WaRoute(s.getCode(), waTarget(s, cipher.decrypt(s.getWaPasswordEnc())), null, SenderPolicy.of(s));
        } catch (IllegalStateException e) {
            return new WaRoute(s.getCode(), null, "Không giải mã được mật khẩu ADA của brand " + s.getCode()
                    + " — SUPER_ADMIN cần nhập lại mật khẩu", SenderPolicy.NONE);
        }
    }

    private static WhatsAppGateway.Target waTarget(SenderNumber s, String password) {
        return new WhatsAppGateway.Target(Objects.requireNonNullElse(s.getWaApiUrl(), WA_API_URL_DEFAULT), s.getWaEmail(),
                password, s.getWaFromNumber());
    }

    /** Danh sách template của brand (mọi trạng thái) — màn cấu hình gửi tin. Gọi ra mạng, không trong transaction. */
    public WhatsAppGateway.TemplatePage whatsappTemplates(long id) {
        SenderNumber s = repo.findById(id).orElseThrow(() -> notFound(id));
        if (s.getChannel() != Channel.WHATSAPP) {
            throw UniCampaignException.validation(List.of(new FieldViolation("channel",
                    "error.validation.whatsappOnly", "Chỉ brand WhatsApp mới có template")));
        }
        WaRoute route = waRoute(s);
        if (!route.ok()) {
            throw UniCampaignException.validation(List.of(new FieldViolation("whatsapp.email",
                    "error.validation.whatsappNotConfigured", route.problem())));
        }
        return allTemplates(route.target(), false);
    }

    /**
     * Template đã được Meta duyệt (APPROVED) của brand {@code code} mà workspace dùng được — wizard chiến dịch. Brand
     * không dùng được → 400 với lý do.
     */
    public WhatsAppGateway.TemplatePage whatsappTemplatesFor(long workspaceId, String code) {
        WaRoute route = waRoute(workspaceId, code);
        if (!route.ok()) {
            throw UniCampaignException.validation(List.of(new FieldViolation("senderId",
                    "error.validation.whatsappSender", route.problem(), route.code())));
        }
        return allTemplates(route.target(), true);
    }

    private WhatsAppGateway.TemplatePage allTemplates(WhatsAppGateway.Target target, boolean approvedOnly) {
        List<WhatsAppGateway.Template> all = new ArrayList<>();
        WhatsAppGateway.TemplatePage first = null;
        int pageTotal = 1;
        for (int page = 1; page <= Math.min(pageTotal, WA_TEMPLATE_PAGES_MAX); page++) {
            WhatsAppGateway.TemplatePage p = whatsApp.templates(target, page);
            if (!p.ok()) {
                if (first == null) {
                    return p;
                }
                break;   // trang sau lỗi: trả những trang đã đọc được
            }
            if (first == null) {
                first = p;
            }
            pageTotal = Math.max(1, p.pageTotal());
            all.addAll(p.templates());
            if (p.templates().isEmpty()) {
                break;
            }
        }
        List<WhatsAppGateway.Template> out = approvedOnly
                ? all.stream().filter(t -> "APPROVED".equalsIgnoreCase(t.status())).toList() : all;
        return new WhatsAppGateway.TemplatePage(ConnectionTestCode.OK, out.size() + " template", out, 1, pageTotal);
    }

    /**
     * Gửi một tin template WhatsApp thật tới một số qua kết nối ADA ĐÃ LƯU của brand, để xác nhận đầu-cuối. Không chạy
     * trong transaction (gọi ra mạng), không ghi DB — nhật ký thao tác và nhật ký gọi hệ thống ngoài ghi lại lần gửi.
     */
    public WaTestSendOutcome testSendWhatsApp(long id, WaTestSendInput in, String actor) {
        SenderNumber s = repo.findById(id).orElseThrow(() -> notFound(id));
        List<FieldViolation> errors = new ArrayList<>();
        if (s.getChannel() != Channel.WHATSAPP) {
            errors.add(new FieldViolation("channel", "error.validation.whatsappOnly", "Chỉ brand WhatsApp mới gửi thử WhatsApp"));
        }
        Optional<String> receiver = IsdnNormalizer.normalize(in.isdn());
        if (receiver.isEmpty()) {
            String raw = in.isdn() == null ? "" : in.isdn().trim();
            errors.add(new FieldViolation("isdn", "error.validation.isdn", "Số thuê bao không hợp lệ: " + raw, raw));
        }
        String type = Texts.trimToNull(in.type()) == null ? "TEMPLATE" : in.type().strip().toUpperCase(Locale.ROOT);
        String template = null;
        String lang = null;
        List<String> params = List.of();
        List<String> buttons = List.of();
        String header = null;
        String text = null;
        switch (type) {
            case "TEMPLATE" -> {
                template = Texts.trimToNull(in.templateName());
                lang = Texts.trimToNull(in.templateLang());
                if (template == null) {
                    errors.add(required("templateName"));
                }
                if (lang == null) {
                    errors.add(required("templateLang"));
                }
                params = waParams(in.params(), "params", errors);
                buttons = waParams(in.buttonParams(), "buttonParams", errors);
                header = Texts.trimToNull(in.header());
                if (header != null && header.length() > WA_PARAM_MAX) {
                    errors.add(maxLength("header", WA_PARAM_MAX));
                }
            }
            case "TEXT" -> {
                text = in.text() == null || in.text().isBlank() ? null : in.text().strip();
                if (text == null) {
                    errors.add(required("text"));
                } else if (text.length() > WA_TEXT_MAX) {
                    errors.add(maxLength("text", WA_TEXT_MAX));
                }
            }
            default -> errors.add(new FieldViolation("type", "error.validation.invalidValue", "Giá trị không hợp lệ"));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        WaRoute route = waRoute(s);
        if (!route.ok()) {
            return new WaTestSendOutcome(ConnectionTestCode.ERROR, route.problem(), null, Instant.now(), receiver.get(), null);
        }
        WhatsAppGateway.SendResult r = text != null
                ? whatsApp.sendText(route.target(), new WhatsAppGateway.TextMessage(receiver.get(), text))
                : whatsApp.sendTemplate(route.target(), new WhatsAppGateway.TemplateMessage(
                        receiver.get(), template, lang, params, Texts.trimToNull(in.headerType()), header, buttons));
        log.info("[SENDER] {} gửi thử WhatsApp qua brand {} tới {} ({}): {} {}", actor, s.getCode(),
                IsdnNormalizer.mask(receiver.get()), text != null ? "tin văn bản" : "template " + template, r.code(), r.detail());
        return new WaTestSendOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), Instant.now(), receiver.get(),
                r.messageId());
    }

    private static List<String> waParams(List<String> raw, String field, List<FieldViolation> errors) {
        if (raw == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String v = raw.get(i) == null ? "" : raw.get(i).strip();
            if (v.length() > WA_PARAM_MAX) {
                errors.add(maxLength(field + "[" + i + "]", WA_PARAM_MAX));
            }
            out.add(v);
        }
        return out;
    }

    /** Khoá webhook: 32 ký tự hex ngẫu nhiên (128 bit). */
    static String newWebhookToken() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return java.util.HexFormat.of().formatHex(b);
    }

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private ConnectionProbe.Result probeSms(SenderNumber s) {
        if (s.getGwProtocol() == null) {
            throw UniCampaignException.validation(List.of(new FieldViolation("gateway.protocol",
                    "error.validation.gatewayNotConfigured", "Đầu số chưa cấu hình kết nối gateway")));
        }
        try {
            String password = cipher.decrypt(s.getGwPasswordEnc());
            return probe.probe(new ConnectionProbe.Target(s.getGwProtocol(), s.getGwHost(), s.getGwPort(),
                    s.getGwSystemType(), s.getGwUrl(), s.getGwUsername(), password));
        } catch (IllegalStateException e) {
            return new ConnectionProbe.Result(ConnectionTestCode.ERROR,
                    "Không giải mã được mật khẩu đã lưu — nhập lại mật khẩu", null);
        }
    }

    private ConnectionProbe.Result probeWhatsApp(SenderNumber s) {
        if (s.getWaEmail() == null || s.getWaPasswordEnc() == null) {
            throw UniCampaignException.validation(List.of(new FieldViolation("whatsapp.email",
                    "error.validation.whatsappNotConfigured", "Brand WhatsApp chưa cấu hình kết nối ADA")));
        }
        try {
            String password = cipher.decrypt(s.getWaPasswordEnc());
            return whatsAppProbe.probe(new WhatsAppProbe.Target(
                    Objects.requireNonNullElse(s.getWaApiUrl(), WA_API_URL_DEFAULT), s.getWaEmail(), password));
        } catch (IllegalStateException e) {
            return new ConnectionProbe.Result(ConnectionTestCode.ERROR,
                    "Không giải mã được mật khẩu ADA đã lưu — nhập lại mật khẩu", null);
        }
    }

    // ───────────── Kiểm tra + áp dụng đầu vào ─────────────

    private void apply(SenderNumber s, SenderInput in, boolean creating) {
        List<FieldViolation> errors = new ArrayList<>();

        // Kênh cố định sau khi tạo (đổi kênh sẽ làm sai các chiến dịch đang tham chiếu mã theo kênh)
        Channel channel = creating ? parseChannel(in.channel(), errors) : s.getChannel();
        // Giữ nguyên hoa thường: mã là brandname / source_addr và SMSC Unitel phân biệt hoa thường ("Unitel" ≠ "UNITEL").
        // Trùng mã so trong cùng kênh, không phân biệt hoa thường để không có hai đầu số chỉ khác nhau ở chữ hoa.
        String code = in.code() == null ? "" : in.code().trim();
        if (!SENDER_CODE.matcher(code).matches()) {
            errors.add(invalid("code"));
        } else if (channel != null && (creating ? repo.existsByChannelAndCodeIgnoreCase(channel, code)
                : repo.existsByChannelAndCodeIgnoreCaseAndIdNot(channel, code, s.getId()))) {
            throw new UniCampaignException(ErrorCode.SENDER_CODE_DUPLICATE, "Đầu số '" + code + "' đã tồn tại", code);
        }
        // BR-21.2: USSD chỉ dùng đầu số ngắn, WhatsApp chỉ dùng brand; chỉ SMS chọn loại
        SenderKind kind = channel == Channel.USSD ? SenderKind.SHORTCODE
                : channel == Channel.WHATSAPP ? SenderKind.BRANDNAME : in.kind();
        if (kind == null) {
            errors.add(invalid("kind"));
        }
        String description = Texts.trimToNull(in.description());
        if (description != null && description.length() > 255) {
            errors.add(maxLength("description", 255));
        }

        Set<Long> workspaceIds = new LinkedHashSet<>(in.workspaceIds() == null ? List.of() : in.workspaceIds());
        workspaceIds.remove(null);
        if (!in.allWorkspaces()) {
            if (workspaceIds.isEmpty()) {
                errors.add(new FieldViolation("workspaceIds", "error.validation.workspacesRequired",
                        "Chọn ít nhất một workspace"));
            } else {
                Set<Long> found = workspaceRepo.findAllById(workspaceIds).stream().map(Workspace::getId)
                        .collect(Collectors.toSet());
                if (!found.containsAll(workspaceIds)) {
                    errors.add(invalid("workspaceIds"));
                }
            }
        }

        // Kết nối gateway chỉ dành cho SMS; USSD / WhatsApp luôn coi như không cấu hình
        GatewayInput gw = in.gateway() == null || channel != Channel.SMS ? GatewayInput.NONE : in.gateway();
        GatewayProtocol protocol = parseProtocol(gw.protocol(), errors);
        String host = Texts.trimToNull(gw.host());
        String url = Texts.trimToNull(gw.url());
        String username = Texts.trimToNull(gw.username());
        String systemType = Texts.trimToNull(gw.systemType());
        String serviceId = Texts.trimToNull(gw.serviceId());
        String sessionId = Texts.trimToNull(gw.sessionId());
        String mtStatus = Texts.trimToNull(gw.mtStatus());
        String newPassword = gw.password() == null || gw.password().isEmpty() ? null : gw.password();
        if (protocol == GatewayProtocol.SMPP) {
            if (host == null) {
                errors.add(required("gateway.host"));
            } else if (!HOST.matcher(host).matches()) {
                errors.add(invalid("gateway.host"));
            }
            if (gw.port() == null) {
                errors.add(required("gateway.port"));
            } else if (gw.port() < 1 || gw.port() > 65535) {
                errors.add(range("gateway.port", 1, 65535));
            }
            if (username == null) {
                errors.add(required("gateway.username"));
            } else if (username.length() > 15) {
                errors.add(maxLength("gateway.username", 15));
            }
            if (systemType != null && systemType.length() > 12) {
                errors.add(maxLength("gateway.systemType", 12));
            }
            // Chuẩn SMPP 3.4 chỉ cho 8 ký tự (C-Octet 9 byte), nhưng SMSC Unitel cấp mật khẩu dài hơn → không ép
            // theo chuẩn. Engine gửi tin (đợt 3) không được dùng thư viện chặn 8 ký tự (jSMPP).
            if (newPassword != null && newPassword.length() > SMPP_PASSWORD_MAX) {
                errors.add(maxLength("gateway.password", SMPP_PASSWORD_MAX));
            }
            // SMPP chỉ nhận C-Octet String ASCII
            if (!asciiOrNull(username)) {
                errors.add(invalid("gateway.username"));
            }
            if (!asciiOrNull(systemType)) {
                errors.add(invalid("gateway.systemType"));
            }
            if (!asciiOrNull(newPassword)) {
                errors.add(invalid("gateway.password"));
            }
        } else if (protocol == GatewayProtocol.HTTP) {
            if (url == null) {
                errors.add(required("gateway.url"));
            } else if (url.length() > 1000 || !validHttpUrl(url)) {
                errors.add(new FieldViolation("gateway.url", "error.validation.urlInvalid",
                        "URL phải bắt đầu bằng http:// hoặc https://"));
            }
            if (username != null && username.length() > 128) {
                errors.add(maxLength("gateway.username", 128));
            }
            if (newPassword != null && newPassword.length() > 256) {
                errors.add(maxLength("gateway.password", 256));
            }
        } else if (protocol == GatewayProtocol.SOAP) {
            if (url == null) {
                errors.add(required("gateway.url"));
            } else if (url.length() > 1000 || !validHttpUrl(url)) {
                errors.add(new FieldViolation("gateway.url", "error.validation.urlInvalid",
                        "URL phải bắt đầu bằng http:// hoặc https://"));
            }
            if (username == null) {
                errors.add(required("gateway.username"));
            } else if (username.length() > 128) {
                errors.add(maxLength("gateway.username", 128));
            }
            if (newPassword != null && newPassword.length() > 256) {
                errors.add(maxLength("gateway.password", 256));
            }
            if (serviceId == null) {
                errors.add(required("gateway.serviceId"));
            } else if (serviceId.length() > 64) {
                errors.add(maxLength("gateway.serviceId", 64));
            }
            // Đi vào phần tử XML của request: ký tự điều khiển không hợp lệ trong XML 1.0
            if (!asciiOrNull(username)) {
                errors.add(invalid("gateway.username"));
            }
            if (!asciiOrNull(serviceId)) {
                errors.add(invalid("gateway.serviceId"));
            }
            if (sessionId != null && !SOAP_SESSION_ID.matcher(sessionId).matches()) {
                errors.add(new FieldViolation("gateway.sessionId", "error.validation.digitsOnly",
                        "Chỉ nhập chữ số (tối đa 19)"));
            }
            if (mtStatus != null && !SOAP_STATUS.matcher(mtStatus).matches()) {
                errors.add(new FieldViolation("gateway.mtStatus", "error.validation.digitsOnly",
                        "Chỉ nhập chữ số (tối đa 9)"));
            }
            if (newPassword != null && newPassword.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
                errors.add(invalid("gateway.password"));
            }
        }
        if (protocol != null && gw.tps() != null && (gw.tps() < 1 || gw.tps() > 10_000)) {
            errors.add(range("gateway.tps", 1, 10_000));
        }

        WhatsAppInput wa = in.whatsapp() == null || channel != Channel.WHATSAPP ? WhatsAppInput.NONE : in.whatsapp();
        String waUrl = Texts.trimToNull(wa.apiUrl());
        String waEmail = Texts.trimToNull(wa.email());
        String waFrom = Texts.trimToNull(wa.fromNumber());
        String waAccount = Texts.trimToNull(wa.businessAccountId());
        // mật khẩu giữ nguyên ký tự (không trim) — chỉ bỏ qua khi rỗng / toàn khoảng trắng
        String waPassword = wa.password() == null || wa.password().isBlank() ? null : wa.password();
        boolean waHasPassword = waPassword != null || (!wa.clearPassword() && s.getWaPasswordEnc() != null);
        boolean waConfigured = waEmail != null || waFrom != null || waAccount != null || waPassword != null;
        if (channel == Channel.WHATSAPP && waConfigured) {
            if (waEmail == null) {
                errors.add(required("whatsapp.email"));
            } else if (waEmail.length() > WA_EMAIL_MAX || !WA_EMAIL.matcher(waEmail).matches()) {
                errors.add(new FieldViolation("whatsapp.email", "error.validation.email", "Địa chỉ email không hợp lệ"));
            }
            if (!waHasPassword) {
                errors.add(required("whatsapp.password"));
            }
            if (waFrom == null) {
                errors.add(required("whatsapp.fromNumber"));
            } else if (!WA_FROM.matcher(waFrom).matches()) {
                errors.add(new FieldViolation("whatsapp.fromNumber", "error.validation.whatsappFromNumber",
                        "Số WhatsApp gửi đi gồm 8–15 chữ số, có mã quốc gia (vd 856…)"));
            }
            if (waAccount != null && !WA_ID.matcher(waAccount).matches()) {
                errors.add(new FieldViolation("whatsapp.businessAccountId", "error.validation.digitsOnly",
                        "Chỉ nhập chữ số (tối đa 32)"));
            }
        }
        if (waUrl != null && (waUrl.length() > WA_API_URL_MAX || !validHttpUrl(waUrl))) {
            errors.add(new FieldViolation("whatsapp.apiUrl", "error.validation.urlInvalid",
                    "URL phải bắt đầu bằng http:// hoặc https://"));
        }
        if (waPassword != null && (waPassword.length() > WA_PASSWORD_MAX
                || waPassword.chars().anyMatch(c -> c < 0x20 || c == 0x7F))) {
            errors.add(waPassword.length() > WA_PASSWORD_MAX ? maxLength("whatsapp.password", WA_PASSWORD_MAX)
                    : invalid("whatsapp.password"));
        }

        PolicyInput p = in.policy() == null ? PolicyInput.INHERIT : in.policy();
        if (p.retryMaxAttempts() != null && (p.retryMaxAttempts() < 0 || p.retryMaxAttempts() > 10)) {
            errors.add(range("policy.retryMaxAttempts", 0, 10));
        }
        if (p.retryIntervalMinutes() != null && (p.retryIntervalMinutes() < 1 || p.retryIntervalMinutes() > 1440)) {
            errors.add(range("policy.retryIntervalMinutes", 1, 1440));
        }
        if (Boolean.TRUE.equals(p.silentHoursEnabled())) {
            if (p.silentFrom() == null || !HH_MM.matcher(p.silentFrom()).matches()) {
                errors.add(timeFormat("policy.silentFrom"));
            }
            if (p.silentTo() == null || !HH_MM.matcher(p.silentTo()).matches()) {
                errors.add(timeFormat("policy.silentTo"));
            }
        }
        if (p.dailyLimit() != null && (p.dailyLimit() < 1 || p.dailyLimit() > 100_000_000L)) {
            errors.add(range("policy.dailyLimit", 1, 100_000_000));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        s.setCode(code);
        s.setChannel(channel);
        s.setKind(kind);
        s.setDescription(description);
        s.setEnabled(in.enabled());
        s.setAllWorkspaces(in.allWorkspaces());
        if (s.getWorkspaceIds() == null) {
            s.setWorkspaceIds(new HashSet<>());
        }
        s.getWorkspaceIds().clear();
        if (!in.allWorkspaces()) {
            s.getWorkspaceIds().addAll(workspaceIds);
        }
        if (channel == Channel.WHATSAPP) {
            if (s.getWaWebhookToken() == null) {
                s.setWaWebhookToken(newWebhookToken());
            }
            applyWhatsApp(s, waConfigured, waUrl, waEmail, waFrom, waAccount, waConfigured ? waPassword : null,
                    !waConfigured || wa.clearPassword());
        } else {
            applyGateway(s, protocol, host, url, username, systemType, serviceId, newPassword, gw);
        }
        boolean soap = protocol == GatewayProtocol.SOAP;
        // không thuộc "endpoint": đổi SessionId / Status không làm mất kết quả kiểm tra kết nối
        s.setGwSessionId(soap ? Objects.requireNonNullElse(sessionId, SOAP_SESSION_ID_DEFAULT) : null);
        s.setGwMtStatus(soap ? Objects.requireNonNullElse(mtStatus, SOAP_STATUS_DEFAULT) : null);
        s.setRetryMax(p.retryMaxAttempts());
        s.setRetryIntervalMin(p.retryIntervalMinutes());
        s.setSilentEnabled(p.silentHoursEnabled());
        s.setSilentFrom(Boolean.TRUE.equals(p.silentHoursEnabled()) ? p.silentFrom() : null);
        s.setSilentTo(Boolean.TRUE.equals(p.silentHoursEnabled()) ? p.silentTo() : null);
        s.setDailyLimit(p.dailyLimit());
    }

    private void applyGateway(SenderNumber s, GatewayProtocol protocol, String host, String url, String username,
                              String systemType, String serviceId, String newPassword, GatewayInput gw) {
        boolean smpp = protocol == GatewayProtocol.SMPP;
        boolean withUrl = protocol == GatewayProtocol.HTTP || protocol == GatewayProtocol.SOAP;
        boolean soap = protocol == GatewayProtocol.SOAP;
        boolean endpointChanged = protocol != s.getGwProtocol()
                || !Objects.equals(smpp ? host : null, s.getGwHost())
                || !Objects.equals(smpp ? gw.port() : null, s.getGwPort())
                || !Objects.equals(withUrl ? url : null, s.getGwUrl())
                || !Objects.equals(soap ? serviceId : null, s.getGwServiceId())
                || !Objects.equals(protocol == null ? null : username, s.getGwUsername())
                || newPassword != null || gw.clearPassword();
        if (protocol == null) {
            s.setGwProtocol(null);
            s.setGwHost(null);
            s.setGwPort(null);
            s.setGwSystemType(null);
            s.setGwUrl(null);
            s.setGwServiceId(null);
            s.setGwUsername(null);
            s.setGwPasswordEnc(null);
            s.setGwTps(null);
        } else {
            s.setGwProtocol(protocol);
            s.setGwHost(smpp ? host : null);
            s.setGwPort(smpp ? gw.port() : null);
            s.setGwSystemType(smpp ? systemType : null);
            s.setGwUrl(withUrl ? url : null);
            s.setGwServiceId(soap ? serviceId : null);
            s.setGwUsername(username);
            if (gw.clearPassword()) {
                s.setGwPasswordEnc(null);
            } else if (newPassword != null) {
                s.setGwPasswordEnc(cipher.encrypt(newPassword));
            }
            s.setGwTps(gw.tps());
        }
        if (endpointChanged) {
            // kết quả kiểm tra cũ không còn đúng với cấu hình mới
            s.setGwTestAt(null);
            s.setGwTestOk(null);
            s.setGwTestCode(null);
            s.setGwTestDetail(null);
            s.setGwTestLatencyMs(null);
        }
    }

    /**
     * ADA WhatsApp: đổi địa chỉ / email / mật khẩu thì xoá kết quả kiểm tra cũ (kiểm tra = đăng nhập). Số gửi đi và
     * WABA ID không dùng khi kiểm tra nên đổi không xoá kết quả. clear = xoá mật khẩu (cũng dùng khi bỏ trống toàn bộ).
     */
    private void applyWhatsApp(SenderNumber s, boolean configured, String url, String email, String from, String account,
                               String newPassword, boolean clear) {
        String u = configured ? Objects.requireNonNullElse(url, WA_API_URL_DEFAULT) : null;
        String e = configured ? email : null;
        boolean endpointChanged = !Objects.equals(u, s.getWaApiUrl()) || !Objects.equals(e, s.getWaEmail())
                || newPassword != null || (clear && s.getWaPasswordEnc() != null);
        s.setWaApiUrl(u);
        s.setWaEmail(e);
        s.setWaFromNumber(configured ? from : null);
        s.setWaBusinessAccountId(configured ? account : null);
        if (newPassword != null) {
            s.setWaPasswordEnc(cipher.encrypt(newPassword));
        } else if (clear) {
            s.setWaPasswordEnc(null);
        }
        // brand WhatsApp không có kết nối gateway SMS
        s.setGwProtocol(null);
        s.setGwHost(null);
        s.setGwPort(null);
        s.setGwSystemType(null);
        s.setGwUrl(null);
        s.setGwServiceId(null);
        s.setGwUsername(null);
        s.setGwPasswordEnc(null);
        s.setGwTps(null);
        if (endpointChanged) {
            s.setGwTestAt(null);
            s.setGwTestOk(null);
            s.setGwTestCode(null);
            s.setGwTestDetail(null);
            s.setGwTestLatencyMs(null);
        }
    }

    private static Channel parseChannel(String raw, List<FieldViolation> errors) {
        try {
            Channel c = Channel.valueOf(raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT));
            if (SenderNumber.SUPPORTED_CHANNELS.contains(c)) {
                return c;
            }
        } catch (IllegalArgumentException ignored) {
            // rơi xuống lỗi bên dưới
        }
        errors.add(new FieldViolation("channel", "error.validation.channelRequired", "Chọn kênh SMS, USSD hoặc WhatsApp"));
        return null;
    }

    private static GatewayProtocol parseProtocol(String raw, List<FieldViolation> errors) {
        String v = raw == null ? "NONE" : raw.trim().toUpperCase(Locale.ROOT);
        if (v.isEmpty() || "NONE".equals(v)) {
            return null;
        }
        try {
            return GatewayProtocol.valueOf(v);
        } catch (IllegalArgumentException e) {
            errors.add(invalid("gateway.protocol"));
            return null;
        }
    }

    public static boolean validHttpUrl(String url) {
        try {
            URI u = URI.create(url);
            return ("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()))
                    && u.getHost() != null && !u.getHost().isBlank();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean asciiOrNull(String s) {
        return s == null || s.chars().allMatch(c -> c >= 0x20 && c < 0x7F);
    }

    private static FieldViolation invalid(String field) {
        return new FieldViolation(field, "error.validation.invalidValue", "Giá trị không hợp lệ");
    }

    private static FieldViolation required(String field) {
        return new FieldViolation(field, "error.validation.required", "Không được để trống");
    }

    private static FieldViolation maxLength(String field, int max) {
        return new FieldViolation(field, "error.validation.maxLength", "Tối đa " + max + " ký tự", max);
    }

    private static FieldViolation range(String field, long min, long max) {
        return new FieldViolation(field, "error.validation.range", "Giá trị phải từ " + min + " đến " + max, min, max);
    }

    private static FieldViolation timeFormat(String field) {
        return new FieldViolation(field, "error.validation.timeFormat", "Giờ phải có dạng HH:mm");
    }

    private static UniCampaignException notFound(long id) {
        return UniCampaignException.notFound("error.notFound.senderNumber", "Không tìm thấy đầu số id=" + id, id);
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
