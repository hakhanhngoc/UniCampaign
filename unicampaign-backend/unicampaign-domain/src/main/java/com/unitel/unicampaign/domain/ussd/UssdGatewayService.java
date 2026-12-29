package com.unitel.unicampaign.domain.ussd;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
            return new PageImpl<>(r.items(), PageRequest.of(p, sz), r.total());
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
