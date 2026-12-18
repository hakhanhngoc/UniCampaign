package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignCostCalculator.CostEstimate;
import com.unitel.unicampaign.domain.campaign.CampaignCostCalculator.Price;
import com.unitel.unicampaign.domain.campaign.CampaignCostCalculator.PriceTable;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.MonthMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ScheduleFrame;
import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import com.unitel.unicampaign.domain.campaign.ScheduleRuns.Runs;
import com.unitel.unicampaign.domain.pricing.ActionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.unitel.unicampaign.domain.common.Times.ZONE;
import static org.assertj.core.api.Assertions.assertThat;

class CampaignCostTest {

    /** Giờ Lào → Instant. */
    static Instant lao(String local) {
        return LocalDateTime.parse(local).atZone(ZONE).toInstant();
    }

    static CampaignSchedule recurring(boolean advanced, ScheduleFrame... frames) {
        return new CampaignSchedule(ScheduleType.RECURRING, null, null, null, null, null, null, null, advanced, List.of(frames));
    }

    static ScheduleFrame frame(RecurUnit unit, Integer every, String time) {
        return new ScheduleFrame(unit, every, time, null, null, null, null, null, null);
    }

    static Runs runs(CampaignSchedule s, String from, String to) {
        return ScheduleRuns.count(CampaignType.STATIC, s, lao(from), lao(to));
    }

    // ── Số tin SMS ghép (BR-06.4) ──

    @Test
    @DisplayName("Số tin SMS ghép: ≤ 160 ký tự = 1, trên 160 mỗi 153 ký tự một tin")
    void smsParts() {
        assertThat(SmsParts.count(null)).isEqualTo(1);
        assertThat(SmsParts.count("")).isEqualTo(1);
        assertThat(SmsParts.count("a".repeat(160))).isEqualTo(1);
        assertThat(SmsParts.count("a".repeat(161))).isEqualTo(2);
        assertThat(SmsParts.count("a".repeat(306))).isEqualTo(2);
        assertThat(SmsParts.count("a".repeat(307))).isEqualTo(3);
        assertThat(SmsParts.count("a".repeat(459))).isEqualTo(3);
    }

    // ── Số kỳ lặp (BR-06.6) ──

    @Test
    @DisplayName("Số kỳ lặp: Ngay / Theo lịch = 1; Theo sự kiện, lặp thiếu ngày kết thúc hoặc thiếu khung = 1 kỳ ước tính")
    void runsSimple() {
        CampaignSchedule once = new CampaignSchedule(ScheduleType.ONCE, null, null, null, null, null, null, null, null, null);
        assertThat(ScheduleRuns.count(CampaignType.STATIC, once, lao("2027-01-01T08:00"), null)).isEqualTo(new Runs(1, false));
        assertThat(ScheduleRuns.count(CampaignType.STATIC, null, null, null)).isEqualTo(new Runs(1, false));
        CampaignSchedule daily = recurring(false, frame(RecurUnit.DAY, 1, "09:00"));
        assertThat(ScheduleRuns.count(CampaignType.EVENT, daily, lao("2027-01-01T08:00"), lao("2027-01-10T10:00")))
                .as("theo sự kiện").isEqualTo(new Runs(1, true));
        assertThat(ScheduleRuns.count(CampaignType.STATIC, daily, lao("2027-01-01T08:00"), null))
                .as("lặp chưa có ngày kết thúc").isEqualTo(new Runs(1, true));
        assertThat(runs(recurring(false), "2027-01-01T08:00", "2027-01-10T10:00")).as("không có khung").isEqualTo(new Runs(1, true));
    }

    @Test
    @DisplayName("Hằng ngày 09:00, 10 ngày: tính cả hai đầu; giờ ngày đầu đã qua thì bỏ; ngoài khoảng không tính")
    void runsDaily() {
        CampaignSchedule daily = recurring(false, frame(RecurUnit.DAY, 1, "09:00"));
        assertThat(runs(daily, "2027-01-01T08:00", "2027-01-10T10:00").count()).isEqualTo(10);
        assertThat(runs(daily, "2027-01-01T09:30", "2027-01-10T10:00").count()).isEqualTo(9);
        assertThat(runs(daily, "2027-01-01T08:00", "2027-01-10T08:59").count()).isEqualTo(9);
        assertThat(runs(daily, "2027-01-01T10:00", "2027-01-01T20:00").count()).as("không có lần nào").isZero();
    }

