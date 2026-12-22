package com.unitel.unicampaign.domain.audience;

import com.unitel.unicampaign.domain.audience.Audience.Column;
import com.unitel.unicampaign.domain.audience.Audience.DataType;
import com.unitel.unicampaign.domain.audience.Audience.Request;
import com.unitel.unicampaign.domain.audience.Audience.VerifyResult;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Nguồn tệp khách hàng BCCS3 Audience API ("Tài liệu API tích hợp", người dùng chọn thêm nguồn 22/12/2026).
 * <ul>
 *   <li>Kết nối: một cấu hình cho cả hệ thống (Super Admin, kiểm quyền ở controller); API key lưu mã hoá, không trả ra
 *       ngoài. "Kiểm tra kết nối" = {@code GET /catalog/tables} theo cấu hình đã lưu.</li>
 *   <li>Màn tạo tệp: danh sách bảng, cột (kiểu đã chuẩn hoá), verify. Kiểm cục bộ trước ({@link AudienceRequests}) rồi
 *       mới hỏi service.</li>
 * </ul>
 * Lỗi gọi service: chưa cấu hình / đang tắt → 400 BCCS3_NOT_CONFIGURED; service từ chối request → 400 VALIDATION_ERROR
 * (field {@code request}); API key sai, mất kết nối, service lỗi → 503 BCCS3_UNAVAILABLE. Các hàm gọi ra mạng không chạy
 * trong transaction.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class Bccs3SourceService {

    static final int DEFAULT_TIMEOUT_SECONDS = 10;
    static final int MAX_TIMEOUT_SECONDS = 120;
    static final int DEFAULT_STREAM_IDLE_SECONDS = 120;
    static final int MAX_STREAM_IDLE_SECONDS = 3600;
    static final int API_KEY_MAX = 256;

    /** apiKey: null / rỗng = giữ giá trị đã lưu (lần lưu đầu bắt buộc). Timeout null = mặc định. */
    public record SourceInput(String baseUrl, String apiKey, Integer connectTimeoutSeconds, Integer readTimeoutSeconds,
                              Integer streamIdleSeconds, boolean enabled) {
    }

    public record TestOutcome(ConnectionTestCode code, String detail, Long latencyMs, Instant testedAt) {

        public boolean ok() {
            return code == ConnectionTestCode.OK;
        }
    }

    /** configured: đã lưu cấu hình; enabled: đang bật — tạo tệp được khi cả hai đúng. */
    public record Availability(boolean configured, boolean enabled) {
    }

    private final Bccs3SourceSettingRepository repo;
    private final SecretCipher cipher;
    private final Bccs3Gateway gateway;

    // ───────────── Cấu hình ─────────────

    @Transactional(readOnly = true)
    public Optional<Bccs3SourceSetting> find() {
        return repo.findById(Bccs3SourceSetting.SINGLETON_ID);
    }

    @Transactional(readOnly = true)
    public Availability availability() {
        return find().map(s -> new Availability(true, s.isEnabled())).orElse(new Availability(false, false));
    }

    /** Đổi địa chỉ / API key → xoá kết quả kiểm tra cũ. */
    @Transactional
    public Bccs3SourceSetting save(SourceInput in, String actor) {
        Bccs3SourceSetting s = repo.findById(Bccs3SourceSetting.SINGLETON_ID).orElse(null);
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
        String newKey = in.apiKey() == null || in.apiKey().isEmpty() ? null : in.apiKey();
        if (newKey == null) {
            if (creating) {
                errors.add(required("apiKey"));
            }
        } else if (newKey.length() > API_KEY_MAX) {
            errors.add(new FieldViolation("apiKey", "error.validation.maxLength", "Tối đa " + API_KEY_MAX + " ký tự", API_KEY_MAX));
        } else if (!newKey.chars().allMatch(c -> c > 0x20 && c < 0x7F)) {
            // giá trị header HTTP: chỉ ASCII in được, không khoảng trắng
            errors.add(invalid("apiKey"));
        }
        int connectTimeout = range(errors, "connectTimeoutSeconds", in.connectTimeoutSeconds(), DEFAULT_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS);
        int readTimeout = range(errors, "readTimeoutSeconds", in.readTimeoutSeconds(), DEFAULT_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS);
        int streamIdle = range(errors, "streamIdleSeconds", in.streamIdleSeconds(), DEFAULT_STREAM_IDLE_SECONDS, MAX_STREAM_IDLE_SECONDS);
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }

        if (creating) {
            s = new Bccs3SourceSetting();
            s.setId(Bccs3SourceSetting.SINGLETON_ID);
        }
        boolean endpointChanged = creating || newKey != null || !Objects.equals(s.getBaseUrl(), baseUrl);
        s.setBaseUrl(baseUrl);
        if (newKey != null) {
            s.setApiKeyEnc(cipher.encrypt(newKey));
        }
        s.setConnectTimeoutSeconds(connectTimeout);
        s.setReadTimeoutSeconds(readTimeout);
        s.setStreamIdleSeconds(streamIdle);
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
        Bccs3SourceSetting saved = repo.save(s);
        log.info("[BCCS3] {} {} cấu hình BCCS3 Audience ({}, {})", actor, creating ? "tạo" : "cập nhật", baseUrl,
                in.enabled() ? "bật" : "tắt");
        return saved;
    }

    /**
     * Gọi {@code GET /catalog/tables} theo cấu hình ĐÃ LƯU (bật hay tắt đều kiểm được) và lưu kết quả. Cấu hình bị sửa
     * trong lúc chờ thì không ghi kết quả cũ lên cấu hình mới.
     */
    public TestOutcome testConnection(String actor) {
        Bccs3SourceSetting s = repo.findById(Bccs3SourceSetting.SINGLETON_ID).orElseThrow(Bccs3SourceService::notConfigured);
        long start = System.nanoTime();
        ConnectionTestCode code;
        String detail;
        try {
            List<String> tables = gateway.tables(target(s));
            code = ConnectionTestCode.OK;
            detail = "Đọc được danh sách bảng: " + tables.size() + " bảng";
        } catch (IllegalStateException e) {
            code = ConnectionTestCode.ERROR;
            detail = "Không giải mã được API key đã lưu — nhập lại";
        } catch (AudienceException e) {
            code = switch (e.kind()) {
                case UNAUTHORIZED -> ConnectionTestCode.AUTH_FAILED;
                case BAD_REQUEST -> ConnectionTestCode.REJECTED;
                case PROTOCOL -> ConnectionTestCode.PROTOCOL_ERROR;
                case TIMEOUT -> ConnectionTestCode.TIMEOUT;
                case UNAVAILABLE -> ConnectionTestCode.ERROR;
            };
            detail = e.getMessage();
        }
        long latency = (System.nanoTime() - start) / 1_000_000;
        Instant now = Instant.now();
        ConnectionTestCode c = code;
        String d = truncate(detail, 500);
        repo.findById(Bccs3SourceSetting.SINGLETON_ID)
                .filter(fresh -> Objects.equals(fresh.getUpdatedAt(), s.getUpdatedAt()))
                .ifPresent(fresh -> {
                    fresh.setTestAt(now);
                    fresh.setTestOk(c == ConnectionTestCode.OK);
                    fresh.setTestCode(c);
                    fresh.setTestDetail(d);
                    fresh.setTestLatencyMs(latency);
                    repo.save(fresh);
                });
        log.info("[BCCS3] {} kiểm tra kết nối BCCS3 Audience: {} {}", actor, c, d);
        return new TestOutcome(c, d, latency, now);
    }

    // ───────────── Màn tạo tệp ─────────────

    public List<String> tables() {
        return call(t -> gateway.tables(t).stream().filter(Objects::nonNull).sorted(String.CASE_INSENSITIVE_ORDER).toList());
    }

    /** Cột của bảng, kiểu dữ liệu đã chuẩn hoá về BOOLEAN / INT / LONG / DOUBLE / DATE / STRING. */
    public List<Column> columns(String table) {
        String tbl = table == null ? null : table.trim();
        if (!AudienceRequests.validTable(tbl)) {
            throw UniCampaignException.validation(List.of(invalid("tableName")));
        }
        return call(t -> gateway.columns(t, tbl).stream()
                .map(c -> new Column(c.name(), DataType.normalize(c.dataType()))).toList());
    }

    /** Kiểm cục bộ (400 nếu sai) rồi hỏi service. */
    public VerifyResult verify(AudienceRequests.RawRequest raw) {
        Request request = AudienceRequests.normalize(raw);
        return call(t -> gateway.verify(t, request));
    }

    /** Dùng khi tạo tệp: request phải hợp lệ cả cục bộ lẫn phía service; trả request đã chuẩn hoá. */
    public Request requireValid(AudienceRequests.RawRequest raw) {
        Request request = AudienceRequests.normalize(raw);
        VerifyResult r = call(t -> gateway.verify(t, request));
        if (!r.valid()) {
            throw rejected(r.message());
        }
        return request;
    }

    /**
     * Cấu hình để nạp tệp nền ({@code AudienceSegmentImporter}). Tắt nguồn sau khi đã tạo tệp vẫn nạp được tệp đang dựng
     * — chỉ chặn tạo tệp mới.
     *
     * @throws AudienceException UNAVAILABLE khi chưa cấu hình hoặc không giải mã được API key
     */
    @Transactional(readOnly = true)
    public Bccs3Gateway.Target streamTarget() {
        Bccs3SourceSetting s = find().orElseThrow(() ->
                new AudienceException(AudienceException.Kind.UNAVAILABLE, "Chưa cấu hình kết nối BCCS3 Audience"));
        try {
            return target(s);
        } catch (IllegalStateException e) {
            throw new AudienceException(AudienceException.Kind.UNAVAILABLE, "Không giải mã được API key BCCS3 đã lưu — nhập lại", e);
        }
    }

    /** Nguồn phải đã cấu hình và đang bật; đổi lỗi gọi service sang lỗi API. */
    <T> T call(Function<Bccs3Gateway.Target, T> action) {
        Bccs3SourceSetting s = find().orElseThrow(Bccs3SourceService::notConfigured);
        if (!s.isEnabled()) {
            throw UniCampaignException.withKey(ErrorCode.BCCS3_NOT_CONFIGURED, "error.BCCS3_NOT_CONFIGURED.disabled",
                    "Nguồn BCCS3 Audience đang tắt");
        }
        Bccs3Gateway.Target target;
        try {
            target = target(s);
        } catch (IllegalStateException e) {
            throw UniCampaignException.withKey(ErrorCode.BCCS3_UNAVAILABLE, "error.BCCS3_UNAVAILABLE.decrypt",
                    "Không giải mã được API key BCCS3 đã lưu — nhập lại API key");
        }
        try {
            return action.apply(target);
        } catch (AudienceException e) {
            log.warn("[BCCS3] lỗi {}: {}", e.kind(), e.getMessage());
            throw toApi(e);
        }
    }

    static UniCampaignException toApi(AudienceException e) {
        String msg = String.valueOf(e.getMessage());
        return switch (e.kind()) {
            case BAD_REQUEST -> rejected(msg);
            case UNAUTHORIZED -> UniCampaignException.withKey(ErrorCode.BCCS3_UNAVAILABLE, "error.BCCS3_UNAVAILABLE.unauthorized",
                    "BCCS3 Audience API từ chối API key");
            case TIMEOUT, UNAVAILABLE, PROTOCOL -> new UniCampaignException(ErrorCode.BCCS3_UNAVAILABLE,
                    "Không gọi được BCCS3 Audience API: " + msg, msg);
        };
    }

    private static UniCampaignException rejected(String message) {
        String m = message == null || message.isBlank() ? "metadata hoặc điều kiện không hợp lệ" : message;
        return UniCampaignException.validation(List.of(new FieldViolation("request", "error.validation.audienceInvalid",
                "BCCS3 từ chối request: " + m, m)));
    }

    /** @throws IllegalStateException khi không giải mã được API key đã lưu (khoá bí mật đã đổi) */
    private Bccs3Gateway.Target target(Bccs3SourceSetting s) {
        return new Bccs3Gateway.Target(s.getBaseUrl(), cipher.decrypt(s.getApiKeyEnc()),
                Duration.ofSeconds(s.getConnectTimeoutSeconds()), Duration.ofSeconds(s.getReadTimeoutSeconds()),
                Duration.ofSeconds(s.getStreamIdleSeconds()));
    }

    // ───────────── Tiện ích ─────────────

    private static String stripTrailingSlashes(String url) {
        String u = url;
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    private static int range(List<FieldViolation> errors, String field, Integer raw, int fallback, int max) {
        int v = Objects.requireNonNullElse(raw, fallback);
        if (v < 1 || v > max) {
            errors.add(new FieldViolation(field, "error.validation.range", "Giá trị phải từ 1 đến " + max, 1, max));
        }
        return v;
    }

    static UniCampaignException notConfigured() {
        return new UniCampaignException(ErrorCode.BCCS3_NOT_CONFIGURED, "Chưa cấu hình kết nối BCCS3 Audience");
    }

    private static FieldViolation invalid(String field) {
        return new FieldViolation(field, "error.validation.invalidValue", "Giá trị không hợp lệ");
    }

    private static FieldViolation required(String field) {
        return new FieldViolation(field, "error.validation.required", "Không được để trống");
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
