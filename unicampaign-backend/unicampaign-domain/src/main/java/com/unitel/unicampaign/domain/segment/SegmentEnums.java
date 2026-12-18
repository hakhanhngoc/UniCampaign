package com.unitel.unicampaign.domain.segment;

/** Các enum của tệp khách hàng — giá trị trùng chuỗi FE (src/api/types.ts). */
public final class SegmentEnums {

    private SegmentEnums() {
    }

    /**
     * FILE, QUERY, SUBTRACT (phép trừ tệp A − B, SRS UC-11 / BR-11.4) tạo từ UI; EVENT, CAMPAIGN_OUTCOME do hệ thống sinh
     * (đợt 3).
     */
    public enum SegmentType { FILE, QUERY, SUBTRACT, EVENT, CAMPAIGN_OUTCOME }

    /** SEGMENT: dựng từ tệp khác (SUBTRACT). */
    public enum SegmentSource { OCS, DWH, FILE, SEGMENT, CAMPAIGN, EVENT }

    public enum SegmentStatus { BUILDING, READY, FAILED, ARCHIVED }

    public enum ConditionOperator { EQ, NEQ, GT, GTE, LT, LTE, BETWEEN, IN, IS_NULL }

    public enum ConditionJoin { AND, OR }

    /** EVENT: thuộc tính sự kiện ({@link EventAttribute}) — chỉ dùng trong điều kiện hành trình chiến dịch. */
    public enum AttributeGroup { PROFILE, LOCATION, PACKAGE, USAGE, RECHARGE, BALANCE, DEVICE, SERVICE, EVENT }

    /** EVENT: giá trị là mã (vd mã gói VAS), so khớp bằng EXISTS trên bảng sự kiện — xem {@link EventAttribute}. */
    public enum AttributeDataType { STRING, NUMBER, BOOLEAN, DATE, EVENT }
}
