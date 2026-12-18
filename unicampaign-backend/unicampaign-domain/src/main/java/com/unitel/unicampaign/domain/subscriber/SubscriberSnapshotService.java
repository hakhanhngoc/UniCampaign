package com.unitel.unicampaign.domain.subscriber;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.subscriber.SnapshotWriter.Result;
import com.unitel.unicampaign.domain.subscriber.SnapshotWriter.Source;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotStore.DayRow;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

/**
 * Ảnh chụp thuê bao hằng ngày (V20) — nguồn dữ liệu của tệp khách hàng Từ thuộc tính. Hai đường nạp: tiến trình đồng bộ
 * cách nạp DAY_PARTITION ({@code SyncEngine}) và file CSV SUPER_ADMIN tải lên ({@link #importFile}). Cả hai ghi qua
 * {@link SnapshotWriter} trong MỘT giao dịch rồi giữ {@code retention-days} ngày mới nhất.
 */
@Service
@Slf4j
public class SubscriberSnapshotService {

    /** 2 giờ cho một câu lệnh khi nạp (pool chính đặt socketTimeout 30 s cho request web). */
    static final int LOAD_NETWORK_TIMEOUT_MS = 2 * 60 * 60 * 1000;

    private final SubscriberSnapshotStore store;
    private final int retentionDays;

    public SubscriberSnapshotService(SubscriberSnapshotStore store,
                                     @Value("${unicampaign.subscriber-snapshot.retention-days:7}") int retentionDays) {
        this.store = store;
        this.retentionDays = Math.max(1, retentionDays);
    }

    public record Overview(int retentionDays, LocalDate latestDay, List<DayRow> days) {
    }

    public record ImportResult(Result result, List<LocalDate> pruned) {
    }

    public int retentionDays() {
        return retentionDays;
    }

    public Overview overview() {
        List<DayRow> days = store.days();
        return new Overview(retentionDays, days.isEmpty() ? null : days.getFirst().day(), days);
    }

    /** Ngày mới nhất kèm số thuê bao — nguồn tệp KH hiện trong hộp thoại tạo tệp; trống khi chưa nạp ngày nào. */
    public Optional<DayRow> latest() {
        return store.days().stream().findFirst();
    }

    /** Ngày dữ liệu mới nhất đã nạp xong (tệp KH đọc ngày này); trống khi chưa nạp ngày nào. */
    public Optional<LocalDate> latestDay() {
        return store.latestDay();
    }

    /** Danh sách chọn của ngày mới nhất (trường → giá trị); trống khi chưa có dữ liệu. */
    public Map<String, List<String>> latestOptions() {
        return store.latestDay().map(store::options).orElse(Map.of());
    }

    /** Mở bộ ghi trong giao dịch {@code tx} của người gọi (đồng bộ dữ liệu). */
    public SnapshotWriter openWriter(Connection tx, List<String> columns) throws SQLException {
        return SnapshotWriter.open(tx, store, columns, null);
    }

