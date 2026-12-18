-- ============================================================================
-- V14 — 16 quyền theo SRS UniCampaign UC-20 / BR-20.3 (18/12/2026)
--
--   SEGMENT_VIEW    (mới): xem tệp khách hàng — trước dùng chung CAMPAIGN_VIEW
--   CAMPAIGN_CANCEL (mới): huỷ chiến dịch      — trước dùng chung CAMPAIGN_UPDATE
--   AUDIT_VIEW      (mới): xem nhật ký         — trước dùng chung REPORT_VIEW
--
-- Ma trận mặc định theo SRS: OWNER 16, ADMIN 13, MEMBER 8.
--   SEGMENT_VIEW: OWNER, ADMIN, MEMBER · CAMPAIGN_CANCEL: OWNER, ADMIN · AUDIT_VIEW: OWNER, ADMIN
--
-- Ma trận do SUPER_ADMIN sửa được, nên không cấp thêm quyền cho role đã bị bỏ quyền cũ: role chỉ nhận quyền
-- mới khi (1) thuộc bộ mặc định của SRS và (2) đang có quyền cũ từng mở chức năng đó. Hệ quả có chủ đích:
-- MEMBER mặc định không còn huỷ chiến dịch và không còn xem nhật ký (SRS). Không sửa V2 / V6.
-- ============================================================================

INSERT INTO LADS_ROLE_PERMISSION (ROLE_CODE, PERMISSION_CODE)
SELECT ROLE_CODE, 'SEGMENT_VIEW' FROM LADS_ROLE_PERMISSION
WHERE PERMISSION_CODE = 'CAMPAIGN_VIEW' AND ROLE_CODE IN ('OWNER', 'ADMIN', 'MEMBER')
ON CONFLICT DO NOTHING;

INSERT INTO LADS_ROLE_PERMISSION (ROLE_CODE, PERMISSION_CODE)
SELECT ROLE_CODE, 'CAMPAIGN_CANCEL' FROM LADS_ROLE_PERMISSION
WHERE PERMISSION_CODE = 'CAMPAIGN_UPDATE' AND ROLE_CODE IN ('OWNER', 'ADMIN')
ON CONFLICT DO NOTHING;

INSERT INTO LADS_ROLE_PERMISSION (ROLE_CODE, PERMISSION_CODE)
SELECT ROLE_CODE, 'AUDIT_VIEW' FROM LADS_ROLE_PERMISSION
WHERE PERMISSION_CODE = 'REPORT_VIEW' AND ROLE_CODE IN ('OWNER', 'ADMIN')
ON CONFLICT DO NOTHING;
