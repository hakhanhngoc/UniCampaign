package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Một dòng LADS_CAMPAIGN_ACTION_LINK (V32). */
@Embeddable
public class CampaignTrackingLinkRow {

    @Column(name = "LINK_TEXT", length = 255)
    private String text;

    @Column(name = "LINK_URL", columnDefinition = "TEXT")
    private String url;

    protected CampaignTrackingLinkRow() {
    }

    static CampaignTrackingLinkRow of(TrackingLink l) {
        CampaignTrackingLinkRow r = new CampaignTrackingLinkRow();
        r.text = l.text();
        r.url = l.url();
        return r;
    }

    TrackingLink toRecord() {
        return new TrackingLink(text, url);
    }
}
