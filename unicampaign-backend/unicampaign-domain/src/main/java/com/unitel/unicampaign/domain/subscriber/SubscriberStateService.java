package com.unitel.unicampaign.domain.subscriber;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignGoalOutcomeService;
import com.unitel.unicampaign.domain.campaign.CampaignRepository;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Trạng thái khách hàng theo số thuê bao (V33, yêu cầu 24/12/2026): {@code LADS_SUBSCRIBER_RUN_HISTORY} là lịch sử
 * chạy (thuê bao × lượt chạy của chiến dịch), {@code LADS_SUBSCRIBER_STATE} là tổng hợp hiện tại của mỗi số.
 *
 * <p>{@link #refresh} (job mỗi 30 phút), cho từng chiến dịch có tin SENT mới hoặc còn lượt PENDING:
 * <ol>
 *   <li>Ghi / cập nhật lượt chạy từ {@code LADS_CAMPAIGN_SEND} (chỉ số có ít nhất một tin SENT; mốc = tin SENT đầu tiên).</li>
 *   <li>Mục tiêu đo được (AUTO_OCS có điều kiện): đánh giá các lượt PENDING bằng cùng điều kiện với danh sách "chưa đạt"
 *       ({@link SegmentSqlBuilder#buildGoal}: thuộc tính hồ sơ theo ảnh chụp mới nhất, sự kiện từ lúc khách nhận tin).
 *       Thoả → CONVERTED (giữ nguyên về sau). Lần đánh giá đầu tiên ghi luôn {@code BASELINE_MET}.</li>
 *   <li>Hết hạn ghi nhận → NOT_CONVERTED: {@code attributionWindowDays} &gt; 0 thì tính từ tin đầu tiên của khách; = 0 thì
 *       khi chiến dịch đã kết thúc (COMPLETED / CANCELLED). Cộng thêm {@link #DATA_LAG} vì ảnh chụp thuê bao ngày D về
 *       sau ngày D.</li>
 *   <li>Tổng hợp lại {@code LADS_SUBSCRIBER_STATE} cho các số có lượt chạy vừa đổi.</li>
 * </ol>
 * Mỗi chiến dịch một giao dịch riêng: một chiến dịch lỗi (vd điều kiện mục tiêu hỏng) không chặn các chiến dịch khác.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SubscriberStateService {

    public static final String PENDING = "PENDING";
    public static final String CONVERTED = "CONVERTED";
    public static final String NOT_CONVERTED = "NOT_CONVERTED";
    public static final String UNMEASURABLE = "UNMEASURABLE";

    /** Chờ thêm sau khi hết cửa sổ ghi nhận / chiến dịch kết thúc để dữ liệu thuê bao kịp về. */
    static final Duration DATA_LAG = Duration.ofDays(2);
    /** Số lượt chạy tối đa trả về khi tra cứu một số. */
    public static final int HISTORY_MAX = 200;
    /** Lượt chạy hiện tại: chiến dịch lặp chỉ gửi một lần cho mỗi khách (P10), nên luôn 1. */
    static final int RUN_NO = 1;

    private static final String ISDN_COL = "b.s_isdn";
    private static final String SINCE_COL = "b.s_first_sent";

    /** Tổng hợp tin của mỗi số trong một chiến dịch (chỉ số có tin SENT). Tham số: campaignId. */
    static final String AGG = "SELECT isdn, workspace_id, MIN(group_id) AS group_key, "
            + "string_agg(DISTINCT channel, ',' ORDER BY channel) FILTER (WHERE status = 'SENT') AS channels, "
            + "MIN(sent_at) FILTER (WHERE status = 'SENT') AS first_sent, MAX(sent_at) FILTER (WHERE status = 'SENT') AS last_sent, "
            + "COUNT(*) FILTER (WHERE status = 'SENT') AS sent, COUNT(*) FILTER (WHERE status = 'FAILED') AS failed "
            + "FROM lads_campaign_send WHERE campaign_id = ? GROUP BY isdn, workspace_id "
            + "HAVING COUNT(*) FILTER (WHERE status = 'SENT') > 0";

    /** Chiến dịch cần cập nhật: có tin SENT mới hơn lịch sử, hoặc còn lượt PENDING. */
    static final String CAMPAIGNS_TO_REFRESH = "SELECT c.id FROM lads_campaign c WHERE "
            + "EXISTS (SELECT 1 FROM lads_subscriber_run_history h WHERE h.campaign_id = c.id AND h.goal_status = 'PENDING') "
            + "OR EXISTS (SELECT 1 FROM lads_campaign_send s WHERE s.campaign_id = c.id AND s.status = 'SENT' AND s.sent_at > "
            + "COALESCE((SELECT MAX(h.last_sent_at) FROM lads_subscriber_run_history h WHERE h.campaign_id = c.id), "
            + "'-infinity'::timestamptz)) ORDER BY c.id";

    private final JdbcTemplate jdbc;
    private final CampaignRepository campaigns;
    private final SubscriberSnapshotStore snapshots;
    private final PlatformTransactionManager txManager;

    /** Kết quả một vòng cập nhật. */
    public record RefreshResult(int campaigns, int failedCampaigns, int newRuns, int converted, int expired, int states) {
    }

    record CampaignResult(int newRuns, int converted, int expired) {
    }

    /** Trạng thái hiện tại của một số ({@code LADS_SUBSCRIBER_STATE}). */
    public record State(String isdn, int runCount, int campaignCount, int goalMetCount, int noResponseStreak,
                        String goalStatus, Long lastCampaignId, Instant firstSentAt, Instant lastSentAt,
                        Instant lastConvertedAt, Instant updatedAt) {
    }

    /** Một lượt chạy ({@code LADS_SUBSCRIBER_RUN_HISTORY}) kèm mã / tên chiến dịch. */
    public record Run(long id, long campaignId, String campaignCode, String campaignName, long workspaceId, int runNo,
                      String groupKey, String channels, Instant firstSentAt, Instant lastSentAt, int sentCount,
                      int failedCount, Boolean baselineMet, String goalStatus, Instant convertedAt, LocalDate snapshotDay,
                      Instant evaluatedAt) {
    }

    /** Đếm lượt chạy theo trạng thái mục tiêu của một chiến dịch. */
    public record CampaignCounts(long total, long pending, long converted, long notConverted, long unmeasurable,
                                 Instant evaluatedAt) {
    }

    // ───────── Cập nhật ─────────

    public RefreshResult refresh(Instant now) {
        List<Long> ids = jdbc.queryForList(CAMPAIGNS_TO_REFRESH, Long.class);
        LocalDate day = snapshots.latestDay().orElse(null);
        TransactionTemplate tx = new TransactionTemplate(txManager);
        int failed = 0;
        int newRuns = 0;
        int converted = 0;
        int expired = 0;
        for (Long id : ids) {
            try {
                CampaignResult r = tx.execute(st -> refreshCampaign(id, day, now));
                if (r != null) {
                    newRuns += r.newRuns();
                    converted += r.converted();
                    expired += r.expired();
                }
            } catch (Exception e) {
                failed++;
                log.warn("[SUBSCRIBER-STATE] cập nhật lượt chạy của chiến dịch #{} lỗi: {}", id, e.getMessage());
            }
        }
        Integer states = tx.execute(st -> recomputeStates(now));
        RefreshResult res = new RefreshResult(ids.size(), failed, newRuns, converted, expired, states == null ? 0 : states);
        if (!ids.isEmpty()) {
            log.info("[SUBSCRIBER-STATE] {} chiến dịch ({} lỗi): {} lượt mới, {} đạt, {} hết hạn chưa đạt, {} số cập nhật "
                    + "(ảnh chụp {})", res.campaigns(), failed, newRuns, converted, expired, res.states(), day);
        }
        return res;
    }

    CampaignResult refreshCampaign(long campaignId, LocalDate day, Instant now) {
        Campaign c = campaigns.findById(campaignId).orElse(null);
        if (c == null) {
            return new CampaignResult(0, 0, 0);
        }
        boolean measurable = CampaignGoalOutcomeService.unmeasurable(c) == null;
        Object ts = Times.toOffset(now);
        jdbc.update("INSERT INTO lads_subscriber_state (isdn, created_at, updated_at) SELECT DISTINCT isdn, ?, ? "
                + "FROM lads_campaign_send WHERE campaign_id = ? AND status = 'SENT' ON CONFLICT (isdn) DO NOTHING", ts, ts, campaignId);
        jdbc.update("WITH a AS (" + AGG + ") UPDATE lads_subscriber_run_history h SET channels = a.channels, "
                + "last_sent_at = a.last_sent, sent_count = a.sent, failed_count = a.failed, updated_at = ? FROM a "
                + "WHERE h.campaign_id = ? AND h.run_no = ? AND h.isdn = a.isdn AND (h.channels, h.last_sent_at, h.sent_count, "
                + "h.failed_count) IS DISTINCT FROM (a.channels, a.last_sent, a.sent::int, a.failed::int)",
                campaignId, ts, campaignId, RUN_NO);
        int newRuns = jdbc.update("INSERT INTO lads_subscriber_run_history (id, isdn, campaign_id, workspace_id, run_no, "
                + "group_key, channels, first_sent_at, last_sent_at, sent_count, failed_count, goal_status, created_at, updated_at) "
                + "SELECT nextval('lads_subscriber_run_history_seq'), a.isdn, ?, a.workspace_id, ?, a.group_key, a.channels, "
                + "a.first_sent, a.last_sent, a.sent, a.failed, ?, ?, ? FROM (" + AGG + ") a WHERE NOT EXISTS (SELECT 1 FROM "
                + "lads_subscriber_run_history h WHERE h.campaign_id = ? AND h.run_no = ? AND h.isdn = a.isdn) "
                + "ON CONFLICT DO NOTHING",
                campaignId, RUN_NO, measurable ? PENDING : UNMEASURABLE, ts, ts, campaignId, campaignId, RUN_NO);
        int converted = 0;
        int expired = 0;
        if (measurable) {
            converted = evaluate(c, day, now);
            expired = expire(c, now);
        } else {
            // Mục tiêu đổi sang không đo được (sửa chiến dịch đang chạy): lượt còn PENDING không còn cách nào kết luận
            jdbc.update("UPDATE lads_subscriber_run_history SET goal_status = ?, updated_at = ? WHERE campaign_id = ? "
                    + "AND goal_status = ?", UNMEASURABLE, ts, campaignId, PENDING);
        }
        return new CampaignResult(newRuns, converted, expired);
    }

    /**
     * Đánh giá các lượt PENDING: thoả mục tiêu → CONVERTED. Ghi {@code BASELINE_MET} ở lần đầu, {@code SNAPSHOT_DAY} /
     * {@code EVALUATED_AT} mỗi lần. Chỉ đổi {@code UPDATED_AT} khi trạng thái hoặc baseline đổi (để chỉ tổng hợp lại số
     * thật sự thay đổi).
     *
     * @return số lượt vừa chuyển CONVERTED
     */
    int evaluate(Campaign c, LocalDate day, Instant now) {
        SqlFilter f = SegmentSqlBuilder.buildGoal(c.getGoal().conditions(), ISDN_COL, SINCE_COL);
        Object ts = Times.toOffset(now);
        String sql = "UPDATE lads_subscriber_run_history h SET "
                + "baseline_met = COALESCE(h.baseline_met, x.met), "
                + "goal_status = CASE WHEN x.met THEN 'CONVERTED' ELSE h.goal_status END, "
                + "converted_at = CASE WHEN x.met THEN ? ELSE h.converted_at END, "
                + "snapshot_day = ?, evaluated_at = ?, "
                + "updated_at = CASE WHEN x.met OR h.baseline_met IS NULL THEN ? ELSE h.updated_at END "
                + "FROM (WITH b AS (SELECT isdn AS s_isdn, first_sent_at AS s_first_sent FROM lads_subscriber_run_history "
                + "WHERE campaign_id = ? AND run_no = ? AND goal_status = 'PENDING') "
                + "SELECT b.s_isdn, COALESCE((" + f.where() + "), false) AS met FROM b LEFT JOIN " + SegmentSqlBuilder.PROFILE_TABLE
                + " ON " + SegmentSqlBuilder.PROFILE_TABLE + ".day = ? AND " + SegmentSqlBuilder.PROFILE_TABLE + ".isdn = b.s_isdn) x "
                + "WHERE h.campaign_id = ? AND h.run_no = ? AND h.isdn = x.s_isdn AND h.goal_status = 'PENDING'";
        List<Object> params = new ArrayList<>();
        params.add(ts);
        params.add(day == null ? null : Date.valueOf(day));
        params.add(ts);
        params.add(ts);
        params.add(c.getId());
        params.add(RUN_NO);
        params.addAll(f.params());
        params.add(day == null ? Date.valueOf(LocalDate.EPOCH) : Date.valueOf(day));
        params.add(c.getId());
        params.add(RUN_NO);
        jdbc.update(sql, params.toArray());
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lads_subscriber_run_history WHERE campaign_id = ? AND run_no = ? "
                + "AND goal_status = 'CONVERTED' AND converted_at = ?", Integer.class, c.getId(), RUN_NO, ts);
        return n == null ? 0 : n;
    }

    /** Lượt PENDING hết hạn ghi nhận → NOT_CONVERTED. @return số lượt vừa hết hạn */
    int expire(Campaign c, Instant now) {
        Object ts = Times.toOffset(now);
        int window = c.getGoal().attributionWindowDays();
        if (window > 0) {
            return jdbc.update("UPDATE lads_subscriber_run_history SET goal_status = 'NOT_CONVERTED', updated_at = ? "
                            + "WHERE campaign_id = ? AND goal_status = 'PENDING' AND first_sent_at <= ?",
                    ts, c.getId(), Times.toOffset(now.minus(Duration.ofDays(window)).minus(DATA_LAG)));
        }
        if (c.getStatus() != CampaignStatus.COMPLETED && c.getStatus() != CampaignStatus.CANCELLED) {
            return 0;
        }
        Instant end = c.getEndAt() != null && c.getEndAt().isBefore(now) ? c.getEndAt() : c.getUpdatedAt();
        if (end != null && end.plus(DATA_LAG).isAfter(now)) {
            return 0;
        }
        return jdbc.update("UPDATE lads_subscriber_run_history SET goal_status = 'NOT_CONVERTED', updated_at = ? "
                + "WHERE campaign_id = ? AND goal_status = 'PENDING'", ts, c.getId());
    }

    /**
     * Tổng hợp lại {@code LADS_SUBSCRIBER_STATE} cho các số có lượt chạy vừa đổi ({@code UPDATED_AT >= now}). Lượt gần
     * nhất = {@code FIRST_SENT_AT} lớn nhất; chuỗi không phản hồi = số lượt NOT_CONVERTED sau lượt CONVERTED gần nhất.
     */
    int recomputeStates(Instant now) {
        Object ts = Times.toOffset(now);
        return jdbc.update("WITH t AS (SELECT DISTINCT isdn FROM lads_subscriber_run_history WHERE updated_at >= ?), "
                + "agg AS (SELECT h.isdn, COUNT(*) AS runs, COUNT(DISTINCT h.campaign_id) AS camps, "
                + "COUNT(*) FILTER (WHERE h.goal_status = 'CONVERTED') AS met, MIN(h.first_sent_at) AS f, "
                + "MAX(h.last_sent_at) AS l, MAX(h.converted_at) AS lc, "
                + "MAX(h.first_sent_at) FILTER (WHERE h.goal_status = 'CONVERTED') AS lcf "
                + "FROM lads_subscriber_run_history h JOIN t ON t.isdn = h.isdn GROUP BY h.isdn), "
                + "streak AS (SELECT h.isdn, COUNT(*) FILTER (WHERE h.goal_status = 'NOT_CONVERTED' AND h.first_sent_at > "
                + "COALESCE(agg.lcf, '-infinity'::timestamptz)) AS n FROM lads_subscriber_run_history h "
                + "JOIN agg ON agg.isdn = h.isdn GROUP BY h.isdn), "
                + "last AS (SELECT DISTINCT ON (h.isdn) h.isdn, h.campaign_id, h.goal_status FROM lads_subscriber_run_history h "
                + "JOIN t ON t.isdn = h.isdn ORDER BY h.isdn, h.first_sent_at DESC, h.id DESC) "
                + "UPDATE lads_subscriber_state s SET run_count = agg.runs, campaign_count = agg.camps, goal_met_count = agg.met, "
                + "no_response_streak = streak.n, goal_status = last.goal_status, last_campaign_id = last.campaign_id, "
                + "first_sent_at = agg.f, last_sent_at = agg.l, last_converted_at = agg.lc, updated_at = ? "
                + "FROM agg JOIN streak ON streak.isdn = agg.isdn JOIN last ON last.isdn = agg.isdn WHERE s.isdn = agg.isdn",
                ts, ts);
    }

    // ───────── Tra cứu ─────────

    /** Chuẩn hoá số tra cứu về dạng 856…; không hợp lệ → 400 VALIDATION_ERROR (trường isdn). */
    public static String normalizeIsdn(String raw) {
        return IsdnNormalizer.normalize(raw).orElseThrow(() -> {
            String v = raw == null ? "" : raw.trim();
            return UniCampaignException.validation(List.of(
                    new FieldViolation("isdn", "error.validation.isdn", "Số thuê bao không hợp lệ: " + v, v)));
        });
    }

    @Transactional(readOnly = true)
    public Optional<State> state(String isdn) {
        return jdbc.query("SELECT isdn, run_count, campaign_count, goal_met_count, no_response_streak, goal_status, "
                + "last_campaign_id, first_sent_at, last_sent_at, last_converted_at, updated_at FROM lads_subscriber_state "
                + "WHERE isdn = ?", (rs, i) -> new State(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                rs.getString(6), (Long) rs.getObject(7, Long.class), instant(rs, 8), instant(rs, 9), instant(rs, 10),
                instant(rs, 11)), isdn).stream().findFirst();
    }

    /** Lịch sử chạy của một số, mới nhất trước, tối đa {@link #HISTORY_MAX}. {@code workspaceId} null = mọi workspace. */
    @Transactional(readOnly = true)
    public List<Run> history(String isdn, Long workspaceId) {
        List<Object> params = new ArrayList<>();
        params.add(isdn);
        String ws = "";
        if (workspaceId != null) {
            ws = " AND h.workspace_id = ?";
            params.add(workspaceId);
        }
        params.add(HISTORY_MAX);
        return jdbc.query("SELECT h.id, h.campaign_id, c.code, c.name, h.workspace_id, h.run_no, h.group_key, h.channels, "
                + "h.first_sent_at, h.last_sent_at, h.sent_count, h.failed_count, h.baseline_met, h.goal_status, h.converted_at, "
                + "h.snapshot_day, h.evaluated_at FROM lads_subscriber_run_history h JOIN lads_campaign c ON c.id = h.campaign_id "
                + "WHERE h.isdn = ?" + ws + " ORDER BY h.first_sent_at DESC, h.id DESC LIMIT ?", (rs, i) -> new Run(
                rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getInt(6), rs.getString(7),
                rs.getString(8), instant(rs, 9), instant(rs, 10), rs.getInt(11), rs.getInt(12),
                (Boolean) rs.getObject(13, Boolean.class), rs.getString(14), instant(rs, 15),
                rs.getDate(16) == null ? null : rs.getDate(16).toLocalDate(), instant(rs, 17)), params.toArray());
    }

    /** Đếm lượt chạy của một chiến dịch theo trạng thái mục tiêu (đã lưu, không tính lại). */
    @Transactional(readOnly = true)
    public CampaignCounts campaignCounts(long campaignId) {
        Map<Status, Long> m = new EnumMap<>(Status.class);
        Instant[] evaluated = {null};
        jdbc.query("SELECT goal_status, COUNT(*), MAX(evaluated_at) FROM lads_subscriber_run_history WHERE campaign_id = ? "
                + "GROUP BY goal_status", rs -> {
            m.put(Status.valueOf(rs.getString(1)), rs.getLong(2));
            Instant e = instant(rs, 3);
            if (e != null && (evaluated[0] == null || e.isAfter(evaluated[0]))) {
                evaluated[0] = e;
            }
        }, campaignId);
        long total = m.values().stream().mapToLong(Long::longValue).sum();
        return new CampaignCounts(total, m.getOrDefault(Status.PENDING, 0L), m.getOrDefault(Status.CONVERTED, 0L),
                m.getOrDefault(Status.NOT_CONVERTED, 0L), m.getOrDefault(Status.UNMEASURABLE, 0L), evaluated[0]);
    }

    private enum Status { PENDING, CONVERTED, NOT_CONVERTED, UNMEASURABLE }

    private static Instant instant(ResultSet rs, int col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }
}
