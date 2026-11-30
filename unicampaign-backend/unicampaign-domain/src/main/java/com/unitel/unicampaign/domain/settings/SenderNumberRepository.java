package com.unitel.unicampaign.domain.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SenderNumberRepository extends JpaRepository<SenderNumber, Long> {

    List<SenderNumber> findAllByOrderByIdAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);
}
