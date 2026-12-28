package com.unitel.unicampaign.domain.pricing;

/**
 * 9 loại hành động tính phí trong bảng giá (contract §7). Đã bỏ hẳn Đăng ký gói cước, Đăng ký nhạc chờ, Đăng ký
 * LaoTV và Gửi Email (user 2026-12-28, V37 xoá dữ liệu cũ của bốn loại này).
 */
public enum ActionType {
    TOP_UP,
    ADD_MONEY,
    ADD_PROMOTION,
    ADD_DATA,
    ADD_SMS,
    ADD_CALL_MINUTES,
    NOTIFICATION_SMS,
    NOTIFICATION_WHATSAPP,
    NOTIFICATION_USSD
}
