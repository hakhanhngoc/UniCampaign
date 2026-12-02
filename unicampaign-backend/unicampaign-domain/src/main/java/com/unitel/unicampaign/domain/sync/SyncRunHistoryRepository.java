package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SyncRunHistoryRepository extends JpaRepository<SyncRunHistory, Long> {

    /**
     * {@code from}/{@code to} luôn có giá trị (service thay null bằng mốc rất xa): PostgreSQL không suy được kiểu
     * của tham số thời gian null trong {@code :p IS NULL} (lỗi 42P18, như AuditLogRepository).
     */
    @Query(value = "SELECT h FROM SyncRunHistory h WHERE (:processId IS NULL OR h.processId = :processId) "
            + "AND (:status IS NULL OR h.status = :status) AND h.startedAt >= :from AND h.startedAt < :to "
            + "ORDER BY h.startedAt DESC, h.id DESC",
            countQuery = "SELECT COUNT(h) FROM SyncRunHistory h WHERE (:processId IS NULL OR h.processId = :processId) "
                    + "AND (:status IS NULL OR h.status = :status) AND h.startedAt >= :from AND h.startedAt < :to")
    Page<SyncRunHistory> search(@Param("processId") Long processId, @Param("status") RunStatus status,
                                @Param("from") Instant from, @Param("to") Instant to, Pageable pageable);

    List<SyncRunHistory> findTop5ByProcessIdOrderByStartedAtDescIdDesc(Long processId);

    Optional<SyncRunHistory> findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(Long processId, RunStatus status);

    List<SyncRunHistory> findAllByStatus(RunStatus status);

    /**
     * Lần chạy FAILED sau lần SUCCESS gần nhất của tiến trình — dữ liệu dở dang của chúng được APPEND_ALL dọn qua
     * cột RUN_ID. (Engine nạp trong một transaction nên lần lỗi thường không để lại gì; đây là lưới an toàn như BOC.)
     */
    @Query("SELECT h.id FROM SyncRunHistory h WHERE h.processId = :processId "
            + "AND h.status = com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus.FAILED "
            + "AND h.id > COALESCE((SELECT MAX(h2.id) FROM SyncRunHistory h2 WHERE h2.processId = :processId "
            + "AND h2.status = com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus.SUCCESS), 0)")
    List<Long> findFailedAndUnsupersededRunIds(@Param("processId") Long processId);

    /** Tiến độ trong lúc nạp — transaction riêng, ngoài transaction nạp dữ liệu. */
    @Transactional
    @Modifying
    @Query("UPDATE SyncRunHistory h SET h.rowsAffected = :rows WHERE h.id = :id "
            + "AND h.status = com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus.RUNNING")
    int updateProgress(@Param("id") Long id, @Param("rows") long rows);

    /**
     * Đóng lần chạy chỉ khi nó còn RUNNING — lần chạy đã bị thay bằng lần chạy ép buộc / đánh dấu lỗi khi khởi động
     * lại thì không bị ghi đè. Trả số dòng đã cập nhật (0 = đã bị đóng trước đó).
     */
    @Transactional
    @Modifying
    @Query("UPDATE SyncRunHistory h SET h.status = :status, h.endedAt = :endedAt, h.rowsAffected = :rows, "
            + "h.errorMessage = :error, h.insertSql = :insertSql, h.cleanupSql = :cleanupSql WHERE h.id = :id "
            + "AND h.status = com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus.RUNNING")
    int closeIfRunning(@Param("id") Long id, @Param("status") RunStatus status, @Param("endedAt") Instant endedAt,
                       @Param("rows") Long rows, @Param("error") String error, @Param("insertSql") String insertSql,
                       @Param("cleanupSql") String cleanupSql);
}
