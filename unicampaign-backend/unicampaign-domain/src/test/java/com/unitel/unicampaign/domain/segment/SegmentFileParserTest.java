package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentFileParser.ParseResult;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentFileParserTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "+856 20 5555 1234|8562055551234",
            "00856 20 55551234|8562055551234",
            "020 5555-1234|8562055551234",
            "2055551234|8562055551234",
            "305551234|856305551234",
            "8.562055551234E12|8562055551234",
            "8562055551234.0|8562055551234"})
    @DisplayName("Chuẩn hoá các dạng số Lào về 856…")
    void normalizes(String raw, String expected) {
        assertThat(IsdnNormalizer.normalize(raw)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource({"abc", "12345", "84912345678", "856123"})
    @DisplayName("Chữ cái, quá ngắn, số nước khác → không hợp lệ")
    void rejects(String raw) {
        assertThat(IsdnNormalizer.normalize(raw)).isEmpty();
    }

    @Test
    @DisplayName("Che giữa số điện thoại")
    void masks() {
        assertThat(IsdnNormalizer.mask("8562055551234")).isEqualTo("85620xxxxx234");
    }

    @Test
    @DisplayName("CSV có BOM + dòng tiêu đề: lấy cột 'phone', bỏ trùng, đếm dòng sai")
    void csvPicksHeaderColumn() throws Exception {
        String csv = "﻿name;phone\nA;02055551234\nB;+8562055551234\nC;khong-phai-so\nD;\n";
        ParseResult r = SegmentFileParser.parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "ds.csv");
        assertThat(r.isdns()).containsExactly("8562055551234");
        assertThat(r.totalRows()).isEqualTo(3);
        assertThat(r.invalidRows()).isEqualTo(1);
        assertThat(r.duplicateRows()).as("B trùng A sau chuẩn hoá").isEqualTo(1);
    }

    @Test
    @DisplayName("XLSX (đọc streaming): số lớn dạng numeric không bị thành 8.56E+12")
    void xlsxNumericCells() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet();
            s.createRow(0).createCell(0).setCellValue("ISDN");
            Row r1 = s.createRow(1);
            r1.createCell(0).setCellValue(8562055551234d);
            s.createRow(2).createCell(0).setCellValue("030 555 1234");
            wb.write(out);
        }
        ParseResult r = SegmentFileParser.parse(new ByteArrayInputStream(out.toByteArray()), "list.xlsx");
        assertThat(r.isdns()).containsExactly("8562055551234", "856305551234");
        assertThat(r.invalidRows()).isZero();
    }

    @Test
    @DisplayName("Đuôi file lạ → 400 SEGMENT_FILE_INVALID")
    void unknownExtension() {
        assertThatThrownBy(() -> SegmentFileParser.parse(new ByteArrayInputStream(new byte[0]), "a.pdf"))
                .isInstanceOf(UniCampaignException.class);
    }

    @Test
    @DisplayName("File .txt (dù nội dung là số hợp lệ) → 400 SEGMENT_FILE_INVALID (QA DEV-012, SRS 3.5.1.1 BR2)")
    void txtRejected() {
        byte[] content = "isdn\n2055551234\n".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> SegmentFileParser.parse(new ByteArrayInputStream(content), "list.TXT"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SEGMENT_FILE_INVALID));
    }

    @Test
    @DisplayName("File mẫu tải về: tiêu đề ISDN + 2 số mẫu; import nguyên file mẫu → đúng 2 thuê bao (QA DEV-013)")
    void templateImportsTwoIsdns() throws Exception {
        byte[] xlsx = SegmentImportTemplate.xlsx();

        ParseResult r = SegmentFileParser.parse(new ByteArrayInputStream(xlsx), SegmentImportTemplate.FILE_NAME);

        assertThat(r.isdns()).hasSize(2).containsExactlyElementsOf(SegmentImportTemplate.SAMPLES);
        assertThat(r.invalidRows()).isZero();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertThat(wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("ISDN");
        }
        for (String sample : SegmentImportTemplate.SAMPLES) {
            assertThat(IsdnNormalizer.normalize(sample)).contains(sample);
        }
    }
}
