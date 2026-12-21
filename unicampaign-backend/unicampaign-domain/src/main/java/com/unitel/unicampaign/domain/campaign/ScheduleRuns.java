package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.MonthMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.common.Times;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * "Số kỳ lặp" của công thức chi phí dự kiến (SRS BR-06.6): số lần chiến dịch chạy theo lịch.
 * <ul>
 *   <li>{@code NOW} / {@code ONCE}: 1.</li>
 *   <li>Chiến dịch vô hạn — loại Theo sự kiện, hoặc lịch lặp chưa có ngày kết thúc / chưa có khung: ước tính 1 kỳ và
 *   đánh dấu {@link Runs#perCycle()} để giao diện khuyên đặt ngân sách tối đa.</li>
 *   <li>{@code RECURRING}: đếm mọi thời điểm chạy của các khung trong {@code startAt} → {@code endAt} (giờ Lào), mỗi
 *   khung dừng ở {@code maxRuns} của nó; hai khung trùng một thời điểm tính một lần (contract §15).</li>
 * </ul>
 * Cách hiểu khung thời gian (để engine đợt 3 chạy giống): DAY lặp mỗi n ngày tính từ ngày bắt đầu; WEEK lặp mỗi n tuần
 * tính từ tuần (thứ 2 → CN) chứa ngày bắt đầu, vào các thứ đã chọn; MONTH lặp mỗi n tháng tính từ tháng bắt đầu, vào ngày
 * {@code monthDay} (tháng thiếu ngày đó → ngày cuối tháng) hoặc vào thứ {@code weekday} của tuần {@code weekOrdinal}.
 * Tắt cài đặt nâng cao (hoặc trường nâng cao trống) → mỗi 1 đơn vị, theo thứ / ngày của ngày bắt đầu, không giới hạn lần.
 */
public final class ScheduleRuns {

    /** Chặn vòng lặp với khoảng chạy rất dài; quá mức này chi phí đã vô nghĩa. */
    static final int CAP = 100_000;

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * @param count    số kỳ lặp dùng trong công thức
     * @param perCycle true khi chiến dịch vô hạn / chưa xác định được số kỳ: {@code count} = 1 là ước tính cho 1 kỳ
     */
    public record Runs(int count, boolean perCycle) {
        static final Runs ONE = new Runs(1, false);
        static final Runs PER_CYCLE = new Runs(1, true);
    }

    private ScheduleRuns() {
    }

    public static Runs count(CampaignType type, CampaignSchedule s, Instant startAt, Instant endAt) {
        if (type == CampaignType.EVENT) {
            return Runs.PER_CYCLE;
        }
        if (s == null || s.type() != ScheduleType.RECURRING) {
            return Runs.ONE;
        }
        if (startAt == null || endAt == null) {
            return Runs.PER_CYCLE;
        }
        List<ScheduleFrame> frames = framesOf(s);
        if (frames.isEmpty()) {
            return Runs.PER_CYCLE;
        }
        boolean advanced = advancedOf(s);
        Set<Instant> out = new HashSet<>();
        for (ScheduleFrame f : frames) {
            addFrame(out, f, advanced, startAt, endAt);
            if (out.size() >= CAP) {
                break;
            }
        }
        return new Runs(Math.min(out.size(), CAP), false);
    }

    /**
     * Mọi thời điểm chạy của lịch lặp trong {@code startAt} → {@code endAt}, tăng dần, tối đa {@code cap} (cùng cách hiểu
     * khung thời gian với {@link #count}). Lịch không phải RECURRING / thiếu mốc / chưa có khung → rỗng. Dùng để tính kỳ
     * của chuỗi kế thừa ({@link ChainSchedule}).
     */
    public static List<Instant> instants(CampaignSchedule s, Instant startAt, Instant endAt, int cap) {
        if (s == null || s.type() != ScheduleType.RECURRING || startAt == null || endAt == null) {
            return List.of();
        }
        boolean advanced = advancedOf(s);
        Set<Instant> out = new HashSet<>();
        for (ScheduleFrame f : framesOf(s)) {
            addFrame(out, f, advanced, startAt, endAt);
            if (out.size() >= CAP) {
                break;
            }
        }
        return out.stream().sorted().limit(cap).toList();
    }

    /** Lịch cũ (một chu kỳ every/unit/weekdays/sendTime, chưa có khung) đọc như một khung — giống {@code loadSchedule} ở FE. */
    static List<ScheduleFrame> framesOf(CampaignSchedule s) {
        if (s.frames() != null && !s.frames().isEmpty()) {
            return s.frames().stream().filter(Objects::nonNull).toList();
        }
        if (s.unit() == null) {
            return List.of();
        }
        return List.of(new ScheduleFrame(s.unit(), s.every(), s.sendTime() == null ? "09:00" : s.sendTime(), s.weekdays(),
                null, null, null, null, null));
    }

    static boolean advancedOf(CampaignSchedule s) {
        if (s.frames() != null && !s.frames().isEmpty()) {
            return Boolean.TRUE.equals(s.advanced());
        }
        boolean weekdays = s.unit() == RecurUnit.WEEK && s.weekdays() != null && !s.weekdays().isEmpty();
        return (s.every() != null && s.every() != 1) || weekdays;
    }

    private static void addFrame(Set<Instant> out, ScheduleFrame f, boolean advanced, Instant startAt, Instant endAt) {
        LocalTime time = parseTime(f.sendTime());
        if (f.unit() == null || time == null) {
            return;
        }
        int every = advanced && f.every() != null && f.every() >= 1 ? f.every() : 1;
        Integer maxRuns = advanced && f.maxRuns() != null && f.maxRuns() >= 1 ? f.maxRuns() : null;
        LocalDate first = startAt.atZone(Times.ZONE).toLocalDate();
        LocalDate last = endAt.atZone(Times.ZONE).toLocalDate();
        Taker take = new Taker(out, time, startAt, endAt, maxRuns);
        switch (f.unit()) {
            case DAY -> {
                for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(every)) {
                    if (!take.accept(d)) {
                        return;
                    }
                }
            }
            case WEEK -> {
                List<Integer> days = advanced && f.weekdays() != null && !f.weekdays().isEmpty()
                        ? f.weekdays() : List.of(jsDay(first));
                // thứ 2 = 0 … CN = 6 để duyệt trong tuần theo thứ tự thời gian
                List<Integer> offsets = days.stream().filter(d -> d != null && d >= 0 && d <= 6)
                        .map(d -> (d + 6) % 7).distinct().sorted().toList();
                LocalDate monday = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                for (LocalDate w = monday; !w.isAfter(last); w = w.plusWeeks(every)) {
                    for (int off : offsets) {
                        if (!take.accept(w.plusDays(off))) {
                            return;
                        }
                    }
                }
            }
            case MONTH -> {
                YearMonth lastMonth = YearMonth.from(last);
                for (YearMonth ym = YearMonth.from(first); !ym.isAfter(lastMonth); ym = ym.plusMonths(every)) {
                    LocalDate d = monthDate(ym, f, advanced, first);
                    if (d != null && !take.accept(d)) {
                        return;
                    }
                }
            }
            default -> {
            }
        }
    }

    static LocalDate monthDate(YearMonth ym, ScheduleFrame f, boolean advanced, LocalDate first) {
        MonthMode mode = advanced && f.monthMode() != null ? f.monthMode() : MonthMode.DAY;
        if (mode == MonthMode.DAY) {
            int day = advanced && f.monthDay() != null ? f.monthDay() : first.getDayOfMonth();
            if (day == -1) {
                return ym.atEndOfMonth();
            }
            return day < 1 ? null : ym.atDay(Math.min(day, ym.lengthOfMonth()));
        }
        int ordinal = (first.getDayOfMonth() + 6) / 7;
        int ord = f.weekOrdinal() != null ? f.weekOrdinal() : (ordinal > 4 ? -1 : ordinal);
        int wd = f.weekday() != null ? f.weekday() : jsDay(first);
        if (wd < 0 || wd > 6) {
            return null;
        }
        DayOfWeek dow = DayOfWeek.of(wd == 0 ? 7 : wd);
        if (ord == -1) {
            return ym.atEndOfMonth().with(TemporalAdjusters.previousOrSame(dow));
        }
        return ord >= 1 && ord <= 4 ? ym.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(ord, dow)) : null;
    }

    /** 0 = Chủ nhật … 6 = Thứ 7, như JS {@code Date.getDay()}. */
    static int jsDay(LocalDate d) {
        return d.getDayOfWeek().getValue() % 7;
    }

    private static LocalTime parseTime(String v) {
        if (v == null) {
            return null;
        }
        try {
            return LocalTime.parse(v.trim(), HH_MM);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Nhận các ngày theo thứ tự thời gian của một khung; trả false khi khung đã đủ {@code maxRuns} hoặc chạm trần. */
    private static final class Taker {
        private final Set<Instant> out;
        private final LocalTime time;
        private final Instant startAt;
        private final Instant endAt;
        private final Integer maxRuns;
        private int taken;

        Taker(Set<Instant> out, LocalTime time, Instant startAt, Instant endAt, Integer maxRuns) {
            this.out = out;
            this.time = time;
            this.startAt = startAt;
            this.endAt = endAt;
            this.maxRuns = maxRuns;
        }

        boolean accept(LocalDate d) {
            Instant at = d.atTime(time).atZone(Times.ZONE).toInstant();
            if (at.isBefore(startAt) || at.isAfter(endAt)) {
                return true;
            }
            out.add(at);
            taken++;
            return (maxRuns == null || taken < maxRuns) && out.size() < CAP;
        }
    }
}
