package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;

import java.time.Instant;

/**
 * Thông tin nhận diện một chiến dịch, kể cả của workspace khác — dùng cho "Chiến dịch loại trừ" (SRS UC-06 trường 8,
 * BR-06.11): ô chọn liệt kê chiến dịch Đang chạy trên toàn hệ thống. Không chứa nội dung, tệp hay chi phí.
 */
public record CampaignRef(Long id, String code, String name, CampaignStatus status, Instant startAt, Instant endAt,
                          Long workspaceId, String workspaceCode, String workspaceName) {
}
