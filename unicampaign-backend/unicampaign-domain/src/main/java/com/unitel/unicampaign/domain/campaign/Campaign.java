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
import jakarta.persistence.Column;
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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * LADS_CAMPAIGN — chiến dịch. Vòng đời (xem {@link CampaignService}):
 * DRAFT/REJECTED →submit→ PENDING_APPROVAL →approve→ SCHEDULED | RUNNING →pause/resume→ PAUSED …→ COMPLETED;
 * reject → REJECTED; cancel → CANCELLED. SCHEDULED→RUNNING→COMPLETED theo giờ do CampaignLifecycleJob (infra).
 */
@Entity
@Table(name = "LADS_CAMPAIGN")
@Getter
@Setter
@NoArgsConstructor
public class Campaign {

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

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "CHANNELS", nullable = false, columnDefinition = "jsonb")
    private List<Channel> channels = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "LANGUAGE", nullable = false, length = 2)
    private Language language;

    @Column(name = "START_AT")
    private Instant startAt;

    @Column(name = "END_AT")
    private Instant endAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "TEST_ISDNS", nullable = false, columnDefinition = "jsonb")
    private List<String> testIsdns = new ArrayList<>();

    /**
     * Chiến dịch loại trừ (SRS UC-06 trường 8, BR-06.11, V17): id chiến dịch, có thể thuộc workspace khác. Bộ máy gửi tin
     * ({@link CampaignDispatcher}) bỏ qua thuê bao thuộc tệp của chiến dịch loại trừ còn RUNNING ngay trước khi gửi.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "EXCLUDE_CAMPAIGN_IDS", nullable = false, columnDefinition = "jsonb")
    private List<Long> excludeCampaignIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ACTION_GROUPS", nullable = false, columnDefinition = "jsonb")
    private List<ActionGroup> actionGroups = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "SCHEDULE", nullable = false, columnDefinition = "jsonb")
    private CampaignSchedule schedule;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "GOAL", nullable = false, columnDefinition = "jsonb")
    private CampaignGoal goal;

    @Column(name = "BUDGET_EXPECTED", precision = 19, scale = 4)
    private BigDecimal budgetExpected;

    @Column(name = "BUDGET_MAX", precision = 19, scale = 4)
    private BigDecimal budgetMax;

    /** Chi phí dự kiến theo bảng giá LOCKED lúc lưu (LAK). */
    @Column(name = "EXPECTED_COST", nullable = false, precision = 19, scale = 4)
    private BigDecimal expectedCost = BigDecimal.ZERO;

    @Column(name = "REJECT_REASON", length = 1000)
    private String rejectReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "HISTORY", nullable = false, columnDefinition = "jsonb")
    private List<HistoryEntry> history = new ArrayList<>();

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

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "NEEDS_REVIEW_REASONS", columnDefinition = "jsonb")
    private List<String> needsReviewReasons;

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
    }

    /** Ghi lịch sử (tạo list mới để Hibernate thấy thay đổi của cột JSON). */
    public void addHistory(String actor, String action, String note) {
        List<HistoryEntry> h = new ArrayList<>(history);
        h.add(new HistoryEntry(Instant.now().toString(), actor, action, note));
        this.history = h;
    }
}
