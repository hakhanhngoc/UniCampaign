package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeDataType;
import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeGroup;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Danh sách TRẮNG thuộc tính lọc tệp QUERY (theo trường của OCS all_report_stl_new). Tên cột trong
 * LADS_SUBSCRIBER_PROFILE = {@link #field()} — {@link SegmentSqlBuilder} chỉ ghép tên cột lấy từ enum này,
 * mọi giá trị người dùng đều bind tham số.
 */
public enum SegmentAttribute {
    PROVINCE_CODE_ACTIVE(AttributeGroup.PROFILE, AttributeDataType.STRING, "VTE", "LPB", "SVK", "CPS", "XKH", "OUD", "BOK"),
    CUSTOMER_AGE(AttributeGroup.PROFILE, AttributeDataType.NUMBER),
    GENDER(AttributeGroup.PROFILE, AttributeDataType.STRING, "M", "F"),
    TENURE(AttributeGroup.PROFILE, AttributeDataType.NUMBER),
    ACT_STATUS(AttributeGroup.PROFILE, AttributeDataType.STRING, "00", "01", "02", "03"),
    DEVICE_TYPE(AttributeGroup.DEVICE, AttributeDataType.STRING, "SMARTPHONE", "FEATURE_PHONE", "MODEM"),
    INFRAS_DATA_4G(AttributeGroup.DEVICE, AttributeDataType.BOOLEAN),
    IS_SMARTPHONE(AttributeGroup.DEVICE, AttributeDataType.BOOLEAN),
    REAL_PACKAGE_DATA(AttributeGroup.PACKAGE, AttributeDataType.STRING, "D5K", "D10K", "M50", "M99", "M150", "NONE"),
    DATA_PACKAGE(AttributeGroup.PACKAGE, AttributeDataType.STRING, "DAY", "WEEK", "MONTH", "NONE"),
    G_VOLUME(AttributeGroup.USAGE, AttributeDataType.NUMBER),
    T_ORG_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER),
    LAOSTV_TOTAL_VOLUME(AttributeGroup.USAGE, AttributeDataType.NUMBER),
    LOGIN_SUPERAPP(AttributeGroup.USAGE, AttributeDataType.NUMBER),
    ACTIVE_UMONEY(AttributeGroup.BALANCE, AttributeDataType.BOOLEAN),
    BALANCE_BASIC(AttributeGroup.BALANCE, AttributeDataType.NUMBER);

    private final AttributeGroup group;
    private final AttributeDataType dataType;
    private final List<String> options;

    SegmentAttribute(AttributeGroup group, AttributeDataType dataType, String... options) {
        this.group = group;
        this.dataType = dataType;
        this.options = List.of(options);
    }

    /** Tên trường FE dùng (chữ thường) — cũng là tên cột. */
    public String field() {
        return name().toLowerCase(Locale.ROOT);
    }

    public AttributeGroup group() {
        return group;
    }

    public AttributeDataType dataType() {
        return dataType;
    }

    /** Rỗng = nhập tự do. */
    public List<String> options() {
        return options;
    }

    public static Optional<SegmentAttribute> ofField(String field) {
        if (field == null) {
            return Optional.empty();
        }
        String f = field.trim();
        return Arrays.stream(values()).filter(a -> a.field().equals(f)).findFirst();
    }
}
