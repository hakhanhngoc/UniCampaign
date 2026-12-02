package com.unitel.unicampaign.api.sync;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.DateParams;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.sync.DbConnection;
import com.unitel.unicampaign.domain.sync.DbConnectionService;
import com.unitel.unicampaign.domain.sync.DbConnectionService.DbConnectionInput;
import com.unitel.unicampaign.domain.sync.SyncDependency;
import com.unitel.unicampaign.domain.sync.SyncDependencyService;
import com.unitel.unicampaign.domain.sync.SyncEngine;
import com.unitel.unicampaign.domain.sync.SyncEngine.SqlPreview;
import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunBy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import com.unitel.unicampaign.domain.sync.SyncEnums.SourceType;
import com.unitel.unicampaign.domain.sync.SyncEnums.TestStatus;
import com.unitel.unicampaign.domain.sync.SyncHistoryExcelService;
import com.unitel.unicampaign.domain.sync.SyncProcess;
import com.unitel.unicampaign.domain.sync.SyncProcessService;
import com.unitel.unicampaign.domain.sync.SyncProcessService.DependencySpec;
import com.unitel.unicampaign.domain.sync.SyncProcessService.SyncProcessInput;
import com.unitel.unicampaign.domain.sync.SyncRunHistory;
import com.unitel.unicampaign.domain.sync.SyncScheduler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Đồng bộ dữ liệu (chuyển từ BOC {@code /sync}, contract §12): CSDL nguồn, tiến trình (câu SELECT → bảng đích theo
 * lịch cron), phụ thuộc, xem trước SQL / tạo bảng đích, chạy tay / chạy lại, lịch sử + xuất Excel. Chỉ SUPER_ADMIN.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/admin/sync")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "sync", description = "Đồng bộ dữ liệu từ CSDL nguồn (Oracle / Hive / PostgreSQL / MySQL / MariaDB)")
