-- V24 (2026-12-21): kết nối ví điện tử U-Money (REST, OAuth2) để sau này cộng tiền thưởng vào ví thuê bao
-- (SRS UniCampaign Mục 6 dòng 5 — hành động "Cộng tiền ví U-Money" chưa có, cần PO chốt).
-- Đúng một dòng ID = 1, tạo khi Super Admin lưu cấu hình lần đầu — chưa có dòng = chưa cấu hình (không seed).
-- CLIENT_SECRET_ENC / PASSWORD_ENC mã hoá AES-GCM ở ứng dụng (SecretCipher, định dạng v1:…), không bao giờ trả ra API.

CREATE TABLE LADS_UMONEY_GATEWAY (
    ID                  BIGINT        NOT NULL,
    BASE_URL            VARCHAR(1000) NOT NULL,
    TOKEN_PATH          VARCHAR(200)  NOT NULL,
    CREDIT_PATH         VARCHAR(200)  NOT NULL,
    CLIENT_ID           VARCHAR(128)  NOT NULL,
    CLIENT_SECRET_ENC   VARCHAR(1000) NOT NULL,
    USERNAME            VARCHAR(128)  NOT NULL,
    PASSWORD_ENC        VARCHAR(1000) NOT NULL,
    MERCHANT_SERVICE    VARCHAR(64)   NOT NULL,
    CONNECT_TIMEOUT_SEC INTEGER       NOT NULL,
    READ_TIMEOUT_SEC    INTEGER       NOT NULL,
    ENABLED             BOOLEAN       NOT NULL,
    TEST_AT             TIMESTAMPTZ,
    TEST_OK             BOOLEAN,
    TEST_CODE           VARCHAR(16),
    TEST_DETAIL         VARCHAR(500),
    TEST_LATENCY_MS     BIGINT,
    UPDATED_AT          TIMESTAMPTZ,
    UPDATED_BY          VARCHAR(64),
    CONSTRAINT LADS_UMONEY_GATEWAY_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_UMONEY_GATEWAY_ONE_CK CHECK (ID = 1)
);

COMMENT ON TABLE LADS_UMONEY_GATEWAY IS 'Kết nối ví U-Money (REST, OAuth2 password grant) — đúng 1 dòng ID = 1';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.BASE_URL IS 'Địa chỉ gốc API U-Money, vd http://host:8087';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.TOKEN_PATH IS 'Đường dẫn lấy token (mặc định /ewallet/token)';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.CREDIT_PATH IS 'Đường dẫn cộng tiền vào ví (mặc định /api/v1.0/partner/creditAccount) — chưa gọi';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.CLIENT_ID IS 'OAuth2 client id (HTTP Basic khi lấy token)';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.USERNAME IS 'Tài khoản đối tác (grant_type=password)';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.MERCHANT_SERVICE IS 'merchantService gửi kèm khi cộng tiền (khoá param.merchantService của cấu hình mẫu)';
COMMENT ON COLUMN LADS_UMONEY_GATEWAY.ENABLED IS 'Bộ máy gửi tin chỉ gọi U-Money khi bật (chưa có hành động dùng tới)';
