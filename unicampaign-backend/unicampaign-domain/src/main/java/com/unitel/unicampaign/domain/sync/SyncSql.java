package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;

import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Các phép dựng / kiểm tra SQL thuần của đồng bộ dữ liệu (không mở kết nối) — tách khỏi {@link SyncEngine} để
 * kiểm thử được. Bảng đích là PostgreSQL của UniCampaign: tên không quote nên luôn đưa về chữ thường.
 */
public final class SyncSql {

    /** Cột meta engine tự thêm nếu bảng đích có (BOC: RUN_ID, SNAPSHOT_DATE). */
    public static final String META_RUN_ID = "run_id";
    public static final String META_SNAPSHOT_DATE = "snapshot_date";

    /**
     * Ảnh chụp thuê bao cho tệp QUERY (V20) — bảng {@code lads_} duy nhất được làm đích (ngoài {@code lads_stg_*}), chỉ
     * với cách nạp DAY_PARTITION. Bảng con theo ngày ({@code _dYYYYMMDD}) vẫn được bảo vệ.
     */
    public static final String SNAPSHOT_TABLE = "lads_subscriber_snapshot";
    static final String STAGING_PREFIX = "lads_stg_";

    private static final Pattern IDENTIFIER = Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");
    private static final Pattern LEADING_COMMENTS = Pattern.compile("^(\\s+|--[^\\n]*(\\n|$)|/\\*.*?\\*/)+", Pattern.DOTALL);
    private static final Pattern FIRST_WORD = Pattern.compile("^\\(*\\s*([A-Za-z]+)");

    private SyncSql() {
    }

    // ───── Bảng đích ─────

