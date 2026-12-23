package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Một dòng LADS_CAMPAIGN_HISTORY (V32) — {@link HistoryEntry} với mốc thời gian là TIMESTAMPTZ. */
@Embeddable
public class CampaignHistoryRow {

    @Column(name = "EVENT_AT", nullable = false)
    private Instant at;

    @Column(name = "ACTOR", length = 64)
    private String actor;

    @Column(name = "ACTION", nullable = false, length = 40)
    private String action;

    @Column(name = "NOTE", columnDefinition = "TEXT")
    private String note;

    protected CampaignHistoryRow() {
    }

    CampaignHistoryRow(Instant at, String actor, String action, String note) {
        this.at = at;
        this.actor = actor;
        this.action = action == null ? "" : action;
        this.note = note;
    }

    /** {@code at} không đọc được (ISO-8601) → {@code fallback}. */
    static CampaignHistoryRow of(HistoryEntry e, Instant fallback) {
        Instant t = fallback;
        if (e.at() != null) {
            try {
                t = Instant.parse(e.at());
            } catch (DateTimeParseException ignored) {
                // giữ fallback
            }
        }
        return new CampaignHistoryRow(t, e.actor(), e.action(), e.note());
    }

    HistoryEntry toRecord() {
        return new HistoryEntry(at.toString(), actor, action, note);
    }
}
