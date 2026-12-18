package com.unitel.unicampaign.infra;

import com.unitel.unicampaign.domain.segment.SegmentAttribute;
import com.unitel.unicampaign.domain.segment.SegmentEnums.AttributeDataType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Thuộc tính tệp QUERY ({@link SegmentAttribute}) chỉ là tên cột ghép thẳng vào SQL — cột phải có thật trong bảng ảnh
 * chụp V20 (cộng các {@code ALTER COLUMN … TYPE} của migration sau) và cùng họ kiểu, nếu không lỗi chỉ lộ ra khi người
 * dùng ước tính / dựng tệp (42703 / 42883).
 */
class SnapshotAttributeColumnsTest {

    private static final Pattern COLUMN = Pattern.compile("^\\s{2}([A-Z0-9_]+)\\s+([A-Z]+)");
    private static final Pattern ALTER_TYPE = Pattern.compile(
            "ALTER TABLE LADS_SUBSCRIBER_SNAPSHOT ALTER COLUMN ([A-Z0-9_]+) TYPE ([A-Z]+)");
    /** Migration đổi kiểu cột ảnh chụp sau V20 — thêm vào đây khi có bản mới. */
    private static final String[] LATER = {"V21__snapshot_status_text.sql"};

    @Test
    @DisplayName("Mỗi thuộc tính tệp QUERY là một cột của LADS_SUBSCRIBER_SNAPSHOT (V20 + đổi kiểu V21), đúng họ kiểu dữ liệu")
    void everyAttributeIsASnapshotColumn() throws IOException {
        Map<String, String> columns = snapshotColumns();
        assertThat(columns).hasSizeGreaterThan(200);
        for (SegmentAttribute a : SegmentAttribute.values()) {
            String type = columns.get(a.field());
            assertThat(type).as("cột %s trong V20", a.field()).isNotNull();
            assertThat(family(type)).as("kiểu cột %s (%s)", a.field(), type).isEqualTo(a.dataType());
        }
    }

    private static AttributeDataType family(String sqlType) {
        return switch (sqlType) {
            case "VARCHAR", "TEXT" -> AttributeDataType.STRING;
            case "NUMERIC", "INTEGER", "BIGINT", "SMALLINT" -> AttributeDataType.NUMBER;
            case "BOOLEAN" -> AttributeDataType.BOOLEAN;
            case "DATE", "TIMESTAMPTZ", "TIMESTAMP" -> AttributeDataType.DATE;
            default -> null;
        };
    }

    private static Map<String, String> snapshotColumns() throws IOException {
        String sql = migration("V20__subscriber_snapshot.sql");
        int start = sql.indexOf("CREATE TABLE LADS_SUBSCRIBER_SNAPSHOT (");
        int end = sql.indexOf(") PARTITION BY LIST (DAY);", start);
        Map<String, String> columns = new HashMap<>();
        for (String line : sql.substring(start, end).split("\\R")) {
            Matcher m = COLUMN.matcher(line);
            if (m.find()) {
                columns.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2));
            }
        }
        for (String later : LATER) {
            Matcher m = ALTER_TYPE.matcher(migration(later));
            while (m.find()) {
                assertThat(columns).containsKey(m.group(1).toLowerCase(Locale.ROOT));
                columns.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2));
            }
        }
        return columns;
    }

    private static String migration(String file) throws IOException {
        try (InputStream in = SnapshotAttributeColumnsTest.class.getResourceAsStream("/db/migration/" + file)) {
            assertThat(in).as(file).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
