package com.unitel.unicampaign.domain.audience;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Port gọi BCCS3 Audience API — cài đặt ở unicampaign-infra ({@code Bccs3HttpClient}): header {@code x-api-key},
 * phản hồi bọc {@code {success, data}}, stream {@code application/x-ndjson}. Mọi lỗi ném {@link AudienceException}.
 * Gọi ra mạng — không gọi trong transaction.
 */
public interface Bccs3Gateway {

    /** Cấu hình đã lưu, API key đã giải mã. {@code baseUrl} gồm cả prefix (…/api/v1/internal/bbcs3). */
    record Target(String baseUrl, String apiKey, Duration connectTimeout, Duration readTimeout, Duration streamIdleTimeout) {

        @Override
        public String toString() {
            // không để lộ API key vào log
            return "Bccs3Target[" + baseUrl + "]";
        }
    }

    record RawColumn(String name, String dataType) {
    }

    @FunctionalInterface
    interface RowHandler {
        void row(Map<String, Object> row);
    }

    /** {@code GET /catalog/tables}. */
    List<String> tables(Target target);

    /** {@code GET /catalog/tables/{table}/columns}; kiểu dữ liệu để nguyên như API trả. */
    List<RawColumn> columns(Target target, String table);

    /** {@code POST /audiences/verify}. 400 / 422 của service → {@code valid = false} kèm lý do. */
    Audience.VerifyResult verify(Target target, Audience.Request request);

    /**
     * {@code POST /audiences/stream}: gọi {@code handler} cho từng dòng NDJSON (key = tên cột / targetField như API trả).
     * BCCS3 không có offset nên luôn đọc từ đầu.
     *
     * @return số dòng đã đọc
     */
    long stream(Target target, Audience.Request request, RowHandler handler);
}
