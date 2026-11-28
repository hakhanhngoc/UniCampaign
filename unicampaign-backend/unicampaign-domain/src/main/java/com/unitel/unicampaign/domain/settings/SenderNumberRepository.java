package com.unitel.unicampaign.domain.settings;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface SenderNumberRepository extends JpaRepository<SenderNumber, Long> {

    List<SenderNumber> findAllByOrderByIdAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);

    /** Mã các đầu số đang bật — đối chiếu khi gửi duyệt chiến dịch có hành động SMS (QA DEV-014). */
    @Query("SELECT s.code FROM SenderNumber s WHERE s.enabled = true")
    List<String> findEnabledCodes();
}
