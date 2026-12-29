package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.settings.UssdScriptController.StatusRequest;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.ussd.UssdGateway;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Webservice của USSD Push (API 06 / 07 / 08, đợt 2) — dịch vụ đăng ký gói mà bước type 3 của kịch bản gọi tới. Chỉ
 * SUPER_ADMIN; tài khoản USSD cần quyền WEBSERVICE_VIEW (xem) / WEBSERVICE_ADMIN (thêm, sửa). Tài khoản dịch vụ là chuỗi
 * đã mã hoá do đội USSD cấp, UniCampaign chỉ chuyển tiếp, không lưu, không bao giờ trả về.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/ussd/webservices")
@RequiredArgsConstructor
@Tag(name = "ussd", description = "Kịch bản và báo cáo USSD Push")
public class UssdWebserviceController {

    private final UssdGatewayService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdWebservices", summary = "Danh mục Webservice USSD (API 06)",
            description = "Không phân trang; gồm cả Webservice đang tắt. Không có tài khoản dịch vụ.")
    public ApiResponse<List<UssdGateway.WebserviceSummary>> list() {
        return ApiResponse.ok(service.webservices());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdCreateWebservice", summary = "Thêm Webservice USSD (API 07)",
            description = "credentials: KEEP = không có tài khoản dịch vụ, SET = gửi username + password (bản đã mã hoá "
                    + "PassTranformer). Lỗi cấu hình → 400 VALIDATION_ERROR với field của USSD. Mất kết nối → 503 "
                    + "(createUnknown): tải lại danh sách trước khi tạo lại.")
    @Auditable(actionType = "CREATE", entityType = "USSD_WEBSERVICE", entityId = "#result.webserviceId",
            summary = "'Thêm Webservice USSD ' + #result.webserviceId + ': ' + #in.name()")
    public ApiResponse<UssdGateway.WebserviceSaveResult> create(@RequestBody UssdGateway.WebserviceInput in) {
        return ApiResponse.ok(service.createWebservice(in, user()));
    }

    @PutMapping("/{webserviceId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdUpdateWebservice", summary = "Sửa Webservice USSD (API 08)",
            description = "Thay toàn bộ cấu hình. credentials: KEEP giữ tài khoản đang lưu, SET thay, CLEAR xoá. USSD không "
                    + "cho sửa Webservice đang được kịch bản bật dùng (WS_IN_USE → 400 USSD_REJECTED).")
    @Auditable(actionType = "UPDATE", entityType = "USSD_WEBSERVICE", entityId = "#webserviceId",
            summary = "'Sửa Webservice USSD ' + #webserviceId + ': ' + #in.name() + ' (tài khoản: ' + #in.credentials() + ')'")
    public ApiResponse<UssdGateway.WebserviceSaveResult> update(@PathVariable long webserviceId,
                                                                @RequestBody UssdGateway.WebserviceInput in) {
        return ApiResponse.ok(service.updateWebservice(webserviceId, in, user()));
    }

    @PostMapping("/{webserviceId}/status")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(operationId = "ussdWebserviceStatus", summary = "Bật / tắt Webservice USSD (API 08)")
    @Auditable(actionType = "UPDATE", entityType = "USSD_WEBSERVICE", entityId = "#webserviceId",
            summary = "(#req.status() == 1 ? 'Bật' : 'Tắt') + ' Webservice USSD ' + #webserviceId")
    public ApiResponse<UssdGateway.WebserviceSaveResult> status(@PathVariable long webserviceId,
                                                                @RequestBody StatusRequest req) {
        return ApiResponse.ok(service.setWebserviceStatus(webserviceId, req.status(), user()));
    }

    private static String user() {
        return CurrentUser.require().username();
    }
}
