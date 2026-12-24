-- Chạy lại chiến dịch (SRS UC-08 trường 7, BR-08.1, BR-08.8; yêu cầu bổ sung mục 11, 24/12/2026): từ chiến dịch Hoàn
-- thành / Đã huỷ có thuê bao gửi lỗi, hệ thống tạo tệp "Từ kết quả chiến dịch" chứa các thuê bao đó và một chiến dịch
-- Nháp mới kế thừa hành động, nội dung — phải gửi duyệt như chiến dịch thường. RERUN_OF_ID trỏ về chiến dịch gốc.
ALTER TABLE LADS_CAMPAIGN ADD COLUMN RERUN_OF_ID BIGINT REFERENCES LADS_CAMPAIGN (ID) ON DELETE SET NULL;
CREATE INDEX LADS_CAMPAIGN_RERUN_OF_IDX ON LADS_CAMPAIGN (RERUN_OF_ID) WHERE RERUN_OF_ID IS NOT NULL;
-- Đếm thuê bao gửi lỗi của chiến dịch (cờ "Chạy lại" trên danh sách, tạo tệp chạy lại).
CREATE INDEX LADS_CAMPAIGN_SEND_FAILED_ISDN_IX ON LADS_CAMPAIGN_SEND (CAMPAIGN_ID, ISDN) WHERE STATUS = 'FAILED';
