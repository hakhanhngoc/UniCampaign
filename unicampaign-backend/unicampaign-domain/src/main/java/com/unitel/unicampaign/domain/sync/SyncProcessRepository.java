package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface SyncProcessRepository extends JpaRepository<SyncProcess, Long> {

    /**
     * Chỉ ghi 2 cột kết quả chạy. Không {@code save()} entity đã nạp từ lúc bắt đầu chạy: lần nạp có thể kéo dài
     * nhiều phút, người dùng sửa tiến trình trong lúc đó sẽ bị ghi đè bằng bản cũ (lỗi của BOC).
     */
    @Transactional
    @Modifying
    @Query("UPDATE SyncProcess p SET p.lastRunAt = :at, p.lastStatus = :status WHERE p.id = :id")
    int updateLastRun(@Param("id") Long id, @Param("at") Instant at, @Param("status") RunStatus status);

    List<SyncProcess> findAllByOrderByIdAsc();

    List<SyncProcess> findByArchivedOrderByIdAsc(boolean archived);

    /** Tiến trình cần đăng ký lịch khi khởi động. */
    List<SyncProcess> findByArchivedFalseAndEnabledTrue();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    long countByDatabaseId(Long databaseId);

    long countByDatabaseIdAndArchivedFalse(Long databaseId);
}
