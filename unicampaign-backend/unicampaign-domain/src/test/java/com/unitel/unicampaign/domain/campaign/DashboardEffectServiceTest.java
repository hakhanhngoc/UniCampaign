package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.DashboardEffectService.CampaignEffect;
import com.unitel.unicampaign.domain.campaign.DashboardEffectService.Effectiveness;
import com.unitel.unicampaign.domain.campaign.DashboardEffectService.GroupEffect;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DashboardEffectServiceTest {

    static CampaignEffect row(long id, String group, String goal, long sent, long failed, long spent) {
        return new CampaignEffect(id, String.format("CP%05d", id), "C" + id, CampaignMode.OFFICIAL, group, goal, sent, failed,
                DashboardEffectService.rate(sent, failed), BigDecimal.valueOf(spent));
    }

    @Test
    @DisplayName("Top: 5 tỷ lệ gửi thành công cao nhất, kém nhất lấy trong phần còn lại; hoà tỷ lệ thì gửi nhiều đứng trước")
    void ranking() {
        List<CampaignEffect> rows = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            rows.add(row(i, null, null, i * 10L, 10, 100));        // tỷ lệ tăng dần theo i
        }
        rows.add(row(9, null, null, 80, 10, 100));                 // hoà cả tỷ lệ lẫn số gửi với #8 → xếp theo mã
        rows.add(row(10, null, null, 0, 0, 0));                    // chưa có tin chốt kết quả → không xếp hạng

        Effectiveness e = DashboardEffectService.of(rows);

        assertThat(e.best()).extracting(CampaignEffect::id).containsExactly(8L, 9L, 7L, 6L, 5L);
        assertThat(e.worst()).extracting(CampaignEffect::id).containsExactly(1L, 2L, 3L, 4L);
        assertThat(e.sent()).isEqualTo(440);
        assertThat(e.failed()).isEqualTo(90);
        assertThat(e.spent()).isEqualByComparingTo("900");
    }

    @Test
    @DisplayName("Theo nhóm / mục tiêu: cộng số gửi và Đã chi; sắp Đã chi giảm dần, nhóm 'không có' (null) cuối khi hoà")
    void grouping() {
        Effectiveness e = DashboardEffectService.of(List.of(
                row(1, "Tết", "Kích hoạt lại", 10, 0, 300),
                row(2, "Tết", null, 5, 5, 200),
                row(3, null, "Kích hoạt lại", 1, 0, 500)));

        assertThat(e.byGroup()).containsExactly(
                new GroupEffect("Tết", 2, 15, 5, BigDecimal.valueOf(500)),
                new GroupEffect(null, 1, 1, 0, BigDecimal.valueOf(500)));
        assertThat(e.byGoal()).extracting(GroupEffect::label).containsExactly("Kích hoạt lại", null);
        assertThat(DashboardEffectService.rate(0, 0)).isNull();
    }
}
