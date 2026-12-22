package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Truy cập LADS_SEGMENT_MEMBER / LADS_SUBSCRIBER_SNAPSHOT bằng JDBC (nạp hàng loạt, INSERT … SELECT) — JPA không
 * hợp với bảng có thể lên hàng triệu dòng. WHERE nhận từ {@link SegmentSqlBuilder} (chỉ cột trong danh sách trắng).
 */
@Component
@RequiredArgsConstructor
public class SegmentMemberStore {

    static final int BATCH = 1000;

    private final JdbcTemplate jdbc;

    public record MemberRow(String isdn, String province, String packageCode, BigDecimal gVolume) {
    }

    /** Nạp danh sách ISDN đã chuẩn hoá (trùng → bỏ qua). */
    public void insertAll(long segmentId, List<String> isdns) {
        String sql = "INSERT INTO lads_segment_member (segment_id, isdn) VALUES (?, ?) ON CONFLICT DO NOTHING";
        for (int i = 0; i < isdns.size(); i += BATCH) {
            List<String> chunk = isdns.subList(i, Math.min(isdns.size(), i + BATCH));
            jdbc.batchUpdate(sql, chunk, chunk.size(), (ps, isdn) -> {
                ps.setLong(1, segmentId);
                ps.setString(2, isdn);
            });
        }
    }

    /**
     * Nạp một lô ISDN (đã chuẩn hoá, đã bỏ trùng trong lô) — dùng khi nạp nền tệp AUDIENCE, mỗi lô tự commit. Trả số
     * dòng thêm mới (trùng với dòng đã có → 0); driver không báo số dòng thì tính cả lô (cận trên).
     */
    public int insertBatch(long segmentId, Collection<String> isdns) {
        if (isdns.isEmpty()) {
            return 0;
        }
        List<String> rows = new ArrayList<>(isdns);
        int[][] counts = jdbc.batchUpdate("INSERT INTO lads_segment_member (segment_id, isdn) VALUES (?, ?) ON CONFLICT DO NOTHING",
                rows, rows.size(), (ps, isdn) -> {
                    ps.setLong(1, segmentId);
                    ps.setString(2, isdn);
                });
        int inserted = 0;
        for (int[] chunk : counts) {
            for (int c : chunk) {
                inserted += c < 0 ? 1 : c;
            }
        }
        return inserted;
    }

    /** Xoá toàn bộ thành viên của tệp (dựng lại / nạp lỗi). */
    public void deleteMembers(long segmentId) {
        jdbc.update("DELETE FROM lads_segment_member WHERE segment_id = ?", segmentId);
    }

    /** Số thuê bao của ngày {@code day} thoả điều kiện (ước tính trước khi tạo tệp). Chưa có ngày nào → 0. */
    public long countProfiles(SqlFilter filter, LocalDate day) {
        if (day == null) {
            return 0;
        }
        List<Object> args = new ArrayList<>(filter.params().size() + 1);
        args.add(day);
        args.addAll(filter.params());
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + SegmentSqlBuilder.PROFILE_TABLE + " WHERE day = ? AND ("
                + filter.where() + ")", Long.class, args.toArray());
        return n == null ? 0 : n;
    }

    /** Chụp lại thuê bao của ngày {@code day} thoả điều kiện vào tệp (xoá bản cũ trước). Trả số dòng đã nạp. */
    public int materialize(long segmentId, SqlFilter filter, LocalDate day) {
        jdbc.update("DELETE FROM lads_segment_member WHERE segment_id = ?", segmentId);
        if (day == null) {
            return 0;
        }
        List<Object> args = new ArrayList<>(filter.params().size() + 2);
        args.add(segmentId);
        args.add(day);
        args.addAll(filter.params());
        return jdbc.update("INSERT INTO lads_segment_member (segment_id, isdn) SELECT ?, isdn FROM "
                + SegmentSqlBuilder.PROFILE_TABLE + " WHERE day = ? AND (" + filter.where() + ")", args.toArray());
    }

    /** Số thuê bao của tệp {@code baseId} không thuộc tệp nào trong {@code excludeIds} (ước tính phép trừ tệp A − B). */
    public long countSubtract(long baseId, List<Long> excludeIds) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_segment_member a WHERE a.segment_id = ? AND "
                + notIn(excludeIds), Long.class, subtractArgs(null, baseId, excludeIds));
        return n == null ? 0 : n;
    }

    /** Chụp A − B vào tệp {@code segmentId} (xoá bản cũ trước). Trả số dòng đã nạp. */
    public int materializeSubtract(long segmentId, long baseId, List<Long> excludeIds) {
        jdbc.update("DELETE FROM lads_segment_member WHERE segment_id = ?", segmentId);
        return jdbc.update("INSERT INTO lads_segment_member (segment_id, isdn) SELECT ?, a.isdn FROM lads_segment_member a "
                + "WHERE a.segment_id = ? AND " + notIn(excludeIds), subtractArgs(segmentId, baseId, excludeIds));
    }

    private static String notIn(List<Long> excludeIds) {
        return "NOT EXISTS (SELECT 1 FROM lads_segment_member b WHERE b.isdn = a.isdn AND b.segment_id IN ("
                + String.join(", ", Collections.nCopies(excludeIds.size(), "?")) + "))";
    }

    private static Object[] subtractArgs(Long segmentId, long baseId, List<Long> excludeIds) {
        List<Object> args = new ArrayList<>(excludeIds.size() + 2);
        if (segmentId != null) {
            args.add(segmentId);
        }
        args.add(baseId);
        args.addAll(excludeIds);
        return args.toArray();
    }

    public long countMembers(long segmentId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_segment_member WHERE segment_id = ?", Long.class, segmentId);
        return n == null ? 0 : n;
    }

    /** Trang thành viên kèm vài thuộc tính của ngày dữ liệu mới nhất (nếu thuê bao có trong ảnh chụp ngày đó). */
    public List<MemberRow> page(long segmentId, int offset, int limit) {
        return jdbc.query("SELECT m.isdn, p.province_code_active, p.real_package_data, p.g_volume "
                        + "FROM lads_segment_member m LEFT JOIN " + SegmentSqlBuilder.PROFILE_TABLE + " p "
                        + "ON p.day = (SELECT MAX(day) FROM lads_subscriber_snapshot_day) AND p.isdn = m.isdn "
                        + "WHERE m.segment_id = ? ORDER BY m.isdn LIMIT ? OFFSET ?",
                (rs, i) -> new MemberRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)),
                segmentId, limit, offset);
    }
}
