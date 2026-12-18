package com.unitel.unicampaign.domain.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * LADS_GOAL_CATEGORY (V18) — danh mục "Mục tiêu chuẩn" của chiến dịch (SRS UC-21, UC-06 trường 15, BR-04.5). Chung toàn
 * hệ thống, SUPER_ADMIN thêm / sửa / bật-tắt, không xoá. {@code code} cố định sau khi tạo; chiến dịch lưu id trong
 * {@code goal.categoryId}.
 */
@Entity
@Table(name = "LADS_GOAL_CATEGORY")
@Getter
@Setter
@NoArgsConstructor
public class GoalCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_goal_category_seq")
    @SequenceGenerator(name = "lads_goal_category_seq", sequenceName = "LADS_GOAL_CATEGORY_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "CODE", nullable = false, length = 32, updatable = false)
    private String code;

    @Column(name = "NAME", nullable = false, length = 100)
    private String name;

    @Column(name = "DESCRIPTION", length = 500)
    private String description;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled = true;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 64)
    private String createdBy;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;
}
