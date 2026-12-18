package com.unitel.unicampaign.domain.notification;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.permission.RolePermissionService;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.user.UserStatus;
import com.unitel.unicampaign.domain.workspace.MemberRole;
import com.unitel.unicampaign.domain.workspace.MemberStatus;
import com.unitel.unicampaign.domain.workspace.WorkspaceMember;
import com.unitel.unicampaign.domain.workspace.WorkspaceMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock NotificationRepository repo;
    @Mock WorkspaceMemberRepository memberRepo;
    @Mock AppUserRepository userRepo;
    @Mock RolePermissionService rolePermissions;
    @Mock NotificationPush push;
    @Mock PlatformTransactionManager txManager;

    NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(repo, memberRepo, userRepo, rolePermissions, push, txManager);
        // Ma trận mặc định: OWNER, ADMIN có quyền duyệt; MEMBER không
        lenient().when(rolePermissions.permissionsOf(MemberRole.OWNER)).thenReturn(List.of("CAMPAIGN_VIEW", "CAMPAIGN_APPROVE"));
        lenient().when(rolePermissions.permissionsOf(MemberRole.ADMIN)).thenReturn(List.of("CAMPAIGN_APPROVE"));
        lenient().when(rolePermissions.permissionsOf(MemberRole.MEMBER)).thenReturn(List.of("CAMPAIGN_VIEW", "CAMPAIGN_CREATE"));
        lenient().when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private static AppUser user(long id, String username, SystemRole role, UserStatus status) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setUsername(username);
        u.setSystemRole(role);
        u.setStatus(status);
        return u;
    }

    private static WorkspaceMember member(AppUser u, MemberRole role) {
        WorkspaceMember m = new WorkspaceMember();
        m.setWorkspaceId(5L);
        m.setUser(u);
        m.setRole(role);
        m.setStatus(MemberStatus.ACTIVE);
        return m;
    }

    private static Campaign campaign(CampaignStatus status) {
        Campaign c = new Campaign();
        c.setId(77L);
        c.setWorkspaceId(5L);
        c.setCode("CP00077");
        c.setName("Ưu đãi Tết");
        c.setStatus(status);
        c.setCreatedBy("member_bsd");
        return c;
    }

    private List<Notification> saved(int times) {
        ArgumentCaptor<Notification> cap = ArgumentCaptor.forClass(Notification.class);
        verify(repo, times(times)).save(cap.capture());
        return cap.getAllValues();
    }

    @Test
    @DisplayName("Chờ duyệt → thành viên ACTIVE có quyền duyệt theo ma trận + SUPER_ADMIN là thành viên; bỏ MEMBER, tài khoản khoá")
    void pendingGoesToApprovers() {
        AppUser owner = user(1, "owner_bsd", SystemRole.USER, UserStatus.ACTIVE);
        AppUser admin = user(2, "admin_bsd", SystemRole.USER, UserStatus.ACTIVE);
        AppUser member = user(3, "member_bsd", SystemRole.USER, UserStatus.ACTIVE);
        AppUser lockedAdmin = user(4, "admin_old", SystemRole.USER, UserStatus.LOCKED);
        AppUser sa = user(5, "superadmin", SystemRole.SUPER_ADMIN, UserStatus.ACTIVE);
        when(memberRepo.findByWorkspaceIdAndStatusOrderByIdAsc(5L, MemberStatus.ACTIVE)).thenReturn(List.of(
                member(owner, MemberRole.OWNER), member(admin, MemberRole.ADMIN), member(member, MemberRole.MEMBER),
                member(lockedAdmin, MemberRole.ADMIN), member(sa, MemberRole.MEMBER)));

        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.PENDING_APPROVAL),
                NotificationType.CAMPAIGN_PENDING_APPROVAL, "member_bsd", null));

        List<Notification> rows = saved(3);
        assertThat(rows).extracting(Notification::getUserId).containsExactly(1L, 2L, 5L);
        Notification n = rows.get(0);
        assertThat(n.getWorkspaceId()).isEqualTo(5L);
        assertThat(n.getCampaignId()).isEqualTo(77L);
        assertThat(n.getType()).isEqualTo(NotificationType.CAMPAIGN_PENDING_APPROVAL);
        assertThat(n.getParams()).containsEntry("code", "CP00077").containsEntry("name", "Ưu đãi Tết")
                .containsEntry("actor", "member_bsd").doesNotContainKey("reason").doesNotContainKey("status");
        assertThat(n.getReadAt()).isNull();
        verify(push).changed(1L, 5L, NotificationService.KIND_NEW);
        verify(push).changed(2L, 5L, NotificationService.KIND_NEW);
        verify(push).changed(5L, 5L, NotificationService.KIND_NEW);
        verify(push, never()).changed(eq(3L), anyLong(), anyString());
    }

    @Test
    @DisplayName("Ma trận đổi: MEMBER được cấp quyền duyệt thì cũng nhận; người tạo kiêm người duyệt nhận đúng một thông báo")
    void pendingFollowsMatrixAndDedupes() {
        when(rolePermissions.permissionsOf(MemberRole.MEMBER)).thenReturn(List.of("CAMPAIGN_APPROVE"));
        AppUser member = user(3, "member_bsd", SystemRole.USER, UserStatus.ACTIVE);
        when(memberRepo.findByWorkspaceIdAndStatusOrderByIdAsc(5L, MemberStatus.ACTIVE)).thenReturn(List.of(member(member, MemberRole.MEMBER)));

        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.PENDING_APPROVAL),
                NotificationType.CAMPAIGN_PENDING_APPROVAL, "member_bsd", null));

        assertThat(saved(1)).extracting(Notification::getUserId).containsExactly(3L);
    }

    @Test
    @DisplayName("Duyệt / từ chối / chạy / hoàn thành → chỉ người tạo; duyệt kèm trạng thái mới, từ chối kèm lý do")
    void resultGoesToCreator() {
        AppUser creator = user(3, "member_bsd", SystemRole.USER, UserStatus.ACTIVE);
        when(userRepo.findByUsername("member_bsd")).thenReturn(Optional.of(creator));

        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.SCHEDULED), NotificationType.CAMPAIGN_APPROVED, "owner_bsd", null));
        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.REJECTED), NotificationType.CAMPAIGN_REJECTED, "owner_bsd", "Sai giá"));
        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.RUNNING), NotificationType.CAMPAIGN_STARTED, "system", null));

        List<Notification> rows = saved(3);
        assertThat(rows).extracting(Notification::getUserId).containsOnly(3L);
        assertThat(rows.get(0).getParams()).containsEntry("status", "SCHEDULED").containsEntry("actor", "owner_bsd");
        assertThat(rows.get(1).getParams()).containsEntry("reason", "Sai giá").doesNotContainKey("status");
        assertThat(rows.get(2).getParams()).containsEntry("actor", "system");
        verify(memberRepo, never()).findByWorkspaceIdAndStatusOrderByIdAsc(anyLong(), any());
        verify(push, times(3)).changed(3L, 5L, NotificationService.KIND_NEW);
    }

    @Test
    @DisplayName("Người tạo đã bị khoá / không còn tài khoản → không tạo thông báo, không đẩy")
    void lockedOrMissingCreator() {
        when(userRepo.findByUsername("member_bsd")).thenReturn(Optional.of(user(3, "member_bsd", SystemRole.USER, UserStatus.LOCKED)));
        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.COMPLETED), NotificationType.CAMPAIGN_COMPLETED, "system", null));
        when(userRepo.findByUsername("member_bsd")).thenReturn(Optional.empty());
        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.COMPLETED), NotificationType.CAMPAIGN_COMPLETED, "system", null));
        verify(repo, never()).save(any());
        verify(push, never()).changed(anyLong(), anyLong(), anyString());
    }

    @Test
    @DisplayName("Lỗi khi ghi thông báo chỉ ghi log, không ném ra (thao tác chiến dịch đã commit)")
    void failureIsSwallowed() {
        when(userRepo.findByUsername("member_bsd")).thenThrow(new IllegalStateException("DB down"));
        service.onCampaignNotice(new CampaignNotice(campaign(CampaignStatus.REJECTED), NotificationType.CAMPAIGN_REJECTED, "owner_bsd", "x"));
        verify(push, never()).changed(anyLong(), anyLong(), anyString());
    }

    @Test
    @DisplayName("Đánh dấu đã đọc: chỉ thông báo của mình trong workspace đang mở (khác → 404); đọc lại giữ thời điểm cũ")
    void markRead() {
        Notification n = new Notification();
        n.setId(9L);
        when(repo.findByIdAndUserIdAndWorkspaceId(9L, 3L, 5L)).thenReturn(Optional.of(n));
        Notification r = service.markRead(9L, 3L, 5L);
        assertThat(r.getReadAt()).isNotNull();
        Instant first = r.getReadAt();
        verify(push).changed(3L, 5L, NotificationService.KIND_READ);

        service.markRead(9L, 3L, 5L);
        assertThat(n.getReadAt()).isEqualTo(first);
        verify(push, times(1)).changed(3L, 5L, NotificationService.KIND_READ);

        when(repo.findByIdAndUserIdAndWorkspaceId(9L, 4L, 5L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.markRead(9L, 4L, 5L)).isInstanceOfSatisfying(UniCampaignException.class, e -> {
            assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND);
            assertThat(e.getMessageKey()).isEqualTo("error.notFound.notification");
        });
    }

    @Test
    @DisplayName("Đánh dấu tất cả đã đọc: chỉ đẩy khi có thông báo đổi trạng thái")
    void markAllRead() {
        when(repo.markAllRead(eq(3L), eq(5L), any())).thenReturn(4, 0);
        assertThat(service.markAllRead(3L, 5L)).isEqualTo(4);
        assertThat(service.markAllRead(3L, 5L)).isZero();
        verify(push, times(1)).changed(3L, 5L, NotificationService.KIND_READ);
    }
}
