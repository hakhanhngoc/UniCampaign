-- V25 (2026-12-21): gửi email cảnh báo chiến dịch cho người tạo và người duyệt (yêu cầu 21/12/2026, mục 4):
--   * chiến dịch có tin gửi lỗi → một thư tổng hợp, mỗi chiến dịch tối đa một thư mỗi FAILURE_INTERVAL_MIN phút;
--   * chiến dịch hết thời gian chạy (RUNNING / PAUSED → COMPLETED) → một thư báo kết thúc kèm kết quả gửi.
-- Thay quy tắc cũ "thông báo không gửi email" (SRS BR-23.4) theo yêu cầu mới; chuông trong ứng dụng giữ nguyên.

-- Máy chủ SMTP: đúng một dòng ID = 1, tạo khi Super Admin lưu lần đầu (chưa có dòng = chưa cấu hình, không seed).
-- PASSWORD_ENC mã hoá AES-GCM ở ứng dụng (SecretCipher, định dạng v1:…), không bao giờ trả ra API.
CREATE TABLE LADS_MAIL_SETTING (
    ID                   BIGINT        NOT NULL,
    HOST                 VARCHAR(255)  NOT NULL,
    PORT                 INTEGER       NOT NULL,
    SECURITY             VARCHAR(16)   NOT NULL,
    USERNAME             VARCHAR(255),
    PASSWORD_ENC         VARCHAR(1000),
    FROM_ADDRESS         VARCHAR(255)  NOT NULL,
    FROM_NAME            VARCHAR(100),
    APP_URL              VARCHAR(500),
    LANGUAGE             VARCHAR(8)    NOT NULL,
    TIMEOUT_SEC          INTEGER       NOT NULL,
    ENABLED              BOOLEAN       NOT NULL,
    ALERT_FAILURE        BOOLEAN       NOT NULL,
    ALERT_COMPLETED      BOOLEAN       NOT NULL,
    FAILURE_INTERVAL_MIN INTEGER       NOT NULL,
    TEST_AT              TIMESTAMPTZ,
    TEST_OK              BOOLEAN,
    TEST_CODE            VARCHAR(16),
    TEST_DETAIL          VARCHAR(500),
    TEST_LATENCY_MS      BIGINT,
    UPDATED_AT           TIMESTAMPTZ,
    UPDATED_BY           VARCHAR(64),
    CONSTRAINT LADS_MAIL_SETTING_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_MAIL_SETTING_ONE_CK CHECK (ID = 1)
);

COMMENT ON TABLE LADS_MAIL_SETTING IS 'Máy chủ SMTP gửi email cảnh báo chiến dịch — đúng 1 dòng ID = 1';
COMMENT ON COLUMN LADS_MAIL_SETTING.SECURITY IS 'NONE | STARTTLS | SSL';
COMMENT ON COLUMN LADS_MAIL_SETTING.USERNAME IS 'Trống = máy chủ không yêu cầu đăng nhập';
COMMENT ON COLUMN LADS_MAIL_SETTING.APP_URL IS 'Địa chỉ trang UniCampaign để chèn liên kết tới chiến dịch trong thư; trống = không chèn';
COMMENT ON COLUMN LADS_MAIL_SETTING.LANGUAGE IS 'Ngôn ngữ nội dung thư: VI | EN | LO';
COMMENT ON COLUMN LADS_MAIL_SETTING.FAILURE_INTERVAL_MIN IS 'Mỗi chiến dịch tối đa một thư báo lỗi trong khoảng này';

-- Hàng đợi + nhật ký thư: job gửi các dòng PENDING tới hạn; SENT / FAILED / SKIPPED là kết quả cuối.
-- Thư báo lỗi ghi khoảng thời gian đã tổng hợp (PERIOD_FROM, PERIOD_TO] để thư sau tính tiếp từ PERIOD_TO.
CREATE SEQUENCE LADS_MAIL_OUTBOX_SEQ START WITH 1 INCREMENT BY 1;

CREATE TABLE LADS_MAIL_OUTBOX (
    ID           BIGINT        NOT NULL PRIMARY KEY,
    KIND         VARCHAR(32)   NOT NULL,
    CAMPAIGN_ID  BIGINT,
    WORKSPACE_ID BIGINT,
    RECIPIENTS   TEXT,
    SUBJECT      VARCHAR(500)  NOT NULL,
    BODY         TEXT          NOT NULL,
    STATUS       VARCHAR(16)   NOT NULL,
    ATTEMPTS     INTEGER       NOT NULL DEFAULT 0,
    NEXT_AT      TIMESTAMPTZ   NOT NULL,
    LAST_ERROR   VARCHAR(500),
    PERIOD_FROM  TIMESTAMPTZ,
    PERIOD_TO    TIMESTAMPTZ,
    FAILED_COUNT BIGINT,
    CREATED_AT   TIMESTAMPTZ   NOT NULL,
    SENT_AT      TIMESTAMPTZ
);

CREATE INDEX LADS_MAIL_OUTBOX_DUE_IX ON LADS_MAIL_OUTBOX (NEXT_AT) WHERE STATUS = 'PENDING';
CREATE INDEX LADS_MAIL_OUTBOX_CAMPAIGN_IX ON LADS_MAIL_OUTBOX (CAMPAIGN_ID, KIND, CREATED_AT);
CREATE INDEX LADS_MAIL_OUTBOX_CREATED_IX ON LADS_MAIL_OUTBOX (CREATED_AT);

COMMENT ON TABLE LADS_MAIL_OUTBOX IS 'Hàng đợi và nhật ký email cảnh báo chiến dịch';
COMMENT ON COLUMN LADS_MAIL_OUTBOX.KIND IS 'CAMPAIGN_SEND_FAILED | CAMPAIGN_COMPLETED';
COMMENT ON COLUMN LADS_MAIL_OUTBOX.STATUS IS 'PENDING | SENT | FAILED | SKIPPED';
COMMENT ON COLUMN LADS_MAIL_OUTBOX.RECIPIENTS IS 'Địa chỉ người nhận, phân tách bằng dấu phẩy';

-- Tìm tin gửi lỗi mới theo thời điểm cập nhật (thư báo lỗi tổng hợp mỗi phút).
CREATE INDEX LADS_CAMPAIGN_SEND_FAILED_IX ON LADS_CAMPAIGN_SEND (UPDATED_AT) WHERE STATUS = 'FAILED';
