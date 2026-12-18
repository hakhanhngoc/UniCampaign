package com.unitel.unicampaign.api.audit;

import com.unitel.unicampaign.api.common.DateParams;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditLogRangeTest {

    private static void check(String from, String to) {
        AuditLogController.checkRange(DateParams.from("from", from), DateParams.to("to", to));
    }

    @Test
    @DisplayName("Nhật ký (SRS BR-17.6): Đến − Từ ≤ 90 ngày hợp lệ; để trống một / cả hai mốc thì không giới hạn")
    void withinLimit() {
        assertThatCode(() -> check("2026-09-19", "2026-12-18")).doesNotThrowAnyException(); // chênh 90 ngày
        assertThatCode(() -> check("2026-12-18", "2026-12-18")).doesNotThrowAnyException();
        assertThatCode(() -> check(null, "2026-12-18")).doesNotThrowAnyException();
        assertThatCode(() -> check("2020-01-01", null)).doesNotThrowAnyException();
        assertThatCode(() -> check(null, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Nhật ký (SRS BR-17.6): chênh 91 ngày ⇒ 400 dateRangeTooLong; Từ > Đến ⇒ 400 dateRange")
    void outOfLimit() {
        assertThatThrownBy(() -> check("2026-09-18", "2026-12-18")).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_PARAM);
            assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.dateRangeTooLong");
        });
        assertThatThrownBy(() -> check("2026-12-18", "2026-12-17")).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.INVALID_PARAM);
            assertThat(e.getMessageKey()).isEqualTo("error.INVALID_PARAM.dateRange");
        });
    }
}
