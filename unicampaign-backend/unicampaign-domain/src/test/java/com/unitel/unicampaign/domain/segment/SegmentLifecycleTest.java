package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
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

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SRS BR-10.3, BR-12.2, BR-12.3: lưu trữ / khôi phục / tạo lại tệp khách hàng (repo mock, không DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SegmentLifecycleTest {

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
        when(repo.findActiveCampaignCodes(anyLong(), anyCollection())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Lưu trữ tệp Sẵn sàng không còn chiến dịch chưa kết thúc → ARCHIVED; khôi phục → READY")
    void archiveAndRestore() {
        Segment s = segment(10L, SegmentType.FILE, SegmentStatus.READY);
        assertThat(service.archive(WS, 10L, "owner").getStatus()).isEqualTo(SegmentStatus.ARCHIVED);
        assertThat(service.unarchive(WS, 10L, "owner").getStatus()).isEqualTo(SegmentStatus.READY);
        assertThat(s.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Còn chiến dịch chưa kết thúc dùng tệp → 409 SEGMENT_IN_USE kèm mã chiến dịch, tệp giữ READY")
    void archiveBlockedByActiveCampaign() {
        Segment s = segment(10L, SegmentType.FILE, SegmentStatus.READY);
        when(repo.findActiveCampaignCodes(10L, SegmentService.FINISHED)).thenReturn(List.of("CMP0001", "CMP0002"));
        assertThatThrownBy(() -> service.archive(WS, 10L, "owner"))
                .isInstanceOf(UniCampaignException.class)
                .satisfies(e -> {
                    UniCampaignException u = (UniCampaignException) e;
                    assertThat(u.getCode()).isEqualTo(ErrorCode.SEGMENT_IN_USE);
                    assertThat(u.getMessage()).contains("CMP0001, CMP0002");
                });
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.READY);
    }

    @Test
    @DisplayName("Sai trạng thái: lưu trữ tệp chưa READY, khôi phục tệp chưa ARCHIVED → 409 INVALID_TRANSITION")
    void wrongStatus() {
        segment(11L, SegmentType.QUERY, SegmentStatus.FAILED);
        segment(12L, SegmentType.FILE, SegmentStatus.READY);
        assertCode(() -> service.archive(WS, 11L, "owner"), ErrorCode.INVALID_TRANSITION);
        assertCode(() -> service.unarchive(WS, 12L, "owner"), ErrorCode.INVALID_TRANSITION);
    }

    @Test
    @DisplayName("Tạo lại tệp QUERY thất bại với điều kiện cũ: xoá lý do lỗi, về BUILDING, phát sự kiện dựng")
    void rebuildSameConditions() {
        Segment s = segment(20L, SegmentType.QUERY, SegmentStatus.FAILED);
        s.setErrorMessage("timeout");
        s.setConditions(List.of(cond("act_status", "00")));
        service.rebuild(WS, 20L, null, "owner");
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.BUILDING);
        assertThat(s.getErrorMessage()).isNull();
        assertThat(s.getConditions()).containsExactly(cond("act_status", "00"));
        verify(events).publishEvent(new SegmentBuildRequested(20L));
    }

    @Test
    @DisplayName("Tạo lại với điều kiện mới: thay điều kiện; điều kiện sai → 400, tệp giữ FAILED, không dựng")
    void rebuildNewConditions() {
        Segment s = segment(21L, SegmentType.QUERY, SegmentStatus.FAILED);
        s.setConditions(List.of(cond("act_status", "00")));
        assertThatThrownBy(() -> service.rebuild(WS, 21L, List.of(cond("khong_co", "1")), "owner"))
                .isInstanceOf(UniCampaignException.class);
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.FAILED);
        verify(events, never()).publishEvent(any());

        service.rebuild(WS, 21L, List.of(cond("data_package", "MONTH")), "owner");
        assertThat(s.getConditions()).containsExactly(cond("data_package", "MONTH"));
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.BUILDING);
    }

    @Test
    @DisplayName("Chỉ tạo lại được tệp QUERY đang FAILED")
    void rebuildOnlyFailedQuery() {
        segment(30L, SegmentType.QUERY, SegmentStatus.READY);
        segment(31L, SegmentType.FILE, SegmentStatus.FAILED);
        assertCode(() -> service.rebuild(WS, 30L, null, "owner"), ErrorCode.INVALID_TRANSITION);
        assertCode(() -> service.rebuild(WS, 31L, null, "owner"), ErrorCode.INVALID_TRANSITION);
    }

    private Segment segment(long id, SegmentType type, SegmentStatus status) {
        Segment s = new Segment();
        s.setId(id);
        s.setWorkspaceId(WS);
        s.setName("Tệp " + id);
        s.setType(type);
        s.setStatus(status);
        when(repo.findByIdAndWorkspaceId(id, WS)).thenReturn(Optional.of(s));
        return s;
    }

    private static SegmentCondition cond(String field, String value) {
        return new SegmentCondition(field, ConditionOperator.EQ, value, null, ConditionJoin.AND);
    }

    private static void assertCode(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run)
                .isInstanceOf(UniCampaignException.class)
                .extracting(e -> ((UniCampaignException) e).getCode())
                .isEqualTo(code);
    }
}
