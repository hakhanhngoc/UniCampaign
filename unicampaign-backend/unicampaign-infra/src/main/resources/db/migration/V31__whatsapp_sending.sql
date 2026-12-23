-- V31 — Gửi tin chiến dịch qua WhatsApp (ADA WhatsApp Business API, "WABA API Collection Guide" v2.4), 23/12/2026:
--   - bộ máy gửi tin template POST {API_URL}/message; ADA trả mã tin (data[0]) → lưu PROVIDER_MSG_ID;
--   - ADA báo trạng thái giao tin (sent / delivered / read / failed / accepted) qua webhook "MessageStatus" về
--     POST /api/v1/webhooks/ada/{WA_WEBHOOK_TOKEN} → DELIVERY_STATUS / DELIVERY_AT. STATUS vẫn là kết quả lúc gửi
--     (SENT = ADA đã nhận yêu cầu), không đổi theo webhook.

ALTER TABLE LADS_CAMPAIGN_SEND ADD COLUMN PROVIDER_MSG_ID VARCHAR(64);
ALTER TABLE LADS_CAMPAIGN_SEND ADD COLUMN DELIVERY_STATUS VARCHAR(16);
ALTER TABLE LADS_CAMPAIGN_SEND ADD COLUMN DELIVERY_AT TIMESTAMPTZ;

CREATE INDEX LADS_CAMPAIGN_SEND_PROVIDER_IX ON LADS_CAMPAIGN_SEND (PROVIDER_MSG_ID) WHERE PROVIDER_MSG_ID IS NOT NULL;

COMMENT ON COLUMN LADS_CAMPAIGN_SEND.PROVIDER_MSG_ID IS 'Mã tin nhà cung cấp trả khi nhận gửi (ADA WhatsApp: data[0] của POST /message)';
COMMENT ON COLUMN LADS_CAMPAIGN_SEND.DELIVERY_STATUS IS 'Trạng thái giao tin theo webhook: ACCEPTED | SENT | DELIVERED | READ | FAILED (chỉ tiến, FAILED là cuối)';
COMMENT ON COLUMN LADS_CAMPAIGN_SEND.DELIVERY_AT IS 'Lúc nhận webhook trạng thái giao tin gần nhất';

-- Mỗi brand WhatsApp một khoá bí mật trong đường dẫn webhook (ADA không ký webhook): sai khoá → 404
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN WA_WEBHOOK_TOKEN VARCHAR(64);
UPDATE LADS_SENDER_NUMBER
   SET WA_WEBHOOK_TOKEN = md5(random()::text || clock_timestamp()::text || ID::text)
 WHERE CHANNEL = 'WHATSAPP';
CREATE UNIQUE INDEX LADS_SENDER_NUMBER_WA_HOOK_UX ON LADS_SENDER_NUMBER (WA_WEBHOOK_TOKEN) WHERE WA_WEBHOOK_TOKEN IS NOT NULL;

COMMENT ON COLUMN LADS_SENDER_NUMBER.WA_WEBHOOK_TOKEN IS 'ADA WhatsApp: khoá trong URL webhook trạng thái giao tin (/api/v1/webhooks/ada/{token}), sinh khi tạo brand';
COMMENT ON COLUMN LADS_EXTERNAL_CALL.SOURCE IS 'USER = trong một request HTTP của người dùng; ENGINE = bộ máy chạy nền; INBOUND = hệ thống ngoài gọi vào (webhook)';
