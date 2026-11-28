package com.unitel.unicampaign.infra.segment;

import com.unitel.unicampaign.domain.segment.SegmentBuildListener;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.infra.bootstrap.DatabaseReadyEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Tệp QUERY kẹt BUILDING (BE tắt khi đang dựng, hoặc DB mất giữa chừng) → dựng lại ngay khi DB sẵn sàng.
 * Treo vào DatabaseReadyEvent như DevDataSeeder để không chạy trước Flyway; lỗi chỉ log (A++).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SegmentBuildRecovery {

    private final SegmentService segments;
    private final SegmentBuildListener builder;

    @EventListener(DatabaseReadyEvent.class)
    public void onDatabaseReady() {
        try {
            List<Long> pending = segments.pendingBuilds();
            if (!pending.isEmpty()) {
                log.info("[SEGMENT] dựng lại {} tệp QUERY còn BUILDING", pending.size());
            }
            pending.forEach(builder::run);
        } catch (Exception e) {
            log.warn("[A++] Dựng lại tệp QUERY bị bỏ qua: {}", e.getMessage());
        }
    }
}
