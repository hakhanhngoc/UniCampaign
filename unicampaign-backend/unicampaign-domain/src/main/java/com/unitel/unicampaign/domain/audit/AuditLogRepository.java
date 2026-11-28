package com.unitel.unicampaign.domain.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    /**
     * {@code fromTime}/{@code toTime} BẮT BUỘC khác null (AuditService thay null bằng mốc rất xa): PostgreSQL
     * không suy được kiểu của tham số thời gian null trong {@code ? IS NULL} → lỗi 42P18. Tham số String/Long/enum
     * thì Hibernate bind kèm kiểu nên dùng {@code :x IS NULL} được.
     */
    @Query(value = "SELECT a FROM AuditLog a WHERE "
            + "(:actor IS NULL OR LOWER(a.actor) LIKE :actor ESCAPE '!') "
            + "AND (:actionType IS NULL OR a.actionType = :actionType) "
            + "AND (:entityType IS NULL OR a.entityType = :entityType) "
            + "AND (:workspaceId IS NULL OR a.workspaceId = :workspaceId) "
            + "AND (:status IS NULL OR a.status = :status) "
            + "AND a.createdAt >= :fromTime AND a.createdAt < :toTime "
            + "ORDER BY a.createdAt DESC, a.id DESC",
            countQuery = "SELECT COUNT(a) FROM AuditLog a WHERE "
            + "(:actor IS NULL OR LOWER(a.actor) LIKE :actor ESCAPE '!') "
            + "AND (:actionType IS NULL OR a.actionType = :actionType) "
            + "AND (:entityType IS NULL OR a.entityType = :entityType) "
            + "AND (:workspaceId IS NULL OR a.workspaceId = :workspaceId) "
            + "AND (:status IS NULL OR a.status = :status) "
            + "AND a.createdAt >= :fromTime AND a.createdAt < :toTime")
    Page<AuditLog> search(@Param("actor") String actorLike,
                          @Param("actionType") String actionType,
                          @Param("entityType") String entityType,
                          @Param("workspaceId") Long workspaceId,
                          @Param("status") AuditStatus status,
                          @Param("fromTime") Instant fromTime,
                          @Param("toTime") Instant toTime,
                          Pageable pageable);

    /**
     * Các sự kiện {@code actionTypes} của một loại đối tượng tới mốc {@code until} (bao gồm), mới nhất trước →
     * [entityId, actionType]. Dùng dựng trạng thái workspace tại thời điểm T₀ từ LOCK/UNLOCK (QA DEV-022).
     */
    @Query("SELECT a.entityId, a.actionType FROM AuditLog a WHERE a.entityType = :entityType "
            + "AND a.actionType IN :actionTypes AND a.status = :status AND a.createdAt <= :until "
            + "ORDER BY a.createdAt DESC, a.id DESC")
    List<Object[]> findEvents(@Param("entityType") String entityType,
                              @Param("actionTypes") Collection<String> actionTypes,
                              @Param("status") AuditStatus status,
                              @Param("until") Instant until);
}
