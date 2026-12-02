package com.unitel.unicampaign.infra.sync;

import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.sync.SyncProcess;
import com.unitel.unicampaign.domain.sync.SyncProcessRepository;
import com.unitel.unicampaign.domain.sync.SyncScheduler.CronPreview;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.quartz.CronTrigger;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;
import org.quartz.impl.StdSchedulerFactory;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuartzSyncSchedulerTest {

    Scheduler quartz;
    SyncProcessRepository repo = mock(SyncProcessRepository.class);
    QuartzSyncScheduler scheduler;

    @BeforeEach
    void setUp() throws Exception {
        Properties props = new Properties();
        props.setProperty("org.quartz.scheduler.instanceName", "test-" + UUID.randomUUID());
        props.setProperty("org.quartz.threadPool.threadCount", "1");
        props.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
        quartz = new StdSchedulerFactory(props).getScheduler();   // không start: chỉ kiểm đăng ký
        scheduler = new QuartzSyncScheduler(quartz, repo);
    }

    @AfterEach
    void tearDown() throws Exception {
        quartz.shutdown();
    }

    static SyncProcess process(long id, String cron, boolean enabled, boolean archived) {
        SyncProcess p = new SyncProcess();
        p.setId(id);
        p.setName("p" + id);
        p.setScheduleCron(cron);
        p.setEnabled(enabled);
        p.setArchived(archived);
        return p;
    }

    @Test
    @DisplayName("Xem trước cron: '09:00 ngày 03 hàng tháng' tính theo giờ Lào; cron sai → không hợp lệ")
    void preview() {
        CronPreview ok = scheduler.preview("0 0 9 3 * ?", 3);
        assertThat(ok.valid()).isTrue();
        assertThat(ok.nextRuns()).hasSize(3).allSatisfy(t -> {
            ZonedDateTime lao = t.atZone(Times.ZONE);
            assertThat(lao.getDayOfMonth()).isEqualTo(3);
            assertThat(lao.getHour()).isEqualTo(9);
            assertThat(lao.getMinute()).isZero();
        });
        assertThat(scheduler.preview("0 0 25 * * ?", 1).valid()).isFalse();
        assertThat(scheduler.preview("  ", 1).valid()).isFalse();
        assertThat(scheduler.preview("0 0 0 1 1 ? 2000", 1).valid()).isFalse();   // không còn lần chạy nào
    }

    @Test
    @DisplayName("Đăng ký: chỉ tiến trình bật, chưa lưu trữ, có cron; trigger theo giờ Lào; tắt → gỡ lịch")
    void register() throws Exception {
        scheduler.register(process(1, "0 0 9 3 * ?", true, false));
        scheduler.register(process(2, "0 0 9 3 * ?", false, false));
        scheduler.register(process(3, null, true, false));
        scheduler.register(process(4, "0 0 9 3 * ?", true, true));
        assertThat(scheduler.isRegistered(1L)).isTrue();
        assertThat(scheduler.isRegistered(2L)).isFalse();
        assertThat(scheduler.isRegistered(3L)).isFalse();
        assertThat(scheduler.isRegistered(4L)).isFalse();
        CronTrigger t = (CronTrigger) quartz.getTrigger(new TriggerKey("sync-trigger-1", QuartzSyncScheduler.GROUP));
        assertThat(t.getTimeZone().getID()).isEqualTo("Asia/Vientiane");

        scheduler.register(process(1, "0 0 9 3 * ?", false, false));   // tắt
        assertThat(scheduler.isRegistered(1L)).isFalse();
    }

    @Test
    @DisplayName("Khởi động: đăng ký lịch cho mọi tiến trình đang bật; cron hỏng không chặn các tiến trình khác")
    void bootstrap() {
        when(repo.findByArchivedFalseAndEnabledTrue()).thenReturn(List.of(
                process(1, "0 0/30 * * * ?", true, false),
                process(2, "not a cron", true, false),
                process(3, "0 0 9 ? * MON", true, false)));
        scheduler.bootstrap();
        assertThat(scheduler.isRegistered(1L)).isTrue();
        assertThat(scheduler.isRegistered(2L)).isFalse();
        assertThat(scheduler.isRegistered(3L)).isTrue();
    }
}
