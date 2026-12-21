package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupStatus;
import com.unitel.unicampaign.domain.common.Texts;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * LADS_CAMPAIGN_GROUP — nhóm chiến dịch trong workspace (đặc tả "Nhóm chiến dịch", V23): lớp quản lý gom chiến dịch theo
 * chương trình. Liên kết nằm ở {@code Campaign.group}; nhóm không lưu danh sách chiến dịch. Tên duy nhất giữa các nhóm
 * ACTIVE của workspace, so theo {@link #nameNormalized} (trim, chữ thường, bỏ dấu). Xoá là xoá mềm (DELETED) — bản ghi giữ
 * lại để nhật ký tra tên nhóm.
 */
@Entity
@Table(name = "LADS_CAMPAIGN_GROUP")
@Getter
@Setter
@NoArgsConstructor
public class CampaignGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_campaign_group_seq")
    @SequenceGenerator(name = "lads_campaign_group_seq", sequenceName = "LADS_CAMPAIGN_GROUP_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "WORKSPACE_ID", nullable = false)
    private Long workspaceId;

    @Column(name = "NAME", nullable = false, length = 255)
    private String name;

    @Column(name = "NAME_NORMALIZED", nullable = false, length = 300)
    private String nameNormalized;

    @Column(name = "DESCRIPTION", length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 16)
    private GroupStatus status = GroupStatus.ACTIVE;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 64)
    private String createdBy;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;

    public boolean isActive() {
        return status == GroupStatus.ACTIVE;
    }

    @PrePersist
    @PreUpdate
    void normalize() {
        nameNormalized = Texts.fold(name == null ? "" : name.trim());
    }
}
