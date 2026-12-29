-- V38 (2026-12-29): kết nối USSD Push API (tài liệu "Đặc tả API USSD Push" v1.2 ngày 28/12/2026 — đội USSD Unitel).
-- Đúng một dòng ID = 1, tạo khi Super Admin lưu cấu hình lần đầu — chưa có dòng = chưa cấu hình (không seed).
-- Basic Auth: USERNAME + PASSWORD_ENC (AES-GCM ở ứng dụng, SecretCipher v1:…), không bao giờ trả ra API.
-- PERMISSIONS: quyền dò được ở lần kiểm tra kết nối gần nhất (danh sách cách nhau dấu phẩy: SCRIPT_VIEW, WEBSERVICE_VIEW).
-- Hành động chiến dịch USSD lưu programId của kịch bản trong TEMPLATE_ID của bảng hành động (không thêm cột).

CREATE TABLE LADS_USSD_GATEWAY (
    ID              BIGINT        NOT NULL,
    BASE_URL        VARCHAR(1000) NOT NULL,
    USERNAME        VARCHAR(128)  NOT NULL,
    PASSWORD_ENC    VARCHAR(1000) NOT NULL,
    TIMEOUT_SEC     INTEGER       NOT NULL,
    ENABLED         BOOLEAN       NOT NULL,
    PERMISSIONS     VARCHAR(200),
    TEST_AT         TIMESTAMPTZ,
    TEST_OK         BOOLEAN,
    TEST_CODE       VARCHAR(16),
    TEST_DETAIL     VARCHAR(500),
    TEST_LATENCY_MS BIGINT,
    UPDATED_AT      TIMESTAMPTZ,
    UPDATED_BY      VARCHAR(64),
    CONSTRAINT LADS_USSD_GATEWAY_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_USSD_GATEWAY_ONE_CK CHECK (ID = 1)
);

COMMENT ON TABLE LADS_USSD_GATEWAY IS 'Kết nối USSD Push API (Basic Auth) — đúng 1 dòng ID = 1';
COMMENT ON COLUMN LADS_USSD_GATEWAY.BASE_URL IS 'Địa chỉ gốc, gồm cả /ussd-push-api, không có / cuối (vd http://host:8081/ussd-push-api)';
COMMENT ON COLUMN LADS_USSD_GATEWAY.USERNAME IS 'Tài khoản Basic Auth do đội USSD cấp (phân biệt hoa thường)';
COMMENT ON COLUMN LADS_USSD_GATEWAY.TIMEOUT_SEC IS 'Thời gian chờ kết nối và phản hồi, giây (1..120)';
COMMENT ON COLUMN LADS_USSD_GATEWAY.ENABLED IS 'Bộ máy gửi tin chỉ push USSD khi bật';
COMMENT ON COLUMN LADS_USSD_GATEWAY.PERMISSIONS IS 'Quyền dò được ở lần kiểm tra gần nhất: SCRIPT_VIEW, WEBSERVICE_VIEW';
