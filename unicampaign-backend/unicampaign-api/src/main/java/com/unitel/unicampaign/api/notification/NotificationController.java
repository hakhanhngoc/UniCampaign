package com.unitel.unicampaign.api.notification;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.api.common.WorkspaceScoped;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.notification.Notification;
import com.unitel.unicampaign.domain.notification.NotificationService;
import com.unitel.unicampaign.domain.notification.NotificationService.ReadFilter;
import com.unitel.unicampaign.domain.notification.NotificationType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Chuông thông báo (SRS UC-23): danh sách / số chưa đọc / đánh dấu đã đọc theo (workspace trong X-Workspace-Id, người
 * gọi) — BR-23.1; luồng SSE đẩy tức thời — BR-23.4. Không ghi nhật ký (chỉ đọc / đổi trạng thái đọc của chính mình).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/notifications")
@RequiredArgsConstructor
@Tag(name = "notifications", description = "Thông báo trên chuông")
public class NotificationController {

    private final NotificationService service;
    private final NotificationStreams streams;
    private final WorkspaceContext workspaceContext;

    /** {@code params}: code, name, actor, reason (từ chối), status (duyệt: RUNNING / SCHEDULED). */
    public record NotificationDto(Long id, NotificationType type, Long campaignId, Map<String, String> params,
                                  OffsetDateTime createdAt, OffsetDateTime readAt) {
        static NotificationDto from(Notification n) {
            return new NotificationDto(n.getId(), n.getType(), n.getCampaignId(), n.getParams(),
                    Times.toOffset(n.getCreatedAt()), Times.toOffset(n.getReadAt()));
        }
    }

    public record UnreadCountDto(long count) {
    }

    public record ReadAllDto(int updated) {
    }

    @GetMapping
    @WorkspaceScoped
    @PreAuthorize("@perm.inWorkspace()")
    @Operation(summary = "Thông báo của tôi trong workspace, mới nhất trước",
            description = "status = ALL (mặc định) | UNREAD | READ. Trang từ 0, size mặc định 10 (trang lịch sử dùng 20).")
    public ApiResponse<List<NotificationDto>> list(@RequestParam(required = false) ReadFilter status,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        Pageable p = PageParams.of(page, size);
        return ApiResponse.page(service.list(me(), ws(), status, p.getPageNumber(), p.getPageSize()), NotificationDto::from);
    }

    @GetMapping("/unread-count")
    @WorkspaceScoped
    @PreAuthorize("@perm.inWorkspace()")
    @Operation(summary = "Số thông báo chưa đọc trong workspace (nhãn trên chuông)")
    public ApiResponse<UnreadCountDto> unreadCount() {
        return ApiResponse.ok(new UnreadCountDto(service.unreadCount(me(), ws())));
    }

    @PostMapping("/{id}/read")
    @WorkspaceScoped
    @PreAuthorize("@perm.inWorkspace()")
    @Operation(summary = "Đánh dấu một thông báo đã đọc", description = "Không phải của mình / khác workspace → 404.")
    public ApiResponse<NotificationDto> markRead(@PathVariable Long id) {
        return ApiResponse.ok(NotificationDto.from(service.markRead(id, me(), ws())));
    }

    @PostMapping("/read-all")
    @WorkspaceScoped
    @PreAuthorize("@perm.inWorkspace()")
    @Operation(summary = "Đánh dấu tất cả thông báo của tôi trong workspace đã đọc")
    public ApiResponse<ReadAllDto> markAllRead() {
        return ApiResponse.ok(new ReadAllDto(service.markAllRead(me(), ws())));
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Luồng SSE báo có thay đổi (mọi workspace của người gọi)",
            description = "Sự kiện `ready` khi mở; `notification` với data {workspaceId, kind: NEW | READ}; comment `ping` "
                    + "mỗi 25 s. Server đóng sau 30 phút — client mở lại với access token mới. Không bọc envelope.")
    public SseEmitter stream(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");   // nginx không gom đệm
        return streams.open(me());
    }

    private static long me() {
        return CurrentUser.require().id();
    }

    private long ws() {
        return workspaceContext.requireWorkspaceId();
    }
}
