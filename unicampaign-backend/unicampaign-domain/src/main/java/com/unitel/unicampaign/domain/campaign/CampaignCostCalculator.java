package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.pricing.ActionType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * Chi phí dự kiến = Σ (nhóm không phải đối chứng) số người nhận × Σ đơn giá các bước, theo bảng giá LOCKED.
 * Số người nhận của nhóm = target × tỉ lệ phân bổ %. Phí theo thời gian (timePrice) chưa tính — engine đợt 3.
 */
public final class CampaignCostCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private CampaignCostCalculator() {
    }

    public static BigDecimal expectedCost(long targetCount, List<ActionGroup> groups, Map<ActionType, BigDecimal> unitPrices) {
        BigDecimal total = BigDecimal.ZERO;
        if (groups == null) {
            return total;
        }
        for (ActionGroup g : groups) {
            if (g == null || g.isControl() || g.actions() == null) {
                continue;
            }
            BigDecimal recipients = BigDecimal.valueOf(targetCount).multiply(BigDecimal.valueOf(g.allocationPercent()))
                    .divide(HUNDRED, 4, RoundingMode.HALF_UP);
            BigDecimal perRecipient = BigDecimal.ZERO;
            for (CampaignAction a : g.actions()) {
                if (a != null && a.type() != null) {
                    perRecipient = perRecipient.add(unitPrices.getOrDefault(a.type(), BigDecimal.ZERO));
                }
            }
            total = total.add(recipients.multiply(perRecipient));
        }
        return total.setScale(0, RoundingMode.HALF_UP);
    }
}
