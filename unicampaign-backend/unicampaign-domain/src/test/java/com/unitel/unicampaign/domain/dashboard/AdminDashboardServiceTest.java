package com.unitel.unicampaign.domain.dashboard;

import com.unitel.unicampaign.domain.audit.AuditLogRepository;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignRepository;
import com.unitel.unicampaign.domain.campaign.DashboardService.Metric;
import com.unitel.unicampaign.domain.dashboard.AdminDashboardService.Summary;
import com.unitel.unicampaign.domain.dashboard.AdminDashboardService.TopWorkspace;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceStatus;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.data.domain.Pageable;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** QA DEV-022 (+ DEV-016): Dashboard Super Admin — công thức growth, dựng trạng thái workspace, top workspace, Excel. */
@ExtendWith(MockitoExtension.class)
class AdminDashboardServiceTest {

    @Mock WorkspaceRepository workspaceRepo;
    @Mock AppUserRepository userRepo;
    @Mock CampaignRepository campaignRepo;
    @Mock AuditLogRepository auditRepo;

    AdminDashboardService service;

    @BeforeEach
    void setUp() {
        service = new AdminDashboardService(workspaceRepo, userRepo, campaignRepo, auditRepo, new StaticMessageSource());
    }

    @Test
    @DisplayName("growth = round((total − trước) × 100 / trước, 2): 64 → 71 ⇒ 10.94 (mẫu SRS 3.1.1); trước = 0 ⇒ null")
    void growthFormula() {
        assertThat(Metric.compare(71, 64)).isEqualTo(new Metric(71, 64L, 10.94));
        assertThat(Metric.compare(125, 84).growth()).isEqualTo(48.81);
        assertThat(Metric.compare(30, 40).growth()).isEqualTo(-25.0);
        assertThat(Metric.compare(5, 0)).isEqualTo(new Metric(5, 0L, null));
        assertThat(Metric.compare(0, 0).growth()).isNull();
    }

    @Test
    @DisplayName("Workspace ACTIVE tại T₀: sự kiện LOCK/UNLOCK SUCCESS mới nhất ≤ T₀ quyết định; không có sự kiện ⇒ ACTIVE")
    void workspaceStateFromLockEvents() {
        Instant t0 = Instant.parse("2026-11-20T00:00:00Z");
        when(workspaceRepo.findIdsCreatedUntil(t0)).thenReturn(List.of(1L, 2L, 3L, 4L));
        // mới nhất trước: ws 1 bị khoá (LOCK sau UNLOCK), ws 2 được mở lại (UNLOCK sau LOCK), ws 3 chỉ có LOCK
        when(auditRepo.findEvents(eq("WORKSPACE"), anyCollection(), eq(AuditStatus.SUCCESS), eq(t0))).thenReturn(List.of(
                new Object[]{"1", "LOCK"}, new Object[]{"2", "UNLOCK"}, new Object[]{"3", "LOCK"},
                new Object[]{"1", "UNLOCK"}, new Object[]{"2", "LOCK"}));

        assertThat(service.activeWorkspacesAt(t0)).isEqualTo(2);      // ws 2 + ws 4
    }

    @Test
    @DisplayName("Chưa có workspace nào tới T₀ ⇒ 0, không tra nhật ký")
    void noWorkspaceBeforeT0() {
        when(workspaceRepo.findIdsCreatedUntil(any())).thenReturn(List.of());
        assertThat(service.activeWorkspacesAt(Instant.now())).isZero();
    }

    @Test
    @DisplayName("summary: 4 chỉ số lấy đúng nguồn, periodDays kẹp 1–365, hệ thống mới (trước = 0) ⇒ growth null")
    void summary() {
        when(workspaceRepo.countByStatus(WorkspaceStatus.ACTIVE)).thenReturn(2L);
        when(workspaceRepo.findIdsCreatedUntil(any())).thenReturn(List.of());
        when(campaignRepo.countByStatus(CampaignStatus.RUNNING)).thenReturn(3L);
        when(campaignRepo.findRunStateCandidates(isNull(), any(), anyCollection())).thenReturn(List.of());
        when(campaignRepo.count()).thenReturn(20L);
        when(campaignRepo.countByCreatedAtLessThanEqual(any())).thenReturn(16L);
        when(userRepo.count()).thenReturn(27L);
        when(userRepo.countByCreatedAtLessThanEqual(any())).thenReturn(0L);

        Summary s = service.summary(9999);

        assertThat(s.periodDays()).isEqualTo(365);
        assertThat(s.activeWorkspaces()).isEqualTo(new Metric(2, 0L, null));
        assertThat(s.runningCampaigns()).isEqualTo(new Metric(3, 0L, null));
        assertThat(s.totalCampaigns()).isEqualTo(new Metric(20, 16L, 25.0));
        assertThat(s.totalUsers()).isEqualTo(new Metric(27, 0L, null));
        assertThat(service.summary(0).periodDays()).isEqualTo(1);
    }

    @Test
    @DisplayName("Top workspace: rank liên tục theo thứ tự truy vấn, limit kẹp 1–50; Excel cùng thứ tự và số dòng")
    void topAndExport() throws Exception {
        when(campaignRepo.topWorkspacesByCampaigns(any())).thenReturn(List.of(
                new Object[]{1L, "BSD", "Ban Số", WorkspaceStatus.ACTIVE, 12L},
                new Object[]{3L, "QA1", "QA", WorkspaceStatus.LOCKED, 5L}));

        List<TopWorkspace> top = service.topWorkspaces(500);

        assertThat(top).containsExactly(new TopWorkspace(1, 1L, "BSD", "Ban Số", WorkspaceStatus.ACTIVE, 12),
                new TopWorkspace(2, 3L, "QA1", "QA", WorkspaceStatus.LOCKED, 5));
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(campaignRepo).topWorkspacesByCampaigns(page.capture());
        assertThat(page.getValue().getPageSize()).isEqualTo(50);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.exportTopWorkspaces(10)))) {
            Sheet sh = wb.getSheetAt(0);
            assertThat(sh.getLastRowNum()).isEqualTo(2);
            assertThat(sh.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Hạng");
            assertThat(sh.getRow(1).getCell(1).getStringCellValue()).isEqualTo("BSD");
            assertThat(sh.getRow(2).getCell(0).getNumericCellValue()).isEqualTo(2);
            assertThat(sh.getRow(2).getCell(3).getStringCellValue()).isEqualTo("LOCKED");
            assertThat(sh.getRow(2).getCell(4).getNumericCellValue()).isEqualTo(5);
        }
    }

    @Test
    @DisplayName("Không workspace nào có chiến dịch ⇒ danh sách rỗng, Excel chỉ có dòng tiêu đề (SRS 3.1.6 TH2, 3.1.7 TH2)")
    void emptyTop() throws Exception {
        when(campaignRepo.topWorkspacesByCampaigns(any())).thenReturn(List.of());
        assertThat(service.topWorkspaces(10)).isEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.exportTopWorkspaces(10)))) {
            assertThat(wb.getSheetAt(0).getLastRowNum()).isZero();
            assertThat(wb.getSheetAt(0).getRow(0).getLastCellNum()).isEqualTo((short) 5);
        }
    }
}
