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

    // ───── Dashboard Super Admin (QA DEV-022) / % chiến dịch đang chạy (QA DEV-016) ─────

    long countByStatus(CampaignStatus status);

    /** Mọi workspace — dò chiến dịch còn dùng một đầu số trước khi xoá đầu số (SenderNumberService.delete). */
    List<Campaign> findByStatusIn(Collection<CampaignStatus> statuses);

    long countByCreatedAtLessThanEqual(Instant until);

    /**
     * Ứng viên để dựng "đang chạy tại T₀" từ HISTORY ({@link CampaignRunState}): tạo tới {@code until}, trạng thái hiện
     * tại thuộc {@code statuses}; {@code ws} null = toàn hệ thống.
     */
    @Query("SELECT c FROM Campaign c WHERE (:ws IS NULL OR c.workspaceId = :ws) AND c.createdAt <= :until "
            + "AND c.status IN :statuses")
    List<Campaign> findRunStateCandidates(@Param("ws") Long workspaceId, @Param("until") Instant until,
                                          @Param("statuses") Collection<CampaignStatus> statuses);

    /**
     * Workspace theo số chiến dịch → [id, code, name, status, số chiến dịch]; giảm dần theo số chiến dịch, hoà thì
     * theo code tăng dần. Chỉ workspace có ≥ 1 chiến dịch (gồm cả workspace LOCKED). Giới hạn bằng {@code pageable}.
     */
    @Query("SELECT w.id, w.code, w.name, w.status, COUNT(c) FROM Campaign c JOIN Workspace w ON w.id = c.workspaceId "
            + "GROUP BY w.id, w.code, w.name, w.status ORDER BY COUNT(c) DESC, w.code ASC")
    List<Object[]> topWorkspacesByCampaigns(Pageable pageable);

    /** Theo nhóm → [groupId, tổng số, số đang chạy]. */
    @Query("SELECT c.group.id, COUNT(c), SUM(CASE WHEN c.status = :running THEN 1 ELSE 0 END) FROM Campaign c "
            + "WHERE c.group.id IN :groupIds GROUP BY c.group.id")
    List<Object[]> countByGroups(@Param("groupIds") Collection<Long> groupIds, @Param("running") CampaignStatus running);

    /** Đến giờ chạy: SCHEDULED có START_AT ≤ now. */
    @Query("SELECT c FROM Campaign c WHERE c.status = :status AND c.startAt IS NOT NULL AND c.startAt <= :now")
    List<Campaign> findDueToStart(@Param("status") CampaignStatus status, @Param("now") Instant now);

    /** Hết hạn: trạng thái cho trước (RUNNING/PAUSED → hoàn thành, PENDING_APPROVAL → huỷ) có END_AT ≤ now. */
    @Query("SELECT c FROM Campaign c WHERE c.status IN :statuses AND c.endAt IS NOT NULL AND c.endAt <= :now")
    List<Campaign> findDueToEnd(@Param("statuses") Collection<CampaignStatus> statuses, @Param("now") Instant now);

    @Query(value = "SELECT nextval('LADS_CAMPAIGN_CODE_SEQ')", nativeQuery = true)
    long nextCodeNumber();

    /** Tên đã có trong workspace (không phân biệt hoa thường) — QA DEV-004. */
    String REF = "SELECT new com.unitel.unicampaign.domain.campaign.CampaignRef(c.id, c.code, c.name, c.status, c.startAt, "
            + "c.endAt, w.id, w.code, w.name) FROM Campaign c JOIN Workspace w ON w.id = c.workspaceId ";

    /**
     * Ứng viên Chiến dịch loại trừ: chiến dịch ở {@code status} của mọi workspace, trừ {@code exclude}, tìm theo tên / mã
     * ({@code q}: pattern LIKE đã chuẩn hoá hoặc null), mới bắt đầu trước.
     */
    @Query(REF + "WHERE c.status = :status AND (:exclude IS NULL OR c.id <> :exclude) "
            + "AND (:q IS NULL OR LOWER(c.name) LIKE :q ESCAPE '!' OR LOWER(c.code) LIKE :q ESCAPE '!') "
            + "ORDER BY c.startAt DESC, c.id DESC")
    List<CampaignRef> findRefsByStatus(@Param("status") CampaignStatus status, @Param("exclude") Long exclude,
                                       @Param("q") String q, Pageable pageable);

    @Query(REF + "WHERE c.id IN :ids")
    List<CampaignRef> findRefs(@Param("ids") Collection<Long> ids);

    @Query("SELECT COUNT(c) > 0 FROM Campaign c WHERE c.workspaceId = :ws AND LOWER(c.name) = LOWER(:name)")
    boolean existsName(@Param("ws") Long workspaceId, @Param("name") String name);
}
