-- SOAP sendMT: SessionId và Status cấu hình được cho từng đầu số (V9 gửi cố định 0 / 1).
-- Lưu dạng chuỗi số — đi thẳng vào phần tử XML của request; BE chỉ nhận chữ số.
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN GW_SESSION_ID VARCHAR(20);
ALTER TABLE LADS_SENDER_NUMBER ADD COLUMN GW_MT_STATUS VARCHAR(10);

-- Đầu số SOAP có từ V9 giữ đúng giá trị đã gửi trước đây
UPDATE LADS_SENDER_NUMBER SET GW_SESSION_ID = '0', GW_MT_STATUS = '1' WHERE GW_PROTOCOL = 'SOAP';

COMMENT ON COLUMN LADS_SENDER_NUMBER.GW_SESSION_ID IS 'SOAP sendMT: SessionId (mặc định 0)';
COMMENT ON COLUMN LADS_SENDER_NUMBER.GW_MT_STATUS IS 'SOAP sendMT: Status (mặc định 1)';
