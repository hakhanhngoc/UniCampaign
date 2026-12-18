package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunBy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tiến trình đồng bộ: thêm / sửa / lưu trữ, chạy tay / chạy lại, lịch sử (BOC SyncService). Lịch cron được đăng ký
 * lại SAU khi commit (BOC đăng ký trong transaction — rollback vẫn để lại lịch của tiến trình không tồn tại).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SyncProcessService {

    static final int MAX_NAME = 255;
    static final int MAX_CRON = 120;
    /** Không lọc thời gian → mốc rất xa thay cho null (PostgreSQL 42P18, xem SyncRunHistoryRepository#search). */
    static final Instant NO_LOWER_BOUND = Instant.EPOCH;
    static final Instant NO_UPPER_BOUND = Instant.parse("9999-12-31T00:00:00Z");

    private final SyncProcessRepository repo;
    private final DbConnectionRepository dbRepo;
    private final SyncRunHistoryRepository historyRepo;
    private final SyncDependencyService dependencies;
    private final SyncEngine engine;
    private final SyncRunner runner;
    private final SyncScheduler scheduler;

    public record DependencySpec(Long dependsOnId, Integer lookbackHours) {
    }

    /** scheduleCron trống = chỉ chạy tay. dependencies chỉ dùng khi tạo (sửa phụ thuộc qua API riêng). */
    public record SyncProcessInput(String name, Long databaseId, String sqlCommand, String targetTable,
                                   String scheduleCron, LoadStrategy loadStrategy, Boolean enabled,
                                   List<DependencySpec> dependencies) {
    }

    // ───── Đọc ─────

    @Transactional(readOnly = true)
    public List<SyncProcess> list(boolean includeArchived) {
        return includeArchived ? repo.findAllByOrderByIdAsc() : repo.findByArchivedOrderByIdAsc(false);
    }

    @Transactional(readOnly = true)
    public SyncProcess get(long id) {
        return repo.findById(id).orElseThrow(() -> notFound(id));
    }

    /** Tiến trình đang có lần chạy RUNNING — lastStatus chỉ đổi khi lần chạy xong nên API dùng tập này để hiện "Đang chạy". */
    @Transactional(readOnly = true)
    public Set<Long> runningProcessIds() {
        return historyRepo.findAllByStatus(RunStatus.RUNNING).stream().map(SyncRunHistory::getProcessId)
                .collect(Collectors.toSet());
    }

    /** Số dòng của lần SUCCESS gần nhất. */
    @Transactional(readOnly = true)
    public Long rowsLast(long processId) {
        return historyRepo.findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(processId, RunStatus.SUCCESS)
                .map(SyncRunHistory::getRowsAffected).orElse(null);
    }

    @Transactional(readOnly = true)
    public Map<Long, String> processNames(Collection<Long> ids) {
        return repo.findAllById(ids.stream().filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(SyncProcess::getId, SyncProcess::getName));
    }

    @Transactional(readOnly = true)
    public Map<Long, DbConnection> databases(Collection<Long> ids) {
        return dbRepo.findAllById(ids.stream().filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(DbConnection::getId, Function.identity()));
    }

    @Transactional(readOnly = true)
    public List<SyncRunHistory> recentRuns(long processId) {
        return historyRepo.findTop5ByProcessIdOrderByStartedAtDescIdDesc(processId);
    }

    @Transactional(readOnly = true)
    public Page<SyncRunHistory> searchHistory(Long processId, RunStatus status, Instant from, Instant to, Pageable pageable) {
        return historyRepo.search(processId, status, from == null ? NO_LOWER_BOUND : from,
                to == null ? NO_UPPER_BOUND : to, pageable);
    }

    @Transactional(readOnly = true)
    public SyncRunHistory getRun(long runId) {
        return historyRepo.findById(runId).orElseThrow(() -> UniCampaignException.notFound("error.notFound.syncRun",
                "Không tìm thấy lần chạy (id=" + runId + ")", runId));
    }

    // ───── Ghi ─────

    @Transactional
    public SyncProcess create(SyncProcessInput in, String actor) {
        SyncProcess p = new SyncProcess();
        apply(p, in, true);
        p.setArchived(false);
        p.setCreatedAt(Instant.now());
        p.setCreatedBy(actor);
        SyncProcess saved = repo.saveAndFlush(p);
        if (in.dependencies() != null) {
            for (DependencySpec d : in.dependencies()) {
                if (d != null) {
                    dependencies.add(saved.getId(), d.dependsOnId(), d.lookbackHours(), actor);
                }
            }
        }
        afterCommit(() -> scheduler.register(saved));
        log.info("[SYNC] {} thêm tiến trình #{} '{}' → {} ({}, cron '{}')", actor, saved.getId(), saved.getName(),
                saved.getTargetTable(), saved.getLoadStrategy(), saved.getScheduleCron());
        return saved;
    }

    @Transactional
    public SyncProcess update(long id, SyncProcessInput in, String actor) {
        SyncProcess p = get(id);
        if (p.isArchived()) {
            throw archivedProcess();
        }
        apply(p, in, false);
        p.setUpdatedAt(Instant.now());
        p.setUpdatedBy(actor);
        afterCommit(() -> scheduler.register(p));
        return p;
    }

    /** Lưu trữ (xoá mềm): tắt, gỡ lịch; lịch sử chạy giữ nguyên. */
    @Transactional
    public SyncProcess archive(long id, String actor) {
        SyncProcess p = get(id);
        if (p.isArchived()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.already", "Đã lưu trữ rồi");
        }
        p.setArchived(true);
        p.setEnabled(false);
        p.setArchivedAt(Instant.now());
        p.setArchivedBy(actor);
        afterCommit(() -> scheduler.unregister(id));
        return p;
    }

    /** Khôi phục nhưng vẫn để TẮT — người dùng tự bật, tránh chạy ngoài ý muốn ngay sau khi khôi phục (như BOC). */
    @Transactional
    public SyncProcess unarchive(long id, String actor) {
        SyncProcess p = get(id);
        if (!p.isArchived()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.notArchived",
                    "Đang hoạt động, không cần khôi phục");
        }
        p.setArchived(false);
        p.setArchivedAt(null);
        p.setArchivedBy(null);
        p.setUpdatedAt(Instant.now());
        p.setUpdatedBy(actor);
        return p;
    }

    /**
     * Chạy tay / chạy lại lần lỗi: mở lần chạy (hoặc BLOCKED) rồi nạp nền, trả về ngay — FE theo dõi lần chạy theo id.
     * Không transaction: engine tự ghi từng bước.
     */
    public SyncRunHistory run(long processId, Long retryOf, boolean force, String actor) {
        SyncProcess p = get(processId);
        if (p.isArchived()) {
            throw archivedProcess();
        }
        if (retryOf != null) {
            SyncRunHistory original = getRun(retryOf);
            if (!original.getProcessId().equals(processId)) {
                throw UniCampaignException.withKey(ErrorCode.SYNC_RETRY_INVALID, "error.SYNC_RETRY_INVALID.mismatch",
                        "Lần chạy #" + retryOf + " không thuộc tiến trình này", retryOf);
            }
            if (original.getStatus() != RunStatus.FAILED && original.getStatus() != RunStatus.BLOCKED) {
                throw UniCampaignException.withKey(ErrorCode.SYNC_RETRY_INVALID, "error.SYNC_RETRY_INVALID.notFailed",
                        "Chỉ chạy lại được lần chạy FAILED hoặc BLOCKED");
            }
        }
        SyncRunHistory h = engine.start(processId, RunBy.MANUAL, actor, retryOf, force);
        if (h.getStatus() == RunStatus.RUNNING) {
            runner.submit(h.getId());
        }
        log.info("[SYNC] {} chạy tiến trình #{}{}{} → lần chạy #{} {}", actor, processId,
                retryOf == null ? "" : " (chạy lại #" + retryOf + ")", force ? " [ép buộc]" : "", h.getId(), h.getStatus());
        return h;
    }

    // ───── Kiểm tra + áp dụng đầu vào ─────

    private void apply(SyncProcess p, SyncProcessInput in, boolean creating) {
        List<FieldViolation> errors = new ArrayList<>();
        String name = Texts.trimToNull(in.name());
        if (name == null) {
            errors.add(required("name"));
        } else if (name.length() > MAX_NAME) {
            errors.add(new FieldViolation("name", "error.validation.maxLength", "Tối đa " + MAX_NAME + " ký tự", MAX_NAME));
        }
        if (in.databaseId() == null) {
            errors.add(required("databaseId"));
        }
        String sql = SyncSql.normalizeSourceSql(in.sqlCommand());
        if (sql == null) {
            errors.add(required("sqlCommand"));
        } else if (!SyncSql.isReadQuery(sql)) {
            errors.add(new FieldViolation("sqlCommand", "error.validation.sqlSelect",
                    "Câu lệnh nguồn phải là truy vấn SELECT (hoặc WITH … SELECT)"));
        }
        if (Texts.trimToNull(in.targetTable()) == null) {
            errors.add(required("targetTable"));
        }
        String cron = Texts.trimToNull(in.scheduleCron());
        if (cron != null) {
            if (cron.length() > MAX_CRON) {
                errors.add(new FieldViolation("scheduleCron", "error.validation.maxLength", "Tối đa " + MAX_CRON + " ký tự", MAX_CRON));
            } else {
                SyncScheduler.CronPreview pv = scheduler.preview(cron, 1);
                if (!pv.valid()) {
                    errors.add(new FieldViolation("scheduleCron", "error.validation.cron",
                            "Biểu thức cron không hợp lệ: " + pv.message(), String.valueOf(pv.message())));
                }
            }
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        String target = SyncSql.normalizeTarget(in.targetTable());
        LoadStrategy strategy = in.loadStrategy() == null ? LoadStrategy.TRUNCATE_LOAD : in.loadStrategy();
        boolean snapshotTarget = SyncSql.SNAPSHOT_TABLE.equals(target);
        if (snapshotTarget != (strategy == LoadStrategy.DAY_PARTITION)) {
            throw UniCampaignException.validation(List.of(new FieldViolation("loadStrategy",
                    "error.validation.syncDayPartition", "Bảng " + SyncSql.SNAPSHOT_TABLE
                    + " chỉ nạp được bằng cách DAY_PARTITION, và DAY_PARTITION chỉ dùng cho bảng đó", SyncSql.SNAPSHOT_TABLE)));
        }
        boolean duplicate = creating ? repo.existsByNameIgnoreCase(name) : repo.existsByNameIgnoreCaseAndIdNot(name, p.getId());
        if (duplicate) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_NAME_DUPLICATE, "error.SYNC_NAME_DUPLICATE",
                    "Tên '" + name + "' đã được dùng", name);
        }
        // Chỉ chặn khi GẮN MỚI vào CSDL đã lưu trữ — tiến trình cũ vẫn sửa được dù CSDL của nó đã lưu trữ
        if (creating || !in.databaseId().equals(p.getDatabaseId())) {
            DbConnection db = dbRepo.findById(in.databaseId()).orElseThrow(() -> DbConnectionService.notFound(in.databaseId()));
            if (db.isArchived()) {
                throw DbConnectionService.archived(db.getName());
            }
        }
        p.setName(name);
        p.setDatabaseId(in.databaseId());
        p.setSqlCommand(sql);
        p.setTargetTable(target);
        p.setScheduleCron(cron);
        p.setLoadStrategy(strategy);
        if (in.enabled() != null) {
            p.setEnabled(in.enabled());
        }
    }

    /** Chạy sau khi transaction commit; không có transaction thì chạy ngay. */
    private static void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    r.run();
                }
            });
        } else {
            r.run();
        }
    }

    private static FieldViolation required(String field) {
        return new FieldViolation(field, "error.validation.required", "Không được để trống");
    }

    private static UniCampaignException archivedProcess() {
        return UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.process",
                "Tiến trình đã lưu trữ — khôi phục trước khi sửa hoặc chạy");
    }

    static UniCampaignException notFound(long id) {
        return UniCampaignException.notFound("error.notFound.syncProcess",
                "Không tìm thấy tiến trình đồng bộ (id=" + id + ")", id);
    }
}
