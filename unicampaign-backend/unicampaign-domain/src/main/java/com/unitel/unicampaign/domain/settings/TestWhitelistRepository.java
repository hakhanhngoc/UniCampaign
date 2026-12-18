package com.unitel.unicampaign.domain.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TestWhitelistRepository extends JpaRepository<TestWhitelistEntry, Long> {

    List<TestWhitelistEntry> findAllByOrderByIsdnAsc();

    List<TestWhitelistEntry> findByEnabledTrueOrderByIsdnAsc();

    Optional<TestWhitelistEntry> findByIsdn(String isdn);

    /** ISDN (đã chuẩn hoá) trong {@code isdns} đang được bật trong whitelist. */
    List<TestWhitelistEntry> findByEnabledTrueAndIsdnIn(Collection<String> isdns);
}
