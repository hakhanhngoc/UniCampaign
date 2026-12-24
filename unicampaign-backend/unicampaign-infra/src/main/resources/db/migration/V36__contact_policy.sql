-- Quy tắc chống làm phiền khách hàng (SRS BR-06.15, BR-06.18, BR-21.6; yêu cầu bổ sung mục 9, 24/12/2026) và lọc thuê
-- bao khi import tệp (BR-11.7; mục 16a). Phần làm được khi chưa có tham số BSD chốt (SRS open issue #6): mọi ngưỡng để
-- trống = tắt, SUPER_ADMIN bật trong "Cài đặt gửi tin" → tab "Chống làm phiền".

-- Danh sách không gửi: Blacklist / VIP / nội bộ / doanh nghiệp / opt-out (nhập tay hoặc import file). Một số có thể
-- nằm ở nhiều loại.
CREATE SEQUENCE LADS_CONTACT_BLOCK_SEQ;
CREATE TABLE LADS_CONTACT_BLOCK (
  ID          BIGINT       NOT NULL DEFAULT nextval('LADS_CONTACT_BLOCK_SEQ'),
  ISDN        VARCHAR(20)  NOT NULL,
  BLOCK_TYPE  VARCHAR(16)  NOT NULL,
  NOTE        VARCHAR(500),
  CREATED_AT  TIMESTAMPTZ  NOT NULL DEFAULT now(),
  CREATED_BY  VARCHAR(64),
  CONSTRAINT LADS_CONTACT_BLOCK_PK PRIMARY KEY (ID),
  CONSTRAINT LADS_CONTACT_BLOCK_UK UNIQUE (ISDN, BLOCK_TYPE),
  CONSTRAINT LADS_CONTACT_BLOCK_TYPE_CK CHECK (BLOCK_TYPE IN ('BLACKLIST', 'VIP', 'INTERNAL', 'ENTERPRISE', 'OPT_OUT'))
);
COMMENT ON TABLE LADS_CONTACT_BLOCK IS 'Danh sách thuê bao không gửi tin chiến dịch (BR-06.18 lớp 1, 2)';
COMMENT ON COLUMN LADS_CONTACT_BLOCK.ISDN IS 'Số thuê bao đã chuẩn hoá 856XXXXXXXX';
COMMENT ON COLUMN LADS_CONTACT_BLOCK.BLOCK_TYPE IS 'BLACKLIST | VIP | INTERNAL | ENTERPRISE | OPT_OUT';

-- Ngưỡng chung, đúng 1 dòng ID = 1. NULL = tắt quy tắc đó.
CREATE TABLE LADS_CONTACT_POLICY (
  ID                  BIGINT       NOT NULL,
  FREQ_CAP_DAY        INTEGER,
  FREQ_CAP_WEEK       INTEGER,
  BLOCKED_ACT_STATUS  VARCHAR(200),
  UNITEL_PREFIXES     VARCHAR(500),
  UPDATED_AT          TIMESTAMPTZ,
  UPDATED_BY          VARCHAR(64),
  CONSTRAINT LADS_CONTACT_POLICY_PK PRIMARY KEY (ID),
  CONSTRAINT LADS_CONTACT_POLICY_ONE_CK CHECK (ID = 1)
);
COMMENT ON COLUMN LADS_CONTACT_POLICY.FREQ_CAP_DAY IS 'Số tin tối đa mỗi thuê bao nhận trong 1 ngày (giờ Lào), gộp mọi chiến dịch / workspace; NULL = tắt';
COMMENT ON COLUMN LADS_CONTACT_POLICY.FREQ_CAP_WEEK IS 'Số tin tối đa mỗi thuê bao nhận trong 1 tuần (thứ Hai – Chủ nhật, giờ Lào); NULL = tắt';
COMMENT ON COLUMN LADS_CONTACT_POLICY.BLOCKED_ACT_STATUS IS 'Mã ACT_STATUS (ảnh chụp thuê bao ngày mới nhất) coi là rời mạng / khoá 2 chiều, cách nhau dấu phẩy; NULL = tắt';
COMMENT ON COLUMN LADS_CONTACT_POLICY.UNITEL_PREFIXES IS 'Đầu số Unitel dạng 856…, cách nhau dấu phẩy; số không khớp đầu nào bị loại; NULL = tắt';
INSERT INTO LADS_CONTACT_POLICY (ID) VALUES (1);

-- Import tệp: số thuê bao hợp lệ nhưng bị loại vì không phải Unitel / rời mạng / khoá 2 chiều (BR-11.7 ý 3).
ALTER TABLE LADS_SEGMENT ADD COLUMN IMPORT_FILTERED_ROWS INTEGER;
COMMENT ON COLUMN LADS_SEGMENT.IMPORT_FILTERED_ROWS IS 'Số thuê bao bị loại khi import: không phải đầu số Unitel hoặc mã ACT_STATUS bị chặn';

-- Đếm tin đã gửi theo thuê bao cho Frequency Cap.
CREATE INDEX LADS_CAMPAIGN_SEND_ISDN_SENT_IX ON LADS_CAMPAIGN_SEND (ISDN, SENT_AT) WHERE STATUS = 'SENT';
