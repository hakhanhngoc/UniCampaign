package com.unitel.unicampaign.domain.notification;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.permission.Permission;
import com.unitel.unicampaign.domain.permission.RolePermissionService;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.user.UserStatus;
import com.unitel.unicampaign.domain.workspace.MemberRole;
import com.unitel.unicampaign.domain.workspace.MemberStatus;
import com.unitel.unicampaign.domain.workspace.WorkspaceMember;
import com.unitel.unicampaign.domain.workspace.WorkspaceMemberRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Thông báo trên chuông (SRS UC-23, BR-23.1–23.4): ghi lịch sử theo (workspace, người nhận) rồi đẩy tức thời qua
 * {@link NotificationPush}. Không gửi email. Không tự xoá.
 * <p>
 * Người nhận (BR-23.2): Chờ duyệt → mọi thành viên ACTIVE có quyền CAMPAIGN_APPROVE theo ma trận hiện tại, cùng
 * SUPER_ADMIN là thành viên workspace; các sự kiện khác → người tạo. Tài khoản bị khoá không nhận. Mỗi người tối đa
 * một thông báo cho một sự kiện. Người tạo đồng thời là người duyệt vẫn nhận thông báo Chờ duyệt (đọc đúng SRS).
 */
@Service
@Slf4j
public class NotificationService {

    public static final String KIND_NEW = "NEW";
    public static final String KIND_READ = "READ";
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    public enum ReadFilter { ALL, UNREAD, READ }

    private final NotificationRepository repo;
    private final WorkspaceMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final RolePermissionService rolePermissions;
    private final NotificationPush push;
    private final TransactionTemplate requiresNew;

    public NotificationService(NotificationRepository repo, WorkspaceMemberRepository memberRepo, AppUserRepository userRepo,
                               RolePermissionService rolePermissions, NotificationPush push, PlatformTransactionManager txManager) {
        this.repo = repo;
        this.memberRepo = memberRepo;
        this.userRepo = userRepo;
        this.rolePermissions = rolePermissions;
        this.push = push;
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Chạy sau khi giao dịch đổi trạng thái chiến dịch đã commit, trong giao dịch riêng. Lỗi ở đây chỉ ghi log: không
     * được làm hỏng thao tác chiến dịch (đã commit) hay vòng job.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCampaignNotice(CampaignNotice e) {
        Campaign c = e.campaign();
        try {
            List<Long> users = requiresNew.execute(s -> record(e));
            for (Long userId : users == null ? List.<Long>of() : users) {
                push.changed(userId, c.getWorkspaceId(), KIND_NEW);
            }
        } catch (RuntimeException ex) {
            log.warn("[NOTIFY] không tạo được thông báo {} cho {}: {}", e.type(), c.getCode(), ex.toString());
        }
    }

    List<Long> record(CampaignNotice e) {
        Campaign c = e.campaign();
        Set<Long> recipients = e.type().toApprovers() ? approvers(c.getWorkspaceId()) : creator(c);
        if (recipients.isEmpty()) {
            return List.of();
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("code", c.getCode());
        params.put("name", c.getName());
        if (e.actor() != null) {
            params.put("actor", e.actor());
        }
        if (e.reason() != null) {
            params.put("reason", e.reason());
        }
        if (e.type() == NotificationType.CAMPAIGN_APPROVED) {
            params.put("status", c.getStatus().name());
        }
        Instant now = Instant.now();
        List<Long> out = new ArrayList<>();
        for (Long userId : recipients) {
            Notification n = new Notification();
            n.setWorkspaceId(c.getWorkspaceId());
            n.setUserId(userId);
            n.setType(e.type());
            n.setCampaignId(c.getId());
            n.setParams(new LinkedHashMap<>(params));
            n.setCreatedAt(now);
            repo.save(n);
            out.add(userId);
        }
        log.info("[NOTIFY] {} {} → {} người nhận", e.type(), c.getCode(), out.size());
        return out;
    }

    private Set<Long> approvers(long workspaceId) {
        Set<MemberRole> roles = EnumSet.noneOf(MemberRole.class);
        for (MemberRole r : MemberRole.values()) {
            if (rolePermissions.permissionsOf(r).contains(Permission.CAMPAIGN_APPROVE.name())) {
                roles.add(r);
            }
        }
        Set<Long> out = new LinkedHashSet<>();
        for (WorkspaceMember m : memberRepo.findByWorkspaceIdAndStatusOrderByIdAsc(workspaceId, MemberStatus.ACTIVE)) {
            AppUser u = m.getUser();
            if (u.getStatus() == UserStatus.ACTIVE && (u.getSystemRole() == SystemRole.SUPER_ADMIN || roles.contains(m.getRole()))) {
                out.add(u.getId());
            }
        }
        return out;
    }

    private Set<Long> creator(Campaign c) {
        Set<Long> out = new LinkedHashSet<>();
        if (c.getCreatedBy() != null) {
            userRepo.findByUsername(c.getCreatedBy()).filter(u -> u.getStatus() == UserStatus.ACTIVE)
                    .ifPresent(u -> out.add(u.getId()));
        }
        return out;
    }

    // ───────────── đọc / đánh dấu ─────────────

    @Transactional(readOnly = true)
    public Page<Notification> list(long userId, long workspaceId, ReadFilter filter, int page, int size) {
        PageRequest p = PageRequest.of(page, size, NEWEST_FIRST);
        return switch (filter == null ? ReadFilter.ALL : filter) {
            case UNREAD -> repo.findByUserIdAndWorkspaceIdAndReadAtIsNull(userId, workspaceId, p);
            case READ -> repo.findByUserIdAndWorkspaceIdAndReadAtIsNotNull(userId, workspaceId, p);
            case ALL -> repo.findByUserIdAndWorkspaceId(userId, workspaceId, p);
        };
    }

    @Transactional(readOnly = true)
    public long unreadCount(long userId, long workspaceId) {
        return repo.countByUserIdAndWorkspaceIdAndReadAtIsNull(userId, workspaceId);
    }

    /** Chỉ thông báo của chính mình trong workspace đang mở; khác → 404. Đã đọc rồi thì giữ thời điểm đọc cũ. */
    @Transactional
    public Notification markRead(long id, long userId, long workspaceId) {
        Notification n = repo.findByIdAndUserIdAndWorkspaceId(id, userId, workspaceId)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.notification",
                        "Không tìm thấy thông báo id=" + id, id));
        if (n.getReadAt() == null) {
            n.setReadAt(Instant.now());
            afterCommit(() -> push.changed(userId, workspaceId, KIND_READ));
        }
        return n;
    }

    @Transactional
    public int markAllRead(long userId, long workspaceId) {
        int n = repo.markAllRead(userId, workspaceId, Instant.now());
        if (n > 0) {
            afterCommit(() -> push.changed(userId, workspaceId, KIND_READ));
        }
        return n;
    }

    /** Đẩy sau khi commit để tab khác tải lại thấy đúng dữ liệu mới; ngoài giao dịch (test) thì đẩy ngay. */
    private static void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    r.run();
                }
            });
        } else {
            r.run();
        }
    }
}
