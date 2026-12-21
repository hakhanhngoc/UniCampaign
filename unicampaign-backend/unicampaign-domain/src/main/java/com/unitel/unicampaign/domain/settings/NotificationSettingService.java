package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Cấu hình gửi tin chung (retry, hoàn tài nguyên, khung giờ không gửi, ngôn ngữ mặc định) và trần số khách hàng của
 * chiến dịch Thử nghiệm (V27).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationSettingService {

    static final int MAX_RETRY = 10;
    static final int MAX_INTERVAL_MINUTES = 1440;
    /** Trần mặc định số khách hàng của chiến dịch Thử nghiệm (= số gán cứng trước V27). */
    public static final int DEFAULT_TEST_MODE_MAX_CUSTOMERS = 1000;
    /** Giới hạn trên của chính trần đó: Thử nghiệm là nhóm nhỏ, không thay cho chiến dịch Chính thức. */
    static final int MAX_TEST_MODE_MAX_CUSTOMERS = 1_000_000;
    private static final Pattern HH_MM = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");

    private final NotificationSettingRepository repo;

    @Transactional(readOnly = true)
    public NotificationSetting get() {
        return repo.findById(NotificationSetting.SINGLETON_ID).orElseGet(NotificationSettingService::defaults);
    }

    /** Trần hiện hành của {@code testLimit} (chiến dịch Thử nghiệm). */
    @Transactional(readOnly = true)
    public int testModeMaxCustomers() {
        return get().getTestModeMaxCustomers();
    }

    /** {@code testModeMaxCustomers} null = giữ giá trị đang lưu (client cũ không gửi trường này). */
    @Transactional
    public NotificationSetting update(int retryMaxAttempts, int retryIntervalMinutes, boolean refundOnFailure,
                                      boolean silentHoursEnabled, String silentFrom, String silentTo,
                                      Language defaultLanguage, Integer testModeMaxCustomers, String actor) {
        validate(retryMaxAttempts, retryIntervalMinutes, silentFrom, silentTo, testModeMaxCustomers);
        NotificationSetting s = repo.findById(NotificationSetting.SINGLETON_ID).orElseGet(NotificationSettingService::defaults);
        if (testModeMaxCustomers != null) {
            s.setTestModeMaxCustomers(testModeMaxCustomers);
        }
        s.setRetryMaxAttempts(retryMaxAttempts);
        s.setRetryIntervalMinutes(retryIntervalMinutes);
        s.setRefundOnFailure(refundOnFailure);
        s.setSilentHoursEnabled(silentHoursEnabled);
        s.setSilentFrom(silentFrom);
        s.setSilentTo(silentTo);
        s.setDefaultLanguage(defaultLanguage);
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        NotificationSetting saved = repo.save(s);
        log.info("[SETTINGS] {} cập nhật cấu hình gửi tin (retry {}x/{}', silent {}–{} {}, thử nghiệm tối đa {} KH)", actor,
                retryMaxAttempts, retryIntervalMinutes, silentFrom, silentTo, silentHoursEnabled ? "bật" : "tắt",
                saved.getTestModeMaxCustomers());
        return saved;
    }

    static void validate(int retryMaxAttempts, int retryIntervalMinutes, String silentFrom, String silentTo) {
        validate(retryMaxAttempts, retryIntervalMinutes, silentFrom, silentTo, null);
    }

    static void validate(int retryMaxAttempts, int retryIntervalMinutes, String silentFrom, String silentTo,
                         Integer testModeMaxCustomers) {
        List<FieldViolation> errors = new ArrayList<>();
        if (testModeMaxCustomers != null
                && (testModeMaxCustomers < 1 || testModeMaxCustomers > MAX_TEST_MODE_MAX_CUSTOMERS)) {
            errors.add(new FieldViolation("testModeMaxCustomers", "error.validation.range",
                    "Phải trong khoảng 1–" + MAX_TEST_MODE_MAX_CUSTOMERS, 1, MAX_TEST_MODE_MAX_CUSTOMERS));
        }
        if (retryMaxAttempts < 0 || retryMaxAttempts > MAX_RETRY) {
            errors.add(new FieldViolation("retryMaxAttempts", "error.validation.range",
                    "Phải trong khoảng 0–" + MAX_RETRY, 0, MAX_RETRY));
        }
        if (retryIntervalMinutes < 1 || retryIntervalMinutes > MAX_INTERVAL_MINUTES) {
            errors.add(new FieldViolation("retryIntervalMinutes", "error.validation.range",
                    "Phải trong khoảng 1–" + MAX_INTERVAL_MINUTES, 1, MAX_INTERVAL_MINUTES));
        }
        checkTime(errors, "silentFrom", silentFrom);
        checkTime(errors, "silentTo", silentTo);
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
    }

    private static void checkTime(List<FieldViolation> errors, String field, String value) {
        if (value == null || !HH_MM.matcher(value).matches()) {
            errors.add(new FieldViolation(field, "error.validation.timeFormat", "Giờ phải có dạng HH:mm"));
            return;
        }
        try {
            LocalTime.parse(value);
        } catch (DateTimeParseException e) {
            errors.add(new FieldViolation(field, "error.validation.timeFormat", "Giờ phải có dạng HH:mm"));
        }
    }

    /** Phòng khi dòng seed bị xoá tay: trả mặc định giống V3 (lần lưu đầu sẽ tạo lại dòng ID=1). */
    static NotificationSetting defaults() {
        NotificationSetting s = new NotificationSetting();
        s.setId(NotificationSetting.SINGLETON_ID);
        s.setRetryMaxAttempts(3);
        s.setRetryIntervalMinutes(30);
        s.setRefundOnFailure(true);
        s.setSilentHoursEnabled(true);
        s.setSilentFrom("21:00");
        s.setSilentTo("07:00");
        s.setDefaultLanguage(Language.LO);
        s.setTestModeMaxCustomers(DEFAULT_TEST_MODE_MAX_CUSTOMERS);
        return s;
    }
}
