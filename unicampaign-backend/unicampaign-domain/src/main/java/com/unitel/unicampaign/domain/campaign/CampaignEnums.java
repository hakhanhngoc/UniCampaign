package com.unitel.unicampaign.domain.campaign;

/** Enum của chiến dịch — giá trị trùng chuỗi FE (src/api/types.ts). */
public final class CampaignEnums {

    private CampaignEnums() {
    }

    public enum CampaignStatus { DRAFT, PENDING_APPROVAL, SCHEDULED, RUNNING, PAUSED, COMPLETED, REJECTED, CANCELLED }

    public enum CampaignMode { OFFICIAL, TEST }

    public enum CampaignType { STATIC, EVENT }

    /** Kênh nhắn tin. EMAIL đã bỏ cùng hành động Gửi Email (user 2026-12-28, V37). */
    public enum Channel { SMS, WHATSAPP, USSD }

    public enum GroupMode { SEQUENTIAL, PARALLEL }

    /**
     * {@code AFTER_INTERVAL} / {@code FIXED_DAY_IN_PERIOD}: lịch tương đối, chỉ của chiến dịch kế thừa (chạy theo kỳ của
     * chiến dịch gốc — {@link ChainSchedule}); ba loại đầu chỉ của chiến dịch thường / gốc.
     */
    public enum ScheduleType { NOW, ONCE, RECURRING, AFTER_INTERVAL, FIXED_DAY_IN_PERIOD }

    /** Đối tượng chiến dịch kế thừa lấy từ lần chạy của nguồn (đặc tả mục 6.2). */
    public enum InheritType { NOT_CONVERTED, CONVERTED, FAILED_DELIVERY }

    /** Điều khiển cả chuỗi, chỉ lưu ở chiến dịch gốc (đặc tả mục 11.3); không hiển thị thành nhãn. */
    public enum ChainControl { NORMAL, PAUSED, STOPPED }

    /** Ngày cố định trong kỳ: theo ngày trong tháng, hoặc theo thứ (kèm thứ tự tuần khi kỳ theo tháng). */
    public enum FixedDayMode { DAY_OF_MONTH, WEEKDAY }

    /** Nhóm chiến dịch: xoá là xoá mềm (DELETED), người dùng không thấy trạng thái. */
    public enum GroupStatus { ACTIVE, DELETED }

    public enum RecurUnit { DAY, WEEK, MONTH }

    /** Khung thời gian lặp theo tháng: vào ngày thứ n của tháng, hoặc vào "thứ X của tuần thứ n". */
    public enum MonthMode { DAY, WEEKDAY }

    public enum GoalMode { AUTO_OCS, MANUAL_FILE, NONE }

    /**
     * Template của chiến dịch sự kiện (QA DEV-006, SRS 3.2.1.6.1) — danh mục cố định, trùng hằng EVENT_TEMPLATES của
     * FE. Danh mục / engine kích hoạt theo sự kiện thuộc đợt 3 (cột EVENT_TEMPLATE không CHECK để mở rộng).
     */
    public enum EventTemplate { SIM_ACTIVATION_D0, TOPUP_FIRST_TIME, PACKAGE_EXPIRING_D3, BIRTHDAY }
}
