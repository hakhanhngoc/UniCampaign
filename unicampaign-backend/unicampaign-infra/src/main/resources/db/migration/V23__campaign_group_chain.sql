-- Nhóm chiến dịch & chuỗi chiến dịch kế thừa (đặc tả "Nhóm chiến dịch & Chuỗi chiến dịch kế thừa", 21/12/2026).
-- (A) Nhóm: thêm mô tả, xoá mềm (STATUS ACTIVE / DELETED), tên chuẩn hoá (trim, chữ thường, bỏ dấu tiếng Việt) để chống
--     trùng tên và tìm không dấu. Tên chỉ duy nhất giữa các nhóm ACTIVE của workspace (nhóm đã xoá không tính).
-- (B) Chuỗi: chiến dịch kế thừa trỏ về chiến dịch nguồn (PARENT_CAMPAIGN_ID) và chiến dịch gốc của chuỗi
--     (ROOT_CAMPAIGN_ID — gốc trỏ về chính nó, chiến dịch độc lập để NULL). Lịch tương đối của chiến dịch kế thừa nằm
--     trong JSON SCHEDULE (type AFTER_INTERVAL / FIXED_DAY_IN_PERIOD + relative), không cần cột mới.
-- NAME_FOLD của chiến dịch: tên đã chuẩn hoá như trên, để tìm "không phân biệt hoa thường và dấu" (BR-21). Ứng dụng
-- tự đặt lại mỗi lần lưu; ở đây chỉ điền cho dữ liệu cũ bằng translate() (khớp Texts.fold với chữ Việt dựng sẵn, không
-- cần extension unaccent).

-- 1. Nhóm chiến dịch ------------------------------------------------------------------------------------------------
ALTER TABLE LADS_CAMPAIGN_GROUP ADD COLUMN DESCRIPTION VARCHAR(500);
ALTER TABLE LADS_CAMPAIGN_GROUP ADD COLUMN STATUS VARCHAR(16) DEFAULT 'ACTIVE' NOT NULL;
ALTER TABLE LADS_CAMPAIGN_GROUP ADD COLUMN NAME_NORMALIZED VARCHAR(300);
ALTER TABLE LADS_CAMPAIGN_GROUP ADD COLUMN UPDATED_AT TIMESTAMPTZ;
ALTER TABLE LADS_CAMPAIGN_GROUP ADD COLUMN UPDATED_BY VARCHAR(64);
ALTER TABLE LADS_CAMPAIGN_GROUP ADD CONSTRAINT LADS_CAMP_GROUP_STATUS_CK CHECK (STATUS IN ('ACTIVE', 'DELETED'));

UPDATE LADS_CAMPAIGN_GROUP SET NAME_NORMALIZED = translate(lower(btrim(NAME)),
    'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđÀÁẠẢÃÂẦẤẬẨẪĂẰẮẶẲẴÈÉẸẺẼÊỀẾỆỂỄÌÍỊỈĨÒÓỌỎÕÔỒỐỘỔỖƠỜỚỢỞỠÙÚỤỦŨƯỪỨỰỬỮỲÝỴỶỸĐ',
    'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyydaaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd');
-- Tên cũ chỉ khác nhau ở dấu ("Tết" / "Tet") trùng nhau sau chuẩn hoá: thêm hậu tố id cho bản ghi sau để giữ được chỉ mục
-- duy nhất. Lần đổi tên kế tiếp ứng dụng tính lại NAME_NORMALIZED (khi đó mới báo trùng).
UPDATE LADS_CAMPAIGN_GROUP g SET NAME_NORMALIZED = g.NAME_NORMALIZED || ' #' || g.ID
FROM (SELECT ID, ROW_NUMBER() OVER (PARTITION BY WORKSPACE_ID, NAME_NORMALIZED ORDER BY ID) AS RN
      FROM LADS_CAMPAIGN_GROUP) d
WHERE d.ID = g.ID AND d.RN > 1;
ALTER TABLE LADS_CAMPAIGN_GROUP ALTER COLUMN NAME_NORMALIZED SET NOT NULL;

DROP INDEX LADS_CAMP_GROUP_NAME_UX;
CREATE UNIQUE INDEX LADS_CAMP_GROUP_NAME_UX ON LADS_CAMPAIGN_GROUP (WORKSPACE_ID, NAME_NORMALIZED) WHERE STATUS = 'ACTIVE';
CREATE INDEX LADS_CAMP_GROUP_LIST_IX ON LADS_CAMPAIGN_GROUP (WORKSPACE_ID, STATUS, CREATED_AT);

