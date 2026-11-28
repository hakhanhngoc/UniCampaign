package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;

/**
 * Một điều kiện lọc của tệp QUERY (lưu JSONB trong LADS_SEGMENT.CONDITIONS, shape = FE SegmentCondition).
 * {@code value} luôn là chuỗi (IN: phân tách bằng dấu phẩy); {@code valueTo} chỉ dùng cho BETWEEN;
 * {@code join} của điều kiện đầu tiên bị bỏ qua.
 */
public record SegmentCondition(String field, ConditionOperator operator, String value, String valueTo, ConditionJoin join) {
}
