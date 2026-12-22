package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * LADS_SEGMENT — tệp khách hàng của một workspace. Tên duy nhất trong workspace (không phân biệt hoa thường —
 * unique index LOWER(NAME)). Thành viên ở LADS_SEGMENT_MEMBER (nạp bằng JDBC, xem {@link SegmentMemberStore}).
 */
@Entity
@Table(name = "LADS_SEGMENT")
@Getter
@Setter
@NoArgsConstructor
public class Segment {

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

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "CONDITIONS", columnDefinition = "jsonb")
    private List<SegmentCondition> conditions = new ArrayList<>();

    /** Tệp gốc A và các tệp loại trừ B của tệp SUBTRACT (null với loại khác). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "SUBTRACT_SOURCE", columnDefinition = "jsonb")
    private SubtractSource subtractSource;

    /** Request Audience API đã chuẩn hoá của tệp AUDIENCE (null với loại khác). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "AUDIENCE_REQUEST", columnDefinition = "jsonb")
    private Audience.Request audienceRequest;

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
}
