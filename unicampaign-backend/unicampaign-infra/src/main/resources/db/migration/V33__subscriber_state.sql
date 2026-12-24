-- Trạng thái khách hàng theo số thuê bao (yêu cầu 24/12/2026: "1 bảng lưu trạng thái của 1 khách hàng, lấy số thuê bao
-- làm primary key, lưu số lượt chạy, đạt mục tiêu hay chưa, lịch sử chạy"). Job SubscriberStateJob cập nhật từ
-- LADS_CAMPAIGN_SEND (tin SENT) và điều kiện mục tiêu của chiến dịch; không ghi tay. Truy cập bằng JDBC (như
-- LADS_CAMPAIGN_SEND) vì có thể lên hàng triệu dòng.

-- Lịch sử chạy: một dòng mỗi thuê bao × lượt chạy của một chiến dịch. Chỉ thuê bao có ít nhất một tin SENT.
-- GOAL_STATUS: PENDING (đang trong cửa sổ ghi nhận) → CONVERTED (thoả điều kiện mục tiêu, giữ nguyên dù dữ liệu sau đổi)
-- hoặc NOT_CONVERTED (hết cửa sổ ghi nhận / chiến dịch kết thúc mà chưa thoả); UNMEASURABLE = mục tiêu không phải tự
-- động (AUTO_OCS) hoặc chưa có điều kiện.
-- RUN_NO: chiến dịch lặp hiện chỉ gửi một lần cho mỗi khách (P10) nên luôn 1, tới khi có khái niệm lần chạy theo kỳ.
-- BASELINE_MET: khách đã thoả điều kiện mục tiêu ngay lúc job ghi nhận lượt chạy (≤ 30 phút sau tin đầu tiên) — chưa dùng
-- để tính Đạt (chờ PO chốt, docs/tep_ke_thua_dat_chua_dat.md mục 1.1), lưu để báo cáo / kế thừa sau này.
CREATE SEQUENCE LADS_SUBSCRIBER_RUN_HISTORY_SEQ START WITH 1 INCREMENT BY 1;

-- Trạng thái hiện tại: một dòng mỗi số thuê bao đã từng nhận tin, tổng hợp lại từ LADS_SUBSCRIBER_RUN_HISTORY.
CREATE TABLE LADS_SUBSCRIBER_STATE (
    ISDN                VARCHAR(20)  NOT NULL PRIMARY KEY,
    RUN_COUNT           INTEGER      NOT NULL DEFAULT 0,
    CAMPAIGN_COUNT      INTEGER      NOT NULL DEFAULT 0,
    GOAL_MET_COUNT      INTEGER      NOT NULL DEFAULT 0,
    NO_RESPONSE_STREAK  INTEGER      NOT NULL DEFAULT 0,
    GOAL_STATUS         VARCHAR(16),
    LAST_CAMPAIGN_ID    BIGINT,
    FIRST_SENT_AT       TIMESTAMPTZ,
    LAST_SENT_AT        TIMESTAMPTZ,
    LAST_CONVERTED_AT   TIMESTAMPTZ,
    CREATED_AT          TIMESTAMPTZ  NOT NULL,
    UPDATED_AT          TIMESTAMPTZ  NOT NULL
);

CREATE TABLE LADS_SUBSCRIBER_RUN_HISTORY (
    ID             BIGINT       NOT NULL PRIMARY KEY,
    ISDN           VARCHAR(20)  NOT NULL REFERENCES LADS_SUBSCRIBER_STATE (ISDN) ON DELETE CASCADE,
    CAMPAIGN_ID    BIGINT       NOT NULL REFERENCES LADS_CAMPAIGN (ID) ON DELETE CASCADE,
    WORKSPACE_ID   BIGINT       NOT NULL,
    RUN_NO         INTEGER      NOT NULL DEFAULT 1,
    GROUP_KEY      VARCHAR(64),
    CHANNELS       VARCHAR(64),
    FIRST_SENT_AT  TIMESTAMPTZ  NOT NULL,
    LAST_SENT_AT   TIMESTAMPTZ  NOT NULL,
    SENT_COUNT     INTEGER      NOT NULL DEFAULT 0,
    FAILED_COUNT   INTEGER      NOT NULL DEFAULT 0,
    BASELINE_MET   BOOLEAN,
    GOAL_STATUS    VARCHAR(16)  NOT NULL,
    CONVERTED_AT   TIMESTAMPTZ,
    SNAPSHOT_DAY   DATE,
    EVALUATED_AT   TIMESTAMPTZ,
    CREATED_AT     TIMESTAMPTZ  NOT NULL,
    UPDATED_AT     TIMESTAMPTZ  NOT NULL
);

CREATE UNIQUE INDEX LADS_SUBSCRIBER_RUN_HISTORY_UX ON LADS_SUBSCRIBER_RUN_HISTORY (CAMPAIGN_ID, RUN_NO, ISDN);
CREATE INDEX LADS_SUBSCRIBER_RUN_HISTORY_ISDN_IX ON LADS_SUBSCRIBER_RUN_HISTORY (ISDN, FIRST_SENT_AT DESC);
CREATE INDEX LADS_SUBSCRIBER_RUN_HISTORY_STATUS_IX ON LADS_SUBSCRIBER_RUN_HISTORY (CAMPAIGN_ID, GOAL_STATUS);
CREATE INDEX LADS_SUBSCRIBER_RUN_HISTORY_UPD_IX ON LADS_SUBSCRIBER_RUN_HISTORY (UPDATED_AT);
