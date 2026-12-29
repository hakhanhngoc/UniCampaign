package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignChainService.Phase;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.InheritType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.MonthMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import com.unitel.unicampaign.domain.campaign.CampaignJson.WhatsAppMessage;
import com.unitel.unicampaign.domain.charging.CggwGift;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.notification.CampaignNotice;
import com.unitel.unicampaign.domain.notification.NotificationType;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuoteItem;
import com.unitel.unicampaign.domain.pricing.PriceQuoteService;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentRepository;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder;
import com.unitel.unicampaign.domain.settings.SenderNumber;
import com.unitel.unicampaign.domain.settings.SenderNumberRepository;
import com.unitel.unicampaign.domain.settings.GoalCategory;
import com.unitel.unicampaign.domain.settings.GoalCategoryService;
import com.unitel.unicampaign.domain.settings.NotificationSettingService;
import com.unitel.unicampaign.domain.settings.TestWhitelistService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Chiến dịch + nhóm + phê duyệt. Quy tắc trạng thái giữ đúng như mock FE đã dùng:
 * <ul>
 *   <li>sửa / gửi duyệt: DRAFT, REJECTED — ngược lại 409 CAMPAIGN_LOCKED / INVALID_TRANSITION;</li>
 *   <li>duyệt: PENDING_APPROVAL → RUNNING (chạy ngay / đã tới giờ) hoặc SCHEDULED; từ chối cần lý do;</li>
 *   <li>pause RUNNING→PAUSED, resume PAUSED→RUNNING, cancel PENDING_APPROVAL/SCHEDULED/RUNNING/PAUSED→CANCELLED;</li>
 *   <li>xoá: DRAFT, REJECTED, CANCELLED; nhân bản: mọi trạng thái → bản DRAFT mới.</li>
 *   <li>tên không trùng trong workspace (không phân biệt hoa thường) → 409 CAMPAIGN_NAME_DUPLICATE (QA DEV-004);</li>
 *   <li>người tạo không tự duyệt / từ chối chiến dịch của mình, trừ SUPER_ADMIN → 403 SELF_APPROVAL_FORBIDDEN
 *       (QA DEV-010, quyết định PO 28/11/2026).</li>
 * </ul>
 * Chuỗi kế thừa ({@link CampaignChainService}): gửi duyệt / duyệt / từ chối cả gói, tạm dừng / tiếp tục / dừng / nhân bản
 * chuỗi chỉ ở gốc; gọi các thao tác đơn lẻ trên chiến dịch thuộc chuỗi thì được chuyển sang thao tác chuỗi hoặc bị chặn
 * 409 CHAIN_LOCKED (đặc tả mục 11.4).
 * <p>
 * Gửi tin: {@link CampaignDispatcher} (bản đầu chỉ SMS) lập danh sách khi chiến dịch STATIC vào RUNNING và chỉ gửi khi
 * chiến dịch đang RUNNING (tạm dừng thì tin chờ, kết thúc / huỷ thì tin chờ bị bỏ qua).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignService {

    public static final String SYSTEM_ACTOR = "system";
    /** Ghi chú lịch sử khi job tự huỷ chiến dịch chờ duyệt đã hết hạn chạy. */
    static final String EXPIRED_NOTE = "Hết thời gian chạy khi chưa được duyệt";
    static final int MAX_NAME = 255;
    /** Tên tối thiểu để lưu nháp (user 2026-12-22): nháp chỉ cần tên, các bước khác kiểm khi gửi duyệt. */
    static final int MIN_NAME = 3;
    /** Số Chiến dịch loại trừ tối đa của một chiến dịch (SRS BR-06.11 không nêu — tạm 20 như số điều kiện). */
    public static final int MAX_EXCLUDED_CAMPAIGNS = 20;
    static final int MAX_TEST_ISDNS = 20;
    /** Loại hành động cộng quà có hạn dùng (CGGW AddDays). */
    public static final Set<ActionType> VALIDITY_TYPES =
            EnumSet.of(ActionType.ADD_DATA, ActionType.ADD_SMS, ActionType.ADD_CALL_MINUTES, ActionType.ADD_PROMOTION);
    /** Trần hạn dùng — trùng trần AddDays của cộng thử CGGW. */
    static final int MAX_VALIDITY_DAYS = 3650;
    /** Trần số điều kiện mỗi danh sách (điều kiện gửi một bước / điều kiện đạt) — như tệp QUERY. */
    static final int MAX_JOURNEY_CONDITIONS = 20;
    /** Lịch lặp (SRS 3.2.5.3): trần số khung thời gian, trần "mỗi n ngày / tuần / tháng", trần số lần lặp mỗi khung. */
    static final int MAX_SCHEDULE_FRAMES = 10;
    static final int MAX_FRAME_EVERY = 99;
    static final int MAX_FRAME_RUNS = 1000;
    private static final Pattern HH_MM = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    static final Set<CampaignStatus> EDITABLE = EnumSet.of(CampaignStatus.DRAFT, CampaignStatus.REJECTED);
    /** Chưa kết thúc / huỷ — còn chạy được nên chặn xoá đầu số đang dùng (kể cả Nháp, Bị từ chối). */
    static final Set<CampaignStatus> NOT_FINISHED = EnumSet.complementOf(EnumSet.of(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED));
    static final Set<CampaignStatus> DELETABLE = EnumSet.of(CampaignStatus.DRAFT, CampaignStatus.REJECTED, CampaignStatus.CANCELLED);
    static final Set<CampaignStatus> CANCELLABLE = EnumSet.of(CampaignStatus.PENDING_APPROVAL, CampaignStatus.SCHEDULED,
            CampaignStatus.RUNNING, CampaignStatus.PAUSED);

    private final CampaignRepository repo;
    private final CampaignGroupRepository groupRepo;
    private final SegmentRepository segmentRepo;
    private final PriceQuoteService priceQuotes;
    private final SenderNumberRepository senderRepo;
    private final TestWhitelistService whitelist;
    private final ApplicationEventPublisher events;
    private final GoalCategoryService goalCategories;
    /** Trần {@code testLimit} của chiến dịch Thử nghiệm: cấu hình hệ thống (V27), không còn gán cứng 1000. */
    private final NotificationSettingService settings;
    private final CampaignChainService chains;

    /** Ghi chú lịch sử khi chiến dịch kế thừa hết hạn mà bộ máy chạy chuỗi chưa có (P11). */
    static final String CHAIN_ENGINE_NOTE = "Hết thời gian chạy của chuỗi (bộ máy chạy chiến dịch kế thừa chưa hoạt động)";

    public record TestSendResult(String isdn, String channel, String status, String detail) {
    }

    // ───────────── đọc ─────────────

    @Transactional(readOnly = true)
    public Page<Campaign> search(long workspaceId, String query, Collection<CampaignStatus> statuses, CampaignMode mode,
                                 Long groupId, boolean ungrouped, Pageable pageable) {
        boolean all = statuses == null || statuses.isEmpty();
        return repo.search(workspaceId, all, all ? List.of(CampaignStatus.DRAFT) : statuses, mode, groupId, ungrouped,
                Texts.foldLikePattern(query), pageable);
    }

    @Transactional(readOnly = true)
    public Page<Campaign> pendingApprovals(long workspaceId, String query, CampaignMode mode, Pageable pageable) {
        return search(workspaceId, query, List.of(CampaignStatus.PENDING_APPROVAL), mode, null, false, pageable);
    }

    @Transactional(readOnly = true)
    public Campaign get(long workspaceId, long id) {
        return repo.findInWorkspace(id, workspaceId).orElseThrow(() -> UniCampaignException.notFound(
                "error.notFound.campaign", "Không tìm thấy chiến dịch id=" + id, id));
    }

    /** Chiến dịch {@code id} của workspace nếu còn (nguồn / gốc gắn kèm chi tiết chiến dịch kế thừa). */
    @Transactional(readOnly = true)
    public Optional<Campaign> find(long workspaceId, Long id) {
        return id == null ? Optional.empty() : repo.findInWorkspace(id, workspaceId);
    }

    /**
     * Ứng viên "Chiến dịch loại trừ" (SRS UC-06 trường 8, BR-06.11): chiến dịch Đang chạy của mọi workspace, tìm theo tên /
     * mã, trừ chiến dịch đang sửa ({@code excludeId}), mới bắt đầu trước, tối đa {@code limit}.
     */
    @Transactional(readOnly = true)
    public List<CampaignRef> exclusionCandidates(String query, Long excludeId, int limit) {
        return repo.findRefsByStatus(CampaignStatus.RUNNING, excludeId, Texts.likePattern(query), PageRequest.of(0, limit));
    }

    /** Chiến dịch loại trừ của {@code c} theo thứ tự đã chọn (kèm workspace, trạng thái hiện tại). */
    @Transactional(readOnly = true)
    public List<CampaignRef> excludedCampaigns(Campaign c) {
        List<Long> ids = c.getExcludeCampaignIds();
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Map<Long, CampaignRef> byId = new HashMap<>();
        repo.findRefs(ids).forEach(r -> byId.put(r.id(), r));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /** Mục tiêu chuẩn đã gắn với {@code c} (kể cả danh mục nay đã tắt); rỗng nếu chưa chọn. */
    @Transactional(readOnly = true)
    public Optional<GoalCategory> goalCategoryOf(Campaign c) {
        return c.getGoal() == null ? Optional.empty() : goalCategories.find(c.getGoal().categoryId());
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
        Campaign source = apply(c, cmd, workspaceId);
        c.addHistory(actor, "CREATE", source == null ? null : "Kế thừa từ " + source.getCode());
        Campaign saved = repo.save(c);
        if (source != null) {
            chains.attach(saved, source);
            chains.revalidate(saved, cmd.confirmAffected(), Instant.now());
        }
        if (submit) {
            submitAny(saved, actor);
        }
        log.info("[CAMPAIGN] {} tạo {} '{}' ({})", actor, saved.getCode(), saved.getName(), saved.getStatus());
        return saved;
    }

    /**
     * {@code ownOnly}: người gọi là Thành viên (MEMBER) — chỉ sửa chiến dịch do mình tạo ({@link #requireOwner}).
     * Chiến dịch thuộc chuỗi (mục 11.2): sửa được khi chuỗi Nháp / Bị từ chối / Đang chờ, đã duyệt → 409
     * CHAIN_LOCKED.approved (MSG-31). Chuỗi Đang chờ: lưu nháp rút cả chuỗi về Nháp (P-05), gửi duyệt thì gửi lại cả gói
     * và gắn nhãn "Đã cập nhật". Mọi lần lưu kiểm tra lại các chiến dịch phía sau (mục 5.7, {@code confirmAffected}).
     */
    @Transactional
    public Campaign update(long workspaceId, long id, CampaignCommand cmd, boolean submit, String actor, boolean ownOnly) {
        Campaign c = get(workspaceId, id);
        requireOwner(c, actor, ownOnly);
        Phase phase = c.inChain() ? chains.phase(c.getRootCampaignId()) : null;
        if (phase == Phase.ACTIVE || phase == Phase.FINISHED) {
            throw chainApproved();
        }
        if (phase == null && !EDITABLE.contains(c.getStatus())) {
            throw new UniCampaignException(ErrorCode.CAMPAIGN_LOCKED, "Chỉ sửa được chiến dịch Nháp hoặc Bị từ chối");
        }
        if (phase == Phase.PENDING && cmd.parentCampaignId() != null
                && !cmd.parentCampaignId().equals(c.getParentCampaignId())) {
            throw UniCampaignException.validation(List.of(new FieldViolation("parentCampaignId",
                    "error.validation.chainSource", "Chiến dịch nguồn không còn hợp lệ. Vui lòng chọn lại.")));
        }
        Campaign source = apply(c, cmd, workspaceId);
        touch(c, actor);
        if (source != null) {
            chains.attach(c, source);
        }
        chains.revalidate(c, cmd.confirmAffected(), Instant.now());
        if (phase == Phase.PENDING && !submit) {
            withdrawChain(c.getRootCampaignId(), actor);
        }
        if (submit) {
            submitAny(c, actor);
            if (phase == Phase.PENDING) {
                c.setPackageUpdated(true);
            }
        }
        return c;
    }

    // ───────────── chuyển trạng thái ─────────────

    /** Chiến dịch thuộc chuỗi: gửi duyệt cả chuỗi (mục 11.1, P-01). */
    @Transactional
    public Campaign submit(long workspaceId, long id, String actor) {
        Campaign c = get(workspaceId, id);
        if (c.inChain()) {
            if (chains.phase(c.getRootCampaignId()) != Phase.EDITABLE) {
                throw new UniCampaignException(ErrorCode.INVALID_TRANSITION,
                        "Không thể thực hiện thao tác ở trạng thái " + c.getStatus(), c.getStatus().name());
            }
            submitChain(c.getRootCampaignId(), actor);
            return c;
        }
        requireStatus(c, EDITABLE);
        doSubmit(c, actor);
        touch(c, actor);
        return c;
    }

    /**
     * Thứ tự kiểm (QA DEV-010): tồn tại (404) → tự duyệt (403 SELF_APPROVAL_FORBIDDEN, trừ SUPER_ADMIN) → trạng thái
     * (409). Quyền CAMPAIGN_APPROVE đã kiểm ở controller.
     */
    // noRollbackFor: chiến dịch quá hạn được chuyển trạng thái ngay rồi mới báo 409 — phải commit thay đổi đó.
    // Mọi lỗi khác ném ra trước khi sửa bản ghi nên không commit gì thêm.
    @Transactional(noRollbackFor = UniCampaignException.class)
    public Campaign approve(long workspaceId, long id, String actor, boolean superAdmin) {
        Campaign c = get(workspaceId, id);
        requirePackageReview(c);
        requireNotSelfReview(c, actor, superAdmin);
        requireStatus(c, EnumSet.of(CampaignStatus.PENDING_APPROVAL));
        Instant now = Instant.now();
        if (isExpired(c, now)) {
            // SRS UniCampaign 2.4.2 / UC-09: quá endAt thì không cho duyệt và chuyển ngay sang Đã huỷ (không chờ job)
            cancelExpiredPending(c);
            throw UniCampaignException.withKey(ErrorCode.CAMPAIGN_LOCKED, "error.CAMPAIGN_LOCKED.expired",
                    "Chiến dịch đã quá thời gian kết thúc nên không thể duyệt; hệ thống đã chuyển sang Đã huỷ");
        }
        boolean startsNow = c.getSchedule() == null || c.getSchedule().type() == ScheduleType.NOW
                || c.getStartAt() == null || !c.getStartAt().isAfter(now);
        c.setStatus(startsNow ? CampaignStatus.RUNNING : CampaignStatus.SCHEDULED);
        c.setRejectReason(null);
        c.addHistory(actor, "APPROVE", null);
        touch(c, actor);
        notice(c, NotificationType.CAMPAIGN_APPROVED, actor, null);
        log.info("[CAMPAIGN] {} duyệt {} → {}", actor, c.getCode(), c.getStatus());
        return c;
    }

    /** Lý do bắt buộc (400) → tồn tại (404) → tự từ chối (403, trừ SUPER_ADMIN) → trạng thái (409). */
    @Transactional
    public Campaign reject(long workspaceId, long id, String reason, String actor, boolean superAdmin) {
        String r = Texts.trimToNull(reason);
        if (r == null) {
            throw UniCampaignException.validation(List.of(new FieldViolation("reason", "error.validation.rejectReason",
                    "Vui lòng nhập lý do từ chối")));
        }
        Campaign c = get(workspaceId, id);
        requirePackageReview(c);
        requireNotSelfReview(c, actor, superAdmin);
        requireStatus(c, EnumSet.of(CampaignStatus.PENDING_APPROVAL));
        c.setStatus(CampaignStatus.REJECTED);
        c.setRejectReason(r.length() > 1000 ? r.substring(0, 1000) : r);
        c.addHistory(actor, "REJECT", c.getRejectReason());
        touch(c, actor);
        notice(c, NotificationType.CAMPAIGN_REJECTED, actor, c.getRejectReason());
        log.info("[CAMPAIGN] {} từ chối {}", actor, c.getCode());
        return c;
    }

    /** Gốc của chuỗi → tạm dừng cả chuỗi (P-02); chiến dịch kế thừa → 409 CHAIN_LOCKED.rootOnly (MSG-30). */
    @Transactional
    public Campaign pause(long workspaceId, long id, String actor, boolean ownOnly) {
        Campaign c = get(workspaceId, id);
        if (c.inChain()) {
            requireChainRoot(c);
            requireOwner(c, actor, ownOnly);
            return pauseChain(c, actor);
        }
        return move(workspaceId, id, EnumSet.of(CampaignStatus.RUNNING), CampaignStatus.PAUSED, "PAUSE", actor, ownOnly);
    }

    @Transactional(noRollbackFor = UniCampaignException.class) // như approve: commit việc chuyển Hoàn thành
    public Campaign resume(long workspaceId, long id, String actor, boolean ownOnly) {
        Campaign c = get(workspaceId, id);
        if (c.inChain()) {
            requireChainRoot(c);
            requireOwner(c, actor, ownOnly);
            return resumeChain(c, actor);
        }
        requireOwner(c, actor, ownOnly);
        requireStatus(c, EnumSet.of(CampaignStatus.PAUSED));
        if (isExpired(c, Instant.now())) {
            // SRS UniCampaign 2.4.2 / UC-08: Tạm dừng đã hết lịch thì không cho Tiếp tục và chuyển ngay sang Hoàn thành
            completeEnded(c);
            throw UniCampaignException.withKey(ErrorCode.CAMPAIGN_LOCKED, "error.CAMPAIGN_LOCKED.resumeExpired",
                    "Chiến dịch đã hết lịch chạy nên không thể tiếp tục; hệ thống đã chuyển sang Hoàn thành");
        }
        return move(workspaceId, id, EnumSet.of(CampaignStatus.PAUSED), CampaignStatus.RUNNING, "RESUME", actor, ownOnly);
    }

    /** Gốc của chuỗi → dừng cả chuỗi (P-03, không hoàn tác); chiến dịch kế thừa → 409 CHAIN_LOCKED.rootOnly. */
    @Transactional
    public Campaign cancel(long workspaceId, long id, String actor, boolean ownOnly) {
        Campaign c = get(workspaceId, id);
        if (c.inChain()) {
            requireChainRoot(c);
            requireOwner(c, actor, ownOnly);
            return stopChain(c, actor);
        }
        return move(workspaceId, id, CANCELLABLE, CampaignStatus.CANCELLED, "CANCEL", actor, ownOnly);
    }

    /**
     * Nhân bản (mục 4.5, 11.3): gốc của chuỗi → nhân bản cả chuỗi (P-04); chiến dịch kế thừa của chuỗi chưa gửi duyệt →
     * bản sao cùng nguồn; chiến dịch kế thừa của chuỗi đã gửi duyệt → 409 CHAIN_LOCKED.cloneRoot.
     */
    @Transactional
    public Campaign duplicate(long workspaceId, long id, String actor) {
        Campaign src = get(workspaceId, id);
        if (src.isChainRoot()) {
            return cloneChain(src, actor);
        }
        if (src.isInherited() && chains.phase(src.getRootCampaignId()) != Phase.EDITABLE) {
            throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.cloneRoot",
                    "Chuỗi đã gửi duyệt: dùng Nhân bản chuỗi ở chiến dịch gốc.");
        }
        Campaign saved = repo.save(copyOf(src, workspaceId, actor, "Nhân bản từ " + src.getCode()));
        if (src.isInherited()) {
            saved.setParentCampaignId(src.getParentCampaignId());
            saved.setRootCampaignId(src.getRootCampaignId());
        }
        log.info("[CAMPAIGN] {} nhân bản {} → {}", actor, src.getCode(), saved.getCode());
        return saved;
    }

    /** Bản sao Nháp của {@code src} (chưa lưu, chưa gắn chuỗi): tên "(bản sao)", tính lại số KH, chi phí. */
    private Campaign copyOf(Campaign src, long workspaceId, String actor, String note) {
        Campaign c = new Campaign();
        c.setWorkspaceId(workspaceId);
        c.setCode(String.format("CP%05d", repo.nextCodeNumber()));
        c.setName(copyName(workspaceId, src.getName()));
        c.setDescription(src.getDescription());
        c.setMode(src.getMode());
        c.setType(src.getType());
        c.setTestLimit(src.getTestLimit());
        c.setEventTemplate(src.getEventTemplate());
        c.setStatus(CampaignStatus.DRAFT);
        c.setGroup(src.getGroup() != null && src.getGroup().isActive() ? src.getGroup() : null);
        c.setSegment(src.getSegment());
        c.setChannels(new ArrayList<>(src.getChannels()));
        c.setLanguage(src.getLanguage());
        c.setTestIsdns(new ArrayList<>(src.getTestIsdns()));
        c.setExcludeCampaignIds(new ArrayList<>(src.getExcludeCampaignIds()));
        c.setActionGroups(new ArrayList<>(src.getActionGroups()));
        c.setSchedule(src.getSchedule());
        c.setGoal(src.getGoal());
        c.setStartAt(src.getStartAt());
        c.setEndAt(src.getEndAt());
        c.setBudgetExpected(src.getBudgetExpected());
        c.setBudgetMax(src.getBudgetMax());
        c.setCreatedAt(Instant.now());
        c.setCreatedBy(actor);
        c.setInheritType(src.getInheritType());
        c.setNeedsReview(src.isNeedsReview());
        c.setNeedsReviewReasons(src.getNeedsReviewReasons() == null ? null : new ArrayList<>(src.getNeedsReviewReasons()));
        recompute(c);                                         // tệp có thể đã đổi số lượng, bảng giá có thể đã đổi
        c.addHistory(actor, "CREATE", note);
        return c;
    }

    /**
     * Chạy lại (SRS BR-08.8): lưu chiến dịch Nháp mới từ {@code src} — kế thừa hành động, nội dung, lịch, mục tiêu như
     * nhân bản, nhưng dùng tệp {@code segment} (thuê bao gửi lỗi), tên "(chạy lại)", không thuộc chuỗi, trỏ
     * {@code rerunOfId} về {@code src}. Chiến dịch Thử nghiệm: giới hạn khách = số thuê bao gửi lỗi (trong trần cấu
     * hình) để không lấy mẫu lại. Lịch sử của {@code src} ghi {@code RERUN}. Người gọi đã kiểm điều kiện.
     */
    Campaign saveRerun(Campaign src, Segment segment, long failed, String actor) {
        Campaign c = copyOf(src, src.getWorkspaceId(), actor,
                "Chạy lại cho " + failed + " thuê bao gửi lỗi của " + src.getCode());
        c.setName(suffixedName(src.getWorkspaceId(), src.getName(), "chạy lại"));
        c.setSegment(segment);
        c.setRerunOfId(src.getId());
        c.setInheritType(null);
        c.setNeedsReview(false);
        c.setNeedsReviewReasons(null);
        if (c.getMode() == CampaignMode.TEST) {
            c.setTestLimit((int) Math.max(1, Math.min(failed, settings.testModeMaxCustomers())));
        }
        recompute(c);
        Campaign saved = repo.save(c);
        src.addHistory(actor, RERUN, "Tạo chiến dịch chạy lại " + saved.getCode() + " cho " + failed + " thuê bao gửi lỗi");
        log.info("[CAMPAIGN] {} chạy lại {} → {} ({} thuê bao gửi lỗi)", actor, src.getCode(), saved.getCode(), failed);
        return saved;
    }

    /** Hành động lịch sử "Chạy lại" trên chiến dịch gốc. */
    public static final String RERUN = "RERUN";

    /** Trạng thái cho phép Chạy lại (BR-08.8): đã kết thúc. */
    public static final Set<CampaignStatus> RERUNNABLE = EnumSet.of(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED);

    /**
     * Chỉ xoá chiến dịch chưa từng chạy: Nháp / Bị từ chối / Đã huỷ khi chưa chạy lần nào (huỷ lúc chờ duyệt hoặc mới
     * lên lịch). Chiến dịch đã chạy rồi bị huỷ thì giữ lại (yêu cầu bổ sung 18/12/2026, mục 2).
     */
    public static boolean deletable(Campaign c) {
        return DELETABLE.contains(c.getStatus()) && !CampaignRunState.hasEverRun(c);
    }

    /**
     * Chiến dịch thuộc chuỗi (mục 5.6, 11.2): chỉ xoá chiến dịch không có chiến dịch kế thừa phía sau (409
     * CHAIN_LOCKED.hasChildren — MSG-32), khi chuỗi chưa gửi duyệt hoặc đã kết thúc. Xoá con cuối cùng thì gốc về độc lập.
     */
    @Transactional
    public Campaign delete(long workspaceId, long id, String actor) {
        Campaign c = get(workspaceId, id);
        if (c.inChain()) {
            if (repo.existsByParentCampaignId(c.getId())) {
                throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.hasChildren",
                        "Không thể xoá chiến dịch đang có chiến dịch kế thừa. Vui lòng xoá các chiến dịch kế thừa trước.");
            }
            Phase phase = chains.phase(c.getRootCampaignId());
            if (phase == Phase.PENDING) {
                throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.pending",
                        "Chuỗi đang chờ duyệt, không thể xoá chiến dịch.");
            }
            if (phase == Phase.ACTIVE) {
                throw chainApproved();
            }
        }
        if (!deletable(c)) {
            throw UniCampaignException.withKey(ErrorCode.CAMPAIGN_LOCKED, "error.CAMPAIGN_LOCKED.delete",
                    "Chỉ xoá được chiến dịch chưa từng chạy");
        }
        repo.delete(c);
        chains.afterDelete(c);
        log.info("[CAMPAIGN] {} xoá {}", actor, c.getCode());
        return c;
    }

    /** Đã qua thời gian kết thúc chạy ({@code endAt ≤ now}); chiến dịch không có endAt thì không bao giờ hết hạn. */
    static boolean isExpired(Campaign c, Instant now) {
        return c.getEndAt() != null && !c.getEndAt().isAfter(now);
    }

    /**
     * Gọi định kỳ bởi CampaignLifecycleJob:
     * <ul>
     *   <li>SCHEDULED tới giờ → RUNNING;</li>
     *   <li>RUNNING / PAUSED hết hạn → COMPLETED;</li>
     *   <li>PENDING_APPROVAL hết hạn chạy mà chưa được duyệt → CANCELLED (yêu cầu bổ sung 18/12/2026, mục 2), lịch sử
     *       ghi CANCEL do hệ thống kèm lý do.</li>
     * </ul>
     */
    @Transactional
    public int advanceByTime(Instant now) {
        int changed = 0;
        for (Campaign c : repo.findDueToEnd(EnumSet.of(CampaignStatus.PENDING_APPROVAL), now)) {
            cancelExpiredPending(c);
            changed++;
        }
        for (Campaign c : repo.findDueToStart(CampaignStatus.SCHEDULED, now)) {
            c.setStatus(CampaignStatus.RUNNING);
            c.addHistory(SYSTEM_ACTOR, "START", null);
            touch(c, SYSTEM_ACTOR);
            notice(c, NotificationType.CAMPAIGN_STARTED, SYSTEM_ACTOR, null);
            changed++;
        }
        for (Campaign c : repo.findDueToEnd(EnumSet.of(CampaignStatus.RUNNING, CampaignStatus.PAUSED), now)) {
            completeEnded(c);
            changed++;
        }
        // Chiến dịch kế thừa Chờ lịch chạy tới ngày kết thúc của gốc: bộ máy chạy chuỗi chưa có (P11) nên chưa chạy lần
        // nào — chuyển Hoàn thành như ST-07 / ST-11 để chuỗi kết thúc và nhóm xoá được.
        for (Campaign c : repo.findDueToEnd(EnumSet.of(CampaignStatus.SCHEDULED), now)) {
            if (c.isInherited()) {
                c.setStatus(CampaignStatus.COMPLETED);
                c.addHistory(SYSTEM_ACTOR, "COMPLETE", CHAIN_ENGINE_NOTE);
                touch(c, SYSTEM_ACTOR);
                changed++;
            }
        }
        if (changed > 0) {
            log.info("[CAMPAIGN] vòng đời theo giờ: {} chiến dịch đổi trạng thái", changed);
        }
        return changed;
    }

    /** Chờ duyệt mà đã quá endAt → Đã huỷ do hệ thống (job, hoặc khi có người bấm Duyệt). */
    private void cancelExpiredPending(Campaign c) {
        c.setStatus(CampaignStatus.CANCELLED);
        c.addHistory(SYSTEM_ACTOR, "CANCEL", EXPIRED_NOTE);
        touch(c, SYSTEM_ACTOR);
        log.info("[CAMPAIGN] {} hết hạn khi chưa được duyệt → CANCELLED", c.getCode());
    }

    /** Đang chạy / Tạm dừng đã quá endAt → Hoàn thành do hệ thống (job, hoặc khi có người bấm Tiếp tục). */
    private void completeEnded(Campaign c) {
        c.setStatus(CampaignStatus.COMPLETED);
        c.addHistory(SYSTEM_ACTOR, "COMPLETE", null);
        touch(c, SYSTEM_ACTOR);
        if (!c.isInherited()) {                 // chuỗi chỉ báo chuông ở gốc
            notice(c, NotificationType.CAMPAIGN_COMPLETED, SYSTEM_ACTOR, null);
        }
    }

    /**
     * Tự dừng do chạm Ngân sách tối đa (SRS BR-06.16, mục 2.4.3; quyết định 24/12/2026): bộ máy gửi tin gọi trước khi
     * gửi một tin mà Đã chi đã chạm ngân sách, hoặc cộng tin đó sẽ vượt. Đang chạy / Tạm dừng → Hoàn thành (SRS không có
     * trạng thái "Tự dừng"; tạm dừng thì vô ích vì không sửa được ngân sách khi đang chạy), lịch sử {@code AUTO_STOP} do
     * {@code system} kèm số liệu (BR-07.6), thông báo người tạo (UC-23). Tin còn chờ bị bỏ qua ở lượt gửi kế tiếp như
     * chiến dịch hoàn thành. Trạng thái khác → không làm gì.
     *
     * @return true nếu vừa dừng
     */
    @Transactional
    public boolean stopOnBudget(long campaignId, BigDecimal spent, BigDecimal budgetMax) {
        Campaign c = repo.findById(campaignId).orElse(null);
        if (c == null || (c.getStatus() != CampaignStatus.RUNNING && c.getStatus() != CampaignStatus.PAUSED)) {
            return false;
        }
        String note = budgetStopNote(spent, budgetMax);
        c.setStatus(CampaignStatus.COMPLETED);
        c.addHistory(SYSTEM_ACTOR, AUTO_STOP, note);
        touch(c, SYSTEM_ACTOR);
        notice(c, NotificationType.CAMPAIGN_AUTO_STOPPED, SYSTEM_ACTOR, note);
        log.info("[CAMPAIGN] {} tự dừng: {}", c.getCode(), note);
        return true;
    }

    /** Hành động lịch sử "Tự dừng do chạm ngân sách tối đa". */
    public static final String AUTO_STOP = "AUTO_STOP";

    static String budgetStopNote(BigDecimal spent, BigDecimal budgetMax) {
        return "Tự dừng do chạm ngân sách tối đa: Đã chi " + kip(spent) + " ₭, ngân sách tối đa " + kip(budgetMax) + " ₭";
    }

    private static String kip(BigDecimal v) {
        java.text.DecimalFormat f = new java.text.DecimalFormat("#,##0", java.text.DecimalFormatSymbols.getInstance(java.util.Locale.ROOT));
        return f.format((v == null ? BigDecimal.ZERO : v).setScale(0, java.math.RoundingMode.HALF_UP)).replace(',', '.');
    }

    // ───────────── chuỗi kế thừa ─────────────

    static UniCampaignException chainApproved() {
        return UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.approved",
                "Chuỗi đã duyệt, không thể chỉnh sửa. Dùng Nhân bản chuỗi để tạo bản mới.");
    }

    private static void requireChainRoot(Campaign c) {
        if (!c.isChainRoot()) {
            throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.rootOnly",
                    "Chiến dịch thuộc chuỗi kế thừa. Tạm dừng / Tiếp tục / Dừng thực hiện ở chiến dịch gốc.");
        }
    }

    /** Duyệt / từ chối lẻ một chiến dịch thuộc gói duyệt chuỗi → 409 (MSG-33). */
    private static void requirePackageReview(Campaign c) {
        if (c.inChain()) {
            throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.package",
                    "Chiến dịch thuộc gói duyệt chuỗi. Vui lòng duyệt hoặc từ chối cả gói.");
        }
    }

    /** Gửi duyệt: chiến dịch thuộc chuỗi → cả chuỗi, ngược lại như cũ. */
    private void submitAny(Campaign c, String actor) {
        if (c.inChain()) {
            submitChain(c.getRootCampaignId(), actor);
        } else {
            doSubmit(c, actor);
        }
    }

    /**
     * Gửi duyệt cả chuỗi (mục 11.1): kiểm tra nhất quán quan hệ (mục 5.8), mọi chiến dịch đủ dữ liệu như gửi duyệt thường
     * cộng quy tắc chuỗi ({@link CampaignChainService#submitErrors}). Có chiến dịch lỗi → 400 CHAIN_INVALID nêu tên
     * (MSG-25), không chiến dịch nào đổi trạng thái. Hợp lệ → mọi chiến dịch Chờ duyệt, cùng một mã gói mới. Chỉ gốc báo
     * chuông.
     */
    void submitChain(long rootId, String actor) {
        List<Campaign> members = chains.chain(rootId);
        Campaign root = members.stream().filter(m -> m.getId() == rootId).findFirst().orElseThrow();
        if (!CampaignChainService.consistent(members, root)) {
            log.error("[CHAIN] quan hệ chuỗi gốc {} không nhất quán: {}", root.getCode(), members.stream()
                    .map(m -> m.getCode() + "(" + m.getParentCampaignId() + "/" + m.getRootCampaignId() + ")").toList());
            throw UniCampaignException.withKey(ErrorCode.CHAIN_INVALID, "error.CHAIN_INVALID.consistency",
                    "Quan hệ chuỗi kế thừa không nhất quán. Vui lòng liên hệ quản trị hệ thống.");
        }
        Map<Long, Campaign> byId = new HashMap<>();
        members.forEach(m -> byId.put(m.getId(), m));
        ChainSchedule.Plan plan = ChainSchedule.plan(root, Instant.now());
        SenderCheck senders = senderCheck(root.getWorkspaceId());
        List<String> bad = new ArrayList<>();
        List<FieldViolation> errors = new ArrayList<>();
        for (Campaign m : members) {
            List<FieldViolation> own = new ArrayList<>();
            try {
                validateForSubmit(m, senders, settings.testModeMaxCustomers());
            } catch (UniCampaignException e) {
                own.addAll(e.getErrors());
            }
            own.addAll(CampaignChainService.submitErrors(m, byId, plan));
            if (!own.isEmpty()) {
                bad.add(m.getName());
                own.forEach(v -> errors.add(new FieldViolation(m.getCode() + ":" + v.field(), v.messageKey(),
                        v.defaultMessage(), v.args())));
            }
        }
        if (!bad.isEmpty()) {
            String names = String.join(", ", bad);
            throw UniCampaignException.withErrors(ErrorCode.CHAIN_INVALID, ErrorCode.CHAIN_INVALID.messageKey(),
                    "Chưa gửi duyệt được. Vui lòng hoàn thiện: " + names + ".", errors, names);
        }
        String pkg = UUID.randomUUID().toString();
        for (Campaign m : members) {
            m.setStatus(CampaignStatus.PENDING_APPROVAL);
            m.setRejectReason(null);
            m.setApprovalPackageId(pkg);
            m.setPackageUpdated(false);
            m.addHistory(actor, "SUBMIT", m == root ? "Gửi duyệt cả chuỗi" : "Theo chuỗi");
            touch(m, actor);
        }
        notice(root, NotificationType.CAMPAIGN_PENDING_APPROVAL, actor, null);
        log.info("[CHAIN] {} gửi duyệt chuỗi {} ({} chiến dịch, gói {})", actor, root.getCode(), members.size(), pkg);
    }

    /** Lưu nháp khi chuỗi đang chờ duyệt (P-05): cả chuỗi về Nháp. */
    private void withdrawChain(long rootId, String actor) {
        for (Campaign m : chains.chain(rootId)) {
            if (m.getStatus() == CampaignStatus.PENDING_APPROVAL) {
                m.setStatus(CampaignStatus.DRAFT);
                m.addHistory(actor, "WITHDRAW", "Rút chuỗi khỏi hàng chờ duyệt");
                touch(m, actor);
            }
            m.setApprovalPackageId(null);
            m.setPackageUpdated(false);
        }
        log.info("[CHAIN] {} rút chuỗi gốc id={} về Nháp", actor, rootId);
    }

    /**
     * Gói duyệt chuỗi: gốc, mọi chiến dịch (thứ tự cây), lần chạy dự kiến đầu tiên và các chiến dịch không còn lần chạy
     * khả thi tính theo thời điểm hiện tại (mục 11.1, TC-33).
     */
    public record ChainPackage(Campaign root, List<Campaign> members, Map<Long, Instant> firstRuns,
                               List<Campaign> infeasible) {
    }

    @Transactional(readOnly = true)
    public ChainPackage chainPackage(long workspaceId, long rootId) {
        Campaign root = get(workspaceId, rootId);
        requireChainRoot(root);
        List<Campaign> members = chains.chain(rootId);
        Instant now = Instant.now();
        return new ChainPackage(root, members, CampaignChainService.firstRuns(members, root, now),
                CampaignChainService.infeasible(members, root, now));
    }

    /**
     * Duyệt cả gói (mục 11.1): gói đổi so với bản đang xem → 409 CHAIN_CHANGED; người tạo của bất kỳ chiến dịch nào trong
     * gói không tự duyệt (trừ SUPER_ADMIN); quá ngày kết thúc của gốc → cả chuỗi Đã huỷ rồi 409. Gốc chạy như chiến dịch
     * thường (Đang chạy / Lên lịch), chiến dịch kế thừa vào Chờ lịch chạy; chuỗi bị khoá.
     */
    @Transactional(noRollbackFor = UniCampaignException.class)
    public Campaign approveChain(long workspaceId, long rootId, String packageId, String actor, boolean superAdmin) {
        Campaign root = get(workspaceId, rootId);
        requireChainRoot(root);
        List<Campaign> members = chains.chain(rootId);
        for (Campaign m : members) {
            requireNotSelfReview(m, actor, superAdmin);
        }
        requireStatus(root, EnumSet.of(CampaignStatus.PENDING_APPROVAL));
        requireSamePackage(root, packageId);
        Instant now = Instant.now();
        if (isExpired(root, now)) {
            members.stream().filter(m -> m.getStatus() == CampaignStatus.PENDING_APPROVAL).forEach(this::cancelExpiredPending);
            throw UniCampaignException.withKey(ErrorCode.CAMPAIGN_LOCKED, "error.CAMPAIGN_LOCKED.expired",
                    "Chiến dịch đã quá thời gian kết thúc nên không thể duyệt; hệ thống đã chuyển sang Đã huỷ");
        }
        boolean startsNow = root.getSchedule() == null || root.getSchedule().type() == ScheduleType.NOW
                || root.getStartAt() == null || !root.getStartAt().isAfter(now);
        for (Campaign m : members) {
            m.setStatus(m == root ? (startsNow ? CampaignStatus.RUNNING : CampaignStatus.SCHEDULED) : CampaignStatus.SCHEDULED);
            m.setRejectReason(null);
            m.setPackageUpdated(false);
            m.addHistory(actor, "APPROVE", m == root ? "Duyệt cả chuỗi" : "Theo chuỗi");
            touch(m, actor);
        }
        root.setChainControl(ChainControl.NORMAL);
        notice(root, NotificationType.CAMPAIGN_APPROVED, actor, null);
        log.info("[CHAIN] {} duyệt chuỗi {} ({} chiến dịch)", actor, root.getCode(), members.size());
        return root;
    }

    /** Từ chối cả gói kèm lý do: mọi chiến dịch Bị từ chối, người tạo sửa rồi gửi lại. */
    @Transactional
    public Campaign rejectChain(long workspaceId, long rootId, String packageId, String reason, String actor,
                                boolean superAdmin) {
        String r = Texts.trimToNull(reason);
        if (r == null) {
            throw UniCampaignException.validation(List.of(new FieldViolation("reason", "error.validation.rejectReason",
                    "Vui lòng nhập lý do từ chối")));
        }
        Campaign root = get(workspaceId, rootId);
        requireChainRoot(root);
        List<Campaign> members = chains.chain(rootId);
        for (Campaign m : members) {
            requireNotSelfReview(m, actor, superAdmin);
        }
        requireStatus(root, EnumSet.of(CampaignStatus.PENDING_APPROVAL));
        requireSamePackage(root, packageId);
        String why = r.length() > 1000 ? r.substring(0, 1000) : r;
        for (Campaign m : members) {
            m.setStatus(CampaignStatus.REJECTED);
            m.setRejectReason(why);
            m.setPackageUpdated(false);
            m.addHistory(actor, "REJECT", why);
            touch(m, actor);
        }
        notice(root, NotificationType.CAMPAIGN_REJECTED, actor, why);
        log.info("[CHAIN] {} từ chối chuỗi {}", actor, root.getCode());
        return root;
    }

    private static void requireSamePackage(Campaign root, String packageId) {
        if (packageId != null && !packageId.equals(root.getApprovalPackageId())) {
            throw new UniCampaignException(ErrorCode.CHAIN_CHANGED, "Chuỗi vừa được cập nhật. Vui lòng tải lại nội dung.");
        }
    }

    /** Chuỗi đã duyệt, còn chiến dịch chưa xong ({@link CampaignChainService.Phase#ACTIVE}). */
    private List<Campaign> activeChain(Campaign root) {
        List<Campaign> members = chains.chain(root.getId());
        if (CampaignChainService.phaseOf(members, root) != Phase.ACTIVE) {
            throw new UniCampaignException(ErrorCode.INVALID_TRANSITION,
                    "Không thể thực hiện thao tác ở trạng thái " + root.getStatus(), root.getStatus().name());
        }
        return members;
    }

    /**
     * Tạm dừng chuỗi (mục 11.3, P-02): điều khiển chuỗi = Tạm dừng; gốc (nếu chưa Hoàn thành) và các chiến dịch chưa xong
     * → Tạm dừng. Dùng được cả khi gốc đã Hoàn thành mà chuỗi còn con chưa xong.
     */
    private Campaign pauseChain(Campaign root, String actor) {
        List<Campaign> members = activeChain(root);
        if (root.getChainControl() == ChainControl.PAUSED || root.getChainControl() == ChainControl.STOPPED) {
            throw new UniCampaignException(ErrorCode.INVALID_TRANSITION,
                    "Không thể thực hiện thao tác ở trạng thái " + root.getStatus(), root.getStatus().name());
        }
        root.setChainControl(ChainControl.PAUSED);
        for (Campaign m : members) {
            if (m.getStatus() == CampaignStatus.SCHEDULED || m.getStatus() == CampaignStatus.RUNNING) {
                m.setStatus(CampaignStatus.PAUSED);
                m.addHistory(actor, "PAUSE", m == root ? "Tạm dừng chuỗi" : "Theo chuỗi");
                touch(m, actor);
            }
        }
        touch(root, actor);
        log.info("[CHAIN] {} tạm dừng chuỗi {}", actor, root.getCode());
        return root;
    }

    /**
     * Tiếp tục chuỗi (P-08): chiến dịch Tạm dừng về trạng thái theo mục 10.2 — đã chạy thì Đang chạy, chưa thì Chờ lịch
     * chạy; đã quá ngày kết thúc thì Hoàn thành. Lần chạy đã bị bỏ qua không gửi bù.
     */
    private Campaign resumeChain(Campaign root, String actor) {
        List<Campaign> members = chains.chain(root.getId());
        if (root.getChainControl() != ChainControl.PAUSED) {
            throw new UniCampaignException(ErrorCode.INVALID_TRANSITION,
                    "Không thể thực hiện thao tác ở trạng thái " + root.getStatus(), root.getStatus().name());
        }
        Instant now = Instant.now();
        root.setChainControl(ChainControl.NORMAL);
        for (Campaign m : members) {
            if (m.getStatus() != CampaignStatus.PAUSED) {
                continue;
            }
            if (isExpired(m, now)) {
                completeEnded(m);
                continue;
            }
            m.setStatus(startedBefore(m, now) ? CampaignStatus.RUNNING : CampaignStatus.SCHEDULED);
            m.addHistory(actor, "RESUME", m == root ? "Tiếp tục chuỗi" : "Theo chuỗi");
            touch(m, actor);
        }
        touch(root, actor);
        log.info("[CHAIN] {} tiếp tục chuỗi {}", actor, root.getCode());
        return root;
    }

    /** Đã chạy trước khi tạm dừng: gốc tới giờ bắt đầu (hoặc chạy ngay); chiến dịch kế thừa có START trong lịch sử. */
    private static boolean startedBefore(Campaign m, Instant now) {
        if (m.getHistory().stream().anyMatch(h -> h != null && "START".equals(h.action()))) {
            return true;
        }
        if (m.isInherited()) {
            return false;
        }
        return m.getSchedule() == null || m.getSchedule().type() == ScheduleType.NOW
                || (m.getStartAt() != null && !m.getStartAt().isAfter(now));
    }

    /** Dừng chuỗi (P-03, không hoàn tác): gốc (nếu chưa Hoàn thành) và các chiến dịch chưa xong → Đã huỷ. */
    private Campaign stopChain(Campaign root, String actor) {
        List<Campaign> members = activeChain(root);
        root.setChainControl(ChainControl.STOPPED);
        for (Campaign m : members) {
            if (CampaignChainService.ACTIVE_STATUSES.contains(m.getStatus())) {
                m.setStatus(CampaignStatus.CANCELLED);
                m.addHistory(actor, "CANCEL", m == root ? "Dừng chuỗi" : "Theo chuỗi");
                touch(m, actor);
            }
        }
        touch(root, actor);
        log.info("[CHAIN] {} dừng chuỗi {}", actor, root.getCode());
        return root;
    }

    /**
     * Nhân bản chuỗi (P-04, mục 5.8): mọi chiến dịch thành bản sao Nháp cùng nhóm, tên thêm "(bản sao)", quan hệ trỏ nội
     * bộ chuỗi mới; chuỗi cũ không đổi. Nhóm đã bị xoá → 404 (chuỗi không tồn tại ngoài nhóm).
     */
    private Campaign cloneChain(Campaign root, String actor) {
        if (root.getGroup() == null || !root.getGroup().isActive()) {
            throw UniCampaignException.notFound("error.notFound.campaignGroupCreate",
                    "Nhóm chiến dịch không tồn tại hoặc đã được xoá. Không thể tạo chiến dịch trong nhóm này.");
        }
        List<Campaign> members = chains.chain(root.getId());
        Map<Long, Campaign> copies = new HashMap<>();
        String note = "Nhân bản chuỗi từ " + root.getCode();
        Campaign newRoot = repo.save(copyOf(root, root.getWorkspaceId(), actor, note));
        newRoot.setRootCampaignId(newRoot.getId());
        newRoot.setChainControl(ChainControl.NORMAL);
        copies.put(root.getId(), newRoot);
        for (Campaign m : members) {
            if (m == root) {
                continue;
            }
            Campaign copy = repo.save(copyOf(m, m.getWorkspaceId(), actor, note));
            Campaign parent = copies.get(m.getParentCampaignId());
            copy.setParentCampaignId(parent == null ? newRoot.getId() : parent.getId());
            copy.setRootCampaignId(newRoot.getId());
            copies.put(m.getId(), copy);
        }
        log.info("[CHAIN] {} nhân bản chuỗi {} → {} ({} chiến dịch)", actor, root.getCode(), newRoot.getCode(), copies.size());
        return newRoot;
    }

    // ───────────── bắn tin thử ─────────────

    /** Số nhận (đã chuẩn hoá 856…, không trùng) và các hành động gửi tin (nhóm không đối chứng) cần bắn thử. */
    public record TestSendPlan(List<String> isdns, List<CampaignAction> actions) {
    }

    /**
     * Chuẩn bị bắn tin thử — việc gửi ở {@link CampaignTestSendService} (gọi gateway ngoài transaction). SRS BR-06.17:
     * chỉ tới số trong whitelist nội bộ đang bật — có số sai định dạng hoặc ngoài whitelist thì chặn cả lượt (400
     * TEST_ISDN_NOT_ALLOWED kèm các số đó), không gửi số nào. Nội dung lấy từ {@code draft} (các nhóm hành động đang
     * soạn ở wizard, kể cả chiến dịch chưa lưu); không có thì từ chiến dịch đã lưu {@code campaignId}. Chỉ lấy hành động
     * nhắn tin (SMS / Email / WhatsApp / USSD): quà viễn thông không bao giờ được cộng khi bắn thử.
     */
    @Transactional(readOnly = true)
    public TestSendPlan testSendPlan(long workspaceId, Long campaignId, List<String> isdns, List<ActionGroup> draft) {
        if (isdns == null || isdns.isEmpty() || isdns.size() > MAX_TEST_ISDNS) {
            throw UniCampaignException.validation(List.of(new FieldViolation("isdns", "error.validation.testIsdnCount",
                    "Cần 1–" + MAX_TEST_ISDNS + " số thuê bao", MAX_TEST_ISDNS)));
        }
        List<String> blocked = whitelist.notAllowed(isdns);
        if (!blocked.isEmpty()) {
            String list = String.join(", ", blocked);
            throw UniCampaignException.withKey(ErrorCode.TEST_ISDN_NOT_ALLOWED, ErrorCode.TEST_ISDN_NOT_ALLOWED.messageKey(),
                    "Chỉ bắn thử được tới số nội bộ trong whitelist đang bật. Số không hợp lệ: " + list, list);
        }
        List<String> receivers = isdns.stream().map(IsdnNormalizer::normalize).flatMap(Optional::stream).distinct().toList();
        List<ActionGroup> groups = draft != null ? draft
                : campaignId == null ? List.of() : get(workspaceId, campaignId).getActionGroups();
        List<CampaignAction> actions = groups == null ? List.of() : groups.stream()
                .filter(g -> g != null && !g.isControl() && g.actions() != null)
                .flatMap(g -> g.actions().stream())
                .filter(a -> a != null && channelOf(a.type()) != null)
                .toList();
        return new TestSendPlan(receivers, actions);
    }

    // ───────────── nội bộ ─────────────

    private Campaign move(long workspaceId, long id, Set<CampaignStatus> from, CampaignStatus to, String action, String actor,
                          boolean ownOnly) {
        Campaign c = get(workspaceId, id);
        requireOwner(c, actor, ownOnly);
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

    /**
     * SRS UniCampaign BR-08.9, BR-20.4: Thành viên (MEMBER) chỉ được sửa, tạm dừng, tiếp tục, huỷ chiến dịch do chính
     * mình tạo ({@code createdBy}; bản nhân bản = người nhân bản), dù ma trận cấp CAMPAIGN_UPDATE / CAMPAIGN_CANCEL.
     * OWNER, ADMIN, SUPER_ADMIN gọi với {@code ownOnly = false}. Thứ tự kiểm: tồn tại (404) → chủ sở hữu (403) →
     * trạng thái (409), như tự duyệt.
     */
    static void requireOwner(Campaign c, String actor, boolean ownOnly) {
        if (ownOnly && (actor == null || !actor.equalsIgnoreCase(c.getCreatedBy()))) {
            throw UniCampaignException.withKey(ErrorCode.FORBIDDEN, "error.FORBIDDEN.campaignOwner",
                    "Thành viên chỉ được sửa, tạm dừng, tiếp tục hoặc huỷ chiến dịch do chính mình tạo");
        }
    }

    /** Người tạo ({@code createdBy}; bản nhân bản = người nhân bản) không tự duyệt / từ chối — SUPER_ADMIN được miễn. */
    private static void requireNotSelfReview(Campaign c, String actor, boolean superAdmin) {
        if (!superAdmin && actor != null && actor.equalsIgnoreCase(c.getCreatedBy())) {
            throw new UniCampaignException(ErrorCode.SELF_APPROVAL_FORBIDDEN,
                    "Bạn không thể tự duyệt hoặc từ chối chiến dịch do chính mình tạo");
        }
    }

    /**
     * "X (bản sao)", nếu đã có thì "X (bản sao 2)", "X (bản sao 3)"… — cắt phần tên gốc để tổng ≤ {@value #MAX_NAME}
     * ký tự mà vẫn giữ hậu tố (QA DEV-004).
     */
    String copyName(long workspaceId, String original) {
        return suffixedName(workspaceId, original, "bản sao");
    }

    /** Tên chưa dùng trong workspace: "tên (nhãn)", rồi "tên (nhãn 2)"…, cắt bớt tên gốc cho vừa {@code MAX_NAME}. */
    String suffixedName(long workspaceId, String original, String label) {
        for (int n = 1; ; n++) {
            String suffix = n == 1 ? " (" + label + ")" : " (" + label + " " + n + ")";
            String base = original.length() + suffix.length() > MAX_NAME
                    ? original.substring(0, MAX_NAME - suffix.length()) : original;
            String candidate = base + suffix;
            if (!repo.existsName(workspaceId, candidate)) {
                return candidate;
            }
        }
    }

    private static void touch(Campaign c, String actor) {
        c.setUpdatedAt(Instant.now());
        c.setUpdatedBy(actor);
    }

    void doSubmit(Campaign c, String actor) {
        validateForSubmit(c, senderCheck(c.getWorkspaceId()), settings.testModeMaxCustomers());
        c.setStatus(CampaignStatus.PENDING_APPROVAL);
        c.setRejectReason(null);
        c.addHistory(actor, "SUBMIT", null);
        notice(c, NotificationType.CAMPAIGN_PENDING_APPROVAL, actor, null);
    }

    /**
     * Thông báo chuông (SRS UC-23): xử lý sau commit nên chiến dịch vừa tạo đã có id; giao dịch rollback thì không báo.
     * Huỷ do hết hạn duyệt không báo (SRS chỉ liệt kê Chờ duyệt, Đã duyệt / Đang chạy, Bị từ chối, Hoàn thành, Tự dừng).
     */
    private void notice(Campaign c, NotificationType type, String actor, String reason) {
        events.publishEvent(new CampaignNotice(c, type, actor, reason));
    }

    /** Đầu số {@code code} có dùng được cho kênh {@code channel} (null = hành động không thuộc kênh nhắn tin) không. */
    @FunctionalInterface
    interface SenderCheck {
        boolean usable(String code, Channel channel);
    }

    /**
     * Theo cấu hình từng đầu số (V7): tồn tại, đang bật, workspace được phép dùng và đúng kênh của hành động — từ V19
     * mỗi bản ghi một kênh, cùng một mã có thể có ở nhiều kênh nên tra theo (kênh, mã).
     * Mã so không phân biệt hoa thường: chiến dịch cũ lưu mã đã bị viết hoa (trước 2026-12-08 mã đầu số luôn bị
     * viết hoa), nay đầu số giữ đúng hoa thường. Engine gửi tin lấy source_addr từ đầu số, không từ JSON hành động.
     * Danh mục đọc một lần cho cả chiến dịch.
     */
    private SenderCheck senderCheck(long workspaceId) {
        List<SenderNumber> all = senderRepo.findAll();
        return (code, channel) -> all.stream()
                .filter(s -> s.getCode().equalsIgnoreCase(code) && (channel == null || s.supports(channel)))
                .anyMatch(s -> s.isEnabled() && s.allowedFor(workspaceId));
    }

    /**
     * Mã các chiến dịch chưa kết thúc (mọi workspace, kể cả Nháp / Bị từ chối) có hành động thuộc kênh {@code channel}
     * dùng đầu số này — chặn xoá đầu số. Đầu số được tham chiếu bằng mã trong JSON hành động, không có khoá ngoại; từ
     * V19 cùng một mã ở kênh khác là bản ghi khác nên chỉ hành động cùng kênh mới tính.
     */
    @Transactional(readOnly = true)
    public List<String> codesUsingSender(String senderCode, Channel channel) {
        return repo.findByStatusIn(NOT_FINISHED).stream()
                .filter(c -> c.getActionGroups() != null && c.getActionGroups().stream()
                        .filter(g -> g != null && g.actions() != null)
                        .flatMap(g -> g.actions().stream())
                        .anyMatch(a -> a != null && a.senderId() != null && a.senderId().trim().equalsIgnoreCase(senderCode)
                                && channelOf(a.type()) == channel))
                .map(Campaign::getCode)
                .sorted()
                .toList();
    }

    /** Kênh nhắn tin của loại hành động; null với hành động viễn thông (nạp tiền, tặng quà…). */
    public static Channel channelOf(ActionType type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case NOTIFICATION_SMS -> Channel.SMS;
            case NOTIFICATION_WHATSAPP -> Channel.WHATSAPP;
            case NOTIFICATION_USSD -> Channel.USSD;
            default -> null;
        };
    }

    /**
     * Gửi duyệt cần: tệp READY, ít nhất một nhóm (không phải đối chứng) có hành động, tổng phân bổ 100%, chiến dịch
     * Chính thức chỉ một nhóm (A/B, đối chứng chỉ có ở Thử nghiệm), lịch hợp lệ,
     * hành động SMS (nhóm không đối chứng) phải chọn đầu số (QA DEV-014), và mọi đầu số đã chọn phải dùng được theo
     * {@code senders} (đang bật, workspace được phép, hỗ trợ kênh — V7). Đầu số bị tắt SAU khi đã gửi duyệt không bị
     * chặn ở đây (engine đợt 3 xử lý lúc gửi). Nội dung / tiêu đề chỉ được có mã link tracking ({@link MessageParams}).
     * Nháp lưu được khi thiếu các mục này (chỉ cần tên): Thử nghiệm phải có giới hạn số khách hàng 1..{@code testMax},
     * chiến dịch sự kiện phải có template — kiểm ở đây chứ không khi lưu.
     */
    static void validateForSubmit(Campaign c, SenderCheck senders, int testMax) {
        List<FieldViolation> errors = new ArrayList<>();
        if (c.getType() == CampaignType.EVENT && c.getEventTemplate() == null) {
            errors.add(new FieldViolation("eventTemplate", "error.validation.eventTemplate", "Chưa chọn template sự kiện"));
        }
        Integer testLimit = c.getTestLimit();
        if (c.getMode() == CampaignMode.TEST && (testLimit == null || testLimit < 1 || testLimit > testMax)) {
            errors.add(new FieldViolation("testLimit", "error.validation.testLimit",
                    "Giới hạn số khách hàng chạy thử phải từ 1 đến " + testMax, testMax));
        }
        Segment s = c.getSegment();
        if (c.isInherited()) {
            // tệp kế thừa chốt lúc chạy; nguồn, đối tượng và lịch tương đối do CampaignChainService.submitErrors kiểm
        } else if (s == null) {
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
        // Chỉ chiến dịch Thử nghiệm có A/B và nhóm đối chứng (user 2026-12-21); Chính thức: đúng một nhóm nhận cả tệp.
        // Kiểm khi gửi duyệt như các quy tắc khác: chiến dịch cũ đang chạy nhiều nhóm vẫn chạy tiếp.
        long realGroups = groups.stream().filter(g -> g != null).count();
        if (c.getMode() == CampaignMode.OFFICIAL && hasAction
                && (realGroups > 1 || groups.stream().anyMatch(g -> g != null && g.isControl()))) {
            errors.add(new FieldViolation("actionGroups", "error.validation.officialSingleGroup",
                    "Chiến dịch chính thức chỉ có một nhóm khách hàng, không chia nhóm A/B hay nhóm đối chứng"));
        }
        CampaignSchedule sch = c.getSchedule();
        if (!c.isInherited()) {
            if (isRelative(sch)) {
                errors.add(new FieldViolation("schedule.type", "error.validation.scheduleRelative",
                        "Chỉ chiến dịch kế thừa dùng được lịch Sau khoảng thời gian / Ngày cố định trong kỳ"));
            } else if (sch != null && sch.type() != ScheduleType.NOW && c.getStartAt() == null) {
                errors.add(new FieldViolation("schedule.startAt", "error.validation.startRequired", "Chưa chọn thời gian bắt đầu"));
            }
            if (c.getStartAt() != null && c.getEndAt() != null && !c.getEndAt().isAfter(c.getStartAt())) {
                errors.add(new FieldViolation("schedule.endAt", "error.validation.endBeforeStart",
                        "Thời gian kết thúc phải sau thời gian bắt đầu"));
            }
            if (sch != null && sch.type() == ScheduleType.RECURRING) {
                validateRecurring(sch, c.getEndAt(), errors);
            }
        }
        validateSenders(groups, senders, errors);
        validateParams(groups, errors);
        validateJourney(groups, c.getGoal(), errors);
        validateBudget(c, errors);
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
    }

    static boolean isRelative(CampaignSchedule sch) {
        return sch != null && (sch.type() == ScheduleType.AFTER_INTERVAL || sch.type() == ScheduleType.FIXED_DAY_IN_PERIOD);
    }

    /**
     * SRS BR-06.16: ngân sách tối đa không bắt buộc; đã đặt (> 0) thì phải ≥ chi phí dự kiến đã chốt lúc lưu. Không có
     * bảng giá đang áp dụng → chi phí 0, không chặn (BR-15.2).
     */
    static void validateBudget(Campaign c, List<FieldViolation> errors) {
        BigDecimal max = c.getBudgetMax();
        BigDecimal expected = c.getExpectedCost() == null ? BigDecimal.ZERO : c.getExpectedCost();
        if (max != null && max.signum() > 0 && max.compareTo(expected) < 0) {
            String m = max.setScale(0, RoundingMode.HALF_UP).toPlainString();
            String e = expected.setScale(0, RoundingMode.HALF_UP).toPlainString();
            errors.add(new FieldViolation("budget.max", "error.validation.budgetMax",
                    "Ngân sách tối đa (" + m + " ₭) phải lớn hơn hoặc bằng chi phí dự kiến (" + e + " ₭)", m, e));
        }
    }

    /**
     * Số lượng của hành động cộng qua CGGW là số nguyên 1..{@value CggwGift#MAX_AMOUNT} (CGGW từ chối ngoài khoảng này),
     * hạn dùng 1..{@value #MAX_VALIDITY_DAYS} ngày, điều kiện gửi từng bước và điều kiện đạt mục tiêu đúng cú pháp
     * (thuộc tính trong danh sách trắng, phép so sánh hợp kiểu, giá trị đổi được). Bản nháp lưu được khi chưa đúng.
     */
    private static void validateJourney(List<ActionGroup> groups, CampaignGoal goal, List<FieldViolation> errors) {
        for (int i = 0; i < groups.size(); i++) {
            ActionGroup g = groups.get(i);
            if (g == null || g.isControl() || g.actions() == null) {
                continue;
            }
            for (int j = 0; j < g.actions().size(); j++) {
                CampaignAction a = g.actions().get(j);
                if (a == null) {
                    continue;
                }
                String path = "actionGroups[" + i + "].actions[" + j + "]";
                if (CggwGift.isGift(a.type()) && CampaignDispatcher.giftAmount(a) == null) {
                    errors.add(new FieldViolation(path + ".amount", "error.validation.giftAmount",
                            "Số lượng phải là số nguyên từ 1 đến " + CggwGift.MAX_AMOUNT, CggwGift.MAX_AMOUNT));
                }
                Integer days = a.validityDays();
                if (days != null && (days < 1 || days > MAX_VALIDITY_DAYS)) {
                    errors.add(new FieldViolation(path + ".validityDays", "error.validation.validityDays",
                            "Hạn dùng phải từ 1 đến " + MAX_VALIDITY_DAYS + " ngày", MAX_VALIDITY_DAYS));
                }
                errors.addAll(SegmentSqlBuilder.validateJourney(a.sendConditions(), path + ".sendConditions"));
            }
        }
        if (goal != null && goal.mode() == GoalMode.AUTO_OCS) {
            errors.addAll(SegmentSqlBuilder.validateJourney(goal.conditions(), "goal.conditions"));
        }
    }

    /**
     * Lịch lặp cần thời gian kết thúc và ít nhất một khung thời gian hợp lệ. Lịch lặp cũ (trước khung thời gian) chỉ
     * có {@code unit} vẫn gửi duyệt được. Trường nâng cao chỉ kiểm khi bật "Cài đặt nâng cao"; null = suy từ ngày bắt đầu.
     */
    private static void validateRecurring(CampaignSchedule sch, Instant endAt, List<FieldViolation> errors) {
        if (endAt == null) {
            errors.add(new FieldViolation("schedule.endAt", "error.validation.endRequired", "Chưa chọn thời gian kết thúc"));
        }
        List<ScheduleFrame> frames = sch.frames() == null ? List.of() : sch.frames();
        if (frames.isEmpty()) {
            if (sch.unit() == null) {
                errors.add(new FieldViolation("schedule.frames", "error.validation.scheduleFrames",
                        "Cần ít nhất một khung thời gian"));
            }
            return;
        }
        boolean advanced = Boolean.TRUE.equals(sch.advanced());
        for (int i = 0; i < frames.size(); i++) {
            validateFrame(frames.get(i), i, advanced, errors);
        }
    }

    private static void validateFrame(ScheduleFrame f, int i, boolean advanced, List<FieldViolation> errors) {
        String path = "schedule.frames[" + i + "]";
        int n = i + 1;
        if (f == null || f.unit() == null) {
            errors.add(new FieldViolation(path + ".unit", "error.validation.frameUnit",
                    "Khung thời gian " + n + ": chưa chọn chu kỳ lặp", n));
        }
        if (f == null) {
            return;
        }
        if (f.sendTime() == null || !HH_MM.matcher(f.sendTime()).matches()) {
            errors.add(new FieldViolation(path + ".sendTime", "error.validation.frameTime",
                    "Khung thời gian " + n + ": giờ chạy phải có dạng HH:mm", n));
        }
        if (!advanced || f.unit() == null) {
            return;
        }
        if (f.every() != null && (f.every() < 1 || f.every() > MAX_FRAME_EVERY)) {
            errors.add(new FieldViolation(path + ".every", "error.validation.frameEvery",
                    "Khung thời gian " + n + ": chu kỳ lặp phải từ 1 đến " + MAX_FRAME_EVERY, n, MAX_FRAME_EVERY));
        }
        if (f.unit() == RecurUnit.WEEK && f.weekdays() != null
                && (f.weekdays().isEmpty() || f.weekdays().stream().anyMatch(d -> !isWeekday(d)))) {
            errors.add(new FieldViolation(path + ".weekdays", "error.validation.frameWeekdays",
                    "Khung thời gian " + n + ": chọn ít nhất một thứ trong tuần", n));
        }
        if (f.unit() == RecurUnit.MONTH && !validMonthDay(f)) {
            errors.add(new FieldViolation(path + ".monthDay", "error.validation.frameMonth",
                    "Khung thời gian " + n + ": ngày chạy trong tháng không hợp lệ", n));
        }
        if (f.maxRuns() != null && (f.maxRuns() < 1 || f.maxRuns() > MAX_FRAME_RUNS)) {
            errors.add(new FieldViolation(path + ".maxRuns", "error.validation.frameMaxRuns",
                    "Khung thời gian " + n + ": số lần lặp phải từ 1 đến " + MAX_FRAME_RUNS, n, MAX_FRAME_RUNS));
        }
    }

    private static boolean isWeekday(Integer d) {
        return d != null && d >= 0 && d <= 6;
    }

    /** Ngày 1..31 hoặc -1 (cuối tháng); "thứ X tuần n": tuần 1..4 hoặc -1 (tuần cuối), thứ 0..6. null = theo ngày bắt đầu. */
    private static boolean validMonthDay(ScheduleFrame f) {
        if (f.monthMode() == MonthMode.WEEKDAY) {
            Integer o = f.weekOrdinal();
            boolean ordinalOk = o == null || o == -1 || (o >= 1 && o <= 4);
            return ordinalOk && (f.weekday() == null || isWeekday(f.weekday()));
        }
        Integer d = f.monthDay();
        return d == null || d == -1 || (d >= 1 && d <= 31);
    }

    /** Lưu nháp: không nhận quá {@value #MAX_SCHEDULE_FRAMES} khung thời gian. */
    private static void checkScheduleSize(CampaignSchedule sch, List<FieldViolation> errors) {
        if (sch != null && sch.frames() != null && sch.frames().size() > MAX_SCHEDULE_FRAMES) {
            errors.add(new FieldViolation("schedule.frames", "error.validation.scheduleFramesMax",
                    "Tối đa " + MAX_SCHEDULE_FRAMES + " khung thời gian", MAX_SCHEDULE_FRAMES));
        }
    }

    /** Bản nháp lưu được khi điều kiện chưa đúng, nhưng không nhận danh sách quá dài. */
    private static void checkConditionCounts(CampaignCommand cmd, List<FieldViolation> errors) {
        List<ActionGroup> groups = cmd.actionGroups() == null ? List.of() : cmd.actionGroups();
        for (int i = 0; i < groups.size(); i++) {
            ActionGroup g = groups.get(i);
            if (g == null || g.actions() == null) {
                continue;
            }
            for (int j = 0; j < g.actions().size(); j++) {
                CampaignAction a = g.actions().get(j);
                if (a != null && a.sendConditions() != null && a.sendConditions().size() > MAX_JOURNEY_CONDITIONS) {
                    errors.add(new FieldViolation("actionGroups[" + i + "].actions[" + j + "].sendConditions",
                            "error.validation.segmentTooMany", "Tối đa " + MAX_JOURNEY_CONDITIONS + " điều kiện",
                            MAX_JOURNEY_CONDITIONS));
                }
                if (a != null && a.trackingLinks() != null && a.trackingLinks().size() > MessageParams.MAX_LINKS) {
                    errors.add(new FieldViolation("actionGroups[" + i + "].actions[" + j + "].trackingLinks",
                            "error.validation.trackingLinksMax", "Tối đa " + MessageParams.MAX_LINKS + " link tracking",
                            MessageParams.MAX_LINKS));
                }
            }
        }
        if (cmd.goal() != null && cmd.goal().conditions() != null && cmd.goal().conditions().size() > MAX_JOURNEY_CONDITIONS) {
            errors.add(new FieldViolation("goal.conditions", "error.validation.segmentTooMany",
                    "Tối đa " + MAX_JOURNEY_CONDITIONS + " điều kiện", MAX_JOURNEY_CONDITIONS));
        }
    }

    /**
     * Hạn dùng chỉ giữ cho loại cộng quà có hạn; điều kiện gửi null → rỗng; link tracking chỉ giữ cho SMS (đã trim).
     * Tiêu đề (chỉ Gửi Email dùng) và mã gói (chỉ Đăng ký gói cước / nhạc chờ / LaoTV dùng) luôn null từ V37.
     */
    static ActionGroup normalizeGroup(ActionGroup g) {
        if (g.actions() == null) {
            return g;
        }
        List<CampaignAction> actions = g.actions().stream().map(a -> a == null ? null : new CampaignAction(a.id(), a.type(),
                a.delayMinutes(), a.senderId(), null, a.content(), a.templateId(), a.amount(), null,
                VALIDITY_TYPES.contains(a.type()) ? a.validityDays() : null,
                a.sendConditions() == null ? List.of() : a.sendConditions(),
                normalizeLinks(a), a.type() == ActionType.NOTIFICATION_WHATSAPP ? normalizeWhatsApp(a.whatsapp()) : null))
                .toList();
        return new ActionGroup(g.id(), g.name(), g.allocationPercent(), g.isControl(), g.mode(), actions);
    }

    /** Tham số tối đa của một template WhatsApp (thân / nút) — Meta giới hạn số biến của template. */
    static final int MAX_WA_PARAMS = 20;
    /** Độ dài tối đa một tham số / link header WhatsApp. */
    static final int MAX_WA_PARAM_LENGTH = 1024;

    /** Bỏ khoảng trắng thừa, giới hạn số / độ dài tham số; header type viết hoa; mọi thứ trống → null. */
    static WhatsAppMessage normalizeWhatsApp(WhatsAppMessage w) {
        if (w == null) {
            return null;
        }
        String lang = Texts.trimToNull(w.templateLang());
        String headerType = Texts.trimToNull(w.headerType());
        String header = Texts.trimToNull(w.header());
        return new WhatsAppMessage(lang == null ? null : cut(lang, 16), waParams(w.params()),
                headerType == null ? null : headerType.toUpperCase(Locale.ROOT), header == null ? null : cut(header, MAX_WA_PARAM_LENGTH),
                waParams(w.buttonParams()));
    }

    private static List<String> waParams(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        return raw.stream().limit(MAX_WA_PARAMS).map(p -> p == null ? "" : cut(p.strip(), MAX_WA_PARAM_LENGTH)).toList();
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    static final Set<ActionType> TRACK_LINK_TYPES = EnumSet.of(ActionType.NOTIFICATION_SMS);

    private static List<TrackingLink> normalizeLinks(CampaignAction a) {
        if (!TRACK_LINK_TYPES.contains(a.type()) || a.trackingLinks() == null) {
            return List.of();
        }
        return a.trackingLinks().stream().filter(l -> l != null)
                .map(l -> new TrackingLink(l.text() == null ? null : l.text().strip(), l.url() == null ? null : l.url().strip()))
                .toList();
    }

    static CampaignGoal normalizeGoal(CampaignGoal goal) {
        if (goal == null) {
            return new CampaignGoal(GoalMode.NONE, null, 7, false, null, List.of(), null);
        }
        return goal.conditions() != null ? goal : new CampaignGoal(goal.mode(), goal.description(),
                goal.attributionWindowDays(), goal.stopOnGoal(), goal.maxNoResponse(), List.of(), goal.categoryId());
    }

    /**
     * Mục tiêu chuẩn (SRS UC-06 trường 15): id mới chọn (khác bản đã lưu) phải là danh mục đang bật; id đã lưu giữ nguyên
     * dù danh mục đó đã bị tắt sau này. Không chọn (null) luôn hợp lệ.
     */
    private void checkGoalCategory(Campaign c, CampaignGoal goal, List<FieldViolation> errors) {
        Long id = goal.categoryId();
        Long stored = c.getGoal() == null ? null : c.getGoal().categoryId();
        if (id != null && !id.equals(stored) && goalCategories.findEnabled(id).isEmpty()) {
            errors.add(new FieldViolation("goal.categoryId", "error.validation.goalCategory",
                    "Mục tiêu chuẩn #" + id + " không tồn tại hoặc đã tắt", String.valueOf(id)));
        }
    }

    /**
     * Link tracking (nhóm không đối chứng): văn bản hiển thị hợp lệ và không trùng, URL http(s), mọi {@code {{…}}} trong
     * tiêu đề / nội dung phải khớp văn bản của một link của chính hành động đó ({@link MessageParams}).
     */
    private static void validateParams(List<ActionGroup> groups, List<FieldViolation> errors) {
        for (int i = 0; i < groups.size(); i++) {
            ActionGroup g = groups.get(i);
            if (g == null || g.isControl() || g.actions() == null) {
                continue;
            }
            for (int j = 0; j < g.actions().size(); j++) {
                CampaignAction a = g.actions().get(j);
                if (a == null) {
                    continue;
                }
                String path = "actionGroups[" + i + "].actions[" + j + "]";
                List<TrackingLink> links = a.trackingLinks() == null ? List.of() : a.trackingLinks();
                validateLinks(path, links, errors);
                addUnknownParams(path + ".content", a.content(), links, errors);
            }
        }
    }

    private static void validateLinks(String path, List<TrackingLink> links, List<FieldViolation> errors) {
        Set<String> seen = new HashSet<>();
        for (int k = 0; k < links.size(); k++) {
            TrackingLink l = links.get(k);
            String text = l == null ? null : l.text();
            String field = path + ".trackingLinks[" + k + "]";
            if (!MessageParams.validText(text)) {
                errors.add(new FieldViolation(field + ".text", "error.validation.trackingLinkText",
                        "Văn bản hiển thị của link không được trống, tối đa " + MessageParams.MAX_TEXT_LENGTH
                                + " ký tự, không chứa dấu ngoặc nhọn hoặc xuống dòng", MessageParams.MAX_TEXT_LENGTH));
            } else if (!seen.add(text.strip())) {
                errors.add(new FieldViolation(field + ".text", "error.validation.trackingLinkDuplicate",
                        "Link {{" + text.strip() + "}} bị trùng", text.strip()));
            }
            if (!MessageParams.validUrl(l == null ? null : l.url())) {
                String name = text == null ? "" : text.strip();
                errors.add(new FieldViolation(field + ".url", "error.validation.trackingLink",
                        "URL của {{" + name + "}} phải bắt đầu bằng http:// hoặc https:// và không có khoảng trắng", name));
            }
        }
    }

    private static void addUnknownParams(String field, String text, List<TrackingLink> links, List<FieldViolation> errors) {
        List<String> unknown = MessageParams.unknownTokens(text, links);
        if (!unknown.isEmpty()) {
            String list = String.join(", ", unknown);
            errors.add(new FieldViolation(field, "error.validation.unknownParam",
                    "Nội dung có mã chưa gắn link tracking: " + list, list));
        }
    }

    private static void validateSenders(List<ActionGroup> groups, SenderCheck senders, List<FieldViolation> errors) {
        for (int i = 0; i < groups.size(); i++) {
            ActionGroup g = groups.get(i);
            if (g == null || g.isControl() || g.actions() == null) {
                continue;
            }
            for (int j = 0; j < g.actions().size(); j++) {
                CampaignAction a = g.actions().get(j);
                if (a == null || a.type() == null) {
                    continue;
                }
                String field = "actionGroups[" + i + "].actions[" + j + "].senderId";
                String sender = Texts.trimToNull(a.senderId());
                if (sender == null) {
                    if (a.type() == ActionType.NOTIFICATION_SMS || a.type() == ActionType.NOTIFICATION_WHATSAPP) {
                        errors.add(new FieldViolation(field, "error.validation.senderRequired", "Chưa chọn đầu số gửi"));
                    }
                } else if (!senders.usable(sender, channelOf(a.type()))) {
                    errors.add(new FieldViolation(field, "error.validation.senderUnavailable",
                            "Đầu số " + sender + " không dùng được cho hành động này (đã tắt, không hỗ trợ kênh hoặc "
                                    + "workspace không được phép dùng)", sender));
                }
                if (a.type() == ActionType.NOTIFICATION_WHATSAPP) {
                    validateWhatsApp(a, "actionGroups[" + i + "].actions[" + j + "]", errors);
                }
                if (a.type() == ActionType.NOTIFICATION_USSD && UssdGatewayService.programIdOf(a.templateId()) == null) {
                    // USSD Push (đợt 1): hành động gửi theo kịch bản dựng sẵn trên hệ thống USSD, programId lưu ở templateId
                    errors.add(new FieldViolation("actionGroups[" + i + "].actions[" + j + "].templateId",
                            "error.validation.ussdScript", "Chưa chọn kịch bản USSD"));
                }
            }
        }
    }

    /**
     * Hành động WhatsApp (23/12/2026): tin template của ADA — cần tên template, ngôn ngữ, link tệp khi template có header
     * ảnh / video / tài liệu, và đủ giá trị cho mọi tham số đã khai.
     */
    static void validateWhatsApp(CampaignAction a, String prefix, List<FieldViolation> errors) {
        WhatsAppMessage w = a.whatsapp();
        if (Texts.trimToNull(a.templateId()) == null) {
            errors.add(new FieldViolation(prefix + ".templateId", "error.validation.whatsappTemplate", "Chưa chọn template WhatsApp"));
        }
        if (w == null || Texts.trimToNull(w.templateLang()) == null) {
            errors.add(new FieldViolation(prefix + ".whatsapp.templateLang", "error.validation.required", "Không được để trống"));
        }
        if (w == null) {
            return;
        }
        String headerType = w.headerType() == null ? null : w.headerType().toUpperCase(Locale.ROOT);
        if (headerType != null && WhatsAppComposer.MEDIA_HEADERS.contains(headerType)) {
            String header = Texts.trimToNull(w.header());
            if (header == null) {
                errors.add(new FieldViolation(prefix + ".whatsapp.header", "error.validation.whatsappHeader",
                        "Template có header " + headerType + " — cần link tệp công khai", headerType));
            } else if (!header.matches("(?i)^https?://\\S+$")) {
                errors.add(new FieldViolation(prefix + ".whatsapp.header", "error.validation.urlInvalid",
                        "URL phải bắt đầu bằng http:// hoặc https://"));
            }
        }
        boolean blankParam = (w.params() != null && w.params().stream().anyMatch(p -> p == null || p.isBlank()))
                || (w.buttonParams() != null && w.buttonParams().stream().anyMatch(p -> p == null || p.isBlank()));
        if (blankParam) {
            errors.add(new FieldViolation(prefix + ".whatsapp.params", "error.validation.whatsappParams",
                    "Còn tham số template chưa nhập"));
        }
    }

    /**
     * Áp dữ liệu nhập vào {@code c}. Chiến dịch kế thừa ({@code parentCampaignId} khi tạo, hoặc đã có nguồn): theo danh
     * sách cố định, không tệp (chốt lúc chạy), nhóm = nhóm của nguồn, lịch tương đối, ngày kết thúc và định nghĩa mục tiêu
     * lấy từ gốc (SC-04, GO-01). Nhóm của chiến dịch thuộc chuỗi không đổi được (MSG-36). Trả nguồn đã kiểm tra (null với
     * chiến dịch thường) — quan hệ chuỗi gắn sau khi lưu ({@link CampaignChainService#attach}).
     */
    private Campaign apply(Campaign c, CampaignCommand cmd, long workspaceId) {
        List<FieldViolation> errors = new ArrayList<>();
        boolean inherited = c.isInherited() || (c.getId() == null && cmd.parentCampaignId() != null);
        Campaign source = null;
        Campaign chainRoot = null;
        if (inherited) {
            if (c.getId() == null && cmd.groupId() != null
                    && groupRepo.findByIdAndWorkspaceIdAndStatus(cmd.groupId(), workspaceId, GroupStatus.ACTIVE).isEmpty()) {
                throw UniCampaignException.notFound("error.notFound.campaignGroupCreate",
                        "Nhóm chiến dịch không tồn tại hoặc đã được xoá. Không thể tạo chiến dịch trong nhóm này.");
            }
            Long parentId = cmd.parentCampaignId() != null ? cmd.parentCampaignId() : c.getParentCampaignId();
            source = chains.resolveSource(c, parentId, workspaceId, errors);
            if (source != null && c.getId() == null && cmd.groupId() != null
                    && !cmd.groupId().equals(source.getGroup().getId())) {
                errors.add(new FieldViolation("parentCampaignId", "error.validation.chainSource",
                        "Chiến dịch nguồn không còn hợp lệ. Vui lòng chọn lại."));
                source = null;
            }
            if (source != null && cmd.inheritType() == InheritType.FAILED_DELIVERY && !CampaignChainService.hasWhatsapp(source)) {
                errors.add(new FieldViolation("inheritType", "error.validation.inheritWhatsapp",
                        "Chiến dịch nguồn không có hành động gửi WhatsApp. Vui lòng chọn đối tượng kế thừa khác."));
            }
            chainRoot = source == null ? null : chains.rootOf(source);
        }
        // Lưu nháp chỉ cần tên ≥ MIN_NAME ký tự (user 2026-12-22); thiếu tệp / hành động / giới hạn chạy thử / template sự
        // kiện vẫn lưu được và bị chặn lúc gửi duyệt (validateForSubmit). Giá trị đã nhập mà sai (testLimit ngoài trần,
        // số thuê bao, thời gian…) vẫn báo ngay khi lưu.
        String name = Texts.trimToNull(cmd.name());
        if (name == null) {
            errors.add(new FieldViolation("name", "error.validation.required", "Không được để trống"));
        } else if (name.codePointCount(0, name.length()) < MIN_NAME) {
            errors.add(new FieldViolation("name", "error.validation.nameMin",
                    "Tên chiến dịch cần ít nhất " + MIN_NAME + " ký tự", MIN_NAME));
        }
        CampaignMode mode = cmd.mode() == null ? CampaignMode.OFFICIAL : cmd.mode();
        // chiến dịch kế thừa luôn cùng loại với nguồn — cả chuỗi theo danh sách cố định (IN-05)
        CampaignType type = inherited || cmd.type() == null ? CampaignType.STATIC : cmd.type();
        // QA DEV-005 (SRS 3.2.1.4.5): TEST cần testLimit 1..trần cấu hình (V27, mặc định 1000) — bắt buộc khi gửi duyệt;
        // OFFICIAL bỏ qua
        Integer testLimit = mode == CampaignMode.TEST ? cmd.testLimit() : null;
        if (testLimit != null) {
            int max = settings.testModeMaxCustomers();
            if (testLimit < 1 || testLimit > max) {
                errors.add(new FieldViolation("testLimit", "error.validation.testLimit",
                        "Giới hạn số khách hàng chạy thử phải từ 1 đến " + max, max));
            }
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
        checkConditionCounts(cmd, errors);
        checkScheduleSize(cmd.schedule(), errors);
        if (cmd.budgetMax() != null && cmd.budgetMax().signum() < 0) {
            errors.add(new FieldViolation("budget.max", "error.validation.budgetMaxNegative", "Ngân sách tối đa không được âm"));
        }
        List<Long> excludes = excludesOf(c, cmd.excludeCampaignIds(), errors);
        CampaignGoal goal = normalizeGoal(cmd.goal());
        CampaignSchedule schedule;
        Instant startAt;
        Instant endAt;
        if (inherited) {
            Campaign root = chainRoot != null ? chainRoot : c.getRootCampaignId() == null ? null
                    : repo.findById(c.getRootCampaignId()).orElse(null);
            endAt = root == null ? c.getEndAt() : root.getEndAt();
            startAt = null;
            schedule = CampaignChainService.inheritedSchedule(cmd.schedule(), endAt);
            goal = CampaignChainService.inheritGoal(root == null ? c.getGoal() : root.getGoal(), goal);
        } else {
            checkGoalCategory(c, goal, errors);
            schedule = cmd.schedule() == null
                    ? new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null) : cmd.schedule();
            if (isRelative(schedule)) {
                errors.add(new FieldViolation("schedule.type", "error.validation.scheduleRelative",
                        "Chỉ chiến dịch kế thừa dùng được lịch Sau khoảng thời gian / Ngày cố định trong kỳ"));
            }
            startAt = parseTime(firstNonBlank(schedule.startAt(), cmd.startAt()), "schedule.startAt", errors);
            endAt = parseTime(firstNonBlank(schedule.endAt(), cmd.endAt()), "schedule.endAt", errors);
        }
        CampaignGroup group = groupFor(c, cmd, workspaceId, inherited, source, errors);
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        String finalName = name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name;
        // QA DEV-004: chỉ kiểm khi tên đổi (giữ nguyên tên thì không chặn, kể cả dữ liệu cũ đã trùng)
        if ((c.getName() == null || !c.getName().equalsIgnoreCase(finalName)) && repo.existsName(workspaceId, finalName)) {
            throw new UniCampaignException(ErrorCode.CAMPAIGN_NAME_DUPLICATE,
                    "Tên chiến dịch '" + finalName + "' đã tồn tại", finalName);
        }
        c.setName(finalName);
        String desc = Texts.trimToNull(cmd.description());
        c.setDescription(desc != null && desc.length() > 2000 ? desc.substring(0, 2000) : desc);
        c.setMode(mode);
        c.setType(type);
        c.setTestLimit(testLimit);
        // QA DEV-006 (SRS 3.2.1.6.1 TH1): chiến dịch sự kiện cần template (kiểm khi gửi duyệt); STATIC (và kế thừa) lưu null
        c.setEventTemplate(type == CampaignType.EVENT && cmd.eventTemplate() != null ? cmd.eventTemplate().name() : null);
        c.setGroup(group);
        c.setInheritType(inherited ? cmd.inheritType() : null);
        c.setSegment(inherited || cmd.segmentId() == null ? null : segmentRepo.findByIdAndWorkspaceId(cmd.segmentId(), workspaceId)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.segment",
                        "Không tìm thấy tệp khách hàng id=" + cmd.segmentId(), cmd.segmentId())));
        List<ActionGroup> groups = cmd.actionGroups() == null ? List.of()
                : cmd.actionGroups().stream().filter(g -> g != null).map(CampaignService::normalizeGroup).toList();
        c.setActionGroups(new ArrayList<>(groups));
        c.setChannels(channelsOf(cmd.channels(), groups));
        c.setLanguage(cmd.language() == null ? Language.LO : cmd.language());
        c.setTestIsdns(isdns);
        c.setExcludeCampaignIds(excludes);
        c.setSchedule(schedule);
        c.setGoal(goal);
        c.setStartAt(startAt);
        c.setEndAt(endAt);
        c.setBudgetExpected(cmd.budgetExpected());
        c.setBudgetMax(cmd.budgetMax());
        recompute(c);
        return source;
    }

    /**
     * Nhóm khi lưu (đặc tả mục 3.8): chiến dịch kế thừa nhận nhóm của nguồn; chiến dịch thuộc chuỗi giữ nguyên nhóm (đổi /
     * bỏ → 409 CHAIN_LOCKED.group, MSG-36); chiến dịch độc lập chọn nhóm đang hoạt động bất kỳ, nhóm đã xoá / không có →
     * lỗi trường {@code groupId} (MSG-10).
     */
    private CampaignGroup groupFor(Campaign c, CampaignCommand cmd, long workspaceId, boolean inherited, Campaign source,
                                   List<FieldViolation> errors) {
        CampaignGroup current = c.getGroup();
        Long currentId = current == null ? null : current.getId();
        if (inherited) {
            return source != null ? source.getGroup() : current;
        }
        if (c.inChain()) {
            if (!Objects.equals(cmd.groupId(), currentId)) {
                throw UniCampaignException.withKey(ErrorCode.CHAIN_LOCKED, "error.CHAIN_LOCKED.group",
                        "Chiến dịch thuộc chuỗi kế thừa, không thể gán vào nhóm khác.");
            }
            return current;
        }
        if (cmd.groupId() == null) {
            return null;
        }
        if (cmd.groupId().equals(currentId)) {
            return current;
        }
        Optional<CampaignGroup> g = groupRepo.findByIdAndWorkspaceIdAndStatus(cmd.groupId(), workspaceId, GroupStatus.ACTIVE);
        if (g.isEmpty()) {
            errors.add(new FieldViolation("groupId", "error.validation.groupGone",
                    "Nhóm chiến dịch không tồn tại hoặc đã được xoá. Vui lòng chọn nhóm khác."));
            return current;
        }
        return g.get();
    }

    /**
     * Chiến dịch loại trừ (SRS BR-06.11): bỏ trùng, tối đa {@value #MAX_EXCLUDED_CAMPAIGNS}, không tự loại trừ chính mình.
     * Id mới thêm (chưa có trong bản đã lưu) phải là chiến dịch Đang chạy — cùng một thông báo cho id không tồn tại, để
     * không dò được chiến dịch của workspace khác. Id đã lưu giữ nguyên dù chiến dịch đó đã kết thúc (engine đợt 3 quyết
     * định còn loại hay không). {@code null} (client không gửi trường) = giữ danh sách đã lưu.
     */
    private List<Long> excludesOf(Campaign c, List<Long> raw, List<FieldViolation> errors) {
        List<Long> stored = c.getExcludeCampaignIds() == null ? List.of() : c.getExcludeCampaignIds();
        if (raw == null) {
            return new ArrayList<>(stored);
        }
        List<Long> ids = raw.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.size() > MAX_EXCLUDED_CAMPAIGNS) {
            errors.add(new FieldViolation("excludeCampaignIds", "error.validation.excludeCampaignsMax",
                    "Chọn tối đa " + MAX_EXCLUDED_CAMPAIGNS + " chiến dịch loại trừ", MAX_EXCLUDED_CAMPAIGNS));
            return new ArrayList<>(ids);
        }
        if (c.getId() != null && ids.contains(c.getId())) {
            errors.add(new FieldViolation("excludeCampaignIds", "error.validation.excludeCampaignSelf",
                    "Chiến dịch không thể tự loại trừ chính nó"));
        }
        List<Long> fresh = ids.stream().filter(id -> !stored.contains(id) && !id.equals(c.getId())).toList();
        if (!fresh.isEmpty()) {
            Set<Long> running = repo.findRefs(fresh).stream().filter(r -> r.status() == CampaignStatus.RUNNING)
                    .map(CampaignRef::id).collect(Collectors.toSet());
            for (Long id : fresh) {
                if (!running.contains(id)) {
                    errors.add(new FieldViolation("excludeCampaignIds", "error.validation.excludeCampaignNotRunning",
                            "Chiến dịch loại trừ #" + id + " không ở trạng thái Đang chạy", String.valueOf(id)));
                }
            }
        }
        return new ArrayList<>(ids);
    }

    /**
     * targetCount theo tệp (TEST: tối đa {@code testLimit} — QA DEV-005; thiếu thì trần cấu hình hiện hành);
     * chi phí dự kiến theo bảng giá LOCKED hiện hành (SRS BR-06.6, {@link CampaignCostCalculator}) — chốt lúc tạo / lưu /
     * nhân bản, gửi duyệt và duyệt giữ nguyên. {@code budgetExpected} lấy theo cùng con số (FE không tự tính nữa).
     */
    private void recompute(Campaign c) {
        c.setTargetCount(targetOf(c.getSegment(), c.getMode(), c.getTestLimit()));
        CampaignCostCalculator.CostEstimate est = CampaignCostCalculator.estimate(c.getTargetCount(), c.getActionGroups(),
                ScheduleRuns.count(c.getType(), c.getSchedule(), c.getStartAt(), c.getEndAt()), priceTable());
        c.setExpectedCost(est.total());
        c.setBudgetExpected(est.total());
    }

    private long targetOf(Segment segment, CampaignMode mode, Integer testLimit) {
        long total = segment == null ? 0 : segment.getTotalUsers();
        if (mode != CampaignMode.TEST) {
            return total;
        }
        return Math.min(total, testLimit == null ? settings.testModeMaxCustomers() : testLimit);
    }

    /**
     * Xem trước chi phí dự kiến cho wizard (không lưu gì) — cùng công thức với lúc lưu. Thời gian sai định dạng coi như
     * trống; tệp không thuộc workspace → 404.
     */
    @Transactional(readOnly = true)
    public CampaignCostCalculator.CostEstimate estimate(long workspaceId, CostQuery q) {
        Segment segment = q.segmentId() == null ? null : segmentRepo.findByIdAndWorkspaceId(q.segmentId(), workspaceId)
                .orElseThrow(() -> UniCampaignException.notFound("error.notFound.segment",
                        "Không tìm thấy tệp khách hàng id=" + q.segmentId(), q.segmentId()));
        CampaignMode mode = q.mode() == null ? CampaignMode.OFFICIAL : q.mode();
        Integer testLimit = mode == CampaignMode.TEST ? q.testLimit() : null;
        CampaignSchedule schedule = q.schedule();
        Instant startAt = lenientTime(firstNonBlank(schedule == null ? null : schedule.startAt(), q.startAt()));
        Instant endAt = lenientTime(firstNonBlank(schedule == null ? null : schedule.endAt(), q.endAt()));
        List<ActionGroup> groups = q.actionGroups() == null ? List.of()
                : q.actionGroups().stream().filter(g -> g != null).map(CampaignService::normalizeGroup).toList();
        return CampaignCostCalculator.estimate(targetOf(segment, mode, testLimit), groups,
                ScheduleRuns.count(q.type() == null ? CampaignType.STATIC : q.type(), schedule, startAt, endAt), priceTable());
    }

    /** Phần của CampaignInput dùng để tính chi phí. */
    public record CostQuery(Long segmentId, CampaignMode mode, Integer testLimit, CampaignType type,
                            List<ActionGroup> actionGroups, CampaignSchedule schedule, String startAt, String endAt) {
    }

    private CampaignCostCalculator.PriceTable priceTable() {
        return CampaignCostCalculator.PriceTable.of(priceQuotes.active());
    }

    private static Instant lenientTime(String v) {
        if (v == null) {
            return null;
        }
        List<FieldViolation> ignored = new ArrayList<>();
        return parseTime(v, "t", ignored);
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
                    Channel ch = a == null ? null : channelOf(a.type());
                    if (ch != null) {
                        out.add(ch);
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