-- 2. Chiến dịch: tìm không dấu ---------------------------------------------------------------------------------------
ALTER TABLE LADS_CAMPAIGN ADD COLUMN NAME_FOLD VARCHAR(300);
UPDATE LADS_CAMPAIGN SET NAME_FOLD = translate(lower(NAME),
    'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđÀÁẠẢÃÂẦẤẬẨẪĂẰẮẶẲẴÈÉẸẺẼÊỀẾỆỂỄÌÍỊỈĨÒÓỌỎÕÔỒỐỘỔỖƠỜỚỢỞỠÙÚỤỦŨƯỪỨỰỬỮỲÝỴỶỸĐ',
    'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyydaaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd');
ALTER TABLE LADS_CAMPAIGN ALTER COLUMN NAME_FOLD SET NOT NULL;

-- 3. Chuỗi chiến dịch kế thừa -----------------------------------------------------------------------------------------
-- INHERIT_TYPE: đối tượng lấy từ lần chạy của nguồn — NOT_CONVERTED (chưa đạt mục tiêu), CONVERTED (đạt mục tiêu),
--   FAILED_DELIVERY (gửi WhatsApp lỗi). CHAIN_CONTROL chỉ có ở gốc: NORMAL / PAUSED / STOPPED (vận hành cả chuỗi).
-- APPROVAL_PACKAGE_ID: mã gói duyệt chuỗi hiện hành (mọi chiến dịch trong chuỗi cùng mã khi gửi duyệt).
-- NEEDS_REVIEW / NEEDS_REVIEW_REASONS: nhãn "Cần sửa" khi nguồn đổi làm chiến dịch phía sau không còn hợp lệ.
-- PACKAGE_UPDATED: nhãn "Đã cập nhật" cho chiến dịch vừa sửa rồi gửi lại cả gói khi chuỗi đang chờ duyệt.
ALTER TABLE LADS_CAMPAIGN ADD COLUMN PARENT_CAMPAIGN_ID BIGINT;
ALTER TABLE LADS_CAMPAIGN ADD COLUMN ROOT_CAMPAIGN_ID BIGINT;
ALTER TABLE LADS_CAMPAIGN ADD COLUMN INHERIT_TYPE VARCHAR(20);
ALTER TABLE LADS_CAMPAIGN ADD COLUMN CHAIN_CONTROL VARCHAR(10);
ALTER TABLE LADS_CAMPAIGN ADD COLUMN APPROVAL_PACKAGE_ID VARCHAR(40);
ALTER TABLE LADS_CAMPAIGN ADD COLUMN NEEDS_REVIEW BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE LADS_CAMPAIGN ADD COLUMN NEEDS_REVIEW_REASONS JSONB;
ALTER TABLE LADS_CAMPAIGN ADD COLUMN PACKAGE_UPDATED BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE LADS_CAMPAIGN ADD CONSTRAINT LADS_CAMPAIGN_PARENT_FK FOREIGN KEY (PARENT_CAMPAIGN_ID) REFERENCES LADS_CAMPAIGN (ID);
ALTER TABLE LADS_CAMPAIGN ADD CONSTRAINT LADS_CAMPAIGN_ROOT_FK FOREIGN KEY (ROOT_CAMPAIGN_ID) REFERENCES LADS_CAMPAIGN (ID);
ALTER TABLE LADS_CAMPAIGN ADD CONSTRAINT LADS_CAMPAIGN_INHERIT_CK
    CHECK (INHERIT_TYPE IS NULL OR INHERIT_TYPE IN ('NOT_CONVERTED', 'CONVERTED', 'FAILED_DELIVERY'));
ALTER TABLE LADS_CAMPAIGN ADD CONSTRAINT LADS_CAMPAIGN_CHAIN_CTL_CK
    CHECK (CHAIN_CONTROL IS NULL OR CHAIN_CONTROL IN ('NORMAL', 'PAUSED', 'STOPPED'));

CREATE INDEX LADS_CAMPAIGN_GROUP_IX ON LADS_CAMPAIGN (WORKSPACE_ID, GROUP_ID);
CREATE INDEX LADS_CAMPAIGN_PARENT_IX ON LADS_CAMPAIGN (PARENT_CAMPAIGN_ID);
CREATE INDEX LADS_CAMPAIGN_ROOT_IX ON LADS_CAMPAIGN (ROOT_CAMPAIGN_ID);
