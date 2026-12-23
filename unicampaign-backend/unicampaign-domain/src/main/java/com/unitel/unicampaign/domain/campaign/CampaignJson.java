package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.FixedDayMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GoalMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.MonthMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.RecurUnit;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.segment.SegmentCondition;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cấu trúc lồng của chiến dịch, trả nguyên cho FE — tên field trùng src/api/types.ts. Từ V32 lưu ở các bảng con
 * (LADS_CAMPAIGN_ACTION_GROUP / _ACTION / _SCHEDULE / _SCHEDULE_FRAME / _GOAL / _HISTORY…), {@link Campaign} dựng lại
 * record khi đọc. Mốc thời gian bên trong để dạng chuỗi ISO-8601 như FE gửi
 * (START_AT / END_AT dạng cột TIMESTAMPTZ được suy ra để truy vấn).
 */
public final class CampaignJson {

    private CampaignJson() {
    }

    /**
     * Một bước trong nhóm hành động. id do FE sinh (chuỗi).
     *
     * @param validityDays   hạn dùng (ngày) của quà cộng vào tài khoản — chỉ với {@link CampaignService#VALIDITY_TYPES};
     *                       null = CGGW AddDays mặc định
     *                       ({@link com.unitel.unicampaign.domain.charging.ChargingGatewayService#DEFAULT_ADD_DAYS} = 7)
     * @param sendConditions điều kiện gửi: chỉ thực hiện bước cho thuê bao thoả điều kiện lúc tới lượt (cú pháp như tệp
     *                       QUERY, thêm thuộc tính sự kiện — {@code SegmentSqlBuilder.buildJourney}); rỗng = không lọc
     * @param trackingLinks  link tracking (chỉ SMS / Email): mã {@code {{văn bản}}} trong tiêu đề / nội dung hiện văn bản
     *                       đó, bấm vào thì qua link tracking của {@code url} ({@link MessageParams}); rỗng = không có link
     * @param templateId     WhatsApp: tên template đã được Meta duyệt trên ADA ({@code templateName} khi gửi)
     * @param whatsapp       WhatsApp (23/12/2026): ngôn ngữ và tham số của template; null ở hành động khác
     */
    public record CampaignAction(String id, ActionType type, int delayMinutes, String senderId, String subject,
                                 String content, String templateId, BigDecimal amount, String packageCode,
                                 Integer validityDays, List<SegmentCondition> sendConditions,
                                 List<TrackingLink> trackingLinks, WhatsAppMessage whatsapp) {

        /** Jackson đọc request bằng constructor đầy đủ (record có thêm constructor phụ bên dưới). */
        @JsonCreator
        public CampaignAction {
        }

        /** Hành động không phải WhatsApp (giữ cho mã cũ / test): {@code whatsapp} = null. */
        public CampaignAction(String id, ActionType type, int delayMinutes, String senderId, String subject,
                              String content, String templateId, BigDecimal amount, String packageCode,
                              Integer validityDays, List<SegmentCondition> sendConditions,
                              List<TrackingLink> trackingLinks) {
            this(id, type, delayMinutes, senderId, subject, content, templateId, amount, packageCode, validityDays,
                    sendConditions, trackingLinks, null);
        }
    }

    /**
     * Tin template WhatsApp gửi qua ADA ("WABA API Collection Guide" v2.4, API for Sending Template Message): tên template
     * nằm ở {@link CampaignAction#templateId()}.
     *
     * @param templateLang mã ngôn ngữ của template trên ADA ({@code templateLang}, vd {@code en}, {@code lo})
     * @param params       giá trị {{1}}, {{2}}… của thân template theo thứ tự ({@code templateData})
     * @param headerType   header của template: {@code IMAGE} / {@code VIDEO} / {@code DOCUMENT} / {@code TEXT}; null =
     *                     không có header hoặc header tĩnh
     * @param header       link công khai của ảnh / video / tài liệu, hoặc chữ của header động
     * @param buttonParams tham số động của nút (vd phần cuối URL) — {@code templateButton = [[…]]}
     */
    public record WhatsAppMessage(String templateLang, List<String> params, String headerType, String header,
                                  List<String> buttonParams) {
    }

    /**
     * Một link tracking của hành động: {@code text} là văn bản hiển thị, cũng là mã trong nội dung ({@code {{text}}});
     * {@code url} là URL gốc.
     */
    public record TrackingLink(String text, String url) {
    }

    /** Nhóm A/B… hoặc nhóm đối chứng (isControl — không gửi gì, để đo uplift). */
    public record ActionGroup(String id, String name, int allocationPercent, boolean isControl, GroupMode mode,
                              List<CampaignAction> actions) {
    }

    public record SilentHours(boolean enabled, String from, String to) {
    }

