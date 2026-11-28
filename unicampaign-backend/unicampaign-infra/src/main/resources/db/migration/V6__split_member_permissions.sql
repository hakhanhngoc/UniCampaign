-- ============================================================================
-- V6 — Tách quyền thêm thành viên khỏi đổi vai trò / gỡ thành viên (QA DEV-003, quyết định PO 28/11/2026)
--
--   MEMBER_ADD    (mới) : thêm thành viên — SRS 3.4.2 (Owner, Admin; Admin chỉ gán ADMIN/MEMBER — quy tắc OWNER_ONLY)
--   MEMBER_MANAGE (cũ)  : nay chỉ còn đổi vai trò / gỡ thành viên — SRS 3.4.3, 3.4.4 (chỉ Owner)
--   WORKSPACE_UPDATE    : sửa thông tin workspace — SRS 3.3.4 BR1 (chỉ Owner)
--
-- Ma trận mặc định sau V6: OWNER 13 quyền; ADMIN bỏ WORKSPACE_UPDATE + MEMBER_MANAGE, thêm MEMBER_ADD (10 quyền);
-- MEMBER không đổi. Ma trận vẫn do SUPER_ADMIN sửa được. Không sửa V2. Mỗi dòng một lệnh như V2.
-- ============================================================================

-- 1. Role nào đang có MEMBER_MANAGE thì được thêm MEMBER_ADD (không role nào mất quyền thêm đột ngột)
INSERT INTO LADS_ROLE_PERMISSION (ROLE_CODE, PERMISSION_CODE) SELECT ROLE_CODE, 'MEMBER_ADD' FROM LADS_ROLE_PERMISSION WHERE PERMISSION_CODE = 'MEMBER_MANAGE' ON CONFLICT DO NOTHING;

-- 2. Bảo đảm OWNER và ADMIN có MEMBER_ADD
INSERT INTO LADS_ROLE_PERMISSION (ROLE_CODE, PERMISSION_CODE) VALUES ('OWNER', 'MEMBER_ADD') ON CONFLICT DO NOTHING;
INSERT INTO LADS_ROLE_PERMISSION (ROLE_CODE, PERMISSION_CODE) VALUES ('ADMIN', 'MEMBER_ADD') ON CONFLICT DO NOTHING;

-- 3. ADMIN không còn sửa workspace / đổi vai trò / gỡ thành viên theo mặc định
DELETE FROM LADS_ROLE_PERMISSION WHERE ROLE_CODE = 'ADMIN' AND PERMISSION_CODE IN ('WORKSPACE_UPDATE', 'MEMBER_MANAGE');
