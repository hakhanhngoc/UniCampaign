-- ============================================================================
-- V4 — Nhật ký ghi cả thao tác thất bại (QA DEV-001, SRS 3.1.8.1 BR "Thành công / Thất bại")
--
--   STATUS     : SUCCESS | FAILED. Bản ghi có trước migration mặc định SUCCESS (trước đây chỉ ghi khi thành công).
--   ERROR_CODE : statusCode mà client nhận (vd FORBIDDEN, UNAUTHORIZED, SELF_APPROVAL_FORBIDDEN); null khi SUCCESS.
--
-- Không sửa V1. Quy ước giữ như V1–V3: tiền tố LADS_, không quote tên.
-- ============================================================================

ALTER TABLE LADS_AUDIT_LOG ADD COLUMN STATUS VARCHAR(16) DEFAULT 'SUCCESS' NOT NULL;
ALTER TABLE LADS_AUDIT_LOG ADD COLUMN ERROR_CODE VARCHAR(64);
ALTER TABLE LADS_AUDIT_LOG ADD CONSTRAINT LADS_AUDIT_STATUS_CK CHECK (STATUS IN ('SUCCESS', 'FAILED'));
CREATE INDEX LADS_AUDIT_STATUS_CREATED_IX ON LADS_AUDIT_LOG (STATUS, CREATED_AT);
