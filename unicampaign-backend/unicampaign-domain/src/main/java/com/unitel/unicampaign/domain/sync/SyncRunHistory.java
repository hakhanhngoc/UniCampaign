package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.sync.SyncEnums.RunBy;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * LADS_SYNC_RUN_HISTORY — một lần chạy tiến trình. {@code snapshotDate}: ngày dữ liệu (APPEND_SNAPSHOT xoá/nạp theo
 * ngày này; chạy lại lần lỗi dùng lại ngày của lần gốc). {@code insertSql}/{@code cleanupSql}: câu engine đã sinh,
 * để đối chiếu khi lỗi. {@code rowsAffected} tăng dần trong lúc chạy (tiến độ) và là tổng số dòng khi xong.
 */
@Entity
@Table(name = "LADS_SYNC_RUN_HISTORY")
@Getter
@Setter
@NoArgsConstructor
public class SyncRunHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_sync_run_history_seq")
    @SequenceGenerator(name = "lads_sync_run_history_seq", sequenceName = "LADS_SYNC_RUN_HISTORY_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "PROCESS_ID", nullable = false)
    private Long processId;

    @Column(name = "STARTED_AT", nullable = false)
    private Instant startedAt;

    @Column(name = "ENDED_AT")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 16)
    private RunStatus status;

    @Column(name = "ROWS_AFFECTED")
    private Long rowsAffected;

    @Column(name = "ERROR_MESSAGE", columnDefinition = "TEXT")
    private String errorMessage;

    @Enumerated(EnumType.STRING)
    @Column(name = "RUN_BY", length = 16)
    private RunBy runBy;

    @Column(name = "RUN_BY_USER", length = 100)
    private String runByUser;

    @Column(name = "SNAPSHOT_DATE")
    private LocalDate snapshotDate;

    @Column(name = "RETRY_OF")
    private Long retryOf;

    @Column(name = "BLOCKED_REASON", length = 2000)
    private String blockedReason;

    @Column(name = "INSERT_SQL", columnDefinition = "TEXT")
    private String insertSql;

    @Column(name = "CLEANUP_SQL", columnDefinition = "TEXT")
    private String cleanupSql;

    public Long durationSeconds() {
        return startedAt == null || endedAt == null ? null : endedAt.getEpochSecond() - startedAt.getEpochSecond();
    }
}
