package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Khách <b>chưa đạt mục tiêu</b> của một chiến dịch (mục tiêu tự động AUTO_OCS) — tạo tệp khách hàng hoặc xuất Excel.
 * <ul>
 *   <li><b>Tập nền</b> = khách có ít nhất một tin {@code SENT} (gateway đã nhận — quyết định PO 21/12/2026);
 *       {@code FAILED} / {@code SKIPPED} / nhóm đối chứng không tính. Mốc nhận tin = {@code MIN(sent_at)} của khách.</li>
 *   <li><b>Đạt</b> = thoả {@code goal.conditions}: thuộc tính hồ sơ đọc ảnh chụp thuê bao <i>mới nhất</i>; thuộc tính sự
 *       kiện (vd đăng ký gói VAS, {@code lads_stg_f013}) chỉ tính bản ghi từ lúc khách nhận tin. Không giới hạn bởi cửa
 *       sổ ghi nhận.</li>
 *   <li><b>Chưa đạt</b> = tập nền − Đạt. Khách không có trong ảnh chụp mới nhất thì điều kiện hồ sơ sai ⇒ Chưa đạt.</li>
 * </ul>
 * Tạm làm theo docs/tep_ke_thua_dat_chua_dat.md (chưa có mốc "trạng thái lúc gửi" — khách đã có gói từ trước vẫn tính Đạt).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignGoalOutcomeService {

    /** Số dòng tối đa của file Excel (vượt → 400 EXPORT_TOO_LARGE; tạo tệp khách hàng thì không giới hạn). */
    public static final int EXPORT_MAX = 200_000;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");

    /** Cột của câu ngoài mà điều kiện sự kiện so khớp ({@link SegmentSqlBuilder#buildGoal}). */
    private static final String ISDN_COL = "b.s_isdn";
    private static final String SINCE_COL = "b.s_first_sent";
    private static final String SENT_BASE = "WITH b AS (SELECT isdn AS s_isdn, MIN(sent_at) AS s_first_sent "
            + "FROM lads_campaign_send WHERE campaign_id = ? AND status = 'SENT' GROUP BY isdn) ";

    private final CampaignService campaigns;
    private final SubscriberSnapshotStore snapshots;
    private final SegmentService segments;
    private final JdbcTemplate jdbc;
    private final MessageSource messages;

    /** Lý do không đo được: mục tiêu không phải tự động (OCS) / chưa có điều kiện. */
    public enum Unmeasurable { GOAL_NOT_AUTO, GOAL_NO_CONDITIONS }

    /**
     * @param reason       null = đo được
     * @param snapshotDay  ngày ảnh chụp thuê bao dùng để đo (null = chưa có ảnh chụp nào)
     * @param sent         số khách đã được gửi thành công (tập nền)
     * @param notConverted số khách chưa đạt (0 khi không đo được)
     */
    public record Summary(Unmeasurable reason, LocalDate snapshotDay, long sent, long notConverted) {
    }

    public record Export(String fileName, byte[] content, long rows) {
    }

    record Query(String sql, List<Object> params, LocalDate day) {
    }

    @Transactional(readOnly = true)
    public Summary summary(long workspaceId, long campaignId) {
        Campaign c = campaigns.get(workspaceId, campaignId);
        long sent = sentCount(c.getId());
        Unmeasurable reason = unmeasurable(c);
        if (reason != null) {
            return new Summary(reason, null, sent, 0);
        }
        Query q = query(c);
        return new Summary(null, q.day(), sent, count(q));
    }

    /**
     * Tạo tệp khách hàng loại "Từ kết quả chiến dịch" (CAMPAIGN_OUTCOME, READY ngay) chứa khách chưa đạt. Danh sách chốt
     * lúc tạo (không tự cập nhật). Không có khách nào → 400.
     */
    @Transactional
    public Segment createSegment(long workspaceId, long campaignId, String name, String description, String actor) {
        Campaign c = campaigns.get(workspaceId, campaignId);
        Query q = measurableQuery(c);
        long n = count(q);
        if (n == 0) {
            throw empty(c);
        }
        String desc = description != null && !description.isBlank() ? description
                : messages.getMessage("notConverted.segmentDescription",
                new Object[]{c.getCode(), q.day() == null ? "—" : DAY.format(q.day())},
                "Khách chưa đạt mục tiêu của " + c.getCode() + " (dữ liệu thuê bao ngày "
                        + (q.day() == null ? "—" : DAY.format(q.day())) + ")", LocaleContextHolder.getLocale());
        Segment s = segments.createCampaignOutcome(workspaceId, name, desc, segmentId -> {
            List<Object> params = new ArrayList<>();
            params.add(segmentId);
            params.addAll(q.params());
            return jdbc.update("INSERT INTO lads_segment_member (segment_id, isdn) SELECT ?, x.s_isdn FROM (" + q.sql()
                    + ") x ON CONFLICT DO NOTHING", params.toArray());
        }, actor);
        log.info("[GOAL] {} tạo tệp #{} '{}' từ khách chưa đạt mục tiêu của {} ({} thuê bao, ảnh chụp {})", actor,
                s.getId(), s.getName(), c.getCode(), s.getTotalUsers(), q.day());
        return s;
    }

    /** File Excel danh sách khách chưa đạt (số thuê bao đầy đủ). Tối đa {@link #EXPORT_MAX} dòng. */
    @Transactional(readOnly = true)
    public Export export(long workspaceId, long campaignId) {
        Campaign c = campaigns.get(workspaceId, campaignId);
        Query q = measurableQuery(c);
        long n = count(q);
        if (n > EXPORT_MAX) {
            throw new UniCampaignException(ErrorCode.EXPORT_TOO_LARGE,
                    "Quá nhiều bản ghi (" + n + ", tối đa " + EXPORT_MAX + ")", n, EXPORT_MAX);
        }
        if (n == 0) {
            throw empty(c);
        }
        Locale locale = LocaleContextHolder.getLocale();
        long sent = sentCount(c.getId());
        try (SXSSFWorkbook wb = new SXSSFWorkbook(500); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet(WorkbookUtil.createSafeSheetName(msg(locale, "notConverted.xlsx.sheet", "Chưa đạt mục tiêu")));
            CellStyle bold = wb.createCellStyle();
            Font f = wb.createFont();
            f.setBold(true);
            bold.setFont(f);
            Row title = sh.createRow(0);
            title.createCell(0).setCellValue(msg(locale, "notConverted.xlsx.title", "Khách chưa đạt mục tiêu — {0} {1}",
                    c.getCode(), c.getName()));
            title.getCell(0).setCellStyle(bold);
            sh.createRow(1).createCell(0).setCellValue(msg(locale, "notConverted.xlsx.snapshot",
                    "Dữ liệu thuê bao ngày: {0}", q.day() == null ? "—" : DAY.format(q.day())));
            sh.createRow(2).createCell(0).setCellValue(msg(locale, "notConverted.xlsx.counts",
                    "Đã gửi thành công: {0} khách · Chưa đạt mục tiêu: {1} khách", sent, n));
            sh.createRow(3).createCell(0).setCellValue(msg(locale, "notConverted.xlsx.exportedAt",
                    "Xuất lúc: {0} (giờ Lào)", LocalDateTime.now(Times.ZONE).format(DAY_TIME)));
            Row head = sh.createRow(5);
            String[][] cols = {{"notConverted.xlsx.col.no", "STT"}, {"notConverted.xlsx.col.isdn", "Số thuê bao"},
                    {"notConverted.xlsx.col.firstSent", "Nhận tin đầu tiên (giờ Lào)"}};
            for (int i = 0; i < cols.length; i++) {
                head.createCell(i).setCellValue(msg(locale, cols[i][0], cols[i][1]));
                head.getCell(i).setCellStyle(bold);
            }
            int[] r = {6};
            jdbc.query(q.sql() + " ORDER BY b.s_isdn", rs -> {
                Row row = sh.createRow(r[0]);
                row.createCell(0).setCellValue(r[0] - 5);
                row.createCell(1).setCellValue(rs.getString(1));
                Timestamp ts = rs.getTimestamp(2);
                row.createCell(2).setCellValue(ts == null ? "" : LocalDateTime.ofInstant(ts.toInstant(), Times.ZONE).format(DAY_TIME));
                r[0]++;
            }, q.params().toArray());
            sh.setColumnWidth(0, 8 * 256);
            sh.setColumnWidth(1, 18 * 256);
            sh.setColumnWidth(2, 28 * 256);
            wb.write(out);
            wb.dispose();
            String file = "chua_dat_muc_tieu_" + c.getCode() + "_" + LocalDateTime.now(Times.ZONE).format(FILE_TS) + ".xlsx";
            return new Export(file, out.toByteArray(), n);
        } catch (IOException e) {
            throw new UniCampaignException(ErrorCode.INTERNAL_ERROR, "Không xuất được file Excel: " + e.getMessage());
        }
    }

    /** null = đo được (mục tiêu AUTO_OCS có điều kiện). Dùng chung với {@code SubscriberStateService}. */
    public static Unmeasurable unmeasurable(Campaign c) {
        CampaignGoal g = c.getGoal();
        if (g == null || g.mode() != GoalMode.AUTO_OCS) {
            return Unmeasurable.GOAL_NOT_AUTO;
        }
        if (g.conditions() == null || g.conditions().isEmpty()) {
            return Unmeasurable.GOAL_NO_CONDITIONS;
        }
        return null;
    }

    private Query measurableQuery(Campaign c) {
        Unmeasurable reason = unmeasurable(c);
        if (reason != null) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.goal" + camel(reason),
                    reason == Unmeasurable.GOAL_NOT_AUTO
                            ? "Chiến dịch không có mục tiêu tự động (OCS) nên không xác định được khách chưa đạt"
                            : "Mục tiêu của chiến dịch chưa có điều kiện nên không xác định được khách chưa đạt");
        }
        return query(c);
    }

    /**
     * SELECT {@code s_isdn, s_first_sent} của khách chưa đạt. Ảnh chụp nối trái theo ngày mới nhất (chưa có ảnh chụp →
     * ngày 1970-01-01, không khớp dòng nào ⇒ điều kiện hồ sơ sai); {@code NOT COALESCE(…, false)} để giá trị NULL tính là
     * chưa đạt.
     */
    Query query(Campaign c) {
        SqlFilter f = SegmentSqlBuilder.buildGoal(c.getGoal().conditions(), ISDN_COL, SINCE_COL);
        LocalDate day = snapshots.latestDay().orElse(null);
        String sql = SENT_BASE + "SELECT b.s_isdn, b.s_first_sent FROM b LEFT JOIN " + SegmentSqlBuilder.PROFILE_TABLE
                + " ON " + SegmentSqlBuilder.PROFILE_TABLE + ".day = ? AND " + SegmentSqlBuilder.PROFILE_TABLE
                + ".isdn = b.s_isdn WHERE NOT COALESCE((" + f.where() + "), false)";
        List<Object> params = new ArrayList<>();
        params.add(c.getId());
        params.add(day == null ? LocalDate.EPOCH : day);
        params.addAll(f.params());
        return new Query(sql, List.copyOf(params), day);
    }

    private long count(Query q) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM (" + q.sql() + ") x", Long.class, q.params().toArray());
        return n == null ? 0 : n;
    }

    private long sentCount(long campaignId) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT isdn) FROM lads_campaign_send WHERE campaign_id = ? AND status = 'SENT'",
                Long.class, campaignId);
        return n == null ? 0 : n;
    }

    private static UniCampaignException empty(Campaign c) {
        return UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.notConvertedEmpty",
                "Chiến dịch " + c.getCode() + " không có khách nào chưa đạt mục tiêu", c.getCode());
    }

    private String msg(Locale locale, String key, String def, Object... args) {
        return messages.getMessage(key, args, java.text.MessageFormat.format(def.replace("'", "''"), args), locale);
    }

    /** GOAL_NOT_AUTO → GoalNotAuto (đuôi key thông báo lỗi). */
    private static String camel(Unmeasurable u) {
        StringBuilder sb = new StringBuilder();
        for (String part : u.name().split("_")) {
            sb.append(part.charAt(0)).append(part.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.substring(4);                               // bỏ "Goal"
    }
}
