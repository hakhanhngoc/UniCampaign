package com.unitel.unicampaign.domain.mail;

/** Loại thư cảnh báo chiến dịch trong hàng đợi. */
public enum MailKind {
    /** Tổng hợp tin gửi lỗi của một chiến dịch trong một khoảng thời gian. */
    CAMPAIGN_SEND_FAILED,
    /** Chiến dịch hết thời gian chạy (RUNNING / PAUSED → COMPLETED). */
    CAMPAIGN_COMPLETED
}
