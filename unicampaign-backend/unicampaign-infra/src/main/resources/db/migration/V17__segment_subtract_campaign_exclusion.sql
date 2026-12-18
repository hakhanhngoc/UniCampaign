-- V17 (2026-12-18): yêu cầu bổ sung 18/12/2026 mục 6.
-- (1) Tệp khách hàng "Phép trừ tệp (A − B)" (SRS UC-11 bước 2c–3d, trường 9, BR-11.4): TYPE = 'SUBTRACT', SOURCE = 'SEGMENT'.
--     Thành viên chụp một lần vào LADS_SEGMENT_MEMBER như tệp QUERY nên tệp mới độc lập với A và B. SUBTRACT_SOURCE ghi
--     id + tên tệp A và các tệp B lúc tạo: {"baseId", "baseName", "excludes": [{"id", "name"}]}.
-- (2) Chiến dịch loại trừ (SRS UC-06 trường 8, BR-06.11): danh sách id chiến dịch, có thể thuộc workspace khác. Engine đợt 3
--     loại thuê bao thuộc tập đối tượng của các chiến dịch này trước khi gửi.
ALTER TABLE LADS_SEGMENT DROP CONSTRAINT LADS_SEGMENT_TYPE_CK;
ALTER TABLE LADS_SEGMENT ADD CONSTRAINT LADS_SEGMENT_TYPE_CK
    CHECK (TYPE IN ('FILE', 'QUERY', 'SUBTRACT', 'EVENT', 'CAMPAIGN_OUTCOME'));
ALTER TABLE LADS_SEGMENT DROP CONSTRAINT LADS_SEGMENT_SOURCE_CK;
ALTER TABLE LADS_SEGMENT ADD CONSTRAINT LADS_SEGMENT_SOURCE_CK
    CHECK (SOURCE IN ('OCS', 'DWH', 'FILE', 'SEGMENT', 'CAMPAIGN', 'EVENT'));
ALTER TABLE LADS_SEGMENT ADD COLUMN SUBTRACT_SOURCE JSONB;

ALTER TABLE LADS_CAMPAIGN ADD COLUMN EXCLUDE_CAMPAIGN_IDS JSONB NOT NULL DEFAULT '[]'::jsonb;
