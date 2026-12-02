package com.unitel.unicampaign.domain.sync;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SyncDependencyRepository extends JpaRepository<SyncDependency, Long> {

    /** Các tiến trình mà {@code processId} cần (thượng nguồn). */
    List<SyncDependency> findByProcessIdOrderByIdAsc(Long processId);

    /** Các tiến trình đang phụ thuộc {@code dependsOnId} (hạ nguồn). */
    List<SyncDependency> findByDependsOnIdOrderByIdAsc(Long dependsOnId);

    boolean existsByProcessIdAndDependsOnId(Long processId, Long dependsOnId);

    Optional<SyncDependency> findByIdAndProcessId(Long id, Long processId);
}
