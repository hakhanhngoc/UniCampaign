package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

/**
 * Chạy lại chiến dịch (SRS UC-08 trường 7, BR-08.1, BR-08.8; yêu cầu bổ sung mục 11, 24/12/2026): gửi bù cho các thuê
 * bao gửi lỗi của một chiến dịch đã kết thúc (Hoàn thành / Đã huỷ). Muốn chạy lại cả chiến dịch thì dùng Nhân bản.
 * <ol>
 *   <li>Tạo tệp "Từ kết quả chiến dịch" (CAMPAIGN_OUTCOME, Sẵn sàng ngay) gồm các thuê bao có ít nhất một tin gửi lỗi
 *       (FAILED — đã hết số lần gửi lại). Tin bị bỏ qua (SKIPPED) không tính.</li>
 *   <li>Tạo chiến dịch Nháp mới kế thừa hành động, nội dung, lịch, mục tiêu ({@link CampaignService#saveRerun}), dùng tệp
 *       đó; người dùng chỉnh lịch rồi gửi duyệt như chiến dịch thường — không có đường chạy thẳng.</li>
 * </ol>
 * Không phải Hoàn thành / Đã huỷ → 409 INVALID_TRANSITION; không có thuê bao gửi lỗi → 409 INVALID_TRANSITION.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignRerunService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(Times.ZONE);

    private final CampaignService campaigns;
    private final SegmentService segments;
    private final CampaignSendStore sends;

    @Transactional
    public Campaign rerun(long workspaceId, long campaignId, String actor) {
        Campaign src = campaigns.get(workspaceId, campaignId);
        if (!CampaignService.RERUNNABLE.contains(src.getStatus())) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_TRANSITION, "error.INVALID_TRANSITION.rerunStatus",
                    "Chỉ chạy lại được chiến dịch Hoàn thành hoặc Đã huỷ");
        }
        long failed = sends.failedSubscribers(src.getId());
        if (failed == 0) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_TRANSITION, "error.INVALID_TRANSITION.rerunNoFailed",
                    "Chiến dịch không có thuê bao gửi lỗi để chạy lại");
        }
        String stamp = STAMP.format(Instant.now());
        Segment segment = segments.createCampaignOutcome(workspaceId,
                "Thuê bao gửi lỗi – " + src.getCode() + " – " + stamp,
                "Thuê bao gửi lỗi của chiến dịch " + src.getCode() + " (" + src.getName() + "), tạo lúc " + stamp
                        + " để chạy lại",
                segmentId -> sends.copyFailedSubscribers(src.getId(), segmentId), actor);
        return campaigns.saveRerun(src, segment, segment.getTotalUsers(), actor);
    }
}
