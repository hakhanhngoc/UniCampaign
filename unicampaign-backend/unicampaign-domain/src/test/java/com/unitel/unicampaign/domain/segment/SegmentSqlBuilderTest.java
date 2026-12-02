package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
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
                c("data_package", ConditionOperator.NEQ, "MONTH", null, ConditionJoin.OR),
                c("infras_data_4g", ConditionOperator.EQ, "TRUE", null, ConditionJoin.AND)));
        assertThat(f.where()).isEqualTo("(act_status = ?) AND (t_org_charge BETWEEN ? AND ?) "
                + "OR (data_package IS DISTINCT FROM ?) AND (infras_data_4g = ?)");
        assertThat(f.params()).containsExactly("00", new BigDecimal("30000"), new BigDecimal("50000"), "MONTH", Boolean.TRUE);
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
    @DisplayName("Thuộc tính lạ (thử chèn SQL), phép so sánh sai kiểu, giá trị sai → 400 kèm từng trường")
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> SegmentSqlBuilder.build(List.of(
                c("isdn; DROP TABLE x", ConditionOperator.EQ, "1", null, ConditionJoin.AND),
                c("gender", ConditionOperator.GT, "M", null, ConditionJoin.AND),
                c("g_volume", ConditionOperator.EQ, "abc", null, ConditionJoin.AND))))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getErrors())
                        .extracting(v -> v.field())
                        .containsExactly("conditions[0].field", "conditions[1].operator", "conditions[2].value"));
    }

    @Test
    @DisplayName("Xem SQL: cùng WHERE với bản chạy thật, giá trị điền sẵn đúng kiểu, mỗi điều kiện một dòng")
    void previewInlinesValues() {
        String sql = SegmentSqlBuilder.preview(List.of(
                c("act_status", ConditionOperator.EQ, "00", null, ConditionJoin.AND),
                c("t_org_charge", ConditionOperator.BETWEEN, "50000", "30000.5", ConditionJoin.AND),
                c("province_code_active", ConditionOperator.IN, "VTE, LPB", null, ConditionJoin.OR),
                c("infras_data_4g", ConditionOperator.EQ, "true", null, ConditionJoin.AND),
                c("gender", ConditionOperator.IS_NULL, null, null, ConditionJoin.AND)));
        assertThat(sql).isEqualTo("""
                SELECT isdn
                FROM lads_subscriber_profile
                WHERE (act_status = '00')
                  AND (t_org_charge BETWEEN 30000.5 AND 50000)
                   OR (province_code_active IN ('VTE', 'LPB'))
                  AND (infras_data_4g = TRUE)
                  AND (gender IS NULL)""");
    }

    @Test
    @DisplayName("Xem SQL: dấu nháy trong giá trị được nhân đôi, ngày thành DATE '…', số không ra dạng mũ")
    void previewEscapesLiterals() {
        String sql = SegmentSqlBuilder.preview(List.of(
                c("gender", ConditionOperator.NEQ, "x' OR '1'='1", null, ConditionJoin.AND)));
        assertThat(sql).endsWith("WHERE (gender IS DISTINCT FROM 'x'' OR ''1''=''1')");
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
}
