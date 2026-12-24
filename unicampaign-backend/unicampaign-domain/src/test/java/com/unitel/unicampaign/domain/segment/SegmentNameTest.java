package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SRS UC-11, BR-11.1: tên tệp bắt buộc, tối đa 120 ký tự sau khi bỏ khoảng trắng đầu / cuối, không trùng trong workspace. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SegmentNameTest {

    static final long WS = 1L;
    static final List<SegmentCondition> CONDS =
            List.of(new SegmentCondition("act_status", ConditionOperator.EQ, "00", null, ConditionJoin.AND));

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
        when(repo.save(any(Segment.class))).thenAnswer(inv -> {
            Segment s = inv.getArgument(0);
            s.setId(99L);
            return s;
        });
    }

    @Test
    @DisplayName("Tên đúng 120 ký tự (kèm khoảng trắng hai đầu) → lưu tên đã bỏ khoảng trắng")
    void exactly120() {
        String name = "a".repeat(SegmentService.NAME_MAX);
        Segment s = service.createQuery(WS, "  " + name + "  ", null, CONDS, "owner");
        assertThat(s.getName()).isEqualTo(name);
    }

    @Test
    @DisplayName("Tên 121 ký tự hoặc rỗng → 400 INVALID_PARAM, không kiểm trùng, không lưu")
    void tooLongOrBlank() {
        assertCode(() -> service.createQuery(WS, "a".repeat(SegmentService.NAME_MAX + 1), null, CONDS, "owner"),
                ErrorCode.INVALID_PARAM);
        assertCode(() -> service.createQuery(WS, "   ", null, CONDS, "owner"), ErrorCode.INVALID_PARAM);
        verify(repo, never()).existsName(anyLong(), anyString());
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("Import với tên quá 120 ký tự → 400 trước khi đọc file")
    void importChecksNameBeforeParsing() {
        InputStream untouchable = new InputStream() {
            @Override
            public int read() {
                throw new AssertionError("không được đọc file khi tên sai");
            }
        };
        assertCode(() -> {
            try {
                service.importFile(WS, "b".repeat(SegmentService.NAME_MAX + 1), null, "x.csv", untouchable, "owner");
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }, ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("Tên trùng (không phân biệt hoa thường) → 409 SEGMENT_NAME_DUPLICATE")
    void duplicate() {
        when(repo.existsName(WS, "Khách VIP")).thenReturn(true);
        assertCode(() -> service.createQuery(WS, " Khách VIP ", null, CONDS, "owner"), ErrorCode.SEGMENT_NAME_DUPLICATE);
    }

    private static void assertCode(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run)
                .isInstanceOf(UniCampaignException.class)
                .extracting(e -> ((UniCampaignException) e).getCode())
                .isEqualTo(code);
    }
}
