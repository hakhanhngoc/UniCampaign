package com.unitel.unicampaign.api.segment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.AudienceRequests;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.segment.EventAttribute;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentAttribute;
import com.unitel.unicampaign.domain.segment.SegmentCondition;
import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeDataType;
import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeGroup;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.segment.SegmentMemberStore.MemberRow;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.domain.segment.SubtractSource;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** DTO tệp khách hàng — shape = FE Segment / SegmentAttribute / SegmentMember. */
public final class SegmentDtos {

    private SegmentDtos() {
    }

    /**
     * {@code errorMessage} chỉ có khi FAILED. {@code referencedBy} = số chiến dịch dùng tệp ở mọi trạng thái (xoá được khi
     * = 0, SRS BR-10.1). {@code archivable} = READY và không còn chiến dịch chưa kết thúc dùng tệp (SRS BR-10.3) — FE
     * dùng để hiện nút Lưu trữ, không tự tính lại quy tắc. {@code subtract}: tệp gốc A và các tệp loại trừ B (id + tên lúc
     * tạo) của tệp SUBTRACT; vắng mặt với loại khác. {@code snapshotDay}: ngày ảnh chụp thuê bao dùng khi dựng tệp Từ
     * thuộc tính (vắng mặt với loại khác, hoặc khi lúc dựng chưa có dữ liệu thuê bao).
     */
    public record SegmentDto(Long id, String name, String description, SegmentType type, SegmentSource source,
                             SegmentStatus status, long totalUsers, String fileName, List<SegmentCondition> conditions,
                             long referencedBy, boolean archivable, OffsetDateTime createdAt, String createdBy,
                             OffsetDateTime updatedAt,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String errorMessage,
                             @JsonInclude(JsonInclude.Include.NON_NULL) ImportStatsDto importStats,
                             @JsonInclude(JsonInclude.Include.NON_NULL) SubtractSource subtract,
                             @JsonInclude(JsonInclude.Include.NON_NULL) LocalDate snapshotDay,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Audience.Request audience) {

        public static SegmentDto from(Segment s, long referencedBy, long activeReferencedBy) {
            return new SegmentDto(s.getId(), s.getName(), s.getDescription(), s.getType(), s.getSource(), s.getStatus(),
                    s.getTotalUsers(), s.getFileName(), s.getConditions() == null ? List.of() : s.getConditions(),
                    referencedBy, s.getStatus() == SegmentStatus.READY && activeReferencedBy == 0,
                    Times.toOffset(s.getCreatedAt()), s.getCreatedBy(), Times.toOffset(s.getUpdatedAt()),
                    s.getErrorMessage(), ImportStatsDto.of(s), s.getSubtractSource(), s.getSnapshotDay(),
                    s.getAudienceRequest());
        }
    }

    /**
     * Kết quả import tệp FILE / nạp tệp AUDIENCE (BCCS3): totalRows = valid + duplicate + invalid + filtered ({@code filtered}
     * từ V36: số hợp lệ bị loại vì ngoài đầu số Unitel / ACT_STATUS bị chặn, BR-11.7 ý 3). Vắng mặt với tệp QUERY,
     * tệp import trước V13 và tệp AUDIENCE chưa nạp xong.
     */
    public record ImportStatsDto(int totalRows, long valid, int duplicate, int invalid, int filtered) {

        static ImportStatsDto of(Segment s) {
            if (s.getImportTotalRows() == null) {
                return null;
            }
            return new ImportStatsDto(s.getImportTotalRows(), s.getTotalUsers(),
                    s.getImportDuplicateRows() == null ? 0 : s.getImportDuplicateRows(),
                    s.getImportInvalidRows() == null ? 0 : s.getImportInvalidRows(),
                    s.getImportFilteredRows() == null ? 0 : s.getImportFilteredRows());
        }
    }

    /** options vắng mặt khi nhập tự do — FE coi mảng rỗng là "có danh sách" và hiện ô chọn trống. */
    public record SegmentAttributeDto(String field, AttributeGroup group, AttributeDataType dataType,
                                      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> options) {
        /** {@code options}: giá trị thật của ngày dữ liệu mới nhất cho thuộc tính dạng danh sách (rỗng = nhập tự do). */
        public static SegmentAttributeDto from(SegmentAttribute a, List<String> options) {
            return new SegmentAttributeDto(a.field(), a.group(), a.dataType(), a.listed() && options != null ? options : List.of());
        }

        /** Thuộc tính sự kiện (điều kiện hành trình): group / dataType EVENT, giá trị nhập tự do (mã gói…). */
        public static SegmentAttributeDto from(EventAttribute a) {
            return new SegmentAttributeDto(a.field(), AttributeGroup.EVENT, AttributeDataType.EVENT, List.of());
        }
    }

