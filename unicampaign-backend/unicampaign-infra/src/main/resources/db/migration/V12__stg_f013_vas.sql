-- V12 (2026-12-14): bảng staging đăng ký gói VAS, đồng bộ từ BI f013_vas_month_stream (luồng Kafka) qua màn hình
-- Đồng bộ dữ liệu (tiến trình đích lads_stg_f013). Điều kiện hành trình chiến dịch "Đăng ký gói VAS" (điều kiện gửi
-- từng bước, điều kiện đạt mục tiêu — EventAttribute.VAS_REGISTERED) đọc bảng này bằng EXISTS theo ISDN + VAS_SERVICE,
-- chỉ tính bản ghi có STA_DATETIME từ lúc thuê bao bắt đầu hành trình.
--
-- Câu SELECT nguồn phải đặt alias trùng tên cột (isdn, vas_service, description, sta_datetime, amount) và trả ISDN
-- cùng định dạng với LADS_SUBSCRIBER_PROFILE.ISDN. STA_DATETIME nhận chuỗi yyyyMMddHHmmss / yyyy-MM-dd HH:mm:ss, hiểu
-- theo múi giờ của BE (container đặt TZ=Asia/Vientiane). RUN_ID / SNAPSHOT_DATE là 2 cột meta của công cụ đồng bộ:
-- nên chạy APPEND_SNAPSHOT hằng ngày (chạy lại trong ngày không nhân đôi dữ liệu).
-- Không có khoá chính: luồng có thể lặp bản ghi, điều kiện chỉ hỏi "có tồn tại".

CREATE TABLE LADS_STG_F013 (
    ISDN          VARCHAR(20)   NOT NULL,
    VAS_SERVICE   VARCHAR(64)   NOT NULL,
    DESCRIPTION   VARCHAR(255),
    STA_DATETIME  TIMESTAMPTZ,
    AMOUNT        NUMERIC(14,2),
    RUN_ID        BIGINT,
    SNAPSHOT_DATE DATE
);

CREATE INDEX LADS_STG_F013_LOOKUP_IX ON LADS_STG_F013 (ISDN, VAS_SERVICE, STA_DATETIME);
CREATE INDEX LADS_STG_F013_SNAPSHOT_IX ON LADS_STG_F013 (SNAPSHOT_DATE);

COMMENT ON TABLE LADS_STG_F013 IS 'Đăng ký gói VAS đồng bộ từ BI f013_vas_month_stream — điều kiện hành trình "Đăng ký gói VAS"';
COMMENT ON COLUMN LADS_STG_F013.ISDN IS 'Số thuê bao, cùng định dạng LADS_SUBSCRIBER_PROFILE.ISDN';
COMMENT ON COLUMN LADS_STG_F013.VAS_SERVICE IS 'Mã gói (vd 10K6S, 10K3) — điều kiện so khớp đúng chữ hoa / thường';
COMMENT ON COLUMN LADS_STG_F013.DESCRIPTION IS 'Kênh / loại đăng ký (vd USSD_APP register, VAS3G_STL_RENEW register)';
COMMENT ON COLUMN LADS_STG_F013.STA_DATETIME IS 'Thời điểm đăng ký';
COMMENT ON COLUMN LADS_STG_F013.AMOUNT IS 'Số tiền (Kip)';
COMMENT ON COLUMN LADS_STG_F013.RUN_ID IS 'Lần chạy đồng bộ đã nạp dòng này (cột meta)';
COMMENT ON COLUMN LADS_STG_F013.SNAPSHOT_DATE IS 'Ngày chạy đồng bộ (cột meta, APPEND_SNAPSHOT)';
