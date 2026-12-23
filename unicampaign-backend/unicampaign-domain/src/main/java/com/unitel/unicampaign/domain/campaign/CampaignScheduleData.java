package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.FixedDayMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.FixedDay;
import com.unitel.unicampaign.domain.campaign.CampaignJson.RelativeSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.campaign.CampaignJson.SilentHours;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.util.List;

/**
 * Các cột đơn của lịch chạy — bảng LADS_CAMPAIGN_SCHEDULE (V32, 1–1 với chiến dịch). Danh sách thứ trong tuần (dạng cũ)
 * và khung thời gian nằm ở {@link Campaign}. Cờ {@code *_SET}: có khối silentHours / relative / fixedDay hay không.
 */
@Embeddable
public class CampaignScheduleData {

    static final String TABLE = "LADS_CAMPAIGN_SCHEDULE";

    @Enumerated(EnumType.STRING)
    @Column(table = TABLE, name = "TYPE", length = 24)
    private ScheduleType type;

    @Column(table = TABLE, name = "START_AT", length = 40)
    private String startAt;

    @Column(table = TABLE, name = "END_AT", length = 40)
    private String endAt;

    @Column(table = TABLE, name = "EVERY")
    private Integer every;

    @Enumerated(EnumType.STRING)
    @Column(table = TABLE, name = "UNIT", length = 10)
    private RecurUnit unit;

    @Column(table = TABLE, name = "SEND_TIME", length = 8)
    private String sendTime;

    @Column(table = TABLE, name = "SILENT_SET", nullable = false)
    private boolean silentSet;

    @Column(table = TABLE, name = "SILENT_ENABLED", nullable = false)
    private boolean silentEnabled;

    @Column(table = TABLE, name = "SILENT_FROM", length = 8)
    private String silentFrom;

    @Column(table = TABLE, name = "SILENT_TO", length = 8)
    private String silentTo;

    @Column(table = TABLE, name = "ADVANCED")
    private Boolean advanced;

    @Column(table = TABLE, name = "RELATIVE_SET", nullable = false)
    private boolean relativeSet;

    @Column(table = TABLE, name = "REL_OFFSET_DAYS")
    private Integer relOffsetDays;

    @Column(table = TABLE, name = "REL_RUN_TIME", length = 8)
    private String relRunTime;

    @Column(table = TABLE, name = "FIXED_DAY_SET", nullable = false)
    private boolean fixedDaySet;

    @Enumerated(EnumType.STRING)
    @Column(table = TABLE, name = "FIXED_MODE", length = 16)
    private FixedDayMode fixedMode;

    @Column(table = TABLE, name = "FIXED_DAY")
    private Integer fixedDay;

    @Column(table = TABLE, name = "FIXED_WEEK")
    private Integer fixedWeek;

    @Column(table = TABLE, name = "FIXED_WEEKDAY")
    private Integer fixedWeekday;

    protected CampaignScheduleData() {
    }

    /** Lịch rỗng ({@code {}}) — chiến dịch nháp chưa chọn lịch. */
    static CampaignScheduleData empty() {
        return new CampaignScheduleData();
    }

    static CampaignScheduleData of(CampaignSchedule s) {
        CampaignScheduleData d = new CampaignScheduleData();
        d.type = s.type();
        d.startAt = s.startAt();
        d.endAt = s.endAt();
        d.every = s.every();
        d.unit = s.unit();
        d.sendTime = s.sendTime();
        SilentHours sh = s.silentHours();
        if (sh != null) {
            d.silentSet = true;
            d.silentEnabled = sh.enabled();
            d.silentFrom = sh.from();
            d.silentTo = sh.to();
        }
        d.advanced = s.advanced();
        RelativeSchedule rel = s.relative();
        if (rel != null) {
            d.relativeSet = true;
            d.relOffsetDays = rel.offsetDays();
            d.relRunTime = rel.runTime();
            FixedDay fd = rel.fixedDay();
            if (fd != null) {
                d.fixedDaySet = true;
                d.fixedMode = fd.mode();
                d.fixedDay = fd.day();
                d.fixedWeek = fd.week();
                d.fixedWeekday = fd.weekday();
            }
        }
        return d;
    }

    CampaignSchedule toRecord(List<Integer> weekdays, List<ScheduleFrame> frames) {
        SilentHours sh = silentSet ? new SilentHours(silentEnabled, silentFrom, silentTo) : null;
        RelativeSchedule rel = relativeSet
                ? new RelativeSchedule(relOffsetDays,
                fixedDaySet ? new FixedDay(fixedMode, fixedDay, fixedWeek, fixedWeekday) : null, relRunTime)
                : null;
        return new CampaignSchedule(type, startAt, endAt, every, unit, weekdays, sendTime, sh, advanced, frames, rel);
    }
}
