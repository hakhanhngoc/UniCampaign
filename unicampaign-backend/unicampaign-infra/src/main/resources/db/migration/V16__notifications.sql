-- V16 (2026-12-18): thông báo trên chuông (SRS UC-23, BR-23.1–23.4; yêu cầu bổ sung 18/12/2026 mục 14).
-- Mỗi dòng là một thông báo của một người nhận trong một workspace (BR-23.1). Lưu loại sự kiện + tham số (mã, tên chiến
-- dịch, người thao tác, lý do…) chứ không lưu câu chữ, để FE dựng tiêu đề / nội dung theo ngôn ngữ đang chọn; tên chiến
-- dịch được chụp lúc phát sinh nên đổi tên sau đó không làm đổi lịch sử. READ_AT NULL = chưa đọc. Không tự xoá (BR-23.3).
CREATE SEQUENCE LADS_NOTIFICATION_SEQ START WITH 1 INCREMENT BY 1;

CREATE TABLE LADS_NOTIFICATION (
    ID            BIGINT       NOT NULL,
    WORKSPACE_ID  BIGINT       NOT NULL,
    USER_ID       BIGINT       NOT NULL,
    TYPE          VARCHAR(40)  NOT NULL,
    CAMPAIGN_ID   BIGINT,
    PARAMS        JSONB        NOT NULL,
    CREATED_AT    TIMESTAMPTZ  NOT NULL,
    READ_AT       TIMESTAMPTZ,
    CONSTRAINT LADS_NOTIFICATION_PK PRIMARY KEY (ID)
);

-- Danh sách của một người trong một workspace, mới nhất trước
CREATE INDEX LADS_NOTIFICATION_USER_IX ON LADS_NOTIFICATION (USER_ID, WORKSPACE_ID, CREATED_AT DESC, ID DESC);
-- Đếm / đánh dấu chưa đọc
CREATE INDEX LADS_NOTIFICATION_UNREAD_IX ON LADS_NOTIFICATION (USER_ID, WORKSPACE_ID) WHERE READ_AT IS NULL;
