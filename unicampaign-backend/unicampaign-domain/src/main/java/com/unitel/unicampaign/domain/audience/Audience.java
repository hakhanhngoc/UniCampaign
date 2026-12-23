package com.unitel.unicampaign.domain.audience;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Kiểu dữ liệu của Audience API — "Tài liệu API tích hợp" (Service BCCS3 Audience). Tên trường giữ đúng JSON của API
 * (định dạng request / phản hồi theo bộ Postman của nhà phát triển, đã dùng ở LaoAds): cột {@code {columnName, dataType,
 * targetField}}, điều kiện {@code {columnName, operator, dataType, logicalOperator, value}}.
 */
public final class Audience {

    private Audience() {
    }

    /** Kiểu dữ liệu đã chuẩn hoá theo tài liệu (mục 4.1). */
    public enum DataType {
        BOOLEAN, INT, LONG, DOUBLE, DATE, STRING;

        /** Chuẩn hoá kiểu cột catalog trả về (MySQL / Hive viết thường "varchar(20)", "bigint", "decimal(10,2)"…). */
        public static DataType normalize(String raw) {
            String t = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            int paren = t.indexOf('(');
            if (paren >= 0) {
                t = t.substring(0, paren).trim();
            }
            return switch (t) {
                case "boolean", "bool", "bit" -> BOOLEAN;
                case "int", "integer", "smallint", "tinyint", "mediumint" -> INT;
                case "long", "bigint" -> LONG;
                case "double", "float", "real", "decimal", "numeric", "number" -> DOUBLE;
                case "date", "datetime", "timestamp" -> DATE;
                default -> STRING;
            };
        }
    }

    /** Operator theo bảng mục 4.2 của tài liệu, kèm các kiểu dữ liệu hợp lệ. */
    public enum Operator {
        IS(Set.of(DataType.values())),
        NOT(Set.of(DataType.values())),
        LIKE(Set.of(DataType.STRING)),
        NOT_LIKE(Set.of(DataType.STRING)),
        GREATER_THAN(Set.of(DataType.INT, DataType.LONG, DataType.DOUBLE, DataType.DATE, DataType.STRING)),
        GREATER_EQUAL_THAN(Set.of(DataType.INT, DataType.LONG, DataType.DOUBLE, DataType.DATE, DataType.STRING)),
        LESS_THAN(Set.of(DataType.INT, DataType.LONG, DataType.DOUBLE, DataType.DATE, DataType.STRING)),
        LESS_EQUAL_THAN(Set.of(DataType.INT, DataType.LONG, DataType.DOUBLE, DataType.DATE, DataType.STRING));

        private final Set<DataType> types;

        Operator(Set<DataType> types) {
            this.types = types;
        }

        public boolean accepts(DataType t) {
            return types.contains(t);
        }
    }

    public enum Logical { AND, OR }

    /** targetField của cột số thuê bao — bắt buộc đúng 1 cột. */
    public static final String PHONE = "PHONE";

    public record Column(String name, DataType dataType) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SelectedColumn(String columnName, DataType dataType, String targetField) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Condition(String columnName, Operator operator, DataType dataType, Logical logicalOperator,
                            String value) {
    }

    /** Request gửi verify / stream; lưu ở LADS_SEGMENT_AUDIENCE (+ _COLUMN, _CONDITION — V32). conditions luôn là mảng. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Request(String tableName, List<SelectedColumn> selectedColumns, List<Condition> conditions) {

        public List<SelectedColumn> columns() {
            return selectedColumns == null ? List.of() : selectedColumns;
        }

        public List<Condition> filters() {
            return conditions == null ? List.of() : conditions;
        }

        /** Cột mang targetField PHONE (request đã chuẩn hoá luôn có đúng 1). */
        public SelectedColumn phoneColumn() {
            return columns().stream().filter(c -> PHONE.equalsIgnoreCase(c.targetField())).findFirst().orElse(null);
        }
    }

    /** Kết quả verify: {@code message} là lý do service trả (có thể rỗng). Service không trả số lượng. */
    public record VerifyResult(boolean valid, String message) {
    }
}
