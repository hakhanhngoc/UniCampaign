package com.unitel.unicampaign.domain.audit.external;

/**
 * Chế độ hiển thị nhật ký (biến môi trường {@code UNICAMPAIGN_AUDIT_MODE}, đổi phải deploy lại).
 * Cả hai chế độ đều GHI đầy đủ; chỉ khác ở những gì API trả ra.
 */
public enum AuditMode {
    /** Không trả chi tiết JSON của thao tác, không trả nhật ký gọi hệ thống ngoài */
    PROD,
    /** Trả chi tiết JSON và request / response nguyên văn với hệ thống ngoài */
    DEV;

    /** Giá trị lạ / trống → PROD (an toàn). */
    public static AuditMode parse(String s) {
        return s != null && s.strip().equalsIgnoreCase("DEV") ? DEV : PROD;
    }
}
