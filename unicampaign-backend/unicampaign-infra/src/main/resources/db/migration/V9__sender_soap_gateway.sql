-- ============================================================================
-- V9 — Kết nối gateway SOAP sendMT cho đầu số (web service SMS gateway Unitel, …/Service.asmx):
--   GW_PROTOCOL thêm giá trị 'SOAP'; GW_URL = URL endpoint, GW_USERNAME / GW_PASSWORD_ENC = AuthHeader,
--   GW_SERVICE_ID (mới) = ServiceId gateway cấp.
--
-- Không sửa V7. Quy ước giữ như V1–V8: tiền tố LADS_, không quote tên, mỗi dòng một lệnh.
-- ============================================================================

ALTER TABLE LADS_SENDER_NUMBER DROP CONSTRAINT LADS_SENDER_PROTO_CK;
ALTER TABLE LADS_SENDER_NUMBER ADD CONSTRAINT LADS_SENDER_PROTO_CK CHECK (GW_PROTOCOL IS NULL OR GW_PROTOCOL IN ('SMPP', 'HTTP', 'SOAP'));
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN GW_SERVICE_ID VARCHAR(64);

COMMENT ON COLUMN LADS_SENDER_NUMBER.GW_SERVICE_ID IS 'UniCampaign — ServiceId của gateway SOAP sendMT (GW_PROTOCOL = SOAP)';
