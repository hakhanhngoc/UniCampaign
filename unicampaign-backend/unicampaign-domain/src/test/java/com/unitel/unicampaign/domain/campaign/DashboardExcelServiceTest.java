package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.DashboardService.ChannelStat;
import com.unitel.unicampaign.domain.campaign.DashboardService.Metric;
import com.unitel.unicampaign.domain.campaign.DashboardService.Range;
import com.unitel.unicampaign.domain.campaign.DashboardService.Summary;
import com.unitel.unicampaign.domain.campaign.DashboardService.TrendPoint;
import com.unitel.unicampaign.domain.settings.GoalCategory;
import com.unitel.unicampaign.domain.settings.GoalCategoryRepository;
import com.unitel.unicampaign.domain.workspace.Workspace;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.StaticMessageSource;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** SRS BR-04.6: xuất Excel dashboard workspace (mock, không DB). */
@ExtendWith(MockitoExtension.class)
class DashboardExcelServiceTest {

    @Mock DashboardService dashboard;
    @Mock CampaignRepository campaigns;
    @Mock GoalCategoryRepository goalCategories;
    @Mock WorkspaceRepository workspaces;

    DashboardExcelService service;
    final Range range = new Range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));

    @BeforeEach
    void setUp() {
        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("dashboard.xlsx.sheet.kpi", Locale.ENGLISH, "KPI overview");
        messages.addMessage("dashboard.xlsx.kpi.runningCampaigns", Locale.ENGLISH, "Running campaigns");
        messages.addMessage("dashboard.xlsx.noGroup", Locale.ENGLISH, "(No group)");
        service = new DashboardExcelService(dashboard, campaigns, goalCategories, workspaces, messages);
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
    }

    static Campaign campaign(long id, CampaignGroup group, Long categoryId, long target, String... history) {
        Campaign c = new Campaign();
        c.setId(id);
        c.setStatus(CampaignStatus.RUNNING);
        c.setGroup(group);
        c.setTargetCount(target);
        c.setGoal(new CampaignGoal(GoalMode.NONE, null, 7, false, null, List.of(), categoryId));
        List<HistoryEntry> h = new ArrayList<>();
        for (String e : history) {
            String[] p = e.split(" ");
            h.add(new HistoryEntry(p[1], "a", p[0], null));
        }
        c.setHistory(h);
        return c;
    }

    static CampaignGroup group(String name) {
        CampaignGroup g = new CampaignGroup();
        g.setName(name);
        return g;
    }

    static GoalCategory category(long id, String name) {
        GoalCategory g = new GoalCategory();
        g.setId(id);
        g.setName(name);
        return g;
    }

    @Test
    @DisplayName("5 sheet theo thứ tự, tiêu đề theo ngôn ngữ (thiếu bản dịch → tiếng Việt); KPI kỳ này / kỳ so sánh / % thay đổi")
    void sheetsAndKpi() throws Exception {
        Workspace ws = new Workspace();
        ws.setCode("BSD");
        ws.setName("Ban số");
        when(workspaces.findById(1L)).thenReturn(Optional.of(ws));
        when(dashboard.summary(1L, range)).thenReturn(new Summary(Metric.compare(3, 2), Metric.compare(1, 0),
                Metric.compare(10, 8), Metric.compare(0, 0), 7, "2026-12-01", "2026-12-07"));
        when(dashboard.trend(1L, range)).thenReturn(List.of(new TrendPoint("2026-12-01", 0, 0, 0, 0)));
        when(dashboard.channels(1L, range)).thenReturn(Arrays.stream(Channel.values())
                .map(ch -> new ChannelStat(ch, 0, 0, 0, 0, 0, 0)).toList());
        when(campaigns.findRunStateCandidates(eq(1L), any(), any())).thenReturn(List.of());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.export(1L, range)))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(5);
            assertThat(wb.getSheetName(0)).isEqualTo("KPI overview");
            assertThat(wb.getSheetName(1)).isEqualTo("Xu hướng theo ngày");
            assertThat(wb.getSheetName(4)).isEqualTo("Hiệu quả theo Nhóm & Mục tiêu");

            Sheet kpi = wb.getSheetAt(0);
            assertThat(kpi.getRow(0).getCell(1).getStringCellValue()).isEqualTo("BSD — Ban số");
            assertThat(kpi.getRow(1).getCell(1).getStringCellValue()).startsWith("2026-12-01 → 2026-12-07");
            assertThat(kpi.getRow(2).getCell(1).getStringCellValue()).isEqualTo("2026-11-24 → 2026-11-30");
            Row running = kpi.getRow(7);
            assertThat(running.getCell(0).getStringCellValue()).isEqualTo("Running campaigns");
            assertThat(running.getCell(1).getNumericCellValue()).isEqualTo(3);
            assertThat(running.getCell(2).getNumericCellValue()).isEqualTo(2);
            assertThat(running.getCell(3).getNumericCellValue()).isEqualTo(50.0);
            assertThat(kpi.getRow(8).getCell(3)).as("kỳ trước = 0 ⇒ không có % thay đổi").isNull();

            assertThat(wb.getSheetAt(1).getLastRowNum()).isEqualTo(1);
            assertThat(wb.getSheetAt(2).getLastRowNum()).isEqualTo(Channel.values().length);
            Sheet top = wb.getSheetAt(3);
            assertThat(top.getLastRowNum()).as("chưa có chi phí ⇒ chỉ tiêu đề hai bảng").isEqualTo(4);
        }
    }

    @Test
    @DisplayName("Nhóm & Mục tiêu: chỉ chiến dịch có lúc Đang chạy trong kỳ; gom theo nhóm / mục tiêu chuẩn (kể cả mục đã tắt), "
            + "đếm chiến dịch và KH mục tiêu")
    void breakdown() throws Exception {
        CampaignGroup holiday = group("Mùa lễ");
        Campaign startedInside = campaign(1, holiday, 1L, 100, "START 2026-12-03T03:00:00Z");
        Campaign resumedInside = campaign(2, null, null, 50,
                "START 2026-11-20T03:00:00Z", "PAUSE 2026-11-25T03:00:00Z", "RESUME 2026-12-05T03:00:00Z");
        Campaign endedBefore = campaign(3, holiday, 1L, 999,
                "START 2026-11-01T03:00:00Z", "COMPLETE 2026-11-29T03:00:00Z");
        Campaign runningAtStart = campaign(4, holiday, 2L, 30, "START 2026-11-28T03:00:00Z");
        Campaign startedAfter = campaign(5, holiday, 1L, 7, "START 2026-12-08T03:00:00Z");
        when(dashboard.summary(any(Long.class), any())).thenReturn(new Summary(Metric.compare(0, 0), Metric.compare(0, 0),
                Metric.compare(0, 0), Metric.compare(0, 0), 7, "2026-12-01", "2026-12-07"));
        when(campaigns.findRunStateCandidates(eq(1L), any(Instant.class), any()))
                .thenReturn(List.of(startedInside, resumedInside, endedBefore, runningAtStart, startedAfter));
        when(goalCategories.findAll()).thenReturn(List.of(category(1, "Kích hoạt lại"), category(2, "Nâng cấp gói")));

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.export(1L, range)))) {
            Sheet sh = wb.getSheetAt(4);
            // 0 tiêu đề "Theo nhóm", 1 header, 2.. dòng
            assertThat(row(sh, 2)).containsExactly("Mùa lễ", "2", "130");
            assertThat(row(sh, 3)).containsExactly("(No group)", "1", "50");
            // 4 trống, 5 tiêu đề "Theo mục tiêu", 6 header
            assertThat(row(sh, 7)).containsExactly("(Chưa chọn mục tiêu)", "1", "50");
            assertThat(row(sh, 8)).containsExactly("Kích hoạt lại", "1", "100");
            assertThat(row(sh, 9)).containsExactly("Nâng cấp gói", "1", "30");
            assertThat(sh.getLastRowNum()).isEqualTo(9);
        }
    }

    private static List<String> row(Sheet sh, int r) {
        Row row = sh.getRow(r);
        return List.of(row.getCell(0).getStringCellValue(),
                String.valueOf((long) row.getCell(1).getNumericCellValue()),
                String.valueOf((long) row.getCell(2).getNumericCellValue()));
    }
}
