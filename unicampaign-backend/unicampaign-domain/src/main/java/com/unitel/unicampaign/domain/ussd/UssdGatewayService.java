package com.unitel.unicampaign.domain.ussd;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kết nối USSD Push API (tài liệu "Đặc tả API USSD Push" v1.2) — một cấu hình cho cả hệ thống (Super Admin, kiểm tra quyền
 * ở controller); mật khẩu Basic Auth lưu mã hoá, không trả ra ngoài. Đợt 1: đọc kịch bản (API 01 / 02), dò quyền
 * (01 + 06), báo cáo theo chiến dịch (10); bộ máy gửi tin dùng {@link #engineTarget()} + {@link UssdGateway#push}.
 * <p>
 * Lỗi USSD đổi sang envelope: chưa cấu hình / đang tắt → 400 USSD_NOT_CONFIGURED; không có kịch bản → 404; USSD từ
 * chối request (4xx) → 400 USSD_REJECTED kèm mã + message của USSD; sai tài khoản / IP chưa đăng ký / mất kết nối / USSD
 * lỗi → 503 USSD_UNAVAILABLE. Các hàm gọi ra mạng không chạy trong transaction.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UssdGatewayService {

    static final int DEFAULT_TIMEOUT_SECONDS = 15;
    static final int MAX_TIMEOUT_SECONDS = 120;
    static final int SECRET_MAX = 256;
    /** USSD nhận size 1..100. */
    static final int MAX_PAGE_SIZE = 100;
    public static final String PERM_SCRIPT_VIEW = "SCRIPT_VIEW";
    public static final String PERM_WEBSERVICE_VIEW = "WEBSERVICE_VIEW";

    /** password: null / rỗng = giữ mật khẩu đã lưu (lần lưu đầu bắt buộc). timeoutSeconds null = 15. */
    public record GatewayInput(String baseUrl, String username, String password, Integer timeoutSeconds,
                               boolean enabled) {
    }

    /** permissions: quyền dò được (SCRIPT_VIEW, WEBSERVICE_VIEW). */
    public record TestOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant testedAt,
                              List<String> permissions) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** Cấu hình cho bộ máy gửi tin: target null = không gửi được, {@code problem} nói lý do. */
    public record EngineTarget(UssdGateway.Target target, String problem) {

        public boolean ok() {
            return target != null;
        }
    }

    private final UssdGatewaySettingRepository repo;
    private final SecretCipher cipher;
    private final UssdGateway gateway;

    // ───────────── Cấu hình ─────────────

    @Transactional(readOnly = true)
    public Optional<UssdGatewaySetting> find() {
        return repo.findById(UssdGatewaySetting.SINGLETON_ID);
    }

    /** Đổi địa chỉ / tài khoản / mật khẩu → xoá kết quả kiểm tra và quyền dò được cũ. */
    @Transactional
    public UssdGatewaySetting save(GatewayInput in, String actor) {
        UssdGatewaySetting s = repo.findById(UssdGatewaySetting.SINGLETON_ID).orElse(null);
        boolean creating = s == null;
        List<FieldViolation> errors = new ArrayList<>();

        String baseUrl = normalizeBaseUrl(errors, in.baseUrl());
        String username = Texts.trimToNull(in.username());
        if (username == null) {
            errors.add(required("username"));
        } else if (username.length() > 128) {
            errors.add(maxLength("username", 128));
        } else if (username.indexOf(':') >= 0 || !username.chars().allMatch(ch -> ch > 0x20 && ch < 0x7F)) {
            // Basic Auth: tên đăng nhập không được có dấu ":" (RFC 7617); chỉ ký tự ASCII in được
            errors.add(invalid("username"));
        }
        String newPassword = in.password() == null || in.password().isEmpty() ? null : in.password();
        if (newPassword == null && creating) {
            errors.add(required("password"));
        } else if (newPassword != null && newPassword.length() > SECRET_MAX) {
            errors.add(maxLength("password", SECRET_MAX));
        }
        int timeout = Objects.requireNonNullElse(in.timeoutSeconds(), DEFAULT_TIMEOUT_SECONDS);
        if (timeout < 1 || timeout > MAX_TIMEOUT_SECONDS) {
            errors.add(new FieldViolation("timeoutSeconds", "error.validation.range",
                    "Giá trị phải từ 1 đến " + MAX_TIMEOUT_SECONDS, 1, MAX_TIMEOUT_SECONDS));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        if (creating) {
            s = new UssdGatewaySetting();
            s.setId(UssdGatewaySetting.SINGLETON_ID);
        }
        boolean endpointChanged = creating || newPassword != null || !Objects.equals(s.getBaseUrl(), baseUrl)
                || !Objects.equals(s.getUsername(), username);
        s.setBaseUrl(baseUrl);
        s.setUsername(username);
        if (newPassword != null) {
            s.setPasswordEnc(cipher.encrypt(newPassword));
        }
        s.setTimeoutSeconds(timeout);
        s.setEnabled(in.enabled());
        if (endpointChanged) {
            s.setPermissions(null);
            s.setTestAt(null);
            s.setTestOk(null);
            s.setTestCode(null);
            s.setTestDetail(null);
            s.setTestLatencyMs(null);
        }
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        UssdGatewaySetting saved = repo.save(s);
        log.info("[USSD] {} {} cấu hình USSD Push ({}, user={}, {})", actor, creating ? "tạo" : "cập nhật", baseUrl,
                username, in.enabled() ? "bật" : "tắt");
        return saved;
    }

    /**
     * Địa chỉ gốc: bỏ "/" cuối; phải là http(s) và có phần {@code /ussd-push-api} (tài liệu: thiếu phần này hoặc có hai
     * "/" liền nhau thì request lỗi).
     */
    static String normalizeBaseUrl(List<FieldViolation> errors, String raw) {
        String baseUrl = Texts.trimToNull(raw);
        if (baseUrl == null) {
            errors.add(required("baseUrl"));
            return null;
        }
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        if (baseUrl.length() > 1000 || !SenderNumberService.validHttpUrl(baseUrl)) {
            errors.add(new FieldViolation("baseUrl", "error.validation.urlInvalid", "URL phải bắt đầu bằng http:// hoặc https://"));
            return baseUrl;
        }
        String path = baseUrl.replaceFirst("(?i)^https?://[^/]+", "");
        if (path.contains("//") || !path.toLowerCase(java.util.Locale.ROOT).endsWith("/ussd-push-api")) {
            errors.add(new FieldViolation("baseUrl", "error.validation.ussdBaseUrl",
                    "Địa chỉ gốc phải kết thúc bằng /ussd-push-api, không có hai dấu / liền nhau"));
        }
        return baseUrl;
    }

    // ───────────── Kiểm tra kết nối ─────────────

    /**
     * Gọi API 01 (1 dòng) và API 06 theo cấu hình ĐÃ LƯU (bật hay tắt đều được) để dò quyền; lưu kết quả. OK khi đọc được
     * danh sách kịch bản. Không chạy trong transaction; cấu hình bị sửa trong lúc chờ thì không ghi kết quả cũ lên.
     */
    public TestOutcome testConnection(String actor) {
        UssdGatewaySetting s = repo.findById(UssdGatewaySetting.SINGLETON_ID)
                .orElseThrow(UssdGatewayService::notConfigured);
        long t0 = System.nanoTime();
        ConnectionTestCode code;
        String detail;
        List<String> perms = new ArrayList<>();
        UssdGateway.Target target;
        try {
            target = target(s);
        } catch (IllegalStateException e) {
            target = null;
        }
        if (target == null) {
            code = ConnectionTestCode.ERROR;
            detail = "Không giải mã được mật khẩu đã lưu — nhập lại mật khẩu";
        } else {
            try {
                UssdGateway.ScriptPage page = gateway.listScripts(target, null, null, null, 1, 1);
                perms.add(PERM_SCRIPT_VIEW);
                code = ConnectionTestCode.OK;
                detail = "Đọc được danh sách kịch bản (" + page.total() + " kịch bản)";
            } catch (UssdException e) {
                code = testCode(e);
                detail = e.describe();
            }
            if (code == ConnectionTestCode.OK) {
                try {
                    List<UssdGateway.WebserviceSummary> ws = gateway.listWebservices(target);
                    perms.add(PERM_WEBSERVICE_VIEW);
                    detail += "; đọc được danh mục Webservice (" + ws.size() + ")";
                } catch (UssdException e) {
                    detail += e.kind() == UssdException.Kind.FORBIDDEN
                            ? "; tài khoản không có quyền xem Webservice"
                            : "; không đọc được danh mục Webservice: " + e.describe();
                }
            }
        }
        long latency = (System.nanoTime() - t0) / 1_000_000;
        Instant now = Instant.now();
        String finalDetail = truncate(detail, 500);
        ConnectionTestCode finalCode = code;
        repo.findById(UssdGatewaySetting.SINGLETON_ID)
                .filter(fresh -> Objects.equals(fresh.getUpdatedAt(), s.getUpdatedAt()))
                .ifPresent(fresh -> {
                    fresh.setTestAt(now);
                    fresh.setTestOk(finalCode == ConnectionTestCode.OK);
                    fresh.setTestCode(finalCode);
                    fresh.setTestDetail(finalDetail);
                    fresh.setTestLatencyMs(latency);
                    fresh.setPermissions(perms.isEmpty() ? null : String.join(",", perms));
                    repo.save(fresh);
                });
        log.info("[USSD] {} kiểm tra kết nối USSD Push: {} {}", actor, code, finalDetail);
        return new TestOutcome(code, finalDetail, latency, now, List.copyOf(perms));
    }

    static ConnectionTestCode testCode(UssdException e) {
        return switch (e.kind()) {
            case UNAUTHORIZED, FORBIDDEN -> ConnectionTestCode.AUTH_FAILED;
            case TIMEOUT -> ConnectionTestCode.TIMEOUT;
            case UNREACHABLE -> e.code() != null && e.code().equals("UNKNOWN_HOST") ? ConnectionTestCode.UNKNOWN_HOST
                    : ConnectionTestCode.REFUSED;
            case PROTOCOL -> ConnectionTestCode.PROTOCOL_ERROR;
            case NOT_FOUND, REJECTED, SERVER_ERROR -> ConnectionTestCode.REJECTED;
        };
    }

    /** Quyền dò được đã lưu. */
    public static List<String> permissions(UssdGatewaySetting s) {
        String p = s.getPermissions();
        return p == null || p.isBlank() ? List.of() : Arrays.stream(p.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    // ───────────── Kịch bản (API 01 / 02) ─────────────

    /**
     * Danh sách kịch bản, {@code page} từ 0 như quy ước của UniCampaign (USSD đếm từ 1). Theo cấu hình đã lưu, bật hay
     * tắt đều đọc được (màn quản trị).
     */
    public Page<UssdGateway.ScriptSummary> scripts(String keyword, Integer status, Integer pushType, int page, int size) {
        UssdGateway.Target t = configuredTarget(false);
        int p = Math.max(0, page);
        int sz = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
        try {
            UssdGateway.ScriptPage r = gateway.listScripts(t, Texts.trimToNull(keyword), status, pushType, p + 1, sz);
            return new PageImpl<>(r.items(), PageRequest.of(p, sz), r.total());
        } catch (UssdException e) {
            throw fail(e);
        }
    }

    /** Kịch bản đang bật cho ô chọn của wizard — kết nối phải đang bật. */
    public Page<UssdGateway.ScriptSummary> availableScripts(String keyword, int page, int size) {
        UssdGateway.Target t = configuredTarget(true);
        int p = Math.max(0, page);
        int sz = Math.max(1, Math.min(MAX_PAGE_SIZE, size));
        try {
            UssdGateway.ScriptPage r = gateway.listScripts(t, Texts.trimToNull(keyword), 1, null, p + 1, sz);
            // bản sao test (gửi thử ngoài khung giờ) không cho chiến dịch thật chọn
            List<UssdGateway.ScriptSummary> items = r.items() == null ? List.of()
                    : r.items().stream().filter(x -> !isTestCopy(x.name())).toList();
            long hidden = (r.items() == null ? 0 : r.items().size()) - items.size();
            return new PageImpl<>(items, PageRequest.of(p, sz), Math.max(items.size(), r.total() - hidden));
        } catch (UssdException e) {
            throw fail(e);
        }
    }

    /** Chi tiết kịch bản; {@code requireEnabled} = wizard (kết nối phải đang bật). */
    public UssdGateway.ScriptDetail script(long programId, boolean requireEnabled) {
        if (programId <= 0) {
            throw notFound(programId);
        }
        UssdGateway.Target t = configuredTarget(requireEnabled);
        try {
            return gateway.getScript(t, programId);
        } catch (UssdException e) {
            if (e.kind() == UssdException.Kind.NOT_FOUND) {
                throw notFound(programId);
            }
            throw fail(e);
        }
    }

    // ───────────── Soạn kịch bản (API 03 / 04, đợt 2) ─────────────

    /** Thêm kịch bản. USSD kiểm toàn bộ quy tắc bước / nhánh / khung giờ; lỗi có field → 400 theo từng ô. */
    public UssdGateway.ScriptSaveResult createScript(UssdGateway.ScriptInput in, String actor) {
        validateScript(in);
        UssdGateway.Target t = configuredTarget(false);
        try {
            UssdGateway.ScriptSaveResult r = gateway.createScript(t, in);
            log.info("[USSD] {} thêm kịch bản {} \"{}\" ({} bước)", actor, r.programId(), in.name(), in.states().size());
            return r;
        } catch (UssdException e) {
            throw failWrite(e, true);
        }
    }

    /** Sửa toàn bộ nội dung kịch bản — USSD đòi kịch bản đang tắt (409 SCRIPT_IN_USE). */
    public UssdGateway.ScriptSaveResult updateScript(long programId, UssdGateway.ScriptInput in, String actor) {
        requirePositive(programId);
        validateScript(in);
        UssdGateway.Target t = configuredTarget(false);
        try {
            UssdGateway.ScriptSaveResult r = gateway.updateScript(t, programId, in);
            log.info("[USSD] {} sửa kịch bản {} \"{}\" ({} bước)", actor, programId, in.name(), in.states().size());
            return r;
        } catch (UssdException e) {
            if (e.kind() == UssdException.Kind.NOT_FOUND) {
                throw notFound(programId);
            }
            throw failWrite(e, false);
        }
    }

    /** Bật / tắt kịch bản. Tắt bỏ mọi thuê bao đang chờ gửi (skippedCount), không khôi phục. */
    public UssdGateway.ScriptSaveResult setScriptStatus(long programId, Integer status, String actor) {
        requirePositive(programId);
        int st = requireStatus("status", status);
        UssdGateway.Target t = configuredTarget(false);
        try {
            UssdGateway.ScriptSaveResult r = gateway.setScriptStatus(t, programId, st);
            log.info("[USSD] {} {} kịch bản {} (bỏ {} thuê bao đang chờ)", actor, st == 1 ? "bật" : "tắt", programId,
                    r.skippedCount());
            return r;
        } catch (UssdException e) {
            if (e.kind() == UssdException.Kind.NOT_FOUND) {
                throw notFound(programId);
            }
            throw failWrite(e, false);
        }
    }

    // ───────────── Webservice (API 06 / 07 / 08, đợt 2) ─────────────

    /** Toàn bộ Webservice (cả bản đang tắt). Không bao giờ có tài khoản dịch vụ. */
    public List<UssdGateway.WebserviceSummary> webservices() {
        UssdGateway.Target t = configuredTarget(false);
        try {
            return gateway.listWebservices(t);
        } catch (UssdException e) {
            throw fail(e);
        }
    }

    public UssdGateway.WebserviceSaveResult createWebservice(UssdGateway.WebserviceInput in, String actor) {
        validateWebservice(in, true);
        UssdGateway.Target t = configuredTarget(false);
        try {
            UssdGateway.WebserviceSaveResult r = gateway.createWebservice(t, in);
            log.info("[USSD] {} thêm Webservice {} \"{}\" ({})", actor, r.webserviceId(), in.name(), in.url());
            return r;
        } catch (UssdException e) {
            throw failWrite(e, true);
        }
    }

    public UssdGateway.WebserviceSaveResult updateWebservice(long webserviceId, UssdGateway.WebserviceInput in, String actor) {
        requirePositive(webserviceId);
        validateWebservice(in, false);
        UssdGateway.Target t = configuredTarget(false);
        try {
            UssdGateway.WebserviceSaveResult r = gateway.updateWebservice(t, webserviceId, in);
            log.info("[USSD] {} sửa Webservice {} \"{}\" (tài khoản: {})", actor, webserviceId, in.name(), in.credentials());
            return r;
        } catch (UssdException e) {
            if (e.kind() == UssdException.Kind.NOT_FOUND) {
                throw notFoundWs(webserviceId);
            }
            throw failWrite(e, false);
        }
    }

    public UssdGateway.WebserviceSaveResult setWebserviceStatus(long webserviceId, Integer status, String actor) {
        requirePositive(webserviceId);
        int st = requireStatus("status", status);
        UssdGateway.Target t = configuredTarget(false);
        try {
            UssdGateway.WebserviceSaveResult r = gateway.setWebserviceStatus(t, webserviceId, st);
            log.info("[USSD] {} {} Webservice {}", actor, st == 1 ? "bật" : "tắt", webserviceId);
            return r;
        } catch (UssdException e) {
            if (e.kind() == UssdException.Kind.NOT_FOUND) {
                throw notFoundWs(webserviceId);
            }
            throw failWrite(e, false);
        }
    }

    /**
     * Kiểm tra tối thiểu trước khi gọi (tránh gửi body hỏng); quy tắc nghiệp vụ của bước / nhánh / khung giờ để USSD
     * kiểm — lỗi trả về đúng đường dẫn trường nên FE hiện cạnh dòng tương ứng.
     */
    static void validateScript(UssdGateway.ScriptInput in) {
        List<FieldViolation> errors = new ArrayList<>();
        if (in == null) {
            throw UniCampaignException.validation(List.of(required("name")));
        }
        String name = Texts.trimToNull(in.name());
        if (name == null) {
            errors.add(required("name"));
        } else if (name.length() > 255) {
            errors.add(maxLength("name", 255));
        }
        if (in.pushType() != 1 && in.pushType() != 2) {
            errors.add(invalid("pushType"));
        }
        if (in.status() != 0 && in.status() != 1) {
            errors.add(invalid("status"));
        }
        if (in.windows() == null || in.windows().size() > 100) {
            errors.add(in.windows() == null ? required("windows") : invalid("windows"));
        } else {
            for (int i = 0; i < in.windows().size(); i++) {
                UssdGateway.Window w = in.windows().get(i);
                if (w == null || !hhmm(w.from()) || !hhmm(w.to())) {
                    errors.add(new FieldViolation("windows[" + i + "]", "error.validation.ussdTime", "Giờ phải có dạng HH:mm"));
                }
            }
        }
        if (in.states() == null || in.states().isEmpty() || in.states().size() > 500) {
            errors.add(in.states() == null || in.states().isEmpty() ? required("states") : invalid("states"));
        } else {
            for (int i = 0; i < in.states().size(); i++) {
                UssdGateway.StateInput st = in.states().get(i);
                if (st == null || st.stateId() == 0) {
                    errors.add(invalid("states[" + i + "].stateId"));
                    continue;
                }
                if (Texts.trimToNull(st.name()) == null) {
                    errors.add(required("states[" + i + "].name"));
                }
                if (st.content() != null && st.content().length() > 1000) {
                    errors.add(maxLength("states[" + i + "].content", 1000));
                }
            }
        }
        if (in.transitions() == null || in.transitions().size() > 5000) {
            errors.add(in.transitions() == null ? required("transitions") : invalid("transitions"));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
    }

    static void validateWebservice(UssdGateway.WebserviceInput in, boolean creating) {
        List<FieldViolation> errors = new ArrayList<>();
        if (in == null) {
            throw UniCampaignException.validation(List.of(required("name")));
        }
        String name = Texts.trimToNull(in.name());
        if (name == null) {
            errors.add(required("name"));
        } else if (name.length() > 255) {
            errors.add(maxLength("name", 255));
        }
        if (in.status() != 0 && in.status() != 1) {
            errors.add(invalid("status"));
        }
        String url = Texts.trimToNull(in.url());
        if (url == null) {
            errors.add(required("url"));
        } else if (!SenderNumberService.validHttpUrl(url)) {
            errors.add(new FieldViolation("url", "error.validation.urlInvalid", "URL phải bắt đầu bằng http:// hoặc https://"));
        }
        if (in.webserviceType() != 1 && in.webserviceType() != 2) {
            errors.add(invalid("webserviceType"));
        }
        if (in.timeout() < 1 || in.timeout() > 120_000) {
            errors.add(new FieldViolation("timeout", "error.validation.range", "Giá trị phải từ 1 đến 120000", 1, 120_000));
        }
        UssdGateway.Credentials c = in.credentials() == null ? UssdGateway.Credentials.KEEP : in.credentials();
        if (c == UssdGateway.Credentials.SET) {
            if (Texts.trimToNull(in.username()) == null) {
                errors.add(required("username"));
            }
            if (Texts.trimToNull(in.password()) == null) {
                errors.add(required("password"));
            }
        } else if (c == UssdGateway.Credentials.CLEAR && creating) {
            errors.add(invalid("credentials"));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
    }

    private static boolean hhmm(String s) {
        return s != null && s.matches("([01]\\d|2[0-3]):[0-5]\\d");
    }

    private static void requirePositive(long id) {
        if (id <= 0) {
            throw UniCampaignException.validation(List.of(invalid("id")));
        }
    }

    private static int requireStatus(String field, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw UniCampaignException.validation(List.of(invalid(field)));
        }
        return status;
    }

    /**
     * Lỗi khi ghi: USSD chỉ ra trường sai (INVALID_SCRIPT / INVALID_WEBSERVICE / INVALID_SECRET_ALIAS / VALIDATION_ERROR
     * có field) → 400 VALIDATION_ERROR với đúng đường dẫn trường của USSD; tạo mới mà mất kết nối → có thể đã tạo, báo
     * kiểm tra danh sách trước khi tạo lại; còn lại như {@link #fail}.
     */
    static UniCampaignException failWrite(UssdException e, boolean creating) {
        if (e.kind() == UssdException.Kind.REJECTED && e.field() != null && !e.field().isBlank()
                && e.httpStatus() != null && e.httpStatus() == 400) {
            log.warn("[USSD] USSD từ chối dữ liệu: {}", e.describe());
            String msg = (e.code() == null ? "" : e.code() + ": ") + Objects.requireNonNullElse(e.getMessage(), "");
            return UniCampaignException.validation(List.of(new FieldViolation(e.field(), "error.validation.ussdRejected",
                    "USSD từ chối: " + msg, msg)));
        }
        if (creating && (e.kind() == UssdException.Kind.TIMEOUT || e.kind() == UssdException.Kind.SERVER_ERROR)) {
            log.warn("[USSD] tạo mới không rõ kết quả: {}", e.describe());
            return UniCampaignException.withKey(ErrorCode.USSD_UNAVAILABLE, "error.USSD_UNAVAILABLE.createUnknown",
                    "Không rõ USSD đã tạo hay chưa ({0}) — tải lại danh sách để kiểm tra trước khi tạo lại", e.describe());
        }
        return fail(e);
    }

    // ───────────── Gửi thử một số (API 09) ─────────────

    /**
     * Đúng một số thuê bao Lào theo đặc tả API 09: phần sau mã nước là 20 + 8 chữ số hoặc 30 + 7 chữ số; viết kèm 856,
     * +856, 0 ở đầu hoặc không có mã nước. Không nhận dấu cách, dấu phân cách hay nhiều số.
     */
    static final Pattern TEST_ISDN = Pattern.compile("^(?:\\+?856|0)?(20\\d{8}|30\\d{7})$");
    /** Mã chiến dịch của mọi lần gửi thử — tách khỏi mã chiến dịch thật để báo cáo API 10 không lẫn. */
    public static final String TEST_CAMPAIGN_ID = "UC-TEST";
    /** Hạn gửi của lần thử: ngoài khung giờ kịch bản thì USSD chờ, quá hạn này thì bỏ. */
    static final Duration TEST_TTL = Duration.ofHours(1);

    /**
     * Kết quả gửi thử: result INSERTED (vào hàng chờ) / DUPLICATE; isdn dạng 856…, isdnMasked dùng cho nhật ký.
     * {@code viaProgramId}: kịch bản thực sự nhận lô — chính kịch bản gốc khi đang trong khung giờ, ngược lại là bản sao
     * test (khung giờ 00:00–23:59); {@code viaCopy} = true khi đi qua bản sao.
     */
    public record TestPushOutcome(long programId, String isdn, String isdnMasked, String campaignId, String batchId,
                                  String result, Long queueId, OffsetDateTime expiresAt, long viaProgramId,
                                  boolean viaCopy) {
    }

    /** Khoá chống gửi trùng do FE sinh cho mỗi lần mở hộp gửi thử. */
    static final Pattern TEST_KEY = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    /** Tên bản sao test: "[TEST] #&lt;programId gốc&gt; &lt;dấu vân tay 8 ký tự&gt; &lt;tên gốc&gt;". */
    public static final String TEST_COPY_PREFIX = "[TEST] #";
    /** Khung giờ của bản sao test: cả ngày (giờ Lào, tính cả phút cuối). */
    static final UssdGateway.Window ALL_DAY = new UssdGateway.Window("00:00", "23:59", 1);

    /** Tên có phải bản sao test do UniCampaign tạo — ẩn khỏi ô chọn kịch bản của wizard. */
    public static boolean isTestCopy(String name) {
        return name != null && name.startsWith(TEST_COPY_PREFIX);
    }

    /**
     * Gửi thử kịch bản tới đúng một số, ở bất kỳ giờ nào: kiểm tra định dạng trước, sai thì không gọi USSD. Kết nối phải
     * đang bật, kịch bản gốc phải đang bật. Đang trong khung giờ của kịch bản → gửi thẳng; ngoài giờ → gửi qua bản sao test
     * (cùng bước / nhánh / Webservice, khung giờ cả ngày) — tạo lần đầu, dùng lại sau đó, cập nhật khi kịch bản gốc đổi
     * nội dung. Bản sao cần tài khoản USSD có SCRIPT_ADMIN. {@code requestKey}: FE gửi cùng khoá khi gửi lại (lỗi mạng,
     * bấm lại) → cùng batchId, USSD trả DUPLICATE thay vì push lần nữa; null → batchId mới.
     */
    public TestPushOutcome testPush(long programId, String rawIsdn, String requestKey, String actor) {
        return testPush(programId, rawIsdn, requestKey, actor, Instant.now());
    }

    TestPushOutcome testPush(long programId, String rawIsdn, String requestKey, String actor, Instant now) {
        requirePositive(programId);
        String isdn = testIsdn(rawIsdn);
        String key = Texts.trimToNull(requestKey);
        if (key != null && !TEST_KEY.matcher(key).matches()) {
            throw UniCampaignException.validation(List.of(invalid("requestKey")));
        }
        UssdGateway.Target t = configuredTarget(true);
        UssdGateway.ScriptDetail original = script(programId, true);
        if (original.status() != 1) {
            throw UniCampaignException.withKey(ErrorCode.USSD_REJECTED, "error.USSD_REJECTED.testScriptDisabled",
                    "Kịch bản đang tắt — bật kịch bản trước khi gửi thử");
        }
        boolean open = windowOpen(original.windows(), now);
        long via = open ? programId : testCopy(t, original, actor);
        OffsetDateTime expiresAt = now.plus(TEST_TTL).atZone(Times.ZONE).toOffsetDateTime().withNano(0);
        String batchId = "UCT-" + programId + "-" + (key != null ? key : Long.toString(now.toEpochMilli()));
        try {
            UssdGateway.PushResult r = gateway.push(t, TEST_CAMPAIGN_ID, via, batchId, expiresAt, List.of(isdn));
            UssdGateway.PushItem item = r.items() == null || r.items().isEmpty() ? null : r.items().get(0);
            String result = item != null && item.result() != null ? item.result() : (r.insertedCount() > 0 ? "INSERTED" : "DUPLICATE");
            log.info("[USSD] {} gửi thử kịch bản {}{} tới {} (batchId={}): {}", actor, programId,
                    open ? "" : " qua bản sao " + via, IsdnNormalizer.mask(isdn), batchId, result);
            return new TestPushOutcome(programId, isdn, IsdnNormalizer.mask(isdn), TEST_CAMPAIGN_ID, batchId, result,
                    item == null ? null : item.queueId(), expiresAt, via, !open);
        } catch (UssdException e) {
            if (e.kind() == UssdException.Kind.NOT_FOUND) {
                throw notFound(via);
            }
            throw fail(e);
        }
    }

    /** Giờ Lào hiện tại có nằm trong một khung đang bật không (HH:mm, tính cả phút kết thúc). */
    static boolean windowOpen(List<UssdGateway.Window> windows, Instant now) {
        if (windows == null) {
            return false;
        }
        java.time.LocalTime t = now.atZone(Times.ZONE).toLocalTime();
        String hhmm = String.format("%02d:%02d", t.getHour(), t.getMinute());
        for (UssdGateway.Window w : windows) {
            if (w != null && w.status() == 1 && w.from() != null && w.to() != null
                    && hhmm.compareTo(w.from()) >= 0 && hhmm.compareTo(w.to()) <= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * programId của bản sao test, khớp nội dung hiện tại của kịch bản gốc. Dấu vân tay nội dung nằm trong tên: khác → cập
     * nhật bản sao (tắt rồi ghi đè, bỏ các lần thử đang chờ của chính bản sao); đang tắt → bật lại; chưa có → tạo.
     */
    long testCopy(UssdGateway.Target t, UssdGateway.ScriptDetail original, String actor) {
        if (original.states() == null || original.states().isEmpty()) {
            throw UniCampaignException.withKey(ErrorCode.USSD_UNAVAILABLE, "error.USSD_UNAVAILABLE.testNeedsScriptAdmin",
                    "Ngoài khung giờ của kịch bản: cần tài khoản USSD có quyền SCRIPT_ADMIN để tạo bản sao gửi thử");
        }
        String prefix = TEST_COPY_PREFIX + original.programId() + " ";
        String fp = fingerprint(original);
        UssdGateway.ScriptInput input = copyInput(original, prefix + fp + " ");
        try {
            UssdGateway.ScriptPage page = gateway.listScripts(t, prefix.trim(), null, null, 1, MAX_PAGE_SIZE);
            UssdGateway.ScriptSummary copy = page.items() == null ? null : page.items().stream()
                    .filter(x -> x.name() != null && x.name().startsWith(prefix)).findFirst().orElse(null);
            if (copy == null) {
                UssdGateway.ScriptSaveResult r = gateway.createScript(t, input);
                log.info("[USSD] {} tạo bản sao test {} cho kịch bản {}", actor, r.programId(), original.programId());
                return r.programId();
            }
            if (copy.status() == 1 && copy.name().startsWith(prefix + fp + " ")) {
                return copy.programId();
            }
            if (copy.status() == 1) {
                gateway.setScriptStatus(t, copy.programId(), 0);
            }
            gateway.updateScript(t, copy.programId(), input);
            log.info("[USSD] {} cập nhật bản sao test {} theo kịch bản {}", actor, copy.programId(), original.programId());
            return copy.programId();
        } catch (UssdException e) {
            throw failWrite(e, false);
        }
    }

    /** Body tạo / ghi đè bản sao: bước mới đánh số âm theo thứ tự stateId của bản gốc, nhánh và bước mặc định ánh xạ theo. */
    static UssdGateway.ScriptInput copyInput(UssdGateway.ScriptDetail o, String namePrefix) {
        List<UssdGateway.State> states = new ArrayList<>(o.states());
        states.sort(java.util.Comparator.comparingLong(UssdGateway.State::stateId));
        java.util.Map<Long, Long> ids = new java.util.HashMap<>();
        for (int i = 0; i < states.size(); i++) {
            ids.put(states.get(i).stateId(), (long) -(i + 1));
        }
        List<UssdGateway.StateInput> in = new ArrayList<>();
        for (UssdGateway.State st : states) {
            in.add(new UssdGateway.StateInput(ids.get(st.stateId()), st.name(), st.type(), st.charSet(), st.content(),
                    st.webserviceId(), st.defaultNextStep() == null ? null : ids.get(st.defaultNextStep())));
        }
        List<UssdGateway.Transition> tr = new ArrayList<>();
        for (UssdGateway.Transition x : o.transitions() == null ? List.<UssdGateway.Transition>of() : o.transitions()) {
            Long from = ids.get(x.fromStateId());
            Long to = ids.get(x.toStateId());
            if (from != null && to != null) {
                tr.add(new UssdGateway.Transition(from, x.input(), to));
            }
        }
        String name = truncate(namePrefix + Objects.requireNonNullElse(o.name(), ""), 255);
        return new UssdGateway.ScriptInput(name, o.pushType(), 1, List.of(ALL_DAY), in, tr);
    }

    /** 8 ký tự hex từ SHA-256 của nội dung kịch bản (loại kịch bản, bước, nhánh) — không tính tên, khung giờ, trạng thái. */
    static String fingerprint(UssdGateway.ScriptDetail o) {
        UssdGateway.ScriptInput c = copyInput(o, "");
        StringBuilder b = new StringBuilder().append(c.pushType()).append('\n');
        for (UssdGateway.StateInput st : c.states()) {
            b.append(st.stateId()).append('|').append(st.name()).append('|').append(st.type()).append('|')
                    .append(st.charSet()).append('|').append(st.content()).append('|').append(st.webserviceId())
                    .append('|').append(st.defaultNextStep()).append('\n');
        }
        for (UssdGateway.Transition x : c.transitions()) {
            b.append(x.fromStateId()).append('>').append(x.input()).append('>').append(x.toStateId()).append('\n');
        }
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(h, 0, 4);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Chuẩn hoá số gửi thử về 856…; sai định dạng / nhiều số → 400 VALIDATION_ERROR ở trường isdn. */
    static String testIsdn(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            throw UniCampaignException.validation(List.of(required("isdn")));
        }
        Matcher m = TEST_ISDN.matcher(s);
        if (!m.matches()) {
            throw UniCampaignException.validation(List.of(new FieldViolation("isdn", "error.validation.ussdTestIsdn",
                    "Nhập đúng một số thuê bao: 20 + 8 chữ số hoặc 30 + 7 chữ số, có thể kèm 856, +856 hoặc 0 ở đầu")));
        }
        return "856" + m.group(1);
    }

    // ───────────── Báo cáo (API 10) ─────────────

    /** Báo cáo theo mã chiến dịch; null = chưa cấu hình kết nối (không phải lỗi — màn báo cáo hiện "chưa cấu hình"). */
    public UssdGateway.Report report(String campaignId) {
        UssdGatewaySetting s = repo.findById(UssdGatewaySetting.SINGLETON_ID).orElse(null);
        if (s == null) {
            return null;
        }
        try {
            return gateway.report(decrypted(s), campaignId);
        } catch (UssdException e) {
            throw fail(e);
        }
    }

    // ───────────── Bộ máy gửi tin ─────────────

    /** Cấu hình cho bộ máy gửi tin (đọc một lần mỗi lượt): chưa cấu hình / đang tắt / không giải mã được → problem. */
    @Transactional(readOnly = true)
    public EngineTarget engineTarget() {
        UssdGatewaySetting s = repo.findById(UssdGatewaySetting.SINGLETON_ID).orElse(null);
        if (s == null) {
            return new EngineTarget(null, "Chưa cấu hình kết nối USSD Push");
        }
        if (!s.isEnabled()) {
            return new EngineTarget(null, "Kết nối USSD Push đang tắt");
        }
        try {
            return new EngineTarget(target(s), null);
        } catch (IllegalStateException e) {
            return new EngineTarget(null, "Không giải mã được mật khẩu USSD Push đã lưu — nhập lại mật khẩu");
        }
    }

    /** programId của hành động USSD (lưu trong templateId); null = chưa chọn / không phải số nguyên dương. */
    public static Long programIdOf(String templateId) {
        String s = Texts.trimToNull(templateId);
        if (s == null || !s.matches("\\d{1,18}")) {
            return null;
        }
        long v = Long.parseLong(s);
        return v > 0 ? v : null;
    }

    // ───────────── Nội bộ ─────────────

    private UssdGateway.Target configuredTarget(boolean requireEnabled) {
        UssdGatewaySetting s = repo.findById(UssdGatewaySetting.SINGLETON_ID).orElseThrow(UssdGatewayService::notConfigured);
        if (requireEnabled && !s.isEnabled()) {
            throw UniCampaignException.withKey(ErrorCode.USSD_NOT_CONFIGURED, "error.USSD_NOT_CONFIGURED.disabled",
                    "Kết nối USSD Push đang tắt");
        }
        return decrypted(s);
    }

    private UssdGateway.Target decrypted(UssdGatewaySetting s) {
        try {
            return target(s);
        } catch (IllegalStateException e) {
            throw UniCampaignException.withKey(ErrorCode.USSD_UNAVAILABLE, "error.USSD_UNAVAILABLE.decrypt",
                    "Không giải mã được mật khẩu USSD Push đã lưu — nhập lại mật khẩu");
        }
    }

    private UssdGateway.Target target(UssdGatewaySetting s) {
        return new UssdGateway.Target(s.getBaseUrl(), s.getUsername(), cipher.decrypt(s.getPasswordEnc()),
                Duration.ofSeconds(Math.max(1, s.getTimeoutSeconds())));
    }

    /** Đổi lỗi USSD sang lỗi nghiệp vụ trả cho FE. */
    static UniCampaignException fail(UssdException e) {
        log.warn("[USSD] gọi USSD Push lỗi: {}", e.describe());
        return switch (e.kind()) {
            case UNAUTHORIZED -> UniCampaignException.withKey(ErrorCode.USSD_UNAVAILABLE, "error.USSD_UNAVAILABLE.unauthorized",
                    "USSD Push API từ chối tài khoản (sai tên đăng nhập, mật khẩu hoặc tài khoản bị khoá)");
            case FORBIDDEN -> UniCampaignException.withKey(ErrorCode.USSD_UNAVAILABLE, "error.USSD_UNAVAILABLE.forbidden",
                    "USSD Push API không cho phép: {0}", Objects.requireNonNullElse(e.getMessage(), "HTTP 403"));
            case NOT_FOUND, REJECTED -> new UniCampaignException(ErrorCode.USSD_REJECTED,
                    "USSD Push API từ chối request: {0}", e.describe());
            case TIMEOUT, UNREACHABLE, SERVER_ERROR, PROTOCOL -> new UniCampaignException(ErrorCode.USSD_UNAVAILABLE,
                    "Không gọi được USSD Push API: {0}", e.describe());
        };
    }

    private static UniCampaignException notConfigured() {
        return UniCampaignException.withKey(ErrorCode.USSD_NOT_CONFIGURED, ErrorCode.USSD_NOT_CONFIGURED.messageKey(),
                "Chưa cấu hình kết nối USSD Push");
    }

    private static UniCampaignException notFound(long programId) {
        return UniCampaignException.notFound("error.notFound.ussdScript", "Không tìm thấy kịch bản USSD (id=" + programId + ")",
                programId);
    }

    private static UniCampaignException notFoundWs(long webserviceId) {
        return UniCampaignException.notFound("error.notFound.ussdWebservice",
                "Không tìm thấy Webservice USSD (id=" + webserviceId + ")", webserviceId);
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

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
