package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.ChainControl;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.InheritType;
import com.unitel.unicampaign.domain.common.Texts;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignGoal;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.common.Language;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.segment.SegmentConditionRow;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.hibernate.annotations.SecondaryRow;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * LADS_CAMPAIGN — chiến dịch. Vòng đời (xem {@link CampaignService}):
 * DRAFT/REJECTED →submit→ PENDING_APPROVAL →approve→ SCHEDULED | RUNNING →pause/resume→ PAUSED …→ COMPLETED;
 * reject → REJECTED; cancel → CANCELLED. SCHEDULED→RUNNING→COMPLETED theo giờ do CampaignLifecycleJob (infra).
 */
@Entity
@Table(name = "LADS_CAMPAIGN")
@SecondaryTable(name = CampaignScheduleData.TABLE, pkJoinColumns = @PrimaryKeyJoinColumn(name = "CAMPAIGN_ID"))
@SecondaryTable(name = CampaignGoalData.TABLE, pkJoinColumns = @PrimaryKeyJoinColumn(name = "CAMPAIGN_ID"))
@SecondaryRow(table = CampaignScheduleData.TABLE, optional = false)
@SecondaryRow(table = CampaignGoalData.TABLE, optional = false)
@Getter
@Setter
@NoArgsConstructor
public class Campaign {

