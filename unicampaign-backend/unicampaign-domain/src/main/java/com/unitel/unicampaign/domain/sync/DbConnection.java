package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.sync.SyncEnums.SourceType;
import com.unitel.unicampaign.domain.sync.SyncEnums.TestStatus;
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
 * LADS_DB_CONNECTION — CSDL nguồn cho đồng bộ dữ liệu, dùng chung cho nhiều tiến trình (BOC UBOC_DB_CONNECTION).
 * Mật khẩu lưu dạng mã hoá ({@code SecretCipher}), không bao giờ trả về API. Xoá = lưu trữ (ARCHIVED): tiến trình
 * đang gắn vẫn chạy được vì thông tin kết nối còn nguyên.
 */
@Entity
@Table(name = "LADS_DB_CONNECTION")
@Getter
@Setter
@NoArgsConstructor
public class DbConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_db_connection_seq")
    @SequenceGenerator(name = "lads_db_connection_seq", sequenceName = "LADS_DB_CONNECTION_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "NAME", nullable = false, length = 255)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "SOURCE_TYPE", nullable = false, length = 16)
    private SourceType sourceType;

    @Column(name = "CONNECTION_URL", nullable = false, length = 2000)
    private String connectionUrl;

    @Column(name = "USERNAME", length = 255)
    private String username;

    @Column(name = "PASSWORD_ENC", length = 2000)
    private String passwordEnc;

    @Column(name = "DESCRIPTION", length = 1000)
    private String description;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled = true;

    @Column(name = "LAST_TEST_AT")
    private Instant lastTestAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "LAST_TEST_STATUS", length = 16)
    private TestStatus lastTestStatus;

    @Column(name = "LAST_TEST_MESSAGE", length = 2000)
    private String lastTestMessage;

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

    public boolean hasPassword() {
        return passwordEnc != null && !passwordEnc.isBlank();
    }
}
