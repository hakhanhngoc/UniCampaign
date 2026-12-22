package com.unitel.unicampaign.domain.segment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Dựng tệp QUERY / SUBTRACT / AUDIENCE nền sau khi transaction tạo tệp commit (request trả về ngay với BUILDING).
 * Lỗi → FAILED kèm lý do (transaction riêng). Tệp kẹt BUILDING khi BE tắt giữa chừng được dựng lại lúc DB sẵn sàng
 * (SegmentBuildRecovery ở unicampaign-infra).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SegmentBuildListener {

    private final SegmentService service;
    private final AudienceSegmentImporter audience;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBuildRequested(SegmentBuildRequested event) {
        run(event.segmentId());
    }

    /**
     * Dựng nền ngoài luồng gọi — dùng khi dựng lại tệp kẹt BUILDING lúc DB sẵn sàng (luồng scheduler không bị giữ trong
     * lúc stream BCCS3 kéo dài nhiều phút).
     */
    @Async
    public void runLater(long segmentId) {
        run(segmentId);
    }

    public void run(long segmentId) {
        try {
            if (audience.build(segmentId)) {                  // AUDIENCE: tự ghi READY / FAILED
                return;
            }
            service.build(segmentId);
        } catch (RuntimeException e) {
            log.warn("[SEGMENT] dựng tệp #{} lỗi: {}", segmentId, e.getMessage());
            service.markFailed(segmentId, e.getMessage());
        }
    }
}
