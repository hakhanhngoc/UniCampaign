package com.unitel.unicampaign.api.segment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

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

    /** {@code errorMessage} (ngoài contract FE) chỉ có khi FAILED. */
    public record SegmentDto(Long id, String name, String description, SegmentType type, SegmentSource source,
                             SegmentStatus status, long totalUsers, String fileName, List<SegmentCondition> conditions,
                             long referencedBy, OffsetDateTime createdAt, String createdBy, OffsetDateTime updatedAt,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String errorMessage,
                             @JsonInclude(JsonInclude.Include.NON_NULL) ImportStatsDto importStats) {

        public static SegmentDto from(Segment s, long referencedBy) {
            return new SegmentDto(s.getId(), s.getName(), s.getDescription(), s.getType(), s.getSource(), s.getStatus(),
                    s.getTotalUsers(), s.getFileName(), s.getConditions() == null ? List.of() : s.getConditions(),
                    referencedBy, Times.toOffset(s.getCreatedAt()), s.getCreatedBy(), Times.toOffset(s.getUpdatedAt()),
                    s.getErrorMessage(), ImportStatsDto.of(s));
        }
    }

    /**
     * Kết quả import tệp FILE: totalRows = valid + duplicate + invalid. Vắng mặt với tệp QUERY và tệp import trước V13.
     */
    public record ImportStatsDto(int totalRows, long valid, int duplicate, int invalid) {

        static ImportStatsDto of(Segment s) {
            if (s.getImportTotalRows() == null) {
                return null;
            }
            return new ImportStatsDto(s.getImportTotalRows(), s.getTotalUsers(),
                    s.getImportDuplicateRows() == null ? 0 : s.getImportDuplicateRows(),
                    s.getImportInvalidRows() == null ? 0 : s.getImportInvalidRows());
        }
    }

    /** options vắng mặt khi nhập tự do — FE coi mảng rỗng là "có danh sách" và hiện ô chọn trống. */
    public record SegmentAttributeDto(String field, AttributeGroup group, AttributeDataType dataType,
                                      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> options) {
        public static SegmentAttributeDto from(SegmentAttribute a) {
            return new SegmentAttributeDto(a.field(), a.group(), a.dataType(), a.options());
        }

        /** Thuộc tính sự kiện (điều kiện hành trình): group / dataType EVENT, giá trị nhập tự do (mã gói…). */
        public static SegmentAttributeDto from(EventAttribute a) {
            return new SegmentAttributeDto(a.field(), AttributeGroup.EVENT, AttributeDataType.EVENT, List.of());
        }
    }

    /** recipientKey = 12 ký tự đầu SHA-256(ISDN) — khoá ẩn danh ổn định; phone che giữa. */
    public record SegmentMemberDto(String recipientKey, String phone, Map<String, Object> attributes) {
        public static SegmentMemberDto from(MemberRow r) {
            Map<String, Object> attrs = new LinkedHashMap<>();
            if (r.province() != null) {
                attrs.put("province", r.province());
            }
            if (r.packageCode() != null) {
                attrs.put("package", r.packageCode());
            }
            if (r.gVolume() != null) {
                attrs.put("g_volume_gb", r.gVolume());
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
            @NotBlank @Size(max = 255) String name,
            @Size(max = 1000) String description,
            @NotNull SegmentType type,
            @Size(max = 20) List<SegmentCondition> conditions) {
    }

    public record EstimateRequest(@NotNull @Size(min = 1, max = 20) List<SegmentCondition> conditions) {
    }

    public record EstimateResponse(long estimatedCount) {
    }

    /** Câu SELECT của điều kiện lọc, giá trị đã điền sẵn — chỉ để xem (BE luôn chạy bản bind tham số). */
    public record SqlPreviewResponse(String sql) {
    }

    public record BulkDeleteRequest(@NotEmpty @Size(max = 200) List<@NotNull Long> ids) {
    }
}
