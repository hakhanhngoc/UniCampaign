package com.unitel.unicampaign.domain.audit.external;

/** Hệ thống ngoài UniCampaign gọi tới. */
public enum ExternalSystem {
    /** SMS gateway Unitel qua SOAP sendMT (gửi tin, kiểm tra kết nối) */
    SMS_SOAP,
    /** SMS gateway qua SMPP 3.4 (kiểm tra kết nối: bind_transceiver) */
    SMPP,
    /** SMS gateway kiểu HTTP (kiểm tra kết nối: GET) */
    SMS_HTTP,
    CGGW,
    UMONEY,
    ADA_WHATSAPP,
    BCCS3,
    SMTP,
    VSA,
    /** USSD Push API của đội USSD (đọc kịch bản, gửi lô thuê bao, báo cáo — V38) */
    USSD_PUSH
}
