package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.common.Times;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Truy cập LADS_CAMPAIGN_SEND (V22) bằng JDBC: danh sách gửi có thể lên hàng triệu dòng (INSERT … SELECT từ
 * LADS_SEGMENT_MEMBER), và việc nhận việc gửi cần {@code FOR UPDATE SKIP LOCKED}. Mốc {@code SEND_PLANNED_AT} của
 * LADS_CAMPAIGN cố ý không ánh xạ vào entity: Hibernate ghi mọi cột khi lưu, một entity nạp trước lúc lập danh sách
 * sẽ ghi đè mốc này về null.
 */
@Component
@RequiredArgsConstructor
public class CampaignSendStore {

    public static final String PENDING = "PENDING";
    public static final String SENDING = "SENDING";
    public static final String SENT = "SENT";
    public static final String FAILED = "FAILED";
    public static final String SKIPPED = "SKIPPED";

    private final JdbcTemplate jdbc;

    /** Một tin đã nhận để gửi (đã chuyển SENDING). */
    public record SendRow(long id, long campaignId, long workspaceId, String actionId, String isdn, int attempts) {
    }

    /** Đếm theo trạng thái của một chiến dịch. */
    public record Counts(long sent, long failed, long pending, long skipped) {
        public static final Counts ZERO = new Counts(0, 0, 0, 0);
    }

    /** Chiến dịch đang chạy (loại STATIC) chưa lập danh sách gửi. */
    public List<Long> campaignsToPlan() {
        return jdbc.queryForList("SELECT id FROM lads_campaign WHERE status = 'RUNNING' AND type = 'STATIC' "
                + "AND send_planned_at IS NULL ORDER BY id", Long.class);
    }

    /**
     * Thêm các tin của một hành động cho phần thuê bao thuộc nhóm: thành viên tệp (tối đa {@code limit} số đầu theo
     * thứ tự ISDN — chiến dịch Thử nghiệm), xếp theo md5(isdn:campaignId) để chia nhóm ngẫu nhiên nhưng cố định, lấy
     * đoạn [{@code loPercent}, {@code hiPercent}) phần trăm. Đã có (chạy lại) → bỏ qua.
     *
     * @return số dòng thêm mới
     */
    public int plan(long campaignId, long workspaceId, long segmentId, Long limit, int loPercent, int hiPercent,
                    String groupId, String actionId, int actionNo, String channel, Instant dueAt, Instant now) {
        return jdbc.update("INSERT INTO lads_campaign_send (id, campaign_id, workspace_id, group_id, action_id, action_no, "
                        + "channel, isdn, status, due_at, attempts, created_at) "
                        + "SELECT nextval('lads_campaign_send_seq'), ?, ?, ?, ?, ?, ?, r.isdn, 'PENDING', ?, 0, ? "
                        + "FROM (SELECT m.isdn, row_number() OVER (ORDER BY md5(m.isdn || ':' || CAST(? AS TEXT))) - 1 AS rn, "
                        + "count(*) OVER () AS n "
                        + "FROM (SELECT isdn FROM lads_segment_member WHERE segment_id = ? ORDER BY isdn LIMIT ?) m) r "
                        + "WHERE r.rn * 100 >= r.n * ? AND r.rn * 100 < r.n * ? "
                        + "ON CONFLICT (campaign_id, action_id, isdn) DO NOTHING",
                campaignId, workspaceId, groupId, actionId, actionNo, channel, Times.toOffset(dueAt), Times.toOffset(now),
                campaignId, segmentId, limit == null ? Long.MAX_VALUE : limit, loPercent, hiPercent);
    }

    public void markPlanned(long campaignId, Instant now) {
        jdbc.update("UPDATE lads_campaign SET send_planned_at = ? WHERE id = ?", Times.toOffset(now), campaignId);
    }

