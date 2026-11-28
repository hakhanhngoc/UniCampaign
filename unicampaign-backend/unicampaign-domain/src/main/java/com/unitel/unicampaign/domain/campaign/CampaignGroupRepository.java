package com.unitel.unicampaign.domain.campaign;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CampaignGroupRepository extends JpaRepository<CampaignGroup, Long> {

    List<CampaignGroup> findByWorkspaceIdOrderByCreatedAtAscIdAsc(Long workspaceId);

    Optional<CampaignGroup> findByIdAndWorkspaceId(Long id, Long workspaceId);

    @Query("SELECT COUNT(g) > 0 FROM CampaignGroup g WHERE g.workspaceId = :ws AND LOWER(g.name) = LOWER(:name)")
    boolean existsName(@Param("ws") Long workspaceId, @Param("name") String name);
}
