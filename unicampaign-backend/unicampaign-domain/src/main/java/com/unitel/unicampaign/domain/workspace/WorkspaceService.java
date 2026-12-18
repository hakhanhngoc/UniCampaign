package com.unitel.unicampaign.domain.workspace;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.permission.PermissionEvaluator;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Slf4j
public class WorkspaceService {

    private final WorkspaceRepository workspaceRepo;
    private final WorkspaceMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final PermissionEvaluator permissionEvaluator;

    /**
     * Workspace của tôi (chỉ workspace ACTIVE):
     * user thường = các membership ACTIVE; SUPER_ADMIN = mọi workspace ACTIVE (role null nếu không là thành viên).
     */
    @Transactional(readOnly = true)
    public List<MyWorkspaceView> myWorkspaces(AuthUser user) {
        Map<Long, MemberRole> roleByWs = new HashMap<>();
        for (WorkspaceMember m : memberRepo.findByUser_IdAndStatus(user.id(), MemberStatus.ACTIVE)) {
            roleByWs.put(m.getWorkspaceId(), m.getRole());
        }
        List<Workspace> candidates = user.isSuperAdmin()
                ? workspaceRepo.findByStatusOrderByNameAsc(WorkspaceStatus.ACTIVE)
                : workspaceRepo.findAllById(roleByWs.keySet()).stream()
                        .filter(w -> w.getStatus() == WorkspaceStatus.ACTIVE)
                        .sorted(Comparator.comparing(Workspace::getName, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        List<MyWorkspaceView> out = new ArrayList<>(candidates.size());
        for (Workspace w : candidates) {
            MemberRole role = roleByWs.get(w.getId());
            out.add(new MyWorkspaceView(w, role, permissionEvaluator.effectivePermissions(user, role)));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Workspace get(long id) {
        return workspaceRepo.findById(id).orElseThrow(() -> notFound(id));
    }

    @Transactional(readOnly = true)
    public long memberCount(long workspaceId) {
        return memberRepo.countByWorkspaceIdAndStatus(workspaceId, MemberStatus.ACTIVE);
    }

    /** Số thành viên ACTIVE cho nhiều workspace (1 query GROUP BY). */
    @Transactional(readOnly = true)
    public Map<Long, Long> memberCounts(Collection<Long> workspaceIds) {
        Map<Long, Long> out = new HashMap<>();
        if (workspaceIds == null || workspaceIds.isEmpty()) {
            return out;
        }
        for (Object[] row : memberRepo.countByWorkspaceIds(workspaceIds, MemberStatus.ACTIVE)) {
            out.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return out;
    }

    @Transactional
    public Workspace update(long id, String name, String description, String contactName,
                            String contactEmail, String contactPhone, AuthUser actor) {
        Workspace w = get(id);
        // Chỉ kiểm khi tên thực sự đổi: workspace cũ đang trùng tên vẫn sửa được mô tả / liên hệ.
        if (!Objects.equals(Texts.nameKey(name), Texts.nameKey(w.getName()))) {
            requireUniqueName(name, id);
        }
        w.setName(name.trim());
        w.setDescription(Texts.trimToNull(description));
        w.setContactName(Texts.trimToNull(contactName));
        w.setContactEmail(Texts.trimToNull(contactEmail));
        w.setContactPhone(Texts.trimToNull(contactPhone));
        w.setUpdatedAt(Instant.now());
        w.setUpdatedBy(actor.username());
        return w;
    }

    @Transactional(readOnly = true)
    public Page<Workspace> adminSearch(String query, WorkspaceStatus status, Pageable pageable) {
        return workspaceRepo.search(Texts.likePattern(query), status, pageable);
    }

    /**
     * SUPER_ADMIN tạo workspace + gán OWNER. Trùng code → 409 WORKSPACE_CODE_DUPLICATE,
     * trùng tên → 409 WORKSPACE_NAME_DUPLICATE (SRS BR-18.2).
     */
    @Transactional
    public Workspace create(String code, String name, String description, String ownerUsername, AuthUser actor) {
        String normalizedCode = Texts.normalizeCode(code);
        if (workspaceRepo.existsByCode(normalizedCode)) {
            throw new UniCampaignException(ErrorCode.WORKSPACE_CODE_DUPLICATE,
                    "Mã workspace " + normalizedCode + " đã tồn tại", normalizedCode);
        }
        requireUniqueName(name, null);
        AppUser owner = userRepo.findByUsername(Texts.normalizeUsername(ownerUsername))
                .orElseThrow(() -> new UniCampaignException(ErrorCode.USER_NOT_FOUND,
                        "Không tìm thấy người dùng: " + ownerUsername, ownerUsername));
        MemberService.requireNotLocked(owner);
        Instant now = Instant.now();
        Workspace w = new Workspace();
        w.setCode(normalizedCode);
        w.setName(name.trim());
        w.setDescription(Texts.trimToNull(description));
        w.setStatus(WorkspaceStatus.ACTIVE);
        w.setCreatedAt(now);
        w.setCreatedBy(actor.username());
        Workspace saved = workspaceRepo.save(w);

        WorkspaceMember m = new WorkspaceMember();
        m.setWorkspaceId(saved.getId());
        m.setUser(owner);
        m.setRole(MemberRole.OWNER);
        m.setStatus(MemberStatus.ACTIVE);
        m.setJoinedAt(now);
        m.setAddedBy(actor.username());
        memberRepo.save(m);
        log.info("[WORKSPACE] {} tạo workspace {} (OWNER={})", actor.username(), normalizedCode, owner.getUsername());
        return saved;
    }

    @Transactional
    public Workspace changeStatus(long id, WorkspaceStatus status, AuthUser actor) {
        Workspace w = get(id);
        w.setStatus(status);
        w.setUpdatedAt(Instant.now());
        w.setUpdatedBy(actor.username());
        log.info("[WORKSPACE] {} đổi trạng thái workspace {} → {}", actor.username(), w.getCode(), status);
        return w;
    }

    /**
     * SRS BR-13.2 / BR-18.2: tên duy nhất toàn hệ thống, không phân biệt hoa thường, sau khi chuẩn hoá
     * khoảng trắng ({@link Texts#nameKey}). Mỗi phòng ban một workspace nên bảng nhỏ — so trong Java
     * thay vì một hàm SQL riêng cho PostgreSQL. Chưa có unique index: dữ liệu ở các môi trường có thể
     * đã trùng tên từ trước.
     */
    void requireUniqueName(String name, Long excludeId) {
        String key = Texts.nameKey(name);
        for (Workspace other : workspaceRepo.findAll()) {
            if (!other.getId().equals(excludeId) && key != null && key.equals(Texts.nameKey(other.getName()))) {
                throw new UniCampaignException(ErrorCode.WORKSPACE_NAME_DUPLICATE,
                        "Tên workspace " + name.trim() + " đã tồn tại", name.trim());
            }
        }
    }

    private static UniCampaignException notFound(long id) {
        return UniCampaignException.notFound("error.notFound.workspace", "Không tìm thấy workspace id=" + id, id);
    }
}
