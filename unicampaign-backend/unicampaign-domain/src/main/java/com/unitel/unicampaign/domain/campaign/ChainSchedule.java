package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.FixedDayMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.FixedDay;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.CampaignJson.RelativeSchedule;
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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Lịch của chuỗi chiến dịch kế thừa (đặc tả mục 7). Không lưu gì: mọi mốc tính lại từ lịch của gốc mỗi lần cần.
 * <ul>
 *   <li><b>Kỳ</b>: từ một lần chạy của gốc tới ngay trước lần chạy kế tiếp (lần cuối: tới ngày kết thúc của gốc). Gốc
 *   chạy một lần (Theo lịch / Ngay bây giờ) có đúng một kỳ.</li>
 *   <li><b>Sau khoảng thời gian</b>: ngày bắt đầu lần chạy của nguồn cùng kỳ + N ngày, vào giờ đã chọn.</li>
 *   <li><b>Ngày cố định trong kỳ</b>: ngày đầu tiên khớp lựa chọn tính từ sau ngày gốc chạy của kỳ.</li>
 *   <li>SC-01: ngày chạy phải sau ngày chạy của nguồn ít nhất 1 ngày (để có bản chụp OCS). SC-02: phải trước ngày chạy
 *   kế tiếp của gốc; gốc chạy một lần thì không sau ngày kết thúc của gốc. SC-06: kỳ theo tuần chỉ chọn thứ.</li>
 * </ul>
 * So sánh theo ngày (giờ Lào), riêng mốc kết thúc của gốc so theo thời điểm. Kỳ cuối của gốc lặp mà ngày chạy rơi sau
 * ngày kết thúc thì lần đó bị bỏ qua lúc chạy (SC-17) chứ không chặn lưu.
 */
public final class ChainSchedule {

    /** Trần số kỳ xét (gốc lặp theo tuần 7 năm); quá mức này lịch đã vô nghĩa. */
    static final int MAX_PERIODS = 400;
    static final int MAX_OFFSET_DAYS = 366;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern HH_MM_RE = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");

    private ChainSchedule() {
    }

    /** Kỳ theo tuần (gốc lặp hằng tuần): chỉ chọn thứ. Kỳ theo tháng (gốc lặp hằng tháng / chạy một lần). */
    public enum PeriodKind { WEEK, MONTH }

    /** Lỗi của một lần chạy trong một kỳ. */
    public enum RunError {
        /** Chưa đủ dữ liệu lịch (thiếu số ngày, giờ, ngày chọn). */
        INCOMPLETE,
        /** Kiểu chọn ngày không hợp chu kỳ gốc (SC-06). */
        KIND_MISMATCH,
        /** Không có ngày khớp trong kỳ. */
        NO_DAY,
        /** Chưa đủ 1 ngày sau ngày chạy của nguồn (SC-01). */
        TOO_EARLY,
        /** Rơi vào / sau lần chạy kế tiếp của gốc (SC-02, MSG-24). */
        AFTER_NEXT_ROOT,
        /** Sau ngày kết thúc của gốc chạy một lần (SC-02, MSG-35). */
        AFTER_ROOT_END,
        /** Nguồn không chạy được ở kỳ này nên lần này cũng không (SC-14). */
        SOURCE_SKIPPED
    }

    /**
     * Một kỳ của gốc.
     *
     * @param end        mốc kết thúc: lần chạy kế tiếp của gốc, hoặc ngày kết thúc của gốc ở kỳ cuối (null = không giới hạn)
     * @param last       kỳ cuối (mốc kết thúc là ngày kết thúc của gốc)
     */
    public record Period(int index, Instant start, Instant end, boolean last) {
    }

    /** Các kỳ của gốc. {@code tentative}: gốc Ngay bây giờ chưa duyệt — kỳ tính tạm theo thời điểm hiện tại. */
    public record Plan(PeriodKind kind, boolean tentative, boolean once, Instant rootEnd, List<Period> periods) {
        public boolean isEmpty() {
            return periods.isEmpty();
        }
    }

    /** Lần chạy của một chiến dịch kế thừa trong một kỳ. {@code skipped}: kỳ cuối rơi sau ngày kết thúc, chỉ bỏ qua. */
    public record Run(Period period, Instant sourceAt, Instant at, RunError error, boolean skipped) {
        public boolean ok() {
            return error == null;
        }
    }

    // ───────────── gốc ─────────────

    /**
     * Gốc dùng được: chạy một lần (Theo lịch / Ngay bây giờ) hoặc lặp mà mọi khung cùng theo tuần, hoặc cùng theo tháng,
     * mỗi 1 tuần / tháng. Lặp theo ngày, theo giờ, mỗi N tuần / tháng… không làm gốc được (mục 7.1).
     */
    public static boolean rootScheduleSupported(CampaignSchedule s) {
        if (s == null || s.type() == null) {
            return false;
        }
        return switch (s.type()) {
            case NOW, ONCE -> true;
            case RECURRING -> recurringUnit(s) != null;
            default -> false;
        };
    }

