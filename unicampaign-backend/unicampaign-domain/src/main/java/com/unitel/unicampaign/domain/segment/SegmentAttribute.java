package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeDataType;
import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeGroup;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Danh sách TRẮNG thuộc tính lọc tệp QUERY — cột của ảnh chụp thuê bao LADS_SUBSCRIBER_SNAPSHOT (nguồn BI
 * all_report_stl_new). Tên cột = {@link #field()}; {@link SegmentSqlBuilder} chỉ ghép tên cột lấy từ enum này, mọi giá
 * trị người dùng đều bind tham số. {@link #dataType()} phải khớp kiểu cột trong V20 / V21 (cờ 0/1 của nguồn lưu BOOLEAN)
 * — {@code SnapshotAttributeColumnsTest} (infra) kiểm tra điều này.
 *
 * <p>{@link #listed()} = danh sách chọn lấy từ dữ liệu: khi nạp một ngày, ứng dụng ghi tối đa 200 giá trị phổ biến nhất
 * của cột vào LADS_SUBSCRIBER_SNAPSHOT_VALUE (xem {@code SubscriberSnapshotStore}); các thuộc tính khác nhập tự do.
 *
 * <p>Nghĩa từng trường theo bảng định nghĩa Datalake của Unitel — đối chiếu ở {@code docs/datalake_mapping.md}; nhãn
 * hiển thị là {@code attr.<field>} trong locale FE. Chưa đưa vào: {@code special_package} (danh sách gói ngăn cách dấu
 * phẩy, cần phép "chứa"), {@code device_type} (trường dự phòng của {@code type_of_device}, nguồn để trống).
 */
public enum SegmentAttribute {
    // Hồ sơ
    ISDN(AttributeGroup.PROFILE, AttributeDataType.STRING, false),            // số thuê bao 856…; giá trị nhập được chuẩn hoá (IsdnNormalizer)
    GENDER(AttributeGroup.PROFILE, AttributeDataType.STRING, true),
    CUSTOMER_AGE(AttributeGroup.PROFILE, AttributeDataType.NUMBER, false),
    TENURE(AttributeGroup.PROFILE, AttributeDataType.NUMBER, false),
    ACT_STATUS(AttributeGroup.PROFILE, AttributeDataType.STRING, true),       // mã 2 ký tự: 00, 01, 02, 03…
    STATUS(AttributeGroup.PROFILE, AttributeDataType.STRING, true),           // Datalake: dùng cùng act_status (V21: chữ)
    SUB_TYPE(AttributeGroup.PROFILE, AttributeDataType.STRING, true),
    CUST_TYPE_ID(AttributeGroup.PROFILE, AttributeDataType.STRING, true),
    TYPE_OF_SIM(AttributeGroup.PROFILE, AttributeDataType.STRING, true),
    ACTIVE_DATETIME(AttributeGroup.PROFILE, AttributeDataType.DATE, false),
    IS_REGISTER(AttributeGroup.PROFILE, AttributeDataType.BOOLEAN, false),
    // Vị trí
    PROVINCE_CODE_ACTIVE(AttributeGroup.LOCATION, AttributeDataType.STRING, true),
    DISTRICT_CODE_ACTIVE(AttributeGroup.LOCATION, AttributeDataType.STRING, true),
    AREA_TYPE_ACTIVE(AttributeGroup.LOCATION, AttributeDataType.STRING, true),
    PROVINCE_CODE_HOME(AttributeGroup.LOCATION, AttributeDataType.STRING, true),
    PROVINCE_CODE_REG(AttributeGroup.LOCATION, AttributeDataType.STRING, true),
    BTS_CODE_ACTIVE(AttributeGroup.LOCATION, AttributeDataType.STRING, false),
    // Gói cước
    PRODUCT_CODE(AttributeGroup.PACKAGE, AttributeDataType.STRING, true),
    DATA_PACKAGE(AttributeGroup.PACKAGE, AttributeDataType.STRING, true),
    REAL_PACKAGE_DATA(AttributeGroup.PACKAGE, AttributeDataType.STRING, true),
    NUM_REGISTER_DAY(AttributeGroup.PACKAGE, AttributeDataType.NUMBER, false),
    G_REGISTER_TIMES(AttributeGroup.PACKAGE, AttributeDataType.NUMBER, false),
    G_REGISTER_CHARGE(AttributeGroup.PACKAGE, AttributeDataType.NUMBER, false),
    // Sử dụng
    NUM_USAGE_DAY(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    NUM_USAGE_DAY_4G(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    NUM_USAGE_DAY_5G(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    G_VOLUME(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    T_TOT_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    T_ORG_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    V_TOT_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    V_DURATION(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    V_TIMES(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    S_TOT_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    S_TIMES(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    T_PROM_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    G_ORG_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    G_TOT_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    VAS_ORG_CHARGE(AttributeGroup.USAGE, AttributeDataType.NUMBER, false),
    IS_15C3D(AttributeGroup.USAGE, AttributeDataType.BOOLEAN, false),
    CALLING_FLAG(AttributeGroup.USAGE, AttributeDataType.BOOLEAN, false),
    // Nạp tiền
    RE_AMOUNT(AttributeGroup.RECHARGE, AttributeDataType.NUMBER, false),
    RE_TIMES(AttributeGroup.RECHARGE, AttributeDataType.NUMBER, false),
    DIGITAL_TOPUP(AttributeGroup.RECHARGE, AttributeDataType.BOOLEAN, false),
    // Số dư
    BALANCE_BASIC(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BALANCE_PROMOTION(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_8(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_10(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_11(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_12(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_13(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_14(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_15(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_17(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_19(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_24(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    BAL_28(AttributeGroup.BALANCE, AttributeDataType.NUMBER, false),
    // Thiết bị
    TYPE_OF_DEVICE(AttributeGroup.DEVICE, AttributeDataType.STRING, true),
    BRAND(AttributeGroup.DEVICE, AttributeDataType.STRING, true),
    MODEL(AttributeGroup.DEVICE, AttributeDataType.STRING, false),            // tự do: quá nhiều dòng máy cho 200 giá trị
    INFRAS_DATA_4G(AttributeGroup.DEVICE, AttributeDataType.NUMBER, false),
    INFRAS_DATA_5G(AttributeGroup.DEVICE, AttributeDataType.NUMBER, false),
    VOLTE(AttributeGroup.DEVICE, AttributeDataType.BOOLEAN, false),
    // Dịch vụ số
    ACTIVE_UMONEY(AttributeGroup.SERVICE, AttributeDataType.BOOLEAN, false),
    LOGIN_SUPERAPP(AttributeGroup.SERVICE, AttributeDataType.NUMBER, true),
    LAOSTV_VOLUMEUP(AttributeGroup.SERVICE, AttributeDataType.NUMBER, false),
    LAOSTV_VOLUMEDOWN(AttributeGroup.SERVICE, AttributeDataType.NUMBER, false),
    LAOSTV_TOTAL_VOLUME(AttributeGroup.SERVICE, AttributeDataType.NUMBER, false);

    private final AttributeGroup group;
    private final AttributeDataType dataType;
    private final boolean listed;

    SegmentAttribute(AttributeGroup group, AttributeDataType dataType, boolean listed) {
        this.group = group;
        this.dataType = dataType;
        this.listed = listed;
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

    /** Danh sách chọn lấy từ giá trị thật của ngày dữ liệu mới nhất. */
    public boolean listed() {
        return listed;
    }

    public static List<SegmentAttribute> listedValues() {
        return Arrays.stream(values()).filter(SegmentAttribute::listed).toList();
    }

    public static Optional<SegmentAttribute> ofField(String field) {
        if (field == null) {
            return Optional.empty();
        }
        String f = field.trim();
        return Arrays.stream(values()).filter(a -> a.field().equals(f)).findFirst();
    }
}
