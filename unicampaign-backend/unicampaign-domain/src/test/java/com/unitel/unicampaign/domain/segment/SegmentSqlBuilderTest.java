package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentSqlBuilderTest {

    static SegmentCondition c(String f, ConditionOperator op, String v, String to, ConditionJoin j) {
        return new SegmentCondition(f, op, v, to, j);
    }

    @Test
    @DisplayName("Ghép AND/OR theo thứ tự, giá trị bind tham số đúng kiểu, NEQ dùng IS DISTINCT FROM")
    void buildsParameterizedWhere() {
        SqlFilter f = SegmentSqlBuilder.build(List.of(
                c("act_status", ConditionOperator.EQ, "00", null, ConditionJoin.AND),
                c("t_org_charge", ConditionOperator.BETWEEN, "50000", "30000", ConditionJoin.AND),
                c("data_package", ConditionOperator.NEQ, "10K3", null, ConditionJoin.OR),
                c("active_umoney", ConditionOperator.EQ, "TRUE", null, ConditionJoin.AND)));
        assertThat(f.where()).isEqualTo("(act_status = ?) AND (t_org_charge BETWEEN ? AND ?) "
                + "OR (data_package IS DISTINCT FROM ?) AND (active_umoney = ?)");
        assertThat(f.params()).containsExactly("00", new BigDecimal("30000"), new BigDecimal("50000"), "10K3",
                Boolean.TRUE);
    }

    @Test
    @DisplayName("Thuộc tính ngày (cột TIMESTAMPTZ như active_datetime) so theo ngày: col::date, tham số LocalDate")
    void dateAttributeComparesByDay() {
        SqlFilter f = SegmentSqlBuilder.build(List.of(
                c("active_datetime", ConditionOperator.EQ, "2026-01-31", null, ConditionJoin.AND),
                c("active_datetime", ConditionOperator.IS_NULL, null, null, ConditionJoin.OR)));
        assertThat(f.where()).isEqualTo("(active_datetime::date = ?) OR (active_datetime::date IS NULL)");
        assertThat(f.params()).containsExactly(java.time.LocalDate.of(2026, 1, 31));
    }

    @Test
    @DisplayName("IN tách theo dấu phẩy, IS_NULL không có tham số")
    void inAndIsNull() {
        SqlFilter f = SegmentSqlBuilder.build(List.of(
                c("province_code_active", ConditionOperator.IN, "VTE, LPB,", null, ConditionJoin.AND),
                c("gender", ConditionOperator.IS_NULL, null, null, ConditionJoin.AND)));
        assertThat(f.where()).isEqualTo("(province_code_active IN (?, ?)) AND (gender IS NULL)");
        assertThat(f.params()).containsExactly("VTE", "LPB");
    }

    @Test
    @DisplayName("Số thuê bao: giá trị chuẩn hoá về 856… (020…, thiếu mã nước, +856…), IN từng số; không phải số → 400")
    void isdnIsNormalized() {
        SqlFilter f = SegmentSqlBuilder.build(List.of(
                c("isdn", ConditionOperator.EQ, "020 5555 1234", null, ConditionJoin.AND),
                c("isdn", ConditionOperator.IN, "8562055551235, 2055551236, +856 30 555 1237", null, ConditionJoin.OR)));
        assertThat(f.where()).isEqualTo("(isdn = ?) OR (isdn IN (?, ?, ?))");
        assertThat(f.params()).containsExactly("8562055551234", "8562055551235", "8562055551236", "856305551237");
        assertThat(SegmentSqlBuilder.preview(List.of(c("isdn", ConditionOperator.NEQ, "02055551234", null, ConditionJoin.AND))))
                .contains("(isdn IS DISTINCT FROM '8562055551234')");
        assertThatThrownBy(() -> SegmentSqlBuilder.build(List.of(
                c("isdn", ConditionOperator.EQ, "abc", null, ConditionJoin.AND),
                c("isdn", ConditionOperator.IN, "8562055551234, 12", null, ConditionJoin.AND))))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.field())
                        .containsExactly("conditions[0].value", "conditions[1].value"));
    }

    @Test
    @DisplayName("Thuộc tính lạ (thử chèn SQL), phép so sánh sai kiểu, giá trị sai → 400 kèm từng trường")
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> SegmentSqlBuilder.build(List.of(
                c("isdn; DROP TABLE x", ConditionOperator.EQ, "1", null, ConditionJoin.AND),
                c("gender", ConditionOperator.GT, "M", null, ConditionJoin.AND),
                c("g_volume", ConditionOperator.EQ, "abc", null, ConditionJoin.AND),
                c("active_datetime", ConditionOperator.GTE, "31/01/2026", null, ConditionJoin.AND))))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.field())
                        .containsExactly("conditions[0].field", "conditions[1].operator", "conditions[2].value",
                                "conditions[3].value"));
    }

    @Test
    @DisplayName("Xem SQL: cùng WHERE với bản chạy thật, giá trị điền sẵn đúng kiểu, mỗi điều kiện một dòng")
    void previewInlinesValues() {
        String sql = SegmentSqlBuilder.preview(List.of(
                c("act_status", ConditionOperator.EQ, "00", null, ConditionJoin.AND),
                c("t_org_charge", ConditionOperator.BETWEEN, "50000", "30000.5", ConditionJoin.AND),
                c("province_code_active", ConditionOperator.IN, "VTE, LPB", null, ConditionJoin.OR),
                c("active_umoney", ConditionOperator.EQ, "true", null, ConditionJoin.AND),
                c("gender", ConditionOperator.IS_NULL, null, null, ConditionJoin.AND)));
        assertThat(sql).isEqualTo("""
                SELECT isdn
                FROM lads_subscriber_snapshot
                WHERE day = :snapshot_day  -- ngày dữ liệu mới nhất
                  AND ((act_status = '00')
                    AND (t_org_charge BETWEEN 30000.5 AND 50000)
                     OR (province_code_active IN ('VTE', 'LPB'))
                    AND (active_umoney = TRUE)
                    AND (gender IS NULL))""");
    }

    @Test
    @DisplayName("Xem SQL: dấu nháy trong giá trị được nhân đôi, ngày thành DATE '…', số không ra dạng mũ")
    void previewEscapesLiterals() {
        String sql = SegmentSqlBuilder.preview(List.of(
                c("gender", ConditionOperator.NEQ, "x' OR '1'='1", null, ConditionJoin.AND)));
        assertThat(sql).endsWith("AND ((gender IS DISTINCT FROM 'x'' OR ''1''=''1'))");
        assertThat(SegmentSqlBuilder.literal(java.time.LocalDate.of(2026, 1, 31))).isEqualTo("DATE '2026-01-31'");
        assertThat(SegmentSqlBuilder.literal(new BigDecimal("1E+3"))).isEqualTo("1000");
    }

    @Test
    @DisplayName("Xem SQL: điều kiện sai → 400 kèm từng trường như khi tạo tệp")
    void previewRejectsInvalid() {
        assertThatThrownBy(() -> SegmentSqlBuilder.preview(List.of(
                c("g_volume", ConditionOperator.GT, "", null, ConditionJoin.AND))))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.field()).containsExactly("conditions[0].value"));
    }

    @Test
    @DisplayName("Danh sách điều kiện rỗng → 400")
    void rejectsEmpty() {
        assertThatThrownBy(() -> SegmentSqlBuilder.build(List.of())).isInstanceOf(UniCampaignException.class);
    }

    // ───────────── Điều kiện hành trình chiến dịch (điều kiện gửi / điều kiện đạt) ─────────────

    @Test
    @DisplayName("Hành trình: đăng ký gói = EXISTS trên lads_stg_f013 từ mốc bắt đầu hành trình (bind UTC), ≠ = NOT EXISTS")
    void journeyEventExists() {
        Instant start = Instant.parse("2027-01-03T02:00:00Z");
        SqlFilter f = SegmentSqlBuilder.buildJourney(List.of(
                c("g_volume", ConditionOperator.GT, "0", null, ConditionJoin.AND),
                c("vas_registered", ConditionOperator.EQ, " 10K6S ", null, ConditionJoin.OR),
                c("vas_registered", ConditionOperator.NEQ, "10K3", null, ConditionJoin.AND)), start);
        assertThat(f.where()).isEqualTo("(g_volume > ?)"
                + " OR (EXISTS (SELECT 1 FROM lads_stg_f013 e WHERE e.isdn = lads_subscriber_snapshot.isdn"
                + " AND e.vas_service = ? AND e.sta_datetime >= ?))"
                + " AND (NOT EXISTS (SELECT 1 FROM lads_stg_f013 e WHERE e.isdn = lads_subscriber_snapshot.isdn"
                + " AND e.vas_service = ? AND e.sta_datetime >= ?))");
        OffsetDateTime utc = OffsetDateTime.ofInstant(start, ZoneOffset.UTC);
        assertThat(f.params()).containsExactly(new BigDecimal("0"), "10K6S", utc, "10K3", utc);
    }

    @Test
    @DisplayName("Mục tiêu theo từng khách: sự kiện so với cột số thuê bao / thời điểm nhận tin của câu ngoài, không bind mốc chung")
    void goalEventUsesOuterColumns() {
        SqlFilter f = SegmentSqlBuilder.buildGoal(List.of(
                c("g_volume", ConditionOperator.GT, "0", null, ConditionJoin.AND),
                c("vas_registered", ConditionOperator.IN, "10K6S, 10K3", null, ConditionJoin.OR)), "b.s_isdn", "b.s_first_sent");
        assertThat(f.where()).isEqualTo("(g_volume > ?)"
                + " OR (EXISTS (SELECT 1 FROM lads_stg_f013 e WHERE e.isdn = b.s_isdn"
                + " AND e.vas_service IN (?, ?) AND e.sta_datetime >= b.s_first_sent))");
        assertThat(f.params()).containsExactly(new BigDecimal("0"), "10K6S", "10K3");
        assertThatThrownBy(() -> SegmentSqlBuilder.buildGoal(List.of(c("khong_co", ConditionOperator.EQ, "1", null,
                ConditionJoin.AND)), "b.s_isdn", "b.s_first_sent"))
                .isInstanceOf(UniCampaignException.class)
                .satisfies(e -> assertThat(((UniCampaignException) e).getErrors().get(0).field()).isEqualTo("goal.conditions[0].field"));
    }

    @Test
    @DisplayName("Hành trình: IN = đăng ký một trong các gói; xem SQL hiện mốc :journey_start")
    void journeyPreview() {
        String sql = SegmentSqlBuilder.previewJourney(List.of(
                c("g_volume", ConditionOperator.EQ, "0", null, ConditionJoin.AND),
                c("vas_registered", ConditionOperator.IN, "10K6S, 10K7", null, ConditionJoin.AND)));
        assertThat(sql).isEqualTo("""
                SELECT isdn
                FROM lads_subscriber_snapshot
                WHERE day = :snapshot_day  -- ngày dữ liệu mới nhất
                  AND ((g_volume = 0)
                    AND (EXISTS (SELECT 1 FROM lads_stg_f013 e WHERE e.isdn = lads_subscriber_snapshot.isdn \
                AND e.vas_service IN ('10K6S', '10K7') AND e.sta_datetime >= :journey_start)))""");
    }

    @Test
    @DisplayName("Thuộc tính sự kiện không dùng được cho tệp QUERY; phép so sánh ngoài =, ≠, thuộc → 400")
    void eventAttributeScope() {
        assertThatThrownBy(() -> SegmentSqlBuilder.build(List.of(
                c("vas_registered", ConditionOperator.EQ, "10K6S", null, ConditionJoin.AND))))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.field()).containsExactly("conditions[0].field"));
        assertThat(SegmentSqlBuilder.validateJourney(List.of(
                c("vas_registered", ConditionOperator.GT, "10K6S", null, ConditionJoin.AND),
                c("vas_registered", ConditionOperator.EQ, " ", null, ConditionJoin.AND)), "goal.conditions"))
                .extracting(v -> v.field()).containsExactly("goal.conditions[0].operator", "goal.conditions[1].value");
    }

    @Test
    @DisplayName("Kiểm tra điều kiện hành trình: rỗng / null hợp lệ (không lọc); lỗi mang đường dẫn trường của bước")
    void validateJourneyPaths() {
        assertThat(SegmentSqlBuilder.validateJourney(null, "x")).isEmpty();
        assertThat(SegmentSqlBuilder.validateJourney(List.of(), "x")).isEmpty();
        assertThat(SegmentSqlBuilder.validateJourney(List.of(
                c("g_volume", ConditionOperator.EQ, "0", null, ConditionJoin.AND),
                c("g_volume", ConditionOperator.IS_NULL, null, null, ConditionJoin.OR)), "x")).isEmpty();
        assertThat(SegmentSqlBuilder.validateJourney(List.of(
                c("khong_co", ConditionOperator.EQ, "1", null, ConditionJoin.AND)), "actionGroups[1].actions[2].sendConditions"))
                .extracting(v -> v.field()).containsExactly("actionGroups[1].actions[2].sendConditions[0].field");
    }
}
