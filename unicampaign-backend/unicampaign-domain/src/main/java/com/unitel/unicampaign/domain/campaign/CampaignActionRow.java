package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import com.unitel.unicampaign.domain.campaign.CampaignJson.WhatsAppMessage;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.segment.SegmentConditionRow;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * LADS_CAMPAIGN_ACTION (V32) — một bước trong nhóm hành động. Chỉ {@link CampaignActionGroupRow} tạo / đọc (qua record
 * {@link CampaignAction}); {@code actionKey} là id chuỗi FE sinh (LADS_CAMPAIGN_SEND.ACTION_ID).
 */
@Entity
@Table(name = "LADS_CAMPAIGN_ACTION")
public class CampaignActionRow {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_campaign_action_seq")
    @SequenceGenerator(name = "lads_campaign_action_seq", sequenceName = "LADS_CAMPAIGN_ACTION_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "GROUP_ID", nullable = false)
    private CampaignActionGroupRow group;

    @Column(name = "SORT_ORDER", nullable = false)
    private int sortOrder;

    @Column(name = "ACTION_KEY", length = 64)
    private String actionKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "TYPE", length = 40)
    private ActionType type;

    @Column(name = "DELAY_MINUTES", nullable = false)
    private int delayMinutes;

    @Column(name = "SENDER_ID", length = 64)
    private String senderId;

    @Column(name = "SUBJECT", columnDefinition = "TEXT")
    private String subject;

    @Column(name = "CONTENT", columnDefinition = "TEXT")
    private String content;

    @Column(name = "TEMPLATE_ID", length = 255)
    private String templateId;

    @Column(name = "AMOUNT", precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "PACKAGE_CODE", length = 64)
    private String packageCode;

    @Column(name = "VALIDITY_DAYS")
    private Integer validityDays;

    /** Có khối whatsapp (hành động WhatsApp) — null ≠ khối rỗng. */
    @Column(name = "WA_SET", nullable = false)
    private boolean waSet;

    @Column(name = "WA_TEMPLATE_LANG", length = 16)
    private String waTemplateLang;

    @Column(name = "WA_HEADER_TYPE", length = 16)
    private String waHeaderType;

    @Column(name = "WA_HEADER", columnDefinition = "TEXT")
    private String waHeader;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_ACTION_CONDITION", joinColumns = @JoinColumn(name = "ACTION_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = 100)
    private List<SegmentConditionRow> sendConditions = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_ACTION_LINK", joinColumns = @JoinColumn(name = "ACTION_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = 100)
    private List<CampaignTrackingLinkRow> trackingLinks = new ArrayList<>();

    /** Tham số thân template theo thứ tự {{1}}, {{2}}… (giữ cả giá trị rỗng). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_ACTION_WA_PARAM", joinColumns = @JoinColumn(name = "ACTION_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "PARAM_VALUE", columnDefinition = "TEXT")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = 100)
    private List<String> waParams = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_ACTION_WA_BUTTON", joinColumns = @JoinColumn(name = "ACTION_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "PARAM_VALUE", columnDefinition = "TEXT")
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = 100)
    private List<String> waButtonParams = new ArrayList<>();

    protected CampaignActionRow() {
    }

    static CampaignActionRow of(CampaignActionGroupRow group, int sortOrder, CampaignAction a) {
        CampaignActionRow r = new CampaignActionRow();
        r.group = group;
        r.sortOrder = sortOrder;
        r.actionKey = a.id();
        r.type = a.type();
        r.delayMinutes = a.delayMinutes();
        r.senderId = a.senderId();
        r.subject = a.subject();
        r.content = a.content();
        r.templateId = a.templateId();
        r.amount = a.amount();
        r.packageCode = a.packageCode();
        r.validityDays = a.validityDays();
        r.sendConditions.addAll(SegmentConditionRow.rows(a.sendConditions()));
        if (a.trackingLinks() != null) {
            for (TrackingLink l : a.trackingLinks()) {
                if (l != null) {
                    r.trackingLinks.add(CampaignTrackingLinkRow.of(l));
                }
            }
        }
        WhatsAppMessage w = a.whatsapp();
        if (w != null) {
            r.waSet = true;
            r.waTemplateLang = w.templateLang();
            r.waHeaderType = w.headerType();
            r.waHeader = w.header();
            if (w.params() != null) {
                r.waParams.addAll(w.params());
            }
            if (w.buttonParams() != null) {
                r.waButtonParams.addAll(w.buttonParams());
            }
        }
        return r;
    }

    CampaignAction toRecord() {
        WhatsAppMessage w = waSet
                ? new WhatsAppMessage(waTemplateLang, Collections.unmodifiableList(new ArrayList<>(waParams)), waHeaderType,
                waHeader, Collections.unmodifiableList(new ArrayList<>(waButtonParams)))
                : null;
        return new CampaignAction(actionKey, type, delayMinutes, senderId, subject, content, templateId, plain(amount),
                packageCode, validityDays, SegmentConditionRow.records(sendConditions),
                trackingLinks.stream().map(CampaignTrackingLinkRow::toRecord).toList(), w);
    }

    /** NUMERIC(19,4) đọc ra 10000.5000 → 10000.5 (như số FE gửi). */
    static BigDecimal plain(BigDecimal v) {
        if (v == null) {
            return null;
        }
        BigDecimal s = v.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0) : s;
    }
}
