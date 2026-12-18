-- Đối chiếu bảng định nghĩa Datalake (18/12/2026): all_report_stl_new.status là STRING "trạng thái thuê bao (dùng cùng
-- act_status)", không phải số. V20 đặt INTEGER theo mẫu (toàn giá trị 2): một mã chữ trong dữ liệu thật sẽ làm hỏng cả
-- lần nạp ngày đó ("không đổi được … sang số"). Đổi sang chữ như ACT_STATUS; thuộc tính lọc STATUS là STRING.
-- ALTER trên bảng cha partition áp dụng xuống mọi bảng con theo ngày đã gắn.
ALTER TABLE LADS_SUBSCRIBER_SNAPSHOT ALTER COLUMN STATUS TYPE VARCHAR(16) USING STATUS::VARCHAR(16);
