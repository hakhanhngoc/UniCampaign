# Tệp khách hàng kế thừa: Đạt / Chưa đạt mục tiêu — định nghĩa dữ liệu

Tài liệu này ghép quy tắc nghiệp vụ của đặc tả "Nhóm chiến dịch & Chuỗi chiến dịch kế thừa (trigger tự động)" (mục 6, 8, 14; docx ở gốc repo, gitignored) vào dữ liệu thật của UniCampaign.

Đặc tả viết theo hạ tầng LaoAds cũ (`campaign_run`, `campaign_delivery_event`, TargetSnapshot trên ClickHouse, "bản chụp OCS 02:00"). UniCampaign không có những thứ đó: dưới đây là chúng tương ứng với gì, và cái gì phải thêm.

Trạng thái: **chưa làm** (bộ máy chạy chuỗi là P11 trong `tinh_nang_bo_sung.md`). Các chỗ ghi **[PO]** là đề xuất, cần PO chốt trước khi code (danh sách ở mục 6).

## 1. Mục tiêu đo bằng gì

- Chỉ chiến dịch có mục tiêu **AUTO_OCS** mới làm nguồn được (IN-02). Mục tiêu tải file Excel (MANUAL_FILE) hoặc không đo (NONE) không xác định được Đạt / Chưa đạt.
- Định nghĩa mục tiêu = `goal.conditions` của **chiến dịch gốc**, dùng chung cho cả chuỗi (GO-01). Đó là danh sách tối đa 20 `SegmentCondition`, AND ưu tiên hơn OR, không có ngoặc: cùng cú pháp với điều kiện gửi.
- Gốc AUTO_OCS mà `goal.conditions` rỗng thì không đo được. **[PO]** Đề xuất: chặn lúc gửi duyệt chuỗi (lỗi ở bước 5 của gốc), không cho tới lúc chạy mới phát hiện.

Một điều kiện thuộc một trong hai loại, và hai loại đo khác nhau:

| Loại | Ví dụ | Dữ liệu | "Có chuyển đổi" nghĩa là |
|---|---|---|---|
| **Sự kiện** (`EventAttribute`) | `vas_registered = GOI_X` | Bảng `lads_stg_*`. Hiện chỉ có `lads_stg_f013` (đăng ký gói VAS, cột thời gian `sta_datetime`), đồng bộ từ BI `f013_vas_month_stream`, giữ lịch sử theo `snapshot_date` (APPEND_SNAPSHOT) | Có bản ghi của thuê bao, khớp giá trị, với thời điểm trong khoảng **[mốc gửi của khách, mốc dữ liệu lúc chốt)** |
| **Thuộc tính trạng thái** (`SegmentAttribute`) | `balance > 10000`, `data_package = X` | `lads_subscriber_snapshot`, ngày mới nhất trong `LADS_SUBSCRIBER_SNAPSHOT_DAY` | Đề xuất **[PO]**: thoả ở ngày dữ liệu mới nhất **và không thoả lúc gửi** (xem mục 1.1) |

Mỗi điều kiện được đánh giá theo loại của nó rồi ghép AND/OR như trên màn hình.

### 1.1. Vì sao thuộc tính trạng thái cần "mốc lúc gửi"

Thuộc tính trạng thái chỉ cho biết khách đang ở trạng thái nào, không cho biết trạng thái đó có từ khi nào. Ví dụ, khách đã có gói X từ trước khi nhận tin, nếu chỉ xét ngày mới nhất thì vẫn bị tính là "Đạt", nên sẽ không được gửi tiếp dù chưa hề chuyển đổi.

Đề xuất:
- Lúc lần chạy nguồn chốt tệp, lưu kết quả "đã thoả mục tiêu chưa" của từng khách vào cột `BASELINE_MET` (mục 3).
- Khi chốt tệp kế thừa, chỉ tính Đạt nếu ngày mới nhất thoả mà `BASELINE_MET = false`.

Phải lưu ngay lúc gửi vì ảnh chụp thuê bao chỉ giữ `UNICAMPAIGN_SUBSCRIBER_RETENTION_DAYS` = **7 ngày**. Chuỗi theo tháng (FIXED_DAY_IN_PERIOD) hoặc AFTER_INTERVAL > 7 ngày sẽ không còn ảnh chụp ngày gửi để so sánh.

### 1.2. "Bản chụp OCS 02:00" trong UniCampaign

UniCampaign không có giờ chụp cố định: dữ liệu vào theo lịch của tiến trình đồng bộ (`/admin/sync`, cron giờ Lào) hoặc import tay. **Mốc dữ liệu** (`dataAsOf`) của một lần chốt tệp được định nghĩa là:

