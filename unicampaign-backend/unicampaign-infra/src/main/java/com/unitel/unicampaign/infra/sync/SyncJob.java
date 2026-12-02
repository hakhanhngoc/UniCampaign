package com.unitel.unicampaign.infra.sync;

import com.unitel.unicampaign.domain.sync.SyncEngine;
import lombok.extern.slf4j.Slf4j;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Quartz job: chạy một tiến trình đồng bộ khi tới lịch (đồng bộ, trong luồng Quartz). Quartz tạo job bằng
 * constructor không tham số rồi SpringBeanJobFactory tiêm phụ thuộc qua setter — không dùng constructor injection.
 * {@code @DisallowConcurrentExecution}: lần kích hoạt mới của cùng tiến trình chờ lần trước xong (BOC không có).
 */
@Slf4j
@DisallowConcurrentExecution
public class SyncJob implements Job {

    public static final String PROCESS_ID = "processId";

    private SyncEngine engine;

    @Autowired
    public void setEngine(SyncEngine engine) {
        this.engine = engine;
    }

    @Override
    public void execute(JobExecutionContext context) {
        long processId = context.getMergedJobDataMap().getLong(PROCESS_ID);
        log.info("[SYNC] tới lịch tiến trình #{}", processId);
        engine.runScheduled(processId);
    }
}
