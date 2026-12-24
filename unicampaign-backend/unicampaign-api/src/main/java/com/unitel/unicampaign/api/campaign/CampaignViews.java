package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignDetailDto;
import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.CampaignSummaryDto;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignChainService;
import com.unitel.unicampaign.domain.campaign.CampaignChainService.ChainInfo;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Dựng DTO chiến dịch kèm thông tin chuỗi kế thừa (dùng chung cho danh sách, chi tiết, phê duyệt, nhóm).
 */
@Component
@RequiredArgsConstructor
public class CampaignViews {

    private final CampaignService service;
    private final CampaignChainService chains;
    private final CampaignSendStore sends;

    public CampaignDetailDto detail(Campaign c) {
        ChainInfo info = chains.info(c);
        Campaign parent = c.isInherited() ? service.find(c.getWorkspaceId(), c.getParentCampaignId()).orElse(null) : null;
        Campaign root = c.inChain() && !c.isChainRoot()
                ? service.find(c.getWorkspaceId(), c.getRootCampaignId()).orElse(null) : null;
        boolean ended = CampaignService.RERUNNABLE.contains(c.getStatus());
        Campaign rerunOf = c.getRerunOfId() == null ? null : service.find(c.getWorkspaceId(), c.getRerunOfId()).orElse(null);
        return CampaignDetailDto.from(c, service.excludedCampaigns(c), service.goalCategoryOf(c).orElse(null), info, parent,
                root, ended ? sends.failedSubscribers(c.getId()) : 0, rerunOf);
    }

    public ApiResponse<List<CampaignSummaryDto>> page(Page<Campaign> page) {
        Map<Long, ChainInfo> info = chains.infoFor(page.getContent());
        Map<Long, Long> failed = sends.failedSubscribersByCampaign(page.getContent().stream()
                .filter(c -> CampaignService.RERUNNABLE.contains(c.getStatus())).map(Campaign::getId).toList());
        return ApiResponse.page(page, c -> CampaignSummaryDto.from(c, info, failed));
    }

    /**
     * Thứ tự danh sách chiến dịch: {@code sort} = createdAt (mặc định) | startAt | endAt, {@code dir} = desc (mặc định) |
     * asc; hoà thì id giảm dần.
     */
    static Pageable sorted(Pageable p, String sort, String dir) {
        String field = "startAt".equals(sort) || "endAt".equals(sort) ? sort : "createdAt";
        Sort.Direction d = "asc".equalsIgnoreCase(dir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return PageRequest.of(p.getPageNumber(), p.getPageSize(), Sort.by(d, field).and(Sort.by(Sort.Direction.DESC, "id")));
    }
}
