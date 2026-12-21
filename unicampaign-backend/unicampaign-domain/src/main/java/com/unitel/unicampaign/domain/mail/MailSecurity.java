package com.unitel.unicampaign.domain.mail;

/** Cách mã hoá kết nối SMTP. */
public enum MailSecurity {
    /** Không mã hoá (thường cổng 25 trong mạng nội bộ). */
    NONE,
    /** Kết nối thường rồi nâng lên TLS bằng lệnh STARTTLS (thường cổng 587); máy chủ không hỗ trợ → lỗi. */
    STARTTLS,
    /** TLS ngay từ đầu (SMTPS, thường cổng 465). */
    SSL
}