    /**
     * recipientKey = 12 ký tự đầu SHA-256(ISDN) — khoá ẩn danh ổn định; phone che giữa. Khoá của {@code attributes} là
     * tên trường {@link com.unitel.unicampaign.domain.segment.SegmentAttribute} nên FE dùng chung nhãn {@code attr.*}.
     */
    public record SegmentMemberDto(String recipientKey, String phone, Map<String, Object> attributes) {
        public static SegmentMemberDto from(MemberRow r) {
            Map<String, Object> attrs = new LinkedHashMap<>();
            if (r.province() != null) {
                attrs.put("province_code_active", r.province());
            }
            if (r.packageCode() != null) {
                attrs.put("real_package_data", r.packageCode());
            }
            if (r.gVolume() != null) {
                attrs.put("g_volume", r.gVolume());
            }
            return new SegmentMemberDto(key(r.isdn()), IsdnNormalizer.mask(r.isdn()), attrs);
        }

        static String key(String isdn) {
            try {
                byte[] h = MessageDigest.getInstance("SHA-256").digest(isdn.getBytes(StandardCharsets.UTF_8));
                return HexFormat.of().formatHex(h).substring(0, 12);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Tạo tệp QUERY bằng JSON. Tệp FILE tải lên qua POST /segments/import (multipart). */
    public record CreateSegmentRequest(
            @NotBlank @Size(max = SegmentService.NAME_MAX) String name,
            @Size(max = 1000) String description,
            @NotNull SegmentType type,
            @Size(max = 20) List<SegmentCondition> conditions) {
    }

    /** Phép trừ tệp A − B (SRS UC-11, BR-11.4): tạo tệp SUBTRACT. */
    /**
     * Tạo tệp từ BCCS3 Audience API: {@code request} = bảng, các cột chọn (đúng 1 cột targetField PHONE) và điều kiện —
     * kiểm cục bộ rồi verify với BCCS3 trước khi lưu.
     */
    public record AudienceSegmentRequest(
            @NotBlank @Size(max = SegmentService.NAME_MAX) String name,
            @Size(max = 1000) String description,
            @NotNull AudienceRequests.RawRequest request) {
    }

    /** Nguồn BCCS3 có dùng được để tạo tệp không (đã cấu hình và đang bật). */
    public record AudienceAvailabilityDto(boolean configured, boolean enabled) {
    }

    public record AudienceColumnDto(String name, Audience.DataType dataType) {
    }

    public record AudienceVerifyDto(boolean valid, String message) {
    }

    public record SubtractSegmentRequest(
            @NotBlank @Size(max = SegmentService.NAME_MAX) String name,
            @Size(max = 1000) String description,
            Long baseSegmentId,
            @Size(max = 100) List<Long> excludeSegmentIds) {
    }

    /** Nút Ước tính của phép trừ tệp: số thuê bao còn lại của A − B. */
    public record SubtractEstimateRequest(Long baseSegmentId, @Size(max = 100) List<Long> excludeSegmentIds) {
    }

    public record EstimateRequest(@NotNull @Size(min = 1, max = 20) List<SegmentCondition> conditions) {
    }

    /** {@code snapshotDay}: ngày dữ liệu thuê bao đã đếm (null = chưa nạp ngày nào, hoặc phép trừ tệp). */
    public record EstimateResponse(long estimatedCount, @JsonInclude(JsonInclude.Include.NON_NULL) LocalDate snapshotDay) {
        public EstimateResponse(long estimatedCount) {
            this(estimatedCount, null);
        }
    }

    /** Ngày ảnh chụp thuê bao mới nhất (nguồn tệp Từ thuộc tính) và số thuê bao ngày đó; null = chưa có dữ liệu. */
    public record SubscriberSnapshotDto(LocalDate day, Long rowCount) {
    }

    /** Câu SELECT của điều kiện lọc, giá trị đã điền sẵn — chỉ để xem (BE luôn chạy bản bind tham số). */
    public record SqlPreviewResponse(String sql) {
    }

    /** Tạo lại tệp QUERY FAILED. {@code conditions} vắng mặt / null = dựng lại với điều kiện đã lưu. */
    public record RebuildSegmentRequest(@Size(min = 1, max = 20) List<SegmentCondition> conditions) {
    }

    public record BulkDeleteRequest(@NotEmpty @Size(max = 200) List<@NotNull Long> ids) {
    }
}
