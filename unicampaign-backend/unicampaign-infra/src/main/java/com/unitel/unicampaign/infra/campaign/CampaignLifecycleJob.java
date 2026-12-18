package com.unitel.unicampaign.infra.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.infra.bootstrap.DatabaseBootstrap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Mỗi phút: chiến dịch SCHEDULED tới giờ → RUNNING, RUNNING/PAUSED hết hạn → COMPLETED. Việc gửi tin do
 * {@link CampaignDispatchJob} làm, theo trạng thái này. Bỏ qua khi DB chưa sẵn sàng; lỗi chỉ log (lần sau chạy lại).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CampaignLifecycleJob {

    private final CampaignService campaigns;
    private final DatabaseBootstrap bootstrap;

    @Scheduled(fixedDelay = 60000, initialDelay = 45000)
    public void tick() {
        if (!bootstrap.isMigrated()) {
            return;
        }
        try {
            campaigns.advanceByTime(Instant.now());
        } catch (Exception e) {
            log.warn("[CAMPAIGN] cập nhật vòng đời theo giờ lỗi: {}", e.getMessage());
        }
    }
}
