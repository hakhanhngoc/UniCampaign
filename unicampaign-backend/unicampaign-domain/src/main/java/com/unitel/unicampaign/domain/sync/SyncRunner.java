package com.unitel.unicampaign.domain.sync;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Chạy nền lần chạy thủ công (BOC SyncAsyncRunner): API mở lần chạy RUNNING rồi trả về ngay, FE theo dõi qua
 * {@code GET /admin/sync/history/{id}}. Pool riêng thay vì {@code @Async}: khai báo thêm một Executor bean sẽ làm
 * Spring Boot bỏ {@code applicationTaskExecutor} mà AuditWriter đang dùng. Lần chạy theo lịch chạy trong luồng Quartz.
 */
@Component
@Slf4j
public class SyncRunner {

    private final SyncEngine engine;
    private final ThreadPoolExecutor pool;

    public SyncRunner(SyncEngine engine) {
        this.engine = engine;
        AtomicInteger seq = new AtomicInteger();
        this.pool = new ThreadPoolExecutor(2, 4, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(50), r -> {
            Thread t = new Thread(r, "sync-run-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public void submit(long historyId) {
        try {
            pool.execute(() -> {
                try {
                    engine.continueRun(historyId);
                } catch (Exception e) {
                    log.error("[SYNC] lần chạy #{} lỗi ngoài dự kiến", historyId, e);
                }
            });
        } catch (RejectedExecutionException e) {
            engine.failRun(historyId, "Hàng đợi đồng bộ đã đầy — thử chạy lại sau");
        }
    }

    @PreDestroy
    void shutdown() {
        pool.shutdown();
    }
}
