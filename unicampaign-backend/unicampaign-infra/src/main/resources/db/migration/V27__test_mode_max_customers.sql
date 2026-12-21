-- V27 (2026-12-21): trần số khách hàng của chiến dịch Thử nghiệm thành cấu hình hệ thống (yêu cầu người dùng 21/12/2026:
-- "không fix cứng 1000 khách hàng, thêm ô để cấu hình số lượng khách hàng tối đa"). Super Admin sửa ở tab
-- "Chính sách gửi chung"; wizard đọc qua GET /settings/notification. Mặc định 1000 = trần gán cứng trước đây, nên hành vi
-- không đổi cho tới khi có người sửa. Chiến dịch đã lưu giữ TEST_LIMIT của mình; trần mới chỉ kiểm khi lưu lại.
ALTER TABLE LADS_NOTIFICATION_SETTING ADD COLUMN TEST_MODE_MAX_CUSTOMERS INTEGER NOT NULL DEFAULT 1000;
