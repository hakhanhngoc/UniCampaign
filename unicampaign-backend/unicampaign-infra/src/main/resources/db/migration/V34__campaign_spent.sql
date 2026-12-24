-- Chi phí thực tế (Đã chi) của chiến dịch và tự dừng khi chạm Ngân sách tối đa (SRS mục 1.3.2 chỉ số 10 / 16,
-- BR-06.16, mục 2.4.3; yêu cầu bổ sung mục 7(2), chốt 24/12/2026).
--
-- Mỗi tin đã đẩy tới gateway ghi lại đơn giá và số tin SMS ghép tại lúc gửi (theo Bảng giá đang áp dụng lúc đó), để
-- đối soát không đổi khi bảng giá thay. COST = chi phí tính vào Đã chi:
--   * gửi thành công → đơn giá × số tin SMS ghép;
--   * lỗi sau khi hết số lần gửi lại → 0 nếu bật Hoàn tài nguyên (mặc định), ngược lại như gửi thành công;
--   * NULL = chưa đẩy tới gateway (đang chờ, bị bỏ qua, lỗi trước khi gửi) — không phát sinh chi phí.
-- Đã chi của chiến dịch = SUM(COST).
ALTER TABLE LADS_CAMPAIGN_SEND ADD COLUMN UNIT_PRICE NUMERIC(19, 4);
ALTER TABLE LADS_CAMPAIGN_SEND ADD COLUMN SMS_PARTS INTEGER;
ALTER TABLE LADS_CAMPAIGN_SEND ADD COLUMN COST NUMERIC(19, 4);
