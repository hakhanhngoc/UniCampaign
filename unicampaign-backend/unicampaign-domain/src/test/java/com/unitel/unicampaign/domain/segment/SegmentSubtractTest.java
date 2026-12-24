package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SRS UC-11 bước 2c–3d, BR-11.4: phép trừ tệp A − B (repo mock, không DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SegmentSubtractTest {

    static final long WS = 1L;

    @Mock
    SegmentRepository repo;
    @Mock
    SegmentMemberStore members;
    @Mock
    com.unitel.unicampaign.domain.contact.ContactGuard guard;
    @Mock
    SubscriberSnapshotService snapshots;
    @Mock
    ApplicationEventPublisher events;

    SegmentService service;

    @BeforeEach
    void setUp() {
        service = new SegmentService(repo, members, snapshots, events, guard);
        when(repo.findByIdAndWorkspaceId(anyLong(), eq(WS))).thenReturn(Optional.empty());
        when(repo.save(any(Segment.class))).thenAnswer(inv -> {
            Segment s = inv.getArgument(0);
            s.setId(99L);
            return s;
        });
    }

    @Test
    @DisplayName("Tạo A − B: tệp SUBTRACT / nguồn SEGMENT, BUILDING, ghi id + tên A và B (bỏ trùng), phát yêu cầu dựng")
    void create() {
        segment(10L, SegmentStatus.READY);
        segment(11L, SegmentStatus.READY);
        segment(12L, SegmentStatus.READY);
        Segment s = service.createSubtract(WS, "  A trừ B  ", null, 10L, List.of(11L, 12L, 11L), "owner");
        assertThat(s.getType()).isEqualTo(SegmentType.SUBTRACT);
        assertThat(s.getSource()).isEqualTo(SegmentSource.SEGMENT);
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.BUILDING);
        assertThat(s.getName()).isEqualTo("A trừ B");
        assertThat(s.getSubtractSource()).isEqualTo(new SubtractSource(10L, "Tệp 10",
                List.of(new SubtractSource.Ref(11L, "Tệp 11"), new SubtractSource.Ref(12L, "Tệp 12"))));
        verify(events).publishEvent(new SegmentBuildRequested(99L));
    }

    @Test
    @DisplayName("Thiếu A, thiếu B, B trùng A, quá 20 tệp B → 400 kèm từng trường; không lưu gì")
    void validation() {
        assertFields(() -> service.createSubtract(WS, "X", null, null, List.of(), "owner"),
                "baseSegmentId", "excludeSegmentIds");
        assertFields(() -> service.estimateSubtract(WS, 10L, List.of(11L, 10L)), "excludeSegmentIds");
        List<Long> many = LongStream.rangeClosed(20, 40).boxed().toList();
        assertFields(() -> service.estimateSubtract(WS, 10L, many), "excludeSegmentIds");
        verify(repo, never()).save(any());
        verify(members, never()).countSubtract(anyLong(), anyList());
    }

    @Test
    @DisplayName("Tệp không thuộc workspace → 404; tệp chưa Sẵn sàng → 409 SEGMENT_NOT_READY nêu tên tệp")
    void sourcesMustBeReadyInWorkspace() {
        segment(10L, SegmentStatus.READY);
        assertThatThrownBy(() -> service.estimateSubtract(WS, 10L, List.of(77L)))
                .isInstanceOf(UniCampaignException.class)
                .extracting(e -> ((UniCampaignException) e).getCode()).isEqualTo(ErrorCode.NOT_FOUND);
        segment(11L, SegmentStatus.BUILDING);
        assertThatThrownBy(() -> service.estimateSubtract(WS, 10L, List.of(11L)))
                .isInstanceOf(UniCampaignException.class)
                .satisfies(e -> {
                    UniCampaignException u = (UniCampaignException) e;
                    assertThat(u.getCode()).isEqualTo(ErrorCode.SEGMENT_NOT_READY);
                    assertThat(u.getMessage()).contains("Tệp 11");
                });
    }

    @Test
    @DisplayName("Ước tính = số thuê bao của A không thuộc tệp B nào")
    void estimate() {
        segment(10L, SegmentStatus.READY);
        segment(11L, SegmentStatus.READY);
        when(members.countSubtract(10L, List.of(11L))).thenReturn(42L);
        assertThat(service.estimateSubtract(WS, 10L, List.of(11L))).isEqualTo(42L);
    }

    @Test
    @DisplayName("Dựng nền: chụp A − B rồi READY; A hoặc B đã bị xoá → lỗi (listener ghi FAILED), không chụp")
    void build() {
        Segment s = subtract(99L, SegmentStatus.BUILDING);
        when(repo.findById(99L)).thenReturn(Optional.of(s));
        when(repo.findAllById(anyList())).thenReturn(List.of(ws(10L), ws(11L)));
        when(members.materializeSubtract(99L, 10L, List.of(11L))).thenReturn(7);
        service.build(99L);
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.READY);
        assertThat(s.getTotalUsers()).isEqualTo(7);

        Segment gone = subtract(98L, SegmentStatus.BUILDING);
        when(repo.findById(98L)).thenReturn(Optional.of(gone));
        when(repo.findAllById(anyList())).thenReturn(List.of(ws(10L)));
        assertThatThrownBy(() -> service.build(98L)).isInstanceOf(IllegalStateException.class).hasMessageContaining("đã bị xoá");
        verify(members, never()).materializeSubtract(eq(98L), anyLong(), anyList());
    }

    @Test
    @DisplayName("Tạo lại tệp SUBTRACT thất bại: kiểm lại A, B (còn, Sẵn sàng), cập nhật tên, về BUILDING; bỏ qua điều kiện")
    void rebuild() {
        Segment s = subtract(99L, SegmentStatus.FAILED);
        s.setErrorMessage("lỗi cũ");
        when(repo.findByIdAndWorkspaceId(99L, WS)).thenReturn(Optional.of(s));
        segment(10L, SegmentStatus.READY).setName("A mới");
        segment(11L, SegmentStatus.READY);
        Segment r = service.rebuild(WS, 99L, List.of(), "owner");
        assertThat(r.getStatus()).isEqualTo(SegmentStatus.BUILDING);
        assertThat(r.getErrorMessage()).isNull();
        assertThat(r.getSubtractSource().baseName()).isEqualTo("A mới");
        assertThat(r.getConditions()).isEmpty();
        verify(events).publishEvent(new SegmentBuildRequested(99L));
    }

    @Test
    @DisplayName("Khôi phục khi BE khởi động lại: dựng lại tệp QUERY, SUBTRACT và AUDIENCE còn BUILDING")
    void pendingBuilds() {
        when(repo.findIdsByTypeInAndStatus(any(), eq(SegmentStatus.BUILDING))).thenReturn(List.of(1L, 2L));
        assertThat(service.pendingBuilds()).containsExactly(1L, 2L);
        verify(repo).findIdsByTypeInAndStatus(argThat(t -> t.size() == 3 && t.contains(SegmentType.QUERY)
                && t.contains(SegmentType.SUBTRACT) && t.contains(SegmentType.AUDIENCE)), eq(SegmentStatus.BUILDING));
    }

    private Segment segment(long id, SegmentStatus status) {
        Segment s = ws(id);
        s.setType(SegmentType.FILE);
        s.setStatus(status);
        when(repo.findByIdAndWorkspaceId(id, WS)).thenReturn(Optional.of(s));
        return s;
    }

    private static Segment ws(long id) {
        Segment s = new Segment();
        s.setId(id);
        s.setWorkspaceId(WS);
        s.setName("Tệp " + id);
        return s;
    }

    private static Segment subtract(long id, SegmentStatus status) {
        Segment s = ws(id);
        s.setType(SegmentType.SUBTRACT);
        s.setStatus(status);
        s.setSubtractSource(new SubtractSource(10L, "Tệp 10", new ArrayList<>(List.of(new SubtractSource.Ref(11L, "Tệp 11")))));
        return s;
    }

    private static void assertFields(Runnable r, String... fields) {
        assertThatThrownBy(r::run)
                .isInstanceOf(UniCampaignException.class)
                .satisfies(e -> {
                    UniCampaignException u = (UniCampaignException) e;
                    assertThat(u.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(u.getErrors()).extracting(FieldViolation::field).contains(fields);
                });
    }
}
