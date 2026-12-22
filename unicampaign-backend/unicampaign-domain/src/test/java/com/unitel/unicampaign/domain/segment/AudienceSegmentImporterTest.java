package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.audience.Audience.DataType;
import com.unitel.unicampaign.domain.audience.Audience.SelectedColumn;
import com.unitel.unicampaign.domain.audience.AudienceException;
import com.unitel.unicampaign.domain.audience.AudienceException.Kind;
import com.unitel.unicampaign.domain.audience.Bccs3Gateway;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Nạp tệp AUDIENCE từ stream BCCS3 (gateway, store, service đều mock — không DB, không mạng). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AudienceSegmentImporterTest {

    static final long ID = 7L;
    static final Bccs3Gateway.Target TARGET = new Bccs3Gateway.Target("http://host:8082/api/v1/internal/bbcs3", "k",
            Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1));

    @Mock
    SegmentService segments;
    @Mock
    SegmentMemberStore members;
    @Mock
    Bccs3SourceService source;
    @Mock
    Bccs3Gateway gateway;

    AudienceSegmentImporter importer;
    /** Thành viên đã "ghi" — giả lập PK (SEGMENT_ID, ISDN) + ON CONFLICT DO NOTHING. */
    final Set<String> stored = new LinkedHashSet<>();
    final List<Integer> batchSizes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        importer = new AudienceSegmentImporter(segments, members, source, gateway);
        when(source.streamTarget()).thenReturn(TARGET);
        when(members.insertBatch(anyLong(), anyCollection())).thenAnswer(inv -> {
            Collection<String> batch = inv.getArgument(1);
            batchSizes.add(batch.size());
            int n = 0;
            for (String p : batch) {
                if (stored.add(p)) {
                    n++;
                }
            }
            return n;
        });
    }

    private Segment audience(Audience.Request request) {
        Segment s = new Segment();
        s.setId(ID);
        s.setType(SegmentType.AUDIENCE);
        s.setStatus(SegmentStatus.BUILDING);
        s.setAudienceRequest(request);
        when(segments.audienceToBuild(ID)).thenReturn(Optional.of(s));
        return s;
    }

    private static Audience.Request request() {
        return new Audience.Request("subscriber_info",
                List.of(new SelectedColumn("isdn", DataType.STRING, Audience.PHONE)), List.of());
    }

    private void streams(List<Map<String, Object>> rows) {
        when(gateway.stream(eq(TARGET), any(), any())).thenAnswer(inv -> {
            Bccs3Gateway.RowHandler h = inv.getArgument(2);
            rows.forEach(h::row);
            return (long) rows.size();
        });
    }

    private static Map<String, Object> row(String key, Object value) {
        Map<String, Object> m = new HashMap<>();
        m.put(key, value);
        return m;
    }

    @Test
    @DisplayName("tệp không phải AUDIENCE đang BUILDING → trả false, không gọi BCCS3")
    void notAudience() {
        when(segments.audienceToBuild(ID)).thenReturn(Optional.empty());
        assertThat(importer.build(ID)).isFalse();
        verify(gateway, never()).stream(any(), any(), any());
    }

    @Test
    @DisplayName("nạp: xoá thành viên cũ trước, chuẩn hoá số (chuỗi, số, key PHONE hoặc tên cột), bỏ trùng, đếm dòng không hợp lệ")
    void imports() {
        audience(request());
        streams(List.of(
                row("PHONE", "2091234567"),
                row("PHONE", "+856 20 9123 4567"),                // trùng số trên sau chuẩn hoá
                row("PHONE", 8562055556666L),                     // cột số
                row("isdn", "02077778888"),                       // không có key PHONE → tên cột gốc
                row("ISDN", "2099990000"),                        // khác hoa thường
                row("PHONE", "abc"),                              // không hợp lệ
                row("other", "2091111111")));                     // không có cột số thuê bao

        assertThat(importer.build(ID)).isTrue();

        InOrder order = inOrder(members, gateway, segments);
        order.verify(members).deleteMembers(ID);
        order.verify(gateway).stream(eq(TARGET), any(), any());
        order.verify(segments).finishAudience(ID, 7, 2, 4);
        assertThat(stored).containsExactly("8562091234567", "8562055556666", "8562077778888", "8562099990000");
        verify(segments, never()).markFailed(anyLong(), any());
    }

    @Test
    @DisplayName("ghi theo lô 1000 số, trùng giữa các lô không tính vào số đã nạp, ghi tiến độ sau mỗi 5 lô")
    void batches() {
        audience(request());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < 5_500; i++) {
            rows.add(row("PHONE", "20" + (90_000_000 + i)));
        }
        rows.add(row("PHONE", "2090000000"));                     // trùng dòng đầu (đã ở lô 1)
        streams(rows);

        importer.build(ID);

        assertThat(batchSizes).containsExactly(1000, 1000, 1000, 1000, 1000, 501);  // lô cuối gồm cả số trùng lô 1
        verify(segments).audienceProgress(ID, 5000);
        verify(segments).finishAudience(ID, 5_501, 0, 5_500);
    }

    @Test
    @DisplayName("BCCS3 lỗi giữa chừng → xoá thành viên nạp dở, FAILED kèm lý do dễ hiểu")
    void streamFails() {
        audience(request());
        when(gateway.stream(eq(TARGET), any(), any())).thenAnswer(inv -> {
            Bccs3Gateway.RowHandler h = inv.getArgument(2);
            h.row(row("PHONE", "2091234567"));
            throw new AudienceException(Kind.TIMEOUT, "Stream quá 120 giây không có dữ liệu (đã đọc 1 dòng)");
        });

        assertThat(importer.build(ID)).isTrue();

        verify(members, org.mockito.Mockito.times(2)).deleteMembers(ID);
        verify(segments).markFailed(ID, "BCCS3 quá thời gian chờ: Stream quá 120 giây không có dữ liệu (đã đọc 1 dòng)");
        verify(segments, never()).finishAudience(anyLong(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("vượt " + SegmentFileParser.MAX_ROWS + " dòng → dừng stream, FAILED (thu hẹp điều kiện)")
    void tooManyRows() {
        audience(request());
        when(gateway.stream(eq(TARGET), any(), any())).thenAnswer(inv -> {
            Bccs3Gateway.RowHandler h = inv.getArgument(2);
            Map<String, Object> r = row("PHONE", "abc");          // không hợp lệ → không ghi, chạy nhanh
            for (int i = 0; i <= SegmentFileParser.MAX_ROWS; i++) {
                h.row(r);
            }
            return 0L;
        });

        importer.build(ID);

        verify(segments).markFailed(eq(ID), contains("vượt quá " + SegmentFileParser.MAX_ROWS));
        verify(segments, never()).finishAudience(anyLong(), anyInt(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("chưa cấu hình BCCS3 / thiếu request → FAILED, không gọi stream")
    void misconfigured() {
        audience(request());
        when(source.streamTarget()).thenThrow(new AudienceException(Kind.UNAVAILABLE, "Chưa cấu hình kết nối BCCS3 Audience"));
        importer.build(ID);
        verify(segments).markFailed(ID, "Không gọi được BCCS3: Chưa cấu hình kết nối BCCS3 Audience");
        verify(gateway, never()).stream(any(), any(), any());

        audience(null);
        importer.build(ID);
        verify(segments).markFailed(ID, "Tệp thiếu cấu hình BCCS3 (bảng / cột số thuê bao)");
    }

    @Test
    @DisplayName("phoneOf: số thực dạng 8.562091234567E12 đọc đủ chữ số; số lẻ thập phân không hợp lệ")
    void phoneOfNumbers() {
        assertThat(AudienceSegmentImporter.phoneOf(row("PHONE", 8.562091234567E12), "isdn")).contains("8562091234567");
        assertThat(AudienceSegmentImporter.phoneOf(row("PHONE", 2091234567.5), "isdn")).isEmpty();
        assertThat(AudienceSegmentImporter.phoneOf(row("x", "2091234567"), "isdn")).isEmpty();
    }
}