    /**
     * Tên bảng đích đã chuẩn hoá (trim, chữ thường). Sai cú pháp hoặc là bảng hệ thống {@code lads_*} → 400
     * SYNC_TARGET_INVALID: đồng bộ xoá rồi nạp lại bảng đích, nên không được trỏ vào bảng của ứng dụng.
     */
    public static String normalizeTarget(String raw) {
        String t = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!IDENTIFIER.matcher(t).matches()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.identifier",
                    "Tên bảng đích '" + raw + "' không hợp lệ (chữ, số, dấu _; tối đa 63 ký tự)", String.valueOf(raw));
        }
        if (isProtected(t)) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.protected",
                    "Không được ghi vào bảng hệ thống '" + t + "'", t);
        }
        return t;
    }

    /** Bảng sự kiện cho điều kiện hành trình ({@code lads_stg_*}, đọc bằng EXISTS theo isdn). Nhận tên đã chuẩn hoá. */
    public static boolean isEventStaging(String normalizedTarget) {
        return normalizedTarget.startsWith(STAGING_PREFIX);
    }

    static boolean isProtected(String lowerName) {
        return lowerName.startsWith("lads_") && !lowerName.equals(SNAPSHOT_TABLE) && !lowerName.startsWith(STAGING_PREFIX);
    }

    /**
     * Nhãn cột nguồn → tên cột đích: bỏ tiền tố {@code bảng.} (Hive trả {@code all_report_stl_new.isdn}), chữ
     * thường. Nhãn không phải tên hợp lệ (có dấu cách, biểu thức chưa đặt alias…) → 400.
     */
    public static String normalizeColumn(String label) {
        String l = label == null ? "" : label.trim();
        int dot = l.lastIndexOf('.');
        if (dot >= 0) {
            l = l.substring(dot + 1);
        }
        l = l.toLowerCase(Locale.ROOT);
        if (!IDENTIFIER.matcher(l).matches()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.sourceColumn",
                    "Cột nguồn '" + label + "' không phải tên cột hợp lệ — đặt alias trong câu SELECT", String.valueOf(label));
        }
        return l;
    }

    public static boolean isMeta(String normalizedColumn) {
        return META_RUN_ID.equals(normalizedColumn) || META_SNAPSHOT_DATE.equals(normalizedColumn);
    }

    // ───── Câu lệnh nguồn ─────

    /** Bỏ khoảng trắng và dấu {@code ;} ở cuối (Oracle báo ORA-00911 nếu còn). */
    public static String normalizeSourceSql(String sql) {
        if (sql == null) {
            return null;
        }
        String s = sql.strip();
        while (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1).stripTrailing();
        }
        return s.isEmpty() ? null : s;
    }

    /**
     * Câu nguồn phải là truy vấn đọc (SELECT hoặc WITH … SELECT). Engine chạy bằng executeQuery, nhưng một số driver
     * (PostgreSQL) vẫn thực thi câu DELETE/UPDATE rồi mới báo "không có kết quả" — nên chặn từ lúc lưu.
     */
    public static boolean isReadQuery(String sql) {
        if (sql == null) {
            return false;
        }
        String s = LEADING_COMMENTS.matcher(sql).replaceFirst("");
        var m = FIRST_WORD.matcher(s);
        if (!m.find()) {
            return false;
        }
        String w = m.group(1).toUpperCase(Locale.ROOT);
        return w.equals("SELECT") || w.equals("WITH");
    }

    // ───── Câu lệnh đích ─────

    public static String insertSql(String table, List<String> columns, boolean withRunId, boolean withSnapshot) {
        List<String> all = new ArrayList<>(columns);
        if (withRunId) {
            all.add(META_RUN_ID);
        }
        if (withSnapshot) {
            all.add(META_SNAPSHOT_DATE);
        }
        return "INSERT INTO " + table + " (" + String.join(", ", all) + ") VALUES ("
                + String.join(", ", Collections.nCopies(all.size(), "?")) + ")";
    }

    /**
     * Câu dọn chạy trước INSERT, dạng hiển thị (lưu vào lịch sử). TRUNCATE_LOAD dùng {@code DELETE} chứ không
     * {@code TRUNCATE}: trên PostgreSQL TRUNCATE giữ khoá ACCESS EXCLUSIVE tới khi commit → mọi truy vấn đọc bảng
     * (ước tính tệp khách hàng…) phải chờ hết thời gian nạp; DELETE để người đọc vẫn thấy dữ liệu cũ tới lúc commit.
     */
    public static String cleanupSql(String table, LoadStrategy strategy, LocalDate snapshotDate, boolean hasRunId,
                                    List<Long> staleRunIds) {
        return switch (strategy) {
            case TRUNCATE_LOAD -> "DELETE FROM " + table;
            case DAY_PARTITION -> "DELETE FROM " + table + " WHERE day = ?  -- từng ngày có trong dữ liệu nguồn, cùng giao dịch với lần nạp";
            case APPEND_SNAPSHOT -> "DELETE FROM " + table + " WHERE " + META_SNAPSHOT_DATE + " = DATE '" + snapshotDate + "'";
            case APPEND_ALL -> {
                if (!hasRunId) {
                    yield "-- APPEND_ALL: bảng đích không có cột run_id nên không dọn được dữ liệu của lần chạy lỗi";
                }
                if (staleRunIds == null || staleRunIds.isEmpty()) {
                    yield "-- APPEND_ALL: không có lần chạy lỗi nào cần dọn";
                }
                yield "DELETE FROM " + table + " WHERE " + META_RUN_ID + " IN ("
                        + staleRunIds.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ")";
            }
        };
    }

    /** DDL tạo bảng đích theo cột nguồn + 2 cột meta (giống BOC, nhưng cho PostgreSQL và mọi loại nguồn). */
    public static String createTableDdl(String table, List<String> columns, List<String> pgTypes) {
        StringBuilder sb = new StringBuilder("CREATE TABLE ").append(table).append(" (\n");
        for (int i = 0; i < columns.size(); i++) {
            sb.append("  ").append(columns.get(i)).append(' ').append(pgTypes.get(i)).append(",\n");
        }
        sb.append("  ").append(META_RUN_ID).append(" BIGINT,\n");
        sb.append("  ").append(META_SNAPSHOT_DATE).append(" DATE\n)");
        return sb.toString();
    }

    /** Kiểu PostgreSQL tương ứng kiểu JDBC của cột nguồn (Oracle, Hive, MySQL… đều qua java.sql.Types). */
    public static String pgType(int jdbcType, String typeName, int precision, int scale) {
        String tn = typeName == null ? "" : typeName.toUpperCase(Locale.ROOT);
        return switch (jdbcType) {
            case Types.CHAR, Types.NCHAR, Types.VARCHAR, Types.NVARCHAR ->
                    precision > 0 && precision <= 10_485_760 ? "VARCHAR(" + precision + ")" : "TEXT";
            case Types.LONGVARCHAR, Types.LONGNVARCHAR, Types.CLOB, Types.NCLOB, Types.SQLXML -> "TEXT";
            case Types.NUMERIC, Types.DECIMAL -> {
                // Oracle NUMBER không khai báo độ chính xác: precision 0, scale -127
                if (precision <= 0 || precision > 1000 || scale < 0) {
                    yield "NUMERIC";
                }
                yield scale > 0 ? "NUMERIC(" + precision + "," + scale + ")" : "NUMERIC(" + precision + ")";
            }
            case Types.TINYINT, Types.SMALLINT -> "SMALLINT";
            case Types.INTEGER -> "INTEGER";
            case Types.BIGINT -> "BIGINT";
            case Types.REAL -> "REAL";
            case Types.FLOAT, Types.DOUBLE -> "DOUBLE PRECISION";
            case Types.BOOLEAN -> "BOOLEAN";
            case Types.BIT -> precision > 1 ? "TEXT" : "BOOLEAN";
            case Types.DATE -> "DATE";
            case Types.TIME -> "TIME";
            case Types.TIME_WITH_TIMEZONE -> "TIME WITH TIME ZONE";
            case Types.TIMESTAMP -> "TIMESTAMP";
            case Types.TIMESTAMP_WITH_TIMEZONE, -101, -102 -> "TIMESTAMPTZ"; // -101/-102: Oracle TIMESTAMP WITH (LOCAL) TIME ZONE
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> "BYTEA";
            default -> tn.contains("TIMESTAMP") ? "TIMESTAMP" : "TEXT";
        };
    }

    /** Nhãn kiểu hiển thị trên giao diện, vd {@code VARCHAR2(50)}, {@code NUMBER(10,2)}. */
    public static String typeLabel(String typeName, int precision, int scale) {
        if (typeName == null) {
            return "?";
        }
        String up = typeName.toUpperCase(Locale.ROOT);
        boolean sized = up.contains("CHAR") || up.equals("RAW") || up.equals("BINARY") || up.equals("VARBINARY");
        boolean numeric = up.equals("NUMBER") || up.equals("DECIMAL") || up.equals("NUMERIC");
        if (sized && precision > 0 && precision < 1_000_000) {
            return typeName + "(" + precision + ")";
        }
        if (numeric && precision > 0) {
            return scale > 0 ? typeName + "(" + precision + "," + scale + ")" : typeName + "(" + precision + ")";
        }
        return typeName;
    }
}
