package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

import javax.xml.parsers.SAXParserFactory;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Đọc danh sách thuê bao từ file tải lên (.csv / .xlsx / .xls — SRS 3.5.1.1 BR2; đuôi khác, kể cả .txt, → 400
 * SEGMENT_FILE_INVALID, QA DEV-012). Lấy cột có tiêu đề giống ISDN
 * (isdn, msisdn, phone, sdt, số điện thoại…) nếu dòng đầu là tiêu đề, ngược lại lấy cột đầu tiên.
 * .xlsx đọc kiểu streaming (SAX) để file lớn không làm đầy heap; .xls (tối đa 65.536 dòng) đọc thường.
 * Số trùng chỉ tính một lần; dòng không phải số điện thoại hợp lệ được đếm vào {@code invalidRows}.
 */
public final class SegmentFileParser {

    public static final int MAX_ROWS = 1_000_000;
    private static final Pattern HEADER_HINT = Pattern.compile(".*(isdn|msisdn|phone|mobile|sdt|sđt|điện thoại|dien thoai|number).*");
    private static final Pattern HAS_LETTER = Pattern.compile(".*\\p{L}.*");

    private SegmentFileParser() {
    }

    public record ParseResult(List<String> isdns, int totalRows, int invalidRows) {

        /** Dòng có số hợp lệ nhưng trùng một dòng trước đó (chỉ tính một lần). */
        public int duplicateRows() {
            return totalRows - invalidRows - isdns.size();
        }
    }

    public static ParseResult parse(InputStream in, String fileName) throws IOException {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        Collector col = new Collector();
        if (lower.endsWith(".csv")) {
            readCsv(in, col);
        } else if (lower.endsWith(".xlsx")) {
            readXlsx(in, col);
        } else if (lower.endsWith(".xls")) {
            readXls(in, col);
        } else {
            throw new UniCampaignException(ErrorCode.SEGMENT_FILE_INVALID, "Chỉ nhận file .xlsx, .xls hoặc .csv");
        }
        return col.result();
    }

    /** Gom từng dòng (danh sách ô dạng chuỗi), tự chọn cột ISDN theo dòng tiêu đề. */
    static final class Collector {
        private final Set<String> isdns = new LinkedHashSet<>();
        private int column = -1;
        private int rows;
        private int invalid;

        void row(List<String> cells) {
            if (column < 0) {
                column = 0;
                for (int i = 0; i < cells.size(); i++) {
                    String c = cells.get(i) == null ? "" : cells.get(i).trim().toLowerCase(Locale.ROOT);
                    if (HEADER_HINT.matcher(c).matches()) {
                        column = i;
                        return;                       // dòng tiêu đề, không tính
                    }
                }
                String first = cells.isEmpty() ? null : cells.get(0);
                if (first != null && HAS_LETTER.matcher(first).matches()) {
                    return;                           // dòng tiêu đề khác (vd "Danh sách"), bỏ qua
                }
            }
            String raw = column < cells.size() ? cells.get(column) : null;
            if (raw == null || raw.isBlank()) {
                return;                               // dòng trống
            }
            if (++rows > MAX_ROWS) {
                throw new UniCampaignException(ErrorCode.SEGMENT_FILE_INVALID,
                        "File vượt quá " + MAX_ROWS + " dòng", MAX_ROWS);
            }
            IsdnNormalizer.normalize(raw).ifPresentOrElse(isdns::add, () -> invalid++);
        }

        ParseResult result() {
            return new ParseResult(List.copyOf(isdns), rows, invalid);
        }
    }

    private static void readCsv(InputStream in, Collector col) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            boolean first = true;
            while ((line = r.readLine()) != null) {
                if (first && !line.isEmpty() && line.charAt(0) == '﻿') {
                    line = line.substring(1);          // BOM của Excel "CSV UTF-8"
                }
                first = false;
                List<String> cells = new ArrayList<>();
                for (String c : line.split("[,;\\t]", -1)) {
                    String t = c.trim();
                    if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
                        t = t.substring(1, t.length() - 1);
                    }
                    cells.add(t);
                }
                col.row(cells);
            }
        }
    }

    private static void readXls(InputStream in, Collector col) throws IOException {
        DataFormatter fmt = new PlainNumberFormatter();
        try (Workbook wb = WorkbookFactory.create(in)) {
            Sheet sheet = wb.getSheetAt(0);
            for (Row row : sheet) {
                List<String> cells = new ArrayList<>();
                for (int i = 0; i < row.getLastCellNum(); i++) {
                    Cell c = row.getCell(i);
                    if (c == null) {
                        cells.add(null);
                    } else if (c.getCellType() == CellType.NUMERIC) {
                        cells.add(plain(c.getNumericCellValue()));
                    } else {
                        cells.add(fmt.formatCellValue(c));
                    }
                }
                col.row(cells);
            }
        } catch (UniCampaignException e) {
            throw e;
        } catch (Exception e) {
            throw new UniCampaignException(ErrorCode.SEGMENT_FILE_INVALID, "Không đọc được file Excel: " + e.getMessage());
        }
    }

    private static void readXlsx(InputStream in, Collector col) {
        try (OPCPackage pkg = OPCPackage.open(in)) {
            XSSFReader reader = new XSSFReader(pkg);
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg);
            StylesTable styles = reader.getStylesTable();
            XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
            if (!sheets.hasNext()) {
                return;
            }
            try (InputStream sheet = sheets.next()) {
                SAXParserFactory spf = SAXParserFactory.newInstance();
                spf.setNamespaceAware(true);
                spf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                XMLReader xml = spf.newSAXParser().getXMLReader();
                xml.setContentHandler(new XSSFSheetXMLHandler(styles, null, strings, new RowHandler(col),
                        new PlainNumberFormatter(), false));
                xml.parse(new InputSource(sheet));
            }
        } catch (UniCampaignException e) {
            throw e;
        } catch (Exception e) {
            throw new UniCampaignException(ErrorCode.SEGMENT_FILE_INVALID, "Không đọc được file Excel: " + e.getMessage());
        }
    }

    /** Nhận ô theo dòng từ SAX handler → chuyển cho Collector khi hết dòng. */
    private static final class RowHandler implements XSSFSheetXMLHandler.SheetContentsHandler {
        private final Collector col;
        private final List<String> cells = new ArrayList<>();

        RowHandler(Collector col) {
            this.col = col;
        }

        @Override
        public void startRow(int rowNum) {
            cells.clear();
        }

        @Override
        public void endRow(int rowNum) {
            col.row(new ArrayList<>(cells));
        }

        @Override
        public void cell(String ref, String formattedValue, XSSFComment comment) {
            int idx = new CellReference(ref).getCol();
            while (cells.size() < idx) {
                cells.add(null);
            }
            cells.add(formattedValue);
        }
    }

    /** Số nguyên lớn (ISDN) không bị định dạng "General" của Excel biến thành 8.56205E+12. */
    private static final class PlainNumberFormatter extends DataFormatter {
        @Override
        public String formatRawCellContents(double value, int formatIndex, String formatString) {
            if (value == Math.rint(value) && !Double.isInfinite(value)) {
                return plain(value);
            }
            return super.formatRawCellContents(value, formatIndex, formatString);
        }
    }

    private static String plain(double value) {
        String s = BigDecimal.valueOf(value).toPlainString();
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}
