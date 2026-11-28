package com.unitel.unicampaign.domain.audit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Ghi LADS_AUDIT_LOG async — không block request, lỗi ghi chỉ log warn (vd DB down).
 * Dùng JdbcTemplate (không qua JPA) vì write-only.
 * <ul>
 *   <li>CREATED_AT là TIMESTAMPTZ → bind {@link OffsetDateTime} (UTC). KHÔNG bind LocalDateTime: PostgreSQL sẽ
 *       hiểu nó theo TimeZone của session (giờ JVM, +07:00) và lệch 7 tiếng.</li>
 *   <li>Tên bảng không kèm schema → dựa vào search_path, do Hikari {@code schema} (UNICAMPAIGN_DB_SCHEMA) đặt.</li>
 *   <li>Bản ghi FAILED chưa có actorId (vd đăng nhập sai mật khẩu — chưa có phiên) → tra id theo username đã nhập;
 *       không tìm thấy thì để null (QA DEV-001).</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditWriter {

    static final int MAX_DETAIL = 8000;
    static final int MAX_SUMMARY = 1000;
    static final int MAX_ACTOR = 64;

    private final JdbcTemplate jdbc;

    @Async
    public void writeAsync(AuditEvent ev) {
        write(ev);
    }

    public void write(AuditEvent ev) {
        try {
            String actor = truncate(ev.actor() == null ? "anonymous" : ev.actor(), MAX_ACTOR);
            AuditStatus status = ev.status() == null ? AuditStatus.SUCCESS : ev.status();
            Long actorId = ev.actorId();
            if (actorId == null && status == AuditStatus.FAILED) {
                actorId = userIdOf(actor);
            }
            jdbc.update(
                    "INSERT INTO LADS_AUDIT_LOG "
                            + "(ID, ACTOR, ACTOR_ID, ACTION_TYPE, ENTITY_TYPE, ENTITY_ID, WORKSPACE_ID, SUMMARY, "
                            + " DETAIL_JSON, CLIENT_IP, USER_AGENT, REQUEST_ID, CREATED_AT, STATUS, ERROR_CODE) "
                            + "VALUES (nextval('LADS_AUDIT_LOG_SEQ'), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    actor,
                    actorId,
                    truncate(ev.actionType(), 32),
                    truncate(ev.entityType(), 64),
                    truncate(ev.entityId(), 64),
                    ev.workspaceId(),
                    truncate(ev.summary(), MAX_SUMMARY),
                    truncate(ev.detailJson(), MAX_DETAIL),
                    truncate(ev.clientIp(), 64),
                    truncate(ev.userAgent(), 500),
                    truncate(ev.requestId(), 64),
                    OffsetDateTime.ofInstant(ev.createdAt() == null ? Instant.now() : ev.createdAt(), ZoneOffset.UTC),
                    status.name(),
                    status == AuditStatus.FAILED ? truncate(ev.errorCode(), 64) : null);
        } catch (Exception e) {
            log.warn("[AUDIT] Ghi audit thất bại ({} {}): {}", ev.actionType(), ev.entityType(), e.getMessage());
        }
    }

    private Long userIdOf(String username) {
        List<Long> ids = jdbc.query("SELECT ID FROM LADS_USER WHERE USERNAME = ?", (rs, i) -> rs.getLong(1), username);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }

    /**
     * Một bản ghi nhật ký. {@code status} null = SUCCESS; {@code errorCode} chỉ lưu khi FAILED
     * (= statusCode mà client nhận).
     */
    public record AuditEvent(
            String actor,
            Long actorId,
            String actionType,
            String entityType,
            String entityId,
            Long workspaceId,
            String summary,
            String detailJson,
            String clientIp,
            String userAgent,
            String requestId,
            Instant createdAt,
            AuditStatus status,
            String errorCode
    ) {
    }
}
