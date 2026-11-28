-- ============================================================================
-- V5 — Chiến dịch: giới hạn số KH chạy thử + template sự kiện (QA DEV-005, DEV-006)
--
--   TEST_LIMIT     : SRS 3.2.1.3.1 / 3.2.1.4.1 — chỉ khi MODE = 'TEST' (app kiểm 1..1000), OFFICIAL để NULL.
--                    Chiến dịch TEST có trước migration nhận 1000 (= trần cũ gán cứng) nên hành vi không đổi.
--   EVENT_TEMPLATE : SRS 3.2.1.6.1 — chỉ khi TYPE = 'EVENT'. Không CHECK để danh mục mở rộng (đợt 3).
--                    FE cũ lưu template vào DESCRIPTION dạng 'EVT:<mã>' → chuyển sang cột mới, DESCRIPTION = NULL.
--
-- Không sửa V3. Quy ước giữ như V1–V3: tiền tố LADS_, không quote tên.
-- ============================================================================

ALTER TABLE LADS_CAMPAIGN ADD COLUMN TEST_LIMIT INTEGER;
UPDATE LADS_CAMPAIGN SET TEST_LIMIT = 1000 WHERE MODE = 'TEST';

ALTER TABLE LADS_CAMPAIGN ADD COLUMN EVENT_TEMPLATE VARCHAR(64);
UPDATE LADS_CAMPAIGN SET EVENT_TEMPLATE = SUBSTRING(DESCRIPTION FROM 5), DESCRIPTION = NULL WHERE TYPE = 'EVENT' AND DESCRIPTION LIKE 'EVT:%';
