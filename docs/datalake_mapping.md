# Đối chiếu trường dữ liệu Datalake ↔ UniCampaign

Cập nhật 18/12/2026. Nguồn định nghĩa là bảng `Datalake data tables.xlsx` của Unitel, gồm 3 sheet: `all_report_stl_new`, `mtx_items_stream` và `f013_vas_month_stream`. Mỗi sheet chỉ mô tả các trường nghiệp vụ, không phải toàn bộ cột. Mẫu dữ liệu là 3 file CSV, mỗi file 100 dòng, và chỉ được đọc theo dạng thống kê có che số.

File định nghĩa và file mẫu đều **không đưa vào repo**: file mẫu chứa số thuê bao thật, còn `/*.xlsx` và `/*.csv` đã bị loại khỏi git.

Ký hiệu dùng trong tài liệu:
- **(mới)**: thuộc tính lọc thêm ngày 18/12/2026.
- **(sửa)**: nhãn đã đổi cho đúng định nghĩa.
- **Qn**: câu hỏi chờ PO, xem [mục 4](#4-câu-hỏi-chờ-po).

## 1. `all_report_stl_new` → `LADS_SUBSCRIBER_SNAPSHOT` (V20, V21)

Đây là ảnh chụp thuê bao theo ngày, dùng cho tệp khách hàng QUERY. Sheet định nghĩa 41 trên 286 trường. Thuộc tính lọc là các giá trị của enum `SegmentAttribute`; nhãn hiển thị lấy từ `attr.<trường>` trong `src/locales/{vi,en,lo}.json`.

| Trường | Định nghĩa Datalake | Thuộc tính lọc (nhóm · kiểu) | Nhãn (vi) | Ghi chú |
|---|---|---|---|---|
| `isdn` | số thuê bao | Hồ sơ · chữ, nhập tay **(mới 19/12)** | Số thuê bao | Khoá. Lưu dạng `856…` (`IsdnNormalizer`); nguồn trả 10 số `20…`. Giá trị lọc cũng được chuẩn hoá: `020…`, `20…`, `+856…` đều khớp; `thuộc` = nhiều số cách dấu phẩy (≤ 200) |
| `day` | partition `yyyymmdd` | — (khoá partition) | — | Cột `DAY DATE` |
| `gender` | giới tính | Hồ sơ · chữ, chọn | Giới tính | |
| `act_status` | trạng thái active | Hồ sơ · chữ, chọn | Trạng thái active **(sửa)** | Nhãn cũ là "Trạng thái 2 chiều". Mẫu có các mã `00` / `01` / `02` / `03`, chưa có nghĩa từng mã (Q1) |
| `status` | trạng thái thuê bao (dùng cùng `act_status`) | Hồ sơ · chữ, chọn **(mới)** | Trạng thái thuê bao | V20 để `INTEGER` theo mẫu (toàn giá trị `2`). V21 đổi sang `VARCHAR(16)` vì Datalake khai báo string (Q1) |
| `product_code` | mã gói cước | Gói cước · chữ, chọn | Mã gói cước **(sửa)** | Nhãn cũ là "Gói cước chính" |
| `data_package` | gói cước data đang sử dụng | Gói cước · chữ, chọn | Gói data đang dùng **(sửa)** | Nhãn cũ "Chu kỳ gói data" là **sai**: giá trị là mã gói (`10K3`, `50K`…) |
| `real_package_data` | gói cước data hiện tại | Gói cước · chữ, chọn | Gói data hiện tại | Mẫu có dạng `4G_10K3`, còn `data_package` có dạng `10K3`. Hai trường có định nghĩa gần như trùng nhau (Q2) |
| `special_package` | gói cước đặc biệt | **chưa lọc được** | — | Giá trị là danh sách cách nhau bằng dấu phẩy (`7K, 10K6, S7S, S10S`). Phép `=` / `IN` không dùng được, cần thêm phép "chứa" (Q3) |
| `g_register_charge` | charge register data | Gói cước · số | Cước đăng ký data (Kip) | |
| `t_tot_charge` | tổng tiêu dùng tiền | Sử dụng · số | Tổng tiêu dùng (Kip) **(sửa)** | |
| `t_org_charge` | charge TKG | Sử dụng · số | Tiêu dùng TK gốc (Kip) **(sửa)** | Nhãn cũ là "Cước gốc" |
| `t_prom_charge` | charge TK KM | Sử dụng · số **(mới)** | Tiêu dùng TK khuyến mại (Kip) | Mẫu toàn `0` |
| `g_org_charge` | charge data từ TK gốc | Sử dụng · số **(mới)** | Cước data từ TK gốc (Kip) | |
| `g_tot_charge` | tổng charge data | Sử dụng · số **(mới)** | Tổng cước data (Kip) | |
| `g_volume` | lưu lượng data sử dụng | Sử dụng · số | Lưu lượng data sử dụng **(sửa)** | Chưa rõ đơn vị (mẫu 0..149 875) (Q4) |
| `s_tot_charge` | tổng charge SMS | Sử dụng · số | Tổng cước SMS (Kip) **(sửa)** | |
| `v_tot_charge` | tổng charge thoại | Sử dụng · số | Tổng cước thoại (Kip) **(sửa)** | |
| `num_usage_day_4g` | số ngày sử dụng 4G | Sử dụng · số | Số ngày dùng 4G | Datalake khai báo double, UniCampaign lưu `INTEGER` |
| `balance_basic` | TK gốc hiện tại | Số dư · số | Số dư TK gốc hiện tại **(sửa)** | Nhãn cũ là "Số dư TK chính" |
| `bal_8` | TK phút gọi nội mạng | Số dư · số **(mới)** | TK phút gọi nội mạng | Đơn vị chưa rõ (Q4) |
| `bal_10` | TK khuyến mại gọi nội mạng | Số dư · số **(mới)** | TK khuyến mại gọi nội mạng (bal_10) | Trùng định nghĩa với `bal_14` (Q5). Mẫu bằng `balance_promotion` |
| `bal_11` | TK Data 5G | Số dư · số **(mới)** | TK data 5G | |
| `bal_12` | SMS nội mạng | Số dư · số **(mới)** | TK SMS nội mạng | |
| `bal_13` | TK data | Số dư · số **(mới)** | TK data | Mẫu 0..38,72, có số lẻ (Q4) |
| `bal_14` | TK khuyến mại gọi nội mạng | Số dư · số **(mới)** | TK khuyến mại gọi nội mạng (bal_14) | (Q5) |
| `bal_15` | TK phút gọi quốc tế | Số dư · số **(mới)** | TK phút gọi quốc tế | |
| `bal_17` | TK phút gọi trong nước | Số dư · số **(mới)** | TK phút gọi trong nước | |
| `bal_19` | TK data KM | Số dư · số **(mới)** | TK data khuyến mại | |
| `bal_24` | TK khuyến mại | Số dư · số **(mới)** | TK khuyến mại (bal_24) | Khác `balance_promotion`? (Q5) |
| `bal_28` | TK data roaming | Số dư · số **(mới)** | TK data roaming | |
| `brand` | Thương hiệu thiết bị sử dụng | Thiết bị · chữ, chọn | Thương hiệu thiết bị **(sửa)** | |
| `model` | thiết bị sử dụng | Thiết bị · chữ, nhập tự do **(mới)** | Dòng máy (model) | Không làm danh sách chọn: số dòng máy vượt quá giới hạn 200 giá trị |
| `type_of_device` | loại thiết bị (dùng xác định máy hỗ trợ 4G) | Thiết bị · chữ, chọn | Loại thiết bị (3G/4G/5G) **(sửa)** | Mẫu có `3G` / `4G` / `5G` |
| `device_type` | loại thiết bị (trường dự phòng cho `type_of_device`) | **không đưa vào lọc** | — | Là trường dự phòng, mẫu để trống |
| `infras_data_4g` | hạ tầng data 4G đang dùng | Thiết bị · số | Data trên hạ tầng 4G | **Lệch**: Datalake khai báo string "hạ tầng đang dùng", nhưng mẫu là số 0..150 526. Giữ kiểu số và nhãn cũ (Q6) |
| `active_umoney` | Có TK umoney không (1 có) | Dịch vụ số · đúng/sai | Có tài khoản U-Money | Datalake khai báo string `0` / `1`, UniCampaign lưu `BOOLEAN` |
| `login_superapp` | Số lần login supperapp | Dịch vụ số · số, chọn | Số lần login Super App | Datalake khai báo string, UniCampaign lưu `INTEGER` |
| `laostv_volumeup` | lưu lượng upload LaoTV | Dịch vụ số · số **(mới)** | Lưu lượng upload LaoTV | (Q4) |
| `laostv_volumedown` | lưu lượng download LaoTV | Dịch vụ số · số **(mới)** | Lưu lượng download LaoTV | (Q4) |
| `laostv_total_volume` | lưu lượng data sử dụng LaoTV | Dịch vụ số · số | Tổng lưu lượng LaoTV **(sửa)** | Bỏ đơn vị "(MB)" tự đặt trước đây (Q4) |

**Kiểu dữ liệu.** Khi nạp, một giá trị không đổi được sang kiểu cột sẽ làm hỏng cả lần nạp ngày đó, và lỗi báo rõ dòng và cột. Các trường Datalake khai báo string nhưng UniCampaign lưu số hoặc đúng/sai là `login_superapp`, `active_umoney` và `infras_data_4g`. Nếu dữ liệu thật của chúng có giá trị chữ thì phải đổi kiểu cột bằng migration mới, như V21 đã làm với `status`.

**Trường lọc chưa có trong sheet định nghĩa.** Các nhãn dưới đây vẫn suy từ tên cột (Q7):
- Hồ sơ: `customer_age`, `tenure`, `sub_type`, `cust_type_id`, `type_of_sim`, `active_datetime`, `is_register`.
- Vị trí: `province_code_*`, `district_code_active`, `area_type_active`, `bts_code_active`.
- Gói cước: `num_register_day`, `g_register_times`.
- Sử dụng: `num_usage_day`, `num_usage_day_5g`, `v_duration`, `v_times`, `s_times`, `vas_org_charge`, `is_15c3d`, `calling_flag`.
- Nạp tiền: `re_amount`, `re_times`, `digital_topup`.
- Còn lại: `balance_promotion`, `infras_data_5g`, `volte`.

**Danh sách thành viên tệp.** Bảng thành viên trên trang chi tiết tệp hiện ba cột. Trước đây chúng dùng khoá riêng: `province`, `package`, và `g_volume_gb` có nhãn "Data (GB)", dù giá trị là `g_volume` chưa rõ đơn vị. Từ 18/12 các cột dùng đúng tên trường `province_code_active`, `real_package_data`, `g_volume` nên nhãn khớp với bộ lọc.

## 2. `f013_vas_month_stream` → `LADS_STG_F013` (V12)

Đây là log đăng ký và huỷ gói VAS/Data theo tháng. Nó được nạp bằng tiến trình đồng bộ `APPEND_SNAPSHOT` và chỉ dùng cho thuộc tính sự kiện `vas_registered` trong điều kiện hành trình. Điều kiện đó sinh `EXISTS` theo `isdn` + `vas_service` + `sta_datetime ≥ mốc vào hành trình`.

| Trường | Định nghĩa Datalake | Cột staging | Dùng |
|---|---|---|---|
| `isdn` | sub đăng kí | `ISDN` | Khoá so khớp với ảnh chụp. **Đã sửa 18/12**: xem ghi chú bên dưới bảng |
| `vas_service` | dịch vụ | `VAS_SERVICE` | Giá trị người dùng chọn (mã gói) |
| `sta_datetime` | Thời gian | `STA_DATETIME` | Mốc thời gian. Mẫu có dạng `yyyy-MM-dd HH:mm:ss`, `SyncValueCoercer` đã đọc được |
| `amount` | Lượng charge | `AMOUNT` | Chỉ lưu, chưa dùng |
| `description` | Thông tin mô tả thêm | `DESCRIPTION` | Chỉ lưu. Mẫu có dạng `<kênh> register`, gồm cả `VAS3G_STL_RENEW register` (Q8) |
| `action_no` | deduct/add | — chưa lưu | Mẫu toàn `deduct` (Q8) |
| `sub_type` | 1 trả sau, 2 trả trước | — chưa lưu | Mẫu toàn `2` |
| `sub_charge` | Sub trừ tiền; null thì charge sub đăng ký | — chưa lưu | Số bị trừ tiền khi khác số đăng ký |
| `baltype` | TK charge: 1 TKG, 1000 TK ngân hàng, 1001 ví | — chưa lưu | Mẫu toàn `1` (Q8) |
| `provider` | đối tác cung cấp | — chưa lưu | Mẫu toàn `VAS3G` |
| `cdr_filename` | thông tin hệ thống lấy CDR | — | Trường kỹ thuật, không cần |

**Lỗi đã sửa 18/12 (ISDN).** f013 trả số 10 chữ số `20…`, còn ảnh chụp lưu `856…`. Vì vậy điều kiện "Đăng ký gói VAS" **không bao giờ khớp** thuê bao nào. Từ nay `SyncEngine` tự chuẩn hoá cột `isdn` khi nạp vào bảng `lads_stg_*`. Giá trị không nhận ra là số thuê bao được giữ nguyên. Câu SELECT nguồn không cần tự ghép `856`.

## 3. `mtx_items_stream` (log giao dịch U-Money) — chưa dùng

Sheet định nghĩa 7 trên 68 trường, và các định nghĩa đã kèm sẵn quy tắc lọc:

| Trường | Định nghĩa Datalake | Ánh xạ đề xuất (chưa làm) |
|---|---|---|
| `account_id` | thông tin thuê bao phát sinh giao dịch | `ISDN`. Mẫu có 13 số `856…`, cùng dạng với ảnh chụp |
| `transaction_type` | quan tâm 3 loại: MP là trừ, MR là cộng, SCP là phí giao dịch | `TXN_TYPE`. Chỉ nạp `MP` / `MR` / `SCP` |
| `requested_value` | lấy giao dịch giá trị > 0 | `AMOUNT`. Chỉ nạp `> 0` |
| `transfer_status` | lấy TS là giao dịch thành công | Chỉ nạp `TS` |
| `transfer_on` | Ngày phát sinh giao dịch `yyyymmddhh24miss` | `TRANSFER_AT` (giờ Lào), mốc so với thời điểm vào hành trình |
| `second_party_account_id` | thông tin thuê bao còn lại | `PARTY_ISDN` (nếu PO cần) |
| `partition` | partition dữ liệu | Điều kiện lọc ngày ở câu SELECT nguồn |

Mẫu gồm 50 giao dịch, mỗi giao dịch 2 dòng: bên trả (`PAYER` / `MP` / `DR`) và bên nhận (`PAYEE` / `MR` / `CR`). Có `service_type` `MERCHPAY` và `CLTB2W`, nhưng không có dòng `SCP`. `transfer_value` bằng `requested_value × 100`.

**File mẫu đã bị Excel làm hỏng.** Các cột số dài (`second_party_account_id`, `wallet_number`, `transfer_on`, `transfer_date`, `sync_date`) đã thành dạng `8.56E+12` và mất chữ số. Không dùng file này làm mẫu nạp được; cần bản CSV xuất thẳng từ Datalake.

Chưa xây bảng staging hay thuộc tính sự kiện cho U-Money, vì còn chờ PO chốt điều kiện nghiệp vụ (Q9).

## 4. Câu hỏi chờ PO

1. **Q1.** Nghĩa từng mã của `act_status` (`00` / `01` / `02` / `03`) và `status` (mẫu toàn `2`)? "Dùng cùng act_status" nghĩa là thuê bao đang hoạt động thì cần `act_status = ? AND status = ?`?
2. **Q2.** `data_package` và `real_package_data` khác nhau thế nào? Khi lọc "gói data" thì nên dùng trường nào?
3. **Q3.** Có cần lọc theo `special_package` không? Nếu cần thì thêm phép "chứa mã gói" cho trường danh sách.
4. **Q4.** Đơn vị của các trường lưu lượng và số dư: `g_volume`, `laostv_*`, `infras_data_4g/5g` (KB / MB?); `bal_8` / `bal_15` / `bal_17` (phút hay giây?); `bal_11` / `bal_13` / `bal_19` / `bal_28` (MB / GB?); `bal_10` / `bal_14` / `bal_24` (Kip?).
5. **Q5.** `bal_10` và `bal_14` có cùng định nghĩa "TK khuyến mại gọi nội mạng". `bal_24` "TK khuyến mại" có khác `balance_promotion` không?
6. **Q6.** `infras_data_4g/5g`: Datalake ghi "hạ tầng data 4G đang dùng" (string), nhưng dữ liệu là số. Đây là lưu lượng dùng trên hạ tầng 4G/5G hay một mã hạ tầng?
7. **Q7.** Xác nhận nhãn của các trường lọc chưa có trong sheet định nghĩa (danh sách ở mục 1).
8. **Q8.** "Đăng ký gói VAS" trong điều kiện hành trình có tính lần gia hạn (`VAS3G_STL_RENEW register`) không? Có tính bản ghi `action_no = add` không, và `add` là hoàn tiền hay cộng gói? Có giới hạn theo `baltype` (chỉ TK gốc) hoặc `sub_type` không? Nếu cần lọc theo các trường này thì phải thêm cột vào `LADS_STG_F013` bằng migration mới.
9. **Q9.** U-Money dùng vào việc gì?
   - Làm điều kiện hành trình, ví dụ "đã thanh toán U-Money từ khi vào chiến dịch" (`MP` + `TS`), "đã nhận tiền" (`MR`), có ngưỡng số tiền hay không.
   - Có chỉ tính thanh toán cho merchant (`MERCHPAY`) không.
   - Có tính phí giao dịch `SCP` không.
   - Hay làm mục tiêu chiến dịch (chuyển đổi).
