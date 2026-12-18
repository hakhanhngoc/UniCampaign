package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SegmentRepository extends JpaRepository<Segment, Long> {

    String SEARCH_WHERE = "s.workspaceId = :ws "
            + "AND (:type IS NULL OR s.type = :type) "
            + "AND (:status IS NULL OR s.status = :status) "
            + "AND (:q IS NULL OR LOWER(s.name) LIKE :q ESCAPE '!')";

    /** {@code q}: pattern LIKE đã chuẩn hoá ({@code Texts.likePattern}) hoặc null. */
    @Query(value = "SELECT s FROM Segment s WHERE " + SEARCH_WHERE + " ORDER BY s.createdAt DESC, s.id DESC",
            countQuery = "SELECT COUNT(s) FROM Segment s WHERE " + SEARCH_WHERE)
    Page<Segment> search(@Param("ws") Long workspaceId, @Param("type") SegmentType type,
                         @Param("status") SegmentStatus status, @Param("q") String q, Pageable pageable);

    Optional<Segment> findByIdAndWorkspaceId(Long id, Long workspaceId);

    @Query("SELECT COUNT(s) > 0 FROM Segment s WHERE s.workspaceId = :ws AND LOWER(s.name) = LOWER(:name)")
    boolean existsName(@Param("ws") Long workspaceId, @Param("name") String name);

    @Query("SELECT s.id FROM Segment s WHERE s.type IN :types AND s.status = :status ORDER BY s.id")
    List<Long> findIdsByTypeInAndStatus(@Param("types") Collection<SegmentType> types, @Param("status") SegmentStatus status);

    /** Số chiến dịch dùng từng tệp → [segmentId, count]. Tệp đang được dùng thì không xoá được. */
    @Query("SELECT c.segment.id, COUNT(c) FROM Campaign c WHERE c.segment.id IN :ids GROUP BY c.segment.id")
    List<Object[]> countCampaignRefs(@Param("ids") Collection<Long> ids);

    /** Như {@link #countCampaignRefs} nhưng chỉ đếm chiến dịch chưa kết thúc (status không thuộc {@code finished}). */
    @Query("SELECT c.segment.id, COUNT(c) FROM Campaign c WHERE c.segment.id IN :ids AND c.status NOT IN :finished "
            + "GROUP BY c.segment.id")
    List<Object[]> countActiveCampaignRefs(@Param("ids") Collection<Long> ids,
                                           @Param("finished") Collection<CampaignStatus> finished);

    /** Mã các chiến dịch chưa kết thúc đang dùng tệp — nêu trong thông báo khi không lưu trữ được. */
    @Query("SELECT c.code FROM Campaign c WHERE c.segment.id = :id AND c.status NOT IN :finished ORDER BY c.id")
    List<String> findActiveCampaignCodes(@Param("id") Long id, @Param("finished") Collection<CampaignStatus> finished);
}
