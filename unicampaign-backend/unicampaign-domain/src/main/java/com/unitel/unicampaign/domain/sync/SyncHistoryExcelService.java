package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Xuất Excel lịch sử chạy đồng bộ (BOC SyncHistoryExcelService): tối đa {@link #MAX_ROWS} dòng, vượt → 400. */
@Service
@RequiredArgsConstructor
public class SyncHistoryExcelService {

    public static final int MAX_ROWS = 10_000;
    private static final int EXCEL_CELL_MAX = 32_000;
    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String[][] HEADERS = {
            {"sync.export.process", "Tiến trình"},
            {"sync.export.startedAt", "Bắt đầu"},
            {"sync.export.endedAt", "Kết thúc"},
            {"sync.export.duration", "Thời lượng (giây)"},
            {"sync.export.rows", "Số dòng"},
            {"sync.export.status", "Trạng thái"},
            {"sync.export.runBy", "Chạy bởi"},
            {"sync.export.snapshotDate", "Ngày dữ liệu"},
            {"sync.export.retryOf", "Chạy lại lần"},
            {"sync.export.blockedReason", "Lý do bị chặn"},
            {"sync.export.error", "Lỗi"}
    };

    private final SyncProcessService processes;
    private final MessageSource messages;

    @Transactional(readOnly = true)
    public byte[] export(Long processId, RunStatus status, Instant from, Instant to) {
        Page<SyncRunHistory> probe = processes.searchHistory(processId, status, from, to, PageRequest.of(0, MAX_ROWS + 1));
        long total = probe.getTotalElements();
        if (total > MAX_ROWS) {
            throw new UniCampaignException(ErrorCode.EXPORT_TOO_LARGE,
                    "Quá nhiều bản ghi (" + total + ", tối đa " + MAX_ROWS + ") — vui lòng thu hẹp bộ lọc", total, MAX_ROWS);
        }
        Map<Long, String> names = processes.processNames(probe.getContent().stream()
                .map(SyncRunHistory::getProcessId).collect(Collectors.toSet()));
        Locale locale = LocaleContextHolder.getLocale();
        try (SXSSFWorkbook wb = new SXSSFWorkbook(100)) {
            Sheet sheet = wb.createSheet(messages.getMessage("sync.export.sheet", null, "Lịch sử đồng bộ", locale));
            writeHeader(wb, sheet, locale);
            int r = 1;
            for (SyncRunHistory h : probe.getContent()) {
                Row out = sheet.createRow(r++);
                int c = 0;
                out.createCell(c++).setCellValue(names.getOrDefault(h.getProcessId(), "#" + h.getProcessId()));
                out.createCell(c++).setCellValue(formatTs(h.getStartedAt()));
                out.createCell(c++).setCellValue(formatTs(h.getEndedAt()));
                Cell duration = out.createCell(c++);
                if (h.durationSeconds() != null) {
                    duration.setCellValue(h.durationSeconds());
                }
                Cell rows = out.createCell(c++);
                if (h.getRowsAffected() != null) {
                    rows.setCellValue(h.getRowsAffected());
                }
                out.createCell(c++).setCellValue(h.getStatus().name());
                out.createCell(c++).setCellValue(h.getRunBy() == null ? ""
                        : h.getRunBy().name() + (h.getRunByUser() == null ? "" : " (" + h.getRunByUser() + ")"));
                out.createCell(c++).setCellValue(h.getSnapshotDate() == null ? "" : h.getSnapshotDate().toString());
                Cell retry = out.createCell(c++);
                if (h.getRetryOf() != null) {
                    retry.setCellValue(h.getRetryOf());
                }
                out.createCell(c++).setCellValue(cut(h.getBlockedReason()));
                out.createCell(c).setCellValue(cut(h.getErrorMessage()));
            }
            try (ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                wb.write(bos);
                return bos.toByteArray();
            }
        } catch (IOException e) {
            throw new UniCampaignException(ErrorCode.INTERNAL_ERROR, "Không xuất được file Excel: " + e.getMessage());
        }
    }

    private void writeHeader(Workbook wb, Sheet sheet, Locale locale) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        Row row = sheet.createRow(0);
        for (int i = 0; i < HEADERS.length; i++) {
            Cell c = row.createCell(i);
            c.setCellValue(messages.getMessage(HEADERS[i][0], null, HEADERS[i][1], locale));
            c.setCellStyle(style);
        }
    }

    private static String formatTs(Instant t) {
        return t == null ? "" : LocalDateTime.ofInstant(t, Times.ZONE).format(TS_FORMAT);
    }

    private static String cut(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > EXCEL_CELL_MAX ? s.substring(0, EXCEL_CELL_MAX) : s;
    }
}
