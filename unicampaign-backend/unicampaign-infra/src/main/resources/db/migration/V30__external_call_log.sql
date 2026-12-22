-- V30 (2026-12-22): nhật ký gọi hệ thống ngoài (yêu cầu 22/12/2026 "thiết kế lại audit log").
-- Mỗi lần UniCampaign gọi SMS gateway (SOAP sendMT / SMPP bind), CGGW, U-Money, ADA WhatsApp, BCCS3, SMTP, VSA
-- ghi một dòng: request gửi đi và response nhận về NGUYÊN VĂN (không che mật khẩu / token — người dùng chọn).
--   * Thao tác tay (kiểm tra kết nối, gửi thử, cộng thử…): REQUEST_ID trùng LADS_AUDIT_LOG.REQUEST_ID của thao tác đó.
--   * Bộ máy (gửi tin chiến dịch, đồng bộ, cảnh báo…): SOURCE = ENGINE, không gắn với dòng audit nào.
-- Luôn ghi; chỉ hiện ra API / giao diện khi chạy với UNICAMPAIGN_AUDIT_MODE=DEV. Tự xoá sau
-- UNICAMPAIGN_EXTERNAL_LOG_RETENTION_DAYS ngày (mặc định 7).
CREATE SEQUENCE LADS_EXTERNAL_CALL_SEQ START WITH 1 INCREMENT BY 1;

CREATE TABLE LADS_EXTERNAL_CALL (
    ID                BIGINT        NOT NULL,
    SYSTEM            VARCHAR(32)   NOT NULL,
    OPERATION         VARCHAR(64)   NOT NULL,
    METHOD            VARCHAR(16),
    URL               TEXT,
    REQUEST_HEADERS   TEXT,
    REQUEST_BODY      TEXT,
    REQUEST_LENGTH    BIGINT,
    RESPONSE_STATUS   INTEGER,
    RESPONSE_HEADERS  TEXT,
    RESPONSE_BODY     TEXT,
    RESPONSE_LENGTH   BIGINT,
    ERROR             TEXT,
    DURATION_MS       BIGINT,
    STARTED_AT        TIMESTAMPTZ   NOT NULL,
    SOURCE            VARCHAR(16)   NOT NULL,
    REQUEST_ID        VARCHAR(64),
    ACTOR_ID          BIGINT,
    WORKSPACE_ID      BIGINT,
    CONSTRAINT LADS_EXTERNAL_CALL_PK PRIMARY KEY (ID)
);

CREATE INDEX LADS_EXTERNAL_CALL_STARTED_IX ON LADS_EXTERNAL_CALL (STARTED_AT);
CREATE INDEX LADS_EXTERNAL_CALL_REQUEST_IX ON LADS_EXTERNAL_CALL (REQUEST_ID) WHERE REQUEST_ID IS NOT NULL;

COMMENT ON TABLE LADS_EXTERNAL_CALL IS 'Nhật ký gọi hệ thống ngoài: request / response nguyên văn';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.SYSTEM IS 'SMS_SOAP | SMPP | SMS_HTTP | CGGW | UMONEY | ADA_WHATSAPP | BCCS3 | SMTP | VSA';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.OPERATION IS 'Tên lệnh: sendMT, processCharging, token, creditAccount, bind_transceiver…';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.REQUEST_HEADERS IS 'Header do UniCampaign đặt, mỗi dòng "Tên: giá trị" (Host / Content-Length / User-Agent do JDK tự thêm không có ở đây)';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.REQUEST_LENGTH IS 'Độ dài thật (ký tự) của REQUEST_BODY trước khi cắt; lớn hơn độ dài cột = đã bị cắt';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.RESPONSE_LENGTH IS 'Độ dài thật của response đã đọc (ký tự; stream BCCS3 tính bằng byte); lớn hơn độ dài RESPONSE_BODY = đã bị cắt';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.RESPONSE_STATUS IS 'Mã HTTP; null khi không phải HTTP hoặc không nhận được phản hồi';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.ERROR IS 'Lỗi mạng / ngoại lệ khi gọi (null = có phản hồi)';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.SOURCE IS 'USER = trong một request HTTP của người dùng; ENGINE = bộ máy chạy nền';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.REQUEST_ID IS 'X-Request-Id của request người dùng — nối với LADS_AUDIT_LOG.REQUEST_ID';
