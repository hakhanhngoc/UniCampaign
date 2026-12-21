package com.unitel.unicampaign.domain.mail;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface MailOutboxRepository extends JpaRepository<MailOutbox, Long> {

    /** Thư chờ gửi đã tới hạn, cũ nhất trước. */
    List<MailOutbox> findTop20ByStatusAndNextAtLessThanEqualOrderByNextAtAscIdAsc(MailStatus status, Instant now);

    /** Thư báo lỗi gần nhất của chiến dịch — mốc tổng hợp tiếp theo và giới hạn một thư mỗi khoảng. */
    Optional<MailOutbox> findFirstByCampaignIdAndKindOrderByCreatedAtDescIdDesc(Long campaignId, MailKind kind);

    boolean existsByCampaignIdAndKind(Long campaignId, MailKind kind);

    /** Nhật ký cho màn cấu hình: {@code status} null = mọi trạng thái. */
    @Query("SELECT m FROM MailOutbox m WHERE (:status IS NULL OR m.status = :status)")
    Page<MailOutbox> search(@Param("status") MailStatus status, Pageable pageable);

    /** Tắt gửi mail → thư còn chờ thành SKIPPED (không gửi muộn khi bật lại). */
    @Modifying
    @Query("UPDATE MailOutbox m SET m.status = :skipped, m.lastError = :reason WHERE m.status = :pending")
    int skipPending(@Param("pending") MailStatus pending, @Param("skipped") MailStatus skipped,
                    @Param("reason") String reason);
}
