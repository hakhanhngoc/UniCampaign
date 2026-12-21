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

    /**
     * Lọc danh sách: {@code allStatuses} = bỏ lọc trạng thái (khi đó {@code statuses} chỉ là giá trị giả, JPQL không nhận
     * IN rỗng); {@code ungrouped} = chỉ chiến dịch chưa thuộc nhóm (bộ lọc "Chưa thuộc nhóm"); {@code q} so với tên đã bỏ
     * dấu ({@code NAME_FOLD}) hoặc mã — pattern từ {@code Texts.foldLikePattern}.
     */
    String SEARCH_WHERE = "c.workspaceId = :ws "
            + "AND (:allStatuses = true OR c.status IN :statuses) "
            + "AND (:mode IS NULL OR c.mode = :mode) "
            + "AND (:groupId IS NULL OR c.group.id = :groupId) "
            + "AND (:ungrouped = false OR c.group IS NULL) "
            + "AND (:q IS NULL OR c.nameFold LIKE :q ESCAPE '!' OR LOWER(c.code) LIKE :q ESCAPE '!')";

    /** Nhóm + tệp fetch sẵn (DTO danh sách cần groupName/segmentName, open-in-view tắt). Thứ tự lấy từ {@code pageable}. */
    @Query(value = "SELECT c FROM Campaign c LEFT JOIN FETCH c.group LEFT JOIN FETCH c.segment WHERE " + SEARCH_WHERE,
            countQuery = "SELECT COUNT(c) FROM Campaign c WHERE " + SEARCH_WHERE)
    Page<Campaign> search(@Param("ws") Long workspaceId, @Param("allStatuses") boolean allStatuses,
                          @Param("statuses") Collection<CampaignStatus> statuses, @Param("mode") CampaignMode mode,
                          @Param("groupId") Long groupId, @Param("ungrouped") boolean ungrouped, @Param("q") String q,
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

    /** Theo nhóm × trạng thái → [groupId, status, số chiến dịch] (thanh Tình trạng chiến dịch, BR-17). */
    @Query("SELECT c.group.id, c.status, COUNT(c) FROM Campaign c WHERE c.group.id IN :groupIds GROUP BY c.group.id, c.status")
    List<Object[]> statusCountsByGroups(@Param("groupIds") Collection<Long> groupIds);

    /** Mọi chiến dịch của nhóm (cây chiến dịch ở Chi tiết nhóm), tệp fetch sẵn. */
    @Query("SELECT c FROM Campaign c LEFT JOIN FETCH c.segment WHERE c.workspaceId = :ws AND c.group.id = :groupId")
    List<Campaign> findInGroup(@Param("ws") Long workspaceId, @Param("groupId") Long groupId);

    /** Chiến dịch thuộc chuỗi chưa kết thúc trong nhóm — chặn xoá nhóm (P-07). */
    @Query("SELECT COUNT(c) FROM Campaign c WHERE c.group.id = :groupId AND c.rootCampaignId IS NOT NULL "
            + "AND c.status IN :statuses")
    long countChainMembersInGroup(@Param("groupId") Long groupId, @Param("statuses") Collection<CampaignStatus> statuses);

    /** Nhóm có chuỗi chưa kết thúc trong {@code groupIds}. */
    @Query("SELECT DISTINCT c.group.id FROM Campaign c WHERE c.group.id IN :groupIds AND c.rootCampaignId IS NOT NULL "
            + "AND c.status IN :statuses")
    List<Long> groupsWithChainMembers(@Param("groupIds") Collection<Long> groupIds,
                                      @Param("statuses") Collection<CampaignStatus> statuses);

    /**
     * "Thêm chiến dịch có sẵn" (mục 3.6): chiến dịch độc lập (không nguồn, không thuộc chuỗi) chưa thuộc nhóm nào.
     * Lọc trạng thái / tìm như {@link #search}.
     */
    String CANDIDATE_WHERE = "c.workspaceId = :ws AND c.group IS NULL AND c.parentCampaignId IS NULL "
            + "AND c.rootCampaignId IS NULL AND (:allStatuses = true OR c.status IN :statuses) "
            + "AND (:q IS NULL OR c.nameFold LIKE :q ESCAPE '!' OR LOWER(c.code) LIKE :q ESCAPE '!')";

    @Query(value = "SELECT c FROM Campaign c LEFT JOIN FETCH c.segment WHERE " + CANDIDATE_WHERE,
            countQuery = "SELECT COUNT(c) FROM Campaign c WHERE " + CANDIDATE_WHERE)
    Page<Campaign> groupCandidates(@Param("ws") Long workspaceId, @Param("allStatuses") boolean allStatuses,
                                   @Param("statuses") Collection<CampaignStatus> statuses, @Param("q") String q,
                                   Pageable pageable);

    /** Các chiến dịch có id trong {@code ids} của workspace (thêm vào nhóm). */
    @Query("SELECT c FROM Campaign c LEFT JOIN FETCH c.group WHERE c.workspaceId = :ws AND c.id IN :ids")
    List<Campaign> findInWorkspace(@Param("ws") Long workspaceId, @Param("ids") Collection<Long> ids);

    // ───── Chuỗi kế thừa (V23) ─────

    /** Mọi chiến dịch của chuỗi (kể cả gốc — gốc trỏ ROOT_CAMPAIGN_ID về chính nó). */
    @Query("SELECT c FROM Campaign c LEFT JOIN FETCH c.group LEFT JOIN FETCH c.segment WHERE c.rootCampaignId = :rootId")
    List<Campaign> findChain(@Param("rootId") Long rootId);

    /**
     * [id, rootCampaignId, parentCampaignId, status, chainControl] của các chuỗi {@code rootIds} — tính thông tin chuỗi
     * cho danh sách.
     */
    @Query("SELECT c.id, c.rootCampaignId, c.parentCampaignId, c.status, c.chainControl FROM Campaign c "
            + "WHERE c.rootCampaignId IN :rootIds")
    List<Object[]> chainMembers(@Param("rootIds") Collection<Long> rootIds);

    boolean existsByParentCampaignId(Long parentCampaignId);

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
