package com.unitel.unicampaign.domain.notification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByUserIdAndWorkspaceId(Long userId, Long workspaceId, Pageable pageable);

    Page<Notification> findByUserIdAndWorkspaceIdAndReadAtIsNull(Long userId, Long workspaceId, Pageable pageable);

    Page<Notification> findByUserIdAndWorkspaceIdAndReadAtIsNotNull(Long userId, Long workspaceId, Pageable pageable);

    long countByUserIdAndWorkspaceIdAndReadAtIsNull(Long userId, Long workspaceId);

    Optional<Notification> findByIdAndUserIdAndWorkspaceId(Long id, Long userId, Long workspaceId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Notification n SET n.readAt = :now "
            + "WHERE n.userId = :userId AND n.workspaceId = :workspaceId AND n.readAt IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("workspaceId") Long workspaceId, @Param("now") Instant now);
}