- Ảnh chụp thuê bao: ngày mới nhất trong `LADS_SUBSCRIBER_SNAPSHOT_DAY` (ngày D = dữ liệu cuối ngày D).
- Bảng sự kiện: thời điểm kết thúc của lần đồng bộ **SUCCESS** gần nhất của tiến trình nạp bảng đó (`LADS_SYNC_RUN_HISTORY`).
- `dataAsOf` = mốc **cũ nhất** trong các nguồn mà điều kiện mục tiêu dùng tới.

Điều kiện chốt IN-11(b) ("đã có bản chụp sau khi nguồn gửi xong") trở thành: `dataAsOf` > thời điểm nguồn gửi xong. **[PO]** Đề xuất này thay giờ 02:00 cố định bằng "lần nạp dữ liệu đầu tiên sau khi nguồn gửi xong".

## 2. Thế nào là Đạt / Chưa đạt / Gửi lỗi

Tính trên **lần chạy tương ứng của nguồn** trong cùng kỳ (IN-14), không cộng dồn các lần trước.

**Tập nền** = khách có ít nhất một tin **SENT** trong lần chạy nguồn: dòng `LADS_CAMPAIGN_SEND.STATUS = 'SENT'`.
- SENT nghĩa là gateway nhận tin (`sendMTResult = 0`), theo quyết định PO 21/12/2026 (bfff84d).
- UniCampaign chưa có báo nhận (DLR), nên không có trạng thái UNRESOLVED như đặc tả. Với SMS, "gửi xong" không phải chờ 45 phút.

Không vào tập nền:
- Nhóm đối chứng: không có dòng gửi. **[PO]** Đề xuất: đối chứng không được kế thừa, vì kế thừa sẽ làm hỏng phép đo Uplift của nguồn.
- Khách chỉ có dòng `SKIPPED` (ngoài whitelist, chiến dịch loại trừ, chiến dịch đã dừng…) hoặc chỉ có dòng `FAILED`.

**Mốc gửi của khách** = `MIN(SENT_AT)` của khách trong lần chạy nguồn, tức tin đầu tiên tới được khách. **[PO]** Kịch bản nhiều bước tuần tự có thể gửi bước sau vài ngày sau bước đầu. Đề xuất tính từ tin đầu tiên, vì đó là lúc chiến dịch bắt đầu tác động.

| Đối tượng | Định nghĩa trên dữ liệu UniCampaign |
|---|---|
| **Đạt mục tiêu** (CONVERTED) | Tập nền ∩ có chuyển đổi theo mục 1 trong [mốc gửi, `dataAsOf`). **Không** giới hạn bởi cửa sổ ghi nhận (`attributionWindowDays`) của nguồn (GO-02). |
| **Chưa đạt mục tiêu** (NOT_CONVERTED) | Tập nền − Đạt. Khách không còn trong ảnh chụp mới nhất (rời mạng…) thì điều kiện trạng thái là sai, nên rơi vào Chưa đạt. Bộ lọc của bước dựng tệp sẽ loại sau, nếu có. |
| **Gửi WhatsApp lỗi** (FAILED_DELIVERY) | Khách có dòng `CHANNEL = 'WHATSAPP'` mà dòng cuối là `FAILED`; chỉ cần nguồn gửi xong (IN-12), không chờ dữ liệu. **Hiện chưa dùng được:** bộ máy gửi mới gửi SMS, chưa có tin WhatsApp nào. **[PO]** Có cần thêm "Gửi SMS lỗi" không? Đó là kênh duy nhất đang gửi. |

Ba tập không giao nhau trên cùng một lần chạy nguồn, vì Gửi lỗi xét dòng FAILED còn tập nền xét dòng SENT. Riêng khách SMS thành công mà WhatsApp lỗi thì vào cả Chưa đạt / Đạt lẫn Gửi lỗi. **[PO]** Đặc tả nói "ba nhóm không trùng nhau", nhưng không nói trường hợp này. Đề xuất: cho phép trùng, vì mỗi chiến dịch kế thừa chỉ chọn một đối tượng.

Sau khi có tập theo đối tượng, bước dựng tệp áp các bộ lọc của chiến dịch kế thừa (đặc tả mục 6.4):
- khách đã đạt mục tiêu của chính chiến dịch này ở lần chạy trước (`stopOnGoal`);
- `maxNoResponse`;
- chiến dịch loại trừ (BR-06.11, đã có);
- whitelist khi `UNICAMPAIGN_DISPATCH_MODE = WHITELIST`;
- `testLimit` cho Thử nghiệm, tính cho từng lần chạy.

Danh sách chặn / huỷ nhận tin (suppression) **chưa có** trong UniCampaign. Tệp rỗng sau lọc: lần chạy SKIPPED `EMPTY_AUDIENCE` (EX-06).

