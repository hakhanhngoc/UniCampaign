package com.unitel.unicampaign.infra.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignDispatcher;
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
 * Chạy bộ máy gửi tin chiến dịch ({@link CampaignDispatcher}) mỗi 5 giây: lập danh sách gửi cho chiến dịch vừa chạy,
 * rồi gửi các tin tới hạn cho tới khi hết. Luồng riêng (không phải {@code @Scheduled}): một lượt gửi có thể kéo dài
 * (mỗi tin một lần gọi gateway, giữ TPS), trong khi bộ lập lịch mặc định của Spring chỉ có một luồng cho mọi job
 * (vòng đời chiến dịch, dọn token…). Không khai báo Executor bean — Spring Boot sẽ bỏ {@code applicationTaskExecutor}.
 * Bỏ qua khi DB chưa sẵn sàng; lỗi chỉ log (lượt sau chạy lại).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CampaignDispatchJob {

    /** Số lượt lấy tin liên tiếp tối đa trong một nhịp, để nhịp sau còn lập danh sách cho chiến dịch mới. */
    static final int MAX_ROUNDS = 200;

    private final CampaignDispatcher dispatcher;
    private final DatabaseBootstrap bootstrap;
    private ScheduledExecutorService exec;
    private volatile boolean recovered;

    @PostConstruct
    void start() {
        log.info("[DISPATCH] bộ máy gửi tin chiến dịch: chế độ {}", dispatcher.mode());
        if (dispatcher.mode() == CampaignDispatcher.Mode.OFF) {
            return;
        }
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "campaign-dispatch");
            t.setDaemon(true);
            return t;
        });
        exec.scheduleWithFixedDelay(this::tick, 50, 5, TimeUnit.SECONDS);
    }

    void tick() {
        if (!bootstrap.isMigrated()) {
            return;
        }
        try {
            if (!recovered) {
                int n = dispatcher.recoverInterrupted(Instant.now());
                recovered = true;
                if (n > 0) {
                    log.warn("[DISPATCH] {} tin đang gửi dở khi BE dừng → FAILED (không gửi lại)", n);
                }
            }
            dispatcher.planDue(Instant.now());
            for (int i = 0; i < MAX_ROUNDS && !Thread.currentThread().isInterrupted(); i++) {
                if (dispatcher.dispatchDue(Instant.now()) == 0) {
                    break;
                }
            }
        } catch (Exception e) {
            log.warn("[DISPATCH] lượt gửi lỗi: {}", e.toString());
        }
    }

    @PreDestroy
    void stop() {
        if (exec != null) {
            exec.shutdownNow();
        }
    }
}