    private static final int BATCH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_campaign_seq")
    @SequenceGenerator(name = "lads_campaign_seq", sequenceName = "LADS_CAMPAIGN_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "WORKSPACE_ID", nullable = false)
    private Long workspaceId;

    @Column(name = "CODE", nullable = false, length = 16, updatable = false)
    private String code;

    @Column(name = "NAME", nullable = false, length = 255)
    private String name;

    @Column(name = "DESCRIPTION", length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "MODE", nullable = false, length = 16)
    private CampaignMode mode;

    @Enumerated(EnumType.STRING)
    @Column(name = "TYPE", nullable = false, length = 16)
    private CampaignType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 20)
    private CampaignStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "GROUP_ID")
    private CampaignGroup group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "SEGMENT_ID")
    private Segment segment;

    @Column(name = "TARGET_COUNT", nullable = false)
    private long targetCount;

    /** V5 (QA DEV-005): giới hạn số KH chạy thử — chỉ khi MODE = TEST (1..1000), OFFICIAL → null. */
    @Column(name = "TEST_LIMIT")
    private Integer testLimit;

    /**
     * V5 (QA DEV-006): mã template sự kiện ({@link CampaignEnums.EventTemplate}) — chỉ khi TYPE = EVENT. Lưu chuỗi
     * (không @Enumerated) để dữ liệu cũ ngoài danh mục vẫn đọc được.
     */
    @Column(name = "EVENT_TEMPLATE", length = 64)
    private String eventTemplate;

    /** V32: LADS_CAMPAIGN_CHANNEL. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_CHANNEL", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Enumerated(EnumType.STRING)
    @Column(name = "CHANNEL", nullable = false, length = 16)
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<Channel> channels = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "LANGUAGE", nullable = false, length = 2)
    private Language language;

    @Column(name = "START_AT")
    private Instant startAt;

    @Column(name = "END_AT")
    private Instant endAt;

    /** V32: LADS_CAMPAIGN_TEST_ISDN. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_TEST_ISDN", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "ISDN", nullable = false, length = 20)
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<String> testIsdns = new ArrayList<>();

    /**
     * Chiến dịch loại trừ (SRS UC-06 trường 8, BR-06.11, V17; V32: LADS_CAMPAIGN_EXCLUDE, khoá ngoại thật): id chiến dịch,
     * có thể thuộc workspace khác, không trùng, theo thứ tự chọn. Bộ máy gửi tin ({@link CampaignDispatcher}) bỏ qua thuê
     * bao thuộc tệp của chiến dịch loại trừ còn RUNNING ngay trước khi gửi.
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_EXCLUDE", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "EXCLUDED_CAMPAIGN_ID", nullable = false)
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<Long> excludeCampaignIds = new ArrayList<>();

    /** V32: LADS_CAMPAIGN_ACTION_GROUP → LADS_CAMPAIGN_ACTION (+ điều kiện, link, tham số WhatsApp). */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @OneToMany(mappedBy = "campaign", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("sortOrder")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<CampaignActionGroupRow> actionGroups = new ArrayList<>();

    /** V32: LADS_CAMPAIGN_SCHEDULE (1–1); null chỉ ở chiến dịch chưa lưu, chưa đặt lịch. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @Embedded
    private CampaignScheduleData scheduleData;

    /** Thứ trong tuần của lịch dạng cũ — LADS_CAMPAIGN_SCHEDULE_WEEKDAY. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_SCHEDULE_WEEKDAY", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "WEEKDAY", nullable = false)
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<Integer> scheduleWeekdays = new ArrayList<>();

    /** LADS_CAMPAIGN_SCHEDULE_FRAME. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @OneToMany(mappedBy = "campaign", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("sortOrder")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<CampaignScheduleFrameRow> scheduleFrames = new ArrayList<>();

    /** V32: LADS_CAMPAIGN_GOAL (1–1); null chỉ ở chiến dịch chưa lưu, chưa đặt mục tiêu. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @Embedded
    private CampaignGoalData goalData;

    /** LADS_CAMPAIGN_GOAL_CONDITION. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_GOAL_CONDITION", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<SegmentConditionRow> goalConditions = new ArrayList<>();

    @Column(name = "BUDGET_EXPECTED", precision = 19, scale = 4)
    private BigDecimal budgetExpected;

    @Column(name = "BUDGET_MAX", precision = 19, scale = 4)
    private BigDecimal budgetMax;

    /** Chi phí dự kiến theo bảng giá LOCKED lúc lưu (LAK). */
    @Column(name = "EXPECTED_COST", nullable = false, precision = 19, scale = 4)
    private BigDecimal expectedCost = BigDecimal.ZERO;

    @Column(name = "REJECT_REASON", length = 1000)
    private String rejectReason;

    /** V32: LADS_CAMPAIGN_HISTORY — chỉ ghi thêm ({@link #addHistory}). */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_HISTORY", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<CampaignHistoryRow> history = new ArrayList<>();

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 64)
    private String createdBy;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;

    /** V23: tên chuẩn hoá để tìm không dấu (BR-21) — tự đặt khi lưu ({@link #fold()}). */
    @Column(name = "NAME_FOLD", nullable = false, length = 300)
    private String nameFold;

    /** Chiến dịch gốc mà chiến dịch này chạy lại cho các thuê bao gửi lỗi (V35, BR-08.8); null = không phải bản chạy lại. */
    @Column(name = "RERUN_OF_ID")
    private Long rerunOfId;

    // ───── Chuỗi chiến dịch kế thừa (V23) — xem CampaignChainService ─────

    /** Chiến dịch nguồn của chiến dịch kế thừa; null = gốc hoặc độc lập. */
    @Column(name = "PARENT_CAMPAIGN_ID")
    private Long parentCampaignId;

    /** Gốc của chuỗi: gốc trỏ về chính nó (khi có con), chiến dịch kế thừa trỏ về gốc, chiến dịch độc lập null. */
    @Column(name = "ROOT_CAMPAIGN_ID")
    private Long rootCampaignId;

    @Enumerated(EnumType.STRING)
    @Column(name = "INHERIT_TYPE", length = 20)
    private InheritType inheritType;

    /** Chỉ ở gốc: điều khiển vận hành cả chuỗi (Tạm dừng / Dừng); null như NORMAL. */
    @Enumerated(EnumType.STRING)
    @Column(name = "CHAIN_CONTROL", length = 10)
    private ChainControl chainControl;

    @Column(name = "APPROVAL_PACKAGE_ID", length = 40)
    private String approvalPackageId;

    /** Nhãn "Cần sửa": nguồn đổi làm chiến dịch này không còn hợp lệ (đặc tả mục 5.7). Không phải trạng thái. */
    @Column(name = "NEEDS_REVIEW", nullable = false)
    private boolean needsReview;

    /** V32: LADS_CAMPAIGN_REVIEW_REASON. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_REVIEW_REASON", joinColumns = @JoinColumn(name = "CAMPAIGN_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "REASON", nullable = false, columnDefinition = "TEXT")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<String> needsReviewReasons = new ArrayList<>();

    /** Nhãn "Đã cập nhật": sửa rồi gửi lại cả gói khi chuỗi đang chờ duyệt (đặc tả mục 11.2). */
    @Column(name = "PACKAGE_UPDATED", nullable = false)
    private boolean packageUpdated;

    /** Thuộc một chuỗi (gốc có con, hoặc chiến dịch kế thừa). */
    public boolean inChain() {
        return rootCampaignId != null;
    }

    /** Chiến dịch kế thừa (có nguồn). */
    public boolean isInherited() {
        return parentCampaignId != null;
    }

    public boolean isChainRoot() {
        return rootCampaignId != null && rootCampaignId.equals(id);
    }

    @PrePersist
    @PreUpdate
    void fold() {
        nameFold = Texts.fold(name == null ? "" : name);
        // dòng LADS_CAMPAIGN_SCHEDULE / _GOAL luôn được ghi (SecondaryRow optional = false)
        if (scheduleData == null) {
            scheduleData = CampaignScheduleData.empty();
        }
        if (goalData == null) {
            goalData = CampaignGoalData.empty();
        }
    }

    /** Ghi thêm một dòng lịch sử (mốc thời gian làm tròn tới micro giây như cột TIMESTAMPTZ). */
    public void addHistory(String actor, String action, String note) {
        history.add(new CampaignHistoryRow(Instant.now().truncatedTo(ChronoUnit.MICROS), actor, action, note));
    }

    // ───── Truy cập các bảng con (V32) dưới dạng record / danh sách như trước V32 ─────
    // Getter trả bản sao không sửa được (danh sách rỗng thay cho null); setter thay toàn bộ nội dung, bỏ phần tử null và
    // không đụng tới bảng con khi giá trị không đổi.

    public List<Channel> getChannels() {
        return List.copyOf(channels);
    }

    public void setChannels(List<Channel> v) {
        replace(channels, nonNull(v));
    }

    public List<String> getTestIsdns() {
        return List.copyOf(testIsdns);
    }

    public void setTestIsdns(List<String> v) {
        replace(testIsdns, nonNull(v));
    }

    /** Bỏ vị trí trống (chiến dịch bị loại trừ đã xoá — khoá ngoại ON DELETE CASCADE xoá dòng). */
    public List<Long> getExcludeCampaignIds() {
        return excludeCampaignIds.stream().filter(Objects::nonNull).toList();
    }

    public void setExcludeCampaignIds(List<Long> v) {
        replace(excludeCampaignIds, List.copyOf(new LinkedHashSet<>(nonNull(v))));
    }

    /** null khi không có lý do (như trước V32). */
    public List<String> getNeedsReviewReasons() {
        return needsReviewReasons.isEmpty() ? null : List.copyOf(needsReviewReasons);
    }

    public void setNeedsReviewReasons(List<String> v) {
        replace(needsReviewReasons, nonNull(v));
    }

    public List<HistoryEntry> getHistory() {
        return history.stream().map(CampaignHistoryRow::toRecord).toList();
    }

    /** Mốc {@code at} không đọc được → thời điểm tạo chiến dịch (hoặc bây giờ). */
    public void setHistory(List<HistoryEntry> v) {
        Instant fallback = createdAt != null ? createdAt : Instant.now().truncatedTo(ChronoUnit.MICROS);
        List<CampaignHistoryRow> next = new ArrayList<>();
        for (HistoryEntry e : nonNull(v)) {
            next.add(CampaignHistoryRow.of(e, fallback));
        }
        if (!getHistory().equals(next.stream().map(CampaignHistoryRow::toRecord).toList())) {
            history.clear();
            history.addAll(next);
        }
    }

    public List<ActionGroup> getActionGroups() {
        return actionGroups.stream().map(CampaignActionGroupRow::toRecord).toList();
    }

    public void setActionGroups(List<ActionGroup> v) {
        List<CampaignActionGroupRow> next = new ArrayList<>();
        int i = 0;
        for (ActionGroup g : nonNull(v)) {
            next.add(CampaignActionGroupRow.of(this, i++, g));
        }
        if (!getActionGroups().equals(next.stream().map(CampaignActionGroupRow::toRecord).toList())) {
            actionGroups.clear();
            actionGroups.addAll(next);
        }
    }

    /** null chỉ khi chiến dịch mới tạo trong bộ nhớ chưa đặt lịch. */
    public CampaignSchedule getSchedule() {
        if (scheduleData == null) {
            return null;
        }
        return scheduleData.toRecord(List.copyOf(scheduleWeekdays),
                scheduleFrames.stream().map(CampaignScheduleFrameRow::toRecord).toList());
    }

    public void setSchedule(CampaignSchedule s) {
        scheduleData = s == null ? null : CampaignScheduleData.of(s);
        replace(scheduleWeekdays, s == null ? List.of() : nonNull(s.weekdays()));
        List<CampaignScheduleFrameRow> next = new ArrayList<>();
        if (s != null) {
            int i = 0;
            for (ScheduleFrame f : nonNull(s.frames())) {
                next.add(CampaignScheduleFrameRow.of(this, i++, f));
            }
        }
        List<ScheduleFrame> current = scheduleFrames.stream().map(CampaignScheduleFrameRow::toRecord).toList();
        if (!current.equals(next.stream().map(CampaignScheduleFrameRow::toRecord).toList())) {
            scheduleFrames.clear();
            scheduleFrames.addAll(next);
        }
    }

    /** null chỉ khi chiến dịch mới tạo trong bộ nhớ chưa đặt mục tiêu. */
    public CampaignGoal getGoal() {
        return goalData == null ? null : goalData.toRecord(SegmentConditionRow.records(goalConditions));
    }

    public void setGoal(CampaignGoal g) {
        goalData = g == null ? null : CampaignGoalData.of(g);
        List<SegmentConditionRow> next = g == null ? List.of() : SegmentConditionRow.rows(g.conditions());
        if (!SegmentConditionRow.records(goalConditions).equals(SegmentConditionRow.records(next))) {
            goalConditions.clear();
            goalConditions.addAll(next);
        }
    }

    private static <T> List<T> nonNull(List<T> v) {
        return v == null ? List.of() : v.stream().filter(Objects::nonNull).toList();
    }

    private static <T> void replace(List<T> target, List<T> next) {
        if (!target.equals(next)) {
            target.clear();
            target.addAll(next);
        }
    }
}
