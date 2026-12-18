package com.unitel.unicampaign.domain.subscriber;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CsvRecordReaderTest {

    private static List<List<String>> readAll(String text) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        try (CsvRecordReader r = new CsvRecordReader(new StringReader(text))) {
            List<String> row;
            while ((row = r.next()) != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    @Test
    @DisplayName("Dấu phẩy, nháy kép chứa dấu phẩy / xuống dòng / nháy kép đôi")
    void quotedCells() throws IOException {
        assertThat(readAll("a,b,c\n1,\"x, y\",\"dòng 1\ndòng 2\"\n2,\"nói \"\"chào\"\"\",\n"))
                .containsExactly(
                        List.of("a", "b", "c"),
                        List.of("1", "x, y", "dòng 1\ndòng 2"),
                        List.of("2", "nói \"chào\"", ""));
    }

    @Test
    @DisplayName("CRLF, BOM UTF-8, dòng trống và dòng cuối không có xuống dòng")
    void crlfBomBlankLines() throws IOException {
        assertThat(readAll("\uFEFFisdn,day\r\n2091234567,20260701\r\n\r\n2097654321,20260701"))
                .containsExactly(
                        List.of("isdn", "day"),
                        List.of("2091234567", "20260701"),
                        List.of("2097654321", "20260701"));
    }

    @Test
    @DisplayName("Đoán dấu phân cách: chấm phẩy và tab (dấu phẩy trong nháy không tính)")
    void guessesDelimiter() throws IOException {
        assertThat(readAll("\"a,b\";c;d\n1;2;3\n"))
                .containsExactly(List.of("a,b", "c", "d"), List.of("1", "2", "3"));
        assertThat(readAll("a\tb\tc,d\n1\t2\t3,4\n"))
                .containsExactly(List.of("a", "b", "c,d"), List.of("1", "2", "3,4"));
    }

    @Test
    @DisplayName("Số dòng của bản ghi tính cả xuống dòng nằm trong nháy")
    void lineNumbers() throws IOException {
        try (CsvRecordReader r = new CsvRecordReader(new StringReader("h1,h2\n\"a\nb\",c\nd,e\n"))) {
            r.next();
            assertThat(r.lineOfLastRecord()).isEqualTo(1);
            r.next();
            assertThat(r.lineOfLastRecord()).isEqualTo(2);
            r.next();
            assertThat(r.lineOfLastRecord()).isEqualTo(4);
            assertThat(r.next()).isNull();
        }
    }

    @Test
    @DisplayName("File rỗng → không có bản ghi")
    void empty() throws IOException {
        assertThat(readAll("")).isEmpty();
        assertThat(readAll("\uFEFF")).isEmpty();
    }
}
