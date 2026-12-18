package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.sync.SyncDependencyService.CheckResult;
import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunBy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import com.unitel.unicampaign.domain.sync.SyncEnums.SourceType;
import com.unitel.unicampaign.domain.subscriber.SnapshotWriter;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Chạy tiến trình đồng bộ (chuyển từ BOC SyncEngine, viết lại cho đích PostgreSQL):
 * mở kết nối nguồn → chạy câu SELECT → nạp vào bảng đích theo cách nạp, mọi bước xoá + INSERT trong MỘT transaction
 * trên đích (lỗi giữa chừng = rollback, bảng đích luôn nhất quán; người đọc thấy dữ liệu cũ tới lúc commit).
 *
 * <p>Khác BOC:
 * <ul>
 *   <li>Đọc nguồn theo luồng (fetch size) và ghi lô ngay — BOC dồn toàn bộ kết quả vào RAM, không chịu được bảng
 *       hàng triệu dòng như all_report_stl_new.</li>
 *   <li>Đích là PostgreSQL: cột lấy từ information_schema; DDL tạo bảng sinh từ kiểu JDBC nên dùng được với mọi
 *       loại nguồn (BOC chỉ cho nguồn Oracle); giá trị được đổi theo kiểu cột đích ({@link SyncValueCoercer}).</li>
 *   <li>Đóng lần chạy và cập nhật tiến trình bằng câu UPDATE có điều kiện, không ghi đè dữ liệu người dùng vừa sửa.</li>
 * </ul>
 *
 * <p>Hai pha như BOC: {@link #start} (đồng bộ, dưới 1 giây: kiểm tra, ghi lần chạy RUNNING hoặc BLOCKED) rồi
 * {@link #continueRun} (nạp dữ liệu — chạy nền qua {@link SyncRunner}, hoặc ngay trong luồng Quartz khi chạy theo lịch).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SyncEngine {

    static final int FETCH_SIZE = 2_000;
    static final int BATCH_SIZE = 1_000;
    static final long PROGRESS_EVERY = 50_000;
    /** Cột số thuê bao của bảng sự kiện {@code lads_stg_*} — chuẩn hoá khi nạp (xem {@link #insert}). */
    static final String ISDN = "isdn";
    /** 2 giờ cho một câu lệnh trên bảng đích (DELETE toàn bảng, lô INSERT). */
    static final int TARGET_NETWORK_TIMEOUT_MS = 2 * 60 * 60 * 1000;

    /** Kiểu đích cần bind dạng "không rõ kiểu" để PostgreSQL tự ép từ chuỗi. */
    private static final Set<String> UNTYPED_STRING_TARGETS = Set.of("uuid", "json", "jsonb", "inet", "cidr",
            "interval", "time without time zone", "time with time zone", "USER-DEFINED");

    private final SyncProcessRepository processRepo;
    private final SyncRunHistoryRepository historyRepo;
    private final DbConnectionRepository dbRepo;
    private final SyncDependencyService dependencies;
    private final SourceConnector sources;
    private final JdbcTemplate jdbc;
    private final SubscriberSnapshotService snapshots;

    /** Một cột trong câu INSERT (kể cả 2 cột meta). {@code existsInTarget} null khi bảng đích chưa có. */
    public record ColumnInfo(String name, String typeLabel, Boolean existsInTarget, boolean meta) {
    }

    /** Xem trước: câu INSERT + câu dọn theo cách nạp, ánh xạ cột, DDL tạo bảng nếu bảng đích chưa có. */
    public record SqlPreview(String insertSql, String cleanupSql, List<ColumnInfo> mapping, LoadStrategy strategy,
                             boolean targetExists, String createTableDdl, boolean canCreateTarget,
                             String cannotCreateReason) {
    }

    private record SourceColumn(int index, String name, int jdbcType, String typeLabel, String pgType) {
    }

    // ═════════════════════ Xem trước / tạo bảng đích ═════════════════════

    /** Chỉ đọc metadata cột của câu SELECT trên nguồn — không nạp dữ liệu. Nguồn lỗi → 400 SYNC_SOURCE_ERROR. */
    public SqlPreview preview(long processId) {
        SyncProcess p = process(processId);
        DbConnection db = database(p.getDatabaseId());
        String sql = requireSql(p);
        String target = SyncSql.normalizeTarget(p.getTargetTable());
        List<SourceColumn> src = readSourceColumns(db, sql);

        Map<String, String> targetCols = targetColumns(target);
        boolean exists = !targetCols.isEmpty();
        boolean hasRunId = !exists || targetCols.containsKey(SyncSql.META_RUN_ID);
        boolean hasSnapshot = !exists || targetCols.containsKey(SyncSql.META_SNAPSHOT_DATE);

        List<ColumnInfo> mapping = new ArrayList<>();
        for (SourceColumn c : src) {
            mapping.add(new ColumnInfo(c.name(), c.typeLabel(), exists ? targetCols.containsKey(c.name()) : null, false));
        }
        if (hasRunId) {
            mapping.add(new ColumnInfo(SyncSql.META_RUN_ID, "BIGINT", exists ? Boolean.TRUE : null, true));
        }
        if (hasSnapshot) {
            mapping.add(new ColumnInfo(SyncSql.META_SNAPSHOT_DATE, "DATE", exists ? Boolean.TRUE : null, true));
        }
        List<String> names = src.stream().map(SourceColumn::name).toList();
        if (p.getLoadStrategy() == LoadStrategy.DAY_PARTITION && exists) {
            // Ảnh chụp thuê bao: cột nguồn không có trong bảng (thông tin định danh…) bị bỏ qua, không phải lỗi
            List<ColumnInfo> snapMapping = src.stream()
                    .map(c -> new ColumnInfo(c.name(), c.typeLabel(), targetCols.containsKey(c.name()), false)).toList();
            return new SqlPreview(SnapshotWriter.insertSql(names.stream().filter(targetCols::containsKey).toList()),
                    SyncSql.cleanupSql(target, LoadStrategy.DAY_PARTITION, null, false, List.of()),
                    snapMapping, LoadStrategy.DAY_PARTITION, true, null, false, "Bảng đích đã tồn tại");
        }
        List<Long> stale = p.getLoadStrategy() == LoadStrategy.APPEND_ALL && hasRunId
                ? historyRepo.findFailedAndUnsupersededRunIds(p.getId()) : List.of();
        return new SqlPreview(
                SyncSql.insertSql(target, names, hasRunId, hasSnapshot),
                SyncSql.cleanupSql(target, p.getLoadStrategy(), today(), hasRunId, stale),
                mapping, p.getLoadStrategy(), exists,
                exists ? null : SyncSql.createTableDdl(target, names, src.stream().map(SourceColumn::pgType).toList()),
                !exists, exists ? "Bảng đích đã tồn tại" : null);
    }

    /** Tạo bảng đích theo DDL của bản xem trước. Bảng đã có → 400 SYNC_TARGET_INVALID. */
    public SqlPreview createTargetTable(long processId) {
        SqlPreview pv = preview(processId);
        if (pv.targetExists()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.exists",
                    "Bảng đích đã tồn tại");
        }
        try {
            jdbc.execute(pv.createTableDdl());
        } catch (DataAccessException e) {
            String raw = SourceConnector.abbreviate(e.getMostSpecificCause().getMessage());
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.createFailed",
                    "Tạo bảng đích thất bại: " + raw, raw);
        }
        log.info("[SYNC] tạo bảng đích cho tiến trình #{}:\n{}", processId, pv.createTableDdl());
        return preview(processId);
    }

    private List<SourceColumn> readSourceColumns(DbConnection db, String sql) {
        try (Connection src = sources.open(db)) {
            quietReadOnly(src);
            List<SourceColumn> cols = List.of();
            try (PreparedStatement ps = src.prepareStatement(sql)) {
                ResultSetMetaData md = null;
                try {
                    md = ps.getMetaData();
                } catch (SQLException unsupported) {
                    // Hive / một số driver không mô tả được câu chưa chạy → thử cách dưới
                }
                if (md != null && md.getColumnCount() > 0) {
                    cols = sourceColumns(md);
                }
            }
            if (cols.isEmpty() && db.getSourceType() != SourceType.ORACLE) {
                // Bọc LIMIT 0: nguồn chỉ lập kế hoạch, không quét bảng (Oracle không có LIMIT và lỗi với CTE bị bọc)
                try (Statement st = src.createStatement();
                     ResultSet rs = st.executeQuery("SELECT * FROM (" + sql + ") sync_preview LIMIT 0")) {
                    cols = sourceColumns(rs.getMetaData());
                } catch (SQLException e) {
                    log.debug("[SYNC] xem trước bằng LIMIT 0 không được: {}", e.getMessage());
                }
            }
            if (cols.isEmpty()) {
                try (Statement st = src.createStatement()) {
                    st.setMaxRows(1);
                    try (ResultSet rs = st.executeQuery(sql)) {
                        cols = sourceColumns(rs.getMetaData());
                    }
                }
            }
            if (cols.isEmpty()) {
                throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.noColumns",
                        "Câu SQL nguồn không trả về cột nào");
            }
            return cols;
        } catch (SQLException e) {
            throw SourceConnector.translate(e);
        }
    }

    /** Cột nguồn (bỏ run_id / snapshot_date — engine tự ghi giá trị chuẩn); trùng tên sau chuẩn hoá → 400. */
    private static List<SourceColumn> sourceColumns(ResultSetMetaData md) throws SQLException {
        List<SourceColumn> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            String name = SyncSql.normalizeColumn(md.getColumnLabel(i));
            if (SyncSql.isMeta(name)) {
                continue;
            }
            if (!seen.add(name)) {
                throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID,
                        "error.SYNC_TARGET_INVALID.duplicateColumn", "Cột nguồn '" + name + "' bị trùng", name);
            }
            final int col = i;
            int type = md.getColumnType(col);
            String typeName = md.getColumnTypeName(col);
            int precision = safe(() -> md.getPrecision(col));   // Hive / vài driver không báo độ chính xác
            int scale = safe(() -> md.getScale(col));
            out.add(new SourceColumn(col, name, type, SyncSql.typeLabel(typeName, precision, scale),
                    SyncSql.pgType(type, typeName, precision, scale)));
        }
        return out;
    }

    private interface IntSupplierEx {
        int get() throws SQLException;
    }

    private static int safe(IntSupplierEx s) {
        try {
            return s.get();
        } catch (SQLException | RuntimeException e) {
            return 0;
        }
    }

    /** Cột của bảng đích (tên → data_type) trong schema hiện hành; rỗng = bảng chưa có. */
    Map<String, String> targetColumns(String table) {
        Map<String, String> cols = new LinkedHashMap<>();
        jdbc.query("SELECT column_name, data_type FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND table_name = ? ORDER BY ordinal_position",
                rs -> {
                    cols.put(rs.getString(1).toLowerCase(Locale.ROOT), rs.getString(2));
                }, table);
        return cols;
    }

    // ═════════════════════ Chạy ═════════════════════

    /**
     * Pha 1: kiểm tra + mở lần chạy RUNNING (hoặc ghi BLOCKED nếu phụ thuộc chưa thoả). {@code force}: bỏ qua kiểm
     * tra phụ thuộc và thay lần chạy RUNNING đang treo (lần cũ bị đánh dấu FAILED).
     */
    public SyncRunHistory start(long processId, RunBy runBy, String user, Long retryOf, boolean force) {
        SyncProcess p = process(processId);
        if (p.isArchived()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.process",
                    "Tiến trình đã lưu trữ — khôi phục trước khi sửa hoặc chạy");
        }
        LocalDate snapshotDate = today();
        if (retryOf != null) {
            snapshotDate = historyRepo.findById(retryOf).map(SyncRunHistory::getSnapshotDate).orElse(snapshotDate);
        }
        Optional<SyncRunHistory> running = historyRepo
                .findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(processId, RunStatus.RUNNING);
        if (running.isPresent()) {
            SyncRunHistory r = running.get();
            if (!force) {
                throw UniCampaignException.withKey(ErrorCode.SYNC_ALREADY_RUNNING, "error.SYNC_ALREADY_RUNNING",
                        "Tiến trình đang chạy (lần chạy #" + r.getId() + "). Đợi xong hoặc chạy ép buộc",
                        String.valueOf(r.getId()));
            }
            historyRepo.closeIfRunning(r.getId(), RunStatus.FAILED, Instant.now(), r.getRowsAffected(),
                    "Bị thay bằng lần chạy ép buộc của " + (user == null ? "hệ thống" : user), r.getInsertSql(),
                    r.getCleanupSql());
        }
        if (!force) {
            CheckResult check = dependencies.check(processId);
            if (!check.satisfied()) {
                log.info("[SYNC] tiến trình #{} BLOCKED: {}", processId, check.reason());
                return historyRepo.save(newRun(processId, RunStatus.BLOCKED, runBy, user, snapshotDate, retryOf,
                        check.reason()));
            }
        }
        try {
            return historyRepo.saveAndFlush(newRun(processId, RunStatus.RUNNING, runBy, user, snapshotDate, retryOf, null));
        } catch (DataIntegrityViolationException e) {
            // index LADS_SYNC_HIST_ONE_RUNNING_UX: lần chạy khác vừa mở cùng lúc
            throw UniCampaignException.withKey(ErrorCode.SYNC_ALREADY_RUNNING, "error.SYNC_ALREADY_RUNNING",
                    "Tiến trình đang chạy. Đợi xong hoặc chạy ép buộc", "?");
        }
    }

    /** Pha 2: nạp dữ liệu và đóng lần chạy (SUCCESS / FAILED). Không ném lỗi — mọi lỗi ghi vào lịch sử. */
    public void continueRun(long historyId) {
        SyncRunHistory h = historyRepo.findById(historyId).orElse(null);
        if (h == null || h.getStatus() != RunStatus.RUNNING) {
            return;
        }
        LoadContext ctx = new LoadContext();
        try {
            SyncProcess p = process(h.getProcessId());
            long rows = load(p, h, ctx);
            close(h, RunStatus.SUCCESS, rows, null, ctx);
            log.info("[SYNC] tiến trình #{} '{}' xong: {} dòng ({}, lần chạy #{})", p.getId(), p.getName(), rows,
                    h.getRunBy(), h.getId());
        } catch (Exception e) {
            String msg = describe(e, ctx);
            log.warn("[SYNC] tiến trình #{} lần chạy #{} lỗi: {}", h.getProcessId(), h.getId(), msg,
                    e instanceof UniCampaignException ? null : e);
            close(h, RunStatus.FAILED, null, msg, ctx);
        }
    }

    /** Chạy theo lịch (luồng Quartz): bỏ qua nếu tiến trình đã tắt / lưu trữ / đang chạy. */
    public void runScheduled(long processId) {
        SyncProcess p = processRepo.findById(processId).orElse(null);
        if (p == null || !p.isScheduled()) {
            log.info("[SYNC] bỏ qua lịch của tiến trình #{}: đã xoá, tắt hoặc lưu trữ", processId);
            return;
        }
        SyncRunHistory h;
        try {
            h = start(processId, RunBy.SCHEDULER, null, null, false);
        } catch (UniCampaignException e) {
            log.warn("[SYNC] lịch của tiến trình #{} không chạy: {}", processId, e.getMessage());
            return;
        }
        if (h.getStatus() == RunStatus.RUNNING) {
            continueRun(h.getId());
        }
    }

    /** Lần chạy chưa bắt đầu được (hàng đợi đầy…) → đóng FAILED. */
    public void failRun(long historyId, String message) {
        historyRepo.findById(historyId).ifPresent(h -> close(h, RunStatus.FAILED, null, message, new LoadContext()));
    }

    /** Khi BE khởi động: lần chạy còn RUNNING là của tiến trình BE trước bị ngắt → FAILED (giải phóng khoá chạy). */
    public int abandonStuckRuns() {
        int n = 0;
        for (SyncRunHistory h : historyRepo.findAllByStatus(RunStatus.RUNNING)) {
            try {
                close(h, RunStatus.FAILED, null, "Lần chạy bị ngắt vì BE khởi động lại", new LoadContext());
                n++;
            } catch (Exception e) {
                log.warn("[SYNC] không đóng được lần chạy #{}: {}", h.getId(), e.getMessage());
            }
        }
        if (n > 0) {
            log.warn("[SYNC] {} lần chạy còn RUNNING từ lần khởi động trước đã chuyển FAILED", n);
        }
        return n;
    }

    // ═════════════════════ Nạp dữ liệu ═════════════════════

    /** Câu SQL đã dựng + số dòng đã đọc — giữ lại để ghi vào lịch sử cả khi lỗi. */
    static final class LoadContext {
        String insertSql;
        String cleanupSql;
        long rows;
    }

    private long load(SyncProcess p, SyncRunHistory h, LoadContext ctx) throws SQLException {
        DbConnection db = database(p.getDatabaseId());
        String sql = requireSql(p);
        String target = SyncSql.normalizeTarget(p.getTargetTable());
        LoadStrategy strategy = p.getLoadStrategy();
        LocalDate snapshot = h.getSnapshotDate() != null ? h.getSnapshotDate() : today();
        if (strategy == LoadStrategy.DAY_PARTITION) {
            return loadSnapshot(p, h, ctx, db, sql, target);
        }

        Map<String, String> targetCols = targetColumns(target);
        if (targetCols.isEmpty()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.notExists",
                    "Bảng đích '" + target + "' chưa tồn tại — tạo bảng trước khi chạy", target);
        }
        boolean hasRunId = targetCols.containsKey(SyncSql.META_RUN_ID);
        boolean hasSnapshot = targetCols.containsKey(SyncSql.META_SNAPSHOT_DATE);
        if (strategy == LoadStrategy.APPEND_SNAPSHOT && !hasSnapshot) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.snapshotColumn",
                    "Cách nạp APPEND_SNAPSHOT cần cột snapshot_date trong bảng đích");
        }
        List<Long> stale = strategy == LoadStrategy.APPEND_ALL && hasRunId
                ? historyRepo.findFailedAndUnsupersededRunIds(p.getId()) : List.of();
        ctx.cleanupSql = SyncSql.cleanupSql(target, strategy, snapshot, hasRunId, stale);

        DataSource ds = jdbc.getDataSource();
        if (ds == null) {
            throw new IllegalStateException("Không có DataSource đích");
        }
        Connection src = openSource(db);
        try (src; Connection tgt = ds.getConnection()) {
            // Pool chính đặt socketTimeout 30s cho request web; DELETE hàng triệu dòng lâu hơn thế. Hikari tự đặt lại
            // network timeout khi kết nối trả về pool.
            tgt.setNetworkTimeout(Runnable::run, TARGET_NETWORK_TIMEOUT_MS);
            prepareSource(src, db.getSourceType());
            Statement st = sourceStatement(src);
            ResultSet rs = sourceQuery(st, sql);
            try (st; rs) {
                List<SourceColumn> cols = sourceColumns(rs.getMetaData());
                List<String> missing = cols.stream().map(SourceColumn::name).filter(c -> !targetCols.containsKey(c)).toList();
                if (!missing.isEmpty()) {
                    throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID,
                            "error.SYNC_TARGET_INVALID.missingColumns", "Bảng đích không có cột: " + String.join(", ", missing)
                                    + " — đặt alias cột SELECT trùng tên cột đích", String.join(", ", missing));
                }
                ctx.insertSql = SyncSql.insertSql(target, cols.stream().map(SourceColumn::name).toList(), hasRunId, hasSnapshot);
                String[] types = cols.stream().map(c -> targetCols.get(c.name())).toArray(String[]::new);
                int isdnCol = SyncSql.isEventStaging(target) ? cols.stream().map(SourceColumn::name).toList().indexOf(ISDN) : -1;

                boolean autoCommit = tgt.getAutoCommit();
                tgt.setAutoCommit(false);
                try {
                    cleanup(tgt, target, strategy, snapshot, hasRunId, stale);
                    long rows = insert(tgt, ctx, rs, cols, types, isdnCol, h.getId(), snapshot, hasRunId, hasSnapshot);
                    tgt.commit();
                    return rows;
                } catch (SQLException | RuntimeException e) {
                    try {
                        tgt.rollback();
                    } catch (SQLException ignored) {
                        // giữ lỗi gốc
                    }
                    throw e;
                } finally {
                    try {
                        tgt.setAutoCommit(autoCommit);
                    } catch (SQLException ignored) {
                        // kết nối trả về pool, Hikari tự đặt lại
                    }
                }
            }
        }
    }

    /**
     * DAY_PARTITION: nạp vào ảnh chụp thuê bao qua {@link SnapshotWriter} (partition theo cột {@code day} của nguồn, ISDN
     * chuẩn hoá, cột không có trong bảng bị bỏ qua) trong một giao dịch, rồi gỡ ngày quá hạn.
     */
    private long loadSnapshot(SyncProcess p, SyncRunHistory h, LoadContext ctx, DbConnection db, String sql, String target)
            throws SQLException {
        if (!SyncSql.SNAPSHOT_TABLE.equals(target)) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID, "error.SYNC_TARGET_INVALID.dayPartition",
                    "Cách nạp DAY_PARTITION chỉ dùng cho bảng " + SyncSql.SNAPSHOT_TABLE, SyncSql.SNAPSHOT_TABLE);
        }
        ctx.cleanupSql = SyncSql.cleanupSql(target, LoadStrategy.DAY_PARTITION, null, false, List.of());
        DataSource ds = jdbc.getDataSource();
        if (ds == null) {
            throw new IllegalStateException("Không có DataSource đích");
        }
        Connection src = openSource(db);
        try (src; Connection tgt = ds.getConnection()) {
            tgt.setNetworkTimeout(Runnable::run, TARGET_NETWORK_TIMEOUT_MS);
            prepareSource(src, db.getSourceType());
            Statement st = sourceStatement(src);
            ResultSet rs = sourceQuery(st, sql);
            try (st; rs) {
                List<SourceColumn> cols = sourceColumns(rs.getMetaData());
                boolean autoCommit = tgt.getAutoCommit();
                tgt.setAutoCommit(false);
                try {
                    SnapshotWriter w;
                    try {
                        w = snapshots.openWriter(tgt, cols.stream().map(SourceColumn::name).toList());
                    } catch (IllegalArgumentException e) {
                        throw UniCampaignException.withKey(ErrorCode.SYNC_TARGET_INVALID,
                                "error.SYNC_TARGET_INVALID.snapshotColumns", e.getMessage(), e.getMessage());
                    }
                    ctx.insertSql = w.insertSql();
                    Object[] values = new Object[cols.size()];
                    while (next(rs)) {
                        ctx.rows++;
                        for (int k = 0; k < cols.size(); k++) {
                            values[k] = read(rs, cols.get(k));
                        }
                        try {
                            w.write(values);
                        } catch (IllegalArgumentException e) {
                            throw new RowFailure(e.getMessage());
                        }
                        if (ctx.rows % PROGRESS_EVERY == 0) {
                            progress(h.getId(), ctx.rows);
                        }
                    }
                    SnapshotWriter.Result r = w.finish(SnapshotWriter.Source.SYNC, p.getName(),
                            h.getRunByUser() != null ? h.getRunByUser() : "system");
                    tgt.commit();
                    log.info("[SYNC] tiến trình #{} nạp ảnh chụp thuê bao: {} dòng, bỏ {} dòng, ngày {}{}", p.getId(),
                            r.rows(), r.skipped(), r.days().stream().map(d -> d.day().toString()).toList(),
                            w.ignoredColumns().isEmpty() ? "" : ", bỏ qua cột " + w.ignoredColumns());
                } catch (SQLException | RuntimeException e) {
                    try {
                        tgt.rollback();
                    } catch (SQLException ignored) {
                        // giữ lỗi gốc
                    }
                    throw e;
                } finally {
                    try {
                        tgt.setAutoCommit(autoCommit);
                    } catch (SQLException ignored) {
                        // kết nối trả về pool, Hikari tự đặt lại
                    }
                }
            }
        }
        snapshots.afterLoad();
        return ctx.rows;
    }

    private void cleanup(Connection tgt, String table, LoadStrategy strategy, LocalDate snapshot, boolean hasRunId,
                         List<Long> stale) throws SQLException {
        switch (strategy) {
            case TRUNCATE_LOAD -> {
                try (Statement s = tgt.createStatement()) {
                    s.executeUpdate("DELETE FROM " + table);
                }
            }
            case APPEND_SNAPSHOT -> {
                try (PreparedStatement ps = tgt.prepareStatement(
                        "DELETE FROM " + table + " WHERE " + SyncSql.META_SNAPSHOT_DATE + " = ?")) {
                    ps.setObject(1, snapshot);
                    ps.executeUpdate();
                }
            }
            case DAY_PARTITION -> throw new IllegalStateException("DAY_PARTITION nạp qua loadSnapshot");
            case APPEND_ALL -> {
                if (hasRunId && !stale.isEmpty()) {
                    try (PreparedStatement ps = tgt.prepareStatement(
                            "DELETE FROM " + table + " WHERE " + SyncSql.META_RUN_ID + " = ANY (?)")) {
                        ps.setArray(1, tgt.createArrayOf("bigint", stale.toArray()));
                        ps.executeUpdate();
                    }
                }
            }
        }
    }

    /**
     * {@code isdnCol} ≥ 0: cột {@code isdn} của bảng sự kiện {@code lads_stg_*} được chuẩn hoá về {@code 856…}
     * ({@link IsdnNormalizer}) để khớp {@code lads_subscriber_snapshot.isdn} trong điều kiện hành trình; giá trị không
     * nhận ra là số thuê bao giữ nguyên (dòng đó không khớp thuê bao nào).
     */
    private long insert(Connection tgt, LoadContext ctx, ResultSet rs, List<SourceColumn> cols, String[] types, int isdnCol,
                        long runId, LocalDate snapshot, boolean hasRunId, boolean hasSnapshot) throws SQLException {
        try (PreparedStatement ps = tgt.prepareStatement(ctx.insertSql)) {
            int batch = 0;
            while (next(rs)) {
                ctx.rows++;
                int idx = 1;
                for (int k = 0; k < cols.size(); k++) {
                    SourceColumn c = cols.get(k);
                    Object v;
                    try {
                        v = SyncValueCoercer.coerce(read(rs, c), types[k]);
                        if (k == isdnCol && v != null) {
                            v = normalizeIsdn(v);
                        }
                    } catch (IllegalArgumentException e) {
                        throw new RowFailure("Dòng " + ctx.rows + ", cột " + c.name() + ": " + e.getMessage());
                    }
                    bind(ps, idx++, v, types[k]);
                }
                if (hasRunId) {
                    ps.setLong(idx++, runId);
                }
                if (hasSnapshot) {
                    ps.setObject(idx, snapshot);
                }
                ps.addBatch();
                if (++batch >= BATCH_SIZE) {
                    ps.executeBatch();
                    batch = 0;
                }
                if (ctx.rows % PROGRESS_EVERY == 0) {
                    progress(runId, ctx.rows);
                }
            }
            if (batch > 0) {
                ps.executeBatch();
            }
            return ctx.rows;
        }
    }

    static Object normalizeIsdn(Object v) {
        return IsdnNormalizer.normalize(v.toString()).<Object>map(s -> s).orElse(v);
    }

    /** Đọc giá trị theo kiểu JDBC nguồn — tránh kiểu riêng của driver (oracle.sql.TIMESTAMP, Clob…) không bind được. */
    private static Object read(ResultSet rs, SourceColumn c) {
        try {
            return switch (c.jdbcType()) {
                case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE, -101, -102 -> rs.getTimestamp(c.index());
                case Types.DATE -> rs.getDate(c.index());
                case Types.CLOB, Types.NCLOB, Types.LONGVARCHAR, Types.LONGNVARCHAR, Types.SQLXML -> rs.getString(c.index());
                case Types.BLOB, Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY -> rs.getBytes(c.index());
                default -> rs.getObject(c.index());
            };
        } catch (SQLException e) {
            throw new SourceFailure(e);
        }
    }

    private static void bind(PreparedStatement ps, int idx, Object v, String targetType) throws SQLException {
        if (v == null) {
            ps.setNull(idx, Types.NULL);
        } else if (v instanceof String && UNTYPED_STRING_TARGETS.contains(targetType)) {
            ps.setObject(idx, v, Types.OTHER);
        } else {
            ps.setObject(idx, v);
        }
    }

    private void progress(long runId, long rows) {
        try {
            historyRepo.updateProgress(runId, rows);
        } catch (Exception e) {
            log.debug("[SYNC] không ghi được tiến độ lần chạy #{}: {}", runId, e.getMessage());
        }
    }

    private Connection openSource(DbConnection db) {
        try {
            return sources.open(db);
        } catch (SQLException e) {
            throw new SourceFailure(e);
        }
    }

    /** PostgreSQL chỉ đọc theo con trỏ (fetch size) khi tắt autocommit; chỉ đọc nếu driver hỗ trợ. */
    private static void prepareSource(Connection src, SourceType type) {
        quietReadOnly(src);
        if (type == SourceType.POSTGRES) {
            try {
                src.setAutoCommit(false);
            } catch (SQLException e) {
                throw new SourceFailure(e);
            }
        }
    }

    private static void quietReadOnly(Connection src) {
        try {
            src.setReadOnly(true);
        } catch (SQLException | RuntimeException ignored) {
            // Hive không hỗ trợ — không sao
        }
    }

    private static Statement sourceStatement(Connection src) {
        try {
            Statement st = src.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
            st.setFetchSize(FETCH_SIZE);
            return st;
        } catch (SQLException e) {
            throw new SourceFailure(e);
        }
    }

    private static ResultSet sourceQuery(Statement st, String sql) {
        try {
            return st.executeQuery(sql);
        } catch (SQLException e) {
            throw new SourceFailure(e);
        }
    }

    private static boolean next(ResultSet rs) {
        try {
            return rs.next();
        } catch (SQLException e) {
            throw new SourceFailure(e);
        }
    }

    /** Lỗi phía nguồn (kết nối, câu SQL, đọc dòng) — phân biệt với lỗi ghi bảng đích khi báo cáo. */
    static final class SourceFailure extends RuntimeException {
        SourceFailure(SQLException cause) {
            super(cause.getMessage(), cause);
        }

        SQLException sql() {
            return (SQLException) getCause();
        }
    }

    /** Giá trị một dòng không đổi được sang kiểu cột đích. */
    static final class RowFailure extends RuntimeException {
        RowFailure(String message) {
            super(message);
        }
    }

    /** Thông báo lỗi tiếng Việt ghi vào lịch sử chạy. */
    static String describe(Exception e, LoadContext ctx) {
        String msg;
        if (e instanceof SourceFailure sf) {
            msg = SourceConnector.describe(sf.sql());
        } else if (e instanceof UniCampaignException || e instanceof RowFailure) {
            msg = e.getMessage();
        } else if (e instanceof SQLException sql) {
            SQLException real = sql instanceof BatchUpdateException && sql.getNextException() != null
                    ? sql.getNextException() : sql;
            msg = "Lỗi ghi bảng đích: " + SourceConnector.abbreviate(real.getMessage());
        } else {
            msg = SourceConnector.abbreviate(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        if (ctx != null && ctx.rows > 0) {
            msg += " (sau " + ctx.rows + " dòng; đã huỷ toàn bộ thay đổi của lần chạy)";
        }
        return msg;
    }

    // ═════════════════════ Lịch sử / tiện ích ═════════════════════

    private void close(SyncRunHistory h, RunStatus status, Long rows, String error, LoadContext ctx) {
        Instant now = Instant.now();
        int n = historyRepo.closeIfRunning(h.getId(), status, now, rows, error,
                ctx.insertSql != null ? ctx.insertSql : h.getInsertSql(),
                ctx.cleanupSql != null ? ctx.cleanupSql : h.getCleanupSql());
        if (n > 0) {
            processRepo.updateLastRun(h.getProcessId(), h.getStartedAt(), status);
        }
    }

    private static SyncRunHistory newRun(long processId, RunStatus status, RunBy runBy, String user,
                                         LocalDate snapshotDate, Long retryOf, String blockedReason) {
        SyncRunHistory h = new SyncRunHistory();
        Instant now = Instant.now();
        h.setProcessId(processId);
        h.setStartedAt(now);
        h.setStatus(status);
        h.setRunBy(runBy);
        h.setRunByUser(user);
        h.setSnapshotDate(snapshotDate);
        h.setRetryOf(retryOf);
        if (status == RunStatus.BLOCKED) {
            h.setEndedAt(now);
            h.setBlockedReason(blockedReason);
        }
        return h;
    }

    static LocalDate today() {
        return LocalDate.now(Times.ZONE);
    }

    private SyncProcess process(long id) {
        return processRepo.findById(id).orElseThrow(() -> UniCampaignException.notFound("error.notFound.syncProcess",
                "Không tìm thấy tiến trình đồng bộ (id=" + id + ")", id));
    }

    private DbConnection database(Long id) {
        return dbRepo.findById(id).orElseThrow(() -> UniCampaignException.notFound("error.notFound.dbConnection",
                "Không tìm thấy CSDL nguồn (id=" + id + ")", id));
    }

    private static String requireSql(SyncProcess p) {
        String sql = SyncSql.normalizeSourceSql(p.getSqlCommand());
        if (sql == null) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_SOURCE_ERROR, "error.SYNC_SOURCE_ERROR.noSql",
                    "Tiến trình chưa có câu SQL nguồn");
        }
        return sql;
    }
}
