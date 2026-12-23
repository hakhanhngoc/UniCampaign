package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.domain.settings.WhatsAppWebhookService;
import com.unitel.unicampaign.domain.settings.WhatsAppWebhookService.Outcome;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.stream.Collectors;

/**
 * Webhook ADA WhatsApp (V31) — công khai (ADA không gửi JWT), bảo vệ bằng khoá bí mật của brand trong đường dẫn. Đặt ở
 * ADA BMP: Channel → Link WhatsApp → Webhook URL = {@code <địa chỉ công khai>/api/v1/webhooks/ada/{token}}.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/webhooks/ada")
@RequiredArgsConstructor
@Tag(name = "webhook", description = "Hệ thống ngoài gọi vào")
public class WhatsAppWebhookController {

    /** Trạng thái đã xử lý: event = eventType của payload; updated = số tin được cập nhật trạng thái giao tin. */
    public record WebhookResultDto(String event, String messageId, String status, int updated) {
    }

    private final WhatsAppWebhookService service;

    @PostMapping("/{token}")
    @Operation(summary = "ADA gọi khi có sự kiện WhatsApp (trạng thái giao tin, tin đến…)",
            description = "eventType MessageStatus: data.id = mã tin lúc gửi, data.status = sent / delivered / read / failed / "
                    + "accepted → cập nhật trạng thái giao tin (chỉ tiến). Sự kiện khác: 200, bỏ qua. Khoá sai → 404.")
    public ApiResponse<WebhookResultDto> receive(@PathVariable String token, HttpServletRequest request) throws IOException {
        String body;
        try (InputStream in = request.getInputStream()) {
            body = new String(in.readNBytes(WhatsAppWebhookService.MAX_BODY), StandardCharsets.UTF_8);
        }
        String headers = Collections.list(request.getHeaderNames()).stream()
                .flatMap(n -> Collections.list(request.getHeaders(n)).stream().map(v -> n + ": " + v))
                .collect(Collectors.joining("\n"));
        Outcome o = service.handle(token, body, request.getRequestURI(), headers);
        return ApiResponse.ok(new WebhookResultDto(o.event(), o.messageId(), o.status(), o.updated()));
    }
}
