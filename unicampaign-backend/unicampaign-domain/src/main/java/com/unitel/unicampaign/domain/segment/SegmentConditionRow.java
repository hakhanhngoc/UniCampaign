package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Một dòng điều kiện ({@link SegmentCondition}) trong các bảng điều kiện (V32): LADS_SEGMENT_CONDITION,
 * LADS_CAMPAIGN_GOAL_CONDITION, LADS_CAMPAIGN_ACTION_CONDITION — cùng tên cột.
 */
@Embeddable
public class SegmentConditionRow {

    @Column(name = "FIELD", length = 100)
    private String field;

    @Enumerated(EnumType.STRING)
    @Column(name = "OPERATOR", length = 24)
    private ConditionOperator operator;

    @Column(name = "COND_VALUE", columnDefinition = "TEXT")
    private String value;

    @Column(name = "COND_VALUE_TO", columnDefinition = "TEXT")
    private String valueTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "JOIN_OP", length = 8)
    private ConditionJoin join;

    protected SegmentConditionRow() {
    }

    public static SegmentConditionRow of(SegmentCondition c) {
        SegmentConditionRow r = new SegmentConditionRow();
        r.field = c.field();
        r.operator = c.operator();
        r.value = c.value();
        r.valueTo = c.valueTo();
        r.join = c.join();
        return r;
    }

    public SegmentCondition toRecord() {
        return new SegmentCondition(field, operator, value, valueTo, join);
    }

    /** Điều kiện null trong danh sách bị bỏ (cột không lưu được "phần tử null"). */
    public static List<SegmentConditionRow> rows(Collection<SegmentCondition> conditions) {
        List<SegmentConditionRow> out = new ArrayList<>();
        if (conditions != null) {
            for (SegmentCondition c : conditions) {
                if (c != null) {
                    out.add(of(c));
                }
            }
        }
        return out;
    }

    public static List<SegmentCondition> records(Collection<SegmentConditionRow> rows) {
        return rows.stream().map(SegmentConditionRow::toRecord).toList();
    }
}
