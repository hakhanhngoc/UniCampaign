package com.unitel.unicampaign.domain.subscriber;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * Đọc CSV theo luồng (RFC 4180): ô trong dấu nháy kép được chứa dấu phân cách / xuống dòng, {@code ""} là một dấu nháy.
 * Dấu phân cách đoán từ dòng đầu (phẩy, chấm phẩy hoặc tab — chọn dấu xuất hiện nhiều nhất ngoài nháy). Bỏ BOM UTF-8.
 */
final class CsvRecordReader implements Closeable {

    private static final int PEEK = 64 * 1024;

    private final BufferedReader in;
    private final char delimiter;
    private long line = 1;

    CsvRecordReader(Reader reader) throws IOException {
        this.in = reader instanceof BufferedReader b ? b : new BufferedReader(reader, PEEK);
        in.mark(PEEK);
        int first = in.read();
        if (first != '\uFEFF') {
            in.reset();
            in.mark(PEEK);
        } else {
            in.mark(PEEK);
        }
        this.delimiter = guessDelimiter();
        in.reset();
    }

    private char guessDelimiter() throws IOException {
        int comma = 0;
        int semi = 0;
        int tab = 0;
        boolean quoted = false;
        for (int i = 0; i < PEEK - 1; i++) {
            int c = in.read();
            if (c < 0 || (!quoted && (c == '\n' || c == '\r'))) {
                break;
            }
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted) {
                if (c == ',') {
                    comma++;
                } else if (c == ';') {
                    semi++;
                } else if (c == '\t') {
                    tab++;
                }
            }
        }
        if (tab > comma && tab > semi) {
            return '\t';
        }
        return semi > comma ? ';' : ',';
    }

    /** Số dòng vật lý nơi bản ghi vừa đọc bắt đầu (1 = dòng tiêu đề). */
    long lineOfLastRecord() {
        return recordStart;
    }

    private long recordStart = 1;

    /** Bản ghi kế tiếp, {@code null} khi hết file. Dòng trống bị bỏ qua. */
    List<String> next() throws IOException {
        while (true) {
            recordStart = line;
            List<String> out = new ArrayList<>();
            StringBuilder cell = new StringBuilder();
            boolean quoted = false;
            boolean any = false;
            int c;
            while ((c = in.read()) >= 0) {
                any = true;
                if (quoted) {
                    if (c == '"') {
                        in.mark(1);
                        int n = in.read();
                        if (n == '"') {
                            cell.append('"');
                        } else {
                            quoted = false;
                            if (n >= 0) {
                                in.reset();
                            }
                        }
                    } else {
                        if (c == '\n') {
                            line++;
                        }
                        cell.append((char) c);
                    }
                } else if (c == '"' && cell.isEmpty()) {
                    quoted = true;
                } else if (c == delimiter) {
                    out.add(cell.toString());
                    cell.setLength(0);
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r') {
                        in.mark(1);
                        if (in.read() != '\n') {
                            in.reset();
                        }
                    }
                    line++;
                    break;
                } else {
                    cell.append((char) c);
                }
            }
            if (!any) {
                return null;
            }
            out.add(cell.toString());
            if (out.size() == 1 && out.getFirst().isEmpty()) {
                if (c < 0) {
                    return null;
                }
                continue;                                    // dòng trống
            }
            return out;
        }
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}
