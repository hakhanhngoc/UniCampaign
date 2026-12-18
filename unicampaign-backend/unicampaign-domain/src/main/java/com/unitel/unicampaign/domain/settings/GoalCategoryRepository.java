package com.unitel.unicampaign.domain.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GoalCategoryRepository extends JpaRepository<GoalCategory, Long> {

    /** Theo thứ tự tạo (4 danh mục mặc định của V18 đứng đầu). */
    List<GoalCategory> findAllByOrderByIdAsc();

    List<GoalCategory> findByEnabledTrueOrderByIdAsc();

    Optional<GoalCategory> findByCode(String code);

    Optional<GoalCategory> findByNameIgnoreCase(String name);
}
