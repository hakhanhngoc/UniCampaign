package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SyncDependencyServiceTest {

    @Mock
    SyncDependencyRepository depRepo;
    @Mock
    SyncProcessRepository processRepo;
    @Mock
    SyncRunHistoryRepository historyRepo;
    @InjectMocks
    SyncDependencyService service;

    static SyncDependency edge(long from, long to, int hours) {
        SyncDependency d = new SyncDependency();
        d.setProcessId(from);
        d.setDependsOnId(to);
        d.setLookbackHours(hours);
        return d;
    }

    static SyncProcess process(long id, String name) {
        SyncProcess p = new SyncProcess();
        p.setId(id);
        p.setName(name);
        return p;
    }

    static SyncRunHistory success(Instant at) {
        SyncRunHistory h = new SyncRunHistory();
        h.setStatus(RunStatus.SUCCESS);
        h.setStartedAt(at);
        return h;
    }

    @Test
    @DisplayName("Tự phụ thuộc → 409; tạo vòng lặp (1→2→3, thêm 3→1) → 409 và không lưu")
    void selfAndCycle() {
        assertThatThrownBy(() -> service.add(5, 5L, null, "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.SYNC_DEPENDENCY_INVALID.self"));

        when(processRepo.existsById(any())).thenReturn(true);
        when(depRepo.findByProcessIdOrderByIdAsc(1L)).thenReturn(List.of(edge(1, 2, 24)));
        when(depRepo.findByProcessIdOrderByIdAsc(2L)).thenReturn(List.of(edge(2, 3, 24)));
        lenient().when(depRepo.findByProcessIdOrderByIdAsc(3L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.add(3, 1L, 24, "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_DEPENDENCY_INVALID);
                    assertThat(e.getMessageKey()).isEqualTo("error.SYNC_DEPENDENCY_INVALID.cycle");
                });
        verify(depRepo, never()).save(any());
        assertThat(service.createsCycle(1, 3)).isFalse();      // 1→3 song song với 1→2→3: không phải vòng
    }

    @Test
    @DisplayName("Số giờ hiệu lực ngoài 1..720 → 400; bỏ trống = 24")
    void lookbackRange() {
        assertThat(SyncDependencyService.lookback(null)).isEqualTo(24);
        assertThatThrownBy(() -> SyncDependencyService.lookback(0)).isInstanceOf(UniCampaignException.class);
        assertThatThrownBy(() -> SyncDependencyService.lookback(721)).isInstanceOf(UniCampaignException.class);
    }

    @Test
    @DisplayName("Kiểm tra phụ thuộc: chưa SUCCESS lần nào hoặc SUCCESS quá lookback → BLOCKED kèm lý do từng tiến trình")
    void check() {
        when(depRepo.findByProcessIdOrderByIdAsc(10L)).thenReturn(List.of(edge(10, 1, 24), edge(10, 2, 6), edge(10, 3, 24)));
        when(processRepo.findById(1L)).thenReturn(Optional.of(process(1, "OCS ngày")));
        when(processRepo.findById(2L)).thenReturn(Optional.of(process(2, "BCCS3 giao dịch")));
        when(processRepo.findById(3L)).thenReturn(Optional.of(process(3, "Hồ sơ thuê bao")));
        when(historyRepo.findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(1L, RunStatus.SUCCESS))
                .thenReturn(Optional.of(success(Instant.now().minus(Duration.ofHours(2)))));
        when(historyRepo.findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(2L, RunStatus.SUCCESS))
                .thenReturn(Optional.of(success(Instant.now().minus(Duration.ofHours(7)))));
        when(historyRepo.findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(3L, RunStatus.SUCCESS))
                .thenReturn(Optional.empty());

        SyncDependencyService.CheckResult r = service.check(10);
        assertThat(r.satisfied()).isFalse();
        assertThat(r.reason()).doesNotContain("OCS ngày")
                .contains("BCCS3 giao dịch: lần thành công gần nhất").contains("quá 6 giờ")
                .contains("Hồ sơ thuê bao: chưa có lần chạy thành công nào");

        when(depRepo.findByProcessIdOrderByIdAsc(11L)).thenReturn(List.of());
        assertThat(service.check(11).satisfied()).isTrue();
    }
}
