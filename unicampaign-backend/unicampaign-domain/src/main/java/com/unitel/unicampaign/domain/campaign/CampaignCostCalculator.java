package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuote;
import com.unitel.unicampaign.domain.pricing.PriceQuoteItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Chi phí dự kiến theo SRS BR-06.6 — nguồn tính duy nhất (wizard gọi {@code POST /campaigns/cost-estimate}, lưu / nhân
 * bản gọi lại cùng hàm):
 * <pre>
 * làm tròn( Σ nhóm không đối chứng [ (KH mục tiêu × % phân bổ / 100) × Σ(Đơn giá × Số tin SMS ghép × Số kỳ lặp)
 *                                    + Phí theo thời hạn ] )
 * </pre>
 * Số tin SMS ghép chỉ khác 1 với {@code NOTIFICATION_SMS} ({@link SmsParts}); số kỳ lặp từ {@link ScheduleRuns}.
 * <b>Phí theo thời hạn</b> (tạm làm theo đúng câu chữ SRS, chờ PO — Q7.3): mỗi nhóm cộng một lần phí của từng hành động
 * trong nhóm, theo bảng giá: cố định Kip, hoặc % trên đơn giá của hành động đó — không nhân số KH / số tin / số kỳ.
 * Chưa có bảng giá LOCKED → mọi giá 0 (BR-15.2).
 */
public final class CampaignCostCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Giá một loại hành động trong bảng giá đang áp dụng. */
    public record Price(BigDecimal unitPrice, BigDecimal timePrice, boolean timePricePercentage) {
        static final Price ZERO = new Price(BigDecimal.ZERO, BigDecimal.ZERO, false);

        BigDecimal timeFee() {
            BigDecimal tp = timePrice == null ? BigDecimal.ZERO : timePrice;
            return timePricePercentage ? unit().multiply(tp).divide(HUNDRED, 4, RoundingMode.HALF_UP) : tp;
        }

        public BigDecimal unit() {
            return unitPrice == null ? BigDecimal.ZERO : unitPrice;
        }
    }

    /** Bảng giá đang áp dụng; {@code quoteId} null = chưa có bảng giá LOCKED. */
    public record PriceTable(Long quoteId, String quoteName, Map<ActionType, Price> prices) {
        public static final PriceTable NONE = new PriceTable(null, null, Map.of());

        public Price of(ActionType t) {
            return prices.getOrDefault(t, Price.ZERO);
        }

        /** Bảng giá từ bản LOCKED đang áp dụng; không có → {@link #NONE} (mọi giá 0). */
        public static PriceTable of(java.util.Optional<PriceQuote> active) {
            return active.map(q -> {
                Map<ActionType, Price> m = new java.util.EnumMap<>(ActionType.class);
                for (PriceQuoteItem it : q.getItems()) {
                    m.put(it.getActionType(), new Price(it.getUnitPrice(), it.getTimePrice(),
                            Boolean.TRUE.equals(it.getTimePricePercentage())));
                }
                return new PriceTable(q.getId(), q.getName(), m);
            }).orElse(NONE);
        }
    }

    /** Số tin SMS ghép của một hành động: chỉ {@code NOTIFICATION_SMS} đếm theo nội dung (BR-06.4), còn lại 1. */
    public static int smsParts(CampaignAction a) {
        return a.type() == ActionType.NOTIFICATION_SMS
                ? SmsParts.count(MessageParams.displayText(a.content(), a.trackingLinks() == null ? List.of() : a.trackingLinks()))
                : 1;
    }

    /**
     * Chi phí một lượt gửi của hành động cho một thuê bao = đơn giá × số tin SMS ghép — cùng cách tính với chi phí dự
     * kiến ({@link #estimate}), dùng cho Đã chi (V34). Phí theo thời hạn chỉ áp cho quà viễn thông, chưa được cộng
     * trong bộ máy gửi tin.
     */
    public static BigDecimal messageCost(CampaignAction a, PriceTable table) {
        return table.of(a.type()).unit().multiply(BigDecimal.valueOf(smsParts(a)));
    }

    /** Một hành động: {@code lineCost} = đơn giá × số tin × số kỳ (cho một KH). */
    public record ActionCost(String actionId, ActionType type, BigDecimal unitPrice, int smsParts, int runs,
                             BigDecimal lineCost, BigDecimal timeFee) {
    }

    /** Một nhóm không đối chứng: {@code cost} = recipients × perRecipient + timeFee (chưa làm tròn). */
    public record GroupCost(String groupId, String name, int allocationPercent, BigDecimal recipients,
                            BigDecimal perRecipient, BigDecimal timeFee, BigDecimal cost, List<ActionCost> actions) {
    }

    /**
     * @param total    chi phí dự kiến đã làm tròn tới Kip
     * @param runs     số kỳ lặp dùng trong công thức
     * @param perCycle chiến dịch vô hạn: {@code total} là ước tính cho 1 kỳ (BR-06.6)
     */
    public record CostEstimate(long targetCount, int runs, boolean perCycle, Long priceQuoteId, String priceQuoteName,
                               BigDecimal total, List<GroupCost> groups) {
    }

    private CampaignCostCalculator() {
    }

    public static CostEstimate estimate(long targetCount, List<ActionGroup> groups, ScheduleRuns.Runs runs, PriceTable prices) {
        PriceTable table = prices == null ? PriceTable.NONE : prices;
        List<GroupCost> out = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ActionGroup g : groups == null ? List.<ActionGroup>of() : groups) {
            if (g == null || g.isControl()) {
                continue;
            }
            BigDecimal recipients = BigDecimal.valueOf(targetCount).multiply(BigDecimal.valueOf(g.allocationPercent()))
                    .divide(HUNDRED, 4, RoundingMode.HALF_UP);
            BigDecimal perRecipient = BigDecimal.ZERO;
            BigDecimal timeFee = BigDecimal.ZERO;
            List<ActionCost> actions = new ArrayList<>();
            for (CampaignAction a : g.actions() == null ? List.<CampaignAction>of() : g.actions()) {
                if (a == null || a.type() == null) {
                    continue;
                }
                Price p = table.of(a.type());
                int parts = smsParts(a);
                BigDecimal line = p.unit().multiply(BigDecimal.valueOf((long) parts * runs.count()));
                BigDecimal fee = p.timeFee();
                perRecipient = perRecipient.add(line);
                timeFee = timeFee.add(fee);
                actions.add(new ActionCost(a.id(), a.type(), p.unit(), parts, runs.count(), line, fee));
            }
            BigDecimal cost = recipients.multiply(perRecipient).add(timeFee);
            total = total.add(cost);
            out.add(new GroupCost(g.id(), g.name(), g.allocationPercent(), recipients, perRecipient, timeFee, cost, actions));
        }
        return new CostEstimate(targetCount, runs.count(), runs.perCycle(), table.quoteId(), table.quoteName(),
                total.setScale(0, RoundingMode.HALF_UP), out);
    }

    /** Chiến dịch chạy một lần, chỉ đơn giá — giữ cho chỗ gọi / test cũ. */
    public static BigDecimal expectedCost(long targetCount, List<ActionGroup> groups, Map<ActionType, BigDecimal> unitPrices) {
        Map<ActionType, Price> prices = new java.util.EnumMap<>(ActionType.class);
        unitPrices.forEach((t, v) -> prices.put(t, new Price(v, BigDecimal.ZERO, false)));
        return estimate(targetCount, groups, ScheduleRuns.Runs.ONE, new PriceTable(0L, null, prices)).total();
    }
}
