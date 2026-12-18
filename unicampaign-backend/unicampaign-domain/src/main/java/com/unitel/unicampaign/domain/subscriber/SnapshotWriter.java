package com.unitel.unicampaign.domain.subscriber;

import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.segment.SegmentAttribute;
import com.unitel.unicampaign.domain.sync.SyncValueCoercer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ghi ảnh chụp thuê bao vào {@code lads_subscriber_snapshot} trong giao dịch của người gọi (tiến trình đồng bộ hoặc file
 * SUPER_ADMIN tải lên). Người gọi commit / rollback; ngày chỉ được tệp KH đọc sau khi commit vì dòng trong
 * {@code lads_subscriber_snapshot_day} ghi cùng giao dịch ({@link #finish}).
 *
 * <ul>
 *   <li>Mỗi ngày gặp lần đầu: tạo partition nếu chưa có (kết nối riêng), xoá dữ liệu cũ của ngày đó (nạp lại).</li>
 *   <li>ISDN chuẩn hoá 856…; không hợp lệ → bỏ dòng, đếm vào {@code skipped}. Trùng ISDN trong ngày → giữ dòng đầu.</li>
 *   <li>Cột đầu vào không có trong bảng (vd thông tin định danh) bị bỏ qua và liệt kê trong {@link Result#ignoredColumns()}.</li>
 *   <li>Giá trị không đổi được sang kiểu cột → {@link IllegalArgumentException} "Dòng n, cột c: …" (người gọi huỷ cả lần nạp).</li>
 * </ul>
 */
public final class SnapshotWriter {

    public enum Source { SYNC, UPLOAD }

    public record DayResult(LocalDate day, long rows, long skipped) {
    }

    public record Result(List<DayResult> days, List<String> ignoredColumns) {
        public long rows() {
            return days.stream().mapToLong(DayResult::rows).sum();
        }

        public long skipped() {
            return days.stream().mapToLong(DayResult::skipped).sum();
        }
    }

    static final int BATCH = 500;
    private static final String DAY = "day";
    private static final String ISDN = "isdn";

    private final Connection tx;
    private final SubscriberSnapshotStore store;
    private final LocalDate fixedDay;
    private final int dayIdx;
    private final int isdnIdx;
    /** Vị trí cột trong câu INSERT → chỉ số trong mảng đầu vào (-1 = cột day lấy từ {@link #fixedDay}). */
    private final int[] source;
    private final String[] types;
    private final String[] names;
    private final String insertSql;
    private final List<String> ignored;
    private final PreparedStatement insert;
    private final List<LocalDate> batchDays = new ArrayList<>(BATCH);
    private final Map<LocalDate, long[]> perDay = new LinkedHashMap<>();
    private long row;
    /** Số dòng hiện trong thông báo lỗi: dòng trong file khi tải lên, thứ tự dòng nguồn khi đồng bộ. */
    private long label;

    private SnapshotWriter(Connection tx, SubscriberSnapshotStore store, List<String> columns, LocalDate fixedDay)
            throws SQLException {
        this.tx = tx;
        this.store = store;
        this.fixedDay = fixedDay;
        Map<String, String> target = store.columnTypes();
        int day = -1;
        int isdn = -1;
        List<Integer> src = new ArrayList<>();
        List<String> cols = new ArrayList<>();
        List<String> ign = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < columns.size(); i++) {
            String c = columns.get(i);
            if (!seen.add(c)) {
                throw new IllegalArgumentException("Cột '" + c + "' bị trùng");
            }
            if (!target.containsKey(c)) {
                ign.add(c);
                continue;
            }
            if (c.equals(DAY)) {
                day = i;
            } else if (c.equals(ISDN)) {
                isdn = i;
            }
            src.add(i);
            cols.add(c);
        }
        if (isdn < 0) {
            throw new IllegalArgumentException("Thiếu cột isdn");
        }
        if (day < 0) {
            if (fixedDay == null) {
                throw new IllegalArgumentException("Thiếu cột day (ngày dữ liệu)");
            }
            src.add(-1);
            cols.add(DAY);
        }
        this.dayIdx = day;
        this.isdnIdx = isdn;
        this.source = src.stream().mapToInt(Integer::intValue).toArray();
        this.names = cols.toArray(String[]::new);
        this.types = cols.stream().map(target::get).toArray(String[]::new);
        this.ignored = Collections.unmodifiableList(ign);
        this.insertSql = insertSql(cols);
        this.insert = tx.prepareStatement(insertSql);
    }

    /**
     * @param columns  tên cột đầu vào đã chuẩn hoá (chữ thường, không tiền tố bảng), theo thứ tự giá trị của {@link #write}
     * @param fixedDay ngày dữ liệu khi đầu vào không có cột {@code day}; bị bỏ qua nếu có
     */
    static SnapshotWriter open(Connection tx, SubscriberSnapshotStore store, List<String> columns, LocalDate fixedDay)
            throws SQLException {
        return new SnapshotWriter(tx, store, columns, fixedDay);
    }

    public String insertSql() {
        return insertSql;
    }

    /** Câu INSERT cho các cột (đã lọc theo bảng); trùng (day, isdn) giữ dòng đầu. Dùng cả cho bản xem trước đồng bộ. */
    public static String insertSql(List<String> columns) {
        return "INSERT INTO " + SubscriberSnapshotStore.TABLE + " (" + String.join(", ", columns) + ") VALUES ("
                + String.join(", ", Collections.nCopies(columns.size(), "?")) + ") ON CONFLICT (day, isdn) DO NOTHING";
    }

    public List<String> ignoredColumns() {
        return ignored;
    }

    /** Một dòng đầu vào (cùng thứ tự với {@code columns}); lỗi ghi "Dòng n" với n = thứ tự dòng đầu vào. */
    public void write(Object[] values) throws SQLException {
        write(values, row + 1);
    }

    /** Như {@link #write(Object[])}, lỗi ghi "Dòng {@code line}" (số dòng trong file CSV, tính cả tiêu đề). */
    public void write(Object[] values, long line) throws SQLException {
        row++;
        label = line;
        LocalDate day = fixedDay != null && dayIdx < 0 ? fixedDay : day(values[dayIdx]);
        long[] count = startDay(day);
        Object rawIsdn = blankToNull(values[isdnIdx]);
        String isdn = rawIsdn == null ? null : IsdnNormalizer.normalize(text(rawIsdn)).orElse(null);
        if (isdn == null) {
            count[1]++;
            return;
        }
        for (int k = 0; k < source.length; k++) {
            int i = source[k];
            Object v;
            if (i < 0 || i == dayIdx) {
                v = day;
            } else if (i == isdnIdx) {
                v = isdn;
            } else {
                try {
                    v = SyncValueCoercer.coerce(blankToNull(values[i]), types[k]);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Dòng " + label + ", cột " + names[k] + ": " + e.getMessage());
                }
            }
            if (v == null) {
                insert.setNull(k + 1, Types.NULL);
            } else {
                insert.setObject(k + 1, v);
            }
        }
        insert.addBatch();
        batchDays.add(day);
        if (batchDays.size() >= BATCH) {
            flush();
        }
    }

    public long rowsRead() {
        return row;
    }

    private LocalDate day(Object raw) {
        Object v;
        try {
            v = SyncValueCoercer.coerce(blankToNull(raw), "date");
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Dòng " + label + ", cột day: " + e.getMessage());
        }
        if (v == null) {
            throw new IllegalArgumentException("Dòng " + label + ": thiếu ngày dữ liệu (cột day)");
        }
        return (LocalDate) v;
    }

    /** Ngày gặp lần đầu: partition + xoá dữ liệu cũ của ngày (nạp lại cùng ngày). */
    private long[] startDay(LocalDate day) throws SQLException {
        long[] count = perDay.get(day);
        if (count == null) {
            flush();
            store.ensurePartition(day);
            try (PreparedStatement del = tx.prepareStatement("DELETE FROM " + SubscriberSnapshotStore.TABLE + " WHERE day = ?")) {
                del.setObject(1, day);
                del.executeUpdate();
            }
            count = new long[2];
            perDay.put(day, count);
        }
        return count;
    }

    private void flush() throws SQLException {
        if (batchDays.isEmpty()) {
            return;
        }
        int[] res = insert.executeBatch();
        for (int i = 0; i < res.length; i++) {
            long[] count = perDay.get(batchDays.get(i));
            if (res[i] == 0) {
                count[1]++;                                  // ISDN trùng trong ngày
            } else {
                count[0]++;
            }
        }
        batchDays.clear();
    }

    /**
     * Ghi nốt lô cuối, thống kê danh sách chọn và đánh dấu từng ngày đã nạp xong — vẫn trong giao dịch của người gọi.
     * Ngày không còn dòng hợp lệ nào thì bị xoá khỏi danh sách ngày (tệp KH không đọc ngày rỗng).
     */
    public Result finish(Source source, String sourceRef, String user) throws SQLException {
        flush();
        insert.close();
        Set<String> cols = store.columnTypes().keySet();
        List<DayResult> out = new ArrayList<>();
        for (Map.Entry<LocalDate, long[]> e : perDay.entrySet()) {
            LocalDate day = e.getKey();
            long rows = e.getValue()[0];
            long skipped = e.getValue()[1];
            exec("DELETE FROM lads_subscriber_snapshot_value WHERE day = ?", day);
            if (rows == 0) {
                exec("DELETE FROM lads_subscriber_snapshot_day WHERE day = ?", day);
            } else {
                for (SegmentAttribute a : SegmentAttribute.listedValues()) {
                    if (cols.contains(a.field())) {
                        stats(day, a.field());
                    }
                }
                try (PreparedStatement ps = tx.prepareStatement("INSERT INTO lads_subscriber_snapshot_day "
                        + "(day, row_count, skipped_rows, source, source_ref, loaded_at, loaded_by) VALUES (?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (day) DO UPDATE SET row_count = EXCLUDED.row_count, skipped_rows = EXCLUDED.skipped_rows, "
                        + "source = EXCLUDED.source, source_ref = EXCLUDED.source_ref, loaded_at = EXCLUDED.loaded_at, "
                        + "loaded_by = EXCLUDED.loaded_by")) {
                    ps.setObject(1, day);
                    ps.setLong(2, rows);
                    ps.setLong(3, skipped);
                    ps.setString(4, source.name());
                    ps.setString(5, abbreviate(sourceRef, 255));
                    ps.setObject(6, OffsetDateTime.now(ZoneOffset.UTC));
                    ps.setString(7, abbreviate(user, 64));
                    ps.executeUpdate();
                }
            }
            out.add(new DayResult(day, rows, skipped));
        }
        return new Result(List.copyOf(out), ignored);
    }

    /** Tối đa 200 giá trị phổ biến nhất của cột trong ngày (tên cột lấy từ enum, không từ người dùng). */
    private void stats(LocalDate day, String column) throws SQLException {
        try (PreparedStatement ps = tx.prepareStatement("INSERT INTO lads_subscriber_snapshot_value (day, field, value, row_count) "
                + "SELECT ?, ?, v, n FROM (SELECT LEFT(" + column + "::text, 255) AS v, COUNT(*) AS n FROM "
                + SubscriberSnapshotStore.TABLE + " WHERE day = ? AND " + column + " IS NOT NULL GROUP BY 1 "
                + "ORDER BY n DESC, v LIMIT " + SubscriberSnapshotStore.MAX_OPTIONS + ") x")) {
            ps.setObject(1, day);
            ps.setString(2, column);
            ps.setObject(3, day);
            ps.executeUpdate();
        }
    }

    private void exec(String sql, LocalDate day) throws SQLException {
        try (PreparedStatement ps = tx.prepareStatement(sql)) {
            ps.setObject(1, day);
            ps.executeUpdate();
        }
    }

    /** Huỷ câu INSERT khi người gọi bỏ dở (lỗi giữa chừng). */
    public void abort() {
        try (Statement ignoredClose = insert) {
            batchDays.clear();
        } catch (SQLException ignoredEx) {
            // giao dịch sẽ bị rollback
        }
    }

    private static Object blankToNull(Object v) {
        return v instanceof String s && s.isBlank() ? null : v;
    }

    private static String text(Object v) {
        return v instanceof java.math.BigDecimal d ? d.toPlainString() : v.toString();
    }

    private static String abbreviate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
