package com.unitel.unicampaign.domain.sync;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;

/**
 * Đổi giá trị đọc từ nguồn sang kiểu của cột đích PostgreSQL ({@code information_schema.columns.data_type}).
 * Cần vì nguồn trả kiểu khác đích: Hive hay trả số / ngày dạng chuỗi ({@code active_umoney = '0'},
 * {@code birth_date = 'yyyyMMdd'}), Oracle trả NUMBER(1) cho cờ đúng/sai, mà PostgreSQL không tự ép chuỗi sang
 * integer / date khi bind tham số. Không đổi được → {@link IllegalArgumentException} (engine thêm số dòng, tên cột).
 */
public final class SyncValueCoercer {

    private static final Set<String> INTEGERS = Set.of("smallint", "integer", "bigint");
    private static final Set<String> DECIMALS = Set.of("numeric", "real", "double precision");
    private static final Set<String> TEXTS = Set.of("character varying", "character", "text");
    private static final Set<String> TRUE_WORDS = Set.of("1", "true", "t", "y", "yes");
    private static final Set<String> FALSE_WORDS = Set.of("0", "false", "f", "n", "no");
    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    /** Thời điểm dạng gọn của BI / luồng Kafka (vd f013 sta_datetime = 20260701093015). */
    private static final DateTimeFormatter COMPACT_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter SQL_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd[ ]['T']HH:mm[:ss][.SSSSSSSSS][.SSSSSS][.SSS][.S]");

    private SyncValueCoercer() {
    }

    public static Object coerce(Object v, String targetType) {
        if (v == null || targetType == null) {
            return v;
        }
        String t = targetType.toLowerCase(Locale.ROOT);
        if (v instanceof String s && s.isBlank() && !TEXTS.contains(t)) {
            return null;                       // chuỗi rỗng ở cột không phải chữ = không có giá trị
        }
        if (INTEGERS.contains(t)) {
            return toLong(v);
        }
        if (DECIMALS.contains(t)) {
            return toDecimal(v);
        }
        if (t.equals("boolean")) {
            return toBoolean(v);
        }
        if (t.equals("date")) {
            return toDate(v);
        }
        if (t.startsWith("timestamp")) {
            return toTimestamp(v);
        }
        if (TEXTS.contains(t)) {
            return toText(v);
        }
        return v;
    }

    /** Số lẻ làm tròn nửa lên như PostgreSQL khi ép numeric → integer. */
    private static Long toLong(Object v) {
        if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
            return ((Number) v).longValue();
        }
        if (v instanceof Boolean b) {
            return b ? 1L : 0L;
        }
        String s = v.toString().trim();
        try {
            return new BigDecimal(s).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("không đổi được '" + abbreviate(s) + "' sang số nguyên");
        }
    }

    private static BigDecimal toDecimal(Object v) {
        if (v instanceof BigDecimal d) {
            return d;
        }
        if (v instanceof Boolean b) {
            return b ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        String s = v.toString().trim();
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("không đổi được '" + abbreviate(s) + "' sang số");
        }
    }

    private static Boolean toBoolean(Object v) {
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof Number n) {
            return new BigDecimal(n.toString()).signum() != 0;
        }
        String s = v.toString().trim().toLowerCase(Locale.ROOT);
        if (TRUE_WORDS.contains(s)) {
            return Boolean.TRUE;
        }
        if (FALSE_WORDS.contains(s)) {
            return Boolean.FALSE;
        }
        try {
            return new BigDecimal(s).signum() != 0;       // cờ dạng "1.0" / "0.0" / "2" của Hive
        } catch (NumberFormatException ignored) {
            // không phải số → lỗi bên dưới
        }
        throw new IllegalArgumentException("không đổi được '" + abbreviate(s) + "' sang true/false");
    }

    private static LocalDate toDate(Object v) {
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (v instanceof Timestamp ts) {
            return ts.toLocalDateTime().toLocalDate();
        }
        if (v instanceof LocalDate d) {
            return d;
        }
        if (v instanceof LocalDateTime dt) {
            return dt.toLocalDate();
        }
        if (v instanceof OffsetDateTime odt) {
            return odt.toLocalDate();
        }
        String s = compactDigits(v.toString().trim());
        try {
            if (s.length() == 8 && s.chars().allMatch(Character::isDigit)) {
                return LocalDate.parse(s, BASIC_DATE);          // yyyyMMdd (Hive)
            }
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("không đổi được '" + abbreviate(s) + "' sang ngày");
        }
    }

    private static Object toTimestamp(Object v) {
        if (v instanceof Timestamp || v instanceof LocalDateTime || v instanceof OffsetDateTime) {
            return v;
        }
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate().atStartOfDay();
        }
        if (v instanceof LocalDate d) {
            return d.atStartOfDay();
        }
        String s = compactDigits(v.toString().trim());
        try {
            if (s.length() == 10) {
                return LocalDate.parse(s).atStartOfDay();
            }
            if (s.chars().allMatch(Character::isDigit)) {
                if (s.length() == 14) {
                    return LocalDateTime.parse(s, COMPACT_TIMESTAMP);     // yyyyMMddHHmmss
                }
                if (s.length() == 8) {
                    return LocalDate.parse(s, BASIC_DATE).atStartOfDay(); // yyyyMMdd
                }
            }
            return LocalDateTime.parse(s, SQL_TIMESTAMP);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("không đổi được '" + abbreviate(s) + "' sang thời điểm");
        }
    }

    /**
     * Ngày / thời điểm gọn mà nguồn trả dạng số thực ({@code 2.02612200107E13}, {@code 20261220010700.0} — Hive / Excel
     * cất yyyyMMddHHmmss trong cột double) → chuỗi chữ số {@code 20261220010700}. Chỉ đổi khi là số nguyên; giá trị khác
     * giữ nguyên để các bước sau xử lý / báo lỗi.
     */
    static String compactDigits(String s) {
        if (s.isEmpty() || s.chars().allMatch(Character::isDigit)
                || s.chars().noneMatch(c -> c == 'E' || c == 'e' || c == '.')) {
            return s;
        }
        try {
            return new BigDecimal(s).toBigIntegerExact().toString();
        } catch (NumberFormatException | ArithmeticException e) {
            return s;
        }
    }

    private static String toText(Object v) {
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof BigDecimal d) {
            return d.toPlainString();
        }
        if (v instanceof byte[]) {
            throw new IllegalArgumentException("không ghi được dữ liệu nhị phân vào cột chữ");
        }
        return v.toString();
    }

    private static String abbreviate(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }
}
