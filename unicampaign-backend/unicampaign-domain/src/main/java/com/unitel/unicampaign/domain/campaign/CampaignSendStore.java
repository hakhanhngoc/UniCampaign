package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.common.Times;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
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
     * Câu SQL lấy thuê bao của tệp đưa vào chiến dịch. {@code limit} null → cả tệp. Có {@code limit} (chiến dịch Thử
     * nghiệm) → mẫu ngẫu nhiên {@code limit} số: xếp theo md5(isdn:mau:campaignId) rồi lấy {@code limit} số đầu.
     * Mẫu ngẫu nhiên nhưng cố định theo chiến dịch, vì mỗi hành động lập danh sách riêng ({@link #plan}) và ước tính
     * lần gửi tiếp theo ({@link #segmentSplit}) phải ra đúng cùng tập khách; chiến dịch khác (kể cả bản nhân bản) ra
     * mẫu khác. Muối {@code :mau:} khác muối chia nhóm để mẫu không gắn với cách chia nhóm.
     * Tham số theo thứ tự: segmentId, rồi (nếu có limit) campaignId, limit — thêm bằng {@link #memberArgs}.
     */
    static String memberSql(Long limit) {
        return limit == null
                ? "SELECT isdn FROM lads_segment_member WHERE segment_id = ?"
                : "SELECT isdn FROM lads_segment_member WHERE segment_id = ? "
                        + "ORDER BY md5(isdn || ':mau:' || CAST(? AS TEXT)) LIMIT ?";
    }

    static void memberArgs(List<Object> args, long campaignId, long segmentId, Long limit) {
        args.add(segmentId);
        if (limit != null) {
            args.add(campaignId);
            args.add(limit);
        }
    }

    /**
     * Thêm các tin của một hành động cho phần thuê bao thuộc nhóm: thành viên tệp ({@link #memberSql}: cả tệp, hoặc
     * mẫu ngẫu nhiên {@code limit} số với chiến dịch Thử nghiệm), xếp theo md5(isdn:campaignId) để chia nhóm ngẫu
     * nhiên nhưng cố định, lấy đoạn [{@code loPercent}, {@code hiPercent}) phần trăm. Đã có (chạy lại) → bỏ qua.
     *
     * @return số dòng thêm mới
     */
    public int plan(long campaignId, long workspaceId, long segmentId, Long limit, int loPercent, int hiPercent,
                    String groupId, String actionId, int actionNo, String channel, Instant dueAt, Instant now) {
        List<Object> args = new ArrayList<>(List.of(campaignId, workspaceId, groupId, actionId, actionNo, channel,
                Times.toOffset(dueAt), Times.toOffset(now), campaignId));
        memberArgs(args, campaignId, segmentId, limit);
        args.add(loPercent);
        args.add(hiPercent);
        return jdbc.update("INSERT INTO lads_campaign_send (id, campaign_id, workspace_id, group_id, action_id, action_no, "
                        + "channel, isdn, status, due_at, attempts, created_at) "
                        + "SELECT nextval('lads_campaign_send_seq'), ?, ?, ?, ?, ?, ?, r.isdn, 'PENDING', ?, 0, ? "
                        + "FROM (SELECT m.isdn, row_number() OVER (ORDER BY md5(m.isdn || ':' || CAST(? AS TEXT))) - 1 AS rn, "
                        + "count(*) OVER () AS n "
                        + "FROM (" + memberSql(limit) + ") m) r "
                        + "WHERE r.rn * 100 >= r.n * ? AND r.rn * 100 < r.n * ? "
                        + "ON CONFLICT (campaign_id, action_id, isdn) DO NOTHING",
                args.toArray());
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

    /** Như {@link #finish}, kèm mã tin nhà cung cấp trả (ADA WhatsApp: data[0]) để khớp webhook trạng thái giao tin (V31). */
    public void finish(long id, String status, int attempts, String senderCode, String resultCode, String detail,
                       Instant sentAt, String providerMsgId, Instant now) {
        jdbc.update("UPDATE lads_campaign_send SET status = ?, attempts = ?, sender_code = ?, result_code = ?, detail = ?, "
                        + "sent_at = ?, provider_msg_id = ?, updated_at = ? WHERE id = ?",
                status, attempts, senderCode, cut(resultCode, 32), cut(detail, 500),
                sentAt == null ? null : Times.toOffset(sentAt), cut(providerMsgId, 64), Times.toOffset(now), id);
    }

    /**
     * Ghi chi phí của một tin đã đẩy tới gateway (V34): đơn giá và số tin SMS ghép lúc gửi, {@code cost} = phần tính
     * vào Đã chi (0 khi lỗi và bật Hoàn tài nguyên).
     */
    public void charge(long id, BigDecimal unitPrice, int smsParts, BigDecimal cost) {
        jdbc.update("UPDATE lads_campaign_send SET unit_price = ?, sms_parts = ?, cost = ? WHERE id = ?",
                unitPrice, smsParts, cost, id);
    }

    /** Số thuê bao có ít nhất một tin gửi lỗi (FAILED) — tập Chạy lại (BR-08.8). */
    public long failedSubscribers(long campaignId) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE campaign_id = ? AND status = 'FAILED'",
                Long.class, campaignId);
        return n == null ? 0 : n;
    }

    /** {@link #failedSubscribers} theo chiến dịch (chiến dịch không có tin lỗi thì không có trong kết quả). */
    public Map<Long, Long> failedSubscribersByCampaign(Collection<Long> campaignIds) {
        Map<Long, Long> out = new HashMap<>();
        if (campaignIds == null || campaignIds.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT campaign_id, COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE status = 'FAILED' AND campaign_id IN ("
                        + campaignIds.stream().map(id -> "?").collect(Collectors.joining(",")) + ") GROUP BY campaign_id",
                rs -> {
                    out.put(rs.getLong(1), rs.getLong(2));
                }, campaignIds.toArray());
        return out;
    }

    /** Thêm vào tệp {@code segmentId} các thuê bao gửi lỗi của chiến dịch (tệp chạy lại); trả số thuê bao đã thêm. */
    public int copyFailedSubscribers(long campaignId, long segmentId) {
        return jdbc.update("INSERT INTO lads_segment_member (segment_id, isdn) SELECT DISTINCT ?, isdn FROM lads_campaign_send "
                + "WHERE campaign_id = ? AND status = 'FAILED' ON CONFLICT DO NOTHING", segmentId, campaignId);
    }

    /** Đã chi của chiến dịch = tổng chi phí các tin đã đẩy tới gateway (V34). */
    public BigDecimal spent(long campaignId) {
        BigDecimal v = jdbc.queryForObject("SELECT COALESCE(SUM(cost), 0) FROM lads_campaign_send WHERE campaign_id = ?",
                BigDecimal.class, campaignId);
        return v == null ? BigDecimal.ZERO : v;
    }

    /** Đã chi theo chiến dịch (chiến dịch chưa có tin nào thì không có trong kết quả). */
    public Map<Long, BigDecimal> spentByCampaign(Collection<Long> campaignIds) {
        Map<Long, BigDecimal> out = new HashMap<>();
        if (campaignIds == null || campaignIds.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT campaign_id, COALESCE(SUM(cost), 0) FROM lads_campaign_send WHERE campaign_id IN ("
                        + campaignIds.stream().map(id -> "?").collect(Collectors.joining(",")) + ") GROUP BY campaign_id",
                rs -> {
                    out.put(rs.getLong(1), rs.getBigDecimal(2));
                }, campaignIds.toArray());
        return out;
    }

    /** Trạng thái giao tin theo webhook, theo thứ tự chỉ tiến (V31); FAILED là trạng thái cuối. */
    public static final List<String> DELIVERY_STATUSES = List.of("ACCEPTED", "SENT", "DELIVERED", "READ", "FAILED");

    /**
     * Ghi trạng thái giao tin của tin có mã nhà cung cấp {@code providerMsgId} trong kênh {@code channel}: chỉ tiến
     * (ACCEPTED &lt; SENT &lt; DELIVERED &lt; READ), FAILED ghi đè được ACCEPTED / SENT nhưng không ghi đè DELIVERED / READ
     * (khách đã nhận), và không gì ghi đè FAILED. Webhook tới trễ / lặp lại vì vậy vô hại.
     *
     * @return số dòng đổi (0 = không có tin nào khớp hoặc trạng thái không tiến)
     */
    public int updateDelivery(String channel, String providerMsgId, String status, Instant at) {
        return jdbc.update("UPDATE lads_campaign_send SET delivery_status = ?, delivery_at = ? "
                        + "WHERE provider_msg_id = ? AND channel = ? AND (delivery_status IS NULL OR ("
                        + "delivery_status <> 'FAILED' AND " + RANK.replace("$", "?") + " > " + RANK.replace("$", "delivery_status")
                        + " AND NOT (? = 'FAILED' AND delivery_status IN ('DELIVERED', 'READ'))))",
                status, Times.toOffset(at), providerMsgId, channel, status, status);
    }

    private static final String RANK = "(CASE $ WHEN 'ACCEPTED' THEN 1 WHEN 'SENT' THEN 2 WHEN 'DELIVERED' THEN 3 "
            + "WHEN 'READ' THEN 4 WHEN 'FAILED' THEN 5 ELSE 0 END)";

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

    /** Như {@link #sentBySenderSince(String, Instant)}, chỉ đếm tin của một kênh (cùng mã có ở nhiều kênh). */
    public long sentBySenderSince(String channel, String senderCode, Instant from) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_campaign_send WHERE status = 'SENT' AND channel = ? "
                + "AND LOWER(sender_code) = LOWER(?) AND sent_at >= ?", Long.class, channel, senderCode, Times.toOffset(from));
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
        return counts(campaignId, null);
    }

    /** Như {@link #counts(long)}, chỉ tính tin của một kênh ({@code channel} = tên {@code Channel}; null = mọi kênh). */
    public Counts counts(long campaignId, String channel) {
        Map<String, Long> m = new HashMap<>();
        jdbc.query("SELECT status, COUNT(*) FROM lads_campaign_send WHERE campaign_id = ?" + channelFilter(channel)
                        + " GROUP BY status",
                rs -> {
                    m.put(rs.getString(1), rs.getLong(2));
                }, args(channel, campaignId));
        return new Counts(m.getOrDefault(SENT, 0L), m.getOrDefault(FAILED, 0L),
                m.getOrDefault(PENDING, 0L) + m.getOrDefault(SENDING, 0L), m.getOrDefault(SKIPPED, 0L));
    }

    /** Số thuê bao đã nhận ít nhất một tin, theo nhóm hành động (id nhóm trong JSON). */
    public Map<String, Long> reachedByGroup(long campaignId) {
        return reachedByGroup(campaignId, null);
    }

    /** Như {@link #reachedByGroup(long)}, chỉ tính tin của một kênh (null = mọi kênh). */
    public Map<String, Long> reachedByGroup(long campaignId, String channel) {
        Map<String, Long> m = new HashMap<>();
        jdbc.query("SELECT group_id, COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE campaign_id = ? AND status = 'SENT'"
                + channelFilter(channel) + " GROUP BY group_id", rs -> {
                    m.put(rs.getString(1), rs.getLong(2));
                }, args(channel, campaignId));
        return m;
    }

    /**
     * Số tin đã gửi / lỗi / đã nhận theo kênh của một chiến dịch (kênh → [đã gửi, lỗi, đã nhận]); "đã nhận" = webhook
     * báo DELIVERED / READ (hiện chỉ WhatsApp). Kênh chưa có tin nào thì không có.
     */
    public Map<String, long[]> perChannelOfCampaign(long campaignId) {
        Map<String, long[]> m = new HashMap<>();
        jdbc.query("SELECT channel, COUNT(*) FILTER (WHERE status = 'SENT'), COUNT(*) FILTER (WHERE status = 'FAILED'), "
                        + DELIVERED_COUNT + " FROM lads_campaign_send WHERE campaign_id = ? GROUP BY channel",
                rs -> {
                    m.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3), rs.getLong(4)});
                }, campaignId);
        return m;
    }

    /**
     * Đếm theo hành động của một chiến dịch: ACTION_ID → [đã gửi, lỗi, chờ gửi (PENDING + SENDING), bỏ qua, đã nhận].
     * Hành động chưa có dòng gửi nào thì không có.
     */
    public Map<String, long[]> perActionOfCampaign(long campaignId) {
        Map<String, long[]> m = new HashMap<>();
        jdbc.query("SELECT action_id, COUNT(*) FILTER (WHERE status = 'SENT'), COUNT(*) FILTER (WHERE status = 'FAILED'), "
                        + "COUNT(*) FILTER (WHERE status IN ('PENDING', 'SENDING')), COUNT(*) FILTER (WHERE status = 'SKIPPED'), "
                        + DELIVERED_COUNT + " FROM lads_campaign_send WHERE campaign_id = ? GROUP BY action_id",
                rs -> {
                    m.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6)});
                }, campaignId);
        return m;
    }

    private static final String DELIVERED_COUNT =
            "COUNT(*) FILTER (WHERE status = 'SENT' AND delivery_status IN ('DELIVERED', 'READ'))";

    private static String channelFilter(String channel) {
        return channel == null ? "" : " AND channel = ?";
    }

    /** Tham số bind: các tham số đầu rồi kênh (nếu lọc theo kênh). */
    private static Object[] args(String channel, Object... head) {
        if (channel == null) return head;
        Object[] out = java.util.Arrays.copyOf(head, head.length + 1);
        out[head.length] = channel;
        return out;
    }

    /** Tin gửi thành công mỗi ngày (giờ Lào) trong [from, to) của một chiến dịch (campaignId) hoặc cả workspace. */
    public Map<LocalDate, Long> sentPerDay(Long workspaceId, Long campaignId, Instant from, Instant to) {
        return sentPerDay(workspaceId, campaignId, null, from, to);
    }

    /** Như trên, chỉ tính tin của một kênh ({@code channel} null = mọi kênh). */
    public Map<LocalDate, Long> sentPerDay(Long workspaceId, Long campaignId, String channel, Instant from, Instant to) {
        Map<LocalDate, Long> m = new HashMap<>();
        String scope = campaignId != null ? "campaign_id = ?" : "workspace_id = ?";
        jdbc.query("SELECT CAST(sent_at AT TIME ZONE '" + Times.ZONE.getId() + "' AS DATE) AS d, COUNT(*) FROM lads_campaign_send "
                        + "WHERE " + scope + " AND status = 'SENT' AND sent_at >= ? AND sent_at < ?" + channelFilter(channel)
                        + " GROUP BY d",
                rs -> {
                    m.put(rs.getObject(1, LocalDate.class), rs.getLong(2));
                }, args(channel, campaignId != null ? campaignId : workspaceId, Times.toOffset(from), Times.toOffset(to)));
        return m;
    }

    /** Số tin gửi thành công / lỗi và Đã chi theo chiến dịch. */
    public record CampaignSendStats(long sent, long failed, BigDecimal spent) {
    }

    /**
     * Tin chốt kết quả (SENT / FAILED) trong [from, to) theo {@code updated_at} như {@link #perChannel}, gom theo chiến
     * dịch: số gửi thành công, số lỗi, tổng chi phí đã ghi (V34; tin trước V34 không có chi phí).
     */
    public Map<Long, CampaignSendStats> perCampaign(long workspaceId, Instant from, Instant to) {
        Map<Long, CampaignSendStats> m = new HashMap<>();
        jdbc.query("SELECT campaign_id, COUNT(*) FILTER (WHERE status = 'SENT'), COUNT(*) FILTER (WHERE status = 'FAILED'), "
                        + "COALESCE(SUM(cost), 0) FROM lads_campaign_send WHERE workspace_id = ? AND status IN ('SENT', 'FAILED') "
                        + "AND updated_at >= ? AND updated_at < ? GROUP BY campaign_id",
                rs -> {
                    m.put(rs.getLong(1), new CampaignSendStats(rs.getLong(2), rs.getLong(3), rs.getBigDecimal(4)));
                }, workspaceId, Times.toOffset(from), Times.toOffset(to));
        return m;
    }

    /** Số thuê bao khác nhau đã nhận tin của workspace trong [from, to). */
    public long reachedCustomers(long workspaceId, Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE workspace_id = ? "
                + "AND status = 'SENT' AND sent_at >= ? AND sent_at < ?", Long.class, workspaceId, Times.toOffset(from),
                Times.toOffset(to));
        return n == null ? 0 : n;
    }

    /** Số tin gửi thành công / lỗi / đã nhận (webhook DELIVERED / READ) của workspace trong [from, to), theo kênh. */
    public Map<String, long[]> perChannel(long workspaceId, Instant from, Instant to) {
        Map<String, long[]> m = new HashMap<>();
        jdbc.query("SELECT channel, COUNT(*) FILTER (WHERE status = 'SENT'), COUNT(*) FILTER (WHERE status = 'FAILED'), "
                        + DELIVERED_COUNT + " FROM lads_campaign_send WHERE workspace_id = ? AND updated_at >= ? AND updated_at < ? "
                        + "GROUP BY channel",
                rs -> {
                    m.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3), rs.getLong(4)});
                }, workspaceId, Times.toOffset(from), Times.toOffset(to));
        return m;
    }

    // ── Tin gửi lỗi cho email cảnh báo (V25) ─────────────────────────────────────────────────────────────────────

    /** Một nguyên nhân lỗi và số tin gặp phải. */
    public record FailureReason(String detail, long count) {
    }

    /** Chiến dịch có tin FAILED được ghi trong (from, to]. */
    public List<Long> campaignsWithFailures(Instant from, Instant to) {
        return jdbc.queryForList("SELECT DISTINCT campaign_id FROM lads_campaign_send WHERE status = 'FAILED' "
                + "AND updated_at > ? AND updated_at <= ? ORDER BY campaign_id", Long.class, Times.toOffset(from),
                Times.toOffset(to));
    }

    /** Số tin FAILED của chiến dịch được ghi trong (from, to]. */
    public long failedBetween(long campaignId, Instant from, Instant to) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_campaign_send WHERE campaign_id = ? AND status = 'FAILED' "
                + "AND updated_at > ? AND updated_at <= ?", Long.class, campaignId, Times.toOffset(from), Times.toOffset(to));
        return n == null ? 0 : n;
    }

    /** Lúc ghi tin FAILED sớm nhất của chiến dịch trong (from, to]; null = không có. */
    public Instant firstFailedAt(long campaignId, Instant from, Instant to) {
        java.sql.Timestamp t = jdbc.queryForObject("SELECT MIN(updated_at) FROM lads_campaign_send WHERE campaign_id = ? "
                + "AND status = 'FAILED' AND updated_at > ? AND updated_at <= ?", java.sql.Timestamp.class, campaignId,
                Times.toOffset(from), Times.toOffset(to));
        return t == null ? null : t.toInstant();
    }

    /** Các nguyên nhân lỗi nhiều nhất của chiến dịch trong (from, to] — theo nội dung chi tiết (hoặc mã kết quả). */
    public List<FailureReason> topFailureReasons(long campaignId, Instant from, Instant to, int limit) {
        return jdbc.query("SELECT COALESCE(detail, result_code, '?') AS reason, COUNT(*) AS n FROM lads_campaign_send "
                        + "WHERE campaign_id = ? AND status = 'FAILED' AND updated_at > ? AND updated_at <= ? "
                        + "GROUP BY 1 ORDER BY 2 DESC, 1 LIMIT ?",
                (rs, i) -> new FailureReason(rs.getString(1), rs.getLong(2)),
                campaignId, Times.toOffset(from), Times.toOffset(to), limit);
    }

    // ── Lần gửi tiếp theo (yêu cầu 21/12/2026 mục 6) ─────────────────────────────────────────────────────────────

    /**
     * Đếm một tập thuê bao sẽ nhận tin: {@code customers} = tổng; {@code whitelisted} = số có trong
     * whitelist bắn thử đang bật; {@code excluded} = số thuộc tệp của chiến dịch loại trừ còn RUNNING; {@code
     * eligibleWhitelist} / {@code eligibleAll} = số sẽ thật sự được gửi ở chế độ WHITELIST / ALL (đã trừ loại trừ).
     * Đếm theo thuê bao (không theo tin).
     */
    public record Audience(long customers, long whitelisted, long excluded, long eligibleWhitelist, long eligibleAll) {
        public static final Audience ZERO = new Audience(0, 0, 0, 0, 0);

        public Audience plus(Audience o) {
            return new Audience(customers + o.customers, whitelisted + o.whitelisted, excluded + o.excluded,
                    eligibleWhitelist + o.eligibleWhitelist, eligibleAll + o.eligibleAll);
        }
    }

    /** Đã lập danh sách gửi ({@code SEND_PLANNED_AT} có giá trị). */
    public boolean isPlanned(long campaignId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT send_planned_at IS NOT NULL FROM lads_campaign WHERE id = ?",
                Boolean.class, campaignId));
    }

    /** Hạn sớm nhất của các tin còn chờ (PENDING / SENDING); null = không còn tin nào. */
    public Instant nextDue(long campaignId) {
        java.sql.Timestamp t = jdbc.queryForObject("SELECT MIN(due_at) FROM lads_campaign_send WHERE campaign_id = ? "
                + "AND status IN ('PENDING', 'SENDING')", java.sql.Timestamp.class, campaignId);
        return t == null ? null : t.toInstant();
    }

    /** Số tin còn chờ có hạn trước {@code before} (cùng đợt gửi). */
    public long pendingBefore(long campaignId, Instant before) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_campaign_send WHERE campaign_id = ? "
                + "AND status IN ('PENDING', 'SENDING') AND due_at < ?", Long.class, campaignId, Times.toOffset(before));
        return n == null ? 0 : n;
    }

    /** Thuê bao của các tin còn chờ có hạn trước {@code before}, theo {@link Audience}. */
    public Audience pendingAudience(long campaignId, Instant before, List<Long> excludeCampaignIds) {
        List<Object> args = new ArrayList<>(ids(excludeCampaignIds));   // biểu thức loại trừ đứng trước FROM của f
        args.add(campaignId);
        args.add(Times.toOffset(before));
        return jdbc.queryForObject("WITH f AS (SELECT s.isdn, " + WHITELISTED + " AS wl, "
                        + excludedExpr(excludeCampaignIds) + " AS ex "
                        + "FROM (SELECT DISTINCT isdn FROM lads_campaign_send WHERE campaign_id = ? "
                        + "AND status IN ('PENDING', 'SENDING') AND due_at < ?) s) " + AUDIENCE_SELECT,
                (rs, i) -> audience(rs, 1), args.toArray());
    }

    /**
     * Chia thành viên tệp vào các nhóm y như lúc lập danh sách gửi ({@link #plan}): cùng tập khách ({@link #memberSql},
     * Thử nghiệm = cùng mẫu ngẫu nhiên {@code limit} số), xếp theo md5(isdn:campaignId), nhóm {@code i} nhận đoạn phần trăm [{@code bounds[i-1]}, {@code bounds[i]})
     * ({@code bounds} là mốc trên cộng dồn, không giảm, ≤ 100). Trả về {@link Audience} của từng nhóm.
     */
    public Audience[] segmentSplit(long campaignId, long segmentId, Long limit, int[] bounds, List<Long> excludeCampaignIds) {
        Audience[] out = new Audience[bounds.length];
        Arrays.fill(out, Audience.ZERO);
        if (bounds.length == 0) {
            return out;
        }
        // mốc là số nguyên đã kẹp 0..100 nên ghép thẳng vào câu SQL
        StringBuilder bucket = new StringBuilder("CASE");
        for (int i = 0; i < bounds.length; i++) {
            int b = Math.max(0, Math.min(100, bounds[i]));
            bucket.append(" WHEN r.rn * 100 < r.n * ").append(b).append(" THEN ").append(i);
        }
        bucket.append(" ELSE -1 END");
        List<Object> args = new ArrayList<>();
        memberArgs(args, campaignId, segmentId, limit);
        args.add(campaignId);
        args.addAll(ids(excludeCampaignIds));
        jdbc.query("WITH m AS (" + memberSql(limit) + "), "
                        + "r AS (SELECT isdn, row_number() OVER (ORDER BY md5(isdn || ':' || CAST(? AS TEXT))) - 1 AS rn, "
                        + "count(*) OVER () AS n FROM m), "
                        + "b AS (SELECT r.isdn, " + bucket + " AS g FROM r), "
                        + "f AS (SELECT b.g, b.isdn, " + WHITELISTED.replace("s.isdn", "b.isdn") + " AS wl, "
                        + excludedExpr(excludeCampaignIds).replace("s.isdn", "b.isdn") + " AS ex FROM b WHERE b.g >= 0) "
                        + AUDIENCE_SELECT.replace("FROM f", "FROM f GROUP BY g").replace("SELECT ", "SELECT g, "),
                rs -> {
                    int g = rs.getInt(1);
                    if (g >= 0 && g < out.length) {
                        out[g] = audience(rs, 2);
                    }
                }, args.toArray());
        return out;
    }

    private static final String WHITELISTED = "EXISTS (SELECT 1 FROM lads_test_whitelist w WHERE w.enabled AND w.isdn = s.isdn)";
    private static final String AUDIENCE_SELECT = "SELECT COUNT(*), COUNT(*) FILTER (WHERE wl), COUNT(*) FILTER (WHERE ex), "
            + "COUNT(*) FILTER (WHERE wl AND NOT ex), COUNT(*) FILTER (WHERE NOT ex) FROM f";

    /** "Thuộc tệp của chiến dịch loại trừ đang RUNNING" cho cột {@code s.isdn}; tham số = {@link #ids}. */
    private static String excludedExpr(List<Long> excludeCampaignIds) {
        List<Long> ids = ids(excludeCampaignIds);
        if (ids.isEmpty()) {
            return "FALSE";
        }
        return "EXISTS (SELECT 1 FROM lads_campaign c JOIN lads_segment_member x ON x.segment_id = c.segment_id "
                + "AND x.isdn = s.isdn WHERE c.status = 'RUNNING' AND c.id IN ("
                + ids.stream().map(id -> "?").collect(Collectors.joining(",")) + "))";
    }

    private static List<Long> ids(List<Long> excludeCampaignIds) {
        return excludeCampaignIds == null ? List.of() : excludeCampaignIds.stream().filter(java.util.Objects::nonNull).toList();
    }

    private static Audience audience(java.sql.ResultSet rs, int col) throws java.sql.SQLException {
        return new Audience(rs.getLong(col), rs.getLong(col + 1), rs.getLong(col + 2), rs.getLong(col + 3), rs.getLong(col + 4));
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
