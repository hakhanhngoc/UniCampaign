package com.unitel.unicampaign.api.subscriber;

import com.unitel.unicampaign.api.common.ApiPaths;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.subscriber.SnapshotWriter.DayResult;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService.ImportResult;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService.Overview;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotStore.DayRow;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Dữ liệu thuê bao (contract §22): ảnh chụp hằng ngày của BI all_report_stl_new — nguồn của tệp khách hàng Từ thuộc
 * tính. Xem các ngày đã nạp và tải file CSV thay cho / bổ sung tiến trình đồng bộ cách nạp DAY_PARTITION. Chỉ SUPER_ADMIN.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/admin/subscriber-data")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "subscriber-data", description = "Ảnh chụp thuê bao hằng ngày (nguồn tệp khách hàng Từ thuộc tính)")
public class SubscriberDataController {

    private final SubscriberSnapshotService service;

    public record DayDto(LocalDate day, long rowCount, long skippedRows, String source, String sourceRef,
                         OffsetDateTime loadedAt, String loadedBy) {
        static DayDto from(DayRow d) {
            return new DayDto(d.day(), d.rowCount(), d.skippedRows(), d.source(), d.sourceRef(), Times.toOffset(d.loadedAt()),
                    d.loadedBy());
        }
    }

    /** {@code latestDay}: ngày tệp KH đang đọc (null = chưa nạp ngày nào). */
    public record OverviewDto(int retentionDays, LocalDate latestDay, List<DayDto> days) {
        static OverviewDto from(Overview o) {
            return new OverviewDto(o.retentionDays(), o.latestDay(), o.days().stream().map(DayDto::from).toList());
        }
    }

    public record ImportDayDto(LocalDate day, long rows, long skipped) {
        static ImportDayDto from(DayResult d) {
            return new ImportDayDto(d.day(), d.rows(), d.skipped());
        }
    }

    /** {@code ignoredColumns}: cột của file không có trong bảng (vd thông tin định danh); {@code pruned}: ngày cũ đã gỡ. */
    public record ImportResultDto(String fileName, List<ImportDayDto> days, long rows, long skipped,
                                  List<String> ignoredColumns, List<LocalDate> pruned) {
    }

    @GetMapping
    @Operation(summary = "Các ngày ảnh chụp thuê bao đã nạp (mới nhất trước) và số ngày giữ lại")
    public ApiResponse<OverviewDto> overview() {
        return ApiResponse.ok(OverviewDto.from(service.overview()));
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Tải file ảnh chụp thuê bao (.csv / .csv.gz, UTF-8, tối đa 10MB)",
            description = "Dòng đầu là tên cột như nguồn all_report_stl_new (nhận tiền tố 'bảng.'); bắt buộc cột isdn. Ngày lấy "
                    + "từ cột day (yyyyMMdd); file không có cột day thì cần tham số day (yyyy-MM-dd). Mỗi ngày có trong file "
                    + "được thay toàn bộ; cột không có trong bảng (thông tin định danh…) bị bỏ qua; ISDN không hợp lệ / trùng "
                    + "bị bỏ và đếm vào skipped. Lỗi kiểu dữ liệu → 400 INVALID_PARAM nêu dòng, cột; không ghi gì.")
    @Auditable(actionType = "IMPORT", entityType = "SUBSCRIBER_SNAPSHOT",
            summary = "'Tải dữ liệu thuê bao \"' + #result.fileName + '\" (' + #result.rows + ' dòng)'")
    public ApiResponse<ImportResultDto> importFile(@RequestPart("file") MultipartFile file,
                                                   @RequestParam(required = false)
                                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) throws IOException {
        if (file == null || file.isEmpty()) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.snapshotEmpty",
                    "File không có dữ liệu");
        }
        String name = file.getOriginalFilename();
        ImportResult r;
        try (InputStream in = file.getInputStream()) {
            r = service.importFile(in, name, day, CurrentUser.require().username());
        }
        return ApiResponse.ok(new ImportResultDto(name, r.result().days().stream().map(ImportDayDto::from).toList(),
                r.result().rows(), r.result().skipped(), r.result().ignoredColumns(), r.pruned()));
    }
}
