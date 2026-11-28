package com.unitel.unicampaign.domain.segment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Dựng tệp QUERY nền sau khi transaction tạo tệp commit (request trả về ngay với BUILDING).
 * Lỗi → FAILED kèm lý do (transaction riêng). Tệp kẹt BUILDING khi BE tắt giữa chừng được dựng lại lúc DB sẵn sàng
 * (SegmentBuildRecovery ở unicampaign-infra).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SegmentBuildListener {

    private final SegmentService service;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBuildRequested(SegmentBuildRequested event) {
        run(event.segmentId());
    }

    public void run(long segmentId) {
        try {
            service.build(segmentId);
        } catch (RuntimeException e) {
            log.warn("[SEGMENT] dựng tệp #{} lỗi: {}", segmentId, e.getMessage());
            service.markFailed(segmentId, e.getMessage());
        }
    }
}