    /** Sau khi commit một lần nạp: gỡ ngày quá hạn. Không ném lỗi — lần nạp đã thành công. */
    public List<LocalDate> afterLoad() {
        try {
            return store.prune(retentionDays);
        } catch (RuntimeException e) {
            log.warn("[SNAPSHOT] dọn ngày cũ lỗi: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Nạp file CSV (UTF-8, dòng đầu là tên cột như nguồn all_report_stl_new; nhận cả .csv.gz). Ngày lấy từ cột {@code day};
     * file không có cột đó thì dùng {@code day} người dùng chọn. Mọi lỗi → 400, không thay đổi dữ liệu.
     */
    public ImportResult importFile(InputStream in, String fileName, LocalDate day, String user) {
        String name = fileName == null ? "" : fileName.trim();
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".csv") && !lower.endsWith(".csv.gz")) {
            throw invalid("error.INVALID_PARAM.snapshotFileType", "Chỉ nhận file .csv hoặc .csv.gz");
        }
        Result result;
        try (InputStream raw = lower.endsWith(".gz") ? new GZIPInputStream(new BufferedInputStream(in)) : in;
             CsvRecordReader csv = new CsvRecordReader(new InputStreamReader(raw, StandardCharsets.UTF_8.newDecoder()
                     .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)))) {
            List<String> header = csv.next();
            if (header == null) {
                throw invalid("error.INVALID_PARAM.snapshotEmpty", "File không có dữ liệu");
            }
            List<String> columns = header.stream().map(SubscriberSnapshotService::column).toList();
            if (day == null && !columns.contains("day")) {
                throw invalid("error.INVALID_PARAM.snapshotNoDay", "File không có cột day — chọn ngày dữ liệu khi tải lên");
            }
            result = load(csv, columns, day, name, user);
        } catch (CharacterCodingException e) {
            throw invalid("error.INVALID_PARAM.snapshotEncoding", "File phải là CSV mã hoá UTF-8");
        } catch (IOException e) {
            throw invalid("error.INVALID_PARAM.snapshotRead", "Không đọc được file: " + e.getMessage(), e.getMessage());
        }
        List<LocalDate> pruned = afterLoad();
        log.info("[SNAPSHOT] {} tải file '{}': {} dòng, bỏ {} dòng, ngày {}", user, name, result.rows(), result.skipped(),
                result.days().stream().map(d -> d.day().toString()).toList());
        return new ImportResult(result, pruned);
    }

    private Result load(CsvRecordReader csv, List<String> columns, LocalDate day, String fileName, String user)
            throws IOException {
        try (Connection tx = store.dataSource().getConnection()) {
            tx.setNetworkTimeout(Runnable::run, LOAD_NETWORK_TIMEOUT_MS);
            boolean auto = tx.getAutoCommit();
            tx.setAutoCommit(false);
            try {
                SnapshotWriter w = SnapshotWriter.open(tx, store, columns, day);
                List<String> rec;
                while ((rec = csv.next()) != null) {
                    if (rec.size() != columns.size()) {
                        throw new IllegalArgumentException("Dòng " + csv.lineOfLastRecord() + " có " + rec.size()
                                + " ô, tiêu đề có " + columns.size() + " cột");
                    }
                    w.write(rec.toArray(), csv.lineOfLastRecord());
                }
                if (w.rowsRead() == 0) {
                    throw invalid("error.INVALID_PARAM.snapshotEmpty", "File không có dữ liệu");
                }
                Result r = w.finish(Source.UPLOAD, fileName, user);
                if (r.rows() == 0) {
                    throw invalid("error.INVALID_PARAM.snapshotNoValidRow", "Không có dòng nào có ISDN hợp lệ");
                }
                tx.commit();
                return r;
            } catch (IllegalArgumentException e) {
                tx.rollback();
                throw invalid("error.INVALID_PARAM.snapshotRow", e.getMessage(), e.getMessage());
            } catch (SQLException | IOException | RuntimeException e) {
                tx.rollback();                                 // setAutoCommit(true) ở finally sẽ commit nếu không rollback trước
                throw e;
            } finally {
                tx.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            log.warn("[SNAPSHOT] nạp file '{}' lỗi: {}", fileName, e.getMessage());
            throw new UniCampaignException(ErrorCode.INTERNAL_ERROR, "Lỗi ghi dữ liệu thuê bao: " + e.getMessage());
        }
    }

    /** Tên cột: bỏ BOM / khoảng trắng / tiền tố {@code bảng.} (Hive xuất {@code all_report_stl_new.isdn}), chữ thường. */
    static String column(String raw) {
        String c = raw == null ? "" : raw.replace("\uFEFF", "").trim();
        int dot = c.lastIndexOf('.');
        if (dot >= 0) {
            c = c.substring(dot + 1);
        }
        return c.toLowerCase(Locale.ROOT);
    }

    private static UniCampaignException invalid(String key, String message, Object... args) {
        return UniCampaignException.withKey(ErrorCode.INVALID_PARAM, key, message, args);
    }
}