## 3. Danh sách lưu vào đâu

Hiện `LADS_CAMPAIGN_SEND` là một dòng cho mỗi chiến dịch × hành động × số, unique `(CAMPAIGN_ID, ACTION_ID, ISDN)`. Chưa có khái niệm "lần chạy": chiến dịch lặp chỉ gửi một lần cho mỗi khách (P10). Chuỗi cần lần chạy theo kỳ, nên phải thêm (số Flyway lấy lúc code):

**`LADS_CAMPAIGN_RUN`** — một dòng mỗi lần chạy, cho mọi chiến dịch, cả gốc lẫn độc lập.

| Cột | Ý nghĩa |
|---|---|
| `ID`, `CAMPAIGN_ID`, `WORKSPACE_ID` | |
| `PERIOD_KEY`, `PERIOD_START_AT` | Kỳ = ID lần chạy gốc mở kỳ (đặc tả 14.2) |
| `SOURCE_RUN_ID` | Lần chạy nguồn dùng để lấy tệp. Null với gốc / độc lập |
| `STATUS` | `WAITING_SOURCE` · `PLANNED` · `SENDING` · `SENT` (gửi xong) · `COMPLETED` (hết ghi nhận) · `SKIPPED` |
| `SKIP_REASON` | Theo đặc tả 14.2 (`SOURCE_TIMEOUT`, `EMPTY_AUDIENCE`, `CHAIN_PAUSED`…) |
| `DUE_AT`, `SENT_DONE_AT` | Giờ chạy dự kiến; lúc không còn dòng PENDING / SENDING = "gửi xong" (IN-13) |
| `DATA_AS_OF`, `SNAPSHOT_DAY` | Mốc dữ liệu dùng khi chốt tệp (thay `ocsSnapshotAt`) |
| `AUDIENCE_COUNT`, `AUDIENCE_LOCKED_AT` | Số khách và lúc chốt tệp |

`LADS_CAMPAIGN_SEND` thêm `RUN_ID`, và unique đổi thành `(RUN_ID, ACTION_ID, ISDN)`. Thay đổi này đồng thời giải quyết P10: chiến dịch lặp gửi mỗi kỳ.

**`LADS_CAMPAIGN_RUN_AUDIENCE`** — tệp đã chốt của mỗi lần chạy (thay TargetSnapshot), một dòng mỗi khách:

| Cột | Ý nghĩa |
|---|---|
| `RUN_ID`, `ISDN` | PK |
| `GROUP_ID` | Nhóm A/B / đối chứng sau khi chia (đối chứng cũng lưu, để đo Uplift) |
| `INHERIT_FROM` | Đối tượng kế thừa đã đưa khách vào (CONVERTED / NOT_CONVERTED / FAILED_DELIVERY). Null với gốc |
| `BASELINE_MET` | Khách đã thoả mục tiêu của chuỗi lúc chốt tệp chưa (mục 1.1). Lần chạy sau dùng cột này làm mốc so sánh |
| `EXCLUDED_REASON` | Null = được gửi. Có giá trị = bị lọc ở bước dựng tệp (stopOnGoal, loại trừ, whitelist…), giữ lại để giải thích số liệu |

Không dùng chính `LADS_CAMPAIGN_SEND` làm tệp, vì bảng đó không có khách đối chứng, khách bị lọc và mốc `BASELINE_MET`. Bảng này cũng là nguồn cho:
- cột "Tệp khách hàng = số khách lần chạy gần nhất" ở Chi tiết nhóm;
- tính năng "Trích xuất khách hàng" (GO-07).

**Đã có từ 2026-12-24 (V33, contract §31):** `LADS_SUBSCRIBER_STATE` (khoá = số thuê bao) và `LADS_SUBSCRIBER_RUN_HISTORY` (số × lượt chạy: trạng thái mục tiêu PENDING / CONVERTED / NOT_CONVERTED / UNMEASURABLE, `BASELINE_MET`, `CONVERTED_AT`), do job ghi mỗi 30 phút. Khi có `LADS_CAMPAIGN_RUN`, `RUN_NO` của bảng lịch sử sẽ thành lần chạy thật; `BASELINE_MET` ở đó là bản đầu của cột cùng tên đề xuất dưới đây.

**Ghi nhận chuyển đổi cho báo cáo** (GO-03…GO-06, tách khỏi kế thừa): bảng `LADS_CAMPAIGN_CONVERSION (RUN_ID, ISDN, CONVERTED_AT, DATA_DAY)`. Mỗi lần có dữ liệu mới, job cộng thêm khách chuyển đổi, cho tới hết `attributionWindowDays`. Kế thừa **không** đọc bảng này: Đạt khi chốt tệp được tính lại tới `dataAsOf`, không giới hạn cửa sổ ghi nhận. Vì vậy số Đạt dùng cho kế thừa có thể lớn hơn số chuyển đổi trên báo cáo của nguồn, như đặc tả đã chấp nhận.