    /**
     * Lịch chạy (SRS 3.2.5): {@code NOW} chạy ngay khi được duyệt, {@code ONCE} theo ngày - giờ bắt đầu,
     * {@code RECURRING} lặp theo các khung thời gian {@code frames} trong khoảng {@code startAt} → {@code endAt}.
     *
     * @param every     cũ (trước khung thời gian, một chu kỳ duy nhất) — chỉ còn để đọc dữ liệu cũ, FE mới gửi null
     * @param unit      cũ, như {@code every}
     * @param weekdays  cũ, như {@code every}
     * @param sendTime  cũ, như {@code every}
     * @param advanced  "Cài đặt nâng cao" bật: khung thời gian dùng {@code every}, thứ / ngày trong tháng và số lần lặp
     *                  riêng; tắt (null / false) = mỗi 1 ngày / tuần / tháng, theo thứ / ngày của {@code startAt},
     *                  lặp tới hết khoảng
     * @param frames    các khung thời gian (tối đa {@value CampaignService#MAX_SCHEDULE_FRAMES}); chạy song song —
     *                  một thời điểm khớp nhiều khung chỉ chạy một lần
     */
    public record CampaignSchedule(ScheduleType type, String startAt, String endAt, Integer every, RecurUnit unit,
                                   List<Integer> weekdays, String sendTime, SilentHours silentHours,
                                   Boolean advanced, List<ScheduleFrame> frames, RelativeSchedule relative) {

        /** Lịch không tương đối (chiến dịch thường / gốc). */
        public CampaignSchedule(ScheduleType type, String startAt, String endAt, Integer every, RecurUnit unit,
                                List<Integer> weekdays, String sendTime, SilentHours silentHours, Boolean advanced,
                                List<ScheduleFrame> frames) {
            this(type, startAt, endAt, every, unit, weekdays, sendTime, silentHours, advanced, frames, null);
        }
    }

    /**
     * Lịch tương đối của chiến dịch kế thừa (đặc tả mục 7): mỗi kỳ của gốc chạy tối đa một lần.
     *
     * @param offsetDays AFTER_INTERVAL: số ngày (≥ 1) sau ngày bắt đầu lần chạy của nguồn cùng kỳ
     * @param fixedDay   FIXED_DAY_IN_PERIOD: ngày chọn trong kỳ
     * @param runTime    giờ chạy HH:mm (giờ Lào)
     */
    public record RelativeSchedule(Integer offsetDays, FixedDay fixedDay, String runTime) {
    }

    /**
     * Ngày cố định trong kỳ. {@code DAY_OF_MONTH}: {@code day} 1..31 hoặc -1 (ngày cuối tháng; tháng thiếu ngày đó thì
     * chạy ngày cuối tháng). {@code WEEKDAY}: {@code weekday} 0..6 (0 = Chủ nhật, như JS) và — khi kỳ theo tháng —
     * {@code week} 1..4 hoặc -1 (tuần cuối); kỳ theo tuần để {@code week} null.
     */
    public record FixedDay(FixedDayMode mode, Integer day, Integer week, Integer weekday) {
    }

    /**
     * Một khung thời gian của lịch lặp. Giờ theo giờ Lào. Thứ trong tuần: 0 = Chủ nhật … 6 = Thứ 7 (như JS
     * {@code Date.getDay()}). Trường nâng cao null = suy từ ngày bắt đầu của khoảng.
     *
     * @param every       lặp mỗi n ngày / tuần / tháng, 1..{@value CampaignService#MAX_FRAME_EVERY}
     * @param sendTime    giờ chạy HH:mm
     * @param weekdays    WEEK: các thứ chạy
     * @param monthMode   MONTH: {@code DAY} → ngày {@code monthDay}; {@code WEEKDAY} → thứ {@code weekday} của tuần
     *                    {@code weekOrdinal}
     * @param monthDay    1..31, -1 = ngày cuối tháng; tháng không có ngày đó thì chạy ngày cuối tháng
     * @param weekOrdinal 1..4, -1 = tuần cuối của tháng
     * @param weekday     0..6
     * @param maxRuns     hoàn thành sau n lần lặp, 1..{@value CampaignService#MAX_FRAME_RUNS}; null = tới hết khoảng
     */
    public record ScheduleFrame(RecurUnit unit, Integer every, String sendTime, List<Integer> weekdays,
                                MonthMode monthMode, Integer monthDay, Integer weekOrdinal, Integer weekday,
                                Integer maxRuns) {
    }

    /**
     * @param conditions điều kiện đạt mục tiêu (AUTO_OCS): thuê bao thoả điều kiện trong cửa sổ ghi nhận là chuyển đổi;
     *                   {@code stopOnGoal} bỏ qua các bước sau cho thuê bao đã đạt. Rỗng = chỉ có mô tả chữ, không tự đo được
     * @param categoryId danh mục "Mục tiêu chuẩn" (V18 LADS_GOAL_CATEGORY, SRS UC-06 trường 15); null = chưa chọn
     */
    public record CampaignGoal(GoalMode mode, String description, int attributionWindowDays, boolean stopOnGoal,
                               Integer maxNoResponse, List<SegmentCondition> conditions, Long categoryId) {
    }

    /** Lịch sử trạng thái hiển thị ở trang chi tiết. action: CREATE | SUBMIT | APPROVE | REJECT | START | PAUSE… */
    public record HistoryEntry(String at, String actor, String action, String note) {
    }
}
