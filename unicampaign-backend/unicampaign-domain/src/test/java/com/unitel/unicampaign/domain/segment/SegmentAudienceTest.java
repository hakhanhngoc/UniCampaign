package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.Audience.DataType;
import com.unitel.unicampaign.domain.audience.Audience.SelectedColumn;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tệp AUDIENCE (nguồn BCCS3) trong SegmentService: tạo, tạo lại, kết thúc nạp, ghi lỗi. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SegmentAudienceTest {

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
        when(repo.existsName(anyLong(), anyString())).thenReturn(false);
        when(repo.save(any())).thenAnswer(inv -> {
            Segment s = inv.getArgument(0);
            s.setId(99L);
            return s;
        });
    }

    private static Audience.Request request() {
        return new Audience.Request("subscriber_info",
                List.of(new SelectedColumn("isdn", DataType.STRING, Audience.PHONE)), List.of());
    }

    private Segment segment(long id, SegmentStatus status) {
        Segment s = new Segment();
        s.setId(id);
        s.setWorkspaceId(WS);
        s.setName("Tệp " + id);
        s.setType(SegmentType.AUDIENCE);
        s.setSource(SegmentSource.BCCS3);
        s.setStatus(status);
        s.setAudienceRequest(request());
        when(repo.findByIdAndWorkspaceId(id, WS)).thenReturn(Optional.of(s));
        when(repo.findById(id)).thenReturn(Optional.of(s));
        return s;
    }

    @Test
    @DisplayName("tạo tệp AUDIENCE: nguồn BCCS3, BUILDING, lưu request, phát sự kiện dựng sau commit")
    void create() {
        Segment s = service.createAudience(WS, "  Khách BCCS3 ", null, request(), "owner");

        assertThat(s.getType()).isEqualTo(SegmentType.AUDIENCE);
        assertThat(s.getSource()).isEqualTo(SegmentSource.BCCS3);
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.BUILDING);
        assertThat(s.getName()).isEqualTo("Khách BCCS3");
        assertThat(s.getAudienceRequest().tableName()).isEqualTo("subscriber_info");
        ArgumentCaptor<SegmentBuildRequested> ev = ArgumentCaptor.forClass(SegmentBuildRequested.class);
        verify(events).publishEvent(ev.capture());
        assertThat(ev.getValue().segmentId()).isEqualTo(99L);
    }

    @Test
    @DisplayName("tên trùng → 409 SEGMENT_NAME_DUPLICATE, không lưu")
    void duplicateName() {
        when(repo.existsName(WS, "Trùng")).thenReturn(true);
        assertThatThrownBy(() -> service.createAudience(WS, "Trùng", null, request(), "owner"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SEGMENT_NAME_DUPLICATE));
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("tạo lại tệp AUDIENCE FAILED: bỏ qua điều kiện gửi kèm, xoá thống kê cũ, về BUILDING, phát sự kiện")
    void rebuild() {
        Segment s = segment(20L, SegmentStatus.FAILED);
        s.setErrorMessage("BCCS3 quá thời gian chờ");
        s.setImportTotalRows(10);

        service.rebuild(WS, 20L, List.of(new SegmentCondition("x", SegmentEnums.ConditionOperator.EQ, "1", null,
                SegmentEnums.ConditionJoin.AND)), "owner");

        assertThat(s.getStatus()).isEqualTo(SegmentStatus.BUILDING);
        assertThat(s.getErrorMessage()).isNull();
        assertThat(s.getImportTotalRows()).isNull();
        assertThat(s.getConditions()).isNullOrEmpty();
        verify(events).publishEvent(any(SegmentBuildRequested.class));
    }

    @Test
    @DisplayName("build() không dựng tệp AUDIENCE (việc của AudienceSegmentImporter, ngoài transaction)")
    void buildSkipsAudience() {
        Segment s = segment(21L, SegmentStatus.BUILDING);
        service.build(21L);
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.BUILDING);
        verify(members, never()).materialize(anyLong(), any(), any());
    }

    @Test
    @DisplayName("kết thúc nạp: READY, thống kê như import file (trùng = tổng − không hợp lệ − đã nạp); tệp không còn BUILDING thì bỏ qua")
    void finish() {
        Segment s = segment(22L, SegmentStatus.BUILDING);
        service.finishAudience(22L, 100, 7, 80);

        assertThat(s.getStatus()).isEqualTo(SegmentStatus.READY);
        assertThat(s.getTotalUsers()).isEqualTo(80);
        assertThat(s.getImportTotalRows()).isEqualTo(100);
        assertThat(s.getImportInvalidRows()).isEqualTo(7);
        assertThat(s.getImportDuplicateRows()).isEqualTo(13);

        Segment failed = segment(23L, SegmentStatus.FAILED);
        service.finishAudience(23L, 1, 0, 1);
        assertThat(failed.getStatus()).isEqualTo(SegmentStatus.FAILED);
    }

    @Test
    @DisplayName("ghi lỗi tệp AUDIENCE: FAILED và số thuê bao về 0 (thành viên nạp dở đã xoá)")
    void markFailed() {
        Segment s = segment(24L, SegmentStatus.BUILDING);
        s.setTotalUsers(5000);
        service.markFailed(24L, "Không gọi được BCCS3");
        assertThat(s.getStatus()).isEqualTo(SegmentStatus.FAILED);
        assertThat(s.getTotalUsers()).isZero();
    }

    @Test
    @DisplayName("tệp AUDIENCE kẹt BUILDING được dựng lại khi DB sẵn sàng")
    void pendingIncludesAudience() {
        service.pendingBuilds();
        verify(repo).findIdsByTypeInAndStatus(SegmentService.BUILT_TYPES, SegmentStatus.BUILDING);
        assertThat(SegmentService.BUILT_TYPES).contains(SegmentType.AUDIENCE);
    }
}