    /** WEEK / MONTH khi mọi khung cùng đơn vị đó và mỗi 1 đơn vị; ngược lại null. */
    static RecurUnit recurringUnit(CampaignSchedule s) {
        List<ScheduleFrame> frames = ScheduleRuns.framesOf(s);
        if (frames.isEmpty()) {
            return null;
        }
        boolean advanced = ScheduleRuns.advancedOf(s);
        RecurUnit unit = null;
        for (ScheduleFrame f : frames) {
            if (f.unit() != RecurUnit.WEEK && f.unit() != RecurUnit.MONTH) {
                return null;
            }
            if (advanced && f.every() != null && f.every() != 1) {
                return null;
            }
            if (unit != null && unit != f.unit()) {
                return null;
            }
            unit = f.unit();
        }
        return unit;
    }

    public static PeriodKind kindOf(CampaignSchedule rootSchedule) {
        return rootSchedule != null && rootSchedule.type() == ScheduleType.RECURRING
                && recurringUnit(rootSchedule) == RecurUnit.WEEK ? PeriodKind.WEEK : PeriodKind.MONTH;
    }

    /**
     * Các kỳ của gốc. Chạy một lần: một kỳ từ lúc chạy tới ngày kết thúc. Ngay bây giờ: lúc chạy = lúc được duyệt (đọc
     * lịch sử), chưa duyệt thì tạm lấy {@code now}. Lặp: mỗi lần chạy mở một kỳ.
     */
    public static Plan plan(Campaign root, Instant now) {
        CampaignSchedule s = root.getSchedule();
        PeriodKind kind = kindOf(s);
        Instant end = root.getEndAt();
        List<Instant> runs = new ArrayList<>();
        boolean tentative = false;
        boolean once = s == null || s.type() != ScheduleType.RECURRING;
        if (!rootScheduleSupported(s)) {
            return new Plan(kind, false, once, end, List.of());
        }
        switch (s.type()) {
            case NOW -> {
                Instant approved = approvedAt(root);
                if (approved == null) {
                    tentative = true;
                    runs.add(now);
                } else {
                    runs.add(approved);
                }
            }
            case ONCE -> {
                if (root.getStartAt() != null) {
                    runs.add(root.getStartAt());
                }
            }
            default -> runs.addAll(ScheduleRuns.instants(s, root.getStartAt(), end, MAX_PERIODS));
        }
        List<Period> periods = new ArrayList<>();
        for (int i = 0; i < runs.size(); i++) {
            boolean last = i == runs.size() - 1;
            periods.add(new Period(i, runs.get(i), last ? end : runs.get(i + 1), last));
        }
        return new Plan(kind, tentative, once, end, periods);
    }

    /** Lúc gốc Ngay bây giờ được duyệt (lần APPROVE cuối trong lịch sử) — null nếu chưa duyệt. */
    static Instant approvedAt(Campaign root) {
        Instant at = null;
        if (root.getHistory() != null) {
            for (HistoryEntry h : root.getHistory()) {
                if ("APPROVE".equals(h.action()) && h.at() != null) {
                    try {
                        at = Instant.parse(h.at());
                    } catch (DateTimeParseException ignored) {
                        // bỏ qua mốc lỗi
                    }
                }
            }
        }
        return at;
    }

    // ───────────── chiến dịch kế thừa ─────────────

    /**
     * Lần chạy của chiến dịch cuối {@code path} ở mọi kỳ. {@code path} = lịch các chiến dịch từ con trực tiếp của gốc tới
     * chiến dịch cần tính (nguồn của mỗi bước là bước trước; bước đầu lấy lần chạy của gốc). Bước giữa lỗi thì bước sau
     * ghi {@link RunError#SOURCE_SKIPPED}.
     */
    public static List<Run> runs(Plan plan, List<CampaignSchedule> path) {
        List<Run> out = new ArrayList<>();
        for (Period p : plan.periods()) {
            Instant source = p.start();
            Run run = null;
            for (CampaignSchedule step : path) {
                if (run != null && !run.ok()) {
                    run = new Run(p, run.at(), null, RunError.SOURCE_SKIPPED, false);
                    continue;
                }
                run = runIn(plan, p, source, step);
                source = run.at();
            }
            if (run != null) {
                out.add(run);
            }
        }
        return out;
    }

