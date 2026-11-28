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

    public enum GoalMode { AUTO_OCS, MANUAL_FILE, NONE }
}
