package com.unitel.unicampaign.infra.audit;

import com.unitel.unicampaign.infra.bootstrap.DatabaseBootstrap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Xoá nhật ký gọi hệ thống ngoài cũ hơn {@code retention-days} ngày — 03:40 hằng ngày giờ Lào, mỗi lần tối đa
 * {@value #CHUNK} dòng một lệnh để không khoá bảng lâu. Bỏ qua khi DB chưa sẵn sàng.
 */
@Component
@Slf4j
public class ExternalCallCleanupJob {

    static final int CHUNK = 5000;

    private final JdbcTemplate jdbc;
    private final DatabaseBootstrap bootstrap;
    private final int retentionDays;

    public ExternalCallCleanupJob(JdbcTemplate jdbc, DatabaseBootstrap bootstrap,
                                  @Value("${unicampaign.audit.external-log.retention-days:7}") int retentionDays) {
        this.jdbc = jdbc;
        this.bootstrap = bootstrap;
        this.retentionDays = Math.max(1, retentionDays);
    }

    @Scheduled(cron = "0 40 3 * * *", zone = "Asia/Vientiane")
    public void purge() {
        if (!bootstrap.isMigrated()) {
            return;
        }
        OffsetDateTime before = OffsetDateTime.ofInstant(Instant.now().minus(Duration.ofDays(retentionDays)), ZoneOffset.UTC);
        long total = 0;
        try {
            int n;
            do {
                n = jdbc.update("DELETE FROM LADS_EXTERNAL_CALL WHERE ID IN "
                        + "(SELECT ID FROM LADS_EXTERNAL_CALL WHERE STARTED_AT < ? LIMIT " + CHUNK + ")", before);
                total += n;
            } while (n == CHUNK);
            if (total > 0) {
                log.info("[EXT-LOG] Đã xoá {} nhật ký gọi ngoài cũ hơn {} ngày", total, retentionDays);
            }
        } catch (RuntimeException e) {
            log.warn("[EXT-LOG] Dọn nhật ký gọi ngoài thất bại (đã xoá {}): {}", total, e.getMessage());
        }
    }
}
