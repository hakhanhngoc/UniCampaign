package com.unitel.unicampaign.api.subscriber;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.subscriber.SubscriberStateService;
import com.unitel.unicampaign.domain.subscriber.SubscriberStateService.CampaignCounts;
import com.unitel.unicampaign.domain.subscriber.SubscriberStateService.Run;
import com.unitel.unicampaign.domain.subscriber.SubscriberStateService.State;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * Trạng thái khách hàng theo số thuê bao (V33): lịch sử chạy và đạt / chưa đạt mục tiêu do {@code SubscriberStateJob}
 * ghi. Người dùng workspace chỉ thấy lượt chạy của workspace mình, kèm tổng hợp tính trên các lượt đó; tổng hợp toàn
 * hệ thống ở {@link SubscriberStateAdminController} (SUPER_ADMIN).
 */
@RestController
@RequestMapping(ApiPaths.V1)
@RequiredArgsConstructor
@WorkspaceScoped
@Tag(name = "subscriber-state", description = "Trạng thái khách hàng")
public class SubscriberStateController {

    private final SubscriberStateService service;
    private final CampaignService campaigns;
    private final WorkspaceContext workspace;

    /**
     * @param state   tổng hợp (với workspace: tính trên các lượt chạy của workspace; null = số chưa từng nhận tin)
     * @param history lượt chạy, mới nhất trước, tối đa {@value SubscriberStateService#HISTORY_MAX}
     */
    public record SubscriberStateDto(String isdn, StateDto state, List<Run> history) {
    }

    /** Cùng ý nghĩa các cột của LADS_SUBSCRIBER_STATE. */
    public record StateDto(int runCount, int campaignCount, int goalMetCount, int noResponseStreak, String goalStatus,
                           Long lastCampaignId, Instant firstSentAt, Instant lastSentAt, Instant lastConvertedAt,
                           Instant updatedAt) {

        static StateDto from(State s) {
            return s == null ? null : new StateDto(s.runCount(), s.campaignCount(), s.goalMetCount(), s.noResponseStreak(),
                    s.goalStatus(), s.lastCampaignId(), s.firstSentAt(), s.lastSentAt(), s.lastConvertedAt(), s.updatedAt());
        }

        /** Tổng hợp từ các lượt chạy (đã xếp mới nhất trước) — cùng quy tắc với job. */
        static StateDto of(List<Run> runs) {
            if (runs.isEmpty()) {
                return null;
            }
            Run last = runs.get(0);
            Instant lastConvertedRun = null;
            Instant first = null;
            Instant lastSent = null;
            Instant lastConverted = null;
            int met = 0;
            Instant updated = null;
            for (Run r : runs) {
                if (SubscriberStateService.CONVERTED.equals(r.goalStatus())) {
                    met++;
                    lastConvertedRun = max(lastConvertedRun, r.firstSentAt());
                    lastConverted = max(lastConverted, r.convertedAt());
                }
                first = first == null || r.firstSentAt().isBefore(first) ? r.firstSentAt() : first;
                lastSent = max(lastSent, r.lastSentAt());
                updated = max(updated, r.evaluatedAt());
            }
            int streak = 0;
            for (Run r : runs) {
                if (SubscriberStateService.NOT_CONVERTED.equals(r.goalStatus())
                        && (lastConvertedRun == null || r.firstSentAt().isAfter(lastConvertedRun))) {
                    streak++;
                }
            }
            long campaigns = runs.stream().map(Run::campaignId).distinct().count();
            return new StateDto(runs.size(), (int) campaigns, met, streak, last.goalStatus(), last.campaignId(), first,
                    lastSent, lastConverted, updated);
        }

        private static Instant max(Instant a, Instant b) {
            return a == null ? b : b == null || a.isAfter(b) ? a : b;
        }
    }

    @GetMapping("/subscriber-states/{isdn}")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(operationId = "subscriberState", summary = "Trạng thái khách hàng của một số thuê bao (trong workspace)",
            description = "isdn nhận +856…, 0856…, 020…; không hợp lệ → 400 VALIDATION_ERROR. Chỉ lượt chạy thuộc workspace "
                    + "(X-Workspace-Id); state tính trên các lượt đó, null khi số chưa nhận tin nào của workspace. "
                    + "Dữ liệu do job cập nhật mỗi 30 phút.")
    public ApiResponse<SubscriberStateDto> get(@PathVariable String isdn) {
        String n = SubscriberStateService.normalizeIsdn(isdn);
        List<Run> runs = service.history(n, workspace.requireWorkspaceId());
        return ApiResponse.ok(new SubscriberStateDto(n, StateDto.of(runs), runs));
    }

    @GetMapping("/campaigns/{id}/goal-results")
    @PreAuthorize("@perm.has('REPORT_VIEW')")
    @Operation(operationId = "campaignGoalResults", summary = "Số lượt chạy theo trạng thái mục tiêu của chiến dịch (đã lưu)",
            description = "Đếm LADS_SUBSCRIBER_RUN_HISTORY: PENDING / CONVERTED / NOT_CONVERTED / UNMEASURABLE; evaluatedAt = "
                    + "lần đánh giá gần nhất. Không tính lại (khác /not-converted). Chiến dịch không thuộc workspace → 404.")
    public ApiResponse<CampaignCounts> goalResults(@PathVariable Long id) {
        campaigns.get(workspace.requireWorkspaceId(), id);
        return ApiResponse.ok(service.campaignCounts(id));
    }
}
