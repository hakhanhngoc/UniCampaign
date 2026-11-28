package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {

    String SEARCH_WHERE = "c.workspaceId = :ws "
            + "AND (:status IS NULL OR c.status = :status) "
            + "AND (:mode IS NULL OR c.mode = :mode) "
            + "AND (:groupId IS NULL OR c.group.id = :groupId) "
            + "AND (:q IS NULL OR LOWER(c.name) LIKE :q ESCAPE '!' OR LOWER(c.code) LIKE :q ESCAPE '!')";

    /** Nhóm + tệp fetch sẵn (DTO danh sách cần groupName/segmentName, open-in-view tắt). */
    @Query(value = "SELECT c FROM Campaign c LEFT JOIN FETCH c.group LEFT JOIN FETCH c.segment WHERE " + SEARCH_WHERE
            + " ORDER BY c.createdAt DESC, c.id DESC",
            countQuery = "SELECT COUNT(c) FROM Campaign c WHERE " + SEARCH_WHERE)
    Page<Campaign> search(@Param("ws") Long workspaceId, @Param("status") CampaignStatus status,
                          @Param("mode") CampaignMode mode, @Param("groupId") Long groupId, @Param("q") String q,
                          Pageable pageable);

    @Query("SELECT c FROM Campaign c LEFT JOIN FETCH c.group LEFT JOIN FETCH c.segment WHERE c.id = :id AND c.workspaceId = :ws")
    Optional<Campaign> findInWorkspace(@Param("id") Long id, @Param("ws") Long workspaceId);

    long countByWorkspaceId(Long workspaceId);

    long countByWorkspaceIdAndStatus(Long workspaceId, CampaignStatus status);

    long countByWorkspaceIdAndCreatedAtBefore(Long workspaceId, Instant before);

    /** Theo nhóm → [groupId, tổng số, số đang chạy]. */
    @Query("SELECT c.group.id, COUNT(c), SUM(CASE WHEN c.status = :running THEN 1 ELSE 0 END) FROM Campaign c "
            + "WHERE c.group.id IN :groupIds GROUP BY c.group.id")
    List<Object[]> countByGroups(@Param("groupIds") Collection<Long> groupIds, @Param("running") CampaignStatus running);

    /** Đến giờ chạy: SCHEDULED có START_AT ≤ now. */
    @Query("SELECT c FROM Campaign c WHERE c.status = :status AND c.startAt IS NOT NULL AND c.startAt <= :now")
    List<Campaign> findDueToStart(@Param("status") CampaignStatus status, @Param("now") Instant now);

    /** Hết hạn: RUNNING/PAUSED có END_AT ≤ now. */
    @Query("SELECT c FROM Campaign c WHERE c.status IN :statuses AND c.endAt IS NOT NULL AND c.endAt <= :now")
    List<Campaign> findDueToEnd(@Param("statuses") Collection<CampaignStatus> statuses, @Param("now") Instant now);

    @Query(value = "SELECT nextval('LADS_CAMPAIGN_CODE_SEQ')", nativeQuery = true)
    long nextCodeNumber();
}
