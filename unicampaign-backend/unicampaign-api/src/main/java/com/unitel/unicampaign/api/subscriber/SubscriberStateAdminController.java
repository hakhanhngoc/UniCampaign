package com.unitel.unicampaign.api.subscriber;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.subscriber.SubscriberStateController.StateDto;
import com.unitel.unicampaign.api.subscriber.SubscriberStateController.SubscriberStateDto;
import com.unitel.unicampaign.domain.subscriber.SubscriberStateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Trạng thái khách hàng toàn hệ thống (mọi workspace) — SUPER_ADMIN. */
@RestController
@RequestMapping(ApiPaths.V1 + "/admin/subscriber-states")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "subscriber-state", description = "Trạng thái khách hàng")
public class SubscriberStateAdminController {

    private final SubscriberStateService service;

    @GetMapping("/{isdn}")
    @Operation(operationId = "adminSubscriberState", summary = "Trạng thái khách hàng của một số thuê bao (mọi workspace)",
            description = "state = dòng LADS_SUBSCRIBER_STATE (null = số chưa từng nhận tin); history = lượt chạy của mọi "
                    + "workspace, mới nhất trước. isdn không hợp lệ → 400 VALIDATION_ERROR.")
    public ApiResponse<SubscriberStateDto> get(@PathVariable String isdn) {
        String n = SubscriberStateService.normalizeIsdn(isdn);
        return ApiResponse.ok(new SubscriberStateDto(n, StateDto.from(service.state(n).orElse(null)),
                service.history(n, null)));
    }
}
