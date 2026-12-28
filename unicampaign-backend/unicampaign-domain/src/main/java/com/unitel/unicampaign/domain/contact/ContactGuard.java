package com.unitel.unicampaign.domain.contact;

import com.unitel.unicampaign.domain.charging.CggwGift;
import com.unitel.unicampaign.domain.common.Times;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;

/**
 * Chốt chặn chống làm phiền trước mỗi tin (SRS mục 2.4.3 Bước 0, BR-06.15, BR-06.18) và bộ lọc khi import tệp (BR-11.7
 * ý 3). Các lớp làm được khi chưa có tham số BSD chốt; quy tắc nào chưa cấu hình thì không chặn:
 * <ol>
 *   <li>Danh sách không gửi (Blacklist / VIP / nội bộ / doanh nghiệp / opt-out) — {@code LADS_CONTACT_BLOCK}.</li>
 *   <li>Không phải đầu số Unitel.</li>
 *   <li>Rời mạng / khoá 2 chiều: ACT_STATUS của ảnh chụp thuê bao ngày mới nhất nằm trong danh sách mã bị chặn. Số
 *       không có trong ảnh chụp thì không chặn (ảnh chụp có thể chưa nạp).</li>
 *   <li>Frequency Cap ngày / tuần: đếm tin SENT tới số đó trên mọi chiến dịch và workspace. Chỉ áp cho tin nhắn:
 *       lượt cộng tài nguyên qua CGGW không bị giới hạn tần suất và không được đếm.</li>
 * </ol>
 * Chưa làm: opt-out qua tin MO (chưa có luồng nhận MO), loại trùng liên workspace (chưa có quy tắc ưu tiên), chống tặng
 * ưu đãi lặp (engine chưa thực thi hành động tặng).
 */
@Component
@RequiredArgsConstructor
public class ContactGuard {

    private static final String LATEST_DAY = "(SELECT MAX(day) FROM lads_subscriber_snapshot_day)";

    private final JdbcTemplate jdbc;
    private final ContactPolicyService policies;

    public ContactPolicy policy() {
        return policies.get();
    }

    /** Lý do không gửi tin nhắn tới {@code isdn} lúc {@code now}, hoặc {@code null} nếu được gửi. */
    public String skipReason(String isdn, ContactPolicy p, Instant now) {
        return skipReason(isdn, p, now, true);
    }

    /**
     * Như trên; {@code message} = false (lượt cộng tài nguyên qua CGGW) thì bỏ qua Frequency Cap — vẫn chặn danh sách
     * không gửi, số ngoài Unitel và thuê bao rời mạng / khoá 2 chiều.
     */
    public String skipReason(String isdn, ContactPolicy p, Instant now, boolean message) {
        List<String> types = jdbc.queryForList("SELECT block_type FROM lads_contact_block WHERE isdn = ? ORDER BY block_type",
                String.class, isdn);
        if (!types.isEmpty()) {
            return "Thuộc danh sách không gửi: " + String.join(", ", types.stream()
                    .map(t -> ContactBlockType.valueOf(t).label()).toList());
        }
        if (!p.unitel(isdn)) {
            return "Không phải đầu số Unitel";
        }
        if (!p.blockedActStatus().isEmpty()) {
            List<String> st = jdbc.queryForList("SELECT act_status FROM lads_subscriber_snapshot WHERE day = " + LATEST_DAY
                    + " AND isdn = ?", String.class, isdn);
            if (!st.isEmpty() && st.get(0) != null && p.blockedActStatus().contains(st.get(0).trim())) {
                return "Thuê bao rời mạng / khoá 2 chiều (ACT_STATUS " + st.get(0).trim() + ")";
            }
        }
        if (!message) {
            return null;
        }
        if (p.freqCapDay() != null && sentSince(isdn, startOfDay(now)) >= p.freqCapDay()) {
            return "Đã nhận đủ " + p.freqCapDay() + " tin trong ngày (giới hạn tần suất)";
        }
        if (p.freqCapWeek() != null && sentSince(isdn, startOfWeek(now)) >= p.freqCapWeek()) {
            return "Đã nhận đủ " + p.freqCapWeek() + " tin trong tuần (giới hạn tần suất)";
        }
        return null;
    }

    /** Lọc trước khi nạp tệp: bỏ số ngoài đầu số Unitel. Danh sách trả về giữ thứ tự. */
    public static List<String> unitelOnly(List<String> isdns, ContactPolicy p) {
        return p.unitelPrefixes().isEmpty() ? isdns : isdns.stream().filter(p::unitel).toList();
    }

    /**
     * Sau khi nạp tệp: xoá thành viên có ACT_STATUS bị chặn ở ảnh chụp ngày mới nhất; trả số đã xoá. Không cấu hình mã
     * nào hoặc ảnh chụp chưa nạp → 0.
     */
    public int removeBlockedMembers(long segmentId, ContactPolicy p) {
        if (p.blockedActStatus().isEmpty()) {
            return 0;
        }
        String in = String.join(",", Collections.nCopies(p.blockedActStatus().size(), "?"));
        Object[] args = new Object[p.blockedActStatus().size() + 1];
        args[0] = segmentId;
        for (int i = 0; i < p.blockedActStatus().size(); i++) {
            args[i + 1] = p.blockedActStatus().get(i);
        }
        return jdbc.update("DELETE FROM lads_segment_member m USING lads_subscriber_snapshot s WHERE m.segment_id = ? "
                + "AND s.day = " + LATEST_DAY + " AND s.isdn = m.isdn AND TRIM(s.act_status) IN (" + in + ")", args);
    }

    private long sentSince(String isdn, Instant since) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_campaign_send WHERE isdn = ? AND status = 'SENT' "
                + "AND channel <> '" + CggwGift.SEND_CHANNEL + "' AND sent_at >= ?", Long.class, isdn, OffsetDateTime.ofInstant(since, ZoneOffset.UTC));
        return n == null ? 0 : n;
    }

    static Instant startOfDay(Instant now) {
        return LocalDate.ofInstant(now, Times.ZONE).atStartOfDay(Times.ZONE).toInstant();
    }

    /** Thứ Hai 00:00 giờ Lào của tuần chứa {@code now}. */
    static Instant startOfWeek(Instant now) {
        LocalDate d = LocalDate.ofInstant(now, Times.ZONE);
        return d.minusDays(d.getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue()).atStartOfDay(Times.ZONE).toInstant();
    }
}
