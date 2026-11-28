package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.common.Times;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    }

    public record Summary(Metric runningCampaigns, Metric pendingApprovals, Metric totalCampaigns, Metric reachedCustomers,
                          int periodDays) {
    }

    public record TrendPoint(String date, long sent, long opens, long clicks, long conversions) {
    }

    public record ChannelStat(Channel channel, long sent, long delivered, long opened, long clicked, long converted) {
    }

    @Transactional(readOnly = true)
    public Summary summary(long workspaceId, int periodDays) {
        int days = clamp(periodDays);
        long total = repo.countByWorkspaceId(workspaceId);
        long before = repo.countByWorkspaceIdAndCreatedAtBefore(workspaceId, Instant.now().minus(Duration.ofDays(days)));
        Double growth = before > 0 ? (total - before) * 100.0 / before : null;
        return new Summary(
                new Metric(repo.countByWorkspaceIdAndStatus(workspaceId, CampaignStatus.RUNNING), null, null),
                new Metric(repo.countByWorkspaceIdAndStatus(workspaceId, CampaignStatus.PENDING_APPROVAL), null, null),
                new Metric(total, before, growth),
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
