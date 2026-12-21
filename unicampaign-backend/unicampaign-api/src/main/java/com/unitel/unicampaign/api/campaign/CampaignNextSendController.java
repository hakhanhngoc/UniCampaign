package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.campaign.CampaignNextSendService;
import com.unitel.unicampaign.domain.campaign.CampaignNextSendService.NextSend;
import com.unitel.unicampaign.domain.campaign.CampaignNextSendService.State;
import com.unitel.unicampaign.domain.common.Times;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/** Số khách hàng dự kiến của lần gửi tin tiếp theo (yêu cầu 21/12/2026, mục 6). */
@RestController
@RequestMapping(ApiPaths.V1 + "/campaigns")
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "campaign", description = "Chiến dịch")
public class CampaignNextSendController {

    /** Xem {@link NextSend}; {@code at} null = chạy ngay khi được duyệt. */
    public record NextSendDto(State state, String dispatchMode, boolean planned, OffsetDateTime at, boolean paused,
                              boolean awaitingApproval, long customers, long messages, long candidates, long excluded,
                              long notWhitelisted, long segmentMembers, long controlOrUnassigned, long remainingMessages,
                              LocalDate segmentSnapshotDay, LocalDate latestSnapshotDay, Long latestDayCount) {
        static NextSendDto from(NextSend n) {
            return new NextSendDto(n.state(), n.dispatchMode(), n.planned(), Times.toOffset(n.at()), n.paused(),
                    n.awaitingApproval(), n.customers(), n.messages(), n.candidates(), n.excluded(), n.notWhitelisted(),
                    n.segmentMembers(), n.controlOrUnassigned(), n.remainingMessages(), n.segmentSnapshotDay(),
                    n.latestSnapshotDay(), n.latestDayCount());
        }
    }

    private final CampaignNextSendService service;
    private final WorkspaceContext workspace;

    @GetMapping("/{id}/next-send")
    @PreAuthorize("@perm.has('CAMPAIGN_VIEW')")
    @Operation(summary = "Lần gửi tin tiếp theo: thời điểm và số khách hàng dự kiến",
            description = "Tính như bộ máy gửi tin: đã lập danh sách gửi → đọc các tin còn chờ của đợt sớm nhất; chưa lập → "
                    + "chia thành viên tệp vào nhóm theo phân bổ (nhóm đối chứng không nhận, Thử nghiệm lấy testLimit số đầu), "
                    + "bước SMS sớm nhất. Trừ số thuộc chiến dịch loại trừ đang chạy và — chế độ WHITELIST — số ngoài whitelist "
                    + "bắn thử. Tệp lọc theo thuộc tính: latestDayCount = số thoả điều kiện trên ngày dữ liệu mới nhất.")
    public ApiResponse<NextSendDto> nextSend(@PathVariable Long id) {
        return ApiResponse.ok(NextSendDto.from(service.nextSend(workspace.requireWorkspaceId(), id, Instant.now())));
    }
}
