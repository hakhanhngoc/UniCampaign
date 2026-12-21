package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CampaignGroupRepository extends JpaRepository<CampaignGroup, Long> {

    /** Có thể đã bị xoá mềm (DELETED) — để báo "không tồn tại hoặc đã bị xoá" phân biệt với nhóm của workspace khác. */
    Optional<CampaignGroup> findByIdAndWorkspaceId(Long id, Long workspaceId);

    Optional<CampaignGroup> findByIdAndWorkspaceIdAndStatus(Long id, Long workspaceId, GroupStatus status);

    /**
     * Nhóm {@code status} của workspace, tìm theo tên đã chuẩn hoá ({@code q}: pattern LIKE từ {@code Texts.foldLikePattern}
     * hoặc null). Thứ tự lấy từ {@code pageable}.
     */
    @Query(value = "SELECT g FROM CampaignGroup g WHERE g.workspaceId = :ws AND g.status = :status "
            + "AND (:q IS NULL OR g.nameNormalized LIKE :q ESCAPE '!')",
            countQuery = "SELECT COUNT(g) FROM CampaignGroup g WHERE g.workspaceId = :ws AND g.status = :status "
                    + "AND (:q IS NULL OR g.nameNormalized LIKE :q ESCAPE '!')")
    Page<CampaignGroup> search(@Param("ws") Long workspaceId, @Param("status") GroupStatus status, @Param("q") String q,
                               Pageable pageable);

    /** Danh sách chọn nhóm (bộ lọc, trường Nhóm ở wizard): mới tạo trước. */
    @Query("SELECT g FROM CampaignGroup g WHERE g.workspaceId = :ws AND g.status = :status "
            + "AND (:q IS NULL OR g.nameNormalized LIKE :q ESCAPE '!') ORDER BY g.createdAt DESC, g.id DESC")
    List<CampaignGroup> options(@Param("ws") Long workspaceId, @Param("status") GroupStatus status, @Param("q") String q,
                                Pageable pageable);

    /** Tên (đã chuẩn hoá) trùng một nhóm {@code status} khác {@code excludeId} trong workspace (BR-12). */
    @Query("SELECT COUNT(g) > 0 FROM CampaignGroup g WHERE g.workspaceId = :ws AND g.status = :status "
            + "AND g.nameNormalized = :norm AND (:excludeId IS NULL OR g.id <> :excludeId)")
    boolean existsName(@Param("ws") Long workspaceId, @Param("status") GroupStatus status, @Param("norm") String normalized,
                       @Param("excludeId") Long excludeId);
}
