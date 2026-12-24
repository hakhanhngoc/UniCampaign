package com.unitel.unicampaign.api.settings;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.PageParams;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.contact.BlockImportResult;
import com.unitel.unicampaign.domain.contact.ContactBlock;
import com.unitel.unicampaign.domain.contact.ContactBlockType;
import com.unitel.unicampaign.domain.contact.ContactPolicy;
import com.unitel.unicampaign.domain.contact.ContactPolicyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Quy tắc chống làm phiền toàn hệ thống (SRS BR-06.15, BR-06.18, BR-21.6; V36): ngưỡng chung và danh sách không gửi.
 * Chỉ SUPER_ADMIN. Áp ở bước gửi từng tin; lọc đầu số / ACT_STATUS áp thêm khi import tệp khách hàng.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/settings")
@RequiredArgsConstructor
@Tag(name = "contact-policy", description = "Chống làm phiền khách hàng")
public class ContactPolicyController {

    private final ContactPolicyService service;

    /** Danh sách trả về dạng mảng; khi lưu nhận chuỗi cách nhau dấu phẩy / khoảng trắng. */
    public record ContactPolicyDto(Integer freqCapDay, Integer freqCapWeek, List<String> blockedActStatus,
                                   List<String> unitelPrefixes, OffsetDateTime updatedAt, String updatedBy) {
        static ContactPolicyDto from(ContactPolicy p) {
            return new ContactPolicyDto(p.freqCapDay(), p.freqCapWeek(), p.blockedActStatus(), p.unitelPrefixes(),
                    Times.toOffset(p.updatedAt()), p.updatedBy());
        }
    }

    /** Trường trống / null = tắt quy tắc đó. */
    public record ContactPolicyRequest(Integer freqCapDay, Integer freqCapWeek, @Size(max = 200) String blockedActStatus,
                                       @Size(max = 500) String unitelPrefixes) {
    }

    public record ContactBlockDto(Long id, String isdn, ContactBlockType type, String note, OffsetDateTime createdAt,
                                  String createdBy) {
        static ContactBlockDto from(ContactBlock b) {
            return new ContactBlockDto(b.id(), b.isdn(), b.type(), b.note(), Times.toOffset(b.createdAt()), b.createdBy());
        }
    }

    public record ContactBlockRequest(@NotBlank @Size(max = 32) String isdn, @NotNull ContactBlockType type,
                                      @Size(max = ContactPolicyService.NOTE_MAX) String note) {
    }

    @GetMapping("/contact-policy")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Ngưỡng chống làm phiền (null / mảng rỗng = tắt)")
    public ApiResponse<ContactPolicyDto> policy() {
        return ApiResponse.ok(ContactPolicyDto.from(service.get()));
    }

    @PutMapping("/contact-policy")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Lưu ngưỡng chống làm phiền",
            description = "freqCapDay / freqCapWeek 1–1000 hoặc null; blockedActStatus, unitelPrefixes là chuỗi cách nhau "
                    + "dấu phẩy, trống = tắt; đầu số 020… / 20… được chuẩn hoá về 85620….")
    @Auditable(actionType = "UPDATE", entityType = "CONTACT_POLICY", summary = "'Cập nhật quy tắc chống làm phiền'")
    public ApiResponse<ContactPolicyDto> updatePolicy(@Valid @RequestBody ContactPolicyRequest req) {
        return ApiResponse.ok(ContactPolicyDto.from(service.update(req.freqCapDay(), req.freqCapWeek(),
                req.blockedActStatus(), req.unitelPrefixes(), CurrentUser.require().username())));
    }

    @GetMapping("/contact-blocks")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Danh sách không gửi, phân trang; query khớp số hoặc ghi chú; type lọc theo loại")
    public ApiResponse<List<ContactBlockDto>> blocks(@RequestParam(required = false) Integer page,
                                                     @RequestParam(required = false) Integer size,
                                                     @RequestParam(required = false) String query,
                                                     @RequestParam(required = false) ContactBlockType type) {
        Pageable p = PageParams.of(page, size);
        return ApiResponse.page(service.page(query, type, p.getPageNumber(), p.getPageSize()), ContactBlockDto::from);
    }

    @GetMapping("/contact-blocks/counts")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Số thuê bao theo từng loại trong danh sách không gửi")
    public ApiResponse<Map<ContactBlockType, Long>> counts() {
        return ApiResponse.ok(service.counts());
    }

    @PostMapping("/contact-blocks")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Thêm một số vào danh sách không gửi",
            description = "Sai định dạng → 400 VALIDATION_ERROR; đã có cùng loại → 409 CONTACT_BLOCK_DUPLICATE.")
    @Auditable(actionType = "CREATE", entityType = "CONTACT_BLOCK", entityId = "#result.id",
            summary = "'Thêm ' + #result.isdn + ' vào danh sách không gửi (' + #result.type + ')'")
    public ApiResponse<ContactBlockDto> add(@Valid @RequestBody ContactBlockRequest req) {
        return ApiResponse.ok(ContactBlockDto.from(service.add(req.isdn(), req.type(), req.note(),
                CurrentUser.require().username())));
    }

    @PostMapping(value = "/contact-blocks/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Import file (.xlsx / .xls / .csv, cùng mẫu tệp khách hàng) vào danh sách không gửi",
            description = "Số đã có cùng loại bỏ qua. Không có số hợp lệ nào → 400 SEGMENT_FILE_INVALID.")
    @Auditable(actionType = "IMPORT", entityType = "CONTACT_BLOCK",
            summary = "'Import danh sách không gửi: thêm ' + #result.added + ' số'")
    public ApiResponse<BlockImportResult> importFile(@RequestParam ContactBlockType type,
                                                     @RequestParam(required = false) String note,
                                                     @RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new UniCampaignException(ErrorCode.SEGMENT_FILE_INVALID, "File rỗng");
        }
        try (InputStream in = file.getInputStream()) {
            return ApiResponse.ok(service.importFile(type, note, in, file.getOriginalFilename(),
                    CurrentUser.require().username()));
        }
    }

    @DeleteMapping("/contact-blocks/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Xoá một số khỏi danh sách không gửi")
    @Auditable(actionType = "DELETE", entityType = "CONTACT_BLOCK", entityId = "#id",
            summary = "'Xoá ' + #result.isdn + ' khỏi danh sách không gửi (' + #result.type + ')'")
    public ApiResponse<ContactBlockDto> delete(@PathVariable long id) {
        return ApiResponse.ok(ContactBlockDto.from(service.delete(id, CurrentUser.require().username())));
    }
}
