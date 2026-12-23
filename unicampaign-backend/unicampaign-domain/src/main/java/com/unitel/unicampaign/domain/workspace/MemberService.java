package com.unitel.unicampaign.domain.workspace;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Quản lý thành viên workspace. Quyền WORKSPACE_VIEW (xem) / MEMBER_ADD (thêm) / MEMBER_MANAGE (đổi vai trò, gỡ)
 * đã được {@code @perm} kiểm ở controller;
 * service áp các quy tắc nghiệp vụ trong {@link MemberRules}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MemberService {

    private final WorkspaceRepository workspaceRepo;
    private final WorkspaceMemberRepository memberRepo;
    private final AppUserRepository userRepo;

    @Transactional(readOnly = true)
    public Page<WorkspaceMember> list(long workspaceId, String query, MemberRole role, MemberStatus status,
                                      Pageable pageable) {
        requireWorkspace(workspaceId);
        return memberRepo.search(workspaceId, Texts.likePattern(query), role, status, pageable);
    }

    /**
     * Thêm thành viên theo username / email / SĐT. User đã ACTIVE → 409 MEMBER_DUPLICATE;
     * user từng bị gỡ (REVOKED) → kích hoạt lại với vai trò mới. Tài khoản đang bị khoá → 409 MEMBER_USER_LOCKED;
     * email / SĐT khớp nhiều tài khoản → 409 MEMBER_IDENTIFIER_AMBIGUOUS (yêu cầu bổ sung 18/12/2026, mục 18).
     */
    @Transactional
    public WorkspaceMember add(AuthUser actor, long workspaceId, String identifier, MemberRole role) {
        requireWorkspace(workspaceId);
        MemberRules.checkAssign(actorRole(actor, workspaceId), role);

        AppUser user = findUserByIdentifier(identifier).orElseThrow(() -> new UniCampaignException(
                ErrorCode.USER_NOT_FOUND, "Không tìm thấy người dùng: " + identifier, identifier));
        requireNotLocked(user);

        Instant now = Instant.now();
        Optional<WorkspaceMember> existing = memberRepo.findByWorkspaceIdAndUser_Id(workspaceId, user.getId());
        WorkspaceMember m;
        if (existing.isPresent()) {
            m = existing.get();
            if (m.isActive()) {
                throw new UniCampaignException(ErrorCode.MEMBER_DUPLICATE,
                        "Người dùng " + user.getUsername() + " đã là thành viên của workspace", user.getUsername());
            }
            m.setRevokedAt(null);
            m.setRevokedBy(null);
            m.setUpdatedAt(now);
            m.setUpdatedBy(actor.username());
        } else {
            m = new WorkspaceMember();
            m.setWorkspaceId(workspaceId);
            m.setUser(user);
        }
        m.setRole(role);
        m.setStatus(MemberStatus.ACTIVE);
        m.setJoinedAt(now);
        m.setAddedBy(actor.username());
        WorkspaceMember saved = memberRepo.save(m);
        log.info("[MEMBER] {} thêm {} vào workspace {} với vai trò {}", actor.username(), user.getUsername(),
                workspaceId, role);
        return saved;
    }

    @Transactional
    public WorkspaceMember changeRole(AuthUser actor, long workspaceId, long memberId, MemberRole newRole) {
        WorkspaceMember m = requireActiveMember(workspaceId, memberId);
        MemberRules.checkChangeRole(actor.id(), actorRole(actor, workspaceId),
                m.getUser().getId(), m.getRole(), newRole);
        if (m.getRole() == MemberRole.OWNER && newRole != MemberRole.OWNER
                && memberRepo.countByWorkspaceIdAndRoleAndStatus(workspaceId, MemberRole.OWNER, MemberStatus.ACTIVE) <= 1) {
            throw new UniCampaignException(ErrorCode.LAST_OWNER,
                    "Không thể hạ vai trò của chủ sở hữu (OWNER) cuối cùng của workspace");
        }
        if (m.getRole() != newRole) {
            log.info("[MEMBER] {} đổi vai trò {} trong workspace {}: {} → {}", actor.username(),
                    m.getUser().getUsername(), workspaceId, m.getRole(), newRole);
            m.setRole(newRole);
            m.setUpdatedAt(Instant.now());
            m.setUpdatedBy(actor.username());
        }
        return m;
    }

    @Transactional
    public WorkspaceMember remove(AuthUser actor, long workspaceId, long memberId) {
        WorkspaceMember m = requireActiveMember(workspaceId, memberId);
        MemberRules.checkRemove(actor.id(), m.getUser().getId(), m.getRole());
        Instant now = Instant.now();
        m.setStatus(MemberStatus.REVOKED);
        m.setRevokedAt(now);
        m.setRevokedBy(actor.username());
        m.setUpdatedAt(now);
        m.setUpdatedBy(actor.username());
        log.info("[MEMBER] {} gỡ {} khỏi workspace {}", actor.username(), m.getUser().getUsername(), workspaceId);
        return m;
    }

    /** Vai trò hiệu lực của người thao tác: SUPER_ADMIN = OWNER (qua mọi kiểm tra quyền). */
    MemberRole actorRole(AuthUser actor, long workspaceId) {
        if (actor.isSuperAdmin()) {
            return MemberRole.OWNER;
        }
        return memberRepo.findByWorkspaceIdAndUser_Id(workspaceId, actor.id())
                .filter(WorkspaceMember::isActive)
                .map(WorkspaceMember::getRole)
                .orElse(null);
    }

    /** Tài khoản đang bị khoá thì không thêm vào workspace / không gán làm OWNER → 409 MEMBER_USER_LOCKED. */
    static void requireNotLocked(AppUser user) {
        if (!user.isActive()) {
            throw new UniCampaignException(ErrorCode.MEMBER_USER_LOCKED,
                    "Tài khoản " + user.getUsername() + " đang bị khoá, không thể thêm vào workspace", user.getUsername());
        }
    }

    /**
     * identifier = username, hoặc email (không phân biệt hoa thường), hoặc SĐT — theo thứ tự đó. Email / SĐT không
     * unique: khớp nhiều tài khoản thì không tự chọn mà báo 409 MEMBER_IDENTIFIER_AMBIGUOUS để người dùng nhập username.
     */
    Optional<AppUser> findUserByIdentifier(String identifier) {
        List<AppUser> matches = matchUsers(identifier);
        return matches.isEmpty() ? Optional.empty() : Optional.of(single(matches, identifier.trim()));
    }

    /** Tài khoản khớp identifier, cùng thứ tự với {@link #add}: Username → Email (không phân biệt hoa thường) → SĐT. */
    private List<AppUser> matchUsers(String identifier) {
        String id = Texts.trimToNull(identifier);
        if (id == null) {
            return List.of();
        }
        Optional<AppUser> byUsername = userRepo.findByUsername(Texts.normalizeUsername(id));
        if (byUsername.isPresent()) {
            return List.of(byUsername.get());
        }
        List<AppUser> byEmail = userRepo.findByEmailLower(id.toLowerCase(java.util.Locale.ROOT));
        return byEmail.isEmpty() ? userRepo.findByPhoneOrderByIdAsc(id) : byEmail;
    }

    /** Một tài khoản khớp identifier và tư cách thành viên hiện tại của nó ở workspace (null = chưa từng là thành viên). */
    public record Candidate(AppUser user, MemberStatus membership) {
    }

    /** Số ứng viên tối đa trả về cho một identifier. */
    static final int CANDIDATES_MAX = 20;

    /**
     * Danh sách tài khoản khớp identifier để người thêm thành viên chọn đúng người khi email / SĐT trùng nhiều tài khoản
     * (SRS BR-14.6, UC-14 trường 8): chỉ dùng để hiển thị họ tên và @username, không thêm ai. Tối đa {@value #CANDIDATES_MAX}.
     */
    @Transactional(readOnly = true)
    public List<Candidate> candidates(long workspaceId, String identifier) {
        requireWorkspace(workspaceId);
        return matchUsers(identifier).stream()
                .limit(CANDIDATES_MAX)
                .map(u -> new Candidate(u, memberRepo.findByWorkspaceIdAndUser_Id(workspaceId, u.getId())
                        .map(WorkspaceMember::getStatus).orElse(null)))
                .toList();
    }

    /**
     * Ô chọn người dùng khi thêm thành viên (23/12/2026 — thay ô nhập username / email / SĐT): tài khoản có họ tên hoặc
     * username chứa {@code query} (trống = tất cả), kèm tư cách thành viên ở workspace để FE làm mờ người đã là thành viên
     * hoặc đã khoá. Tối đa {@value #CANDIDATES_MAX} dòng.
     */
    @Transactional(readOnly = true)
    public List<Candidate> search(long workspaceId, String query) {
        requireWorkspace(workspaceId);
        return userRepo.searchByName(Texts.likePattern(query), PageRequest.of(0, CANDIDATES_MAX)).stream()
                .map(u -> new Candidate(u, memberRepo.findByWorkspaceIdAndUser_Id(workspaceId, u.getId())
                        .map(WorkspaceMember::getStatus).orElse(null)))
                .toList();
    }

    private static AppUser single(List<AppUser> matches, String identifier) {
        if (matches.size() > 1) {
            throw new UniCampaignException(ErrorCode.MEMBER_IDENTIFIER_AMBIGUOUS,
                    "Có nhiều tài khoản khớp " + identifier + ", vui lòng nhập tên đăng nhập hoặc chọn đúng tài khoản trong danh sách khớp", identifier);
        }
        return matches.get(0);
    }

    private WorkspaceMember requireActiveMember(long workspaceId, long memberId) {
        return memberRepo.findByIdAndWorkspaceId(memberId, workspaceId)
                .filter(WorkspaceMember::isActive)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.member",
                        "Không tìm thấy thành viên id=" + memberId, memberId));
    }

    private void requireWorkspace(long workspaceId) {
        if (!workspaceRepo.existsById(workspaceId)) {
            throw UniCampaignException.notFound("error.notFound.workspace",
                    "Không tìm thấy workspace id=" + workspaceId, workspaceId);
        }
    }
}
