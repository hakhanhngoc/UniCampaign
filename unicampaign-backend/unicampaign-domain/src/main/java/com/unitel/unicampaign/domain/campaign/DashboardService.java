package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Tổng quan workspace theo khoảng ngày {@code from..to} (giờ Lào, tính cả hai đầu; FE mặc định 7 ngày gần nhất).
 * Số chiến dịch lấy thật từ DB; số liệu gửi / mở / chuyển đổi = 0 vì chưa có engine gửi tin và dữ liệu delivery
 * (đợt 3) — trả chuỗi 0 đủ ngày để biểu đồ FE hiển thị đúng khung thời gian.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    static final int MAX_DAYS = 365;

    /** Chiến dịch hiện ở các trạng thái này mới có thể từng chờ duyệt (DRAFT chưa từng SUBMIT). */
    static final Set<CampaignStatus> MAY_HAVE_BEEN_PENDING = EnumSet.complementOf(EnumSet.of(CampaignStatus.DRAFT));

    private final CampaignRepository repo;

    public record Metric(long total, Long previousTotal, Double growth) {

        /**
         * So sánh với đầu kỳ (SRS 3.1.1 BR): growth = round((total − previous) × 100 / previous, 2) khi previous > 0;
         * previous = 0 ⇒ growth null ("không có dữ liệu so sánh" — SRS TH2), không trả Infinity / NaN / 100%.
         */
        public static Metric compare(long total, long previous) {
            Double growth = previous > 0
                    ? BigDecimal.valueOf((total - previous) * 100.0 / previous).setScale(2, RoundingMode.HALF_UP).doubleValue()
                    : null;
            return new Metric(total, previous, growth);
        }
    }

    /** {@code periodDays} = số ngày của khoảng {@code from..to} (tính cả hai đầu). */
    public record Summary(Metric runningCampaigns, Metric pendingApprovals, Metric totalCampaigns, Metric reachedCustomers,
                          int periodDays, String from, String to) {
    }

    public record TrendPoint(String date, long sent, long opens, long clicks, long conversions) {
    }

    public record ChannelStat(Channel channel, long sent, long delivered, long opened, long clicked, long converted) {
    }

    /** Khoảng ngày đã kiểm tra: {@code from ≤ to}, tối đa {@link #MAX_DAYS} ngày. */
    public record Range(LocalDate from, LocalDate to) {

        public int days() {
            return (int) ChronoUnit.DAYS.between(from, to) + 1;
        }

        /** Đầu ngày {@code from} (giờ Lào). */
        Instant start() {
            return from.atStartOfDay(Times.ZONE).toInstant();
        }

        /** Đầu ngày sau {@code to} (giờ Lào) — mốc "cuối kỳ". */
        Instant endExclusive() {
            return to.plusDays(1).atStartOfDay(Times.ZONE).toInstant();
        }

        public static Range of(LocalDate from, LocalDate to, int defaultDays) {
            return of(from, to, defaultDays, LocalDate.now(Times.ZONE));
        }

        /**
         * Thiếu cả hai ⇒ {@code defaultDays} ngày gần nhất tới hôm nay (tương thích tham số cũ {@code periodDays}/{@code days});
         * thiếu {@code to} ⇒ hôm nay; thiếu {@code from} ⇒ 7 ngày tới {@code to}. {@code from > to} hoặc dài quá
         * {@link #MAX_DAYS} ngày ⇒ 400 {@code INVALID_PARAM}.
         */
        static Range of(LocalDate from, LocalDate to, int defaultDays, LocalDate today) {
            if (from == null && to == null) {
                return new Range(today.minusDays(clamp(defaultDays) - 1L), today);
            }
            LocalDate t = to != null ? to : today;
            LocalDate f = from != null ? from : t.minusDays(6);
            if (f.isAfter(t)) {
                throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.dateRange",
                        "Ngày bắt đầu phải trước hoặc bằng ngày kết thúc");
            }
            if (ChronoUnit.DAYS.between(f, t) + 1 > MAX_DAYS) {
                throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.dateRangeTooLong",
                        "Khoảng thời gian tối đa " + MAX_DAYS + " ngày", MAX_DAYS);
            }
            return new Range(f, t);
        }
    }

    /**
     * Chỉ số tại cuối kỳ so với đầu kỳ (đầu ngày {@code from}). Cuối kỳ = bây giờ nếu {@code to} là hôm nay (hoặc sau),
     * ngược lại = hết ngày {@code to}.
     * <ul>
     *   <li>runningCampaigns: số đang chạy tại cuối kỳ (hôm nay: đếm RUNNING) vs tại đầu kỳ, dựng từ HISTORY bằng
     *       {@link CampaignRunState} (QA DEV-016);</li>
     *   <li>pendingApprovals: số chờ duyệt tại cuối kỳ (hôm nay: đếm PENDING_APPROVAL), không so sánh;</li>
     *   <li>totalCampaigns: số đã tạo tới cuối kỳ vs đã tạo trước đầu kỳ.</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public Summary summary(long workspaceId, Range range) {
        Instant now = Instant.now();
        Instant start = range.start();
        boolean live = !range.endExclusive().isBefore(now);
        Instant end = live ? now : range.endExclusive();

        long total = live ? repo.countByWorkspaceId(workspaceId) : repo.countByWorkspaceIdAndCreatedAtBefore(workspaceId, end);
        long before = repo.countByWorkspaceIdAndCreatedAtBefore(workspaceId, start);
        long running = live
                ? repo.countByWorkspaceIdAndStatus(workspaceId, CampaignStatus.RUNNING)
                : CampaignRunState.countRunningAt(repo.findRunStateCandidates(workspaceId, end, CampaignRunState.MAY_HAVE_RUN), end);
        long runningBefore = CampaignRunState.countRunningAt(
                repo.findRunStateCandidates(workspaceId, start, CampaignRunState.MAY_HAVE_RUN), start);
        long pending = live
                ? repo.countByWorkspaceIdAndStatus(workspaceId, CampaignStatus.PENDING_APPROVAL)
                : CampaignRunState.countPendingAt(repo.findRunStateCandidates(workspaceId, end, MAY_HAVE_BEEN_PENDING), end);
        return new Summary(
                Metric.compare(running, runningBefore),
                new Metric(pending, null, null),
                Metric.compare(total, before),
                new Metric(0, null, null),
                range.days(), range.from().toString(), range.to().toString());
    }

    /** Mỗi ngày của khoảng một điểm (chưa có dữ liệu gửi ⇒ 0). */
    public List<TrendPoint> trend(Range range) {
        List<TrendPoint> out = new ArrayList<>(range.days());
        for (LocalDate d = range.from(); !d.isAfter(range.to()); d = d.plusDays(1)) {
            out.add(new TrendPoint(d.toString(), 0, 0, 0, 0));
        }
        return out;
    }

    /** Hiệu quả theo kênh trong khoảng — 0 cho tới khi có engine gửi tin. */
    public List<ChannelStat> channels(Range range) {
        return Arrays.stream(Channel.values()).map(ch -> new ChannelStat(ch, 0, 0, 0, 0, 0)).toList();
    }

    private static int clamp(int days) {
        return Math.max(1, Math.min(MAX_DAYS, days));
    }
}
