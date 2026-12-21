package com.unitel.unicampaign.domain.mail;

/** Trạng thái một thư trong hàng đợi. */
public enum MailStatus {
    /** Chờ gửi (cả khi đang chờ gửi lại sau lỗi). */
    PENDING,
    SENT,
    /** Gửi lỗi hết số lần thử. */
    FAILED,
    /** Không gửi: không có người nhận có email, hoặc đã tắt gửi mail. */
    SKIPPED
}
