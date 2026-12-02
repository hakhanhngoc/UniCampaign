package com.unitel.unicampaign.domain.sync;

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
 * LADS_SYNC_DEPENDENCY — tiến trình {@code processId} chỉ chạy khi {@code dependsOnId} có lần chạy SUCCESS bắt đầu
 * trong {@code lookbackHours} giờ gần nhất; không thoả → lần chạy ghi BLOCKED. Không cho phép vòng lặp.
 */
@Entity
@Table(name = "LADS_SYNC_DEPENDENCY")
@Getter
@Setter
@NoArgsConstructor
public class SyncDependency {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_sync_dependency_seq")
    @SequenceGenerator(name = "lads_sync_dependency_seq", sequenceName = "LADS_SYNC_DEPENDENCY_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "PROCESS_ID", nullable = false)
    private Long processId;

    @Column(name = "DEPENDS_ON_ID", nullable = false)
    private Long dependsOnId;

    @Column(name = "LOOKBACK_HOURS", nullable = false)
    private int lookbackHours = 24;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 100)
    private String createdBy;
}
