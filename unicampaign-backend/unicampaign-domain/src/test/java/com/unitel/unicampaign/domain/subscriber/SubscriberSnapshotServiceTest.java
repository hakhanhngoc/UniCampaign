package com.unitel.unicampaign.domain.subscriber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unitel.unicampaign.domain.common.UniCampaignException;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SubscriberSnapshotServiceTest {

    private final SubscriberSnapshotStore store = mock(SubscriberSnapshotStore.class);

    @Test
    @DisplayName("Tên cột tiêu đề: bỏ BOM, khoảng trắng, tiền tố bảng; chữ thường")
    void normalizesHeader() {
        assertThat(SubscriberSnapshotService.column("\uFEFFall_report_stl_new.ISDN ")).isEqualTo("isdn");
        assertThat(SubscriberSnapshotService.column("Day")).isEqualTo("day");
        assertThat(SubscriberSnapshotService.column(null)).isEmpty();
    }

    @Test
    @DisplayName("Chỉ nhận .csv / .csv.gz — file khác bị từ chối trước khi chạm DB")
    void rejectsOtherFileTypes() {
        SubscriberSnapshotService service = new SubscriberSnapshotService(store, 7);
        assertThatThrownBy(() -> service.importFile(new ByteArrayInputStream(new byte[0]), "data.xlsx", null, "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.snapshotFileType"));
        verifyNoInteractions(store);
    }

    @Test
    @DisplayName("File rỗng → 400 snapshotEmpty")
    void rejectsEmptyFile() {
        SubscriberSnapshotService service = new SubscriberSnapshotService(store, 7);
        assertThatThrownBy(() -> service.importFile(new ByteArrayInputStream(new byte[0]), "a.CSV", null, "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.snapshotEmpty"));
    }

    @Test
    @DisplayName("Số ngày giữ tối thiểu 1; dọn ngày cũ lỗi không làm hỏng lần nạp")
    void retentionAndPrune() {
        SubscriberSnapshotService service = new SubscriberSnapshotService(store, 0);
        when(store.prune(1)).thenThrow(new IllegalStateException("db down"));
        assertThat(service.afterLoad()).isEmpty();
        when(store.days()).thenReturn(List.of());
        assertThat(service.overview().retentionDays()).isEqualTo(1);
        assertThat(service.overview().latestDay()).isNull();
        when(store.latestDay()).thenReturn(java.util.Optional.of(LocalDate.of(2026, 7, 1)));
        when(store.options(LocalDate.of(2026, 7, 1))).thenReturn(java.util.Map.of("gender", List.of("M", "F")));
        assertThat(service.latestOptions()).containsEntry("gender", List.of("M", "F"));
    }
}
