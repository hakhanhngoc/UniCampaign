package com.unitel.unicampaign.domain.audit.external;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface ExternalCallRepository extends JpaRepository<ExternalCall, Long> {

    /** Các lần gọi ngoài trong một request người dùng, theo thứ tự gọi. */
    List<ExternalCall> findByRequestIdOrderByStartedAtAscIdAsc(String requestId);

    /** [requestId, số lần gọi] — để danh sách audit đánh dấu dòng có trao đổi với hệ thống ngoài. */
    @Query("SELECT c.requestId, COUNT(c) FROM ExternalCall c WHERE c.requestId IN :ids GROUP BY c.requestId")
    List<Object[]> countByRequestIds(@Param("ids") Collection<String> requestIds);

    /**
     * {@code fromTime}/{@code toTime} bắt buộc khác null (PostgreSQL không suy được kiểu tham số thời gian null — xem
     * AuditLogRepository#search). {@code text} là mẫu LIKE đã escape bằng '!' hoặc null.
     */
    @Query(value = "SELECT new com.unitel.unicampaign.domain.audit.external.ExternalCallSummary("
            + "c.id, c.system, c.operation, c.method, c.url, c.responseStatus, c.error, c.durationMs, c.startedAt, "
            + "c.source, c.requestId, c.actorId, c.workspaceId) FROM ExternalCall c WHERE " + WHERE
            + " ORDER BY c.startedAt DESC, c.id DESC",
            countQuery = "SELECT COUNT(c) FROM ExternalCall c WHERE " + WHERE)
    Page<ExternalCallSummary> search(@Param("system") ExternalSystem system,
                                     @Param("source") ExternalCallSource source,
                                     @Param("failed") Boolean failed,
                                     @Param("text") String text,
                                     @Param("fromTime") Instant fromTime,
                                     @Param("toTime") Instant toTime,
                                     Pageable pageable);

    String WHERE = "(:system IS NULL OR c.system = :system) "
            + "AND (:source IS NULL OR c.source = :source) "
            + "AND (:failed IS NULL OR (:failed = TRUE AND (c.error IS NOT NULL OR c.responseStatus >= 400)) "
            + "  OR (:failed = FALSE AND c.error IS NULL AND (c.responseStatus IS NULL OR c.responseStatus < 400))) "
            + "AND (:text IS NULL OR c.url LIKE :text ESCAPE '!' OR c.requestBody LIKE :text ESCAPE '!' "
            + "  OR c.responseBody LIKE :text ESCAPE '!') "
            + "AND c.startedAt >= :fromTime AND c.startedAt < :toTime";

}
