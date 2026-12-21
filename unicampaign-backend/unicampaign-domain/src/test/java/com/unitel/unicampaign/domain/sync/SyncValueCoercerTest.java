package com.unitel.unicampaign.domain.sync;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static com.unitel.unicampaign.domain.sync.SyncValueCoercer.coerce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncValueCoercerTest {

    @Test
    @DisplayName("Chuỗi từ Hive → số / true-false / ngày theo kiểu cột đích; chuỗi rỗng ở cột không phải chữ = NULL")
    void stringsFromHive() {
        assertThat(coerce("42", "integer")).isEqualTo(42L);
        assertThat(coerce(" 1500.25 ", "numeric")).isEqualTo(new BigDecimal("1500.25"));
        assertThat(coerce("0", "boolean")).isEqualTo(false);
        assertThat(coerce("TRUE", "boolean")).isEqualTo(true);
        assertThat(coerce("19900215", "date")).isEqualTo(LocalDate.of(1990, 2, 15));
        assertThat(coerce("2026-12-01 23:59:58", "date")).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(coerce("2026-12-01 08:30:00.5", "timestamp without time zone"))
                .isEqualTo(LocalDateTime.of(2026, 12, 1, 8, 30, 0, 500_000_000));
        assertThat(coerce("", "integer")).isNull();
        assertThat(coerce("", "character varying")).isEqualTo("");
    }

    @Test
    @DisplayName("Thời điểm dạng gọn của BI / Kafka: yyyyMMddHHmmss và yyyyMMdd vào cột timestamp")
    void compactTimestamps() {
        assertThat(coerce("20260701093015", "timestamp with time zone")).isEqualTo(LocalDateTime.of(2026, 7, 1, 9, 30, 15));
        assertThat(coerce("20260701", "timestamp without time zone")).isEqualTo(LocalDateTime.of(2026, 7, 1, 0, 0));
        assertThatThrownBy(() -> coerce("20261301093015", "timestamp with time zone")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Ngày / thời điểm gọn nguồn trả dạng số thực (2.02612200107E13, Double) vẫn đọc được; số lẻ thật thì báo lỗi")
    void compactTimestampAsDouble() {
        assertThat(coerce("2.02612200107E13", "timestamp with time zone")).isEqualTo(LocalDateTime.of(2026, 12, 20, 1, 7, 0));
        assertThat(coerce(20261220010700.0, "timestamp without time zone")).isEqualTo(LocalDateTime.of(2026, 12, 20, 1, 7, 0));
        assertThat(coerce("20261220010700.0", "timestamp")).isEqualTo(LocalDateTime.of(2026, 12, 20, 1, 7, 0));
        assertThat(coerce(2.0261220E7, "date")).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(coerce("2.026122E7", "timestamp")).isEqualTo(LocalDateTime.of(2026, 12, 20, 0, 0));
        assertThat(coerce("2026-12-20 01:07:00.5", "timestamp")).isEqualTo(LocalDateTime.of(2026, 12, 20, 1, 7, 0, 500_000_000));
        assertThatThrownBy(() -> coerce("2.0261220010700E13x", "timestamp")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> coerce("2.02612200107E12", "timestamp")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Số từ Oracle → cờ boolean / chữ; số lẻ vào cột nguyên làm tròn như PostgreSQL")
    void numbersFromOracle() {
        assertThat(coerce(new BigDecimal("1"), "boolean")).isEqualTo(true);
        assertThat(coerce(new BigDecimal("0"), "boolean")).isEqualTo(false);
        assertThat(coerce(new BigDecimal("856201234567"), "character varying")).isEqualTo("856201234567");
        assertThat(coerce(new BigDecimal("1E+3"), "text")).isEqualTo("1000");
        assertThat(coerce(3.6d, "bigint")).isEqualTo(4L);
        assertThat(coerce(Timestamp.valueOf("2026-01-31 10:00:00"), "date")).isEqualTo(LocalDate.of(2026, 1, 31));
        assertThat(coerce(java.sql.Date.valueOf("2026-01-31"), "timestamp without time zone"))
                .isEqualTo(LocalDateTime.of(2026, 1, 31, 0, 0));
    }

    @Test
    @DisplayName("Không đổi được kiểu → báo lỗi kèm giá trị; kiểu đích lạ giữ nguyên giá trị")
    void invalid() {
        assertThatThrownBy(() -> coerce("abc", "integer")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("abc");
        assertThatThrownBy(() -> coerce("maybe", "boolean")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> coerce("31/12/2026", "date")).isInstanceOf(IllegalArgumentException.class);
        assertThat(coerce("{\"a\":1}", "jsonb")).isEqualTo("{\"a\":1}");
        assertThat(coerce(null, "integer")).isNull();
    }
}
