package com.unitel.unicampaign.domain.subscriber;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC cho ảnh chụp thuê bao (V20): ngày đã nạp, danh sách chọn, tạo / gỡ partition theo ngày. Không dùng JPA vì bảng
 * lên hàng triệu dòng mỗi ngày và phần lớn thao tác là DDL.
 *
 * <p>Partition ngày mới = {@code CREATE TABLE … (LIKE cha)} + CHECK + {@code ATTACH PARTITION} trên một kết nối riêng,
 * autocommit: ATTACH chỉ giữ SHARE UPDATE EXCLUSIVE trên bảng cha, không xung đột với giao dịch nạp đang mở (đã giữ
 * ROW EXCLUSIVE) hay câu đọc của tệp KH. {@code CREATE TABLE … PARTITION OF} cần ACCESS EXCLUSIVE nên không dùng.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SubscriberSnapshotStore {

    public static final String TABLE = "lads_subscriber_snapshot";
    static final int MAX_OPTIONS = 200;
    private static final DateTimeFormatter PART = DateTimeFormatter.BASIC_ISO_DATE;

    private final JdbcTemplate jdbc;
    private volatile Map<String, String> columnTypes;

    public record DayRow(LocalDate day, long rowCount, long skippedRows, String source, String sourceRef,
                         Instant loadedAt, String loadedBy) {
    }

    /** Ngày mới nhất đã nạp xong — tệp KH chỉ đọc ngày này. */
    public Optional<LocalDate> latestDay() {
        return Optional.ofNullable(jdbc.queryForObject("SELECT MAX(day) FROM lads_subscriber_snapshot_day", LocalDate.class));
    }

    public List<DayRow> days() {
        return jdbc.query("SELECT day, row_count, skipped_rows, source, source_ref, loaded_at, loaded_by "
                        + "FROM lads_subscriber_snapshot_day ORDER BY day DESC",
                (rs, i) -> new DayRow(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3), rs.getString(4),
                        rs.getString(5), instant(rs.getTimestamp(6)), rs.getString(7)));
    }

    /** Danh sách chọn của các thuộc tính dạng danh sách cho {@code day}: trường → giá trị (phổ biến nhất trước). */
    public Map<String, List<String>> options(LocalDate day) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        jdbc.query("SELECT field, value FROM lads_subscriber_snapshot_value WHERE day = ? ORDER BY field, row_count DESC, value",
                (ResultSet rs) -> {
                    out.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(rs.getString(2));
                }, day);
        return out;
    }

    /** Cột → data_type (information_schema) của bảng cha. Đọc một lần: cấu trúc chỉ đổi qua migration (khởi động lại). */
    public Map<String, String> columnTypes() {
        Map<String, String> cached = columnTypes;
        if (cached == null) {
            Map<String, String> cols = new LinkedHashMap<>();
            jdbc.query("SELECT column_name, data_type FROM information_schema.columns "
                            + "WHERE table_schema = current_schema() AND table_name = ? ORDER BY ordinal_position",
                    (ResultSet rs) -> {
                        cols.put(rs.getString(1).toLowerCase(Locale.ROOT), rs.getString(2));
                    }, TABLE);
            if (cols.isEmpty()) {
                throw new IllegalStateException("Chưa có bảng " + TABLE + " (migration V20)");
            }
            cached = Collections.unmodifiableMap(cols);
            columnTypes = cached;
        }
        return cached;
    }

    static String partitionName(LocalDate day) {
        return TABLE + "_d" + day.format(PART);
    }

    /** Tạo partition của {@code day} nếu chưa có (kết nối riêng, commit ngay). Hai lần nạp cùng tạo một ngày → không lỗi. */
    void ensurePartition(LocalDate day) {
        String name = partitionName(day);
        DataSource ds = dataSource();
        try (Connection c = ds.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.execute("SET LOCAL lock_timeout = '60s'");
                if (exists(st, name)) {
                    c.rollback();
                    return;
                }
                st.execute("CREATE TABLE " + name + " (LIKE " + TABLE + " INCLUDING DEFAULTS INCLUDING CONSTRAINTS)");
                st.execute("ALTER TABLE " + name + " ADD CONSTRAINT " + name + "_ck CHECK (day = DATE '" + day + "')");
                st.execute("ALTER TABLE " + TABLE + " ATTACH PARTITION " + name + " FOR VALUES IN ('" + day + "')");
                c.commit();
                log.info("[SNAPSHOT] tạo partition {}", name);
            } catch (SQLException e) {
                c.rollback();
                if (!existsNow(ds, name)) {               // lần nạp khác vừa tạo cùng ngày thì coi như xong
                    throw e;
                }
            } finally {
                c.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Không tạo được partition " + name + ": " + e.getMessage(), e);
        }
    }

    private static boolean exists(Statement st, String name) throws SQLException {
        try (ResultSet rs = st.executeQuery("SELECT to_regclass('" + name + "') IS NOT NULL")) {
            return rs.next() && rs.getBoolean(1);
        }
    }

    private static boolean existsNow(DataSource ds, String name) {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            return exists(st, name);
        } catch (SQLException e) {
            return false;
        }
    }

    /**
     * Giữ {@code keep} ngày mới nhất: xoá ngày cũ hơn khỏi danh sách (tệp KH thôi đọc ngay), rồi gỡ + xoá bảng con của mọi
     * ngày cũ hơn ngày giữ lại cuối cùng (kể cả bảng con rỗng của lần nạp lỗi). Trả các ngày đã gỡ.
     */
    public List<LocalDate> prune(int keep) {
        List<LocalDate> all = jdbc.queryForList("SELECT day FROM lads_subscriber_snapshot_day ORDER BY day DESC", LocalDate.class);
        if (all.isEmpty()) {
            return List.of();
        }
        LocalDate oldestKept = all.get(Math.min(Math.max(keep, 1), all.size()) - 1);
        jdbc.update("DELETE FROM lads_subscriber_snapshot_value WHERE day < ?", oldestKept);
        jdbc.update("DELETE FROM lads_subscriber_snapshot_day WHERE day < ?", oldestKept);
        List<LocalDate> dropped = new ArrayList<>();
        for (Map.Entry<LocalDate, String> p : partitions().entrySet()) {
            if (p.getKey().isBefore(oldestKept)) {
                dropPartition(p.getValue());
                dropped.add(p.getKey());
            }
        }
        if (!dropped.isEmpty()) {
            log.info("[SNAPSHOT] giữ {} ngày, đã gỡ {}", keep, dropped);
        }
        return dropped;
    }

    /** Ngày → tên bảng con hiện gắn vào bảng cha. */
    Map<LocalDate, String> partitions() {
        Map<LocalDate, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT c.relname FROM pg_inherits i JOIN pg_class c ON c.oid = i.inhrelid "
                + "WHERE i.inhparent = to_regclass(?) ORDER BY c.relname", (ResultSet rs) -> {
                    String name = rs.getString(1);
                    String prefix = TABLE + "_d";
                    if (name.startsWith(prefix)) {
                        try {
                            out.put(LocalDate.parse(name.substring(prefix.length()), PART), name);
                        } catch (DateTimeParseException ignored) {
                            // bảng con không do ứng dụng tạo — để yên
                        }
                    }
                }, TABLE);
        return out;
    }

    /** DETACH … CONCURRENTLY (không chặn câu đọc đang chạy) rồi DROP; lỗi chỉ log — lần dọn sau thử lại. */
    private void dropPartition(String name) {
        try {
            jdbc.execute("ALTER TABLE " + TABLE + " DETACH PARTITION " + name + " CONCURRENTLY");
        } catch (RuntimeException e) {
            log.warn("[SNAPSHOT] DETACH CONCURRENTLY {} lỗi ({}), xoá trực tiếp", name, e.getMessage());
        }
        try {
            jdbc.execute("DROP TABLE IF EXISTS " + name);
        } catch (RuntimeException e) {
            log.warn("[SNAPSHOT] không xoá được {}: {}", name, e.getMessage());
        }
    }

    DataSource dataSource() {
        DataSource ds = jdbc.getDataSource();
        if (ds == null) {
            throw new IllegalStateException("Không có DataSource");
        }
        return ds;
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
