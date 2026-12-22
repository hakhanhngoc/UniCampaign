-- V28 — Brand WhatsApp chuyển từ WhatsApp Cloud API (Meta) sang ADA WhatsApp Business API (người dùng chốt
-- 22/12/2026, theo "WABA API Collection Guide" v2.4 của ADA):
--   - đăng nhập POST {API_URL}/user/login {email, password} → token (hết hạn sau 24 giờ);
--   - gửi tin POST {API_URL}/message với Authorization: Bearer <token>, from = số WhatsApp doanh nghiệp đã đăng ký ở ADA.
-- Bỏ các cột Cloud API (Phone Number ID, access token, phiên bản Graph API) — kết nối cũ không dùng được với ADA nên
-- brand WhatsApp phải nhập lại kết nối. WABA ID giữ lại (API media / mẫu tin của ADA cần).

ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN WA_API_URL VARCHAR(500);
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN WA_EMAIL VARCHAR(254);
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN WA_PASSWORD_ENC VARCHAR(1000);
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN WA_FROM_NUMBER VARCHAR(20);

ALTER TABLE LADS_SENDER_NUMBER DROP COLUMN WA_PHONE_NUMBER_ID;
ALTER TABLE LADS_SENDER_NUMBER DROP COLUMN WA_ACCESS_TOKEN_ENC;
ALTER TABLE LADS_SENDER_NUMBER DROP COLUMN WA_API_VERSION;

-- kết quả kiểm tra kết nối cũ là của Cloud API, không còn đúng
UPDATE LADS_SENDER_NUMBER
   SET GW_TEST_AT = NULL, GW_TEST_OK = NULL, GW_TEST_CODE = NULL, GW_TEST_DETAIL = NULL, GW_TEST_LATENCY_MS = NULL
 WHERE CHANNEL = 'WHATSAPP';

COMMENT ON COLUMN LADS_SENDER_NUMBER.WA_API_URL IS 'ADA WhatsApp API: địa chỉ gốc (vd https://bizmsgapi.ada-asia.com/prod)';
COMMENT ON COLUMN LADS_SENDER_NUMBER.WA_EMAIL IS 'ADA WhatsApp API: email tài khoản đăng nhập ADA BMP';
COMMENT ON COLUMN LADS_SENDER_NUMBER.WA_PASSWORD_ENC IS 'ADA WhatsApp API: mật khẩu, mã hoá AES-GCM ở ứng dụng (SecretCipher)';
COMMENT ON COLUMN LADS_SENDER_NUMBER.WA_FROM_NUMBER IS 'ADA WhatsApp API: số WhatsApp doanh nghiệp đã đăng ký ở ADA (tham số from), dạng mã quốc gia';
COMMENT ON COLUMN LADS_SENDER_NUMBER.WA_BUSINESS_ACCOUNT_ID IS 'ADA WhatsApp API: WABA ID (API media / mẫu tin của ADA), không bắt buộc';
