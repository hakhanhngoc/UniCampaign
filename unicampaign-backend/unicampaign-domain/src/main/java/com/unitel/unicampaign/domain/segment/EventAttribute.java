package com.unitel.unicampaign.domain.segment;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * Thuộc tính SỰ KIỆN của thuê bao — chỉ dùng trong điều kiện hành trình chiến dịch (điều kiện gửi từng bước, điều kiện
 * đạt mục tiêu), không dùng cho tệp QUERY. Khác {@link SegmentAttribute} (một cột của hồ sơ thuê bao), thuộc tính sự
 * kiện được đánh giá bằng {@code EXISTS} trên bảng staging đồng bộ từ BI và chỉ tính các bản ghi từ mốc bắt đầu hành
 * trình của thuê bao (lúc thuê bao tới bước đầu tiên) — xem {@link SegmentSqlBuilder#buildJourney}.
 *
 * <p>Tên bảng / cột cố định ở đây (danh sách trắng), giá trị người dùng luôn bind tham số. Bảng phải có cột {@code isdn}
 * cùng định dạng {@code 856…} với {@code lads_subscriber_snapshot.isdn}: đồng bộ vào bảng {@code lads_stg_*} tự chuẩn
 * hoá cột {@code isdn} ({@code SyncEngine}), vì f013 trả số 10 chữ số {@code 20…}.
 */
public enum EventAttribute {

    /** Đăng ký gói VAS: LADS_STG_F013 (V12, đồng bộ từ f013_vas_month_stream), khớp VAS_SERVICE theo mã gói. */
    VAS_REGISTERED("lads_stg_f013", "vas_service", "sta_datetime");

    private final String table;
    private final String valueColumn;
    private final String timeColumn;

    EventAttribute(String table, String valueColumn, String timeColumn) {
        this.table = table;
        this.valueColumn = valueColumn;
        this.timeColumn = timeColumn;
    }

    /** Tên trường FE dùng (chữ thường). Không trùng cột nào của hồ sơ thuê bao. */
    public String field() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String table() {
        return table;
    }

    public String valueColumn() {
        return valueColumn;
    }

    public String timeColumn() {
        return timeColumn;
    }

    public static Optional<EventAttribute> ofField(String field) {
        if (field == null) {
            return Optional.empty();
        }
        String f = field.trim();
        return Arrays.stream(values()).filter(a -> a.field().equals(f)).findFirst();
    }
}
