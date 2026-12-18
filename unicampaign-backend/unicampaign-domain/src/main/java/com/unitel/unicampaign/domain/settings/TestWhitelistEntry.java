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
 * LADS_TEST_WHITELIST (V15) — số nội bộ được phép nhận tin bắn thử của chiến dịch (SRS BR-06.17). Danh sách chung toàn
 * hệ thống; chỉ dòng {@code enabled} mới cho bắn thử. ISDN đã chuẩn hoá 856…, duy nhất.
 */
@Entity
@Table(name = "LADS_TEST_WHITELIST")
@Getter
@Setter
@NoArgsConstructor
public class TestWhitelistEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_test_whitelist_seq")
    @SequenceGenerator(name = "lads_test_whitelist_seq", sequenceName = "LADS_TEST_WHITELIST_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "ISDN", nullable = false, length = 20)
    private String isdn;

    @Column(name = "NOTE", length = 255)
    private String note;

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
