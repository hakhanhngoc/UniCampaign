package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.InheritType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.DayOption;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.Period;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.PeriodKind;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.Plan;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.Run;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.RunError;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.pricing.ActionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Chuỗi chiến dịch kế thừa (đặc tả "Nhóm chiến dịch & Chuỗi chiến dịch kế thừa", mục 5–11) — phần thiết kế: quan hệ
 * nguồn / gốc, điều kiện làm nguồn, kiểm tra lịch tương đối, nhãn "Cần sửa", thông tin chuỗi cho danh sách. Chuyển
 * trạng thái cả chuỗi (gửi duyệt, duyệt, tạm dừng…) nằm ở {@link CampaignService}.
 * <p>
 * Bộ máy chạy chuỗi (chốt tệp kế thừa từ kết quả lần chạy của nguồn, chờ nguồn / bản chụp OCS, bỏ qua lần chạy) chưa
 * có — P11 trong docs/tinh_nang_bo_sung.md: chiến dịch kế thừa đã duyệt nằm ở Chờ lịch chạy tới khi hết hạn.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignChainService {

    /** Vai trò trong nhóm (đặc tả mục 2.1). */
    public enum Role { ROOT, INHERITED, INDEPENDENT }

    /**
     * Giai đoạn của chuỗi: EDITABLE = Nháp / Bị từ chối (thêm, sửa, xoá được); PENDING = đang chờ duyệt; ACTIVE = đã
     * duyệt, còn chiến dịch Chờ lịch chạy / Đang chạy / Tạm dừng; FINISHED = mọi chiến dịch Hoàn thành / Đã huỷ.
     */
    public enum Phase { EDITABLE, PENDING, ACTIVE, FINISHED }

    static final Set<CampaignStatus> ACTIVE_STATUSES =
            EnumSet.of(CampaignStatus.SCHEDULED, CampaignStatus.RUNNING, CampaignStatus.PAUSED);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(Times.ZONE);

    private final CampaignRepository repo;

    /**
     * Thông tin chuỗi của một chiến dịch (null với chiến dịch độc lập). {@code childCount}: số chiến dịch kế thừa trực
     * tiếp; {@code chainSize}: số chiến dịch của cả chuỗi, kể cả gốc. {@code control}: điều khiển chuỗi đọc từ gốc.
     */
    public record ChainInfo(Role role, Long rootId, Long parentId, InheritType inheritType, Phase phase, int childCount,
                            int chainSize, ChainControl control, String approvalPackageId, boolean needsReview,
                            List<String> needsReviewReasons, boolean packageUpdated) {

        /** Xoá được theo quy tắc chuỗi (mục 5.6, 11.2): không có con, chuỗi chưa gửi duyệt hoặc đã kết thúc. */
        public boolean deletableInChain() {
            return childCount == 0 && (phase == Phase.EDITABLE || phase == Phase.FINISHED);
        }
    }

    private record Member(long id, Long parentId, CampaignStatus status, ChainControl control) {
    }

    // ───────────── giai đoạn / thông tin ─────────────

    public static Phase phaseOf(CampaignStatus rootStatus, Collection<CampaignStatus> statuses) {
        if (CampaignService.EDITABLE.contains(rootStatus)) {
            return Phase.EDITABLE;
        }
        if (rootStatus == CampaignStatus.PENDING_APPROVAL) {
            return Phase.PENDING;
        }
        return statuses.stream().anyMatch(ACTIVE_STATUSES::contains) ? Phase.ACTIVE : Phase.FINISHED;
    }

    public static Phase phaseOf(List<Campaign> members, Campaign root) {
        return phaseOf(root.getStatus(), members.stream().map(Campaign::getStatus).toList());
    }

    /** Thông tin chuỗi theo id cho các chiến dịch thuộc chuỗi trong {@code cs} (một truy vấn cho mọi chuỗi). */
    @Transactional(readOnly = true)
    public Map<Long, ChainInfo> infoFor(Collection<Campaign> cs) {
        Set<Long> roots = cs.stream().filter(Campaign::inChain).map(Campaign::getRootCampaignId).collect(Collectors.toSet());
        if (roots.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Member>> byRoot = new HashMap<>();
        for (Object[] r : repo.chainMembers(roots)) {
            byRoot.computeIfAbsent((Long) r[1], k -> new ArrayList<>())
                    .add(new Member((Long) r[0], (Long) r[2], (CampaignStatus) r[3], (ChainControl) r[4]));
        }
        Map<Long, ChainInfo> out = new HashMap<>();
        for (Campaign c : cs) {
            if (!c.inChain()) {
                continue;
            }
            List<Member> members = byRoot.getOrDefault(c.getRootCampaignId(), List.of());
            Member root = members.stream().filter(m -> m.id() == c.getRootCampaignId()).findFirst().orElse(null);
            CampaignStatus rootStatus = root == null ? c.getStatus() : root.status();
            Phase phase = phaseOf(rootStatus, members.stream().map(Member::status).toList());
            int children = (int) members.stream().filter(m -> c.getId().equals(m.parentId())).count();
            out.put(c.getId(), new ChainInfo(c.isInherited() ? Role.INHERITED : Role.ROOT, c.getRootCampaignId(),
                    c.getParentCampaignId(), c.getInheritType(), phase, children, Math.max(members.size(), 1),
                    root == null || root.control() == null ? ChainControl.NORMAL : root.control(), c.getApprovalPackageId(),
                    c.isNeedsReview(), c.getNeedsReviewReasons() == null ? List.of() : c.getNeedsReviewReasons(),
                    c.isPackageUpdated()));
        }
        return out;
    }

    public ChainInfo info(Campaign c) {
        return c.inChain() ? infoFor(List.of(c)).get(c.getId()) : null;
    }

    /** Giai đoạn của chuỗi có gốc {@code rootId}. */
    Phase phase(long rootId) {
        List<Object[]> rows = repo.chainMembers(List.of(rootId));
        CampaignStatus rootStatus = null;
        List<CampaignStatus> statuses = new ArrayList<>();
        for (Object[] r : rows) {
            statuses.add((CampaignStatus) r[3]);
            if (((Long) r[0]) == rootId) {
                rootStatus = (CampaignStatus) r[3];
            }
        }
        return rootStatus == null ? Phase.FINISHED : phaseOf(rootStatus, statuses);
    }

    /** Mọi chiến dịch của chuỗi theo thứ tự cây (gốc, rồi từng nhánh: con theo thời gian tạo tăng dần). */
    public List<Campaign> chain(long rootId) {
        List<Campaign> members = repo.findChain(rootId);
        return ordered(members, rootId);
    }

    // ───────────── cây ─────────────

    /** Con trực tiếp theo id cha, mỗi danh sách xếp theo thời gian tạo tăng dần. */
    public static Map<Long, List<Campaign>> childrenOf(Collection<Campaign> members) {
        Map<Long, List<Campaign>> out = new HashMap<>();
        for (Campaign m : members) {
            if (m.getParentCampaignId() != null) {
                out.computeIfAbsent(m.getParentCampaignId(), k -> new ArrayList<>()).add(m);
            }
        }
        out.values().forEach(l -> l.sort(BY_CREATED));
        return out;
    }

    static final Comparator<Campaign> BY_CREATED = Comparator.comparing(Campaign::getCreatedAt,
            Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Campaign::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** Gốc rồi các nhánh theo chiều sâu (cháu ngay dưới cha). Chiến dịch không nối được về gốc nằm cuối. */
    public static List<Campaign> ordered(List<Campaign> members, long rootId) {
        Map<Long, List<Campaign>> children = childrenOf(members);
        List<Campaign> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        members.stream().filter(m -> Objects.equals(m.getId(), rootId)).findFirst()
                .ifPresent(r -> walk(r, children, out, seen));
        members.stream().filter(m -> !seen.contains(m.getId())).sorted(BY_CREATED).forEach(out::add);
        return out;
    }

    private static void walk(Campaign c, Map<Long, List<Campaign>> children, List<Campaign> out, Set<Long> seen) {
        if (!seen.add(c.getId())) {
            return;
        }
        out.add(c);
        for (Campaign k : children.getOrDefault(c.getId(), List.of())) {
            walk(k, children, out, seen);
        }
    }

    /** Mọi chiến dịch phía sau {@code id} (con, cháu…) trong {@code members}. */
    public static Set<Long> descendantIds(Collection<Campaign> members, long id) {
        Map<Long, List<Campaign>> children = childrenOf(members);
        Set<Long> out = new HashSet<>();
        List<Long> stack = new ArrayList<>(List.of(id));
        while (!stack.isEmpty()) {
            Long cur = stack.remove(stack.size() - 1);
            for (Campaign k : children.getOrDefault(cur, List.of())) {
                if (out.add(k.getId())) {
                    stack.add(k.getId());
                }
            }
        }
        return out;
    }

    /** Độ sâu (gốc = 0) theo quan hệ nguồn. */
    public static int depthOf(Campaign c, Map<Long, Campaign> byId) {
        int d = 0;
        Campaign cur = c;
        while (cur != null && cur.getParentCampaignId() != null && d < 1000) {
            cur = byId.get(cur.getParentCampaignId());
            d++;
        }
        return d;
    }

    // ───────────── điều kiện nguồn ─────────────

    /** Có hành động gửi WhatsApp ở nhóm không đối chứng — điều kiện của đối tượng "Gửi WhatsApp lỗi" (MSG-37). */
    public static boolean hasWhatsapp(Campaign c) {
        List<ActionGroup> groups = c.getActionGroups() == null ? List.of() : c.getActionGroups();
        return groups.stream().filter(g -> g != null && !g.isControl() && g.actions() != null)
                .flatMap(g -> g.actions().stream())
                .anyMatch(a -> a != null && a.type() == ActionType.NOTIFICATION_WHATSAPP);
    }

    /**
     * Đủ điều kiện làm nguồn về cấu hình (IN-02): theo danh sách cố định, mục tiêu tự động AUTO_OCS; chiến dịch làm gốc
     * (không có nguồn) chạy một lần hoặc theo chu kỳ tuần / tháng ({@link ChainSchedule#rootScheduleSupported}).
     */
    public static boolean sourceShape(Campaign c) {
        if (c.getType() != CampaignType.STATIC) {
            return false;
        }
        if (c.getGoal() == null || c.getGoal().mode() != GoalMode.AUTO_OCS) {
            return false;
        }
        return c.isInherited() || ChainSchedule.rootScheduleSupported(c.getSchedule());
    }

    /**
     * Chọn được làm nguồn lúc này: đúng cấu hình ({@link #sourceShape}), thuộc một nhóm đang hoạt động (IN-01), và chuỗi
     * còn sửa được — chiến dịch độc lập Nháp / Bị từ chối, hoặc chiến dịch của chuỗi chưa gửi duyệt. Chặt hơn IN-03 (mọi
     * trạng thái): chuỗi đã gửi duyệt / đã duyệt không thêm được chiến dịch kế thừa (mục 11.2), nên nguồn đã duyệt chỉ
     * dùng được qua Nhân bản chuỗi. {@code phase}: giai đoạn chuỗi của {@code c} (null nếu độc lập).
     */
    public static boolean canBeSource(Campaign c, Phase phase) {
        if (!sourceShape(c) || c.getGroup() == null || !c.getGroup().isActive()) {
            return false;
        }
        if (c.inChain()) {
            return phase == Phase.EDITABLE;
        }
        return CampaignService.EDITABLE.contains(c.getStatus());
    }

    /** Một lựa chọn ở ô "Chiến dịch nguồn" (bước 2). */
    public record SourceOption(Campaign campaign, Role role, boolean hasWhatsapp, Long rootId, String rootName) {
    }

    /**
     * Nguồn chọn được trong nhóm (IN-01 → IN-04): bỏ {@code excludeId} (chiến dịch đang sửa) và mọi chiến dịch phía sau
     * nó. Mới tạo trước.
     */
    @Transactional(readOnly = true)
    public List<SourceOption> sources(long workspaceId, long groupId, Long excludeId) {
        List<Campaign> all = repo.findInGroup(workspaceId, groupId);
        Map<Long, Campaign> byId = all.stream().collect(Collectors.toMap(Campaign::getId, c -> c));
        Map<Long, Phase> phases = phasesByRoot(all);
        Set<Long> skip = new HashSet<>();
        if (excludeId != null) {
            skip.add(excludeId);
            skip.addAll(descendantIds(all, excludeId));
        }
        return all.stream()
                .filter(c -> !skip.contains(c.getId()))
                .filter(c -> canBeSource(c, c.inChain() ? phases.get(c.getRootCampaignId()) : null))
                .sorted(BY_CREATED.reversed())
                .map(c -> {
                    Campaign root = c.inChain() ? byId.get(c.getRootCampaignId()) : null;
                    return new SourceOption(c, roleOf(c), hasWhatsapp(c), c.getRootCampaignId(),
                            root == null ? null : root.getName());
                })
                .toList();
    }

    /** Giai đoạn mỗi chuỗi trong {@code all} (mọi thành viên của một chuỗi luôn cùng nhóm). */
    static Map<Long, Phase> phasesByRoot(Collection<Campaign> all) {
        Map<Long, List<Campaign>> byRoot = all.stream().filter(Campaign::inChain)
                .collect(Collectors.groupingBy(Campaign::getRootCampaignId));
        Map<Long, Phase> out = new HashMap<>();
        byRoot.forEach((rootId, ms) -> {
            Campaign root = ms.stream().filter(m -> m.getId().equals(rootId)).findFirst().orElse(ms.get(0));
            out.put(rootId, phaseOf(ms, root));
        });
        return out;
    }

    public static Role roleOf(Campaign c) {
        if (c.isInherited()) {
            return Role.INHERITED;
        }
        return c.inChain() ? Role.ROOT : Role.INDEPENDENT;
    }

    /**
     * Nguồn {@code parentId} cho chiến dịch kế thừa {@code c} (mới hoặc đang sửa): tồn tại trong workspace, chọn được
     * ({@link #canBeSource}), cùng nhóm với {@code c} (IN-01, khi {@code c} đã có nhóm), không phải chính {@code c} hay
     * chiến dịch phía sau nó (IN-04). Sai → lỗi trường {@code parentCampaignId} (MSG-27), trả null.
     */
    Campaign resolveSource(Campaign c, Long parentId, long workspaceId, List<FieldViolation> errors) {
        Campaign s = parentId == null ? null : repo.findInWorkspace(parentId, workspaceId).orElse(null);
        if (s != null && c.getId() != null && s.getId().equals(c.getParentCampaignId())) {
            // Giữ nguồn cũ: quan hệ đã có, chỉ cần nguồn còn tồn tại (chuỗi Đang chờ vẫn sửa được rồi rút về Nháp).
            return s;
        }
        boolean ok = s != null && canBeSource(s, s.inChain() ? phase(s.getRootCampaignId()) : null);
        if (ok && c.getId() != null) {
            if (s.getId().equals(c.getId())) {
                ok = false;
            } else if (c.inChain() && descendantIds(repo.findChain(c.getRootCampaignId()), c.getId()).contains(s.getId())) {
                ok = false;
            }
            if (c.getGroup() != null && !c.getGroup().getId().equals(s.getGroup().getId())) {
                ok = false;
            }
        }
        if (!ok) {
            errors.add(new FieldViolation("parentCampaignId", "error.validation.chainSource",
                    "Chiến dịch nguồn không còn hợp lệ. Vui lòng chọn lại."));
            return null;
        }
        return s;
    }

    /** Gốc của chuỗi mà {@code source} thuộc về (chính nó nếu chưa thuộc chuỗi). */
    Campaign rootOf(Campaign source) {
        if (!source.inChain() || source.isChainRoot()) {
            return source;
        }
        return repo.findById(source.getRootCampaignId()).orElse(source);
    }

    // ───────────── quan hệ chuỗi (mục 5.8) ─────────────

    /**
     * Gắn {@code c} (đã có id) vào nguồn {@code source}: nguồn chưa thuộc chuỗi thì thành gốc; {@code c} và cả nhánh phía
     * sau nó nhận gốc mới; gốc cũ hết con thì về độc lập. Cùng giao dịch với thao tác lưu.
     */
    void attach(Campaign c, Campaign source) {
        Long oldRoot = c.getRootCampaignId();
        if (source.getRootCampaignId() == null) {
            source.setRootCampaignId(source.getId());
            source.setChainControl(ChainControl.NORMAL);
        }
        Long newRoot = source.getRootCampaignId();
        c.setParentCampaignId(source.getId());
        if (Objects.equals(oldRoot, newRoot)) {
            return;
        }
        if (oldRoot == null) {
            c.setRootCampaignId(newRoot);
            return;
        }
        List<Campaign> old = repo.findChain(oldRoot);
        Set<Long> moving = descendantIds(old, c.getId());
        moving.add(c.getId());
        for (Campaign m : old) {
            if (moving.contains(m.getId())) {
                m.setRootCampaignId(newRoot);
            }
        }
        c.setRootCampaignId(newRoot);
        boolean oldRootKeepsChildren = old.stream().anyMatch(m -> !moving.contains(m.getId()) && !m.getId().equals(oldRoot));
        if (!oldRootKeepsChildren) {
            old.stream().filter(m -> m.getId().equals(oldRoot)).findFirst().ifPresent(CampaignChainService::detachRoot);
        }
        log.info("[CHAIN] {} đổi nguồn sang {} — gốc {} → {}, {} chiến dịch đổi gốc", c.getCode(), source.getCode(),
                oldRoot, newRoot, moving.size());
    }

    /** Sau khi xoá chiến dịch kế thừa cuối cùng của một gốc: gốc về chiến dịch độc lập. */
    void afterDelete(Campaign deleted) {
        Long rootId = deleted.getRootCampaignId();
        if (rootId == null || !deleted.isInherited()) {
            return;
        }
        List<Campaign> rest = repo.findChain(rootId).stream().filter(m -> !m.getId().equals(deleted.getId())).toList();
        if (rest.size() == 1 && rest.get(0).getId().equals(rootId)) {
            detachRoot(rest.get(0));
        }
    }

    private static void detachRoot(Campaign r) {
        r.setRootCampaignId(null);
        r.setChainControl(null);
        r.setApprovalPackageId(null);
        r.setPackageUpdated(false);
        r.setNeedsReview(false);
        r.setNeedsReviewReasons(null);
    }

    // ───────────── kế thừa từ gốc ─────────────

    /** Định nghĩa mục tiêu kế thừa từ gốc (GO-01); thời gian ghi nhận, dừng khi đạt, trích xuất giữ của riêng chiến dịch. */
    static CampaignGoal inheritGoal(CampaignGoal rootGoal, CampaignGoal own) {
        CampaignGoal o = own == null ? CampaignService.normalizeGoal(null) : own;
        if (rootGoal == null) {
            return o;
        }
        return new CampaignGoal(rootGoal.mode(), rootGoal.description(), o.attributionWindowDays(), o.stopOnGoal(),
                o.maxNoResponse(), rootGoal.conditions() == null ? List.of() : rootGoal.conditions(), rootGoal.categoryId());
    }

    /** Lịch của chiến dịch kế thừa: chỉ giữ kiểu tương đối, giờ / ngày chọn và khung giờ im lặng; kết thúc = gốc (SC-04). */
    static CampaignSchedule inheritedSchedule(CampaignSchedule given, Instant rootEnd) {
        ScheduleType type = given != null && (given.type() == ScheduleType.AFTER_INTERVAL
                || given.type() == ScheduleType.FIXED_DAY_IN_PERIOD) ? given.type() : ScheduleType.AFTER_INTERVAL;
        return new CampaignSchedule(type, null, rootEnd == null ? null : rootEnd.toString(), null, null, null, null,
                given == null ? null : given.silentHours(), null, null, given == null ? null : given.relative());
    }

    /** Gốc đổi mục tiêu / ngày kết thúc → mọi chiến dịch kế thừa nhận theo (GO-01, SC-04). */
    static void propagateFromRoot(Campaign root, List<Campaign> members) {
        for (Campaign m : members) {
            if (m != root && m.isInherited()) {
                m.setEndAt(root.getEndAt());
                m.setGoal(inheritGoal(root.getGoal(), m.getGoal()));
                m.setSchedule(inheritedSchedule(m.getSchedule(), root.getEndAt()));
            }
        }
    }

    // ───────────── kiểm tra lại chuỗi (mục 5.7) ─────────────

    /** Lịch từ con trực tiếp của gốc tới {@code c} (gốc không có trong danh sách). */
    static List<CampaignSchedule> schedulePath(Campaign c, Map<Long, Campaign> byId) {
        List<CampaignSchedule> path = new ArrayList<>();
        Campaign cur = c;
        int guard = 0;
        while (cur != null && cur.isInherited() && guard++ < 1000) {
            path.add(0, cur.getSchedule());
            cur = byId.get(cur.getParentCampaignId());
        }
        return path;
    }

    /** Lỗi lịch của {@code m} (null = hợp lệ ở mọi kỳ); INCOMPLETE = chưa nhập đủ. */
    static RunError scheduleError(Campaign m, Map<Long, Campaign> byId, Plan plan) {
        RunError input = ChainSchedule.inputError(m.getSchedule(), plan.kind());
        if (input != null) {
            return input;
        }
        for (Run r : ChainSchedule.runs(plan, schedulePath(m, byId))) {
            if (!r.ok()) {
                return r.error();
            }
        }
        return null;
    }

    /** Lý do "Cần sửa" của chiến dịch kế thừa {@code m} (rỗng = hợp lệ). Dữ liệu chưa nhập đủ không phải lý do. */
    static List<String> reviewReasons(Campaign m, Map<Long, Campaign> byId, Plan plan) {
        List<String> out = new ArrayList<>();
        Campaign parent = byId.get(m.getParentCampaignId());
        if (m.getInheritType() == InheritType.FAILED_DELIVERY && parent != null && !hasWhatsapp(parent)) {
            out.add("SOURCE_NO_WHATSAPP");
        }
        RunError e = scheduleError(m, byId, plan);
        if (e != null && e != RunError.INCOMPLETE && e != RunError.SOURCE_SKIPPED) {
            out.add("SCHEDULE_" + e.name());
        }
        return out;
    }

    /** Lỗi trường cho lịch của chính chiến dịch đang lưu (SC-01, SC-02, SC-06). */
    static FieldViolation scheduleViolation(RunError e, Plan plan) {
        return switch (e) {
            case TOO_EARLY -> new FieldViolation("schedule.relative", "error.validation.chainTooEarly",
                    "Thời điểm chạy phải sau ngày bắt đầu lần chạy của chiến dịch nguồn ít nhất 1 ngày.");
            case AFTER_ROOT_END -> {
                String d = plan.rootEnd() == null ? "" : DAY.format(plan.rootEnd());
                yield new FieldViolation("schedule.relative", "error.validation.chainAfterRootEnd",
                        "Thời điểm chạy phải trước ngày kết thúc của chiến dịch gốc (" + d + "). Chọn thời điểm sớm hơn "
                                + "hoặc kéo dài ngày kết thúc của chiến dịch gốc.", d);
            }
            case KIND_MISMATCH -> new FieldViolation("schedule.relative", "error.validation.chainKindMismatch",
                    "Kiểu chọn ngày không hợp với chu kỳ của chiến dịch gốc.");
            case NO_DAY -> new FieldViolation("schedule.relative", "error.validation.chainNoDay",
                    "Không có ngày khớp lựa chọn trong kỳ của chiến dịch gốc.");
            case INCOMPLETE -> new FieldViolation("schedule.relative", "error.validation.chainScheduleIncomplete",
                    "Chưa nhập đủ lịch chạy của chiến dịch kế thừa.");
            default -> new FieldViolation("schedule.relative", "error.validation.chainAfterNextRoot",
                    "Thời điểm chạy phải trước lần chạy kế tiếp của chiến dịch gốc.");
        };
    }

    /**
     * Kiểm tra lại cả chuỗi sau khi lưu {@code c} (đã có id, đã gắn quan hệ): mục 5.7.
     * <ol>
     *   <li>{@code c} có chiến dịch phía sau mà không còn đủ điều kiện làm nguồn → 409 CHAIN_LOCKED.sourceIneligible
     *   (MSG-34), không lưu;</li>
     *   <li>{@code c} là gốc → mọi chiến dịch kế thừa nhận mục tiêu, ngày kết thúc mới;</li>
     *   <li>lịch của chính {@code c} (đã nhập đủ) sai → 400 ở {@code schedule.relative};</li>
     *   <li>chiến dịch phía sau mới trở nên không hợp lệ → 409 CHAIN_AFFECTED nêu tên (P-09), trừ khi
     *   {@code confirmAffected} ("Vẫn lưu") — khi đó gắn nhãn Cần sửa. Chiến dịch hợp lệ trở lại được bỏ nhãn.</li>
     * </ol>
     */
    void revalidate(Campaign c, boolean confirmAffected, Instant now) {
        if (!c.inChain()) {
            return;
        }
        List<Campaign> members = new ArrayList<>(repo.findChain(c.getRootCampaignId()));
        if (members.stream().noneMatch(m -> m == c)) {
            members.removeIf(m -> m.getId().equals(c.getId()));
            members.add(c);
        }
        Map<Long, Campaign> byId = new LinkedHashMap<>();
        members.forEach(m -> byId.put(m.getId(), m));
        Campaign root = byId.get(c.getRootCampaignId());
        if (root == null) {
            return;
        }
        Set<Long> after = descendantIds(members, c.getId());
        if (!after.isEmpty() && !sourceShape(c)) {
            throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.sourceIneligible",
                    "Không thể lưu: chiến dịch đang có " + after.size() + " chiến dịch kế thừa và thay đổi này làm chiến dịch "
                            + "không còn đủ điều kiện làm nguồn.", after.size());
        }
        propagateFromRoot(root, members);
        Plan plan = ChainSchedule.plan(root, now);
        if (c.isInherited()) {
            RunError e = scheduleError(c, byId, plan);
            if (e != null && e != RunError.INCOMPLETE && e != RunError.SOURCE_SKIPPED) {
                throw UniCampaignException.validation(List.of(scheduleViolation(e, plan)));
            }
        }
        List<String> affected = new ArrayList<>();
        Map<Campaign, List<String>> reasons = new LinkedHashMap<>();
        for (Campaign m : ordered(members, root.getId())) {
            if (!m.isInherited()) {
                continue;
            }
            List<String> r = m == c ? List.of() : reviewReasons(m, byId, plan);
            reasons.put(m, r);
            if (!r.isEmpty() && !m.isNeedsReview()) {
                affected.add(m.getName());
            }
        }
        if (!affected.isEmpty() && !confirmAffected) {
            String names = String.join(", ", affected);
            throw UniCampaignException.withKey(ErrorCode.CHAIN_AFFECTED, ErrorCode.CHAIN_AFFECTED.messageKey(),
                    "Thay đổi này làm các chiến dịch sau không còn hợp lệ: " + names + ". Nếu vẫn lưu, các chiến dịch này "
                            + "được đánh dấu Cần sửa và phải sửa trước khi gửi duyệt.", names);
        }
        reasons.forEach((m, r) -> {
            m.setNeedsReview(!r.isEmpty());
            m.setNeedsReviewReasons(r.isEmpty() ? null : r);
        });
        if (!affected.isEmpty()) {
            log.info("[CHAIN] lưu {} gắn nhãn Cần sửa cho: {}", c.getCode(), affected);
        }
    }

    /**
     * Lỗi gửi duyệt riêng của chuỗi cho {@code m} (ngoài kiểm tra như chiến dịch thường): gốc đủ điều kiện làm gốc và có
     * ngày kết thúc; chiến dịch kế thừa có đối tượng, lịch đủ và hợp lệ, không mang nhãn Cần sửa.
     */
    static List<FieldViolation> submitErrors(Campaign m, Map<Long, Campaign> byId, Plan plan) {
        List<FieldViolation> out = new ArrayList<>();
        if (!m.isInherited()) {
            if (!sourceShape(m)) {
                out.add(new FieldViolation("schedule", "error.validation.chainRootShape",
                        "Chiến dịch gốc phải chạy theo danh sách cố định, mục tiêu tự động và chạy một lần hoặc theo chu kỳ "
                                + "tuần / tháng"));
            }
            if (m.getEndAt() == null) {
                out.add(new FieldViolation("schedule.endAt", "error.validation.endRequired", "Chưa chọn thời gian kết thúc"));
            }
            return out;
        }
        if (m.getInheritType() == null) {
            out.add(new FieldViolation("inheritType", "error.validation.inheritType", "Chưa chọn đối tượng kế thừa"));
        }
        if (m.isNeedsReview() || !reviewReasons(m, byId, plan).isEmpty()) {
            out.add(new FieldViolation("needsReview", "error.validation.chainNeedsReview",
                    "Chiến dịch cần sửa do chiến dịch nguồn đã thay đổi"));
        }
        RunError e = scheduleError(m, byId, plan);
        if (e == RunError.INCOMPLETE) {
            out.add(scheduleViolation(e, plan));
        }
        return out;
    }

    /**
     * Mọi chiến dịch có cùng gốc và truy ngược nguồn về đúng gốc (mục 5.8). Sai lệch là lỗi dữ liệu: chặn gửi duyệt.
     */
    static boolean consistent(List<Campaign> members, Campaign root) {
        Map<Long, Campaign> byId = members.stream().collect(Collectors.toMap(Campaign::getId, m -> m));
        for (Campaign m : members) {
            if (!Objects.equals(m.getRootCampaignId(), root.getId())) {
                return false;
            }
            Campaign cur = m;
            int guard = 0;
            while (cur.isInherited()) {
                cur = byId.get(cur.getParentCampaignId());
                if (cur == null || guard++ > members.size()) {
                    return false;
                }
            }
            if (!cur.getId().equals(root.getId())) {
                return false;
            }
        }
        return true;
    }

    // ───────────── lịch dự kiến ─────────────

    /**
     * Lần chạy dự kiến đầu tiên của mỗi chiến dịch kế thừa trong chuỗi (lần hợp lệ, không bị bỏ qua, sau {@code now};
     * không có thì lần hợp lệ đầu tiên) — cột Bắt đầu ở Chi tiết nhóm. Không có lần nào → không có trong map.
     */
    public static Map<Long, Instant> firstRuns(List<Campaign> members, Campaign root, Instant now) {
        Map<Long, Campaign> byId = members.stream().collect(Collectors.toMap(Campaign::getId, m -> m, (a, b) -> a));
        Plan plan = ChainSchedule.plan(root, now);
        Map<Long, Instant> out = new HashMap<>();
        for (Campaign m : members) {
            if (!m.isInherited() || ChainSchedule.inputError(m.getSchedule(), plan.kind()) != null) {
                continue;
            }
            Instant first = null;
            Instant future = null;
            for (Run r : ChainSchedule.runs(plan, schedulePath(m, byId))) {
                if (r.ok() && !r.skipped() && r.at() != null) {
                    first = first == null ? r.at() : first;
                    if (future == null && r.at().isAfter(now)) {
                        future = r.at();
                    }
                }
            }
            Instant pick = future != null ? future : first;
            if (pick != null) {
                out.put(m.getId(), pick);
            }
        }
        return out;
    }

    /**
     * Chiến dịch kế thừa không còn lần chạy khả thi sau {@code now} trước ngày kết thúc của gốc — cảnh báo ở màn duyệt
     * gói (mục 11.1, TC-33). Lịch tính lại theo thời điểm duyệt (gốc Ngay bây giờ chưa duyệt: lấy {@code now}).
     */
    static List<Campaign> infeasible(List<Campaign> members, Campaign root, Instant now) {
        Map<Long, Instant> first = firstRuns(members, root, now);
        return members.stream().filter(Campaign::isInherited)
                .filter(m -> first.get(m.getId()) == null || !first.get(m.getId()).isAfter(now))
                .toList();
    }

    /** Kết quả xem trước lịch ở bước 4 (mục 7.4). */
    public record Preview(Campaign root, PeriodKind kind, boolean tentative, boolean once, Instant rootEnd,
                          List<Run> runs, RunError error, List<DayOption> dayOptions) {
    }

    /**
     * Xem trước lịch tương đối {@code schedule} của một chiến dịch kế thừa nguồn {@code parentId}: các kỳ sắp tới (tối đa
     * {@code maxPeriods}), lỗi đầu tiên ở mọi kỳ, và lưới lựa chọn ngày (mỗi ô quy ra ngày thực ở kỳ đầu, khoá ô không
     * hợp lệ — SC-01, SC-02).
     */
    @Transactional(readOnly = true)
    public Preview preview(long workspaceId, long parentId, CampaignSchedule schedule, int maxPeriods, Instant now) {
        Campaign parent = repo.findInWorkspace(parentId, workspaceId).orElseThrow(() -> UniCampaignException.notFound(
                "error.notFound.campaign", "Không tìm thấy chiến dịch id=" + parentId, parentId));
        List<Campaign> members = parent.inChain() ? repo.findChain(parent.getRootCampaignId()) : List.of(parent);
        Map<Long, Campaign> byId = members.stream().collect(Collectors.toMap(Campaign::getId, m -> m));
        Campaign root = parent.inChain() ? byId.getOrDefault(parent.getRootCampaignId(), parent) : parent;
        Plan plan = ChainSchedule.plan(root, now);
        List<CampaignSchedule> ancestors = parent.isInherited() ? schedulePath(parent, byId) : List.of();
        List<CampaignSchedule> path = new ArrayList<>(ancestors);
        path.add(schedule);
        RunError error = ChainSchedule.firstError(plan, path);
        List<Run> runs = ChainSchedule.inputError(schedule, plan.kind()) == null ? ChainSchedule.runs(plan, path) : List.of();
        String time = schedule == null || schedule.relative() == null ? null : schedule.relative().runTime();
        List<DayOption> days = ChainSchedule.dayOptions(plan, ancestors, time);
        return new Preview(root, plan.kind(), plan.tentative(), plan.once(), plan.rootEnd(),
                runs.subList(0, Math.min(runs.size(), maxPeriods)), error, days);
    }
}
