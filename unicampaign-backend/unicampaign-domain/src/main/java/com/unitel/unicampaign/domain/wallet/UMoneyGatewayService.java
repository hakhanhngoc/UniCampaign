package com.unitel.unicampaign.domain.wallet;

import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import com.unitel.unicampaign.domain.settings.TestWhitelistService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Kết nối ví điện tử U-Money — REST, xác thực OAuth2 {@code grant_type=password} (client id / secret gửi bằng HTTP Basic,
 * tài khoản đối tác trong thân form). Một cấu hình cho cả hệ thống (Super Admin, kiểm tra quyền ở controller); client
 * secret và mật khẩu lưu mã hoá, không trả ra ngoài.
 * <p>
 * "Kiểm tra kết nối" lấy token theo cấu hình đã lưu — không chuyển tiền. "Cộng thử tiền" gọi {@code creditAccount}
 * thật (tiền thật, trừ ví merchant {@code merchantService}) cho một số trong whitelist bắn thử, tối đa
 * {@value #TEST_CREDIT_MAX} Kip. Hành động chiến dịch "Cộng tiền U-Money" chưa gọi U-Money: SRS (BR-06.14, Mục 6
 * dòng 5) để PO chốt.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UMoneyGatewayService {

    static final String DEFAULT_TOKEN_PATH = "/ewallet/token";
    static final String DEFAULT_CREDIT_PATH = "/api/v1.0/partner/creditAccount";
    static final int DEFAULT_TIMEOUT_SECONDS = 10;
    static final int MAX_TIMEOUT_SECONDS = 120;
    static final int PATH_MAX = 200;
    static final int SECRET_MAX = 256;
    /** Cộng thử tối đa 100.000 Kip một lần — đủ để thử, hạn chế thiệt hại khi nhập nhầm. */
    static final long TEST_CREDIT_MAX = 100_000;
    static final int CONTENT_MAX = 200;
    private static final DateTimeFormatter TRANS_DATE = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** Đường dẫn tương đối: bắt đầu bằng "/", chỉ ký tự ASCII in được, không khoảng trắng. */
    private static final Pattern PATH = Pattern.compile("^/[\\x21-\\x7E]*$");

    /**
     * clientSecret / password: null / rỗng = giữ giá trị đã lưu (lần lưu đầu bắt buộc). Đường dẫn trống = mặc định,
     * timeout null = 10 giây.
     */
    public record GatewayInput(String baseUrl, String tokenPath, String creditPath, String clientId,
                               String clientSecret, String username, String password, String merchantService,
                               Integer connectTimeoutSeconds, Integer readTimeoutSeconds, boolean enabled) {
    }

    public record TestOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant testedAt) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    private final UMoneyGatewaySettingRepository repo;
    private final SecretCipher cipher;
    private final UMoneyGateway gateway;
    private final TestWhitelistService whitelist;

    // ───────────── Cấu hình ─────────────

    @Transactional(readOnly = true)
    public Optional<UMoneyGatewaySetting> find() {
        return repo.findById(UMoneyGatewaySetting.SINGLETON_ID);
    }

    /** Đổi địa chỉ / đường dẫn token / client / tài khoản / bí mật → xoá kết quả kiểm tra cũ. */
    @Transactional
    public UMoneyGatewaySetting save(GatewayInput in, String actor) {
        UMoneyGatewaySetting s = repo.findById(UMoneyGatewaySetting.SINGLETON_ID).orElse(null);
        boolean creating = s == null;
        List<FieldViolation> errors = new ArrayList<>();

        String baseUrl = Texts.trimToNull(in.baseUrl());
        if (baseUrl == null) {
            errors.add(required("baseUrl"));
        } else {
            baseUrl = stripTrailingSlashes(baseUrl);
            if (baseUrl.length() > 1000 || !SenderNumberService.validHttpUrl(baseUrl)) {
                errors.add(new FieldViolation("baseUrl", "error.validation.urlInvalid", "URL phải bắt đầu bằng http:// hoặc https://"));
            }
        }
        String tokenPath = path(errors, "tokenPath", in.tokenPath(), DEFAULT_TOKEN_PATH);
        String creditPath = path(errors, "creditPath", in.creditPath(), DEFAULT_CREDIT_PATH);
        String clientId = asciiField(errors, "clientId", in.clientId(), 128);
        if (clientId != null && clientId.indexOf(':') >= 0) {
            // HTTP Basic: client id không được chứa dấu ":" (RFC 7617)
            errors.add(invalid("clientId"));
        }
        String newSecret = secret(errors, "clientSecret", in.clientSecret(), creating);
        String username = asciiField(errors, "username", in.username(), 128);
        String newPassword = secret(errors, "password", in.password(), creating);
        String merchantService = asciiField(errors, "merchantService", in.merchantService(), 64);
        int connectTimeout = timeout(errors, "connectTimeoutSeconds", in.connectTimeoutSeconds());
        int readTimeout = timeout(errors, "readTimeoutSeconds", in.readTimeoutSeconds());
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        if (creating) {
            s = new UMoneyGatewaySetting();
            s.setId(UMoneyGatewaySetting.SINGLETON_ID);
        }
        boolean endpointChanged = creating || newSecret != null || newPassword != null
                || !Objects.equals(s.getBaseUrl(), baseUrl) || !Objects.equals(s.getTokenPath(), tokenPath)
                || !Objects.equals(s.getClientId(), clientId) || !Objects.equals(s.getUsername(), username);
        s.setBaseUrl(baseUrl);
        s.setTokenPath(tokenPath);
        s.setCreditPath(creditPath);
        s.setClientId(clientId);
        if (newSecret != null) {
            s.setClientSecretEnc(cipher.encrypt(newSecret));
        }
        s.setUsername(username);
        if (newPassword != null) {
            s.setPasswordEnc(cipher.encrypt(newPassword));
        }
        s.setMerchantService(merchantService);
        s.setConnectTimeoutSeconds(connectTimeout);
        s.setReadTimeoutSeconds(readTimeout);
        s.setEnabled(in.enabled());
        if (endpointChanged) {
            s.setTestAt(null);
            s.setTestOk(null);
            s.setTestCode(null);
            s.setTestDetail(null);
            s.setTestLatencyMs(null);
        }
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        UMoneyGatewaySetting saved = repo.save(s);
        log.info("[UMONEY] {} {} cấu hình U-Money ({}, client={}, user={}, merchantService={}, {})", actor,
                creating ? "tạo" : "cập nhật", baseUrl, clientId, username, merchantService, in.enabled() ? "bật" : "tắt");
        return saved;
    }

    // ───────────── Kiểm tra ─────────────

    /**
     * Lấy token theo cấu hình ĐÃ LƯU (không chuyển tiền) và lưu kết quả. Không chạy trong transaction vì gọi ra mạng;
     * nếu cấu hình bị sửa trong lúc chờ U-Money thì không ghi kết quả cũ lên cấu hình mới.
     */
    public TestOutcome testConnection(String actor) {
        UMoneyGatewaySetting s = repo.findById(UMoneyGatewaySetting.SINGLETON_ID)
                .orElseThrow(UMoneyGatewayService::notConfigured);
        UMoneyGateway.Result r;
        try {
            r = gateway.authenticate(target(s));
        } catch (IllegalStateException e) {
            r = new UMoneyGateway.Result(ConnectionTestCode.ERROR,
                    "Không giải mã được client secret / mật khẩu đã lưu — nhập lại", null);
        }
        Instant now = Instant.now();
        UMoneyGateway.Result result = r;
        repo.findById(UMoneyGatewaySetting.SINGLETON_ID)
                .filter(fresh -> Objects.equals(fresh.getUpdatedAt(), s.getUpdatedAt()))
                .ifPresent(fresh -> {
                    fresh.setTestAt(now);
                    fresh.setTestOk(result.ok());
                    fresh.setTestCode(result.code());
                    fresh.setTestDetail(truncate(result.detail(), 500));
                    fresh.setTestLatencyMs(result.latencyMs());
                    repo.save(fresh);
                });
        log.info("[UMONEY] {} kiểm tra kết nối U-Money: {} {}", actor, r.code(), r.detail());
        return new TestOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), now);
    }

    // ───────────── Cộng thử tiền ─────────────

    /** Kết quả cộng thử; merchantTransId dùng để đối soát với U-Money. */
    public record CreditOutcome(UMoneyGateway.CreditStatus status, Integer httpStatus, String responseCode,
                                String message, String transId, String transDate, String detail, Long latencyMs,
                                String phoneNumber, long amount, String merchantService, String merchantTransId,
                                String merchantTransDate, Instant at, UMoneyGateway.CreditAttempt firstAttempt) {
    }

    /**
     * Cộng thử {@code amount} Kip vào ví U-Money của một số trong whitelist bắn thử — <b>tiền thật</b>, trừ từ ví merchant
     * {@code merchantService} đã lưu. Theo cấu hình ĐÃ LƯU (bật hay tắt đều được, như kiểm tra kết nối). Mỗi lần một
     * merchantTransId mới (UUID). Không chạy trong transaction vì gọi ra mạng.
     *
     * @param language Accept-Language gửi U-Money (lo / en)
     */
    public CreditOutcome testCredit(String phoneRaw, Long amount, String content, String language, String actor) {
        UMoneyGatewaySetting s = repo.findById(UMoneyGatewaySetting.SINGLETON_ID)
                .orElseThrow(UMoneyGatewayService::notConfigured);
        List<FieldViolation> errors = new ArrayList<>();
        String phone = IsdnNormalizer.normalize(phoneRaw).orElse(null);
        if (phone == null) {
            errors.add(new FieldViolation("phoneNumber", "error.validation.isdn",
                    "Số thuê bao không hợp lệ: " + phoneRaw, String.valueOf(phoneRaw)));
        } else if (!whitelist.notAllowed(List.of(phone)).isEmpty()) {
            errors.add(new FieldViolation("phoneNumber", "error.validation.umoneyNotWhitelisted",
                    "Chỉ cộng thử vào số có trong whitelist bắn thử (đang bật)"));
        }
        if (amount == null) {
            errors.add(required("amount"));
        } else if (amount < 1 || amount > TEST_CREDIT_MAX) {
            errors.add(new FieldViolation("amount", "error.validation.range",
                    "Giá trị phải từ 1 đến " + TEST_CREDIT_MAX, 1, TEST_CREDIT_MAX));
        }
        String text = Texts.trimToNull(content);
        if (text == null) {
            errors.add(required("content"));
        } else if (text.length() > CONTENT_MAX) {
            errors.add(maxLength("content", CONTENT_MAX));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        Instant now = Instant.now();
        UMoneyGateway.CreditRequest req = new UMoneyGateway.CreditRequest(phone, s.getMerchantService(), amount,
                UUID.randomUUID().toString(), TRANS_DATE.format(now.atZone(Times.ZONE)), text);
        UMoneyGateway.CreditResult r;
        try {
            r = gateway.credit(target(s), s.getCreditPath(), language, req);
        } catch (IllegalStateException e) {
            r = new UMoneyGateway.CreditResult(UMoneyGateway.CreditStatus.FAILED, null, null, null, null, null,
                    "Không giải mã được client secret / mật khẩu đã lưu — nhập lại", null);
        }
        // gửi lại sau khi U-Money từ chối → mã giao dịch của lần cuối khác mã ban đầu
        String transId = r.merchantTransId() != null ? r.merchantTransId() : req.merchantTransId();
        String transDate = r.merchantTransDate() != null ? r.merchantTransDate() : req.merchantTransDate();
        log.info("[UMONEY] {} cộng thử {} Kip vào {} (merchantTransId={}): {} {}", actor, amount, phone,
                transId, r.status(), r.detail());
        return new CreditOutcome(r.status(), r.httpStatus(), r.responseCode(), truncate(r.message(), 300),
                r.transId(), r.transDate(), truncate(r.detail(), 500), r.latencyMs(), phone, amount,
                s.getMerchantService(), transId, transDate, now, r.firstAttempt());
    }

    /** @throws IllegalStateException khi không giải mã được bí mật đã lưu (khoá bí mật đã đổi) */
    private UMoneyGateway.Target target(UMoneyGatewaySetting s) {
        return new UMoneyGateway.Target(s.getBaseUrl(), s.getTokenPath(), s.getClientId(),
                cipher.decrypt(s.getClientSecretEnc()), s.getUsername(), cipher.decrypt(s.getPasswordEnc()),
                Duration.ofSeconds(s.getConnectTimeoutSeconds()), Duration.ofSeconds(s.getReadTimeoutSeconds()));
    }

    // ───────────── Tiện ích kiểm tra ─────────────

    private static String stripTrailingSlashes(String url) {
        String u = url;
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    private static String path(List<FieldViolation> errors, String field, String raw, String fallback) {
        String v = Objects.requireNonNullElse(Texts.trimToNull(raw), fallback);
        if (v.length() > PATH_MAX) {
            errors.add(maxLength(field, PATH_MAX));
        } else if (!PATH.matcher(v).matches()) {
            errors.add(new FieldViolation(field, "error.validation.umoneyPath",
                    "Đường dẫn phải bắt đầu bằng / và không có khoảng trắng"));
        }
        return v;
    }

    /** Không trim (khoảng trắng có thể là một phần bí mật); null = giữ giá trị đã lưu. */
    private static String secret(List<FieldViolation> errors, String field, String raw, boolean creating) {
        String v = raw == null || raw.isEmpty() ? null : raw;
        if (v == null) {
            if (creating) {
                errors.add(required(field));
            }
        } else if (v.length() > SECRET_MAX) {
            errors.add(maxLength(field, SECRET_MAX));
        } else if (v.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
            errors.add(invalid(field));
        }
        return v;
    }

    /** Bắt buộc, ≤ max, chỉ ASCII in được. */
    private static String asciiField(List<FieldViolation> errors, String field, String raw, int max) {
        String v = Texts.trimToNull(raw);
        if (v == null) {
            errors.add(required(field));
        } else if (v.length() > max) {
            errors.add(maxLength(field, max));
        } else if (!v.chars().allMatch(c -> c >= 0x20 && c < 0x7F)) {
            errors.add(invalid(field));
        }
        return v;
    }

    private static int timeout(List<FieldViolation> errors, String field, Integer raw) {
        int v = Objects.requireNonNullElse(raw, DEFAULT_TIMEOUT_SECONDS);
        if (v < 1 || v > MAX_TIMEOUT_SECONDS) {
            errors.add(new FieldViolation(field, "error.validation.range",
                    "Giá trị phải từ 1 đến " + MAX_TIMEOUT_SECONDS, 1, MAX_TIMEOUT_SECONDS));
        }
        return v;
    }

    private static UniCampaignException notConfigured() {
        return UniCampaignException.validation(List.of(new FieldViolation("baseUrl",
                "error.validation.umoneyNotConfigured", "Chưa cấu hình kết nối U-Money")));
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
