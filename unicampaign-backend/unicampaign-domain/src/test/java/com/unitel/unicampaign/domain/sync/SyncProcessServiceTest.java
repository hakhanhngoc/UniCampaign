package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunBy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import com.unitel.unicampaign.domain.sync.SyncProcessService.SyncProcessInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SyncProcessServiceTest {

    @Mock
    SyncProcessRepository repo;
    @Mock
    DbConnectionRepository dbRepo;
    @Mock
    SyncRunHistoryRepository historyRepo;
    @Mock
    SyncDependencyService dependencies;
    @Mock
    SyncEngine engine;
    @Mock
    SyncRunner runner;
    @Mock
    SyncScheduler scheduler;
    @InjectMocks
    SyncProcessService service;

    static final String SQL = "SELECT isdn, act_status, g_volume FROM all_report_stl_new";

    static SyncProcessInput input(String sql, String target, String cron) {
        return input(sql, target, cron, LoadStrategy.TRUNCATE_LOAD);
    }

    static SyncProcessInput input(String sql, String target, String cron, LoadStrategy strategy) {
        return new SyncProcessInput("OCS hồ sơ thuê bao", 1L, sql, target, cron, strategy, true, List.of());
    }

    static DbConnection db(boolean archived) {
        DbConnection d = new DbConnection();
        d.setId(1L);
        d.setName("OCS Hive");
        d.setArchived(archived);
        return d;
    }

    @Test
    @DisplayName("Tạo tiến trình hợp lệ: bảng đích chữ thường, bỏ ; cuối câu, đăng ký lịch (không có transaction → ngay)")
    void createValid() {
        when(scheduler.preview(anyString(), anyInt())).thenReturn(new SyncScheduler.CronPreview(true, "OK", List.of(Instant.now())));
        when(dbRepo.findById(1L)).thenReturn(Optional.of(db(false)));
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            SyncProcess p = inv.getArgument(0);
            p.setId(9L);
            return p;
        });
        SyncProcess p = service.create(input(SQL + " ;", " LADS_SUBSCRIBER_SNAPSHOT ", "0 0 9 3 * ?",
                LoadStrategy.DAY_PARTITION), "superadmin");
        assertThat(p.getTargetTable()).isEqualTo("lads_subscriber_snapshot");
        assertThat(p.getLoadStrategy()).isEqualTo(LoadStrategy.DAY_PARTITION);
        assertThat(p.getSqlCommand()).isEqualTo(SQL);
        assertThat(p.getCreatedBy()).isEqualTo("superadmin");
        verify(scheduler).register(p);
    }

    @Test
    @DisplayName("Câu nguồn không phải SELECT, cron sai → 400 kèm từng trường; không lưu")
    void createInvalid() {
        when(scheduler.preview(eq("bad cron"), anyInt())).thenReturn(new SyncScheduler.CronPreview(false, "Illegal", List.of()));
        assertThatThrownBy(() -> service.create(input("DELETE FROM all_report_stl_new", "stg_ocs", "bad cron"), "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::field).containsExactly("sqlCommand", "scheduleCron"));
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Ảnh chụp thuê bao chỉ nạp bằng DAY_PARTITION, DAY_PARTITION chỉ cho bảng đó → 400 field loadStrategy")
    void dayPartitionOnlyForSnapshot() {
        assertThatThrownBy(() -> service.create(input(SQL, "lads_subscriber_snapshot", null), "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::messageKey).containsExactly("error.validation.syncDayPartition"));
        assertThatThrownBy(() -> service.create(input(SQL, "stg_ocs", null, LoadStrategy.DAY_PARTITION), "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(FieldViolation::field).containsExactly("loadStrategy"));
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Bảng đích là bảng hệ thống → 400 SYNC_TARGET_INVALID; gắn CSDL nguồn đã lưu trữ → 409 SYNC_ARCHIVED")
    void protectedTargetAndArchivedDatabase() {
        assertThatThrownBy(() -> service.create(input(SQL, "lads_user", null), "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_TARGET_INVALID));
        when(dbRepo.findById(1L)).thenReturn(Optional.of(db(true)));
        assertThatThrownBy(() -> service.create(input(SQL, "stg_ocs", null), "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_ARCHIVED);
                    assertThat(e.getMessageKey()).isEqualTo("error.SYNC_ARCHIVED.database");
                });
    }

    @Test
    @DisplayName("Trùng tên (không phân biệt hoa thường) → 409 SYNC_NAME_DUPLICATE")
    void duplicateName() {
        when(repo.existsByNameIgnoreCase("OCS hồ sơ thuê bao")).thenReturn(true);
        assertThatThrownBy(() -> service.create(input(SQL, "stg_ocs", null), "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_NAME_DUPLICATE));
    }

    @Test
    @DisplayName("Chạy lại: lần chạy của tiến trình khác hoặc đang SUCCESS → 409 SYNC_RETRY_INVALID; FAILED → chạy nền")
    void retry() {
        SyncProcess p = new SyncProcess();
        p.setId(3L);
        when(repo.findById(3L)).thenReturn(Optional.of(p));
        SyncRunHistory other = run(50L, 4L, RunStatus.FAILED);
        SyncRunHistory ok = run(51L, 3L, RunStatus.SUCCESS);
        SyncRunHistory failed = run(52L, 3L, RunStatus.FAILED);
        when(historyRepo.findById(50L)).thenReturn(Optional.of(other));
        when(historyRepo.findById(51L)).thenReturn(Optional.of(ok));
        when(historyRepo.findById(52L)).thenReturn(Optional.of(failed));

        assertThatThrownBy(() -> service.run(3, 50L, false, "sa")).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("error.SYNC_RETRY_INVALID.mismatch"));
        assertThatThrownBy(() -> service.run(3, 51L, false, "sa")).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("error.SYNC_RETRY_INVALID.notFailed"));

        SyncRunHistory started = run(60L, 3L, RunStatus.RUNNING);
        when(engine.start(3, RunBy.MANUAL, "sa", 52L, false)).thenReturn(started);
        assertThat(service.run(3, 52L, false, "sa")).isSameAs(started);
        verify(runner).submit(60L);
    }

    @Test
    @DisplayName("Lần chạy BLOCKED (phụ thuộc chưa thoả) không đưa vào hàng đợi; tiến trình đã lưu trữ → 409")
    void blockedAndArchived() {
        SyncProcess p = new SyncProcess();
        p.setId(3L);
        when(repo.findById(3L)).thenReturn(Optional.of(p));
        when(engine.start(3, RunBy.MANUAL, "sa", null, false)).thenReturn(run(70L, 3L, RunStatus.BLOCKED));
        assertThat(service.run(3, null, false, "sa").getStatus()).isEqualTo(RunStatus.BLOCKED);
        verify(runner, never()).submit(70L);

        p.setArchived(true);
        assertThatThrownBy(() -> service.run(3, null, false, "sa")).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_ARCHIVED));
    }

    static SyncRunHistory run(long id, long processId, RunStatus status) {
        SyncRunHistory h = new SyncRunHistory();
        h.setId(id);
        h.setProcessId(processId);
        h.setStatus(status);
        return h;
    }
}
