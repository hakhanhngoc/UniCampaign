package com.unitel.unicampaign.infra.sync;

import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.sync.SyncProcess;
import com.unitel.unicampaign.domain.sync.SyncProcessRepository;
import com.unitel.unicampaign.domain.sync.SyncScheduler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.CronExpression;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.springframework.stereotype.Component;

import java.text.ParseException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * Lịch cron của tiến trình đồng bộ bằng Quartz (RAM store) — chuyển từ BOC SyncSchedulerImpl. Khác BOC: cron chạy
 * theo giờ Lào ({@link Times#ZONE}) thay vì múi giờ của JVM (container Docker mặc định UTC → "9 giờ" thành 16:00
 * giờ Lào); xem trước cron dùng cùng múi giờ.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class QuartzSyncScheduler implements SyncScheduler {

    static final String GROUP = "unicampaign-sync";
    private static final TimeZone ZONE = TimeZone.getTimeZone(Times.ZONE);

    private final Scheduler scheduler;
    private final SyncProcessRepository processRepo;

    @Override
    public void bootstrap() {
        int n = 0;
        for (SyncProcess p : processRepo.findByArchivedFalseAndEnabledTrue()) {
            if (p.isScheduled()) {
                try {
                    schedule(p);
                    n++;
                } catch (Exception e) {
                    log.warn("[SYNC] không đăng ký được lịch tiến trình #{} ('{}'): {}", p.getId(), p.getScheduleCron(),
                            e.getMessage());
                }
            }
        }
        log.info("[SYNC] đã đăng ký lịch cho {} tiến trình đồng bộ", n);
    }

    @Override
    public void register(SyncProcess p) {
        try {
            unschedule(p.getId());
            if (p.isScheduled()) {
                schedule(p);
            }
        } catch (Exception e) {
            log.warn("[SYNC] đăng ký lịch tiến trình #{} lỗi: {}", p.getId(), e.getMessage());
        }
    }

    @Override
    public void unregister(Long processId) {
        try {
            unschedule(processId);
        } catch (SchedulerException e) {
            log.warn("[SYNC] gỡ lịch tiến trình #{} lỗi: {}", processId, e.getMessage());
        }
    }

    @Override
    public boolean isRegistered(Long processId) {
        try {
            return scheduler.checkExists(jobKey(processId));
        } catch (SchedulerException e) {
            return false;
        }
    }

    @Override
    public CronPreview preview(String expression, int count) {
        if (expression == null || expression.isBlank()) {
            return new CronPreview(false, "Biểu thức cron rỗng", List.of());
        }
        try {
            CronExpression cron = new CronExpression(expression.trim());
            cron.setTimeZone(ZONE);
            List<Instant> next = new ArrayList<>(count);
            Date cursor = new Date();
            for (int i = 0; i < count; i++) {
                Date d = cron.getNextValidTimeAfter(cursor);
                if (d == null) {
                    break;
                }
                next.add(d.toInstant());
                cursor = d;
            }
            if (next.isEmpty()) {
                return new CronPreview(false, "Biểu thức cron không có lần chạy nào trong tương lai", List.of());
            }
            return new CronPreview(true, "OK", next);
        } catch (ParseException e) {
            return new CronPreview(false, e.getMessage(), List.of());
        }
    }

    private void schedule(SyncProcess p) throws SchedulerException {
        JobDetail job = JobBuilder.newJob(SyncJob.class)
                .withIdentity(jobKey(p.getId()))
                .usingJobData(SyncJob.PROCESS_ID, p.getId())
                .build();
        Trigger trigger = TriggerBuilder.newTrigger()
                .withIdentity(new TriggerKey("sync-trigger-" + p.getId(), GROUP))
                .forJob(job)
                .withSchedule(CronScheduleBuilder.cronSchedule(p.getScheduleCron().trim())
                        .inTimeZone(ZONE)
                        .withMisfireHandlingInstructionDoNothing())
                .build();
        scheduler.scheduleJob(job, trigger);
        log.info("[SYNC] đăng ký lịch tiến trình #{} '{}' cron '{}' (giờ Lào)", p.getId(), p.getName(), p.getScheduleCron());
    }

    private void unschedule(Long processId) throws SchedulerException {
        JobKey key = jobKey(processId);
        if (scheduler.checkExists(key)) {
            scheduler.deleteJob(key);
            log.info("[SYNC] gỡ lịch tiến trình #{}", processId);
        }
    }

    private static JobKey jobKey(Long processId) {
        return new JobKey("sync-" + processId, GROUP);
    }
}
