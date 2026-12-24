package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * LADS_SEGMENT — tệp khách hàng của một workspace. Tên duy nhất trong workspace (không phân biệt hoa thường —
 * unique index LOWER(NAME)). Thành viên ở LADS_SEGMENT_MEMBER (nạp bằng JDBC, xem {@link SegmentMemberStore}).
 */
@Entity
@Table(name = "LADS_SEGMENT")
@SecondaryTable(name = SegmentPartsRows.SUBTRACT_TABLE, pkJoinColumns = @PrimaryKeyJoinColumn(name = "SEGMENT_ID"))
@SecondaryTable(name = SegmentPartsRows.AUDIENCE_TABLE, pkJoinColumns = @PrimaryKeyJoinColumn(name = "SEGMENT_ID"))
@Getter
@Setter
@NoArgsConstructor
public class Segment {

    private static final int BATCH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_segment_seq")
    @SequenceGenerator(name = "lads_segment_seq", sequenceName = "LADS_SEGMENT_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "WORKSPACE_ID", nullable = false)
    private Long workspaceId;

    @Column(name = "NAME", nullable = false, length = 255)
    private String name;

    @Column(name = "DESCRIPTION", length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "TYPE", nullable = false, length = 20)
    private SegmentType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "SOURCE", nullable = false, length = 16)
    private SegmentSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 16)
    private SegmentStatus status;

    @Column(name = "TOTAL_USERS", nullable = false)
    private long totalUsers;

    @Column(name = "FILE_NAME", length = 255)
    private String fileName;

    /** Điều kiện của tệp QUERY — V32: LADS_SEGMENT_CONDITION (rỗng với loại khác). */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_SEGMENT_CONDITION", joinColumns = @JoinColumn(name = "SEGMENT_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<SegmentConditionRow> conditions = new ArrayList<>();

    /** Tệp gốc A của tệp SUBTRACT — LADS_SEGMENT_SUBTRACT (null với loại khác). */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @Embedded
    private SegmentPartsRows.SubtractBase subtractBase;

    /** Các tệp loại trừ B — LADS_SEGMENT_SUBTRACT_EXCLUDE. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_SEGMENT_SUBTRACT_EXCLUDE", joinColumns = @JoinColumn(name = "SEGMENT_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<SegmentPartsRows.SubtractRef> subtractExcludes = new ArrayList<>();

    /** Request Audience API đã chuẩn hoá của tệp AUDIENCE — LADS_SEGMENT_AUDIENCE (null với loại khác). */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @Embedded
    private SegmentPartsRows.AudienceTable audienceTable;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_SEGMENT_AUDIENCE_COLUMN", joinColumns = @JoinColumn(name = "SEGMENT_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<SegmentPartsRows.AudienceColumn> audienceColumns = new ArrayList<>();

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_SEGMENT_AUDIENCE_CONDITION", joinColumns = @JoinColumn(name = "SEGMENT_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = BATCH)
    private List<SegmentPartsRows.AudienceCondition> audienceConditions = new ArrayList<>();

    /** Lý do FAILED (vd lỗi khi dựng tệp QUERY). */
    @Column(name = "ERROR_MESSAGE", length = 1000)
    private String errorMessage;

    /**
     * Thống kê import (tệp FILE import từ V13, tệp AUDIENCE từ V29): tổng số dòng có dữ liệu / dòng không hợp lệ / dòng
     * trùng.
     */
    @Column(name = "IMPORT_TOTAL_ROWS")
    private Integer importTotalRows;

    @Column(name = "IMPORT_INVALID_ROWS")
    private Integer importInvalidRows;

    /** V36: số thuê bao hợp lệ bị loại khi import — ngoài đầu số Unitel / ACT_STATUS bị chặn (BR-11.7 ý 3). */
    @Column(name = "IMPORT_FILTERED_ROWS")
    private Integer importFilteredRows;

    @Column(name = "IMPORT_DUPLICATE_ROWS")
    private Integer importDuplicateRows;

    /** Ngày ảnh chụp thuê bao dùng khi dựng tệp QUERY (V20); null = chưa có dữ liệu thuê bao lúc dựng. */
    @Column(name = "SNAPSHOT_DAY")
    private LocalDate snapshotDay;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 64)
    private String createdBy;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;

    public boolean isReady() {
        return status == SegmentStatus.READY;
    }

    // ───── Truy cập bảng con (V32) dưới dạng record như trước V32 ─────

    public List<SegmentCondition> getConditions() {
        return SegmentConditionRow.records(conditions);
    }

    /** Thay toàn bộ điều kiện (bỏ phần tử null); không đổi thì không ghi. */
    public void setConditions(List<SegmentCondition> v) {
        List<SegmentConditionRow> next = SegmentConditionRow.rows(v);
        if (!getConditions().equals(SegmentConditionRow.records(next))) {
            conditions.clear();
            conditions.addAll(next);
        }
    }

    public SubtractSource getSubtractSource() {
        if (subtractBase == null) {
            return null;
        }
        return new SubtractSource(subtractBase.baseId(), subtractBase.baseName(),
                subtractExcludes.stream().map(SegmentPartsRows.SubtractRef::toRecord).toList());
    }

    public void setSubtractSource(SubtractSource v) {
        if (Objects.equals(getSubtractSource(), v)) {
            return;
        }
        subtractBase = v == null ? null : new SegmentPartsRows.SubtractBase(v.baseId(), v.baseName());
        subtractExcludes.clear();
        if (v != null && v.excludes() != null) {
            v.excludes().stream().filter(Objects::nonNull).map(SegmentPartsRows.SubtractRef::new)
                    .forEach(subtractExcludes::add);
        }
    }

    public Audience.Request getAudienceRequest() {
        if (audienceTable == null) {
            return null;
        }
        return new Audience.Request(audienceTable.tableName(),
                audienceColumns.stream().map(SegmentPartsRows.AudienceColumn::toRecord).toList(),
                audienceConditions.stream().map(SegmentPartsRows.AudienceCondition::toRecord).toList());
    }

    public void setAudienceRequest(Audience.Request v) {
        if (Objects.equals(getAudienceRequest(), v)) {
            return;
        }
        audienceTable = v == null ? null : new SegmentPartsRows.AudienceTable(v.tableName());
        audienceColumns.clear();
        audienceConditions.clear();
        if (v != null) {
            v.columns().stream().filter(Objects::nonNull).map(SegmentPartsRows.AudienceColumn::new)
                    .forEach(audienceColumns::add);
            v.filters().stream().filter(Objects::nonNull).map(SegmentPartsRows.AudienceCondition::new)
                    .forEach(audienceConditions::add);
        }
    }
}
