package com.unitel.unicampaign.domain.dashboard;

import com.unitel.unicampaign.domain.audit.AuditLogRepository;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignRepository;
import com.unitel.unicampaign.domain.campaign.CampaignRunState;
import com.unitel.unicampaign.domain.campaign.DashboardService.Metric;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceStatus;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dashboard Super Admin toàn hệ thống (QA DEV-022, quyết định PO 28/11/2026 — SRS 3.1.1–3.1.4, 3.1.6, 3.1.7;
 * "Công ty" = Workspace). Mỗi chỉ số so với thời điểm T₀ = now − periodDays ({@link Metric#compare}):
 * <ul>
 *   <li>totalUsers / totalCampaigns: tổng hiện tại vs số bản ghi có {@code CREATED_AT ≤ T₀} (chiến dịch đã xoá cứng
 *       không đếm lại được — giới hạn chấp nhận);</li>
 *   <li>activeWorkspaces: số ACTIVE hiện tại vs số workspace đã tạo tới T₀ mà sự kiện LOCK/UNLOCK SUCCESS mới nhất
 *       ≤ T₀ (nhật ký) không phải LOCK — không có sự kiện ⇒ ACTIVE;</li>
 *   <li>runningCampaigns: số RUNNING hiện tại vs số đang chạy tại T₀ dựng từ HISTORY ({@link CampaignRunState}).</li>
 * </ul>
 * Top workspace: chỉ workspace có ≥ 1 chiến dịch, giảm dần theo số chiến dịch, hoà thì theo code; Excel khớp đúng
 * danh sách với cùng {@code limit}.
 */
@Service
@RequiredArgsConstructor
public class AdminDashboardService {

    static final int MAX_DAYS = 365;
    static final int MAX_LIMIT = 50;
    static final List<String> LOCK_ACTIONS = List.of("LOCK", "UNLOCK");

    private static final String[][] TOP_HEADERS = {
            {"dashboard.export.rank", "Hạng"},
            {"dashboard.export.code", "Mã workspace"},
            {"dashboard.export.name", "Tên workspace"},
            {"dashboard.export.status", "Trạng thái"},
            {"dashboard.export.campaignCount", "Số chiến dịch"}
    };

    private final WorkspaceRepository workspaceRepo;
    private final AppUserRepository userRepo;
    private final CampaignRepository campaignRepo;
    private final AuditLogRepository auditRepo;
    private final MessageSource messages;

    public record Summary(Metric activeWorkspaces, Metric runningCampaigns, Metric totalCampaigns, Metric totalUsers,
                          int periodDays) {
    }

    public record TopWorkspace(int rank, Long id, String code, String name, WorkspaceStatus status, long campaignCount) {
    }

    @Transactional(readOnly = true)
    public Summary summary(int periodDays) {
        int days = clamp(periodDays, MAX_DAYS);
        Instant t0 = Instant.now().minus(Duration.ofDays(days));
        long runningBefore = CampaignRunState.countRunningAt(
                campaignRepo.findRunStateCandidates(null, t0, CampaignRunState.MAY_HAVE_RUN), t0);
        return new Summary(
                Metric.compare(workspaceRepo.countByStatus(WorkspaceStatus.ACTIVE), activeWorkspacesAt(t0)),
                Metric.compare(campaignRepo.countByStatus(CampaignStatus.RUNNING), runningBefore),
                Metric.compare(campaignRepo.count(), campaignRepo.countByCreatedAtLessThanEqual(t0)),
                Metric.compare(userRepo.count(), userRepo.countByCreatedAtLessThanEqual(t0)),
                days);
    }

    /** Số workspace ở trạng thái ACTIVE tại {@code t0}, dựng từ nhật ký LOCK/UNLOCK thành công. */
    long activeWorkspacesAt(Instant t0) {
        List<Long> ids = workspaceRepo.findIdsCreatedUntil(t0);
        if (ids.isEmpty()) {
            return 0;
        }
        Map<String, String> latest = new HashMap<>();
        for (Object[] row : auditRepo.findEvents("WORKSPACE", LOCK_ACTIONS, AuditStatus.SUCCESS, t0)) {
            latest.putIfAbsent(String.valueOf(row[0]), String.valueOf(row[1]));     // truy vấn trả mới nhất trước
        }
        return ids.stream().filter(id -> !"LOCK".equals(latest.get(String.valueOf(id)))).count();
    }

    @Transactional(readOnly = true)
    public List<TopWorkspace> topWorkspaces(int limit) {
        List<Object[]> rows = campaignRepo.topWorkspacesByCampaigns(PageRequest.of(0, clamp(limit, MAX_LIMIT)));
        List<TopWorkspace> out = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            out.add(new TopWorkspace(out.size() + 1, ((Number) r[0]).longValue(), (String) r[1], (String) r[2],
                    (WorkspaceStatus) r[3], ((Number) r[4]).longValue()));
        }
        return out;
    }

    /** Excel (.xlsx) đúng danh sách {@link #topWorkspaces(int)}; không có dữ liệu ⇒ chỉ dòng tiêu đề (SRS 3.1.7 TH2). */
    @Transactional(readOnly = true)
    public byte[] exportTopWorkspaces(int limit) {
        List<TopWorkspace> rows = topWorkspaces(limit);
        Locale locale = LocaleContextHolder.getLocale();
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(messages.getMessage("dashboard.export.sheet", null, "Top workspace", locale));
            CellStyle style = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            style.setFont(font);
            style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Row header = sheet.createRow(0);
            for (int i = 0; i < TOP_HEADERS.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(messages.getMessage(TOP_HEADERS[i][0], null, TOP_HEADERS[i][1], locale));
                c.setCellStyle(style);
            }
            int r = 1;
            for (TopWorkspace w : rows) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(w.rank());
                row.createCell(1).setCellValue(w.code());
                row.createCell(2).setCellValue(w.name());
                row.createCell(3).setCellValue(w.status() == null ? "" : w.status().name());
                row.createCell(4).setCellValue(w.campaignCount());
            }
            for (int i = 0; i < TOP_HEADERS.length; i++) {
                sheet.setColumnWidth(i, (i == 2 ? 40 : 18) * 256);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UniCampaignException(ErrorCode.INTERNAL_ERROR, "Không xuất được file Excel: " + e.getMessage());
        }
    }

    private static int clamp(int v, int max) {
        return Math.max(1, Math.min(max, v));
    }
}
