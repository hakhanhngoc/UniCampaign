-- V29 (2026-12-22): nguồn tệp khách hàng "BCCS3 Audience API" (người dùng chọn "Thêm nguồn mới" 22/12/2026).
-- Tài liệu: "Tài liệu API tích hợp" (Service BCCS3 Audience):
-- GET /catalog/tables, GET /catalog/tables/{t}/columns, POST /audiences/verify, POST /audiences/stream (NDJSON), header x-api-key.
--
-- (1) Kết nối: đúng một dòng ID = 1, tạo khi Super Admin lưu lần đầu — chưa có dòng = chưa cấu hình (không seed).
--     API_KEY_ENC mã hoá AES-GCM ở ứng dụng (SecretCipher, định dạng v1:…), không bao giờ trả ra API.
-- (2) Tệp khách hàng TYPE = 'AUDIENCE', SOURCE = 'BCCS3': AUDIENCE_REQUEST lưu request đã chuẩn hoá (bảng, cột lấy về
--     — đúng 1 cột targetField PHONE — và điều kiện lọc). Thành viên nạp nền từ stream NDJSON vào LADS_SEGMENT_MEMBER;
--     thống kê dùng lại IMPORT_TOTAL_ROWS / IMPORT_INVALID_ROWS / IMPORT_DUPLICATE_ROWS (V13) như tệp FILE.

CREATE TABLE LADS_BCCS3_SOURCE (
    ID                   BIGINT        NOT NULL,
    BASE_URL             VARCHAR(1000) NOT NULL,
    API_KEY_ENC          VARCHAR(1000) NOT NULL,
    CONNECT_TIMEOUT_SEC  INTEGER       NOT NULL,
    READ_TIMEOUT_SEC     INTEGER       NOT NULL,
    STREAM_IDLE_SEC      INTEGER       NOT NULL,
    ENABLED              BOOLEAN       NOT NULL,
    TEST_AT              TIMESTAMPTZ,
    TEST_OK              BOOLEAN,
    TEST_CODE            VARCHAR(16),
    TEST_DETAIL          VARCHAR(500),
    TEST_LATENCY_MS      BIGINT,
    UPDATED_AT           TIMESTAMPTZ,
    UPDATED_BY           VARCHAR(64),
    CONSTRAINT LADS_BCCS3_SOURCE_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_BCCS3_SOURCE_ONE_CK CHECK (ID = 1)
);

COMMENT ON TABLE LADS_BCCS3_SOURCE IS 'Kết nối BCCS3 Audience API (nguồn tệp khách hàng) — đúng 1 dòng ID = 1';
COMMENT ON COLUMN LADS_BCCS3_SOURCE.BASE_URL IS 'Địa chỉ gốc kèm prefix, vd http://host:8082/api/v1/internal/bbcs3';
COMMENT ON COLUMN LADS_BCCS3_SOURCE.API_KEY_ENC IS 'Giá trị header x-api-key, mã hoá AES-GCM ở ứng dụng (SecretCipher)';
COMMENT ON COLUMN LADS_BCCS3_SOURCE.READ_TIMEOUT_SEC IS 'Thời gian chờ phản hồi của catalog / verify (giây)';
COMMENT ON COLUMN LADS_BCCS3_SOURCE.STREAM_IDLE_SEC IS 'Stream NDJSON quá số giây này không có dòng mới thì ngắt, tệp FAILED (tạo lại được)';
COMMENT ON COLUMN LADS_BCCS3_SOURCE.ENABLED IS 'Tắt = không tạo được tệp mới từ BCCS3';

ALTER TABLE LADS_SEGMENT DROP CONSTRAINT LADS_SEGMENT_TYPE_CK;
ALTER TABLE LADS_SEGMENT ADD CONSTRAINT LADS_SEGMENT_TYPE_CK
    CHECK (TYPE IN ('FILE', 'QUERY', 'SUBTRACT', 'EVENT', 'CAMPAIGN_OUTCOME', 'AUDIENCE'));
ALTER TABLE LADS_SEGMENT DROP CONSTRAINT LADS_SEGMENT_SOURCE_CK;
ALTER TABLE LADS_SEGMENT ADD CONSTRAINT LADS_SEGMENT_SOURCE_CK
    CHECK (SOURCE IN ('OCS', 'DWH', 'FILE', 'SEGMENT', 'CAMPAIGN', 'EVENT', 'BCCS3'));
ALTER TABLE LADS_SEGMENT ADD COLUMN AUDIENCE_REQUEST JSONB;

COMMENT ON COLUMN LADS_SEGMENT.AUDIENCE_REQUEST IS 'Tệp AUDIENCE: request Audience API đã chuẩn hoá {tableName, selectedColumns, conditions}';