## 4. Thời điểm chốt tệp

1. Đến giờ chạy của chiến dịch kế thừa trong kỳ, bộ lập lịch tạo `LADS_CAMPAIGN_RUN` ở `WAITING_SOURCE`.
2. Kiểm tra lại định kỳ (đề xuất 15 phút) cho tới khi đủ điều kiện:
   - (a) lần chạy nguồn cùng kỳ đã `SENT`;
   - (b) với Đạt / Chưa đạt: `dataAsOf` > `SENT_DONE_AT` của nguồn (mục 1.2).
3. Đủ điều kiện thì chốt tệp trong một giao dịch:
   - tính tập theo mục 2;
   - áp bộ lọc;
   - chia nhóm (`md5(isdn:campaignId)` như hiện tại);
   - ghi `LADS_CAMPAIGN_RUN_AUDIENCE` (kèm `BASELINE_MET`) và các dòng `LADS_CAMPAIGN_SEND` PENDING;
   - ghi `DATA_AS_OF`.
   Sau đó gửi bằng luồng hiện có.
4. Chờ quá 48 giờ → `SKIPPED SOURCE_TIMEOUT` (EX-03). Nguồn bị bỏ qua → bỏ qua và lan xuống các chiến dịch phía sau (EX-05).

Phác thảo truy vấn Chưa đạt, với mục tiêu chỉ có điều kiện sự kiện:

```sql
WITH base AS (                       -- tập nền: khách có tin SENT trong lần chạy nguồn
  SELECT isdn, MIN(sent_at) AS first_sent_at
  FROM lads_campaign_send
  WHERE run_id = :sourceRunId AND status = 'SENT'
  GROUP BY isdn
)
SELECT b.isdn
FROM base b
WHERE NOT EXISTS (                   -- = NOT (định nghĩa mục tiêu); ví dụ vas_registered = :pkg
  SELECT 1 FROM lads_stg_f013 e
  WHERE e.isdn = b.isdn AND e.vas_service = :pkg
    AND e.sta_datetime >= b.first_sent_at AND e.sta_datetime < :dataAsOf
)
```

`SegmentSqlBuilder.buildJourney` hiện chỉ nhận **một** mốc `journey_start` cho cả tệp. Để dùng cho kế thừa, nó cần thêm một biến thể mà mốc là cột của từng dòng (`b.first_sent_at`) và có cận trên `:dataAsOf`. Điều kiện trạng thái thì join `lads_subscriber_snapshot` ngày `SNAPSHOT_DAY` và `LADS_CAMPAIGN_RUN_AUDIENCE.BASELINE_MET` của lần chạy nguồn.

## 5. Giới hạn đã biết

- Khách chuyển đổi sau `dataAsOf` nhưng trước lúc gửi vẫn có thể nhận tin (IN-15, đặc tả đã chấp nhận).
- Bảng `lads_stg_*` không tự xoá dữ liệu cũ, và f013 nạp theo ngày, mỗi ngày là luỹ kế của tháng. `EXISTS` không bị ảnh hưởng bởi trùng lặp, nhưng bảng sẽ lớn dần. Cần quy tắc dọn khi làm bộ máy chuỗi.
- Hiện chỉ có một loại sự kiện (`vas_registered`). Mục tiêu khác (nạp tiền, kích hoạt lại…) dùng thuộc tính trạng thái, nên phụ thuộc quyết định ở mục 1.1.

## 6. Cần PO chốt

| # | Câu hỏi | Đề xuất |
|---|---|---|
| K1 | Thuộc tính trạng thái: "Đạt" có cần so với trạng thái lúc gửi không? | Có. Đạt = thoả ở ngày mới nhất và không thoả lúc gửi (`BASELINE_MET`) |
| K2 | Mốc bắt đầu tính chuyển đổi khi nguồn có nhiều bước gửi | Tin SENT đầu tiên của khách trong lần chạy |
| K3 | Nhóm đối chứng của nguồn có được kế thừa không? | Không |
| K4 | Thêm đối tượng "Gửi SMS lỗi"? (WhatsApp chưa gửi được) | Hỏi PO, chưa tự thêm |
| K5 | "Bản chụp OCS 02:00" = lần nạp dữ liệu đầu tiên sau khi nguồn gửi xong? | Có, theo `dataAsOf` ở mục 1.2 |
| K6 | Gốc AUTO_OCS không có điều kiện mục tiêu | Chặn khi gửi duyệt chuỗi |
| K7 | Khách vừa SMS thành công vừa WhatsApp lỗi | Cho vào cả hai đối tượng |