    @Test
    @DisplayName("Nâng cao: mỗi 3 ngày, tối đa 2 lần; tắt nâng cao thì bỏ qua every và maxRuns")
    void runsEveryAndMax() {
        ScheduleFrame f = new ScheduleFrame(RecurUnit.DAY, 3, "09:00", null, null, null, null, null, null);
        assertThat(runs(recurring(true, f), "2027-01-01T08:00", "2027-01-10T10:00").count()).as("1, 4, 7, 10").isEqualTo(4);
        ScheduleFrame capped = new ScheduleFrame(RecurUnit.DAY, 3, "09:00", null, null, null, null, null, 2);
        assertThat(runs(recurring(true, capped), "2027-01-01T08:00", "2027-01-10T10:00").count()).isEqualTo(2);
        assertThat(runs(recurring(false, capped), "2027-01-01T08:00", "2027-01-10T10:00").count()).isEqualTo(10);
    }

    @Test
    @DisplayName("Hằng tuần: thứ 2 & thứ 4 mỗi 2 tuần tính từ tuần chứa ngày bắt đầu; tắt nâng cao → thứ của ngày bắt đầu")
    void runsWeekly() {
        // 2027-01-06 là thứ 4; tuần đầu = 04/01 (T2) → chạy T4 06/01, rồi tuần 18/01: T2 18, T4 20, tuần 01/02: T2 01, T4 03
        ScheduleFrame f = new ScheduleFrame(RecurUnit.WEEK, 2, "09:00", List.of(3, 1), null, null, null, null, null);
        assertThat(runs(recurring(true, f), "2027-01-06T08:00", "2027-02-03T10:00").count()).isEqualTo(5);
        // tắt nâng cao: mỗi tuần vào thứ 4 (thứ của ngày bắt đầu): 06, 13, 20, 27/01, 03/02
        assertThat(runs(recurring(false, f), "2027-01-06T08:00", "2027-02-03T10:00").count()).isEqualTo(5);
        ScheduleFrame sunday = new ScheduleFrame(RecurUnit.WEEK, 1, "09:00", List.of(0), null, null, null, null, null);
        assertThat(runs(recurring(true, sunday), "2027-01-04T08:00", "2027-01-17T10:00").count()).as("CN 10 và 17").isEqualTo(2);
    }

    @Test
    @DisplayName("Hằng tháng: ngày 31 → ngày cuối tháng thiếu ngày; thứ 6 cuối tháng; thứ 2 đầu tiên")
    void runsMonthly() {
        ScheduleFrame day31 = new ScheduleFrame(RecurUnit.MONTH, 1, "09:00", null, MonthMode.DAY, 31, null, null, null);
        assertThat(runs(recurring(true, day31), "2027-01-01T08:00", "2027-04-30T10:00").count()).as("31/1, 28/2, 31/3, 30/4").isEqualTo(4);
        assertThat(ScheduleRuns.monthDate(java.time.YearMonth.of(2027, 2), day31, true, java.time.LocalDate.of(2027, 1, 1)))
                .isEqualTo(java.time.LocalDate.of(2027, 2, 28));
        ScheduleFrame lastFri = new ScheduleFrame(RecurUnit.MONTH, 1, "09:00", null, MonthMode.WEEKDAY, null, -1, 5, null);
        assertThat(ScheduleRuns.monthDate(java.time.YearMonth.of(2027, 1), lastFri, true, java.time.LocalDate.of(2027, 1, 1)))
                .isEqualTo(java.time.LocalDate.of(2027, 1, 29));
        ScheduleFrame firstMon = new ScheduleFrame(RecurUnit.MONTH, 1, "09:00", null, MonthMode.WEEKDAY, null, 1, 1, null);
        assertThat(ScheduleRuns.monthDate(java.time.YearMonth.of(2027, 2), firstMon, true, java.time.LocalDate.of(2027, 1, 1)))
                .isEqualTo(java.time.LocalDate.of(2027, 2, 1));
        // tắt nâng cao: ngày của ngày bắt đầu (15) mỗi tháng
        assertThat(runs(recurring(false, frame(RecurUnit.MONTH, 1, "09:00")), "2027-01-15T08:00", "2027-06-14T10:00").count()).isEqualTo(5);
    }

    @Test
    @DisplayName("Hai khung trùng một thời điểm tính một lần; lịch cũ (không có khung) đọc như một khung")
    void runsDedupeAndLegacy() {
        CampaignSchedule two = recurring(false, frame(RecurUnit.DAY, 1, "09:00"), frame(RecurUnit.DAY, 1, "09:00"),
                frame(RecurUnit.DAY, 1, "18:00"));
        assertThat(runs(two, "2027-01-01T08:00", "2027-01-03T20:00").count()).isEqualTo(6);
        CampaignSchedule legacy = new CampaignSchedule(ScheduleType.RECURRING, null, null, 2, RecurUnit.DAY, null, "09:00", null, null, null);
        assertThat(runs(legacy, "2027-01-01T08:00", "2027-01-10T10:00").count()).as("every 2 → nâng cao").isEqualTo(5);
    }

