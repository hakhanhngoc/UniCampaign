-- V11 (2026-12-09): kết nối CGGW (Charging Gateway — web service SOAP processCharging) để cộng / trừ tài khoản
-- thuê bao cho các hành động viễn thông (cộng tiền, khuyến mại, data, SMS, phút gọi…).
-- Đúng một dòng ID = 1, tạo khi Super Admin lưu cấu hình lần đầu — chưa có dòng = chưa cấu hình (không seed).
-- PASSWORD_ENC mã hoá AES-GCM ở ứng dụng (SecretCipher, định dạng v1:…), không bao giờ trả ra API.

CREATE TABLE LADS_CHARGING_GATEWAY (
    ID                  BIGINT        NOT NULL,
    URL                 VARCHAR(1000) NOT NULL,
    USERNAME            VARCHAR(128)  NOT NULL,
    PASSWORD_ENC        VARCHAR(1000) NOT NULL,
    PROVIDER_ID         VARCHAR(64)   NOT NULL,
    SERVICE_ID          VARCHAR(64)   NOT NULL,
    CMD                 VARCHAR(64)   NOT NULL,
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
    CONSTRAINT LADS_CHARGING_GATEWAY_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_CHARGING_GATEWAY_ONE_CK CHECK (ID = 1)
);

COMMENT ON TABLE LADS_CHARGING_GATEWAY IS 'Kết nối CGGW (SOAP processCharging) — đúng 1 dòng ID = 1';
COMMENT ON COLUMN LADS_CHARGING_GATEWAY.URL IS 'Địa chỉ web service CGGW (có thể kèm ?wsdl — khi gọi sẽ bỏ phần truy vấn)';
COMMENT ON COLUMN LADS_CHARGING_GATEWAY.PROVIDER_ID IS 'Phần tử providerid của processCharging';
COMMENT ON COLUMN LADS_CHARGING_GATEWAY.SERVICE_ID IS 'Phần tử serviceId của processCharging';
COMMENT ON COLUMN LADS_CHARGING_GATEWAY.CMD IS 'Lệnh CGGW, mặc định ModifyBalReturnAllBal';
COMMENT ON COLUMN LADS_CHARGING_GATEWAY.ENABLED IS 'Engine (đợt 3) chỉ gọi CGGW khi bật; cộng thử không cần bật';
