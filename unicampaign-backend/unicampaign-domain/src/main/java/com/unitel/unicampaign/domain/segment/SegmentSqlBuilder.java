package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeDataType;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionJoin;
import com.unitel.unicampaign.domain.segment.SegmentEnums.ConditionOperator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Điều kiện tệp QUERY → mệnh đề WHERE trên LADS_SUBSCRIBER_PROFILE.
 *
 * <p>An toàn SQL: tên cột chỉ lấy từ {@link SegmentAttribute} (danh sách trắng), phép so sánh từ enum, mọi giá trị
 * người dùng bind qua {@code ?}. Kết hợp theo thứ tự hiển thị, AND ưu tiên hơn OR như SQL chuẩn
 * ({@code a AND b OR c} = {@code (a AND b) OR c}). NEQ dùng {@code IS DISTINCT FROM} để thuê bao chưa có giá trị
 * (NULL) vẫn tính là "khác".
 *
 * <p>Điều kiện HÀNH TRÌNH chiến dịch (điều kiện gửi từng bước, điều kiện đạt mục tiêu — {@link #buildJourney}) dùng
 * cùng cú pháp, thêm thuộc tính sự kiện {@link EventAttribute}: EQ / IN = {@code EXISTS} bản ghi sự kiện có giá trị
 * đó từ mốc bắt đầu hành trình, NEQ = {@code NOT EXISTS}. Câu sinh ra vẫn là WHERE trên LADS_SUBSCRIBER_PROFILE.
 */
public final class SegmentSqlBuilder {

    static final int MAX_CONDITIONS = 20;
    static final int MAX_IN_VALUES = 200;
    static final int MAX_STRING = 64;

    private static final Map<AttributeDataType, Set<ConditionOperator>> ALLOWED = Map.of(
            AttributeDataType.STRING, EnumSet.of(ConditionOperator.EQ, ConditionOperator.NEQ, ConditionOperator.IN,
                    ConditionOperator.IS_NULL),
            AttributeDataType.NUMBER, EnumSet.allOf(ConditionOperator.class),
            AttributeDataType.BOOLEAN, EnumSet.of(ConditionOperator.EQ, ConditionOperator.NEQ, ConditionOperator.IS_NULL),
            AttributeDataType.DATE, EnumSet.complementOf(EnumSet.of(ConditionOperator.IN)),
            AttributeDataType.EVENT, EnumSet.of(ConditionOperator.EQ, ConditionOperator.NEQ, ConditionOperator.IN));

    /** Ảnh chụp thuê bao theo ngày (V20). Câu đếm / dựng thêm {@code day = ?} (ngày mới nhất) trước WHERE này. */
    public static final String PROFILE_TABLE = "lads_subscriber_snapshot";
    /** Ngày dữ liệu trong câu xem trước — khi chạy là ngày mới nhất đã nạp xong. */
    static final String DAY_PLACEHOLDER = ":snapshot_day";

    /** Mốc bắt đầu hành trình trong câu xem trước ({@link #previewJourney}) — engine bind thời điểm thật. */
    private enum Placeholder { JOURNEY_START }

    /**
     * Đo mục tiêu theo từng khách ({@link #buildGoal}): điều kiện sự kiện so với cột của câu ngoài thay vì một mốc chung —
     * {@code isdn} = cột số thuê bao, {@code since} = cột thời điểm khách nhận tin. Tên cột do code truyền vào, không từ
     * người dùng.
     */
    private record ColumnRefs(String isdn, String since) {
    }

    private SegmentSqlBuilder() {
    }

    /**
     * WHERE (không kèm chữ WHERE) + tham số theo đúng thứ tự dấu {@code ?}. {@code readable} là cùng WHERE đó với giá
     * trị đã điền sẵn thành literal, mỗi điều kiện một dòng — CHỈ để người dùng xem, không bao giờ đem chạy.
     */
    public record SqlFilter(String where, List<Object> params, String readable) {
    }

    /** Câu SELECT tương ứng điều kiện (giá trị điền sẵn) để hiển thị. Không cần DB; điều kiện sai → 400 như {@link #build}. */
    public static String preview(List<SegmentCondition> conditions) {
        return selectPreview(build(conditions).readable());
    }

    private static String selectPreview(String readable) {
        return "SELECT isdn\nFROM " + PROFILE_TABLE + "\nWHERE day = " + DAY_PLACEHOLDER + "  -- ngày dữ liệu mới nhất\n  AND ("
                + readable.replace("\n", "\n  ") + ")";
    }

    public static SqlFilter build(List<SegmentCondition> conditions) {
        return build(conditions, false, null, "conditions");
    }

    /**
     * WHERE của điều kiện hành trình cho engine: thuộc tính hồ sơ thuê bao như tệp QUERY, cộng thuộc tính sự kiện
     * ({@link EventAttribute}) chỉ tính bản ghi từ {@code journeyStart} — mốc thuê bao bắt đầu hành trình. Cần ít nhất
     * một điều kiện (danh sách rỗng nghĩa là "không lọc" — bên gọi tự bỏ qua).
     */
    public static SqlFilter buildJourney(List<SegmentCondition> conditions, Instant journeyStart) {
        Objects.requireNonNull(journeyStart, "journeyStart");
        return build(conditions, true, OffsetDateTime.ofInstant(journeyStart, ZoneOffset.UTC), "conditions");
    }

    /**
     * WHERE của điều kiện mục tiêu (AUTO_OCS) khi đo theo từng khách: thuộc tính hồ sơ đọc cột của
     * {@link #PROFILE_TABLE} (câu ngoài tự nối đúng ngày), thuộc tính sự kiện chỉ tính bản ghi của số {@code isdnColumn}
     * từ thời điểm {@code sinceColumn} (lúc khách nhận tin) trở đi.
     */
    public static SqlFilter buildGoal(List<SegmentCondition> conditions, String isdnColumn, String sinceColumn) {
        return build(conditions, true, new ColumnRefs(Objects.requireNonNull(isdnColumn), Objects.requireNonNull(sinceColumn)),
                "goal.conditions");
    }

    /** Câu SELECT của điều kiện hành trình để hiển thị; mốc bắt đầu hành trình hiện thành {@code :journey_start}. */
    public static String previewJourney(List<SegmentCondition> conditions) {
        return selectPreview(build(conditions, true, Placeholder.JOURNEY_START, "conditions").readable());
    }

    /**
     * Kiểm tra điều kiện hành trình, trả lỗi với đường dẫn trường bắt đầu bằng {@code path} (vd
     * {@code goal.conditions}) thay vì ném. Danh sách rỗng / null hợp lệ (không lọc).
     */
    public static List<FieldViolation> validateJourney(List<SegmentCondition> conditions, String path) {
        if (conditions == null || conditions.isEmpty()) {
            return List.of();
        }
        try {
            build(conditions, true, Placeholder.JOURNEY_START, path);
            return List.of();
        } catch (UniCampaignException e) {
            return e.getErrors();
        }
    }

    private static SqlFilter build(List<SegmentCondition> conditions, boolean journey, Object journeyStart, String base) {
        List<FieldViolation> errors = new ArrayList<>();
        if (conditions == null || conditions.isEmpty()) {
            throw UniCampaignException.validation(List.of(new FieldViolation(base, "error.validation.segmentNoCondition",
                    "Cần ít nhất một điều kiện lọc")));
        }
        if (conditions.size() > MAX_CONDITIONS) {
            throw UniCampaignException.validation(List.of(new FieldViolation(base, "error.validation.segmentTooMany",
                    "Tối đa " + MAX_CONDITIONS + " điều kiện", MAX_CONDITIONS)));
        }
        StringBuilder where = new StringBuilder();
        StringBuilder readable = new StringBuilder();
        List<Object> params = new ArrayList<>();
        for (int i = 0; i < conditions.size(); i++) {
            SegmentCondition c = conditions.get(i);
            String path = base + "[" + i + "]";
            String f = c == null ? null : c.field();
            Optional<SegmentAttribute> attr = SegmentAttribute.ofField(f);
            Optional<EventAttribute> event = journey ? EventAttribute.ofField(f) : Optional.empty();
            if (attr.isEmpty() && event.isEmpty()) {
                errors.add(new FieldViolation(path + ".field", "error.validation.segmentField",
                        "Thuộc tính lọc không hợp lệ: " + f, String.valueOf(f)));
                continue;
            }
            String field = attr.map(SegmentAttribute::field).orElseGet(() -> event.get().field());
            AttributeDataType type = attr.map(SegmentAttribute::dataType).orElse(AttributeDataType.EVENT);
            ConditionOperator op = c.operator();
            if (op == null || !ALLOWED.get(type).contains(op)) {
                errors.add(new FieldViolation(path + ".operator", "error.validation.segmentOperator",
                        "Phép so sánh " + op + " không dùng được cho " + field, String.valueOf(op), field));
                continue;
            }
            int mark = params.size();
            String expr;
            try {
                expr = attr.isPresent() ? expression(attr.get(), op, c, params) : eventExpression(event.get(), op, c, journeyStart, params);
            } catch (IllegalArgumentException e) {
                params.subList(mark, params.size()).clear();
                errors.add(new FieldViolation(path + ".value", "error.validation.segmentValue",
                        "Giá trị không hợp lệ cho " + field, field));
                continue;
            }
            if (!where.isEmpty()) {
                boolean or = c.join() == ConditionJoin.OR;
                where.append(or ? " OR " : " AND ");
                readable.append(or ? "\n   OR " : "\n  AND ");
            }
            where.append('(').append(expr).append(')');
            readable.append('(').append(inline(expr, params.subList(mark, params.size()))).append(')');
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        return new SqlFilter(where.toString(), List.copyOf(params), readable.toString());
    }

    /** Thay từng {@code ?} trong biểu thức bằng literal. An toàn vì biểu thức chỉ gồm tên cột, phép so sánh và dấu {@code ?}. */
    private static String inline(String expr, List<Object> values) {
        StringBuilder sb = new StringBuilder(expr.length() + 16 * values.size());
        int k = 0;
        for (int i = 0; i < expr.length(); i++) {
            char ch = expr.charAt(i);
            if (ch == '?') {
                sb.append(literal(values.get(k++)));
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    static String literal(Object v) {
        return switch (v) {
            case String s -> "'" + s.replace("'", "''") + "'";
            case BigDecimal n -> n.toPlainString();
            case Boolean b -> b ? "TRUE" : "FALSE";
            case LocalDate d -> "DATE '" + d + "'";
            case OffsetDateTime t -> "TIMESTAMPTZ '" + t + "'";
            case Placeholder p -> ":journey_start";
            default -> throw new IllegalStateException("Kiểu tham số không hỗ trợ: " + v.getClass());
        };
    }

    /**
     * {@code [NOT] EXISTS (SELECT 1 FROM <bảng sự kiện> e WHERE e.isdn = hồ sơ.isdn AND e.<cột giá trị> = ? AND
     * e.<cột thời gian> >= ?)} — NEQ = NOT EXISTS, IN = một trong các giá trị. Tên bảng / cột lấy từ enum.
     */
    private static String eventExpression(EventAttribute a, ConditionOperator op, SegmentCondition c, Object journeyStart,
                                          List<Object> params) {
        StringBuilder sb = new StringBuilder(op == ConditionOperator.NEQ ? "NOT EXISTS (" : "EXISTS (")
                .append("SELECT 1 FROM ").append(a.table()).append(" e WHERE e.isdn = ")
                .append(journeyStart instanceof ColumnRefs refs ? refs.isdn() : PROFILE_TABLE + ".isdn")
                .append(" AND e.").append(a.valueColumn());
        if (op == ConditionOperator.IN) {
            List<String> raw = Arrays.stream(require(c.value()).split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
            if (raw.isEmpty() || raw.size() > MAX_IN_VALUES) {
                throw new IllegalArgumentException("IN");
            }
            sb.append(" IN (");
            for (int i = 0; i < raw.size(); i++) {
                sb.append(i == 0 ? "?" : ", ?");
                params.add(eventValue(raw.get(i)));
            }
            sb.append(')');
        } else {
            sb.append(" = ?");
            params.add(eventValue(c.value()));
        }
        if (journeyStart instanceof ColumnRefs refs) {
            return sb.append(" AND e.").append(a.timeColumn()).append(" >= ").append(refs.since()).append(')').toString();
        }
        params.add(journeyStart);
        return sb.append(" AND e.").append(a.timeColumn()).append(" >= ?)").toString();
    }

    private static String eventValue(String raw) {
        String v = require(raw).trim();
        if (v.length() > MAX_STRING) {
            throw new IllegalArgumentException("too long");
        }
        return v;
    }

    private static String expression(SegmentAttribute a, ConditionOperator op, SegmentCondition c, List<Object> params) {
        // Thuộc tính ngày có thể là cột TIMESTAMPTZ (vd active_datetime): so theo ngày (giờ phiên = giờ Lào)
        String col = a.dataType() == AttributeDataType.DATE ? a.field() + "::date" : a.field();
        switch (op) {
            case IS_NULL:
                return col + " IS NULL";
            case IN: {
                List<String> raw = Arrays.stream(require(c.value()).split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
                if (raw.isEmpty() || raw.size() > MAX_IN_VALUES) {
                    throw new IllegalArgumentException("IN");
                }
                StringBuilder sb = new StringBuilder(col).append(" IN (");
                for (int i = 0; i < raw.size(); i++) {
                    sb.append(i == 0 ? "?" : ", ?");
                    params.add(convert(a, raw.get(i)));
                }
                return sb.append(')').toString();
            }
            case BETWEEN: {
                Object from = convert(a, c.value());
                Object to = convert(a, c.valueTo());
                if (compare(from, to) > 0) {          // nhập ngược 50..30 → hiểu là 30..50
                    Object t = from;
                    from = to;
                    to = t;
                }
                params.add(from);
                params.add(to);
                return col + " BETWEEN ? AND ?";
            }
            default: {
                params.add(convert(a, c.value()));
                return col + " " + sqlOperator(op) + " ?";
            }
        }
    }

    private static String sqlOperator(ConditionOperator op) {
        return switch (op) {
            case EQ -> "=";
            case NEQ -> "IS DISTINCT FROM";
            case GT -> ">";
            case GTE -> ">=";
            case LT -> "<";
            case LTE -> "<=";
            default -> throw new IllegalStateException(op.name());
        };
    }

    static Object convert(SegmentAttribute a, String raw) {
        String v = require(raw).trim();
        return switch (a.dataType()) {
            case NUMBER -> new BigDecimal(v);           // NumberFormatException là IllegalArgumentException
            case BOOLEAN -> switch (v.toLowerCase(Locale.ROOT)) {
                case "true" -> Boolean.TRUE;
                case "false" -> Boolean.FALSE;
                default -> throw new IllegalArgumentException(v);
            };
            case DATE -> {
                try {
                    yield LocalDate.parse(v);   // yyyy-MM-dd
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException(v, e);
                }
            }
            // Số thuê bao: cột lưu dạng 856…, nên 020 9386 8688 / 2093868688 / +856… đều về cùng một số; không phải số → 400
            case STRING, EVENT -> {
                if (a == SegmentAttribute.ISDN) {
                    yield IsdnNormalizer.normalize(v).orElseThrow(() -> new IllegalArgumentException("isdn"));
                }
                if (v.length() > MAX_STRING) {
                    throw new IllegalArgumentException("too long");
                }
                yield v;
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static int compare(Object a, Object b) {
        return a instanceof Comparable ca ? ca.compareTo(b) : 0;
    }

    private static String require(String v) {
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("blank");
        }
        return v;
    }
}
