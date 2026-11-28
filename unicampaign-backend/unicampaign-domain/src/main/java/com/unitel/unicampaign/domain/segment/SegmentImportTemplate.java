package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * File mẫu "Tải file mẫu" khi tạo tệp khách hàng từ Excel (QA DEV-013, SRS 3.5.1.1.1 TH1 + BR4): sheet đầu, dòng 1
 * tiêu đề {@value #HEADER} (khớp HEADER_HINT của {@link SegmentFileParser}), 2 dòng ví dụ là số Lào hợp lệ theo
 * {@link IsdnNormalizer}. Import nguyên file này → 2 thuê bao. Ô số ghi dạng chuỗi để Excel không đổi sang 8.56E+12.
 */
public final class SegmentImportTemplate {

    public static final String FILE_NAME = "segment-template.xlsx";
    public static final String HEADER = "ISDN";
    static final List<String> SAMPLES = List.of("8562055551234", "856305551234");

    private SegmentImportTemplate() {
    }

    public static byte[] xlsx() {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(HEADER);
            CellStyle bold = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue(HEADER);
            header.getCell(0).setCellStyle(bold);
            for (int i = 0; i < SAMPLES.size(); i++) {
                sheet.createRow(i + 1).createCell(0).setCellValue(SAMPLES.get(i));
            }
            sheet.setColumnWidth(0, 20 * 256);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UniCampaignException(ErrorCode.INTERNAL_ERROR, "Không tạo được file mẫu: " + e.getMessage());
        }
    }
}
