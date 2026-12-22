package com.unitel.unicampaign.domain.audience;

import com.unitel.unicampaign.domain.audience.Audience.DataType;
import com.unitel.unicampaign.domain.audience.Audience.Logical;
import com.unitel.unicampaign.domain.audience.Audience.Operator;
import com.unitel.unicampaign.domain.audience.AudienceRequests.RawColumn;
import com.unitel.unicampaign.domain.audience.AudienceRequests.RawCondition;
import com.unitel.unicampaign.domain.audience.AudienceRequests.RawRequest;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AudienceRequestsTest {

    private static final RawColumn PHONE = new RawColumn("isdn", "STRING", "PHONE");

    private static List<String> fields(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::field).toList();
    }

    private static List<String> keys(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::messageKey).toList();
    }

    @Test
    @DisplayName("chuẩn hoá: cắt khoảng trắng, targetField chữ hoa (trống = tên cột), logicalOperator mặc định AND và bỏ ở điều kiện cuối")
    void normalizes() {
        Audience.Request r = AudienceRequests.normalize(new RawRequest(" subscriber_info ",
                List.of(PHONE, new RawColumn(" province ", "string", null)),
                List.of(new RawCondition("age", "greater_than", "INT", null, " 18 "),
                        new RawCondition("active", "IS", "BOOLEAN", "or", "TRUE"),
                        new RawCondition("province", "LIKE", "STRING", "OR", "VTE"))));

        assertThat(r.tableName()).isEqualTo("subscriber_info");
        assertThat(r.selectedColumns()).extracting(Audience.SelectedColumn::targetField).containsExactly("PHONE", "PROVINCE");
        assertThat(r.phoneColumn().columnName()).isEqualTo("isdn");
        assertThat(r.conditions()).extracting(Audience.Condition::logicalOperator)
                .containsExactly(Logical.AND, Logical.OR, null);
        assertThat(r.conditions().get(0).operator()).isEqualTo(Operator.GREATER_THAN);
        assertThat(r.conditions().get(0).value()).isEqualTo("18");
        assertThat(r.conditions().get(1).value()).isEqualTo("true");
    }

    @Test
    @DisplayName("không có điều kiện → conditions là mảng rỗng (tài liệu: gửi [])")
    void noConditions() {
        Audience.Request r = AudienceRequests.normalize(new RawRequest("t", List.of(PHONE), null));
        assertThat(r.conditions()).isEmpty();
    }

    @Test
    @DisplayName("phải có đúng một cột PHONE: thiếu hoặc hai cột → lỗi request.selectedColumns")
    void exactlyOnePhone() {
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t",
                List.of(new RawColumn("a", "STRING", null)), List.of())))
                .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.audiencePhoneColumn"));
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t",
                List.of(PHONE, new RawColumn("msisdn", "STRING", "phone")), List.of())))
                .satisfies(e -> assertThat(fields(e)).containsExactly("request.selectedColumns"));
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t", List.of(), List.of())))
                .satisfies(e -> assertThat(fields(e)).containsExactly("request.selectedColumns"));
    }

    @Test
    @DisplayName("tên bảng / cột lạ (dấu cách, nháy, chấm phẩy) và cột trùng bị từ chối")
    void rejectsBadIdentifiers() {
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t; drop table x",
                List.of(PHONE, new RawColumn("a'b", "STRING", null), new RawColumn("ISDN", "STRING", null)), List.of())))
                .satisfies(e -> assertThat(fields(e)).contains("request.tableName", "request.selectedColumns[1].columnName",
                        "request.selectedColumns[2].columnName"));
    }

    @Test
    @DisplayName("toán tử không hợp kiểu (LIKE trên INT) → error.validation.audienceOperator kèm tên toán tử và kiểu")
    void operatorTypeRule() {
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t", List.of(PHONE),
                List.of(new RawCondition("age", "LIKE", "INT", null, "1")))))
                .satisfies(e -> {
                    FieldViolation v = ((UniCampaignException) e).getErrors().get(0);
                    assertThat(v.field()).isEqualTo("request.conditions[0].operator");
                    assertThat(v.messageKey()).isEqualTo("error.validation.audienceOperator");
                    assertThat(v.args()).containsExactly("LIKE", "INT");
                });
    }

    @Test
    @DisplayName("giá trị phải đúng kiểu: INT tràn, DATE sai định dạng, BOOLEAN khác true/false, rỗng → lỗi theo từng điều kiện")
    void valueTypes() {
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t", List.of(PHONE), List.of(
                new RawCondition("a", "IS", "INT", null, "3000000000"),
                new RawCondition("b", "IS", "DATE", null, "22/12/2026"),
                new RawCondition("c", "IS", "BOOLEAN", null, "yes"),
                new RawCondition("d", "IS", "STRING", null, "  "),
                new RawCondition("e", "IS", "LONG", null, "3000000000"),
                new RawCondition("f", "LESS_THAN", "DOUBLE", null, "1.5"),
                new RawCondition("g", "GREATER_EQUAL_THAN", "DATE", null, "2026-12-22")))))
                .satisfies(e -> assertThat(fields(e)).containsExactly("request.conditions[0].value",
                        "request.conditions[1].value", "request.conditions[2].value", "request.conditions[3].value"));
    }

    @Test
    @DisplayName("quá " + AudienceRequests.MAX_CONDITIONS + " điều kiện → lỗi range; logicalOperator lạ → lỗi")
    void limits() {
        List<RawCondition> many = new ArrayList<>(Collections.nCopies(AudienceRequests.MAX_CONDITIONS + 1,
                new RawCondition("a", "IS", "STRING", "AND", "x")));
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t", List.of(PHONE), many)))
                .satisfies(e -> assertThat(fields(e)).containsExactly("request.conditions"));
        assertThatThrownBy(() -> AudienceRequests.normalize(new RawRequest("t", List.of(PHONE), List.of(
                new RawCondition("a", "IS", "STRING", "XOR", "x"), new RawCondition("b", "IS", "STRING", null, "y")))))
                .satisfies(e -> assertThat(fields(e)).containsExactly("request.conditions[0].logicalOperator"));
    }

    @Test
    @DisplayName("kiểu cột catalog chuẩn hoá: varchar → STRING, bigint → LONG, decimal(10,2) → DOUBLE, datetime → DATE, tinyint → INT")
    void dataTypeNormalize() {
        assertThat(DataType.normalize("varchar(20)")).isEqualTo(DataType.STRING);
        assertThat(DataType.normalize("BIGINT")).isEqualTo(DataType.LONG);
        assertThat(DataType.normalize("decimal(10,2)")).isEqualTo(DataType.DOUBLE);
        assertThat(DataType.normalize("datetime")).isEqualTo(DataType.DATE);
        assertThat(DataType.normalize("tinyint")).isEqualTo(DataType.INT);
        assertThat(DataType.normalize(null)).isEqualTo(DataType.STRING);
    }
}
