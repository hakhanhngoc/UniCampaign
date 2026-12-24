package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.CampaignSendStats;
import com.unitel.unicampaign.domain.campaign.DashboardService.Range;
import com.unitel.unicampaign.domain.settings.GoalCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Khối "Chi phí và hiệu quả" của Dashboard workspace (SRS UC-04 trường 13–15, BR-04.5; yêu cầu bổ sung mục 10). Chỉ dùng
 * số đã có: tin gửi thành công / lỗi và Đã chi (V34) theo chiến dịch trong kỳ. Doanh thu, ARPU, chuyển đổi chưa có nguồn,
 * nên ROI chưa tính được: Top chiến dịch tạm xếp theo tỷ lệ gửi thành công (câu hỏi PO Q10.9).
 */
@Service
@RequiredArgsConstructor
public class DashboardEffectService {

    static final int TOP = 5;

    private final CampaignRepository campaigns;
    private final CampaignSendStore sends;
    private final GoalCategoryRepository goalCategories;

    /** {@code successRate} = sent ÷ (sent + failed), null khi chưa có tin nào chốt kết quả. */
    public record CampaignEffect(long id, String code, String name, CampaignMode mode, String group, String goalCategory,
                                 long sent, long failed, Double successRate, BigDecimal spent) {
    }

    /** {@code label} null = chiến dịch không có nhóm / chưa chọn mục tiêu. */
    public record GroupEffect(String label, long campaigns, long sent, long failed, BigDecimal spent) {
    }

    /** Tổng trong kỳ, Top hiệu quả nhất / kém nhất (không trùng nhau), và gom theo nhóm / mục tiêu chuẩn. */
    public record Effectiveness(BigDecimal spent, long sent, long failed, List<CampaignEffect> best,
                                List<CampaignEffect> worst, List<GroupEffect> byGroup, List<GroupEffect> byGoal) {
    }

    @Transactional(readOnly = true)
    public Effectiveness effectiveness(long workspaceId, Range range) {
        Map<Long, CampaignSendStats> stats = sends.perCampaign(workspaceId, range.start(), range.endExclusive());
        Map<Long, String> goalNames = new HashMap<>();
        goalCategories.findAll().forEach(g -> goalNames.put(g.getId(), g.getName()));
        List<CampaignEffect> rows = new ArrayList<>();
        for (Campaign c : campaigns.findAllById(stats.keySet())) {
            if (c.getWorkspaceId() == null || c.getWorkspaceId() != workspaceId) {
                continue;
            }
            CampaignSendStats s = stats.get(c.getId());
            Long goalId = c.getGoal() == null ? null : c.getGoal().categoryId();
            rows.add(new CampaignEffect(c.getId(), c.getCode(), c.getName(), c.getMode(),
                    c.getGroup() == null ? null : c.getGroup().getName(),
                    goalId == null ? null : goalNames.getOrDefault(goalId, "#" + goalId),
                    s.sent(), s.failed(), rate(s.sent(), s.failed()), s.spent()));
        }
        return of(rows);
    }

    static Effectiveness of(List<CampaignEffect> rows) {
        BigDecimal spent = rows.stream().map(CampaignEffect::spent).reduce(BigDecimal.ZERO, BigDecimal::add);
        long sent = rows.stream().mapToLong(CampaignEffect::sent).sum();
        long failed = rows.stream().mapToLong(CampaignEffect::failed).sum();
        // Tốt nhất: tỷ lệ cao, rồi gửi nhiều; kém nhất: lấy trong phần còn lại, tỷ lệ thấp, rồi gửi nhiều
        Comparator<CampaignEffect> byRate = Comparator.comparing(CampaignEffect::successRate);
        List<CampaignEffect> ranked = rows.stream().filter(r -> r.successRate() != null)
                .sorted(byRate.reversed().thenComparing(Comparator.comparingLong(CampaignEffect::sent).reversed())
                        .thenComparing(CampaignEffect::code))
                .toList();
        List<CampaignEffect> best = ranked.stream().limit(TOP).toList();
        List<CampaignEffect> worst = ranked.stream().skip(best.size())
                .sorted(byRate.thenComparing(Comparator.comparingLong(CampaignEffect::sent).reversed())
                        .thenComparing(CampaignEffect::code))
                .limit(TOP).toList();
        return new Effectiveness(spent, sent, failed, best, worst, group(rows, CampaignEffect::group),
                group(rows, CampaignEffect::goalCategory));
    }

    /** Gom theo nhãn; sắp Đã chi giảm dần, rồi số gửi, rồi nhãn (nhóm "không có" xếp cuối khi hoà). */
    static List<GroupEffect> group(List<CampaignEffect> rows, Function<CampaignEffect, String> label) {
        Map<String, Object[]> acc = new LinkedHashMap<>();
        for (CampaignEffect r : rows) {
            Object[] a = acc.computeIfAbsent(label.apply(r), k -> new Object[]{0L, 0L, 0L, BigDecimal.ZERO});
            a[0] = (long) a[0] + 1;
            a[1] = (long) a[1] + r.sent();
            a[2] = (long) a[2] + r.failed();
            a[3] = ((BigDecimal) a[3]).add(r.spent());
        }
        List<GroupEffect> out = new ArrayList<>();
        acc.forEach((k, a) -> out.add(new GroupEffect(k, (long) a[0], (long) a[1], (long) a[2], (BigDecimal) a[3])));
        out.sort(Comparator.comparing(GroupEffect::spent).reversed()
                .thenComparing(Comparator.comparingLong(GroupEffect::sent).reversed())
                .thenComparing(GroupEffect::label, Comparator.nullsLast(Comparator.naturalOrder())));
        return out;
    }

    static Double rate(long sent, long failed) {
        return sent + failed == 0 ? null : (double) sent / (sent + failed);
    }
}
