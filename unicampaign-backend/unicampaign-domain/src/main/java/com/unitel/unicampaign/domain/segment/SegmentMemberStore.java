package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Truy cập LADS_SEGMENT_MEMBER / LADS_SUBSCRIBER_PROFILE bằng JDBC (nạp hàng loạt, INSERT … SELECT) — JPA không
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

    /** Số thuê bao thoả điều kiện (ước tính trước khi tạo tệp). */
    public long countProfiles(SqlFilter filter) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_subscriber_profile WHERE " + filter.where(),
                Long.class, filter.params().toArray());
        return n == null ? 0 : n;
    }

    /** Chụp lại danh sách thuê bao thoả điều kiện vào tệp (xoá bản cũ trước). Trả số dòng đã nạp. */
    public int materialize(long segmentId, SqlFilter filter) {
        jdbc.update("DELETE FROM lads_segment_member WHERE segment_id = ?", segmentId);
        List<Object> args = new ArrayList<>(filter.params().size() + 1);
        args.add(segmentId);
        args.addAll(filter.params());
        return jdbc.update("INSERT INTO lads_segment_member (segment_id, isdn) SELECT ?, isdn FROM lads_subscriber_profile WHERE "
                + filter.where(), args.toArray());
    }

    public long countMembers(long segmentId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_segment_member WHERE segment_id = ?", Long.class, segmentId);
        return n == null ? 0 : n;
    }

    /** Trang thành viên kèm vài thuộc tính hồ sơ (nếu thuê bao có trong LADS_SUBSCRIBER_PROFILE). */
    public List<MemberRow> page(long segmentId, int offset, int limit) {
        return jdbc.query("SELECT m.isdn, p.province_code_active, p.real_package_data, p.g_volume "
                        + "FROM lads_segment_member m LEFT JOIN lads_subscriber_profile p ON p.isdn = m.isdn "
                        + "WHERE m.segment_id = ? ORDER BY m.isdn LIMIT ? OFFSET ?",
                (rs, i) -> new MemberRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)),
                segmentId, limit, offset);
    }
}
