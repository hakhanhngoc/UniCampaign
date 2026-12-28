package com.unitel.unicampaign.domain.charging;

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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Kết nối CGGW (Charging Gateway) — web service SOAP {@code processCharging} cộng / trừ tài khoản thuê bao trên OCS.
 * Một cấu hình cho cả hệ thống (Super Admin, kiểm tra quyền ở controller); mật khẩu lưu mã hoá, không trả ra ngoài.
 * <p>
 * "Kiểm tra kết nối" gọi {@code ProcessAuthen} (không đổi số dư). "Cộng thử" gọi {@code processCharging} thật cho một
 * số thuê bao — đổi số dư thật, ghi nhật ký thao tác. Bộ máy gửi chiến dịch cộng tài nguyên qua {@link #engineTarget}
 * / {@link #engineCharge} (BalTypeID theo {@link CggwGift}) và chỉ gọi khi cấu hình đang bật.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChargingGatewayService {

    static final String DEFAULT_CMD = "ModifyBalReturnAllBal";
    static final int DEFAULT_TIMEOUT_SECONDS = 10;
    /** AddDays mặc định khi không nhập — theo tài liệu tích hợp CGGW (Super App production dùng 7). */
    public static final int DEFAULT_ADD_DAYS = 7;
    static final int MAX_TIMEOUT_SECONDS = 120;
    static final int MAX_BAL_TYPE_ID = 9999;
    static final long MAX_AMOUNT = 1_000_000_000_000L;
    static final int MAX_ADD_DAYS = 3650;
    static final int CONTENTS_MAX = 200;
    static final String DEFAULT_TEST_CONTENTS = "UniCampaign test";
    private static final Pattern CMD = Pattern.compile("^[A-Za-z0-9_]{1,64}$");
    /** reqTime của processCharging (giờ Lào, như request mẫu 20250428165910). */
    static final DateTimeFormatter REQ_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(Times.ZONE);
    private static final DateTimeFormatter REQ_ID_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(Times.ZONE);

    /** password: null / rỗng = giữ mật khẩu đã lưu (lần lưu đầu bắt buộc nhập). Timeout null = mặc định 10 giây. */
    public record GatewayInput(String url, String username, String password, String providerId, String serviceId,
                               String cmd, Integer connectTimeoutSeconds, Integer readTimeoutSeconds, boolean enabled) {
    }

    public record TestOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant testedAt) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** "Cộng thử": addDays null = {@value #DEFAULT_ADD_DAYS}, contents trống = {@value #DEFAULT_TEST_CONTENTS}. */
    public record ChargeInput(String isdn, Integer balTypeId, Long amount, Integer addDays, String contents) {
    }

    public record ChargeOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant chargedAt,
                                String receiver, String requestId, String returnValue, String errorCode,
                                String description) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    private final ChargingGatewaySettingRepository repo;
    private final SecretCipher cipher;
    private final ChargingGateway gateway;

    // ───────────── Cấu hình ─────────────

    @Transactional(readOnly = true)
    public Optional<ChargingGatewaySetting> find() {
        return repo.findById(ChargingGatewaySetting.SINGLETON_ID);
    }

    /** Đổi URL / tài khoản / providerId / serviceId / lệnh / mật khẩu → xoá kết quả kiểm tra cũ. */
    @Transactional
    public ChargingGatewaySetting save(GatewayInput in, String actor) {
        ChargingGatewaySetting s = repo.findById(ChargingGatewaySetting.SINGLETON_ID).orElse(null);
        boolean creating = s == null;
        List<FieldViolation> errors = new ArrayList<>();

        String url = Texts.trimToNull(in.url());
        if (url == null) {
            errors.add(required("url"));
        } else if (url.length() > 1000 || !SenderNumberService.validHttpUrl(url)) {
            errors.add(new FieldViolation("url", "error.validation.urlInvalid", "URL phải bắt đầu bằng http:// hoặc https://"));
        }
        String username = asciiField(errors, "username", in.username(), 128);
        String providerId = asciiField(errors, "providerId", in.providerId(), 64);
        String serviceId = asciiField(errors, "serviceId", in.serviceId(), 64);
        String cmd = Objects.requireNonNullElse(Texts.trimToNull(in.cmd()), DEFAULT_CMD);
        if (!CMD.matcher(cmd).matches()) {
            errors.add(invalid("cmd"));
        }
        // Mật khẩu không trim — khoảng trắng có thể là một phần mật khẩu
        String newPassword = in.password() == null || in.password().isEmpty() ? null : in.password();
        if (newPassword == null && creating) {
            errors.add(required("password"));
        } else if (newPassword != null) {
            if (newPassword.length() > 256) {
                errors.add(maxLength("password", 256));
            } else if (newPassword.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
                // đi vào phần tử XML của request: ký tự điều khiển không hợp lệ
                errors.add(invalid("password"));
            }
        }
        int connectTimeout = timeout(errors, "connectTimeoutSeconds", in.connectTimeoutSeconds());
        int readTimeout = timeout(errors, "readTimeoutSeconds", in.readTimeoutSeconds());
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        if (creating) {
            s = new ChargingGatewaySetting();
            s.setId(ChargingGatewaySetting.SINGLETON_ID);
        }
        boolean endpointChanged = creating || newPassword != null || !Objects.equals(s.getUrl(), url)
                || !Objects.equals(s.getUsername(), username) || !Objects.equals(s.getProviderId(), providerId)
                || !Objects.equals(s.getServiceId(), serviceId) || !Objects.equals(s.getCmd(), cmd);
        s.setUrl(url);
        s.setUsername(username);
        if (newPassword != null) {
            s.setPasswordEnc(cipher.encrypt(newPassword));
        }
        s.setProviderId(providerId);
        s.setServiceId(serviceId);
        s.setCmd(cmd);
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
        ChargingGatewaySetting saved = repo.save(s);
        log.info("[CGGW] {} {} cấu hình CGGW ({}, providerId={}, cmd={}, {})", actor, creating ? "tạo" : "cập nhật",
                url, providerId, cmd, in.enabled() ? "bật" : "tắt");
        return saved;
    }

    // ───────────── Kiểm tra ─────────────

    /**
     * Gọi {@code ProcessAuthen} theo cấu hình ĐÃ LƯU (không đổi số dư) và lưu kết quả. Không chạy trong transaction vì
     * gọi ra mạng; nếu cấu hình bị sửa trong lúc chờ CGGW thì không ghi kết quả cũ lên cấu hình mới.
     */
    public TestOutcome testConnection(String actor) {
        ChargingGatewaySetting s = repo.findById(ChargingGatewaySetting.SINGLETON_ID)
                .orElseThrow(ChargingGatewayService::notConfigured);
        ChargingGateway.Result r;
        try {
            r = gateway.authenticate(target(s), s.getCmd());
        } catch (IllegalStateException e) {
            r = undecryptable();
        }
        Instant now = Instant.now();
        ChargingGateway.Result result = r;
        repo.findById(ChargingGatewaySetting.SINGLETON_ID)
                .filter(fresh -> Objects.equals(fresh.getUpdatedAt(), s.getUpdatedAt()))
                .ifPresent(fresh -> {
                    fresh.setTestAt(now);
                    fresh.setTestOk(result.ok());
                    fresh.setTestCode(result.code());
                    fresh.setTestDetail(truncate(result.detail(), 500));
                    fresh.setTestLatencyMs(result.latencyMs());
                    repo.save(fresh);
                });
        log.info("[CGGW] {} kiểm tra kết nối CGGW: {} {}", actor, r.code(), r.detail());
        return new TestOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), now);
    }

    /**
     * Gọi {@code processCharging} thật cho một số thuê bao — ĐỔI SỐ DƯ THẬT. Không cần cấu hình đang bật (để thử
     * trước khi bật). Không chạy trong transaction, không ghi DB — nhật ký thao tác ghi lại lần cộng.
     */
    public ChargeOutcome testCharge(ChargeInput in, String actor) {
        ChargingGatewaySetting s = repo.findById(ChargingGatewaySetting.SINGLETON_ID)
                .orElseThrow(ChargingGatewayService::notConfigured);
        List<FieldViolation> errors = new ArrayList<>();
        Optional<String> receiver = IsdnNormalizer.normalize(in.isdn());
        if (receiver.isEmpty()) {
            String raw = in.isdn() == null ? "" : in.isdn().trim();
            errors.add(new FieldViolation("isdn", "error.validation.isdn", "Số thuê bao không hợp lệ: " + raw, raw));
        }
        if (in.balTypeId() == null) {
            errors.add(required("balTypeId"));
        } else if (in.balTypeId() < 1 || in.balTypeId() > MAX_BAL_TYPE_ID) {
            errors.add(range("balTypeId", 1, MAX_BAL_TYPE_ID));
        }
        if (in.amount() == null) {
            errors.add(required("amount"));
        } else if (in.amount() < 1 || in.amount() > MAX_AMOUNT) {
            errors.add(range("amount", 1, MAX_AMOUNT));
        }
        int addDays = Objects.requireNonNullElse(in.addDays(), DEFAULT_ADD_DAYS);
        if (addDays < 0 || addDays > MAX_ADD_DAYS) {
            errors.add(range("addDays", 0, MAX_ADD_DAYS));
        }
        String contents = Objects.requireNonNullElse(Texts.trimToNull(in.contents()), DEFAULT_TEST_CONTENTS);
        if (contents.length() > CONTENTS_MAX) {
            errors.add(maxLength("contents", CONTENTS_MAX));
        } else if (contents.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
            errors.add(invalid("contents"));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        Instant now = Instant.now();
        String msisdn = receiver.get();
        String requestId = msisdn + "_" + REQ_ID_TIME.format(now);
        ChargingGateway.Charge charge = new ChargingGateway.Charge(msisdn, Long.toString(in.amount()), s.getCmd(),
                in.balTypeId(), addDays, contents, requestId, REQ_TIME.format(now));
        ChargingGateway.Result r;
        try {
            r = gateway.charge(target(s), charge);
        } catch (IllegalStateException e) {
            r = undecryptable();
        }
        log.info("[CGGW] {} cộng thử {} BalTypeID={} AddDays={} cho {} (requestId={}): {} {}", actor, in.amount(),
                in.balTypeId(), addDays, IsdnNormalizer.mask(msisdn), requestId, r.code(), r.detail());
        return new ChargeOutcome(r.code(), truncate(r.detail(), 500), r.latencyMs(), now, msisdn, requestId,
                r.returnValue(), r.errorCode(), r.description());
    }

    // ───────────── Bộ máy gửi chiến dịch ─────────────

    /** Đích CGGW cho bộ máy gửi: {@code problem} khác null = không gọi được (chưa cấu hình, đang tắt, lỗi mật khẩu). */
    public record EngineTarget(ChargingGateway.Target target, String cmd, String problem) {

        public boolean ok() {
            return problem == null;
        }
    }

    /** Đọc cấu hình đã lưu cho một lượt gửi của bộ máy (không gọi ra mạng). */
    public EngineTarget engineTarget() {
        ChargingGatewaySetting s = repo.findById(ChargingGatewaySetting.SINGLETON_ID).orElse(null);
        if (s == null) {
            return new EngineTarget(null, null, "Chưa cấu hình kết nối CGGW (Cấu hình gửi tin → Dịch vụ viễn thông)");
        }
        if (!s.isEnabled()) {
            return new EngineTarget(null, null, "Kết nối CGGW đang tắt (Cho phép engine gọi CGGW)");
        }
        try {
            return new EngineTarget(target(s), s.getCmd(), null);
        } catch (IllegalStateException e) {
            return new EngineTarget(null, null, undecryptable().detail());
        }
    }

    /**
     * Một lượt {@code processCharging} của chiến dịch — ĐỔI SỐ DƯ THẬT. Không chạy trong transaction (gọi ra mạng).
     * {@code reqTime} = {@code now} theo giờ Lào.
     */
    public ChargingGateway.Result engineCharge(EngineTarget t, String msisdn, int balTypeId, long amount, int addDays,
                                               String contents, String requestId, Instant now) {
        ChargingGateway.Charge charge = new ChargingGateway.Charge(msisdn, Long.toString(amount), t.cmd(), balTypeId,
                addDays, truncate(contents, CONTENTS_MAX), requestId, REQ_TIME.format(now));
        return gateway.charge(t.target(), charge);
    }

    /** @throws IllegalStateException khi không giải mã được mật khẩu (khoá bí mật đã đổi) */
    private ChargingGateway.Target target(ChargingGatewaySetting s) {
        return new ChargingGateway.Target(s.getUrl(), s.getUsername(), cipher.decrypt(s.getPasswordEnc()),
                s.getProviderId(), s.getServiceId(), Duration.ofSeconds(s.getConnectTimeoutSeconds()),
                Duration.ofSeconds(s.getReadTimeoutSeconds()));
    }

    private static ChargingGateway.Result undecryptable() {
        return new ChargingGateway.Result(ConnectionTestCode.ERROR, "Không giải mã được mật khẩu đã lưu — nhập lại mật khẩu",
                null, null, null, null);
    }

    // ───────────── Tiện ích kiểm tra ─────────────

    /** Bắt buộc, ≤ max, chỉ ASCII in được (đi vào phần tử XML của request). */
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
            errors.add(range(field, 1, MAX_TIMEOUT_SECONDS));
        }
        return v;
    }

    private static UniCampaignException notConfigured() {
        return UniCampaignException.validation(List.of(new FieldViolation("url",
                "error.validation.chargingNotConfigured", "Chưa cấu hình kết nối CGGW")));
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

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
