package com.unitel.unicampaign.infra.campaign;

import com.unitel.unicampaign.domain.subscriber.SubscriberStateService;
import com.unitel.unicampaign.infra.bootstrap.DatabaseBootstrap;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Cập nhật trạng thái khách hàng (V33: lịch sử chạy + đạt / chưa đạt mục tiêu) theo chu kỳ
 * {@code unicampaign.subscriber-state.interval} (mặc định 30 phút). Luồng riêng, không dùng {@code @Scheduled}: một vòng
 * có thể lâu (chiến dịch hàng triệu số) và bộ lập lịch mặc định chỉ một luồng, sẽ chặn job vòng đời chiến dịch.
 * Bỏ qua khi DB chưa sẵn sàng; lỗi chỉ log (vòng sau chạy lại).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SubscriberStateJob {

    private final SubscriberStateService service;
    private final DatabaseBootstrap bootstrap;

    @Value("${unicampaign.subscriber-state.enabled:true}")
    private boolean enabled;

    @Value("${unicampaign.subscriber-state.interval:PT30M}")
    private Duration interval;

    private ScheduledExecutorService exec;

    @PostConstruct
    void start() {
        if (!enabled) {
            log.info("[SUBSCRIBER-STATE] tắt (unicampaign.subscriber-state.enabled=false)");
            return;
        }
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "subscriber-state");
            t.setDaemon(true);
            return t;
        });
        long every = Math.max(60, interval.toSeconds());
        exec.scheduleWithFixedDelay(this::tick, 120, every, TimeUnit.SECONDS);
        log.info("[SUBSCRIBER-STATE] cập nhật trạng thái khách hàng mỗi {} giây", every);
    }

    void tick() {
        if (!bootstrap.isMigrated()) {
            return;
        }
        try {
            service.refresh(Instant.now());
        } catch (Exception e) {
            log.warn("[SUBSCRIBER-STATE] vòng cập nhật lỗi: {}", e.toString());
        }
    }

    @PreDestroy
    void stop() {
        if (exec != null) {
            exec.shutdownNow();
        }
    }
}
