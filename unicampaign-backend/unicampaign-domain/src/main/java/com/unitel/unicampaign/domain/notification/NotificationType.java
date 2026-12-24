package com.unitel.unicampaign.domain.notification;

/**
 * Sự kiện chiến dịch phát thông báo (SRS UC-23 bước 3–4, BR-23.2). Người nhận:
 * <ul>
 *   <li>{@link #CAMPAIGN_PENDING_APPROVAL} → người có quyền CAMPAIGN_APPROVE trong workspace;</li>
 *   <li>còn lại → người tạo chiến dịch.</li>
 * </ul>
 * "Tự dừng theo điều kiện dừng" (stopOnGoal / maxNoResponse) dừng gửi từng thuê bao, không dừng chiến dịch nên không có
 * thông báo.
 */
public enum NotificationType {
    CAMPAIGN_PENDING_APPROVAL,
    /** Được duyệt; tham số {@code status} = RUNNING (chạy ngay) hoặc SCHEDULED (chờ tới giờ). */
    CAMPAIGN_APPROVED,
    /** Bị từ chối; tham số {@code reason}. */
    CAMPAIGN_REJECTED,
    /** Tới giờ chạy: SCHEDULED → RUNNING (job). */
    CAMPAIGN_STARTED,
    /** Hết lịch: RUNNING / PAUSED → COMPLETED (job, hoặc bấm Tiếp tục khi đã quá giờ kết thúc). */
    CAMPAIGN_COMPLETED,
    /**
     * Tự dừng do Đã chi chạm Ngân sách tối đa (BR-06.16, V34): RUNNING → COMPLETED; tham số {@code reason} = câu nêu Đã
     * chi và ngân sách.
     */
    CAMPAIGN_AUTO_STOPPED;

    /** Gửi cho người duyệt (ngược lại gửi cho người tạo). */
    public boolean toApprovers() {
        return this == CAMPAIGN_PENDING_APPROVAL;
    }
}
