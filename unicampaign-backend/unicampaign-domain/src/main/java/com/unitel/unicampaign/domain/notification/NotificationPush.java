package com.unitel.unicampaign.domain.notification;

/**
 * Cổng đẩy tức thời tới trình duyệt (SRS BR-23.4). Bản cài đặt ở lớp API (SSE). Chỉ báo "có thay đổi" kèm workspace,
 * không gửi nội dung: FE tự tải lại số chưa đọc và danh sách của workspace đang mở.
 */
public interface NotificationPush {

    /** {@code kind}: {@code NEW} (có thông báo mới) hoặc {@code READ} (đã đánh dấu đọc, vd. ở tab khác). */
    void changed(long userId, long workspaceId, String kind);
}
