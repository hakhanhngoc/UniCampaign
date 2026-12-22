package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.AudienceException;
import com.unitel.unicampaign.domain.audience.Bccs3Gateway;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Nạp tệp AUDIENCE (chạy nền sau commit, gọi từ {@link SegmentBuildListener}): stream NDJSON từ BCCS3 Audience API,
 * lấy cột số thuê bao (targetField PHONE), chuẩn hoá bằng {@link IsdnNormalizer}, bỏ trùng, ghi LADS_SEGMENT_MEMBER
 * theo lô {@value #BATCH} số (mỗi lô một transaction ngắn). Không bọc cả lần nạp trong một transaction — stream có thể
 * kéo dài nhiều phút. BCCS3 không có offset nên mỗi lần nạp (kể cả tạo lại) đều xoá thành viên cũ và đọc lại từ đầu.
 * Giới hạn {@link SegmentFileParser#MAX_ROWS} dòng như import file; vượt → FAILED. Lỗi bất kỳ → xoá thành viên đã nạp
 * dở, FAILED kèm lý do.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AudienceSegmentImporter {

    static final int BATCH = 1000;
    /** Ghi tiến độ (TOTAL_USERS) sau mỗi N lô để màn hình thấy số tăng dần. */
    static final int PROGRESS_EVERY = 5;

    private final SegmentService segments;
    private final SegmentMemberStore members;
    private final Bccs3SourceService source;
    private final Bccs3Gateway gateway;

    /** Kết quả vượt giới hạn — ném từ trong handler để dừng stream. */
    static final class TooManyRows extends RuntimeException {
        TooManyRows() {
            super("Danh sách BCCS3 trả về vượt quá " + SegmentFileParser.MAX_ROWS
                    + " dòng — thu hẹp điều kiện rồi tạo lại tệp", null, false, false);
        }
    }

    /**
     * @return {@code false} nếu tệp không phải AUDIENCE đang BUILDING (để listener chuyển sang dựng thường); {@code true}
     *         khi đã xử lý (READY hoặc FAILED)
     */
    public boolean build(long segmentId) {
        Optional<Segment> found = segments.audienceToBuild(segmentId);
        if (found.isEmpty()) {
            return false;
        }
        Audience.Request request = found.get().getAudienceRequest();
        if (request == null || request.phoneColumn() == null) {
            members.deleteMembers(segmentId);
            segments.markFailed(segmentId, "Tệp thiếu cấu hình BCCS3 (bảng / cột số thuê bao)");
            return true;
        }
        Batch batch = new Batch(segmentId, request.phoneColumn().columnName());
        try {
            Bccs3Gateway.Target target = source.streamTarget();
            members.deleteMembers(segmentId);
            log.info("[AUDIENCE] nạp tệp #{} từ BCCS3 bảng {}", segmentId, request.tableName());
            gateway.stream(target, request, batch::accept);
            batch.flush();
            segments.finishAudience(segmentId, (int) batch.rows, (int) batch.invalid, batch.loaded);
        } catch (RuntimeException e) {
            String reason = e instanceof AudienceException ae ? reason(ae) : String.valueOf(e.getMessage());
            log.warn("[AUDIENCE] tệp #{} lỗi sau {} dòng: {}", segmentId, batch.rows, reason);
            try {
                members.deleteMembers(segmentId);
            } catch (RuntimeException cleanup) {
                log.warn("[AUDIENCE] tệp #{} không xoá được thành viên nạp dở: {}", segmentId, cleanup.getMessage());
            }
            segments.markFailed(segmentId, reason);
        }
        return true;
    }

    private static String reason(AudienceException e) {
        String what = switch (e.kind()) {
            case UNAUTHORIZED -> "BCCS3 từ chối API key";
            case BAD_REQUEST -> "BCCS3 từ chối điều kiện lọc";
            case TIMEOUT -> "BCCS3 quá thời gian chờ";
            case UNAVAILABLE -> "Không gọi được BCCS3";
            case PROTOCOL -> "BCCS3 trả dữ liệu sai định dạng";
        };
        return e.getMessage() == null || e.getMessage().isBlank() ? what : what + ": " + e.getMessage();
    }

    /**
     * Số thuê bao của một dòng NDJSON: ưu tiên key PHONE (targetField), sau đó tên cột gốc (không phân biệt hoa
     * thường). Số dạng Number (BCCS3 trả cột số) đổi sang chuỗi chữ số trước khi chuẩn hoá.
     */
    static Optional<String> phoneOf(Map<String, Object> row, String phoneColumn) {
        Object v = row.get(Audience.PHONE);
        if (v == null) {
            v = row.get(phoneColumn);
        }
        if (v == null) {
            String lower = phoneColumn.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, Object> e : row.entrySet()) {
                String k = e.getKey();
                if (k != null && (k.equalsIgnoreCase(Audience.PHONE) || k.toLowerCase(Locale.ROOT).equals(lower))) {
                    v = e.getValue();
                    break;
                }
            }
        }
        if (v == null) {
            return Optional.empty();
        }
        String raw = v instanceof Number n ? new java.math.BigDecimal(n.toString()).toPlainString() : v.toString();
        return IsdnNormalizer.normalize(raw);
    }

    /** Gom số thuê bao thành lô; trùng trong lô bỏ bằng Set, trùng với lô trước bỏ bằng ON CONFLICT DO NOTHING. */
    private final class Batch {
        final long segmentId;
        final String phoneColumn;
        final Set<String> phones = new LinkedHashSet<>();
        long rows;
        long invalid;
        int loaded;
        int flushes;

        Batch(long segmentId, String phoneColumn) {
            this.segmentId = segmentId;
            this.phoneColumn = phoneColumn;
        }

        void accept(Map<String, Object> row) {
            if (++rows > SegmentFileParser.MAX_ROWS) {
                throw new TooManyRows();
            }
            Optional<String> phone = phoneOf(row, phoneColumn);
            if (phone.isPresent()) {
                phones.add(phone.get());
            } else {
                invalid++;
            }
            if (phones.size() >= BATCH) {
                flush();
            }
        }

        void flush() {
            if (phones.isEmpty()) {
                return;
            }
            loaded += members.insertBatch(segmentId, phones);
            phones.clear();
            if (++flushes % PROGRESS_EVERY == 0) {
                segments.audienceProgress(segmentId, loaded);
            }
        }
    }
}
