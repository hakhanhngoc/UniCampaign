package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;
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

/**
 * LADS_SYNC_PROCESS — tiến trình đồng bộ: chạy {@code sqlCommand} trên CSDL nguồn, nạp kết quả vào
 * {@code targetTable} (bảng của UniCampaign) theo {@code loadStrategy}, theo lịch {@code scheduleCron} (cú pháp
 * Quartz; trống = chỉ chạy tay). Tên cột kết quả SELECT phải trùng tên cột bảng đích.
 */
@Entity
@Table(name = "LADS_SYNC_PROCESS")
@Getter
@Setter
@NoArgsConstructor
public class SyncProcess {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_sync_process_seq")
    @SequenceGenerator(name = "lads_sync_process_seq", sequenceName = "LADS_SYNC_PROCESS_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "NAME", nullable = false, length = 255)
    private String name;

    @Column(name = "DATABASE_ID", nullable = false)
    private Long databaseId;

    @Column(name = "SQL_COMMAND", columnDefinition = "TEXT")
    private String sqlCommand;

    /** Luôn chữ thường (PostgreSQL gập tên không quote về chữ thường). */
    @Column(name = "TARGET_TABLE", nullable = false, length = 63)
    private String targetTable;

    @Column(name = "SCHEDULE_CRON", length = 120)
    private String scheduleCron;

    @Enumerated(EnumType.STRING)
    @Column(name = "LOAD_STRATEGY", nullable = false, length = 20)
    private LoadStrategy loadStrategy = LoadStrategy.TRUNCATE_LOAD;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled = true;

    @Column(name = "LAST_RUN_AT")
    private Instant lastRunAt;

    /** Chỉ SUCCESS / FAILED (lần chạy gần nhất đã xong); đang chạy thì API tự đổi thành RUNNING. */
    @Enumerated(EnumType.STRING)
    @Column(name = "LAST_STATUS", length = 16)
    private RunStatus lastStatus;

    @Column(name = "ARCHIVED", nullable = false)
    private boolean archived;

    @Column(name = "ARCHIVED_AT")
    private Instant archivedAt;

    @Column(name = "ARCHIVED_BY", length = 100)
    private String archivedBy;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 100)
    private String createdBy;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 100)
    private String updatedBy;

    /** Có lịch tự chạy: đang bật, chưa lưu trữ, có cron. */
    public boolean isScheduled() {
        return enabled && !archived && scheduleCron != null && !scheduleCron.isBlank();
    }
}
