package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.MonthMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** LADS_CAMPAIGN_SCHEDULE_FRAME (V32) — một khung thời gian của lịch lặp. Chỉ {@link Campaign} tạo / đọc. */
@Entity
@Table(name = "LADS_CAMPAIGN_SCHEDULE_FRAME")
public class CampaignScheduleFrameRow {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_campaign_schedule_frame_seq")
    @SequenceGenerator(name = "lads_campaign_schedule_frame_seq", sequenceName = "LADS_CAMPAIGN_SCHEDULE_FRAME_SEQ",
            allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "CAMPAIGN_ID", nullable = false)
    private Campaign campaign;

    @Column(name = "SORT_ORDER", nullable = false)
    private int sortOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "UNIT", length = 10)
    private RecurUnit unit;

    @Column(name = "EVERY")
    private Integer every;

    @Column(name = "SEND_TIME", length = 8)
    private String sendTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "MONTH_MODE", length = 10)
    private MonthMode monthMode;

    @Column(name = "MONTH_DAY")
    private Integer monthDay;

    @Column(name = "WEEK_ORDINAL")
    private Integer weekOrdinal;

    @Column(name = "WEEKDAY")
    private Integer weekday;

    @Column(name = "MAX_RUNS")
    private Integer maxRuns;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_CAMPAIGN_FRAME_WEEKDAY", joinColumns = @JoinColumn(name = "FRAME_ID"))
    @OrderColumn(name = "SORT_ORDER")
    @Column(name = "WEEKDAY", nullable = false)
    @Fetch(FetchMode.SELECT)
    @BatchSize(size = 100)
    private List<Integer> weekdays = new ArrayList<>();

    protected CampaignScheduleFrameRow() {
    }

    static CampaignScheduleFrameRow of(Campaign campaign, int sortOrder, ScheduleFrame f) {
        CampaignScheduleFrameRow r = new CampaignScheduleFrameRow();
        r.campaign = campaign;
        r.sortOrder = sortOrder;
        r.unit = f.unit();
        r.every = f.every();
        r.sendTime = f.sendTime();
        r.monthMode = f.monthMode();
        r.monthDay = f.monthDay();
        r.weekOrdinal = f.weekOrdinal();
        r.weekday = f.weekday();
        r.maxRuns = f.maxRuns();
        if (f.weekdays() != null) {
            f.weekdays().stream().filter(Objects::nonNull).forEach(r.weekdays::add);
        }
        return r;
    }

    ScheduleFrame toRecord() {
        return new ScheduleFrame(unit, every, sendTime, List.copyOf(weekdays), monthMode, monthDay, weekOrdinal, weekday,
                maxRuns);
    }
}