    @Test
    @DisplayName("Khoảng chạy rất dài: dừng ở trần, không treo")
    void runsCap() {
        CampaignSchedule daily = recurring(false, frame(RecurUnit.DAY, 1, "09:00"), frame(RecurUnit.DAY, 1, "10:00"));
        assertThat(runs(daily, "2027-01-01T08:00", "9999-01-01T00:00").count()).isEqualTo(ScheduleRuns.CAP);
    }

    // ── Công thức (BR-06.6) ──

    static CampaignAction sms(String content, List<TrackingLink> links) {
        return new CampaignAction("s", ActionType.NOTIFICATION_SMS, 0, "Unitel", null, content, null, null, null, null, null, links);
    }

    static CampaignAction act(ActionType t) {
        return new CampaignAction("x", t, 0, null, null, null, null, null, null, null, null, null);
    }

    static final PriceTable PRICES = new PriceTable(3L, "Bảng giá 2027", Map.of(
            ActionType.NOTIFICATION_SMS, new Price(new BigDecimal("100"), new BigDecimal("50"), false),
            ActionType.ADD_DATA, new Price(new BigDecimal("1000"), new BigDecimal("10"), true)));

    @Test
    @DisplayName("Σ nhóm không đối chứng [(KH × %) × Σ(đơn giá × số tin × số kỳ) + phí theo thời hạn], làm tròn")
    void formula() {
        // SMS 200 ký tự hiển thị (mã {{km}} tính bằng "km") → 2 tin; ADD_DATA 1 tin
        String content = "x".repeat(196) + "{{km}}";
        ActionGroup a = new ActionGroup("A", "Nhóm A", 60, false, GroupMode.SEQUENTIAL,
                List.of(sms(content, List.of(new TrackingLink("km", "https://unitel.la"))), act(ActionType.ADD_DATA)));
        ActionGroup b = new ActionGroup("B", "Nhóm B", 30, false, GroupMode.SEQUENTIAL, List.of(act(ActionType.NOTIFICATION_EMAIL)));
        ActionGroup ctl = new ActionGroup("C", "Đối chứng", 10, true, GroupMode.SEQUENTIAL, List.of(act(ActionType.ADD_DATA)));

        CostEstimate e = CampaignCostCalculator.estimate(1000, List.of(a, b, ctl), new Runs(3, false), PRICES);

        // Nhóm A: 600 × (100 × 2 × 3 + 1000 × 1 × 3) + (50 + 10% × 1000) = 600 × 3600 + 150 = 2 160 150
        // Nhóm B: Email chưa có giá → 0; nhóm đối chứng không tính
        assertThat(e.groups()).extracting(CampaignCostCalculator.GroupCost::groupId).containsExactly("A", "B");
        assertThat(e.groups().get(0).actions()).extracting(CampaignCostCalculator.ActionCost::smsParts).containsExactly(2, 1);
        assertThat(e.groups().get(0).perRecipient()).isEqualByComparingTo("3600");
        assertThat(e.groups().get(0).timeFee()).isEqualByComparingTo("150");
        assertThat(e.total()).isEqualByComparingTo("2160150");
        assertThat(e.runs()).isEqualTo(3);
        assertThat(e.priceQuoteName()).isEqualTo("Bảng giá 2027");
    }

    @Test
    @DisplayName("Chưa có bảng giá đang áp dụng → 0 ₭, priceQuoteId null; làm tròn nửa lên")
    void noPriceAndRounding() {
        ActionGroup a = new ActionGroup("A", "Nhóm A", 33, false, GroupMode.SEQUENTIAL, List.of(act(ActionType.NOTIFICATION_SMS)));
        CostEstimate none = CampaignCostCalculator.estimate(1000, List.of(a), new Runs(1, false), PriceTable.NONE);
        assertThat(none.total()).isEqualByComparingTo("0");
        assertThat(none.priceQuoteId()).isNull();
        PriceTable p = new PriceTable(1L, "q", Map.of(ActionType.NOTIFICATION_SMS, new Price(new BigDecimal("1.5"), null, false)));
        // 1001 × 33% = 330.33 KH × 1.5 = 495.495 → 495
        assertThat(CampaignCostCalculator.estimate(1001, List.of(a), new Runs(1, false), p).total()).isEqualByComparingTo("495");
    }
}
