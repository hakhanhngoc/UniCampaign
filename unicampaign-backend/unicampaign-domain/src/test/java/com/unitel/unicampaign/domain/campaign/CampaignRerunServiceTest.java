package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.function.ToIntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignRerunServiceTest {

    @Mock CampaignService campaigns;
    @Mock SegmentService segments;
    @Mock CampaignSendStore sends;
    @InjectMocks CampaignRerunService service;

    Campaign src(CampaignStatus status) {
        Campaign c = new Campaign();
        c.setId(3L);
        c.setCode("CP00003");
        c.setName("Tết");
        c.setWorkspaceId(5L);
        c.setStatus(status);
        when(campaigns.get(5L, 3L)).thenReturn(c);
        return c;
    }

    @Test
    @DisplayName("Hoàn thành có thuê bao gửi lỗi: tạo tệp 'Thuê bao gửi lỗi – CP00003 – …' nạp từ tin FAILED rồi tạo Nháp chạy lại")
    @SuppressWarnings("unchecked")
    void rerun() {
        Campaign c = src(CampaignStatus.COMPLETED);
        when(sends.failedSubscribers(3L)).thenReturn(12L);
        Segment seg = new Segment();
        seg.setId(40L);
        seg.setTotalUsers(12);
        ArgumentCaptor<ToIntFunction<Long>> fill = ArgumentCaptor.forClass(ToIntFunction.class);
        when(segments.createCampaignOutcome(eq(5L), anyString(), anyString(), fill.capture(), eq("admin"))).thenReturn(seg);
        Campaign draft = new Campaign();
        when(campaigns.saveRerun(c, seg, 12L, "admin")).thenReturn(draft);
        when(sends.copyFailedSubscribers(3L, 40L)).thenReturn(12);

        assertThat(service.rerun(5L, 3L, "admin")).isSameAs(draft);

        ArgumentCaptor<String> name = ArgumentCaptor.forClass(String.class);
        verify(segments).createCampaignOutcome(eq(5L), name.capture(), anyString(), any(), eq("admin"));
        assertThat(name.getValue()).startsWith("Thuê bao gửi lỗi – CP00003 – ");
        assertThat(fill.getValue().applyAsInt(40L)).isEqualTo(12);
        verify(sends).copyFailedSubscribers(3L, 40L);
    }

    @Test
    @DisplayName("Đang chạy → 409 rerunStatus; Đã huỷ không có thuê bao lỗi → 409 rerunNoFailed; không tạo tệp")
    void guards() {
        src(CampaignStatus.RUNNING);
        assertThatThrownBy(() -> service.rerun(5L, 3L, "admin")).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_TRANSITION);
            assertThat(e.getMessageKey()).isEqualTo("error.INVALID_TRANSITION.rerunStatus");
        });

        src(CampaignStatus.CANCELLED);
        when(sends.failedSubscribers(3L)).thenReturn(0L);
        assertThatThrownBy(() -> service.rerun(5L, 3L, "admin")).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("error.INVALID_TRANSITION.rerunNoFailed"));
        verify(segments, never()).createCampaignOutcome(anyLong(), anyString(), anyString(), any(), anyString());
    }
}