    /** Lần chạy của một bước trong kỳ {@code p}, biết lúc chạy của nguồn cùng kỳ. */
    static Run runIn(Plan plan, Period p, Instant sourceAt, CampaignSchedule step) {
        RelativeSchedule r = step == null ? null : step.relative();
        LocalTime time = r == null ? null : parseTime(r.runTime());
        if (r == null || time == null || step.type() == null) {
            return new Run(p, sourceAt, null, RunError.INCOMPLETE, false);
        }
        LocalDate sourceDate = sourceAt.atZone(Times.ZONE).toLocalDate();
        LocalDate date;
        if (step.type() == ScheduleType.AFTER_INTERVAL) {
            Integer n = r.offsetDays();
            if (n == null || n < 1 || n > MAX_OFFSET_DAYS) {
                return new Run(p, sourceAt, null, RunError.INCOMPLETE, false);
            }
            date = sourceDate.plusDays(n);
        } else if (step.type() == ScheduleType.FIXED_DAY_IN_PERIOD) {
            RunError kind = checkKind(r.fixedDay(), plan.kind());
            if (kind != null) {
                return new Run(p, sourceAt, null, kind, false);
            }
            date = fixedDate(r.fixedDay(), plan.kind(), p.start().atZone(Times.ZONE).toLocalDate());
            if (date == null) {
                return new Run(p, sourceAt, null, RunError.NO_DAY, false);
            }
        } else {
            return new Run(p, sourceAt, null, RunError.INCOMPLETE, false);
        }
        Instant at = date.atTime(time).atZone(Times.ZONE).toInstant();
        if (!date.isAfter(sourceDate)) {
            return new Run(p, sourceAt, at, RunError.TOO_EARLY, false);
        }
        if (p.end() != null) {
            if (!p.last() && !date.isBefore(p.end().atZone(Times.ZONE).toLocalDate())) {
                return new Run(p, sourceAt, at, RunError.AFTER_NEXT_ROOT, false);
            }
            if (p.last() && at.isAfter(p.end())) {
                if (plan.once()) {
                    return new Run(p, sourceAt, at, RunError.AFTER_ROOT_END, false);
                }
                return new Run(p, sourceAt, at, null, true);      // kỳ cuối của gốc lặp: bỏ qua lúc chạy (SC-17)
            }
        }
        return new Run(p, sourceAt, at, null, false);
    }

    /**
     * Lỗi đầu tiên chặn lưu (null = hợp lệ ở mọi kỳ). Gốc chưa có kỳ nào (thiếu ngày bắt đầu…) thì chỉ kiểm dữ liệu
     * nhập, không kiểm kỳ.
     */
    public static RunError firstError(Plan plan, List<CampaignSchedule> path) {
        CampaignSchedule target = path.isEmpty() ? null : path.get(path.size() - 1);
        RunError input = inputError(target, plan.kind());
        if (input != null) {
            return input;
        }
        for (Run run : runs(plan, path)) {
            if (!run.ok()) {
                return run.error();
            }
        }
        return null;
    }

    /** Kiểm dữ liệu nhập không cần kỳ: loại lịch, số ngày, giờ, ngày chọn. */
    public static RunError inputError(CampaignSchedule s, PeriodKind kind) {
        RelativeSchedule r = s == null ? null : s.relative();
        if (s == null || r == null || (s.type() != ScheduleType.AFTER_INTERVAL && s.type() != ScheduleType.FIXED_DAY_IN_PERIOD)) {
            return RunError.INCOMPLETE;
        }
        if (r.runTime() == null || !HH_MM_RE.matcher(r.runTime().trim()).matches()) {
            return RunError.INCOMPLETE;
        }
        if (s.type() == ScheduleType.AFTER_INTERVAL) {
            return r.offsetDays() == null || r.offsetDays() < 1 || r.offsetDays() > MAX_OFFSET_DAYS ? RunError.INCOMPLETE : null;
        }
        FixedDay f = r.fixedDay();
        if (f == null || f.mode() == null) {
            return RunError.INCOMPLETE;
        }
        return checkKind(f, kind);
    }

    /** SC-06 + miền giá trị: kỳ tuần chỉ chọn thứ (không thứ tự tuần); kỳ tháng chọn ngày 1..31 / cuối tháng hoặc tuần + thứ. */
    static RunError checkKind(FixedDay f, PeriodKind kind) {
        if (f == null || f.mode() == null) {
            return RunError.INCOMPLETE;
        }
        if (f.mode() == FixedDayMode.DAY_OF_MONTH) {
            if (kind == PeriodKind.WEEK) {
                return RunError.KIND_MISMATCH;
            }
            Integer d = f.day();
            return d != null && (d == -1 || (d >= 1 && d <= 31)) ? null : RunError.INCOMPLETE;
        }
        if (f.weekday() == null || f.weekday() < 0 || f.weekday() > 6) {
            return RunError.INCOMPLETE;
        }
        if (kind == PeriodKind.WEEK) {
            return f.week() == null ? null : RunError.KIND_MISMATCH;
        }
        Integer w = f.week();
        return w != null && (w == -1 || (w >= 1 && w <= 4)) ? null : RunError.INCOMPLETE;
    }

