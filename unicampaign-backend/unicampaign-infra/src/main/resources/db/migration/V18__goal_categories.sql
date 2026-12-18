-- V18 (2026-12-18): danh mục "Mục tiêu chuẩn" của chiến dịch (SRS UC-21 tab Chính sách gửi chung, UC-06 bước 10 / trường 15,
-- UC-04 trường 15, BR-04.5; yêu cầu bổ sung 18/12/2026 mục 10). Một danh mục chung toàn hệ thống do SUPER_ADMIN quản lý:
-- thêm / sửa / bật-tắt, không xoá (chiến dịch đã gắn vẫn giữ id). Chiến dịch lưu id danh mục trong GOAL (JSONB) là
-- "categoryId", nên không thêm cột vào LADS_CAMPAIGN.
-- CODE: mã ổn định cho engine / BI đợt 3 nhận biết mục tiêu (vd BR-04.5 "chiến dịch gắn mục tiêu Nâng cấp gói"), chữ in hoa,
-- không đổi sau khi tạo. NAME: tên hiển thị như SA nhập (một chuỗi, không dịch), duy nhất không phân biệt hoa thường.
CREATE SEQUENCE LADS_GOAL_CATEGORY_SEQ START WITH 1 INCREMENT BY 1;

CREATE TABLE LADS_GOAL_CATEGORY (
    ID          BIGINT       NOT NULL,
    CODE        VARCHAR(32)  NOT NULL,
    NAME        VARCHAR(100) NOT NULL,
    DESCRIPTION VARCHAR(500),
    ENABLED     BOOLEAN      NOT NULL DEFAULT TRUE,
    CREATED_AT  TIMESTAMPTZ  NOT NULL,
    CREATED_BY  VARCHAR(64),
    UPDATED_AT  TIMESTAMPTZ,
    UPDATED_BY  VARCHAR(64),
    CONSTRAINT LADS_GOAL_CATEGORY_PK PRIMARY KEY (ID),
    CONSTRAINT LADS_GOAL_CATEGORY_CODE_UK UNIQUE (CODE)
);

CREATE UNIQUE INDEX LADS_GOAL_CATEGORY_NAME_UX ON LADS_GOAL_CATEGORY (LOWER(NAME));

-- 4 danh mục mặc định theo SRS (UC-04 trường 15, UC-06 trường 15).
INSERT INTO LADS_GOAL_CATEGORY (ID, CODE, NAME, DESCRIPTION, ENABLED, CREATED_AT, CREATED_BY)
VALUES (nextval('LADS_GOAL_CATEGORY_SEQ'), 'REACTIVATION', 'Kích hoạt lại',
        'Thuê bao ngưng hoạt động từ 30 ngày trở lên kích hoạt lại thành công', TRUE, now(), 'system');
INSERT INTO LADS_GOAL_CATEGORY (ID, CODE, NAME, DESCRIPTION, ENABLED, CREATED_AT, CREATED_BY)
VALUES (nextval('LADS_GOAL_CATEGORY_SEQ'), 'PACKAGE_UPGRADE', 'Nâng cấp gói',
        'Đăng ký gói thành công trong cửa sổ ghi nhận', TRUE, now(), 'system');
INSERT INTO LADS_GOAL_CATEGORY (ID, CODE, NAME, DESCRIPTION, ENABLED, CREATED_AT, CREATED_BY)
VALUES (nextval('LADS_GOAL_CATEGORY_SEQ'), 'APP_NEW_USER', 'Người dùng app mới',
        'Sự kiện kích hoạt app lần đầu', TRUE, now(), 'system');
INSERT INTO LADS_GOAL_CATEGORY (ID, CODE, NAME, DESCRIPTION, ENABLED, CREATED_AT, CREATED_BY)
VALUES (nextval('LADS_GOAL_CATEGORY_SEQ'), 'REVENUE_ARPU', 'Tăng doanh thu/ARPU',
        'Doanh thu / ARPU tăng thêm theo cước gốc', TRUE, now(), 'system');
