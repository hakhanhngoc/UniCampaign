package com.unitel.unicampaign.domain.notification;

import com.unitel.unicampaign.domain.campaign.Campaign;

/**
 * Sự kiện {@code CampaignService} phát khi chiến dịch đổi trạng thái cần báo (SRS UC-23). {@link NotificationService}
 * xử lý sau khi giao dịch chiến dịch commit; {@code campaign} lúc đó đã có id (kể cả chiến dịch vừa tạo kèm gửi duyệt).
 */
public record CampaignNotice(Campaign campaign, NotificationType type, String actor, String reason) {
}
