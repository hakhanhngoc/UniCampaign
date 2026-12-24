package com.unitel.unicampaign.domain.contact;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ContactPolicyServiceTest {

    @Test
    @DisplayName("Đầu số: 020 / 20 / +856 20 / 0085620 đều chuẩn hoá về 85620; chữ hoặc quá ngắn / dài → không hợp lệ")
    void prefix() {
        assertThat(ContactPolicyService.prefix("020")).contains("85620");
        assertThat(ContactPolicyService.prefix("20")).contains("85620");
        assertThat(ContactPolicyService.prefix("+856 20")).contains("85620");
        assertThat(ContactPolicyService.prefix("0085620")).contains("85620");
        assertThat(ContactPolicyService.prefix("8562055")).contains("8562055");
        assertThat(ContactPolicyService.prefix("2O")).isEmpty();
        assertThat(ContactPolicyService.prefix("85620123456789")).isEmpty();
    }

    @Test
    @DisplayName("Lưu: chuẩn hoá đầu số, bỏ mã trùng; ngưỡng ngoài 1–1000, mã ACT_STATUS sai → 400 liệt kê từng trường, không ghi")
    void update() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ContactPolicyService s = new ContactPolicyService(jdbc);

        ContactPolicy p = s.update(3, 10, "02, 03 02", "020;030 ", "sa");
        assertThat(p.blockedActStatus()).containsExactly("02", "03");
        assertThat(p.unitelPrefixes()).containsExactly("85620", "85630");
        assertThat(p.unitel("8562055551234")).isTrue();
        assertThat(p.unitel("856215551234")).isFalse();

        assertThatThrownBy(() -> s.update(0, 1001, "0 2'", "abc", "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(e.getErrors()).extracting(FieldViolation::field)
                            .containsExactly("freqCapDay", "freqCapWeek", "blockedActStatus", "unitelPrefixes");
                });
    }

    @Test
    @DisplayName("Tắt hết: không kiểm đầu số; mốc tuần là thứ Hai 00:00 giờ Lào")
    void offAndWeek() {
        assertThat(ContactPolicy.OFF.unitel("856301234567")).isTrue();
        // 2026-12-24 là thứ Năm → thứ Hai 21/12 00:00 (+07) = 20/12 17:00Z
        assertThat(ContactGuard.startOfWeek(Instant.parse("2026-12-24T10:00:00Z"))).isEqualTo(Instant.parse("2026-12-20T17:00:00Z"));
        assertThat(ContactGuard.startOfDay(Instant.parse("2026-12-24T18:00:00Z"))).isEqualTo(Instant.parse("2026-12-24T17:00:00Z"));
    }

    @Test
    @DisplayName("Lọc khi import: chỉ giữ số đúng đầu số Unitel; không cấu hình mã ACT_STATUS → không chạm DB")
    void importFilter() {
        ContactPolicy p = new ContactPolicy(null, null, List.of(), List.of("85620"), null, null);
        assertThat(ContactGuard.unitelOnly(List.of("8562011111111", "85630111111"), p)).containsExactly("8562011111111");
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        assertThat(new ContactGuard(jdbc, new ContactPolicyService(jdbc)).removeBlockedMembers(1L, p)).isZero();
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
