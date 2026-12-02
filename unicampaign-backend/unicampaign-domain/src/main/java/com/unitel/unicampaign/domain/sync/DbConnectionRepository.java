package com.unitel.unicampaign.domain.sync;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DbConnectionRepository extends JpaRepository<DbConnection, Long> {

    List<DbConnection> findAllByOrderByIdAsc();

    List<DbConnection> findByArchivedOrderByIdAsc(boolean archived);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
