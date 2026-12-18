package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.DashboardService.ChannelStat;
import com.unitel.unicampaign.domain.campaign.DashboardService.Metric;
import com.unitel.unicampaign.domain.campaign.DashboardService.Range;
import com.unitel.unicampaign.domain.campaign.DashboardService.Summary;
import com.unitel.unicampaign.domain.campaign.DashboardService.TrendPoint;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.GoalCategoryRepository;
import com.unitel.unicampaign.domain.workspace.Workspace;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Xuất Excel dashboard workspace (SRS UC-04 bước 7A / trường 16, BR-04.6): một tệp .xlsx theo workspace hiện tại và
 * khoảng {@code from..to} đang lọc, kèm kỳ so sánh N ngày liền trước. 5 sheet: Tổng quan KPI, Xu hướng theo ngày, Hiệu quả
 * theo kênh, Top 5 chiến dịch ROI, Hiệu quả theo Nhóm & Mục tiêu. Tiêu đề theo Accept-Language.
 * <p>
 * Số tin SMS đã gửi và KH đã tiếp cận lấy từ bộ máy gửi tin ({@link CampaignSendStore}); chuyển đổi, chi phí, doanh thu
 * chưa có nguồn = 0 và ROI để trống; Top 5 ROI chỉ có dòng tiêu đề (chưa chiến dịch nào có "Đã chi"). Sheet Nhóm & Mục tiêu đếm thật số chiến dịch và KH mục tiêu của các
 * chiến dịch có lúc Đang chạy trong kỳ ({@link CampaignRunState#ranDuring}).
 */
@Service
@RequiredArgsConstructor
public class DashboardExcelService {

    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DashboardService dashboard;
    private final CampaignRepository campaigns;
    private final GoalCategoryRepository goalCategories;
    private final WorkspaceRepository workspaces;
    private final MessageSource messages;

    /** Một dòng của sheet Nhóm & Mục tiêu. */
    record Breakdown(String label, long campaigns, long targetCustomers) {
    }

    @Transactional(readOnly = true)
    public byte[] export(long workspaceId, Range range) {
        Locale locale = LocaleContextHolder.getLocale();
        Summary summary = dashboard.summary(workspaceId, range);
        List<TrendPoint> trend = dashboard.trend(workspaceId, range);
        List<ChannelStat> channels = dashboard.channels(workspaceId, range);
        List<Campaign> ran = campaigns.findRunStateCandidates(workspaceId, range.endExclusive(), CampaignRunState.MAY_HAVE_RUN)
                .stream().filter(c -> CampaignRunState.ranDuring(c, range.start(), range.endExclusive())).toList();
        Workspace ws = workspaces.findById(workspaceId).orElse(null);

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Writer w = new Writer(wb, locale);
            writeKpi(w, ws, range, summary);
            writeTrend(w, trend);
            writeChannels(w, channels);
            writeTop(w);
            writeBreakdown(w, ran);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UniCampaignException(ErrorCode.INTERNAL_ERROR, "Không xuất được file Excel: " + e.getMessage());
        }
    }

    private void writeKpi(Writer w, Workspace ws, Range range, Summary s) {
        Sheet sh = w.sheet("dashboard.xlsx.sheet.kpi", "Tổng quan KPI");
        int days = range.days();
        LocalDate prevFrom = range.from().minusDays(days);
        LocalDate prevTo = range.from().minusDays(1);
        w.info(sh, 0, "dashboard.xlsx.workspace", "Workspace",
                ws == null ? "" : ws.getCode() + " — " + ws.getName());
        w.info(sh, 1, "dashboard.xlsx.period", "Kỳ báo cáo",
                range.from() + " → " + range.to() + " (" + w.msg("dashboard.xlsx.days", days + " ngày", days) + ")");
        w.info(sh, 2, "dashboard.xlsx.comparePeriod", "Kỳ so sánh", prevFrom + " → " + prevTo);
        w.info(sh, 3, "dashboard.xlsx.exportedAt", "Thời điểm xuất",
                LocalDateTime.ofInstant(Instant.now(), Times.ZONE).format(TS_FORMAT));
        w.info(sh, 4, "dashboard.xlsx.noteLabel", "Ghi chú", w.msg("dashboard.xlsx.note",
                "Số tin SMS đã gửi và khách hàng đã tiếp cận lấy từ bộ máy gửi tin chiến dịch; báo nhận, chuyển đổi, chi phí và "
                        + "doanh thu bằng 0 cho tới khi có nguồn dữ liệu."));
        int r = 6;
        w.header(sh, r++, List.of(
                new String[]{"dashboard.xlsx.metric", "Chỉ số"},
                new String[]{"dashboard.xlsx.current", "Kỳ này"},
                new String[]{"dashboard.xlsx.previous", "Kỳ so sánh"},
                new String[]{"dashboard.xlsx.growth", "Thay đổi (%)"}));
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.runningCampaigns", "Chiến dịch đang chạy", s.runningCampaigns());
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.pendingApprovals", "Chờ duyệt", s.pendingApprovals());
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.totalCampaigns", "Tổng chiến dịch", s.totalCampaigns());
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.reachedCustomers", "Khách hàng đã tiếp cận", s.reachedCustomers());
        // Chỉ tiêu kinh doanh (BR-04.5) — cần nguồn chi phí / BI, chưa có
        Metric none = Metric.compare(0, 0);
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.revenue", "Doanh thu / ARPU tăng thêm", none);
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.reactivated", "Thuê bao kích hoạt lại", none);
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.upgrades", "Nâng cấp gói", none);
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.newAppUsers", "Người dùng app mới", none);
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.spent", "Đã chi", none);
        r = metricRow(w, sh, r, "dashboard.xlsx.kpi.grossProfit", "Lợi nhuận gộp", none);
        Row roi = sh.createRow(r);
        roi.createCell(0).setCellValue(w.msg("dashboard.xlsx.kpi.roi", "ROI (%)"));
        w.width(sh, new int[]{34, 16, 16, 14});
    }

    private static int metricRow(Writer w, Sheet sh, int r, String key, String def, Metric m) {
        Row row = sh.createRow(r);
        row.createCell(0).setCellValue(w.msg(key, def));
        row.createCell(1).setCellValue(m.total());
        if (m.previousTotal() != null) {
            row.createCell(2).setCellValue(m.previousTotal());
        }
        if (m.growth() != null) {
            row.createCell(3).setCellValue(m.growth());
        }
        return r + 1;
    }

    private void writeTrend(Writer w, List<TrendPoint> trend) {
        Sheet sh = w.sheet("dashboard.xlsx.sheet.trend", "Xu hướng theo ngày");
        w.header(sh, 0, List.of(
                new String[]{"dashboard.xlsx.date", "Ngày"},
                new String[]{"dashboard.xlsx.sent", "Đã gửi"},
                new String[]{"dashboard.xlsx.opened", "Mở"},
                new String[]{"dashboard.xlsx.clicked", "Click"},
                new String[]{"dashboard.xlsx.converted", "Chuyển đổi"}));
        int r = 1;
        for (TrendPoint p : trend) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(p.date());
            row.createCell(1).setCellValue(p.sent());
            row.createCell(2).setCellValue(p.opens());
            row.createCell(3).setCellValue(p.clicks());
            row.createCell(4).setCellValue(p.conversions());
        }
        w.width(sh, new int[]{14, 12, 12, 12, 14});
    }

    private void writeChannels(Writer w, List<ChannelStat> channels) {
        Sheet sh = w.sheet("dashboard.xlsx.sheet.channel", "Hiệu quả theo kênh");
        w.header(sh, 0, List.of(
                new String[]{"dashboard.xlsx.channel", "Kênh"},
                new String[]{"dashboard.xlsx.sent", "Đã gửi"},
                new String[]{"dashboard.xlsx.delivered", "Đã nhận"},
                new String[]{"dashboard.xlsx.opened", "Mở"},
                new String[]{"dashboard.xlsx.clicked", "Click"},
                new String[]{"dashboard.xlsx.converted", "Chuyển đổi"}));
        int r = 1;
        for (ChannelStat c : channels) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(c.channel().name());
            row.createCell(1).setCellValue(c.sent());
            row.createCell(2).setCellValue(c.delivered());
            row.createCell(3).setCellValue(c.opened());
            row.createCell(4).setCellValue(c.clicked());
            row.createCell(5).setCellValue(c.converted());
        }
        w.width(sh, new int[]{14, 12, 12, 12, 12, 14});
    }

    /**
     * Top 5 hiệu quả nhất / kém nhất theo ROI (UC-04 trường 14). ROI = Lợi nhuận gộp / Đã chi cần chi phí thực tế và doanh
     * thu tăng thêm — bộ máy gửi tin chưa ghi chi phí, nên hai bảng chỉ có dòng tiêu đề.
     */
    private void writeTop(Writer w) {
        Sheet sh = w.sheet("dashboard.xlsx.sheet.top", "Top 5 chiến dịch ROI");
        List<String[]> cols = List.of(
                new String[]{"dashboard.xlsx.rank", "Hạng"},
                new String[]{"dashboard.xlsx.campaignCode", "Mã chiến dịch"},
                new String[]{"dashboard.xlsx.campaignName", "Tên chiến dịch"},
                new String[]{"dashboard.xlsx.mode", "Chế độ"},
                new String[]{"dashboard.xlsx.group", "Nhóm chiến dịch"},
                new String[]{"dashboard.xlsx.goalCategory", "Mục tiêu chuẩn"},
                new String[]{"dashboard.xlsx.kpi.spent", "Đã chi"},
                new String[]{"dashboard.xlsx.kpi.grossProfit", "Lợi nhuận gộp"},
                new String[]{"dashboard.xlsx.kpi.roi", "ROI (%)"});
        w.title(sh, 0, "dashboard.xlsx.top.best", "Top 5 hiệu quả nhất");
        w.header(sh, 1, cols);
        w.title(sh, 3, "dashboard.xlsx.top.worst", "Top 5 kém nhất");
        w.header(sh, 4, cols);
        w.width(sh, new int[]{8, 14, 32, 14, 22, 22, 14, 16, 10});
    }

    private void writeBreakdown(Writer w, List<Campaign> ran) {
        Sheet sh = w.sheet("dashboard.xlsx.sheet.breakdown", "Hiệu quả theo Nhóm & Mục tiêu");
        Map<Long, String> goalNames = new HashMap<>();
        goalCategories.findAll().forEach(g -> goalNames.put(g.getId(), g.getName()));
        String noGroup = w.msg("dashboard.xlsx.noGroup", "(Không có nhóm)");
        String noGoal = w.msg("dashboard.xlsx.noGoal", "(Chưa chọn mục tiêu)");
        List<Breakdown> byGroup = group(ran, c -> c.getGroup() == null ? noGroup : c.getGroup().getName());
        List<Breakdown> byGoal = group(ran, c -> {
            Long id = c.getGoal() == null ? null : c.getGoal().categoryId();
            return id == null ? noGoal : goalNames.getOrDefault(id, "#" + id);
        });
        int r = 0;
        w.title(sh, r++, "dashboard.xlsx.byGroup", "Theo nhóm chiến dịch");
        r = breakdownTable(w, sh, r, "dashboard.xlsx.group", "Nhóm chiến dịch", byGroup);
        r++;
        w.title(sh, r++, "dashboard.xlsx.byGoal", "Theo mục tiêu chuẩn");
        breakdownTable(w, sh, r, "dashboard.xlsx.goalCategory", "Mục tiêu chuẩn", byGoal);
        w.width(sh, new int[]{30, 14, 14, 12, 12, 18, 20, 16, 10});
    }

    /** Gom theo nhãn; sắp số chiến dịch giảm dần, hoà thì theo nhãn. */
    static List<Breakdown> group(List<Campaign> ran, Function<Campaign, String> label) {
        Map<String, long[]> acc = new LinkedHashMap<>();
        for (Campaign c : ran) {
            long[] a = acc.computeIfAbsent(label.apply(c), k -> new long[2]);
            a[0]++;
            a[1] += c.getTargetCount();
        }
        List<Breakdown> out = new ArrayList<>();
        acc.forEach((k, a) -> out.add(new Breakdown(k, a[0], a[1])));
        out.sort(Comparator.comparingLong(Breakdown::campaigns).reversed().thenComparing(Breakdown::label));
        return out;
    }

    private static int breakdownTable(Writer w, Sheet sh, int r, String firstKey, String firstDef, List<Breakdown> rows) {
        w.header(sh, r++, List.of(
                new String[]{firstKey, firstDef},
                new String[]{"dashboard.xlsx.campaignCount", "Số chiến dịch"},
                new String[]{"dashboard.xlsx.targetCustomers", "KH mục tiêu"},
                new String[]{"dashboard.xlsx.kpi.spent", "Đã chi"},
                new String[]{"dashboard.xlsx.converted", "Chuyển đổi"},
                new String[]{"dashboard.xlsx.conversionRate", "Tỷ lệ chuyển đổi (%)"},
                new String[]{"dashboard.xlsx.kpi.revenue", "Doanh thu / ARPU tăng thêm"},
                new String[]{"dashboard.xlsx.kpi.grossProfit", "Lợi nhuận gộp"},
                new String[]{"dashboard.xlsx.kpi.roi", "ROI (%)"}));
        for (Breakdown b : rows) {
            Row row = sh.createRow(r++);
            row.createCell(0).setCellValue(b.label());
            row.createCell(1).setCellValue(b.campaigns());
            row.createCell(2).setCellValue(b.targetCustomers());
            row.createCell(3).setCellValue(0);
            row.createCell(4).setCellValue(0);
            // Tỷ lệ chuyển đổi, doanh thu, lợi nhuận, ROI: chưa có nguồn — để trống tỷ lệ / ROI, 0 cho số tiền
            row.createCell(6).setCellValue(0);
            row.createCell(7).setCellValue(0);
        }
        return r;
    }

    /** Tiện ích ghi sheet: tiêu đề theo ngôn ngữ, kiểu chữ đậm dùng chung. */
    private final class Writer {
        private final XSSFWorkbook wb;
        private final Locale locale;
        private final CellStyle headerStyle;
        private final CellStyle boldStyle;

        Writer(XSSFWorkbook wb, Locale locale) {
            this.wb = wb;
            this.locale = locale;
            Font bold = wb.createFont();
            bold.setBold(true);
            headerStyle = wb.createCellStyle();
            headerStyle.setFont(bold);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            boldStyle = wb.createCellStyle();
            boldStyle.setFont(bold);
        }

        String msg(String key, String def, Object... args) {
            return messages.getMessage(key, args, def, locale);
        }

        Sheet sheet(String key, String def) {
            return wb.createSheet(WorkbookUtil.createSafeSheetName(msg(key, def)));
        }

        void header(Sheet sh, int r, List<String[]> cols) {
            Row row = sh.createRow(r);
            for (int i = 0; i < cols.size(); i++) {
                Cell c = row.createCell(i);
                c.setCellValue(msg(cols.get(i)[0], cols.get(i)[1]));
                c.setCellStyle(headerStyle);
            }
        }

        void title(Sheet sh, int r, String key, String def) {
            Cell c = sh.createRow(r).createCell(0);
            c.setCellValue(msg(key, def));
            c.setCellStyle(boldStyle);
        }

        void info(Sheet sh, int r, String key, String def, String value) {
            Row row = sh.createRow(r);
            Cell label = row.createCell(0);
            label.setCellValue(msg(key, def));
            label.setCellStyle(boldStyle);
            row.createCell(1).setCellValue(value);
        }

        void width(Sheet sh, int[] chars) {
            for (int i = 0; i < chars.length; i++) {
                sh.setColumnWidth(i, chars[i] * 256);
            }
        }
    }

    /** Tên tệp tải về: {@code dashboard-<MÃ WS>-<from>_<to>.xlsx}. */
    @Transactional(readOnly = true)
    public String fileName(long workspaceId, Range range) {
        String code = workspaces.findById(workspaceId).map(Workspace::getCode).orElse(String.valueOf(workspaceId));
        return "dashboard-" + code.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + range.from() + "_" + range.to() + ".xlsx";
    }
}
