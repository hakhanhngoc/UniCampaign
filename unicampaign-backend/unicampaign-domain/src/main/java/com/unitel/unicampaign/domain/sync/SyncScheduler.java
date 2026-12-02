package com.unitel.unicampaign.domain.sync;

import java.time.Instant;
import java.util.List;

/**
 * Port lịch chạy tiến trình đồng bộ — cài đặt bằng Quartz ở unicampaign-infra ({@code QuartzSyncScheduler}), để
 * domain không phụ thuộc Quartz. Cron theo cú pháp Quartz (giây phút giờ ngày tháng thứ [năm]), giờ Lào.
 */
public interface SyncScheduler {

    /** Đăng ký lịch cho mọi tiến trình đang bật — gọi khi DB sẵn sàng (DatabaseReadyEvent). */
    void bootstrap();

    /** Đăng ký lại lịch của tiến trình; tắt / lưu trữ / không có cron → chỉ gỡ lịch cũ. */
    void register(SyncProcess process);

    void unregister(Long processId);

    boolean isRegistered(Long processId);

    /** Kiểm tra cron + N lần chạy tới, dùng đúng bộ phân tích của lịch thật để xem trước khớp lúc chạy. */
    CronPreview preview(String expression, int count);

    record CronPreview(boolean valid, String message, List<Instant> nextRuns) {
    }
}
