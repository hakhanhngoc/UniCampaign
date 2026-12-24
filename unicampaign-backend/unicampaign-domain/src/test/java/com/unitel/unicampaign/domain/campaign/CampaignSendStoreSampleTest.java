package com.unitel.unicampaign.domain.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Tập khách của chiến dịch: cả tệp hoặc mẫu ngẫu nhiên (Thử nghiệm)")
class CampaignSendStoreSampleTest {

    @Test
    @DisplayName("Chính thức (không giới hạn): lấy cả tệp, không sắp xếp, chỉ một tham số")
    void wholeSegment() {
        String sql = CampaignSendStore.memberSql(null);
        assertThat(sql).doesNotContain("ORDER BY").doesNotContain("LIMIT");
        List<Object> args = new ArrayList<>();
        CampaignSendStore.memberArgs(args, 7L, 42L, null);
        assertThat(args).containsExactly(42L);
    }

    @Test
    @DisplayName("Thử nghiệm: mẫu ngẫu nhiên theo md5 có muối riêng của chiến dịch, không còn lấy số đầu theo ISDN")
    void randomSample() {
        String sql = CampaignSendStore.memberSql(100L);
        assertThat(sql).contains("ORDER BY md5(isdn || ':mau:' || CAST(? AS TEXT)) LIMIT ?")
                .doesNotContain("ORDER BY isdn");
        List<Object> args = new ArrayList<>();
        CampaignSendStore.memberArgs(args, 7L, 42L, 100L);
        assertThat(args).containsExactly(42L, 7L, 100L);
    }
}