public class SyncController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    // ───── DTO ─────

    /** Mật khẩu không bao giờ trả về — chỉ {@code hasPassword}. */
    public record DbConnectionDto(Long id, String name, SourceType sourceType, String connectionUrl, String username,
                                  boolean hasPassword, String description, boolean enabled, OffsetDateTime lastTestAt,
                                  TestStatus lastTestStatus, String lastTestMessage, long usedByProcesses,
                                  long activeUsedByProcesses, boolean archived, OffsetDateTime archivedAt,
                                  String archivedBy, OffsetDateTime createdAt, String createdBy,
                                  OffsetDateTime updatedAt, String updatedBy) {
    }

    /** password: null/rỗng = giữ mật khẩu đã lưu; clearPassword = xoá. */
    public record DbConnectionRequest(@NotBlank @Size(max = 255) String name, @NotNull SourceType sourceType,
                                      @NotBlank @Size(max = 2000) String connectionUrl, @Size(max = 255) String username,
                                      String password, Boolean clearPassword, @Size(max = 1000) String description,
                                      Boolean enabled) {

        DbConnectionInput toInput() {
            return new DbConnectionInput(name, sourceType, connectionUrl, username, password,
                    Boolean.TRUE.equals(clearPassword), description, enabled);
        }
    }

    public record ConnectionTestDto(boolean ok, String message, OffsetDateTime testedAt) {
    }

    /** lastStatus = RUNNING khi đang có lần chạy (dù cột trong DB chưa đổi); scheduled = đang có lịch Quartz. */
    public record SyncProcessDto(Long id, String name, Long databaseId, String databaseName, SourceType sourceType,
                                 String scheduleCron, String targetTable, boolean enabled, LoadStrategy loadStrategy,
                                 OffsetDateTime lastRunAt, RunStatus lastStatus, Long rowsLast, boolean scheduled,
                                 boolean archived, OffsetDateTime archivedAt, OffsetDateTime createdAt,
                                 String createdBy, OffsetDateTime updatedAt, String updatedBy) {
    }

    public record SyncProcessDetailDto(Long id, String name, Long databaseId, String databaseName,
                                       SourceType sourceType, String connectionUrl, String username,
                                       boolean databaseArchived, String scheduleCron, String targetTable,
                                       boolean enabled, LoadStrategy loadStrategy, OffsetDateTime lastRunAt,
                                       RunStatus lastStatus, Long rowsLast, boolean scheduled, String sqlCommand,
                                       boolean archived, OffsetDateTime archivedAt, OffsetDateTime createdAt,
                                       String createdBy, OffsetDateTime updatedAt, String updatedBy,
                                       List<SyncRunDto> recentRuns, List<DependencyDto> dependencies,
                                       List<DependencyDto> dependents) {
    }

    /** dependencies chỉ dùng khi tạo; sửa phụ thuộc qua /processes/{id}/dependencies. scheduleCron trống = chạy tay. */
    public record SyncProcessRequest(@NotBlank @Size(max = 255) String name, @NotNull Long databaseId,
                                     @NotBlank String sqlCommand, @NotBlank @Size(max = 63) String targetTable,
                                     @Size(max = 120) String scheduleCron, LoadStrategy loadStrategy, Boolean enabled,
                                     @Size(max = 20) List<@Valid DependencyRequest> dependencies) {

        SyncProcessInput toInput() {
            List<DependencySpec> deps = dependencies == null ? List.of()
                    : dependencies.stream().map(d -> new DependencySpec(d.dependsOnId(), d.lookbackHours())).toList();
            return new SyncProcessInput(name, databaseId, sqlCommand, targetTable, scheduleCron, loadStrategy, enabled, deps);
        }
    }

    public record DependencyRequest(@NotNull Long dependsOnId, @Min(1) @Max(720) Integer lookbackHours) {
    }

    public record DependencyDto(Long id, Long processId, String processName, Long dependsOnId, String dependsOnName,
                                int lookbackHours) {
    }

    /** rows: tiến độ khi RUNNING, tổng số dòng khi SUCCESS. */
    public record SyncRunDto(Long id, Long processId, String processName, OffsetDateTime startedAt,
                             OffsetDateTime endedAt, RunStatus status, Long rows, Long durationSec, RunBy runBy,
                             String runByUser, String errorMessage, LocalDate snapshotDate, Long retryOf,
                             String blockedReason, String insertSql, String cleanupSql) {
    }

    public record CronPreviewDto(boolean valid, String message, List<OffsetDateTime> nextRuns) {
    }

    private final DbConnectionService databases;
    private final SyncProcessService processes;
    private final SyncDependencyService dependencies;
    private final SyncEngine engine;
    private final SyncScheduler scheduler;
    private final SyncHistoryExcelService excel;

    // ═════════════════════ CSDL nguồn ═════════════════════

    @GetMapping("/databases")
    @Operation(summary = "Danh sách CSDL nguồn", description = "includeArchived=true để thấy cả CSDL đã lưu trữ.")
    public ApiResponse<List<DbConnectionDto>> listDatabases(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return ApiResponse.ok(databases.list(includeArchived).stream().map(this::dto).toList());
    }

    @GetMapping("/databases/{id}")
    @Operation(summary = "Chi tiết CSDL nguồn")
    public ApiResponse<DbConnectionDto> getDatabase(@PathVariable Long id) {
        return ApiResponse.ok(dto(databases.get(id)));
    }

    @PostMapping("/databases")
    @Operation(summary = "Thêm CSDL nguồn", description = "URL phải đúng tiền tố của loại nguồn; tên trùng → 409 SYNC_NAME_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "DB_CONNECTION", entityId = "#result?.id",
            summary = "'Thêm CSDL nguồn ' + #req.name() + ' (' + #req.sourceType() + ')'")
    public ApiResponse<DbConnectionDto> createDatabase(@Valid @RequestBody DbConnectionRequest req) {
        return ApiResponse.ok(dto(databases.create(req.toInput(), user())));
    }

    @PutMapping("/databases/{id}")
    @Operation(summary = "Sửa CSDL nguồn", description = "password bỏ trống = giữ mật khẩu đã lưu. Đổi URL / tài khoản / "
            + "mật khẩu thì xoá kết quả kiểm tra kết nối cũ. CSDL đã lưu trữ → 409 SYNC_ARCHIVED.")
    @Auditable(actionType = "UPDATE", entityType = "DB_CONNECTION", entityId = "#id",
            summary = "'Sửa CSDL nguồn ' + #req.name()")
    public ApiResponse<DbConnectionDto> updateDatabase(@PathVariable Long id, @Valid @RequestBody DbConnectionRequest req) {
        return ApiResponse.ok(dto(databases.update(id, req.toInput(), user())));
    }

    @DeleteMapping("/databases/{id}")
    @Operation(summary = "Lưu trữ CSDL nguồn (xoá mềm)", description = "Tiến trình đang gắn vẫn chạy được.")
    @Auditable(actionType = "ARCHIVE", entityType = "DB_CONNECTION", entityId = "#id",
            summary = "'Lưu trữ CSDL nguồn ' + (#result?.name() ?: '#' + #id)")
    public ApiResponse<DbConnectionDto> archiveDatabase(@PathVariable Long id) {
        return ApiResponse.ok(dto(databases.archive(id, user())));
    }

    @PostMapping("/databases/{id}/unarchive")
    @Operation(summary = "Khôi phục CSDL nguồn đã lưu trữ")
    @Auditable(actionType = "UNARCHIVE", entityType = "DB_CONNECTION", entityId = "#id",
            summary = "'Khôi phục CSDL nguồn ' + (#result?.name() ?: '#' + #id)")
    public ApiResponse<DbConnectionDto> unarchiveDatabase(@PathVariable Long id) {
        return ApiResponse.ok(dto(databases.unarchive(id, user())));
    }

    @PostMapping("/databases/{id}/test-connection")
    @Operation(summary = "Kiểm tra kết nối CSDL nguồn", description = "Luôn 200; kết quả trong ok/message và lưu vào CSDL nguồn.")
    @Auditable(actionType = "TEST", entityType = "DB_CONNECTION", entityId = "#id",
            summary = "'Kiểm tra kết nối CSDL nguồn #' + #id + ': ' + ((#result != null && #result.ok()) ? 'OK' : 'lỗi')")
    public ApiResponse<ConnectionTestDto> testDatabase(@PathVariable Long id) {
        DbConnectionService.TestOutcome r = databases.testConnection(id, user());
        return ApiResponse.ok(new ConnectionTestDto(r.ok(), r.message(), Times.toOffset(r.testedAt())));
    }

    // ═════════════════════ Tiến trình ═════════════════════

    @GetMapping("/processes")
    @Operation(summary = "Danh sách tiến trình đồng bộ")
    public ApiResponse<List<SyncProcessDto>> listProcesses(@RequestParam(defaultValue = "false") boolean includeArchived) {
        List<SyncProcess> list = processes.list(includeArchived);
        Set<Long> running = processes.runningProcessIds();
        Map<Long, DbConnection> dbs = processes.databases(list.stream().map(SyncProcess::getDatabaseId).toList());
        return ApiResponse.ok(list.stream().map(p -> dto(p, dbs.get(p.getDatabaseId()), running)).toList());
    }

    @GetMapping("/processes/{id}")
    @Operation(summary = "Chi tiết tiến trình", description = "Kèm 5 lần chạy gần nhất, phụ thuộc (thượng nguồn) và tiến trình phụ thuộc nó.")
    public ApiResponse<SyncProcessDetailDto> getProcess(@PathVariable Long id) {
        SyncProcess p = processes.get(id);
        DbConnection db = processes.databases(List.of(p.getDatabaseId())).get(p.getDatabaseId());
        SyncProcessDto s = dto(p, db, processes.runningProcessIds());
        return ApiResponse.ok(new SyncProcessDetailDto(s.id(), s.name(), s.databaseId(), s.databaseName(),
                s.sourceType(), db == null ? null : db.getConnectionUrl(), db == null ? null : db.getUsername(),
                db != null && db.isArchived(), s.scheduleCron(), s.targetTable(), s.enabled(), s.loadStrategy(),
                s.lastRunAt(), s.lastStatus(), s.rowsLast(), s.scheduled(), p.getSqlCommand(), s.archived(),
                s.archivedAt(), s.createdAt(), s.createdBy(), s.updatedAt(), s.updatedBy(),
                runs(processes.recentRuns(id)), deps(dependencies.upstream(id)), deps(dependencies.downstream(id))));
    }

    @PostMapping("/processes")
    @Operation(summary = "Thêm tiến trình", description = "sqlCommand phải là SELECT / WITH; bảng đích không được là bảng "
            + "hệ thống lads_* (trừ lads_subscriber_profile, lads_stg_*); cron sai → 400 VALIDATION_ERROR.")
    @Auditable(actionType = "CREATE", entityType = "SYNC_PROCESS", entityId = "#result?.id",
            summary = "'Thêm tiến trình đồng bộ ' + #req.name() + ' → ' + #req.targetTable()")
    public ApiResponse<SyncProcessDto> createProcess(@Valid @RequestBody SyncProcessRequest req) {
        return ApiResponse.ok(dto(processes.create(req.toInput(), user())));
    }

    @PutMapping("/processes/{id}")
    @Operation(summary = "Sửa tiến trình", description = "Bỏ qua trường dependencies. Tiến trình đã lưu trữ → 409 SYNC_ARCHIVED.")
    @Auditable(actionType = "UPDATE", entityType = "SYNC_PROCESS", entityId = "#id",
            summary = "'Sửa tiến trình đồng bộ ' + #req.name()")
    public ApiResponse<SyncProcessDto> updateProcess(@PathVariable Long id, @Valid @RequestBody SyncProcessRequest req) {
        return ApiResponse.ok(dto(processes.update(id, req.toInput(), user())));
    }

    @DeleteMapping("/processes/{id}")
    @Operation(summary = "Lưu trữ tiến trình (xoá mềm)", description = "Tắt và gỡ lịch; lịch sử chạy giữ nguyên.")
    @Auditable(actionType = "ARCHIVE", entityType = "SYNC_PROCESS", entityId = "#id",
            summary = "'Lưu trữ tiến trình đồng bộ ' + (#result?.name() ?: '#' + #id)")
    public ApiResponse<SyncProcessDto> archiveProcess(@PathVariable Long id) {
        return ApiResponse.ok(dto(processes.archive(id, user())));
    }

    @PostMapping("/processes/{id}/unarchive")
    @Operation(summary = "Khôi phục tiến trình", description = "Khôi phục ở trạng thái TẮT — bật lại thủ công.")
    @Auditable(actionType = "UNARCHIVE", entityType = "SYNC_PROCESS", entityId = "#id",
            summary = "'Khôi phục tiến trình đồng bộ ' + (#result?.name() ?: '#' + #id)")
    public ApiResponse<SyncProcessDto> unarchiveProcess(@PathVariable Long id) {
        return ApiResponse.ok(dto(processes.unarchive(id, user())));
    }

    @PostMapping("/processes/{id}/run")
    @Operation(summary = "Chạy ngay / chạy lại lần lỗi",
            description = "Trả về ngay lần chạy RUNNING (nạp nền — theo dõi GET /history/{id}) hoặc BLOCKED nếu phụ thuộc chưa "
                    + "thoả. retryOf: chạy lại lần FAILED/BLOCKED (dùng lại ngày dữ liệu của lần đó). force: bỏ qua kiểm tra "
                    + "phụ thuộc và thay lần chạy RUNNING đang treo. Đang chạy → 409 SYNC_ALREADY_RUNNING.")
    @Auditable(actionType = "RUN", entityType = "SYNC_PROCESS", entityId = "#id",
            summary = "'Chạy tiến trình đồng bộ #' + #id + (#retryOf != null ? ' (chạy lại lần #' + #retryOf + ')' : '')"
                    + " + (#force ? ' [ép buộc]' : '') + (#result != null ? ' → ' + #result.status() : '')")
    public ApiResponse<SyncRunDto> run(@PathVariable Long id, @RequestParam(required = false) Long retryOf,
                                       @RequestParam(defaultValue = "false") boolean force) {
        SyncRunHistory h = processes.run(id, retryOf, force, user());
        return ApiResponse.ok(run(h, processes.processNames(List.of(id))));
    }

    @GetMapping("/processes/{id}/sql-preview")
    @Operation(summary = "Xem trước SQL (không nạp)", description = "Đọc metadata cột của câu SELECT trên nguồn: câu INSERT, "
            + "câu dọn theo cách nạp, ánh xạ cột, DDL tạo bảng nếu bảng đích chưa có. Nguồn lỗi → 400 SYNC_SOURCE_ERROR.")
    public ApiResponse<SqlPreview> preview(@PathVariable Long id) {
        return ApiResponse.ok(engine.preview(id));
    }

    @PostMapping("/processes/{id}/create-target-table")
    @Operation(summary = "Tạo bảng đích theo cột nguồn", description = "Bảng đã có → 400 SYNC_TARGET_INVALID.")
    @Auditable(actionType = "CREATE", entityType = "SYNC_TARGET_TABLE", entityId = "#id",
            summary = "'Tạo bảng đích cho tiến trình đồng bộ #' + #id")
    public ApiResponse<SqlPreview> createTargetTable(@PathVariable Long id) {
        return ApiResponse.ok(engine.createTargetTable(id));
    }

    // ───── Phụ thuộc ─────

    @GetMapping("/processes/{id}/dependencies")
    @Operation(summary = "Các tiến trình mà tiến trình này phụ thuộc")
    public ApiResponse<List<DependencyDto>> listDependencies(@PathVariable Long id) {
        processes.get(id);
        return ApiResponse.ok(deps(dependencies.upstream(id)));
    }

    @GetMapping("/processes/{id}/dependents")
    @Operation(summary = "Các tiến trình đang phụ thuộc tiến trình này")
    public ApiResponse<List<DependencyDto>> listDependents(@PathVariable Long id) {
        processes.get(id);
        return ApiResponse.ok(deps(dependencies.downstream(id)));
    }

    @PostMapping("/processes/{id}/dependencies")
    @Operation(summary = "Thêm phụ thuộc", description = "Tự trỏ / trùng / tạo vòng lặp → 409 SYNC_DEPENDENCY_INVALID.")
    @Auditable(actionType = "CREATE", entityType = "SYNC_DEPENDENCY", entityId = "#result?.id",
            summary = "'Tiến trình #' + #id + ' phụ thuộc tiến trình #' + #req.dependsOnId()")
    public ApiResponse<DependencyDto> addDependency(@PathVariable Long id, @Valid @RequestBody DependencyRequest req) {
        return ApiResponse.ok(deps(List.of(dependencies.add(id, req.dependsOnId(), req.lookbackHours(), user()))).get(0));
    }

    @PutMapping("/processes/{id}/dependencies/{depId}")
    @Operation(summary = "Đổi số giờ hiệu lực của phụ thuộc")
    @Auditable(actionType = "UPDATE", entityType = "SYNC_DEPENDENCY", entityId = "#depId",
            summary = "'Sửa phụ thuộc #' + #depId + ' của tiến trình #' + #id")
    public ApiResponse<DependencyDto> updateDependency(@PathVariable Long id, @PathVariable Long depId,
                                                      @Valid @RequestBody DependencyRequest req) {
        return ApiResponse.ok(deps(List.of(dependencies.updateLookback(id, depId, req.lookbackHours()))).get(0));
    }

    @DeleteMapping("/processes/{id}/dependencies/{depId}")
    @Operation(summary = "Bỏ phụ thuộc")
    @Auditable(actionType = "DELETE", entityType = "SYNC_DEPENDENCY", entityId = "#depId",
            summary = "'Bỏ phụ thuộc #' + #depId + ' của tiến trình #' + #id")
    public ApiResponse<Void> removeDependency(@PathVariable Long id, @PathVariable Long depId) {
        dependencies.remove(id, depId);
        return ApiResponse.ok();
    }

    // ═════════════════════ Cron ═════════════════════

    @GetMapping("/cron/preview")
    @Operation(summary = "Kiểm tra cron + các lần chạy tới (giờ Lào)", description = "Cú pháp Quartz: giây phút giờ ngày tháng thứ [năm].")
    public ApiResponse<CronPreviewDto> previewCron(@RequestParam String expr, @RequestParam(defaultValue = "5") int count) {
        SyncScheduler.CronPreview r = scheduler.preview(expr, Math.clamp(count, 1, 10));
        return ApiResponse.ok(new CronPreviewDto(r.valid(), r.message(), r.nextRuns().stream().map(Times::toOffset).toList()));
    }

    // ═════════════════════ Lịch sử ═════════════════════

    @GetMapping("/history")
    @Operation(summary = "Lịch sử chạy", description = "from/to: yyyy-MM-dd (giờ Lào, to tính hết ngày) hoặc ISO-8601. "
            + "status RUNNING | SUCCESS | FAILED | BLOCKED. Mới nhất trước.")
    public ApiResponse<List<SyncRunDto>> history(@RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer size,
                                                 @RequestParam(required = false) Long processId,
                                                 @RequestParam(required = false) RunStatus status,
                                                 @RequestParam(required = false) String from,
                                                 @RequestParam(required = false) String to) {
        Page<SyncRunHistory> p = processes.searchHistory(processId, status, DateParams.from("from", from),
                DateParams.to("to", to), PageParams.of(page, size));
        Map<Long, String> names = processes.processNames(p.getContent().stream().map(SyncRunHistory::getProcessId).toList());
        return ApiResponse.page(p, h -> run(h, names));
    }

    @GetMapping("/history/{runId}")
    @Operation(summary = "Một lần chạy", description = "FE gọi lặp để theo dõi lần chạy đang RUNNING (rows = tiến độ).")
    public ApiResponse<SyncRunDto> historyItem(@PathVariable Long runId) {
        SyncRunHistory h = processes.getRun(runId);
        return ApiResponse.ok(run(h, processes.processNames(List.of(h.getProcessId()))));
    }

    @GetMapping("/history/export")
    @Operation(summary = "Xuất Excel lịch sử chạy (.xlsx, không bọc envelope)",
            description = "Cùng bộ lọc với /history, tối đa 10.000 dòng — vượt → 400 EXPORT_TOO_LARGE (JSON envelope).")
    @Auditable(actionType = "EXPORT", entityType = "SYNC_RUN", summary = "'Xuất Excel lịch sử đồng bộ'")
    public ResponseEntity<byte[]> exportHistory(@RequestParam(required = false) Long processId,
                                                @RequestParam(required = false) RunStatus status,
                                                @RequestParam(required = false) String from,
                                                @RequestParam(required = false) String to) {
        byte[] body = excel.export(processId, status, DateParams.from("from", from), DateParams.to("to", to));
        String filename = "sync_history_" + LocalDateTime.now(Times.ZONE).format(FILE_TS) + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(body);
    }

    // ═════════════════════ Ánh xạ ═════════════════════

    private DbConnectionDto dto(DbConnection d) {
        DbConnectionService.Usage u = databases.usage(d.getId());
        return new DbConnectionDto(d.getId(), d.getName(), d.getSourceType(), d.getConnectionUrl(), d.getUsername(),
                d.hasPassword(), d.getDescription(), d.isEnabled(), Times.toOffset(d.getLastTestAt()),
                d.getLastTestStatus(), d.getLastTestMessage(), u.total(), u.active(), d.isArchived(),
                Times.toOffset(d.getArchivedAt()), d.getArchivedBy(), Times.toOffset(d.getCreatedAt()), d.getCreatedBy(),
                Times.toOffset(d.getUpdatedAt()), d.getUpdatedBy());
    }

    private SyncProcessDto dto(SyncProcess p) {
        DbConnection db = processes.databases(List.of(p.getDatabaseId())).get(p.getDatabaseId());
        return dto(p, db, processes.runningProcessIds());
    }

    private SyncProcessDto dto(SyncProcess p, DbConnection db, Set<Long> running) {
        RunStatus status = running.contains(p.getId()) ? RunStatus.RUNNING : p.getLastStatus();
        return new SyncProcessDto(p.getId(), p.getName(), p.getDatabaseId(), db == null ? null : db.getName(),
                db == null ? null : db.getSourceType(), p.getScheduleCron(), p.getTargetTable(), p.isEnabled(),
                p.getLoadStrategy(), Times.toOffset(p.getLastRunAt()), status, processes.rowsLast(p.getId()),
                p.isScheduled() && scheduler.isRegistered(p.getId()), p.isArchived(), Times.toOffset(p.getArchivedAt()),
                Times.toOffset(p.getCreatedAt()), p.getCreatedBy(), Times.toOffset(p.getUpdatedAt()), p.getUpdatedBy());
    }

    private List<SyncRunDto> runs(List<SyncRunHistory> list) {
        Map<Long, String> names = processes.processNames(list.stream().map(SyncRunHistory::getProcessId).toList());
        return list.stream().map(h -> run(h, names)).toList();
    }

    private static SyncRunDto run(SyncRunHistory h, Map<Long, String> names) {
        return new SyncRunDto(h.getId(), h.getProcessId(), names.get(h.getProcessId()), Times.toOffset(h.getStartedAt()),
                Times.toOffset(h.getEndedAt()), h.getStatus(), h.getRowsAffected(), h.durationSeconds(), h.getRunBy(),
                h.getRunByUser(), h.getErrorMessage(), h.getSnapshotDate(), h.getRetryOf(), h.getBlockedReason(),
                h.getInsertSql(), h.getCleanupSql());
    }

    private List<DependencyDto> deps(List<SyncDependency> list) {
        Set<Long> ids = new HashSet<>();
        list.forEach(d -> {
            ids.add(d.getProcessId());
            ids.add(d.getDependsOnId());
        });
        Map<Long, String> names = processes.processNames(new ArrayList<>(ids));
        return list.stream().map(d -> new DependencyDto(d.getId(), d.getProcessId(), names.get(d.getProcessId()),
                d.getDependsOnId(), names.get(d.getDependsOnId()), d.getLookbackHours())).toList();
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
