package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.common.Times;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Tổng quan workspace. Số chiến dịch lấy thật từ DB; số liệu gửi / mở / chuyển đổi = 0 vì chưa có engine gửi tin
 * và dữ liệu delivery (đợt 3) — trả chuỗi 0 đủ ngày để biểu đồ FE hiển thị đúng khung thời gian.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    static final int MAX_DAYS = 365;

    private final CampaignRepository repo;

    public record Metric(long total, Long previousTotal, Double growth) {

        /**
         * So sánh với kỳ trước (SRS 3.1.1 BR): growth = round((total − previous) × 100 / previous, 2) khi previous > 0;
         * previous = 0 ⇒ growth null ("không có dữ liệu so sánh" — SRS TH2), không trả Infinity / NaN / 100%.
         */
        public static Metric compare(long total, long previous) {
            Double growth = previous > 0
                    ? BigDecimal.valueOf((total - previous) * 100.0 / previous).setScale(2, RoundingMode.HALF_UP).doubleValue()
                    : null;
            return new Metric(total, previous, growth);
        }
    }

    public record Summary(Metric runningCampaigns, Metric pendingApprovals, Metric totalCampaigns, Metric reachedCustomers,
                          int periodDays) {
    }

    public record TrendPoint(String date, long sent, long opens, long clicks, long conversions) {
    }

    public record ChannelStat(Channel channel, long sent, long delivered, long opened, long clicked, long converted) {
    }

    /**
     * runningCampaigns so với số chiến dịch đang chạy tại T₀ = now − periodDays, dựng từ HISTORY bằng
     * {@link CampaignRunState} (QA DEV-016); totalCampaigns so với số chiến dịch đã tạo trước T₀.
     */
    @Transactional(readOnly = true)
    public Summary summary(long workspaceId, int periodDays) {
        int days = clamp(periodDays);
        Instant t0 = Instant.now().minus(Duration.ofDays(days));
        long total = repo.countByWorkspaceId(workspaceId);
        long before = repo.countByWorkspaceIdAndCreatedAtBefore(workspaceId, t0);
        long running = repo.countByWorkspaceIdAndStatus(workspaceId, CampaignStatus.RUNNING);
        long runningBefore = CampaignRunState.countRunningAt(
                repo.findRunStateCandidates(workspaceId, t0, CampaignRunState.MAY_HAVE_RUN), t0);
        return new Summary(
                Metric.compare(running, runningBefore),
                new Metric(repo.countByWorkspaceIdAndStatus(workspaceId, CampaignStatus.PENDING_APPROVAL), null, null),
                Metric.compare(total, before),
                new Metric(0, null, null),
                days);
    }

    public List<TrendPoint> trend(int days) {
        int d = clamp(days);
        LocalDate today = LocalDate.now(Times.ZONE);
        List<TrendPoint> out = new ArrayList<>(d);
        for (int i = d - 1; i >= 0; i--) {
            out.add(new TrendPoint(today.minusDays(i).toString(), 0, 0, 0, 0));
        }
        return out;
    }

    public List<ChannelStat> channels() {
        return Arrays.stream(Channel.values()).map(ch -> new ChannelStat(ch, 0, 0, 0, 0, 0)).toList();
    }

    private static int clamp(int days) {
        return Math.max(1, Math.min(MAX_DAYS, days));
    }
}
