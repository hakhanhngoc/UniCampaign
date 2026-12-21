package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.FixedDayMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.FixedDay;
import com.unitel.unicampaign.domain.campaign.CampaignJson.RelativeSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.DayOption;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.PeriodKind;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.Plan;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.Run;
import com.unitel.unicampaign.domain.campaign.ChainSchedule.RunError;
import com.unitel.unicampaign.domain.common.Times;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChainScheduleTest {

    static final Instant NOW = lao(2026, 7, 20, 10, 0);

    static Instant lao(int y, int m, int d, int h, int min) {
        return LocalDateTime.of(y, m, d, h, min).atZone(Times.ZONE).toInstant();
    }

    static LocalDate day(Instant at) {
        return at.atZone(Times.ZONE).toLocalDate();
    }

    /** Gốc lặp mỗi 1 {@code unit}, ngày / thứ suy từ ngày bắt đầu (lịch cũ một chu kỳ). */
    static Campaign recurringRoot(RecurUnit unit, Instant start, Instant end) {
        Campaign c = new Campaign();
        c.setSchedule(new CampaignSchedule(ScheduleType.RECURRING, null, null, 1, unit, null, "09:00", null, null, null));
        c.setStartAt(start);
        c.setEndAt(end);
        return c;
    }

    static Campaign onceRoot(Instant start, Instant end) {
        Campaign c = new Campaign();
        c.setSchedule(new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null, null, null));
        c.setStartAt(start);
        c.setEndAt(end);
        return c;
    }

    /** Ví dụ chung mục 15: gốc chạy ngày 3 hằng tháng 09:00 từ 03/08 đến 31/12/2026. */
    static Campaign monthlyRoot() {
        return recurringRoot(RecurUnit.MONTH, lao(2026, 8, 3, 9, 0), lao(2026, 12, 31, 23, 59));
    }

    static CampaignSchedule after(int days) {
        return new CampaignSchedule(ScheduleType.AFTER_INTERVAL, null, null, null, null, null, null, null, null, null,
                new RelativeSchedule(days, null, "09:00"));
    }

    static CampaignSchedule dayOfMonth(int d) {
        return new CampaignSchedule(ScheduleType.FIXED_DAY_IN_PERIOD, null, null, null, null, null, null, null, null, null,
                new RelativeSchedule(null, new FixedDay(FixedDayMode.DAY_OF_MONTH, d, null, null), "09:00"));
    }

    static CampaignSchedule weekday(Integer week, int wd) {
        return new CampaignSchedule(ScheduleType.FIXED_DAY_IN_PERIOD, null, null, null, null, null, null, null, null, null,
                new RelativeSchedule(null, new FixedDay(FixedDayMode.WEEKDAY, null, week, wd), "09:00"));
    }

    @Test
    @DisplayName("Gốc lặp theo tháng: mỗi lần chạy mở một kỳ, kỳ cuối kết thúc ở ngày kết thúc của gốc")
    void monthlyPeriods() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        assertThat(plan.kind()).isEqualTo(PeriodKind.MONTH);
        assertThat(plan.once()).isFalse();
        assertThat(plan.periods()).hasSize(5);
        assertThat(day(plan.periods().get(0).start())).isEqualTo(LocalDate.of(2026, 8, 3));
        assertThat(day(plan.periods().get(0).end())).isEqualTo(LocalDate.of(2026, 9, 3));
        assertThat(plan.periods().get(4).last()).isTrue();
        assertThat(plan.periods().get(4).end()).isEqualTo(lao(2026, 12, 31, 23, 59));
    }

    @Test
    @DisplayName("TC-05: gốc ngày 3 — chọn ngày 3 bị khoá (trùng lần chạy kế tiếp), ngày 1, 2 chạy tháng sau, ngày 4 chạy tháng này")
    void fixedDayOfMonthAroundRootDay() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        assertThat(ChainSchedule.firstError(plan, List.of(dayOfMonth(3)))).isEqualTo(RunError.AFTER_NEXT_ROOT);
        assertThat(ChainSchedule.firstError(plan, List.of(dayOfMonth(1)))).isNull();
        assertThat(ChainSchedule.firstError(plan, List.of(dayOfMonth(4)))).isNull();
        assertThat(day(ChainSchedule.runs(plan, List.of(dayOfMonth(1))).get(0).at())).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(day(ChainSchedule.runs(plan, List.of(dayOfMonth(4))).get(0).at())).isEqualTo(LocalDate.of(2026, 8, 4));

        List<DayOption> options = ChainSchedule.dayOptions(plan, List.of(), "09:00");
        DayOption d1 = option(options, 1);
        DayOption d3 = option(options, 3);
        DayOption d31 = option(options, 31);
        assertThat(d1.enabled()).isTrue();
        assertThat(d1.date()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(d3.enabled()).isFalse();
        assertThat(d31.enabled()).isTrue();
        assertThat(d31.date()).isEqualTo(LocalDate.of(2026, 8, 31));
        assertThat(options).hasSize(32 + 35);
    }

    static DayOption option(List<DayOption> options, int dayOfMonth) {
        return options.stream().filter(o -> o.mode() == FixedDayMode.DAY_OF_MONTH && o.day() == dayOfMonth).findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("Sau khoảng thời gian: ngày chạy của nguồn + N ngày; rơi vào lần chạy kế tiếp của gốc → MSG-24")
    void afterInterval() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        List<Run> runs = ChainSchedule.runs(plan, List.of(after(2)));
        assertThat(runs).extracting(r -> day(r.at())).startsWith(LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5));
        assertThat(ChainSchedule.firstError(plan, List.of(after(31)))).isEqualTo(RunError.AFTER_NEXT_ROOT);
    }

    @Test
    @DisplayName("SC-01: chiến dịch phía sau phải chạy sau nguồn ít nhất 1 ngày, tính theo lần chạy của nguồn cùng kỳ")
    void tooEarlyAfterSource() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        // Round 2 chạy ngày 5; Round 3 ngày 25 hợp lệ, ngày 4 thì sớm hơn Round 2
        assertThat(ChainSchedule.firstError(plan, List.of(after(2), dayOfMonth(25)))).isNull();
        assertThat(ChainSchedule.firstError(plan, List.of(after(2), dayOfMonth(4)))).isEqualTo(RunError.TOO_EARLY);
    }

    @Test
    @DisplayName("Bước giữa lỗi → bước sau ghi SOURCE_SKIPPED ở kỳ đó")
    void sourceSkipped() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        List<Run> runs = ChainSchedule.runs(plan, List.of(after(40), after(1)));
        // kỳ cuối của gốc lặp: bước đầu rơi sau ngày kết thúc chỉ bị bỏ qua, nên chỉ xét các kỳ trước
        assertThat(runs.subList(0, runs.size() - 1)).isNotEmpty().allMatch(r -> r.error() == RunError.SOURCE_SKIPPED);
    }

    @Test
    @DisplayName("Gốc chạy một lần: sau ngày kết thúc của gốc → MSG-35; trước đó hợp lệ")
    void onceRootEnd() {
        Plan plan = ChainSchedule.plan(onceRoot(lao(2026, 8, 3, 9, 0), lao(2026, 8, 10, 23, 59)), NOW);
        assertThat(plan.once()).isTrue();
        assertThat(plan.periods()).hasSize(1);
        assertThat(ChainSchedule.firstError(plan, List.of(after(5)))).isNull();
        assertThat(ChainSchedule.firstError(plan, List.of(after(10)))).isEqualTo(RunError.AFTER_ROOT_END);
    }

    @Test
    @DisplayName("Gốc lặp: kỳ cuối rơi sau ngày kết thúc thì chỉ bỏ qua lúc chạy, không chặn lưu (SC-17)")
    void recurringLastPeriodSkipped() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        List<Run> runs = ChainSchedule.runs(plan, List.of(dayOfMonth(1)));
        Run last = runs.get(runs.size() - 1);
        assertThat(last.skipped()).isTrue();
        assertThat(last.ok()).isTrue();
        assertThat(ChainSchedule.firstError(plan, List.of(dayOfMonth(1)))).isNull();
    }

    @Test
    @DisplayName("SC-06: kỳ theo tuần chỉ chọn thứ — chọn ngày trong tháng hoặc tuần thứ mấy → KIND_MISMATCH")
    void weeklyKind() {
        Plan plan = ChainSchedule.plan(recurringRoot(RecurUnit.WEEK, lao(2026, 8, 3, 9, 0), lao(2026, 9, 30, 23, 59)), NOW);
        assertThat(plan.kind()).isEqualTo(PeriodKind.WEEK);
        assertThat(ChainSchedule.firstError(plan, List.of(dayOfMonth(5)))).isEqualTo(RunError.KIND_MISMATCH);
        assertThat(ChainSchedule.firstError(plan, List.of(weekday(2, 3)))).isEqualTo(RunError.KIND_MISMATCH);
        // 03/08/2026 là thứ Hai; thứ Tư (3) cùng tuần
        assertThat(ChainSchedule.firstError(plan, List.of(weekday(null, 3)))).isNull();
        assertThat(day(ChainSchedule.runs(plan, List.of(weekday(null, 3))).get(0).at())).isEqualTo(LocalDate.of(2026, 8, 5));
        // thứ Hai trùng lần chạy kế tiếp của gốc
        assertThat(ChainSchedule.firstError(plan, List.of(weekday(null, 1)))).isEqualTo(RunError.AFTER_NEXT_ROOT);
        assertThat(ChainSchedule.dayOptions(plan, List.of(), null)).hasSize(7);
    }

    @Test
    @DisplayName("Thiếu giờ / số ngày / lựa chọn ngày → INCOMPLETE")
    void incomplete() {
        Plan plan = ChainSchedule.plan(monthlyRoot(), NOW);
        CampaignSchedule noTime = new CampaignSchedule(ScheduleType.AFTER_INTERVAL, null, null, null, null, null, null, null,
                null, null, new RelativeSchedule(2, null, null));
        assertThat(ChainSchedule.firstError(plan, List.of(noTime))).isEqualTo(RunError.INCOMPLETE);
        assertThat(ChainSchedule.firstError(plan, List.of(after(0)))).isEqualTo(RunError.INCOMPLETE);
        assertThat(ChainSchedule.firstError(plan, List.of(weekday(null, 3)))).isEqualTo(RunError.INCOMPLETE);
    }

    @Test
    @DisplayName("Gốc dùng được: một lần, Ngay bây giờ, lặp mỗi 1 tuần / tháng; không: lặp theo ngày, mỗi 2 tháng, trộn tuần + tháng")
    void rootSupported() {
        assertThat(ChainSchedule.rootScheduleSupported(monthlyRoot().getSchedule())).isTrue();
        assertThat(ChainSchedule.rootScheduleSupported(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null,
                null, null, null, null))).isTrue();
        assertThat(ChainSchedule.rootScheduleSupported(new CampaignSchedule(ScheduleType.RECURRING, null, null, 1,
                RecurUnit.DAY, null, "09:00", null, null, null))).isFalse();
        ScheduleFrame every2 = new ScheduleFrame(RecurUnit.MONTH, 2, "09:00", null, null, null, null, null, null);
        assertThat(ChainSchedule.rootScheduleSupported(new CampaignSchedule(ScheduleType.RECURRING, null, null, null, null,
                null, null, null, true, List.of(every2)))).isFalse();
        ScheduleFrame week = new ScheduleFrame(RecurUnit.WEEK, 1, "09:00", null, null, null, null, null, null);
        ScheduleFrame month = new ScheduleFrame(RecurUnit.MONTH, 1, "09:00", null, null, null, null, null, null);
        assertThat(ChainSchedule.rootScheduleSupported(new CampaignSchedule(ScheduleType.RECURRING, null, null, null, null,
                null, null, null, false, List.of(week, month)))).isFalse();
        assertThat(ChainSchedule.rootScheduleSupported(null)).isFalse();
    }

    @Test
    @DisplayName("Gốc Ngay bây giờ: chưa duyệt → kỳ tạm theo hiện tại; đã duyệt → theo lúc duyệt trong lịch sử")
    void nowRoot() {
        Campaign root = new Campaign();
        root.setSchedule(new CampaignSchedule(ScheduleType.NOW, null, null, null, null, null, null, null, null, null));
        root.setEndAt(lao(2026, 8, 31, 23, 59));
        Plan tentative = ChainSchedule.plan(root, NOW);
        assertThat(tentative.tentative()).isTrue();
        assertThat(tentative.periods().get(0).start()).isEqualTo(NOW);

        Instant approved = lao(2026, 7, 25, 14, 0);
        root.setHistory(List.of(new CampaignJson.HistoryEntry(approved.toString(), "approver", "APPROVE", null)));
        Plan real = ChainSchedule.plan(root, NOW);
        assertThat(real.tentative()).isFalse();
        assertThat(real.periods().get(0).start()).isEqualTo(approved);
    }
}
