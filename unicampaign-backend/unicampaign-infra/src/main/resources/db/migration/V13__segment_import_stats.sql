-- V13 (2026-12-18): thống kê kết quả import của tệp FILE (yêu cầu bổ sung 18/12/2026, mục 16 — "trả thống kê kết quả
-- import (hợp lệ / trùng / lỗi) ra API & UI"). Số hợp lệ = TOTAL_USERS (đã có); thêm tổng số dòng có dữ liệu, số dòng
-- không phải số thuê bao hợp lệ và số dòng trùng (số hợp lệ đã có ở dòng trước). NULL = tệp QUERY hoặc tệp FILE
-- import trước V13 (không còn số liệu).
ALTER TABLE LADS_SEGMENT ADD COLUMN IMPORT_TOTAL_ROWS INTEGER;
ALTER TABLE LADS_SEGMENT ADD COLUMN IMPORT_INVALID_ROWS INTEGER;
ALTER TABLE LADS_SEGMENT ADD COLUMN IMPORT_DUPLICATE_ROWS INTEGER;
