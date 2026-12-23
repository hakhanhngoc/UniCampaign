package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.audience.Audience;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/**
 * Các dòng / cột của tệp SUBTRACT và AUDIENCE (V32) — chỉ {@link Segment} dùng. Bảng 1–1 LADS_SEGMENT_SUBTRACT /
 * LADS_SEGMENT_AUDIENCE chỉ có dòng với tệp đúng loại (cột đều null = không có).
 */
public final class SegmentPartsRows {

    private SegmentPartsRows() {
    }

    static final String SUBTRACT_TABLE = "LADS_SEGMENT_SUBTRACT";
    static final String AUDIENCE_TABLE = "LADS_SEGMENT_AUDIENCE";

    /** Tệp gốc A của tệp SUBTRACT (id + tên chụp lúc tạo). */
    @Embeddable
    public static class SubtractBase {

        @Column(table = SUBTRACT_TABLE, name = "BASE_SEGMENT_ID")
        private Long baseId;

        @Column(table = SUBTRACT_TABLE, name = "BASE_NAME", length = 255)
        private String baseName;

        protected SubtractBase() {
        }

        SubtractBase(long baseId, String baseName) {
            this.baseId = baseId;
            this.baseName = baseName;
        }

        long baseId() {
            return baseId == null ? 0 : baseId;
        }

        String baseName() {
            return baseName;
        }
    }

    /** Một tệp loại trừ B — LADS_SEGMENT_SUBTRACT_EXCLUDE. */
    @Embeddable
    public static class SubtractRef {

        @Column(name = "EXCLUDED_SEGMENT_ID", nullable = false)
        private long id;

        @Column(name = "EXCLUDED_NAME", length = 255)
        private String name;

        protected SubtractRef() {
        }

        SubtractRef(SubtractSource.Ref r) {
            this.id = r.id();
            this.name = r.name();
        }

        SubtractSource.Ref toRecord() {
            return new SubtractSource.Ref(id, name);
        }
    }

    /** Bảng nguồn của request Audience. */
    @Embeddable
    public static class AudienceTable {

        @Column(table = AUDIENCE_TABLE, name = "TABLE_NAME", length = 255)
        private String tableName;

        protected AudienceTable() {
        }

        /** tableName null vẫn phải có dòng → lưu chuỗi rỗng. */
        AudienceTable(String tableName) {
            this.tableName = tableName == null ? "" : tableName;
        }

        String tableName() {
            return tableName;
        }
    }

    /** Một cột chọn — LADS_SEGMENT_AUDIENCE_COLUMN. */
    @Embeddable
    public static class AudienceColumn {

        @Column(name = "COLUMN_NAME", length = 255)
        private String columnName;

        @Enumerated(EnumType.STRING)
        @Column(name = "DATA_TYPE", length = 16)
        private Audience.DataType dataType;

        @Column(name = "TARGET_FIELD", length = 64)
        private String targetField;

        protected AudienceColumn() {
        }

        AudienceColumn(Audience.SelectedColumn c) {
            this.columnName = c.columnName();
            this.dataType = c.dataType();
            this.targetField = c.targetField();
        }

        Audience.SelectedColumn toRecord() {
            return new Audience.SelectedColumn(columnName, dataType, targetField);
        }
    }

    /** Một điều kiện — LADS_SEGMENT_AUDIENCE_CONDITION. */
    @Embeddable
    public static class AudienceCondition {

        @Column(name = "COLUMN_NAME", length = 255)
        private String columnName;

        @Enumerated(EnumType.STRING)
        @Column(name = "OPERATOR", length = 24)
        private Audience.Operator operator;

        @Enumerated(EnumType.STRING)
        @Column(name = "DATA_TYPE", length = 16)
        private Audience.DataType dataType;

        @Enumerated(EnumType.STRING)
        @Column(name = "LOGICAL_OPERATOR", length = 8)
        private Audience.Logical logicalOperator;

        @Column(name = "COND_VALUE", columnDefinition = "TEXT")
        private String value;

        protected AudienceCondition() {
        }

        AudienceCondition(Audience.Condition c) {
            this.columnName = c.columnName();
            this.operator = c.operator();
            this.dataType = c.dataType();
            this.logicalOperator = c.logicalOperator();
            this.value = c.value();
        }

        Audience.Condition toRecord() {
            return new Audience.Condition(columnName, operator, dataType, logicalOperator, value);
        }
    }
}
