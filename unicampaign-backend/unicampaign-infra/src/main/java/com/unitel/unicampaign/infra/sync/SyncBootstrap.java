package com.unitel.unicampaign.infra.sync;

import com.unitel.unicampaign.domain.sync.SyncEngine;
import com.unitel.unicampaign.domain.sync.SyncScheduler;
import com.unitel.unicampaign.infra.bootstrap.DatabaseReadyEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Khi DB sẵn sàng (sau Flyway): đóng các lần chạy RUNNING bị bỏ dở từ lần khởi động trước, rồi đăng ký lịch cron.
 * Như BOC DatabaseBootstrap.bootstrapSyncScheduler — treo vào DatabaseReadyEvent để BE vẫn khởi động khi DB chết;
 * lỗi chỉ log (A++).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SyncBootstrap {

    private final SyncEngine engine;
    private final SyncScheduler scheduler;

    @EventListener(DatabaseReadyEvent.class)
    public void onDatabaseReady() {
        try {
            engine.abandonStuckRuns();
        } catch (Exception e) {
            log.warn("[A++] đóng lần chạy đồng bộ bị bỏ dở lỗi: {}", e.getMessage());
        }
        try {
            scheduler.bootstrap();
        } catch (Exception e) {
            log.warn("[A++] đăng ký lịch đồng bộ lỗi: {} — sẽ thử lại khi BE khởi động lại", e.getMessage());
        }
    }
}
