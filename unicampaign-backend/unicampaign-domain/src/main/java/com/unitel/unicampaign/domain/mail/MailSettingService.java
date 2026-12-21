package com.unitel.unicampaign.domain.mail;

import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Máy chủ SMTP gửi email cảnh báo chiến dịch (yêu cầu 21/12/2026, mục 4). Một cấu hình cho cả hệ thống (Super Admin,
 * kiểm tra quyền ở controller); mật khẩu lưu mã hoá, không trả ra ngoài. "Kiểm tra kết nối" chỉ kết nối + đăng nhập;
 * "Gửi thư thử" gửi một thư thật tới địa chỉ nhập vào (không cần đang bật, để thử trước khi bật).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MailSettingService {

    static final int DEFAULT_TIMEOUT_SECONDS = 10;
    static final int MAX_TIMEOUT_SECONDS = 120;
    static final int DEFAULT_INTERVAL_MINUTES = 60;
    static final int MIN_INTERVAL_MINUTES = 5;
    static final int MAX_INTERVAL_MINUTES = 1440;
    static final Set<String> LANGUAGES = Set.of("VI", "EN", "LO");
    /** Đủ chặt để chặn lỗi gõ và ký tự xuống dòng (chống chèn header); máy chủ mail là nơi kiểm tra cuối. */
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+$");
    private static final Pattern HOST = Pattern.compile("^[A-Za-z0-9._:\\[\\]-]{1,255}$");
    static final DateTimeFormatter LAO_TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(Times.ZONE);

    /**
     * password: null / rỗng = giữ mật khẩu đã lưu; {@code clearPassword} = xoá. username trống = không đăng nhập (mật
     * khẩu bị xoá). Các số null = mặc định.
     */
    public record MailInput(String host, Integer port, MailSecurity security, String username, String password,
                            boolean clearPassword, String fromAddress, String fromName, String appUrl, String language,
                            Integer timeoutSeconds, boolean enabled, boolean alertFailure, boolean alertCompleted,
                            Integer failureIntervalMinutes) {
    }

    public record TestOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant testedAt) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    private final MailSettingRepository repo;
    private final MailOutboxRepository outbox;
    private final SecretCipher cipher;
    private final MailTransport transport;
    private final MessageSource messages;

    // ───────────── Cấu hình ─────────────

    @Transactional(readOnly = true)
    public Optional<MailSetting> find() {
        return repo.findById(MailSetting.SINGLETON_ID);
    }

    /** Đổi máy chủ / cổng / bảo mật / tài khoản / mật khẩu → xoá kết quả kiểm tra cũ. Tắt → thư còn chờ thành SKIPPED. */
    @Transactional
    public MailSetting save(MailInput in, String actor) {
        MailSetting s = repo.findById(MailSetting.SINGLETON_ID).orElse(null);
        boolean creating = s == null;
        List<FieldViolation> errors = new ArrayList<>();

        String host = Texts.trimToNull(in.host());
        if (host == null) {
            errors.add(required("host"));
        } else if (!HOST.matcher(host).matches()) {
            errors.add(invalid("host"));
        }
        int port = Objects.requireNonNullElse(in.port(), 0);
        if (in.port() == null) {
            errors.add(required("port"));
        } else if (port < 1 || port > 65535) {
            errors.add(range("port", 1, 65535));
        }
        MailSecurity security = Objects.requireNonNullElse(in.security(), MailSecurity.STARTTLS);
        String username = Texts.trimToNull(in.username());
        if (username != null && (username.length() > 255 || username.chars().anyMatch(c -> c < 0x20 || c == 0x7F))) {
            errors.add(username.length() > 255 ? maxLength("username", 255) : invalid("username"));
        }
        // Mật khẩu không trim — khoảng trắng có thể là một phần mật khẩu
        String newPassword = in.password() == null || in.password().isEmpty() ? null : in.password();
        if (newPassword != null) {
            if (newPassword.length() > 256) {
                errors.add(maxLength("password", 256));
            } else if (newPassword.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
                errors.add(invalid("password"));
            }
        }
        boolean hasStored = !creating && s.getPasswordEnc() != null && !in.clearPassword();
        if (username != null && newPassword == null && !hasStored) {
            errors.add(required("password"));
        }
        String from = Texts.trimToNull(in.fromAddress());
        if (from == null) {
            errors.add(required("fromAddress"));
        } else if (from.length() > 255 || !validEmail(from)) {
            errors.add(emailInvalid("fromAddress"));
        }
        String fromName = Texts.trimToNull(in.fromName());
        if (fromName != null && (fromName.length() > 100 || fromName.chars().anyMatch(c -> c < 0x20 || c == 0x7F))) {
            errors.add(fromName.length() > 100 ? maxLength("fromName", 100) : invalid("fromName"));
        }
        String appUrl = Texts.trimToNull(in.appUrl());
        if (appUrl != null) {
            while (appUrl.endsWith("/")) {
                appUrl = appUrl.substring(0, appUrl.length() - 1);
            }
            if (appUrl.length() > 500 || !SenderNumberService.validHttpUrl(appUrl)) {
                errors.add(new FieldViolation("appUrl", "error.validation.urlInvalid", "URL phải bắt đầu bằng http:// hoặc https://"));
            }
        }
        String language = Objects.requireNonNullElse(Texts.trimToNull(in.language()), "VI").toUpperCase(Locale.ROOT);
        if (!LANGUAGES.contains(language)) {
            errors.add(invalid("language"));
        }
        int timeout = Objects.requireNonNullElse(in.timeoutSeconds(), DEFAULT_TIMEOUT_SECONDS);
        if (timeout < 1 || timeout > MAX_TIMEOUT_SECONDS) {
            errors.add(range("timeoutSeconds", 1, MAX_TIMEOUT_SECONDS));
        }
        int interval = Objects.requireNonNullElse(in.failureIntervalMinutes(), DEFAULT_INTERVAL_MINUTES);
        if (interval < MIN_INTERVAL_MINUTES || interval > MAX_INTERVAL_MINUTES) {
            errors.add(range("failureIntervalMinutes", MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        if (creating) {
            s = new MailSetting();
            s.setId(MailSetting.SINGLETON_ID);
        }
        boolean clearPassword = username == null || in.clearPassword() && newPassword == null;
        boolean endpointChanged = creating || newPassword != null || clearPassword && s.getPasswordEnc() != null
                || !Objects.equals(s.getHost(), host) || s.getPort() != port || s.getSecurity() != security
                || !Objects.equals(s.getUsername(), username);
        boolean disabling = !creating && s.isEnabled() && !in.enabled();
        s.setHost(host);
        s.setPort(port);
        s.setSecurity(security);
        s.setUsername(username);
        if (newPassword != null) {
            s.setPasswordEnc(cipher.encrypt(newPassword));
        } else if (clearPassword) {
            s.setPasswordEnc(null);
        }
        s.setFromAddress(from);
        s.setFromName(fromName);
        s.setAppUrl(appUrl);
        s.setLanguage(language);
        s.setTimeoutSeconds(timeout);
        s.setEnabled(in.enabled());
        s.setAlertFailure(in.alertFailure());
        s.setAlertCompleted(in.alertCompleted());
        s.setFailureIntervalMinutes(interval);
        if (endpointChanged) {
            s.setTestAt(null);
            s.setTestOk(null);
            s.setTestCode(null);
            s.setTestDetail(null);
            s.setTestLatencyMs(null);
        }
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        MailSetting saved = repo.save(s);
        if (disabling) {
            int n = outbox.skipPending(MailStatus.PENDING, MailStatus.SKIPPED, "Đã tắt gửi email cảnh báo");
            if (n > 0) {
                log.info("[MAIL] tắt gửi mail: {} thư đang chờ → SKIPPED", n);
            }
        }
        log.info("[MAIL] {} {} cấu hình SMTP ({}:{} {}, {})", actor, creating ? "tạo" : "cập nhật", host, port, security,
                in.enabled() ? "bật" : "tắt");
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<MailOutbox> outbox(MailStatus status, Pageable pageable) {
        return outbox.search(status, pageable);
    }

    // ───────────── Kiểm tra ─────────────

    /**
     * Kết nối + đăng nhập theo cấu hình ĐÃ LƯU và lưu kết quả. Không chạy trong transaction vì gọi ra mạng; cấu hình bị
     * sửa trong lúc chờ thì không ghi kết quả cũ lên cấu hình mới.
     */
    public TestOutcome testConnection(String actor) {
        MailSetting s = repo.findById(MailSetting.SINGLETON_ID).orElseThrow(MailSettingService::notConfigured);
        MailTransport.Result r;
        try {
            r = transport.test(server(s));
        } catch (IllegalStateException e) {
            r = undecryptable();
        }
        Instant now = Instant.now();
        MailTransport.Result result = r;
        repo.findById(MailSetting.SINGLETON_ID)
                .filter(fresh -> Objects.equals(fresh.getUpdatedAt(), s.getUpdatedAt()))
                .ifPresent(fresh -> {
                    fresh.setTestAt(now);
                    fresh.setTestOk(result.ok());
                    fresh.setTestCode(result.code());
                    fresh.setTestDetail(truncate(result.detail(), 500));
                    fresh.setTestLatencyMs(result.latencyMs());
                    repo.save(fresh);
                });
        log.info("[MAIL] {} kiểm tra kết nối SMTP: {} {}", actor, r.code(), r.detail());
        return new TestOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), now);
    }

    /** Gửi một thư thật tới {@code to} theo cấu hình đã lưu (không cần đang bật). Không ghi DB — nhật ký thao tác ghi lại. */
    public TestOutcome sendTest(String to, String actor) {
        MailSetting s = repo.findById(MailSetting.SINGLETON_ID).orElseThrow(MailSettingService::notConfigured);
        String address = Texts.trimToNull(to);
        if (address == null || address.length() > 255 || !validEmail(address)) {
            throw UniCampaignException.validation(List.of(address == null ? required("to") : emailInvalid("to")));
        }
        Instant now = Instant.now();
        Locale locale = locale(s.getLanguage());
        String subject = messages.getMessage("mail.test.subject", null, "[UniCampaign] Thư thử", locale);
        String body = messages.getMessage("mail.test.body", new Object[]{LAO_TIME.format(now), actor},
                "Đây là thư thử từ UniCampaign.", locale);
        MailTransport.Result r;
        try {
            r = transport.send(server(s), new MailTransport.Message(s.getFromAddress(), s.getFromName(), List.of(address),
                    subject, body));
        } catch (IllegalStateException e) {
            r = undecryptable();
        }
        log.info("[MAIL] {} gửi thư thử tới {}: {} {}", actor, address, r.code(), r.detail());
        return new TestOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), now);
    }

    // ───────────── Dùng chung với CampaignMailAlerts ─────────────

    /** @throws IllegalStateException khi không giải mã được mật khẩu (khoá bí mật đã đổi) */
    MailTransport.Server server(MailSetting s) {
        String password = s.getUsername() == null || s.getPasswordEnc() == null ? null : cipher.decrypt(s.getPasswordEnc());
        return new MailTransport.Server(s.getHost(), s.getPort(), s.getSecurity(), s.getUsername(), password,
                Duration.ofSeconds(s.getTimeoutSeconds()));
    }

    static Locale locale(String language) {
        return Locale.forLanguageTag(language == null ? "vi" : language.toLowerCase(Locale.ROOT));
    }

    public static boolean validEmail(String s) {
        return s != null && EMAIL.matcher(s).matches();
    }

    static MailTransport.Result undecryptable() {
        return new MailTransport.Result(ConnectionTestCode.ERROR, "Không giải mã được mật khẩu đã lưu — nhập lại mật khẩu", null);
    }

    private static UniCampaignException notConfigured() {
        return UniCampaignException.validation(List.of(new FieldViolation("host",
                "error.validation.mailNotConfigured", "Chưa cấu hình máy chủ gửi email")));
    }

    private static FieldViolation emailInvalid(String field) {
        return new FieldViolation(field, "error.validation.email", "Địa chỉ email không hợp lệ");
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

    static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
