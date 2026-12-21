package com.unitel.unicampaign.infra.mail;

import com.unitel.unicampaign.domain.mail.CampaignMailAlerts;
import com.unitel.unicampaign.infra.bootstrap.DatabaseBootstrap;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Email cảnh báo chiến dịch ({@link CampaignMailAlerts}) mỗi phút: gom tin gửi lỗi mới thành thư, rồi gửi các thư tới
 * hạn. Luồng riêng (không phải {@code @Scheduled}): máy chủ SMTP chậm có thể giữ mỗi thư tới vài chục giây, trong khi bộ
 * lập lịch mặc định của Spring chỉ có một luồng cho mọi job. Không khai báo Executor bean — Spring Boot sẽ bỏ
 * {@code applicationTaskExecutor}. Bỏ qua khi DB chưa sẵn sàng; lỗi chỉ log (lượt sau chạy lại).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MailAlertJob {

    private final CampaignMailAlerts alerts;
    private final DatabaseBootstrap bootstrap;
    private ScheduledExecutorService exec;

    @PostConstruct
    void start() {
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "campaign-mail");
            t.setDaemon(true);
            return t;
        });
        exec.scheduleWithFixedDelay(this::tick, 70, 60, TimeUnit.SECONDS);
    }

    void tick() {
        if (!bootstrap.isMigrated()) {
            return;
        }
        try {
            alerts.collectFailures(Instant.now());
            alerts.deliverDue(Instant.now());
        } catch (Exception e) {
            log.warn("[MAIL] lượt gửi email cảnh báo lỗi: {}", e.toString());
        }
    }

    @PreDestroy
    void stop() {
        if (exec != null) {
            exec.shutdownNow();
        }
    }
}
