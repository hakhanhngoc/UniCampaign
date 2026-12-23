package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.util.ArrayList;
import java.util.List;

/**
 * LADS_CAMPAIGN_ACTION_GROUP (V32) — một nhóm hành động của chiến dịch. Chỉ {@link Campaign} tạo / đọc (qua record
 * {@link ActionGroup}); {@code groupKey} là id chuỗi FE sinh (LADS_CAMPAIGN_SEND.GROUP_ID trỏ theo khoá này).
 */
@Entity
@Table(name = "LADS_CAMPAIGN_ACTION_GROUP")
public class CampaignActionGroupRow {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_campaign_action_group_seq")
    @SequenceGenerator(name = "lads_campaign_action_group_seq", sequenceName = "LADS_CAMPAIGN_ACTION_GROUP_SEQ",
            allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "CAMPAIGN_ID", nullable = false)
    private Campaign campaign;

    @Column(name = "SORT_ORDER", nullable = false)
    private int sortOrder;

    @Column(name = "GROUP_KEY", length = 64)
    private String groupKey;

    @Column(name = "NAME", length = 255)
    private String name;

    @Column(name = "ALLOCATION_PERCENT", nullable = false)
    private int allocationPercent;

    @Column(name = "IS_CONTROL", nullable = false)
    private boolean control;

    @Enumerated(EnumType.STRING)
    @Column(name = "MODE", length = 16)
    private GroupMode mode;

    @OneToMany(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("sortOrder")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = 100)
    private List<CampaignActionRow> actions = new ArrayList<>();

    protected CampaignActionGroupRow() {
    }

    static CampaignActionGroupRow of(Campaign campaign, int sortOrder, ActionGroup g) {
        CampaignActionGroupRow r = new CampaignActionGroupRow();
        r.campaign = campaign;
        r.sortOrder = sortOrder;
        r.groupKey = g.id();
        r.name = g.name();
        r.allocationPercent = g.allocationPercent();
        r.control = g.isControl();
        r.mode = g.mode();
        if (g.actions() != null) {
            int i = 0;
            for (CampaignAction a : g.actions()) {
                if (a != null) {
                    r.actions.add(CampaignActionRow.of(r, i++, a));
                }
            }
        }
        return r;
    }

    ActionGroup toRecord() {
        return new ActionGroup(groupKey, name, allocationPercent, control, mode,
                actions.stream().map(CampaignActionRow::toRecord).toList());
    }
}
