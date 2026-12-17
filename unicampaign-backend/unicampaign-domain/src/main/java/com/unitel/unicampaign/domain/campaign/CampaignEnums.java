package com.unitel.unicampaign.domain.campaign;

/** Enum của chiến dịch — giá trị trùng chuỗi FE (src/api/types.ts). */
public final class CampaignEnums {

    private CampaignEnums() {
    }

    public enum CampaignStatus { DRAFT, PENDING_APPROVAL, SCHEDULED, RUNNING, PAUSED, COMPLETED, REJECTED, CANCELLED }

    public enum CampaignMode { OFFICIAL, TEST }

    public enum CampaignType { STATIC, EVENT }

    public enum Channel { SMS, EMAIL, WHATSAPP, USSD }

    public enum GroupMode { SEQUENTIAL, PARALLEL }

    public enum ScheduleType { NOW, ONCE, RECURRING }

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
