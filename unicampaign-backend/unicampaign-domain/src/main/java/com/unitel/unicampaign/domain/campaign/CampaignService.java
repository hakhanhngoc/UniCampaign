package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuoteItem;
import com.unitel.unicampaign.domain.pricing.PriceQuoteService;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Chiến dịch + nhóm + phê duyệt. Quy tắc trạng thái giữ đúng như mock FE đã dùng:
 * <ul>
 *   <li>sửa / gửi duyệt: DRAFT, REJECTED — ngược lại 409 CAMPAIGN_LOCKED / INVALID_TRANSITION;</li>
 *   <li>duyệt: PENDING_APPROVAL → RUNNING (chạy ngay / đã tới giờ) hoặc SCHEDULED; từ chối cần lý do;</li>
 *   <li>pause RUNNING→PAUSED, resume PAUSED→RUNNING, cancel PENDING_APPROVAL/SCHEDULED/RUNNING/PAUSED→CANCELLED;</li>
 *   <li>xoá: DRAFT, REJECTED, CANCELLED; nhân bản: mọi trạng thái → bản DRAFT mới.</li>
 * </ul>
 * Chưa có engine gửi tin (đợt 3): RUNNING chỉ là trạng thái logic, số liệu gửi = 0.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignService {

    public static final String SYSTEM_ACTOR = "system";
    static final long TEST_MODE_LIMIT = 1000;
    static final int MAX_TEST_ISDNS = 20;
    static final Set<CampaignStatus> EDITABLE = EnumSet.of(CampaignStatus.DRAFT, CampaignStatus.REJECTED);
    static final Set<CampaignStatus> DELETABLE = EnumSet.of(CampaignStatus.DRAFT, CampaignStatus.REJECTED, CampaignStatus.CANCELLED);
    static final Set<CampaignStatus> CANCELLABLE = EnumSet.of(CampaignStatus.PENDING_APPROVAL, CampaignStatus.SCHEDULED,
            CampaignStatus.RUNNING, CampaignStatus.PAUSED);

    private final CampaignRepository repo;
    private final CampaignGroupRepository groupRepo;
    private final SegmentRepository segmentRepo;
    private final PriceQuoteService priceQuotes;

    public record GroupView(CampaignGroup group, long campaignCount, long runningCount) {
    }

    public record TestSendResult(String isdn, String channel, String status, String detail) {
    }

    // ───────────── đọc ─────────────

    @Transactional(readOnly = true)
    public Page<Campaign> search(long workspaceId, String query, CampaignStatus status, CampaignMode mode, Long groupId,
                                 Pageable pageable) {
        return repo.search(workspaceId, status, mode, groupId, Texts.likePattern(query), pageable);
    }

    @Transactional(readOnly = true)
    public Page<Campaign> pendingApprovals(long workspaceId, String query, CampaignMode mode, Pageable pageable) {
        return search(workspaceId, query, CampaignStatus.PENDING_APPROVAL, mode, null, pageable);
    }

    @Transactional(readOnly = true)
    public Campaign get(long workspaceId, long id) {
        return repo.findInWorkspace(id, workspaceId).orElseThrow(() -> UniCampaignException.notFound(
                "error.notFound.campaign", "Không tìm thấy chiến dịch id=" + id, id));
    }

    // ───────────── tạo / sửa ─────────────

    @Transactional
    public Campaign create(long workspaceId, CampaignCommand cmd, boolean submit, String actor) {
        Campaign c = new Campaign();
        c.setWorkspaceId(workspaceId);
        c.setCode(String.format("CP%05d", repo.nextCodeNumber()));
        c.setStatus(CampaignStatus.DRAFT);
        c.setCreatedAt(Instant.now());
        c.setCreatedBy(actor);
        apply(c, cmd, workspaceId);
        c.addHistory(actor, "CREATE", null);
        if (submit) {
            doSubmit(c, actor);
        }
        Campaign saved = repo.save(c);
        log.info("[CAMPAIGN] {} tạo {} '{}' ({})", actor, saved.getCode(), saved.getName(), saved.getStatus());
        return saved;
    }

    @Transactional
    public Campaign update(long workspaceId, long id, CampaignCommand cmd, boolean submit, String actor) {
        Campaign c = get(workspaceId, id);
        if (!EDITABLE.contains(c.getStatus())) {
            throw new UniCampaignException(ErrorCode.CAMPAIGN_LOCKED, "Chỉ sửa được chiến dịch Nháp hoặc Bị từ chối");
        }
        apply(c, cmd, workspaceId);
        touch(c, actor);
        if (submit) {
            doSubmit(c, actor);
        }
        return c;
    }

    // ───────────── chuyển trạng thái ─────────────

    @Transactional
    public Campaign submit(long workspaceId, long id, String actor) {
        Campaign c = get(workspaceId, id);
        requireStatus(c, EDITABLE);
        doSubmit(c, actor);
        touch(c, actor);
        return c;
    }

    @Transactional
    public Campaign approve(long workspaceId, long id, String actor) {
        Campaign c = get(workspaceId, id);
        requireStatus(c, EnumSet.of(CampaignStatus.PENDING_APPROVAL));
        Instant now = Instant.now();
        boolean startsNow = c.getSchedule() == null || c.getSchedule().type() == ScheduleType.NOW
                || c.getStartAt() == null || !c.getStartAt().isAfter(now);
        c.setStatus(startsNow ? CampaignStatus.RUNNING : CampaignStatus.SCHEDULED);
        c.setRejectReason(null);
        c.addHistory(actor, "APPROVE", null);
        touch(c, actor);
        log.info("[CAMPAIGN] {} duyệt {} → {}", actor, c.getCode(), c.getStatus());
        return c;
    }

    @Transactional
    public Campaign reject(long workspaceId, long id, String reason, String actor) {
        String r = Texts.trimToNull(reason);
        if (r == null) {
            throw UniCampaignException.validation(List.of(new FieldViolation("reason", "error.validation.rejectReason",
                    "Vui lòng nhập lý do từ chối")));
        }
        Campaign c = get(workspaceId, id);
        requireStatus(c, EnumSet.of(CampaignStatus.PENDING_APPROVAL));
        c.setStatus(CampaignStatus.REJECTED);
        c.setRejectReason(r.length() > 1000 ? r.substring(0, 1000) : r);
        c.addHistory(actor, "REJECT", c.getRejectReason());
        touch(c, actor);
        log.info("[CAMPAIGN] {} từ chối {}", actor, c.getCode());
        return c;
    }

    @Transactional
    public Campaign pause(long workspaceId, long id, String actor) {
        return move(workspaceId, id, EnumSet.of(CampaignStatus.RUNNING), CampaignStatus.PAUSED, "PAUSE", actor);
    }

    @Transactional
    public Campaign resume(long workspaceId, long id, String actor) {
        return move(workspaceId, id, EnumSet.of(CampaignStatus.PAUSED), CampaignStatus.RUNNING, "RESUME", actor);
    }

    @Transactional
    public Campaign cancel(long workspaceId, long id, String actor) {
        return move(workspaceId, id, CANCELLABLE, CampaignStatus.CANCELLED, "CANCEL", actor);
    }

    @Transactional
    public Campaign duplicate(long workspaceId, long id, String actor) {
        Campaign src = get(workspaceId, id);
        Campaign c = new Campaign();
        c.setWorkspaceId(workspaceId);
        c.setCode(String.format("CP%05d", repo.nextCodeNumber()));
        String name = src.getName() + " (bản sao)";
        c.setName(name.length() > 255 ? name.substring(0, 255) : name);
        c.setDescription(src.getDescription());
        c.setMode(src.getMode());
        c.setType(src.getType());
        c.setStatus(CampaignStatus.DRAFT);
        c.setGroup(src.getGroup());
        c.setSegment(src.getSegment());
        c.setChannels(new ArrayList<>(src.getChannels()));
        c.setLanguage(src.getLanguage());
        c.setTestIsdns(new ArrayList<>(src.getTestIsdns()));
        c.setActionGroups(new ArrayList<>(src.getActionGroups()));
        c.setSchedule(src.getSchedule());
        c.setGoal(src.getGoal());
        c.setStartAt(src.getStartAt());
        c.setEndAt(src.getEndAt());
        c.setBudgetExpected(src.getBudgetExpected());
        c.setBudgetMax(src.getBudgetMax());
        c.setCreatedAt(Instant.now());
        c.setCreatedBy(actor);
        recompute(c);                                         // tệp có thể đã đổi số lượng, bảng giá có thể đã đổi
        c.addHistory(actor, "CREATE", "Nhân bản từ " + src.getCode());
        Campaign saved = repo.save(c);
        log.info("[CAMPAIGN] {} nhân bản {} → {}", actor, src.getCode(), saved.getCode());
        return saved;
    }

    @Transactional
    public Campaign delete(long workspaceId, long id, String actor) {
        Campaign c = get(workspaceId, id);
        if (!DELETABLE.contains(c.getStatus())) {
            throw new UniCampaignException(ErrorCode.CAMPAIGN_LOCKED, "Chỉ xoá được chiến dịch Nháp, Bị từ chối hoặc Đã huỷ");
        }
        repo.delete(c);
        log.info("[CAMPAIGN] {} xoá {}", actor, c.getCode());
        return c;
    }

    /** SCHEDULED tới giờ → RUNNING; RUNNING/PAUSED hết hạn → COMPLETED. Gọi định kỳ bởi CampaignLifecycleJob. */
    @Transactional
    public int advanceByTime(Instant now) {
        int changed = 0;
        for (Campaign c : repo.findDueToStart(CampaignStatus.SCHEDULED, now)) {
            c.setStatus(CampaignStatus.RUNNING);
            c.addHistory(SYSTEM_ACTOR, "START", null);
            touch(c, SYSTEM_ACTOR);
            changed++;
        }
        for (Campaign c : repo.findDueToEnd(EnumSet.of(CampaignStatus.RUNNING, CampaignStatus.PAUSED), now)) {
            c.setStatus(CampaignStatus.COMPLETED);
            c.addHistory(SYSTEM_ACTOR, "COMPLETE", null);
            touch(c, SYSTEM_ACTOR);
            changed++;
        }
        if (changed > 0) {
            log.info("[CAMPAIGN] vòng đời theo giờ: {} chiến dịch đổi trạng thái", changed);
        }
        return changed;
    }

    // ───────────── nhóm ─────────────

    @Transactional(readOnly = true)
    public List<GroupView> groups(long workspaceId) {
        List<CampaignGroup> gs = groupRepo.findByWorkspaceIdOrderByCreatedAtAscIdAsc(workspaceId);
        Map<Long, long[]> counts = new HashMap<>();
        if (!gs.isEmpty()) {
            for (Object[] row : repo.countByGroups(gs.stream().map(CampaignGroup::getId).toList(), CampaignStatus.RUNNING)) {
                counts.put((Long) row[0], new long[]{((Number) row[1]).longValue(), row[2] == null ? 0 : ((Number) row[2]).longValue()});
            }
        }
        return gs.stream().map(g -> {
            long[] n = counts.getOrDefault(g.getId(), new long[]{0, 0});
            return new GroupView(g, n[0], n[1]);
        }).toList();
    }

    @Transactional
    public CampaignGroup createGroup(long workspaceId, String name, String actor) {
        String n = name == null ? "" : name.trim();
        if (groupRepo.existsName(workspaceId, n)) {
            throw new UniCampaignException(ErrorCode.GROUP_NAME_DUPLICATE, "Nhóm chiến dịch '" + n + "' đã tồn tại", n);
        }
        CampaignGroup g = new CampaignGroup();
        g.setWorkspaceId(workspaceId);
        g.setName(n);
        g.setCreatedAt(Instant.now());
        g.setCreatedBy(actor);
        return groupRepo.save(g);
    }

    // ───────────── bắn tin thử ─────────────

    /** Chưa có gateway (đợt 3): kiểm tra số, trả kết quả FAILED kèm lý do để người dùng biết tin chưa được gửi. */
    @Transactional(readOnly = true)
    public List<TestSendResult> testSend(long workspaceId, Long campaignId, List<String> isdns) {
        if (isdns == null || isdns.isEmpty() || isdns.size() > MAX_TEST_ISDNS) {
            throw UniCampaignException.validation(List.of(new FieldViolation("isdns", "error.validation.testIsdnCount",
                    "Cần 1–" + MAX_TEST_ISDNS + " số thuê bao", MAX_TEST_ISDNS)));
        }
        List<Channel> channels = campaignId == null ? List.of() : get(workspaceId, campaignId).getChannels();
        if (channels.isEmpty()) {
            channels = List.of(Channel.SMS);
        }
        List<TestSendResult> out = new ArrayList<>();
        for (String raw : isdns) {
            Optional<String> isdn = IsdnNormalizer.normalize(raw);
            for (Channel ch : channels) {
                out.add(isdn.isEmpty()
                        ? new TestSendResult(raw, ch.name(), "FAILED", "Số thuê bao không hợp lệ")
                        : new TestSendResult(isdn.get(), ch.name(), "FAILED",
                        "Chưa kết nối gateway " + ch.name() + " — tin thử chưa được gửi"));
            }
        }
        return out;
    }

    // ───────────── nội bộ ─────────────

    private Campaign move(long workspaceId, long id, Set<CampaignStatus> from, CampaignStatus to, String action, String actor) {
        Campaign c = get(workspaceId, id);
        requireStatus(c, from);
        c.setStatus(to);
        c.addHistory(actor, action, null);
        touch(c, actor);
        log.info("[CAMPAIGN] {} {} {} → {}", actor, action, c.getCode(), to);
        return c;
    }

    private static void requireStatus(Campaign c, Set<CampaignStatus> allowed) {
        if (!allowed.contains(c.getStatus())) {
            throw new UniCampaignException(ErrorCode.INVALID_TRANSITION,
                    "Không thể thực hiện thao tác ở trạng thái " + c.getStatus(), c.getStatus().name());
        }
    }

    private static void touch(Campaign c, String actor) {
        c.setUpdatedAt(Instant.now());
        c.setUpdatedBy(actor);
    }

    void doSubmit(Campaign c, String actor) {
        validateForSubmit(c);
        c.setStatus(CampaignStatus.PENDING_APPROVAL);
        c.setRejectReason(null);
        c.addHistory(actor, "SUBMIT", null);
    }

    /** Gửi duyệt cần: tệp READY, ít nhất một nhóm (không phải đối chứng) có hành động, tổng phân bổ 100%, lịch hợp lệ. */
    static void validateForSubmit(Campaign c) {
        List<FieldViolation> errors = new ArrayList<>();
        Segment s = c.getSegment();
        if (s == null) {
            errors.add(new FieldViolation("segmentId", "error.validation.campaignSegment", "Chưa chọn tệp khách hàng"));
        } else if (!s.isReady()) {
            errors.add(new FieldViolation("segmentId", "error.validation.segmentNotReady", "Tệp khách hàng chưa sẵn sàng"));
        }
        List<ActionGroup> groups = c.getActionGroups();
        boolean hasAction = groups.stream().anyMatch(g -> g != null && !g.isControl() && g.actions() != null && !g.actions().isEmpty());
        if (!hasAction) {
            errors.add(new FieldViolation("actionGroups", "error.validation.campaignNoAction",
                    "Cần ít nhất một nhóm có hành động"));
        }
        int sum = groups.stream().filter(g -> g != null).mapToInt(ActionGroup::allocationPercent).sum();
        if (!groups.isEmpty() && sum != 100) {
            errors.add(new FieldViolation("actionGroups", "error.validation.allocationSum",
                    "Tổng tỉ lệ phân bổ các nhóm phải bằng 100% (hiện " + sum + "%)", sum));
        }
        CampaignSchedule sch = c.getSchedule();
        if (sch != null && sch.type() != ScheduleType.NOW && c.getStartAt() == null) {
            errors.add(new FieldViolation("schedule.startAt", "error.validation.startRequired", "Chưa chọn thời gian bắt đầu"));
        }
        if (c.getStartAt() != null && c.getEndAt() != null && !c.getEndAt().isAfter(c.getStartAt())) {
            errors.add(new FieldViolation("schedule.endAt", "error.validation.endBeforeStart",
                    "Thời gian kết thúc phải sau thời gian bắt đầu"));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
    }

    private void apply(Campaign c, CampaignCommand cmd, long workspaceId) {
        List<FieldViolation> errors = new ArrayList<>();
        String name = Texts.trimToNull(cmd.name());
        if (name == null) {
            errors.add(new FieldViolation("name", "error.validation.required", "Không được để trống"));
        }
        List<String> isdns = new ArrayList<>();
        List<String> raw = cmd.testIsdns() == null ? List.of() : cmd.testIsdns();
        for (int i = 0; i < raw.size(); i++) {
            Optional<String> n = IsdnNormalizer.normalize(raw.get(i));
            if (n.isEmpty()) {
                errors.add(new FieldViolation("testIsdns[" + i + "]", "error.validation.isdn",
                        "Số thuê bao không hợp lệ: " + raw.get(i), String.valueOf(raw.get(i))));
            } else if (!isdns.contains(n.get())) {
                isdns.add(n.get());
            }
        }
        CampaignSchedule schedule = cmd.schedule() == null
                ? new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null) : cmd.schedule();
        Instant startAt = parseTime(firstNonBlank(schedule.startAt(), cmd.startAt()), "schedule.startAt", errors);
        Instant endAt = parseTime(firstNonBlank(schedule.endAt(), cmd.endAt()), "schedule.endAt", errors);
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        c.setName(name.length() > 255 ? name.substring(0, 255) : name);
        String desc = Texts.trimToNull(cmd.description());
        c.setDescription(desc != null && desc.length() > 2000 ? desc.substring(0, 2000) : desc);
        c.setMode(cmd.mode() == null ? CampaignMode.OFFICIAL : cmd.mode());
        c.setType(cmd.type() == null ? CampaignType.STATIC : cmd.type());
        c.setGroup(cmd.groupId() == null ? null : groupRepo.findByIdAndWorkspaceId(cmd.groupId(), workspaceId)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.campaignGroup",
                        "Không tìm thấy nhóm chiến dịch id=" + cmd.groupId(), cmd.groupId())));
        c.setSegment(cmd.segmentId() == null ? null : segmentRepo.findByIdAndWorkspaceId(cmd.segmentId(), workspaceId)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.segment",
                        "Không tìm thấy tệp khách hàng id=" + cmd.segmentId(), cmd.segmentId())));
        List<ActionGroup> groups = cmd.actionGroups() == null ? List.of() : cmd.actionGroups().stream().filter(g -> g != null).toList();
        c.setActionGroups(new ArrayList<>(groups));
        c.setChannels(channelsOf(cmd.channels(), groups));
        c.setLanguage(cmd.language() == null ? Language.LO : cmd.language());
        c.setTestIsdns(isdns);
        c.setSchedule(schedule);
        c.setGoal(cmd.goal() == null ? new CampaignGoal(GoalMode.NONE, null, 7, false, null) : cmd.goal());
        c.setStartAt(startAt);
        c.setEndAt(endAt);
        c.setBudgetExpected(cmd.budgetExpected());
        c.setBudgetMax(cmd.budgetMax());
        recompute(c);
    }

    /** targetCount theo tệp (TEST: tối đa {@value #TEST_MODE_LIMIT}); chi phí theo bảng giá LOCKED hiện hành. */
    private void recompute(Campaign c) {
        long total = c.getSegment() == null ? 0 : c.getSegment().getTotalUsers();
        c.setTargetCount(c.getMode() == CampaignMode.TEST ? Math.min(total, TEST_MODE_LIMIT) : total);
        c.setExpectedCost(CampaignCostCalculator.expectedCost(c.getTargetCount(), c.getActionGroups(), unitPrices()));
    }

    private Map<ActionType, BigDecimal> unitPrices() {
        Map<ActionType, BigDecimal> m = new EnumMap<>(ActionType.class);
        priceQuotes.active().ifPresent(q -> {
            for (PriceQuoteItem it : q.getItems()) {
                m.put(it.getActionType(), it.getUnitPrice());
            }
        });
        return m;
    }

    /** Kênh FE gửi; thiếu thì suy từ các bước NOTIFICATION_* (giữ thứ tự xuất hiện, không trùng). */
    static List<Channel> channelsOf(List<Channel> given, List<ActionGroup> groups) {
        Set<Channel> out = new LinkedHashSet<>();
        if (given != null) {
            given.stream().filter(ch -> ch != null).forEach(out::add);
        }
        if (out.isEmpty()) {
            for (ActionGroup g : groups) {
                if (g.actions() == null) {
                    continue;
                }
                for (CampaignAction a : g.actions()) {
                    if (a == null || a.type() == null) {
                        continue;
                    }
                    switch (a.type()) {
                        case NOTIFICATION_SMS -> out.add(Channel.SMS);
                        case NOTIFICATION_EMAIL -> out.add(Channel.EMAIL);
                        case NOTIFICATION_WHATSAPP -> out.add(Channel.WHATSAPP);
                        case NOTIFICATION_USSD -> out.add(Channel.USSD);
                        default -> {
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out);
    }

    private static String firstNonBlank(String a, String b) {
        return Texts.trimToNull(a) != null ? a.trim() : Texts.trimToNull(b);
    }

    /** ISO-8601 có múi giờ (FE gửi toISOString / có offset). */
    private static Instant parseTime(String v, String field, List<FieldViolation> errors) {
        if (v == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return Instant.parse(v);
            } catch (DateTimeParseException e2) {
                errors.add(new FieldViolation(field, "error.validation.dateTime", "Thời gian không hợp lệ: " + v, v));
                return null;
            }
        }
    }
}