    /** Ngày đầu tiên sau {@code after} khớp lựa chọn (tìm tối đa 14 tháng). */
    static LocalDate fixedDate(FixedDay f, PeriodKind kind, LocalDate after) {
        if (f.mode() == FixedDayMode.WEEKDAY && (kind == PeriodKind.WEEK || f.week() == null)) {
            DayOfWeek dow = dow(f.weekday());
            return after.with(TemporalAdjusters.next(dow));
        }
        YearMonth ym = YearMonth.from(after);
        for (int i = 0; i < 14; i++, ym = ym.plusMonths(1)) {
            LocalDate d;
            if (f.mode() == FixedDayMode.DAY_OF_MONTH) {
                d = f.day() == -1 ? ym.atEndOfMonth() : ym.atDay(Math.min(f.day(), ym.lengthOfMonth()));
            } else {
                DayOfWeek dow = dow(f.weekday());
                d = f.week() == -1 ? ym.atEndOfMonth().with(TemporalAdjusters.previousOrSame(dow))
                        : ym.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(f.week(), dow));
            }
            if (d.isAfter(after)) {
                return d;
            }
        }
        return null;
    }

    /** 0 = Chủ nhật … 6 = Thứ 7 (như JS). */
    static DayOfWeek dow(int jsDay) {
        return DayOfWeek.of(jsDay == 0 ? 7 : jsDay);
    }

    static LocalTime parseTime(String v) {
        if (v == null) {
            return null;
        }
        try {
            return LocalTime.parse(v.trim(), HH_MM);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // ───────────── lựa chọn ngày cho bước 4 ─────────────

    /**
     * Một lựa chọn "Ngày cố định trong kỳ" quy ra ngày thực ở kỳ đầu, kèm dùng được ở mọi kỳ không (SC-01, SC-02).
     *
     * @param day     DAY_OF_MONTH: 1..31 / -1; WEEKDAY: null
     * @param week    WEEKDAY kỳ tháng: 1..4 / -1; còn lại null
     * @param weekday WEEKDAY: 0..6; DAY_OF_MONTH: null
     * @param date    ngày chạy ở kỳ đầu (null nếu không có ngày khớp / gốc chưa có kỳ)
     */
    public record DayOption(FixedDayMode mode, Integer day, Integer week, Integer weekday, LocalDate date, boolean enabled) {
    }

    /** Mọi lựa chọn hợp chu kỳ gốc: kỳ tháng → 31 ngày + cuối tháng và 5 tuần × 7 thứ; kỳ tuần → 7 thứ. */
    public static List<DayOption> dayOptions(Plan plan, List<CampaignSchedule> ancestors, String runTime) {
        List<FixedDay> all = new ArrayList<>();
        if (plan.kind() == PeriodKind.MONTH) {
            for (int d = 1; d <= 31; d++) {
                all.add(new FixedDay(FixedDayMode.DAY_OF_MONTH, d, null, null));
            }
            all.add(new FixedDay(FixedDayMode.DAY_OF_MONTH, -1, null, null));
            for (int w : new int[]{1, 2, 3, 4, -1}) {
                for (int wd = 0; wd <= 6; wd++) {
                    all.add(new FixedDay(FixedDayMode.WEEKDAY, null, w, wd));
                }
            }
        } else {
            for (int wd = 0; wd <= 6; wd++) {
                all.add(new FixedDay(FixedDayMode.WEEKDAY, null, null, wd));
            }
        }
        String time = runTime == null || parseTime(runTime) == null ? "09:00" : runTime;
        List<DayOption> out = new ArrayList<>();
        for (FixedDay f : all) {
            CampaignSchedule s = new CampaignSchedule(ScheduleType.FIXED_DAY_IN_PERIOD, null, null, null, null, null, null,
                    null, null, null, new RelativeSchedule(null, f, time));
            List<CampaignSchedule> path = new ArrayList<>(ancestors);
            path.add(s);
            List<Run> runs = runs(plan, path);
            LocalDate first = runs.isEmpty() || runs.get(0).at() == null ? null : runs.get(0).at().atZone(Times.ZONE).toLocalDate();
            boolean enabled = !runs.isEmpty() && runs.stream().allMatch(Run::ok);
            out.add(new DayOption(f.mode(), f.day(), f.week(), f.weekday(), first, enabled));
        }
        return out;
    }
}
