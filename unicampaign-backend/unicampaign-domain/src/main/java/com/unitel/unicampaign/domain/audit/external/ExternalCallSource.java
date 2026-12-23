package com.unitel.unicampaign.domain.audit.external;

/** Ai gây ra lần gọi. */
public enum ExternalCallSource {
    /** Trong một request HTTP của người dùng (có X-Request-Id, nối được với dòng audit) */
    USER,
    /** Bộ máy chạy nền: gửi tin chiến dịch, đồng bộ, cảnh báo email… */
    ENGINE,
    /** Hệ thống ngoài gọi vào UniCampaign (webhook trạng thái giao tin của ADA WhatsApp — V31) */
    INBOUND
}
