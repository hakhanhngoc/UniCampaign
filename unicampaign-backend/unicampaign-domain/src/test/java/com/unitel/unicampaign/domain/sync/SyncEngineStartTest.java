package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunBy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.BatchUpdateException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pha 1 của engine (mở lần chạy) và thông báo lỗi ghi vào lịch sử — phần nạp dữ liệu kiểm trên PostgreSQL thật. */
@ExtendWith(MockitoExtension.class)
class SyncEngineStartTest {

    @Mock
    SyncProcessRepository processRepo;
    @Mock
    SyncRunHistoryRepository historyRepo;
    @Mock
    DbConnectionRepository dbRepo;
    @Mock
    SyncDependencyService dependencies;
    @Mock
    SourceConnector sources;
    @Mock
    JdbcTemplate jdbc;
    @InjectMocks
    SyncEngine engine;

    SyncProcess process(boolean archived) {
        SyncProcess p = new SyncProcess();
        p.setId(1L);
        p.setArchived(archived);
        when(processRepo.findById(1L)).thenReturn(Optional.of(p));
        return p;
    }

    static SyncRunHistory running(long id) {
        SyncRunHistory h = new SyncRunHistory();
        h.setId(id);
        h.setProcessId(1L);
        h.setStatus(RunStatus.RUNNING);
        h.setStartedAt(Instant.now());
        return h;
    }

    @Test
    @DisplayName("Đang có lần chạy RUNNING → 409 SYNC_ALREADY_RUNNING; chạy ép buộc → lần cũ bị đóng FAILED, mở lần mới")
    void alreadyRunningAndForce() {
        process(false);
        when(historyRepo.findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(1L, RunStatus.RUNNING))
                .thenReturn(Optional.of(running(5L)));
        assertThatThrownBy(() -> engine.start(1, RunBy.MANUAL, "sa", null, false))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_ALREADY_RUNNING));

        when(historyRepo.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        SyncRunHistory h = engine.start(1, RunBy.MANUAL, "sa", null, true);
        verify(historyRepo).closeIfRunning(eq(5L), eq(RunStatus.FAILED), any(), isNull(),
                eq("Bị thay bằng lần chạy ép buộc của sa"), isNull(), isNull());
        verify(dependencies, never()).check(anyLong());
        assertThat(h.getStatus()).isEqualTo(RunStatus.RUNNING);
        assertThat(h.getRunByUser()).isEqualTo("sa");
        assertThat(h.getSnapshotDate()).isEqualTo(SyncEngine.today());
    }

    @Test
    @DisplayName("Phụ thuộc chưa thoả → ghi lần chạy BLOCKED (đã kết thúc) kèm lý do, không mở RUNNING")
    void blocked() {
        process(false);
        when(dependencies.check(1L)).thenReturn(new SyncDependencyService.CheckResult(false, "OCS ngày: chưa có lần chạy thành công nào"));
        when(historyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        SyncRunHistory h = engine.start(1, RunBy.SCHEDULER, null, null, false);
        assertThat(h.getStatus()).isEqualTo(RunStatus.BLOCKED);
        assertThat(h.getEndedAt()).isNotNull();
        assertThat(h.getBlockedReason()).contains("OCS ngày");
        verify(historyRepo, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Chạy lại dùng ngày dữ liệu của lần gốc; hai lần mở cùng lúc (vi phạm index RUNNING) → 409")
    void retryDateAndRace() {
        process(false);
        SyncRunHistory original = running(3L);
        original.setStatus(RunStatus.FAILED);
        original.setSnapshotDate(LocalDate.of(2026, 11, 30));
        when(historyRepo.findById(3L)).thenReturn(Optional.of(original));
        when(dependencies.check(1L)).thenReturn(new SyncDependencyService.CheckResult(true, null));
        when(historyRepo.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("LADS_SYNC_HIST_ONE_RUNNING_UX"));
        assertThatThrownBy(() -> engine.start(1, RunBy.MANUAL, "sa", 3L, false))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_ALREADY_RUNNING));
        ArgumentCaptor<SyncRunHistory> saved = ArgumentCaptor.forClass(SyncRunHistory.class);
        verify(historyRepo).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getSnapshotDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(saved.getValue().getRetryOf()).isEqualTo(3L);
    }

    @Test
    @DisplayName("Tiến trình đã lưu trữ → 409 SYNC_ARCHIVED")
    void archived() {
        process(true);
        assertThatThrownBy(() -> engine.start(1, RunBy.MANUAL, "sa", null, false))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_ARCHIVED));
    }

    @Test
    @DisplayName("Thông báo lỗi lịch sử: lỗi nguồn theo loại, lỗi lô INSERT lấy lỗi thật của PostgreSQL")
    void describe() {
        String src = SyncEngine.describe(new SyncEngine.SourceFailure(new SQLException("ORA-00942: table or view does not exist", "42000", 942)), null);
        assertThat(src).startsWith("Bảng/view nguồn không tồn tại");
        BatchUpdateException batch = new BatchUpdateException("Batch entry 0 was aborted", new int[0]);
        batch.setNextException(new SQLException("ERROR: value too long for type character varying(20)"));
        assertThat(SyncEngine.describe(batch, null)).isEqualTo("Lỗi ghi bảng đích: ERROR: value too long for type character varying(20)");
        assertThat(SyncEngine.describe(new SyncEngine.RowFailure("Dòng 3, cột g_volume: không đổi được 'x' sang số"), null))
                .contains("Dòng 3");
    }

    @Test
    @DisplayName("Bảng sự kiện lads_stg_*: isdn 10 số 20… của f013 được đưa về 856… như ảnh chụp thuê bao; giá trị lạ giữ nguyên")
    void stagingIsdnNormalized() {
        assertThat(SyncSql.isEventStaging("lads_stg_f013")).isTrue();
        assertThat(SyncSql.isEventStaging("stg_ocs")).isFalse();
        assertThat(SyncEngine.normalizeIsdn("2091234567")).isEqualTo("8562091234567");
        assertThat(SyncEngine.normalizeIsdn("8562091234567")).isEqualTo("8562091234567");
        assertThat(SyncEngine.normalizeIsdn(new java.math.BigDecimal("2091234567"))).isEqualTo("8562091234567");
        assertThat(SyncEngine.normalizeIsdn("abc")).isEqualTo("abc");
    }
}
