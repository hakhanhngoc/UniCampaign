package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignChainService.ChainInfo;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.Phase;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.Role;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupStatus;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Nhóm chiến dịch (đặc tả mục 3, 4): danh sách kèm tình trạng, tạo / sửa / xoá mềm, thêm chiến dịch có sẵn, gỡ khỏi
 * nhóm, cây chiến dịch ở Chi tiết nhóm. Một chiến dịch thuộc tối đa một nhóm ({@code LADS_CAMPAIGN.GROUP_ID}); nhóm và
 * chiến dịch cùng workspace; chuỗi kế thừa không vượt nhóm.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignGroupService {

    public static final int MAX_NAME = 255;
    public static final int MAX_DESCRIPTION = 500;
    /** Tối đa chiến dịch mỗi lần "Thêm chiến dịch có sẵn" (MSG-22). */
    public static final int MAX_ADD = 100;

    private final CampaignGroupRepository groups;
    private final CampaignRepository campaigns;
    private final CampaignChainService chains;

    /**
     * Nhóm kèm số chiến dịch theo trạng thái hiện tại (BR-17) và có chuỗi chưa kết thúc không (P-07).
     */
    public record GroupStats(CampaignGroup group, Map<CampaignStatus, Long> counts, boolean hasActiveChain) {
        public long total() {
            return counts.values().stream().mapToLong(Long::longValue).sum();
        }

        public long running() {
            return counts.getOrDefault(CampaignStatus.RUNNING, 0L);
        }
    }

    // ───────────── đọc ─────────────

    @Transactional(readOnly = true)
    public Page<GroupStats> search(long workspaceId, String query, Pageable pageable) {
        Page<CampaignGroup> page = groups.search(workspaceId, GroupStatus.ACTIVE, Texts.foldLikePattern(query), pageable);
        Map<Long, GroupStats> stats = stats(page.getContent());
        return page.map(g -> stats.get(g.getId()));
    }

    /** Nhóm đang hoạt động để chọn (bộ lọc, trường Nhóm ở wizard), tối đa {@code limit}. */
    @Transactional(readOnly = true)
    public List<CampaignGroup> options(long workspaceId, String query, int limit) {
        return groups.options(workspaceId, GroupStatus.ACTIVE, Texts.foldLikePattern(query), PageRequest.of(0, limit));
    }

    @Transactional(readOnly = true)
    public GroupStats get(long workspaceId, long id) {
        return stats(List.of(requireActive(workspaceId, id))).get(id);
    }

    /** Nhóm đang hoạt động của workspace — không có / đã xoá → 404 (MSG-08). */
    public CampaignGroup requireActive(long workspaceId, long id) {
        return groups.findByIdAndWorkspaceIdAndStatus(id, workspaceId, GroupStatus.ACTIVE)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.campaignGroup",
                        "Nhóm chiến dịch không tồn tại hoặc đã được xoá.", id));
    }

    private Map<Long, GroupStats> stats(Collection<CampaignGroup> gs) {
        Map<Long, GroupStats> out = new HashMap<>();
        if (gs.isEmpty()) {
            return out;
        }
        List<Long> ids = gs.stream().map(CampaignGroup::getId).toList();
        Map<Long, Map<CampaignStatus, Long>> counts = new HashMap<>();
        for (Object[] r : campaigns.statusCountsByGroups(ids)) {
            counts.computeIfAbsent((Long) r[0], k -> new EnumMap<>(CampaignStatus.class))
                    .put((CampaignStatus) r[1], ((Number) r[2]).longValue());
        }
        Set<Long> withChain = new HashSet<>(campaigns.groupsWithChainMembers(ids, CampaignService.NOT_FINISHED));
        for (CampaignGroup g : gs) {
            out.put(g.getId(), new GroupStats(g, counts.getOrDefault(g.getId(), new EnumMap<>(CampaignStatus.class)),
                    withChain.contains(g.getId())));
        }
        return out;
    }

    // ───────────── tạo / sửa / xoá ─────────────

    /** Tên: trim, 1..255 ký tự, không trùng nhóm đang hoạt động (không phân biệt hoa thường, dấu); mô tả ≤ 500. */
    @Transactional
    public CampaignGroup create(long workspaceId, String name, String description, String actor) {
        String n = checkFields(name, description);
        if (groups.existsName(workspaceId, GroupStatus.ACTIVE, Texts.fold(n), null)) {
            throw duplicate(n);
        }
        CampaignGroup g = new CampaignGroup();
        g.setWorkspaceId(workspaceId);
        g.setName(n);
        g.setDescription(Texts.trimToNull(description));
        g.setStatus(GroupStatus.ACTIVE);
        g.setCreatedAt(Instant.now());
        g.setCreatedBy(actor);
        CampaignGroup saved = groups.save(g);
        log.info("[GROUP] {} tạo nhóm '{}' (id={})", actor, n, saved.getId());
        return saved;
    }

    /** Chỉ đổi tên, mô tả (mục 3.4) — không đụng chiến dịch trong nhóm. */
    @Transactional
    public GroupStats update(long workspaceId, long id, String name, String description, String actor) {
        CampaignGroup g = requireActive(workspaceId, id);
        String n = checkFields(name, description);
        if (groups.existsName(workspaceId, GroupStatus.ACTIVE, Texts.fold(n), id)) {
            throw duplicate(n);
        }
        g.setName(n);
        g.setDescription(Texts.trimToNull(description));
        g.setUpdatedAt(Instant.now());
        g.setUpdatedBy(actor);
        return stats(List.of(g)).get(id);
    }

    /** Kết quả xoá nhóm: số chiến dịch được gỡ khỏi nhóm. */
    public record DeleteResult(CampaignGroup group, int ungrouped) {
    }

    /**
     * Xoá mềm (BR-11): còn chuỗi chưa kết thúc → 409 GROUP_HAS_ACTIVE_CHAIN (P-07). Ngược lại trong một giao dịch: mọi
     * chiến dịch về "không thuộc nhóm", nhóm DELETED. Chuỗi đã kết thúc giữ quan hệ kế thừa (không gán được vào nhóm khác).
     */
    @Transactional
    public DeleteResult delete(long workspaceId, long id, String actor) {
        CampaignGroup g = requireActive(workspaceId, id);
        if (campaigns.countChainMembersInGroup(id, CampaignService.NOT_FINISHED) > 0) {
            throw new UniCampaignException(ErrorCode.GROUP_HAS_ACTIVE_CHAIN,
                    "Nhóm có chuỗi chưa kết thúc. Dừng các chuỗi đã duyệt và xoá các chuỗi chưa duyệt (hoặc chờ chuỗi hoàn "
                            + "thành) trước khi xoá nhóm.");
        }
        List<Campaign> members = campaigns.findInGroup(workspaceId, id);
        members.forEach(c -> c.setGroup(null));
        g.setStatus(GroupStatus.DELETED);
        g.setUpdatedAt(Instant.now());
        g.setUpdatedBy(actor);
        log.info("[GROUP] {} xoá nhóm '{}' (id={}), gỡ {} chiến dịch", actor, g.getName(), id, members.size());
        return new DeleteResult(g, members.size());
    }

    private static String checkFields(String name, String description) {
        String n = Texts.trimToNull(name);
        List<FieldViolation> errors = new ArrayList<>();
        if (n == null) {
            errors.add(new FieldViolation("name", "error.validation.groupName", "Vui lòng nhập tên nhóm chiến dịch."));
        } else if (n.length() > MAX_NAME) {
            errors.add(new FieldViolation("name", "error.validation.groupNameLength",
                    "Tên nhóm chiến dịch không được vượt quá " + MAX_NAME + " ký tự.", MAX_NAME));
        }
        String d = Texts.trimToNull(description);
        if (d != null && d.length() > MAX_DESCRIPTION) {
            errors.add(new FieldViolation("description", "error.validation.groupDescription",
                    "Mô tả không được vượt quá " + MAX_DESCRIPTION + " ký tự.", MAX_DESCRIPTION));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        return n;
    }

    private static UniCampaignException duplicate(String name) {
        return new UniCampaignException(ErrorCode.GROUP_NAME_DUPLICATE, "Tên nhóm chiến dịch đã tồn tại.", name);
    }

    // ───────────── thêm / gỡ chiến dịch ─────────────

    /**
     * Ứng viên "Thêm chiến dịch có sẵn" (mục 3.6): chiến dịch độc lập chưa thuộc nhóm nào, mọi trạng thái (BR-07).
     * {@code statuses} rỗng / null = mọi trạng thái.
     */
    @Transactional(readOnly = true)
    public Page<Campaign> candidates(long workspaceId, long groupId, String query, Collection<CampaignStatus> statuses,
                                     Pageable pageable) {
        requireActive(workspaceId, groupId);
        boolean all = statuses == null || statuses.isEmpty();
        return campaigns.groupCandidates(workspaceId, all, all ? List.of(CampaignStatus.DRAFT) : statuses,
                Texts.foldLikePattern(query), pageable);
    }

    /** Kết quả thêm: {@code added} = chiến dịch đã gán; {@code skipped} = đã thuộc nhóm khác / thuộc chuỗi / không còn. */
    public record AddResult(int requested, List<Campaign> added, int skipped) {
    }

    /**
     * Gán có điều kiện (BR-13): chỉ chiến dịch còn tồn tại, vẫn chưa thuộc nhóm và không thuộc chuỗi kế thừa lúc lưu; Thành
     * viên chỉ gán được chiến dịch do mình tạo. Không chọn gì → 400 (MSG-11); quá {@value #MAX_ADD} → 400 (MSG-22).
     */
    @Transactional
    public AddResult addCampaigns(long workspaceId, long groupId, List<Long> ids, String actor, boolean ownOnly) {
        List<Long> unique = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (unique.isEmpty()) {
            throw UniCampaignException.validation(List.of(new FieldViolation("campaignIds", "error.validation.groupAddEmpty",
                    "Vui lòng chọn ít nhất một chiến dịch.")));
        }
        if (unique.size() > MAX_ADD) {
            throw UniCampaignException.validation(List.of(new FieldViolation("campaignIds", "error.validation.groupAddMax",
                    "Chỉ được chọn tối đa " + MAX_ADD + " chiến dịch mỗi lần thêm.", MAX_ADD)));
        }
        CampaignGroup g = requireActive(workspaceId, groupId);
        List<Campaign> added = new ArrayList<>();
        for (Campaign c : campaigns.findInWorkspace(workspaceId, unique)) {
            boolean free = c.getGroup() == null && !c.inChain() && !c.isInherited();
            boolean mine = !ownOnly || (actor != null && actor.equalsIgnoreCase(c.getCreatedBy()));
            if (free && mine) {
                c.setGroup(g);
                added.add(c);
            }
        }
        log.info("[GROUP] {} thêm {}/{} chiến dịch vào nhóm '{}'", actor, added.size(), unique.size(), g.getName());
        return new AddResult(unique.size(), added, unique.size() - added.size());
    }

    /**
     * Gỡ khỏi nhóm (mục 3.7, BR-10): chỉ chiến dịch độc lập. Nhóm không còn → 404 (MSG-08); chiến dịch không còn / không
     * thuộc nhóm này → 409 (MSG-17); thuộc chuỗi → 409 CHAIN_LOCKED.groupRemove (MSG-23).
     */
    @Transactional
    public Campaign removeCampaign(long workspaceId, long groupId, long campaignId, String actor, boolean ownOnly) {
        requireActive(workspaceId, groupId);
        Campaign c = campaigns.findInWorkspace(campaignId, workspaceId)
                .filter(x -> x.getGroup() != null && x.getGroup().getId().equals(groupId))
                .orElseThrow(() -> UniCampaignException.withKey(ErrorCode.CONFLICT, "error.CONFLICT.notInGroup",
                        "Chiến dịch không còn thuộc nhóm này. Vui lòng tải lại trang."));
        CampaignService.requireOwner(c, actor, ownOnly);
        if (c.inChain() || c.isInherited()) {
            throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.groupRemove",
                    "Chiến dịch thuộc chuỗi kế thừa, không thể gỡ khỏi nhóm.");
        }
        c.setGroup(null);
        log.info("[GROUP] {} gỡ {} khỏi nhóm id={}", actor, c.getCode(), groupId);
        return c;
    }

    // ───────────── cây chiến dịch (mục 4.3, 4.4) ─────────────

    /**
     * Một dòng của cây: chiến dịch, vai trò, độ sâu (gốc / độc lập = 0), số chiến dịch của chuỗi (ở gốc), lần chạy dự kiến
     * đầu tiên (chiến dịch kế thừa), khớp từ khoá tìm (khi có tìm), các con.
     */
    public record TreeNode(Campaign campaign, Role role, int depth, int chainSize, Instant firstRunAt, boolean match,
                           List<TreeNode> children) {
    }

    /**
     * Cây của nhóm, phân trang theo dòng cấp cao nhất (gốc và độc lập, mới tạo trước; con đi cùng trang với gốc).
     * {@code chainCount} / {@code independentCount}: số chuỗi / chiến dịch độc lập sau khi tìm. {@code inheritBlocked}:
     * null = nút "Tạo chiến dịch kế thừa" bật; EMPTY = nhóm trống; NO_SOURCE = không chiến dịch nào làm nguồn được.
     */
    public record Tree(GroupStats group, List<TreeNode> items, long totalItems, int page, int size, long chainCount,
                       long independentCount, String inheritBlocked, Map<Long, ChainInfo> chainInfo) {
        public int totalPages() {
            return size <= 0 ? 0 : (int) ((totalItems + size - 1) / size);
        }
    }

    @Transactional(readOnly = true)
    public Tree tree(long workspaceId, long groupId, String query, int page, int size, Instant now) {
        GroupStats stats = get(workspaceId, groupId);
        List<Campaign> all = campaigns.findInGroup(workspaceId, groupId);
        Map<Long, Campaign> byId = all.stream().collect(Collectors.toMap(Campaign::getId, c -> c));
        Map<Long, List<Campaign>> children = CampaignChainService.childrenOf(all);
        Map<Long, Phase> phases = CampaignChainService.phasesByRoot(all);
        Map<Long, Instant> firstRuns = new HashMap<>();
        all.stream().filter(Campaign::isChainRoot).forEach(r -> firstRuns.putAll(CampaignChainService.firstRuns(
                all.stream().filter(m -> r.getId().equals(m.getRootCampaignId())).toList(), r, now)));
        String q = Texts.trimToNull(query) == null ? null : Texts.fold(query.trim());

        List<Campaign> tops = all.stream()
                .filter(c -> !c.isInherited() || !byId.containsKey(c.getParentCampaignId()))
                .sorted(CampaignChainService.BY_CREATED.reversed()).toList();
        List<TreeNode> nodes = new ArrayList<>();
        for (Campaign top : tops) {
            TreeNode n = node(top, 0, children, firstRuns, q, chainSize(top, all));
            if (q == null || anyMatch(n)) {
                nodes.add(n);
            }
        }
        long chainCount = nodes.stream().filter(n -> n.role() == Role.ROOT).count();
        int from = Math.min(page * size, nodes.size());
        int to = Math.min(from + size, nodes.size());
        String blocked = all.isEmpty() ? "EMPTY"
                : all.stream().anyMatch(c -> CampaignChainService.canBeSource(c, c.inChain() ? phases.get(c.getRootCampaignId()) : null))
                ? null : "NO_SOURCE";
        return new Tree(stats, nodes.subList(from, to), nodes.size(), page, size, chainCount, nodes.size() - chainCount,
                blocked, chains.infoFor(all));
    }

    private static int chainSize(Campaign top, List<Campaign> all) {
        return top.isChainRoot() ? (int) all.stream().filter(m -> top.getId().equals(m.getRootCampaignId())).count() : 0;
    }

    private static TreeNode node(Campaign c, int depth, Map<Long, List<Campaign>> children, Map<Long, Instant> firstRuns,
                                 String q, int chainSize) {
        List<TreeNode> kids = children.getOrDefault(c.getId(), List.of()).stream()
                .map(k -> node(k, depth + 1, children, firstRuns, q, 0)).toList();
        boolean match = q != null && (Texts.fold(c.getName()).contains(q) || c.getCode().toLowerCase().contains(q));
        return new TreeNode(c, CampaignChainService.roleOf(c), depth, chainSize, firstRuns.get(c.getId()), match, kids);
    }

    private static boolean anyMatch(TreeNode n) {
        return n.match() || n.children().stream().anyMatch(CampaignGroupService::anyMatch);
    }
}
