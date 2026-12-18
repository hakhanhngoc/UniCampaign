-- V15 (2026-12-18): whitelist số nội bộ cho bắn tin thử chiến dịch (SRS UC-06 bước 12–13, BR-06.17, UC-21 tab Chính sách
-- gửi chung; yêu cầu bổ sung 18/12/2026 mục 8). Một danh sách chung toàn hệ thống do SUPER_ADMIN quản lý; bắn thử chỉ tới
-- số có trong danh sách và đang bật (ENABLED). ISDN lưu dạng đã chuẩn hoá 856… (IsdnNormalizer), duy nhất.
CREATE SEQUENCE LADS_TEST_WHITELIST_SEQ START WITH 1 INCREMENT BY 1;

CREATE TABLE LADS_TEST_WHITELIST (
    ID          BIGINT       NOT NULL,
    ISDN        VARCHAR(20)  NOT NULL,
    NOTE        VARCHAR(255),
    ENABLED     BOOLEAN      NOT NULL DEFAULT TRUE,
    CREATED_AT  TIMESTAMPTZ  NOT NULL,
    CREATED_BY  VARCHAR(64),
    UPDATED_AT  TIMESTAMPTZ,
    UPDATED_BY  VARCHAR(64),
    CONSTRAINT LADS_TEST_WHITELIST_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_TEST_WHITELIST_ISDN_UK UNIQUE (ISDN)
);