    /**
     * Nhận tối đa {@code batch} tin tới hạn của chiến dịch đang RUNNING (tạm dừng thì tin chờ nguyên), chuyển SENDING.
     * Tự commit (ngoài transaction) để tin đã nhận không bị job khác lấy lại.
     */
    public List<SendRow> claimDue(Instant now, int batch) {
        return jdbc.query("UPDATE lads_campaign_send s SET status = 'SENDING', updated_at = ? WHERE s.id IN ("
                        + "SELECT s2.id FROM lads_campaign_send s2 JOIN lads_campaign c ON c.id = s2.campaign_id "
                        + "WHERE s2.status = 'PENDING' AND s2.due_at <= ? AND c.status = 'RUNNING' "
                        + "ORDER BY s2.due_at, s2.id LIMIT ? FOR UPDATE OF s2 SKIP LOCKED) "
                        + "RETURNING s.id, s.campaign_id, s.workspace_id, s.action_id, s.isdn, s.attempts",
                (rs, i) -> new SendRow(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5),
                        rs.getInt(6)),
                Times.toOffset(now), Times.toOffset(now), batch);
    }

    /** Ghi kết quả cuối (SENT / FAILED / SKIPPED) của một tin. */
    public void finish(long id, String status, int attempts, String senderCode, String resultCode, String detail,
                       Instant sentAt, Instant now) {
        jdbc.update("UPDATE lads_campaign_send SET status = ?, attempts = ?, sender_code = ?, result_code = ?, detail = ?, "
                        + "sent_at = ?, updated_at = ? WHERE id = ?",
                status, attempts, senderCode, cut(resultCode, 32), cut(detail, 500),
                sentAt == null ? null : Times.toOffset(sentAt), Times.toOffset(now), id);
    }

    /** Trả tin về PENDING với hạn mới (khung giờ không gửi, hết hạn mức ngày, gửi lại sau lỗi kết nối). */
    public void reschedule(long id, Instant dueAt, int attempts, String senderCode, String resultCode, String detail,
                           Instant now) {
        jdbc.update("UPDATE lads_campaign_send SET status = 'PENDING', due_at = ?, attempts = ?, sender_code = ?, "
                        + "result_code = ?, detail = ?, updated_at = ? WHERE id = ?",
                Times.toOffset(dueAt), attempts, senderCode, cut(resultCode, 32), cut(detail, 500), Times.toOffset(now), id);
    }

    /** Tin còn chờ của chiến dịch đã hoàn thành / bị huỷ → SKIPPED. */
    public int skipFinished(Instant now) {
        return jdbc.update("UPDATE lads_campaign_send s SET status = 'SKIPPED', updated_at = ?, "
                + "detail = 'Chiến dịch đã kết thúc hoặc bị huỷ trước khi tới lượt gửi' WHERE s.status = 'PENDING' "
                + "AND EXISTS (SELECT 1 FROM lads_campaign c WHERE c.id = s.campaign_id "
                + "AND c.status IN ('COMPLETED', 'CANCELLED'))", Times.toOffset(now));
    }

    /**
     * Tin còn SENDING khi BE khởi động = BE dừng giữa lúc gửi: không biết tin đã tới gateway chưa, nên ghi FAILED
     * thay vì gửi lại (tránh khách nhận hai lần).
     */
    public int failInterrupted(Instant now) {
        return jdbc.update("UPDATE lads_campaign_send SET status = 'FAILED', updated_at = ?, "
                + "detail = 'BE dừng khi đang gửi — không rõ tin đã tới gateway chưa nên không gửi lại' "
                + "WHERE status = 'SENDING'", Times.toOffset(now));
    }

    /** Số tin đầu số đã gửi thành công từ {@code from} (đầu ngày giờ Lào) — so với hạn mức ngày. */
    public long sentBySenderSince(String senderCode, Instant from) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_campaign_send WHERE status = 'SENT' "
                + "AND LOWER(sender_code) = LOWER(?) AND sent_at >= ?", Long.class, senderCode, Times.toOffset(from));
        return n == null ? 0 : n;
    }

    /** Số tin SENT từ {@code from} theo (kênh, mã đầu số chữ thường) — khoá {@code SenderNumberService.sentKey}. */
    public Map<String, Long> sentBySenderSince(Instant from) {
        Map<String, Long> out = new HashMap<>();
        jdbc.query("SELECT channel, LOWER(sender_code) AS code, COUNT(*) AS n FROM lads_campaign_send "
                        + "WHERE status = 'SENT' AND sent_at >= ? AND sender_code IS NOT NULL GROUP BY channel, LOWER(sender_code)",
                rs -> {
                    out.put(rs.getString("channel") + ":" + rs.getString("code"), rs.getLong("n"));
                }, Times.toOffset(from));
        return out;
    }

    public boolean whitelisted(String isdn) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM lads_test_whitelist WHERE enabled AND isdn = ?)", Boolean.class, isdn));
    }

    /** Mã chiến dịch loại trừ còn RUNNING có {@code isdn} trong tệp; null = không thuộc chiến dịch nào. */
    public String excludedBy(String isdn, List<Long> campaignIds) {
        if (campaignIds == null || campaignIds.isEmpty()) {
            return null;
        }
        String in = campaignIds.stream().map(id -> "?").collect(Collectors.joining(","));
        Object[] args = new Object[campaignIds.size() + 1];
        args[0] = isdn;
        for (int i = 0; i < campaignIds.size(); i++) {
            args[i + 1] = campaignIds.get(i);
        }
        List<String> codes = jdbc.queryForList("SELECT c.code FROM lads_campaign c JOIN lads_segment_member m "
                + "ON m.segment_id = c.segment_id AND m.isdn = ? WHERE c.status = 'RUNNING' AND c.id IN (" + in + ") "
                + "ORDER BY c.id LIMIT 1", String.class, args);
        return codes.isEmpty() ? null : codes.get(0);
    }

    // ── Số liệu cho báo cáo chiến dịch / dashboard ─────────────────────────────────────────────────────────────

    public Counts counts(long campaignId) {
        Map<String, Long> m = new HashMap<>();
        jdbc.query("SELECT status, COUNT(*) FROM lads_campaign_send WHERE campaign_id = ? GROUP BY status",
                rs -> {
                    m.put(rs.getString(1), rs.getLong(2));
                }, campaignId);
        return new Counts(m.getOrDefault(SENT, 0L), m.getOrDefault(FAILED, 0L),
                m.getOrDefault(PENDING, 0L) + m.getOrDefault(SENDING, 0L), m.getOrDefault(SKIPPED, 0L));
    }

    /** Số thuê bao đã nhận ít nhất một tin, theo nhóm hành động (id nhóm trong JSON). */
    public Map<String, Long> reachedByGroup(long campaignId) {
        Map<String, Long> m = new HashMap<>();
        jdbc.query("SELECT group_id, COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE campaign_id = ? AND status = 'SENT' "
                + "GROUP BY group_id", rs -> {
                    m.put(rs.getString(1), rs.getLong(2));
                }, campaignId);
        return m;
    }

    /** Tin gửi thành công mỗi ngày (giờ Lào) trong [from, to) của một chiến dịch (campaignId) hoặc cả workspace. */
    public Map<LocalDate, Long> sentPerDay(Long workspaceId, Long campaignId, Instant from, Instant to) {
        Map<LocalDate, Long> m = new HashMap<>();
        String scope = campaignId != null ? "campaign_id = ?" : "workspace_id = ?";
        jdbc.query("SELECT CAST(sent_at AT TIME ZONE '" + Times.ZONE.getId() + "' AS DATE) AS d, COUNT(*) FROM lads_campaign_send "
                        + "WHERE " + scope + " AND status = 'SENT' AND sent_at >= ? AND sent_at < ? GROUP BY d",
                rs -> {
                    m.put(rs.getObject(1, LocalDate.class), rs.getLong(2));
                }, campaignId != null ? campaignId : workspaceId, Times.toOffset(from), Times.toOffset(to));
        return m;
    }

    /** Số thuê bao khác nhau đã nhận tin của workspace trong [from, to). */
    public long reachedCustomers(long workspaceId, Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE workspace_id = ? "
                + "AND status = 'SENT' AND sent_at >= ? AND sent_at < ?", Long.class, workspaceId, Times.toOffset(from),
                Times.toOffset(to));
        return n == null ? 0 : n;
    }

    /** Số tin gửi thành công / lỗi của workspace trong [from, to), theo kênh. */
    public Map<String, long[]> perChannel(long workspaceId, Instant from, Instant to) {
        Map<String, long[]> m = new HashMap<>();
        jdbc.query("SELECT channel, COUNT(*) FILTER (WHERE status = 'SENT'), COUNT(*) FILTER (WHERE status = 'FAILED') "
                        + "FROM lads_campaign_send WHERE workspace_id = ? AND updated_at >= ? AND updated_at < ? GROUP BY channel",
                rs -> {
                    m.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3)});
                }, workspaceId, Times.toOffset(from), Times.toOffset(to));
        return m;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
