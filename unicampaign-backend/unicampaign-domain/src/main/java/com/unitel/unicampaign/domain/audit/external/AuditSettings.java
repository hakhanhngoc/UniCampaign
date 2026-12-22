package com.unitel.unicampaign.domain.audit.external;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Chế độ nhật ký đang chạy — đọc một lần lúc khởi động từ {@code unicampaign.audit.mode}. */
@Component
@Slf4j
public class AuditSettings {

    private final AuditMode mode;

    public AuditSettings(@Value("${unicampaign.audit.mode:PROD}") String mode) {
        this.mode = AuditMode.parse(mode);
        log.info("[AUDIT] Chế độ nhật ký: {}{}", this.mode,
                this.mode == AuditMode.DEV ? " — API trả chi tiết JSON và request / response nguyên văn với hệ thống ngoài" : "");
    }

    public AuditMode mode() {
        return mode;
    }

    public boolean isDev() {
        return mode == AuditMode.DEV;
    }
}
