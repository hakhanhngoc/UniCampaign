# Kế hoạch bổ sung tính năng theo SRS / PYC (20 mục)

- **Ngày lập:** 18/12/2026.
- **Căn cứ:**
  - danh sách 20 mục cần bổ sung, nhận ngày 18/12/2026;
  - mã nguồn nhánh `tungpm` tại commit `09616e3`;
  - SRS_LAOADS V1.0 (15/07/2026), không nằm trong repo;
  - **SRS_UniCampaign.docx** (SRS-UNICAMP-V1, 28/11/2026, UC-01…UC-23), ở gốc repo nhưng bị gitignore. Từ 18/12 đây là căn cứ nghiệp vụ đầu tiên. Trích dẫn dưới đây theo mã UC / BR / mục của tài liệu này.
- **Trạng thái (18/12/2026, chưa commit):**
  - đợt 1 đã làm phần không cần PO chốt;
  - sau đó đọc SRS_UniCampaign để chốt nghiệp vụ, sửa những chỗ đợt 1 làm lệch SRS;
  - xem [Tiến độ](#tiến-độ). Câu trả lời của SRS cho từng câu hỏi ở [mục 7](#7-bảng-câu-hỏi-chờ-po-trả-lời); chỗ SRS mâu thuẫn ở [Mâu thuẫn cần chốt](#mâu-thuẫn-cần-chốt).
- Phần "Hiện trạng" ở mục 4 mô tả code tại commit `09616e3`, **trước** các thay đổi trong phần Tiến độ.

## Tiến độ

### Đợt 1 — 18/12/2026 (chưa commit), đã chỉnh theo SRS_UniCampaign

Ban đầu chỉ làm phần quy tắc đã rõ trong yêu cầu, hoặc là lỗi hiện có. Sau khi đọc SRS_UniCampaign đã sửa lại các điểm 1, 2(b), 2(c), 3, 12 và 19 cho đúng SRS (ghi rõ trong bảng).

| Mục | Đã làm | Còn lại |
|---|---|---|
| 1 | Khoảng ngày tối đa **90 ngày** ở BE (`DashboardService.MAX_DAYS`, quá thì 400 `dateRangeTooLong`) và FE. **Theo SRS UC-04:** cả 4 KPI có % so với kỳ so sánh. Đầu kỳ (00:00 ngày bắt đầu) cũng là cuối của N ngày liền trước nên đây đúng là "N ngày liền kề trước Start Date". Thêm so sánh cho "Chờ phê duyệt" (dựng từ lịch sử như "Đang chạy"). "Khách hàng đã tiếp cận" = 0, "Chưa có dữ liệu so sánh". Tab Báo cáo chiến dịch vẫn 365 ngày. | Preset 90 ngày (SRS không nói, giữ 1 / 7 / 30). Tab Báo cáo: xem [Mâu thuẫn](#mâu-thuẫn-cần-chốt). Xuất Excel dashboard và khối chỉ số kinh doanh thuộc mục 10. |
| 2(a) | Chỉ xoá chiến dịch **chưa từng chạy** (SRS 2.4.2). "Đã từng chạy" suy ra từ lịch sử, không thêm cột (`CampaignRunState.hasEverRun`): trạng thái RUNNING / PAUSED / COMPLETED, hoặc lịch sử có START / RESUME / PAUSE / COMPLETE, hoặc APPROVE vào lúc đã tới giờ chạy. Đã huỷ từ Chờ duyệt / Chờ lịch chạy vẫn xoá được. Xoá chiến dịch đã chạy → 409 `CAMPAIGN_LOCKED` (`.delete`). DTO danh sách và chi tiết có `deletable`; FE chỉ hiện Xoá khi `deletable`. | Không có "Lưu trữ chiến dịch": SRS chỉ giữ lại (Q2.2). |
| 2(b) | Job mỗi phút chuyển PENDING_APPROVAL có `endAt` ≤ hiện tại sang **CANCELLED**; lịch sử "Huỷ", người thực hiện `system`, ghi chú "Hết thời gian chạy khi chưa được duyệt". **Theo SRS 2.4.2 / UC-09:** duyệt chiến dịch đã quá `endAt` thì BE chuyển ngay sang Đã huỷ rồi mới trả 409 `CAMPAIGN_LOCKED` (`.expired`), không chờ job. FE tải lại chiến dịch kể cả khi lỗi. | Chiến dịch không có `endAt`: SRS chỉ áp cho chiến dịch có `endAt`, giữ nguyên. Báo người tạo: UC-23 không liệt kê sự kiện này (Q2.4). |
| 2(c) | PAUSED hết lịch → COMPLETED (logic có từ trước, thêm test). **Theo SRS 2.4.2:** Tiếp tục chiến dịch Tạm dừng đã quá `endAt` thì BE chuyển ngay sang Hoàn thành (lịch sử COMPLETE do `system`) rồi trả 409 (`.resumeExpired`). | Q2.6 (`maxRuns`, thuộc engine). |
| 3 | Nút "Đổi mật khẩu" chỉ bật khi đủ cả 3 ô; 3 ô có `maxLength=100`. **Theo SRS UC-03:** toast đúng chữ **"Đã đổi mật khẩu"** (trước là "Đổi mật khẩu thành công"). Xoá trắng ô và đăng xuất các phiên khác đã có từ trước. | Tối thiểu 8 ký tự ở BE: SRS vẫn để mở (vấn đề tồn đọng #3). |
| 4 | Không phải sửa: trang đăng nhập đã khớp SRS UC-01. Có logo, tên hệ thống, lời chào, chọn ngôn ngữ VI / EN / LO, nút con mắt, khung lỗi đỏ ngay trên nút Đăng nhập, nút chỉ bật khi đủ 2 ô, nút VSA mờ kèm tooltip khi chưa cấu hình. | — |
| 5 | `testLimit` để trống, bắt buộc 1..trần cấu hình (SRS BR-05.1). **24/12/2026:** chọn khách hàng **ngẫu nhiên** thay cho `testLimit` số đầu theo ISDN: xếp theo `md5(isdn:mau:campaignId)` rồi lấy `testLimit` số (`CampaignSendStore.memberSql`), cố định theo chiến dịch để mọi hành động và ước tính lần gửi tiếp theo cùng một tập khách; bản nhân bản ra mẫu khác. Câu gợi ý ô giới hạn trên wizard nói rõ là chọn ngẫu nhiên. | Chiến dịch đã lập danh sách gửi trước 24/12 giữ danh sách cũ. |
| 12 | **Theo SRS UC-05 / UC-07 / UC-08:** mọi thao tác nằm trong menu ⋯. Header trang chi tiết chỉ còn nút ⋯ (viền). Mỗi dòng danh sách chiến dịch có ⋯, thêm "Xem chi tiết". Thứ tự: Chỉnh sửa, Gửi duyệt, Tạm dừng, Tiếp tục, Nhân bản, đường kẻ, Huỷ chiến dịch, Xoá (đỏ). Mục nào hiện vẫn theo quyền và trạng thái. | "Chạy lại" (mục 11). |
| 13 | Popup Huỷ chiến dịch: nút đóng ghi **"Đóng"** (SRS UC-08). `ConfirmDialog` có thêm prop `cancelLabel`; popup Xoá / Duyệt / Từ chối giữ "Huỷ". | — |
| 15 | Tệp FAILED: khung Thông tin tệp hiện "Lý do lỗi" (`errorMessage`, hoặc "Hệ thống không ghi nhận lý do lỗi"; SRS BR-12.2). Khung danh sách khách hàng hiện "Dựng tệp thất bại", bỏ spinner; spinner chỉ còn khi BUILDING. | Lưu trữ / Khôi phục / Tạo lại (SRS UC-10, UC-12 đã đặc tả — đợt 2). |
| 16(b) | Migration **V13** thêm 3 cột thống kê vào `LADS_SEGMENT`. Import lưu số dòng / hợp lệ / trùng / lỗi (SRS BR-11.7 (4)); API trả `importStats`; toast sau import và trang chi tiết tệp hiện các số này. Tệp import trước V13 không có thống kê. | (a) lọc ngoại mạng / rời mạng (thiếu danh sách đầu số); (c) xuất dòng lỗi (SRS chỉ nói "tuỳ chọn"); tên tệp ≤ 120 ký tự (BE đang cho 255). |
| 18(a) | Email / SĐT khớp nhiều tài khoản → 409 `MEMBER_IDENTIFIER_AMBIGUOUS`, yêu cầu nhập tên đăng nhập. Không còn lặng lẽ lấy tài khoản đầu tiên. | SRS UC-14 cho thêm cách "chọn từ danh sách tài khoản khớp" (chưa làm). |
| 18(b) | Không thêm được tài khoản đang khoá làm thành viên, cũng không gán làm OWNER khi tạo workspace → 409 `MEMBER_USER_LOCKED` (SRS UC-14). | — |
| 18(c) | Hạ vai trò OWNER ACTIVE cuối cùng → 409 `LAST_OWNER`, áp dụng cả SUPER_ADMIN (khớp SRS BR-14.3). Gỡ OWNER đã bị chặn từ trước. | Workspace demo BCD không có OWNER, trái BR-14.3 (xem Mâu thuẫn). |
| 18(d) | Không cần endpoint: SRS BR-14.9 quy định chuyển giao là 2 bước thủ công (nâng / thêm OWNER mới, rồi hạ OWNER cũ). Hệ thống làm được việc này. | — |
| 18(e) | FE: request mang `X-Workspace-Id` bị 403 thì tải lại `/me` ngay (tối đa 1 lần / 5 giây). Nếu workspace đang mở không còn trong `/me`: toast "Bạn không còn quyền truy cập workspace “X”." rồi chuyển trang như cũ. | Câu thông báo: SRS không nói (Q18.4). |
| 19 | Bắn thử chiến dịch ghi `TEST_SEND` (đối tượng CAMPAIGN). **Theo SRS:** nhân bản ghi lại `CREATE` (đợt 1 từng đổi sang `DUPLICATE`; BR-17.5 xếp nhân bản vào "Tạo mới"), summary "Nhân bản chiến dịch id=… → mã". Khoảng ngày nhật ký: Đến − Từ ≤ 90 ngày, áp cả xuất Excel (BR-17.6, quá thì 400 `dateRangeTooLong`); FE giới hạn lịch 90 ngày. Tạo / khoá / mở khoá workspace của SA không gắn `workspaceId` nên OWNER không thấy (BR-17.1). | — |

Chưa làm trong đợt 1: mục 6, 7, 8, 9, 10, 11, 14, 17, 20, mục 15 (thao tác), 16(a)(c), 18(a) danh sách chọn. Phần lớn đã có đặc tả trong SRS, xem [lộ trình](#5-lộ-trình-đề-xuất).

**Kiểm tra đã chạy (sau khi chỉnh theo SRS)**
- BE: `./mvnw clean verify` qua, 309 test (domain 204, infra 44, api 12, web 49), 0 lỗi. Test mới hoặc sửa:
  - `CampaignServiceTest`: xoá chiến dịch đã chạy; duyệt quá hạn (chuyển ngay sang CANCELLED); tiếp tục khi đã hết lịch (chuyển ngay sang COMPLETED); job huỷ chiến dịch chờ duyệt hết hạn; PAUSED → COMPLETED;
  - `MemberServiceTest`: tài khoản khoá, định danh trùng, OWNER cuối cùng;
  - `DashboardServiceTest`: 90 / 91 ngày, so sánh "Chờ phê duyệt" với đầu kỳ;
  - `SegmentFileParserTest`: đếm dòng trùng;
  - `AuditLogRangeTest` (mới): giới hạn 90 ngày của nhật ký.
- FE: `tsc -b`, `npm run lint` (0 lỗi, 13 cảnh báo như cũ), `npm run build`, `check-i18n` (vi / en / lo đủ 1300 key, không thiếu, không thừa).
- Chạy thật trên cụm PostgreSQL 18 tạm (dữ liệu demo, không chạm server thật):
  - Flyway áp V13 thành công;
  - smoke test API trước khi chỉnh theo SRS 23/23 đạt;
  - smoke test API các điểm chỉnh theo SRS 16/16 đạt: duyệt / tiếp tục quá hạn chuyển ngay trạng thái, nhân bản ghi `CREATE`, nhật ký 90 / 91 ngày (cả xuất Excel), khoá / mở khoá workspace không gắn `workspaceId`, dashboard có `previousTotal` cho "Chờ phê duyệt";
  - kiểm UI headless đạt: menu ⋯ ở header (DRAFT, PAUSED) và ở dòng danh sách, toast "Đã đổi mật khẩu", 4 thẻ KPI có dòng so sánh (kiểm bằng ảnh chụp), không lỗi JS; vòng trước 8/8 (popup "Đóng", thống kê import, tệp FAILED, toast khi bị gỡ khỏi workspace).
- Đã cập nhật `docs/API_CONTRACT_V1.md` (§1, §4, §5, §8, §9), `CLAUDE.md`; xuất lại `openapi.yaml`, sinh lại `schema.ts`. Các chỉnh theo SRS không đổi DTO nên không phải xuất lại lần nữa.

**Figma:** cập nhật sau khi commit. Khung bị ảnh hưởng: danh sách chiến dịch (⋯ trên dòng), chi tiết chiến dịch (chỉ còn nút ⋯), popup huỷ chiến dịch, chi tiết tệp khách hàng (thống kê import, tệp lỗi), đổi mật khẩu, bộ lọc nhật ký, dashboard (thẻ "Chờ phê duyệt" có so sánh).

### Đợt 2 — 18/12/2026 (chưa commit), theo lộ trình giai đoạn 2

| # | Mục | Đã làm | Còn lại |
|---|---|---|---|
| 1 | 20 | **16 quyền** (SRS UC-20, BR-20.3): thêm `CAMPAIGN_CANCEL` (Huỷ chiến dịch), `SEGMENT_VIEW` (Xem tệp khách hàng), `AUDIT_VIEW` (Xem nhật ký, nhóm Báo cáo). Migration **V14** chỉ cấp quyền mới cho role đang giữ quyền cũ tương ứng (`SEGMENT_VIEW` ← `CAMPAIGN_VIEW`; `CAMPAIGN_CANCEL` ← `CAMPAIGN_UPDATE`, `AUDIT_VIEW` ← `REPORT_VIEW` cho OWNER, ADMIN). Ma trận mặc định thành OWNER 16 / ADMIN 13 / MEMBER 8; ma trận SA đã chỉnh không bị nới thêm. BE: huỷ chiến dịch cần `CAMPAIGN_CANCEL`; nhật ký cần `AUDIT_VIEW`; xem chi tiết / thuê bao tệp cần `SEGMENT_VIEW`. **MEMBER chỉ thao tác chiến dịch của mình** (BR-08.9, BR-20.4): sửa, tạm dừng, tiếp tục, huỷ chiến dịch người khác tạo → 403 `FORBIDDEN` (`error.FORBIDDEN.campaignOwner`), kiểm trước trạng thái. FE: route / menu Tệp khách hàng và Nhật ký theo quyền mới; menu ⋯ ẩn Chỉnh sửa / Tạm dừng / Tiếp tục / Huỷ với chiến dịch của người khác (`ownership.ts`); mở thẳng URL sửa thì hiện "Thành viên chỉ thao tác được chiến dịch do mình tạo"; tên tệp ở tab Cấu hình chỉ là link khi có `SEGMENT_VIEW`. | Q20.2 tạm làm (xem §7). Gửi duyệt và Xoá không nằm trong quy tắc "của mình" (SRS chỉ liệt kê sửa / tạm dừng / tiếp tục / huỷ), giữ theo ma trận. |
| 2 | 17 | **Validate workspace** (SRS BR-13.2, BR-13.3, BR-18.2, BR-18.3). BE: tên workspace duy nhất toàn hệ thống, so sau khi bỏ khoảng trắng đầu / cuối, gộp khoảng trắng giữa, không phân biệt hoa thường → 409 `WORKSPACE_NAME_DUPLICATE` khi tạo hoặc đổi tên; ràng buộc `@PhoneNumber` (8–15 chữ số, chỉ chữ số, `+` ở đầu, khoảng trắng, `- ( ) .`) cho SĐT liên hệ workspace và SĐT người dùng. Mã, độ dài các trường đã đúng từ trước. FE: ô Mã nhận `-`, tối đa 32, báo lỗi khi < 2 ký tự, có dòng gợi ý quy chuẩn; mọi ô có `maxLength` theo SRS; SĐT kiểm như BE (`src/lib/validation.ts`), báo lỗi dưới ô sau khi rời ô hoặc bấm Lưu; mã / tên trùng hiện lỗi dưới ô kèm toast. | Không thêm unique index cho tên (dữ liệu cũ có thể đã trùng) — xem Q17.2. |
| 3 | 15 | **Lưu trữ / Khôi phục / Tạo lại tệp khách hàng** (SRS UC-10, UC-12, BR-10.3, BR-12.2, BR-12.3). BE: `POST /segments/{id}/archive` (READY → ARCHIVED; còn chiến dịch chưa kết thúc dùng tệp → 409 `SEGMENT_IN_USE` kèm tối đa 5 mã chiến dịch), `/unarchive` (ARCHIVED → READY), `/rebuild` (tệp QUERY FAILED → BUILDING, dựng lại tại chỗ, body tuỳ chọn `{conditions}` thay điều kiện — kiểm điều kiện trước khi đổi trạng thái, sai thì tệp giữ FAILED); sai trạng thái → 409 `INVALID_TRANSITION`; nhật ký `ARCHIVE` / `UNARCHIVE` / `UPDATE` ("Tạo lại tệp KH …"), lần bị chặn ghi FAILED. `SegmentDto.archivable` (READY và không còn chiến dịch chưa kết thúc dùng) để FE khỏi lặp quy tắc. FE: cột ⋯ trên danh sách (Xem chi tiết / Xem lý do lỗi, Tạo lại, Sửa điều kiện & tạo lại, Lưu trữ, Khôi phục — theo `SEGMENT_MANAGE` và trạng thái); di chuột lên badge "Thất bại" hiện lý do lỗi; trang chi tiết có nút ở đầu trang, khung "Tệp đã lưu trữ" kèm Khôi phục, khung lỗi kèm hai nút tạo lại; hộp thoại "Sửa điều kiện & tạo lại" điền sẵn điều kiện cũ, có Ước tính / Xem SQL; danh sách và chi tiết tự làm mới 3 giây/lần khi có tệp đang dựng. | "Tải file mới" cho tệp File (BR-12.2) không áp dụng: tệp File không bao giờ FAILED (import sai bị từ chối ngay, Q15.3). "Làm mới dữ liệu" thủ công và làm mới theo lịch cho tệp Từ thuộc tính đang Sẵn sàng (UC-11 bước 2a–3a, UC-12 bước 4a, BR-11.3, BR-12.4) chưa làm và chưa có trong lộ trình — cần cột "Lần làm mới gần nhất", cấu hình lịch và job; xem ghi chú dưới bảng lộ trình §5. Lưu trữ không hỏi xác nhận vì khôi phục được. |
| 4 | 16 | **Tên tệp khách hàng ≤ 120 ký tự** (SRS UC-11 trường 1, BR-11.1). BE: hằng `SegmentService.NAME_MAX = 120` dùng chung cho `@Size` của `POST /segments` (400 `VALIDATION_ERROR` field `name`) và kiểm ở import (400 `INVALID_PARAM`, trước khi đọc file), service kiểm lại sau khi bỏ khoảng trắng; thông báo 4 ngôn ngữ đổi 255 → 120. Không trùng tên trong workspace và tự điền tên theo file đã có từ trước. FE: tên tự điền theo tên file được cắt còn 120; tên trùng / sai hiện ngay dưới ô Tên (kèm toast), sửa tên thì lỗi biến mất; ô Mô tả `maxLength` 1000 như BE. `Field` dùng chung thêm `min-w-0` và ngắt chuỗi dài trong dòng lỗi / gợi ý — trước đó một tên dài không dấu cách trong thông báo lỗi đẩy ô Tên đè sang ô Mô tả. | Tên cũ dài hơn 120 giữ nguyên (cột DB vẫn 255, không có màn đổi tên tệp). Phần (a) lọc thuê bao và (c) file dòng lỗi của mục 16 vẫn chờ Q16.1–Q16.5. |
| 5 | 18(a) | **Chọn tài khoản khi email / SĐT trùng** (SRS UC-14 bước 3a–5b, trường 8, BR-14.6). BE: `GET /workspaces/{id}/members/candidates?identifier=` (`MEMBER_ADD`) trả tài khoản khớp cùng thứ tự với thêm (Username → Email → SĐT, tối đa 20): `username`, `fullName`, trạng thái tài khoản, tư cách thành viên hiện tại — không trả email / SĐT, không ghi nhật ký; thêm và tra cứu dùng chung một hàm dò khớp. Thông báo `MEMBER_IDENTIFIER_AMBIGUOUS` thêm "hoặc chọn đúng tài khoản trong danh sách khớp". FE: thêm bị 409 trùng thì popup hiện danh sách (avatar, họ tên, @username); tài khoản đã khoá / đang là thành viên hiện nhãn và không chọn được, từng bị gỡ hiện nhãn "Từng bị gỡ" (thêm = kích hoạt lại); chọn → ô nhập thành @username, bấm Thêm; sửa ô nhập thì danh sách ẩn. | Danh sách chỉ hiện sau khi bấm Thêm bị trùng (không tra cứu khi đang gõ) để không biến ô nhập thành công cụ dò tài khoản. |
| 6 | 8 | **Whitelist bắn tin thử** (SRS BR-06.17, UC-06 bước 12–13 và trường 17, UC-21 tab Chính sách gửi chung). Migration **V15** bảng `LADS_TEST_WHITELIST` (ISDN đã chuẩn hoá `856…` duy nhất, ghi chú, cờ bật / tắt từng số, người tạo / sửa). BE: `/settings/test-whitelist` GET / POST / PUT / DELETE cho SUPER_ADMIN (nhật ký `CREATE` / `UPDATE` / `DELETE` entityType `TEST_WHITELIST`, không gắn workspace); `GET /settings/test-whitelist/available` (quyền `CAMPAIGN_CREATE`, như bắn thử) trả số đang bật. `POST /campaigns/test-send` chuẩn hoá từng số rồi đối chiếu: có số sai định dạng / ngoài whitelist / đang tắt → 400 `TEST_ISDN_NOT_ALLOWED` cho cả yêu cầu, message liệt kê đúng các số bị chặn; số trùng → 409 `TEST_WHITELIST_DUPLICATE`; số sai → 400 field `isdn`. Nhật ký `TEST_SEND` có danh sách số và kết quả từng số × kênh, lần bị chặn ghi FAILED kèm mã lỗi. FE: thẻ "Whitelist bắn tin thử" dưới Chính sách gửi tin (bảng, thêm / sửa trong hộp thoại, bật / tắt ngay trên dòng, xoá có xác nhận, lỗi dưới ô kèm toast); bước Xem lại của wizard: chip các số đang bật (kèm ghi chú) bấm để chọn / bỏ, vẫn gõ tay được (phẩy, chấm phẩy, khoảng trắng — như SRS trường 17), đếm n/10, số trùng gửi một lần, báo trước số ngoài whitelist và khoá nút Gửi thử, whitelist trống thì nhắc liên hệ quản trị; BE vẫn chặn thì hiện lỗi đỏ và tải lại whitelist. `normalizeIsdn` (`src/lib/validation.ts`) chép quy tắc của `IsdnNormalizer`. | "Đang kích hoạt" (BR-06.17) **tạm làm** là cờ trên từng số; muốn tắt cả danh sách thì tắt từng số — chưa có công tắc chung (hỏi PO nếu cần). Gửi thử qua đầu số (§11) và cộng thử CGGW chỉ SUPER_ADMIN dùng, không bị whitelist chặn (Q8.1 chỉ nêu Bước 6). Bản nháp vẫn lưu `testIsdns` không kiểm whitelist. Chưa có engine nên bắn thử vẫn trả FAILED "Chưa kết nối gateway"; cộng thật ưu đãi khi bắn thử (BR-06.17) thuộc đợt 3. Chưa có import whitelist từ file. |
| 7 | 14 | **Thông báo trong ứng dụng** (SRS UC-23, BR-23.1–23.4). Migration **V16** bảng `LADS_NOTIFICATION` (workspace, người nhận, loại, chiến dịch, `PARAMS` JSONB, thời điểm tạo / đã đọc). BE: 5 sự kiện — gửi duyệt → mọi thành viên ACTIVE có `CAMPAIGN_APPROVE` theo ma trận (SA chỉ khi là thành viên); duyệt (kèm trạng thái mới), từ chối (kèm lý do), job chuyển Đang chạy, job chuyển Hoàn thành → người tạo; mỗi người một thông báo cho một sự kiện. Ghi sau khi giao dịch đổi trạng thái commit, trong giao dịch riêng: lỗi chỉ log, không làm hỏng thao tác chiến dịch. `/notifications` (danh sách lọc Tất cả / Chưa đọc / Đã đọc, số chưa đọc, đánh dấu một / tất cả) cho thành viên workspace; `/notifications/stream` (SSE) đẩy `{workspaceId, kind}` khi số đếm đổi, nhịp 25 s, đóng sau 30 phút. BE chỉ lưu loại + tham số, FE dịch theo ngôn ngữ đang chọn. FE: chuông có nhãn số chưa đọc (ẩn khi 0, "99+"), hộp 8 mục mới nhất (biểu tượng / màu theo loại, tiêu đề, tóm tắt, lý do từ chối, thời gian tương đối, chấm chưa đọc), "Đánh dấu tất cả đã đọc", "Xem tất cả"; bấm dòng → đánh dấu đã đọc + mở Phê duyệt (chờ duyệt) hoặc chi tiết chiến dịch; trang `/notifications` (không cần quyền, không có mục trên thanh bên — mở từ chuông) lọc 3 tab theo URL, 20 mục / trang, thời gian `dd/MM/yyyy HH:mm:ss`, đánh dấu từng dòng / tất cả, liên kết chiến dịch. Luồng SSE đọc bằng `fetch` (gửi được `Authorization`), 401 thì làm mới token dùng chung với axios rồi nối lại, lỗi khác nối lại tăng dần tới 30 s; số đếm tự tải lại mỗi 60 s làm dự phòng. | **Tạm làm, cần PO xác nhận:** (1) không thông báo khi job tự huỷ chiến dịch chờ duyệt quá hạn, khi tạm dừng / tiếp tục / huỷ tay — SRS chỉ liệt kê 5 sự kiện + "Tự dừng"; (2) SA chỉ nhận thông báo chờ duyệt ở workspace mình là thành viên (SA không là thành viên thì không có danh sách người nhận rõ ràng); (3) người tạo có quyền duyệt vẫn nhận thông báo chờ duyệt cho chiến dịch của mình (một lần, BR-23.2) dù không tự duyệt được. "Tự dừng" (chạm ngân sách / điều kiện dừng) chờ engine đợt 3. Chưa có thời hạn lưu / job xoá (Q14.2). Danh sách kết nối SSE trong bộ nhớ một tiến trình BE — chạy nhiều instance cần kênh dùng chung. |
| 8 | 7.1 | **Chi phí dự kiến theo công thức SRS** (BR-06.4, BR-06.6, BR-06.16, BR-15.2). BE tính ở một chỗ (`CampaignCostCalculator`, `SmsParts`, `ScheduleRuns`): mỗi nhóm không đối chứng = số KH × Σ(đơn giá × số tin SMS ghép × số kỳ lặp) + phí theo thời hạn, làm tròn tới Kip. Số tin SMS đếm trên văn bản hiển thị (≤ 160 ký tự = 1 tin, dài hơn 153 ký tự / tin). Số kỳ lặp = số lần chạy của mọi khung thời gian trong khoảng chạy (giờ Lào, trùng giờ tính một lần, `maxRuns` từng khung); Theo sự kiện hoặc lặp chưa có ngày kết thúc = 1 kỳ. Không có bảng giá LOCKED → 0 ₭, không chặn. `POST /campaigns/cost-estimate` (CREATE hoặc UPDATE) trả chi tiết từng nhóm / hành động. Lưu (kể cả nháp) và nhân bản tính lại, ghi `expectedCost` và `budget.expected` (bỏ qua số FE gửi); gửi duyệt / duyệt không tính lại. Ngân sách tối đa: âm → 400 khi lưu; > 0 mà nhỏ hơn chi phí dự kiến → 400 khi gửi duyệt, thông báo nêu hai con số; trống / 0 = không giới hạn. FE: wizard bỏ công thức riêng; bước "Ngân sách & tổng quan" hỏi BE (chỉ khi mở bước này), hiện chi phí + tên bảng giá, bảng "Cách tính chi phí dự kiến" (nhóm, số KH, từng hành động đơn giá × số tin × số kỳ, phí theo thời hạn, thành tiền), nhắc đặt ngân sách khi chỉ ước tính 1 kỳ, chặn gửi duyệt khi ngân sách thấp hơn chi phí. | **Tạm làm, cần PO xác nhận:** phí theo thời hạn cộng **một lần cho mỗi hành động của nhóm**, không nhân số KH / số kỳ / số ngày hiệu lực — đúng câu chữ BR-06.6 nhưng có thể không đúng ý nghiệp vụ (mâu thuẫn M7). Số tin theo 160 / 153, chưa tính UCS-2 (M5). Điều kiện gửi từng bước không làm giảm chi phí (chi phí là mức trần, Q7.4). Chiến dịch cũ giữ con số đã lưu tới lần lưu kế tiếp. Tự dừng khi chạm ngân sách (7.2) chờ engine đợt 3. |
| 9 | 6 | **Chiến dịch loại trừ và phép trừ tệp A − B** (SRS UC-06 trường 8, BR-06.11, UC-11, BR-11.4). Migration **V17**: loại tệp `SUBTRACT`, nguồn `SEGMENT`, cột `LADS_SEGMENT.SUBTRACT_SOURCE` và `LADS_CAMPAIGN.EXCLUDE_CAMPAIGN_IDS` (JSONB). BE: `POST /segments/subtract` tạo tệp mới = A trừ các tệp B (A, B cùng workspace và đang Sẵn sàng, B khác A, tối đa 20 tệp B), dựng nền BUILDING → READY bằng `NOT EXISTS` trên `LADS_SEGMENT_MEMBER`; `POST /segments/subtract/estimate` đếm trước; tệp lưu tên A / B; tạo lại tệp SUBTRACT FAILED dùng lại A, B (phải còn Sẵn sàng); nhật ký `CREATE` "(phép trừ tệp)". Chiến dịch: `excludeCampaignIds` (tối đa 20, không tự loại trừ), id mới phải đang `RUNNING` ở bất kỳ workspace nào, id đã lưu được giữ; `GET /campaigns/exclusion-candidates` (CREATE hoặc UPDATE) tìm chiến dịch Đang chạy toàn hệ thống theo tên / mã; chi tiết trả `excludeCampaigns` (mã, tên, trạng thái, workspace); nhân bản sao chép. FE: wizard bước 2 có khối "Chiến dịch loại trừ" (tìm, thêm, chip bỏ, đếm n/20, nhãn trạng thái nếu chiến dịch đã chọn không còn chạy); bước tổng quan, tab Thiết lập và khung duyệt liệt kê chiến dịch loại trừ; popup tạo tệp có tab "Phép trừ tệp (A − B)" (một danh sách tệp Sẵn sàng với cột chọn A và B, tóm tắt, nút Ước tính "Còn lại: n"); trang chi tiết tệp hiện A − B, tệp SUBTRACT lỗi chỉ có "Tạo lại" (không có Sửa điều kiện); bộ lọc loại "Phép trừ tệp" ở danh sách tệp và ở bước 2. | **Chưa loại thuê bao thật** — đối soát trước mỗi lần gửi thuộc engine đợt 3 (Q6.4). **Tạm làm, cần PO xác nhận:** tối đa 20 chiến dịch loại trừ và 20 tệp B; id đã lưu được giữ khi chiến dịch loại trừ đã kết thúc (engine chỉ loại theo chiến dịch còn chạy lúc gửi); không kiểm lại khi gửi duyệt / duyệt; nhóm đối chứng của chiến dịch loại trừ chưa xét (Q6.2). Tệp A − B là ảnh chụp lúc tạo, không theo A / B về sau (UC-11 coi là tệp độc lập). Loại trùng tự động giữa các chiến dịch quà (Q6.6) thuộc mục 9. |
| 10 | 10 | **Danh mục Mục tiêu chuẩn và xuất Excel dashboard** (SRS UC-21, UC-06 bước 10 / trường 15, UC-04 bước 7A / trường 15–16, BR-04.5, BR-04.6). Migration **V18** bảng `LADS_GOAL_CATEGORY` + 4 mục mặc định (`REACTIVATION` Kích hoạt lại, `PACKAGE_UPGRADE` Nâng cấp gói, `APP_NEW_USER` Người dùng app mới, `REVENUE_ARPU` Tăng doanh thu/ARPU). BE: `/settings/goal-categories` (SUPER_ADMIN thêm / sửa / bật-tắt, không xoá; mã in hoa `^[A-Z][A-Z0-9_]{0,31}$` không đổi sau khi tạo, tên ≤ 100; trùng mã / tên → 409 `GOAL_CATEGORY_DUPLICATE`; nhật ký CREATE / UPDATE GOAL_CATEGORY), `/available` (CREATE hoặc UPDATE) cho wizard; `goal.categoryId` trong JSON mục tiêu: id mới phải đang bật, id đã lưu giữ dù đã tắt, nhân bản sao chép; chi tiết trả `goalCategory`. `GET /dashboard/export` (REPORT_VIEW): .xlsx 5 sheet (Tổng quan KPI kèm kỳ so sánh, Xu hướng theo ngày, Hiệu quả theo kênh, Top 5 chiến dịch ROI, Hiệu quả theo Nhóm & Mục tiêu), tiêu đề theo `Accept-Language`, nhật ký `EXPORT` DASHBOARD có workspace. FE: thẻ "Danh mục Mục tiêu chuẩn" ở tab Chính sách gửi chung của `/admin/sending`; ô "Mục tiêu chuẩn" ở wizard bước 5 (mục đã tắt vẫn hiện kèm "(đã tắt)"), bước tổng quan, tab Thiết lập, khung duyệt; nút "Xuất Excel" cạnh bộ chọn thời gian ở `/dashboard`. | **Chưa có số liệu kinh doanh** — chỉ tiêu BR-04.5, chi phí thực tế, ROI, Top 5 cần engine đợt 3 và nguồn BI (Q10.2): các cột này = 0 / trống, Top 5 chỉ có tiêu đề; các khối trường 12–15 trên màn Dashboard chưa làm. **Tạm làm, cần PO xác nhận:** tên mục tiêu một chuỗi, không dịch theo ngôn ngữ (Q10.6); chọn mục tiêu chuẩn không bắt buộc (Q10.7); sheet Nhóm & Mục tiêu tính các chiến dịch có lúc Đang chạy trong kỳ (Q10.8). |

**Kiểm tra đợt 2 (mục 20, 17, 15, 16, 18a, 8, 14, 7.1, 6, 10)**
- BE: `./mvnw clean verify` qua sau mục 20 (313 test) và sau mục 15 (341 test, 0 lỗi; `RepositoryQueryValidationTest` biên dịch 2 truy vấn mới); test mới: `SegmentLifecycleTest` (lưu trữ / khôi phục, chặn khi còn chiến dịch chưa kết thúc, sai trạng thái, tạo lại với điều kiện cũ / mới, điều kiện sai giữ FAILED), `CampaignServiceTest` (MEMBER thao tác chiến dịch người khác, thứ tự 403 trước 409), `PermissionEvaluatorTest` (16 quyền, nhóm, thứ tự), `WorkspaceServiceTest` (tên trùng khi tạo / đổi tên, dữ liệu cũ đã trùng), `PhoneNumberTest` (17 trường hợp SĐT).
- FE: `tsc -b`, `npm run lint` (0 lỗi), `npm run build`, `check-i18n` (1320 key sau mục 15, đủ 3 ngôn ngữ).
- Cụm PostgreSQL tạm: Flyway áp V14, ma trận mặc định thành OWNER 16 / ADMIN 13 / MEMBER 8; smoke API 23/23 (nhật ký 403 với MEMBER, MEMBER tạm dừng / sửa chiến dịch người khác 403 kèm câu thông báo, huỷ 403 vì thiếu `CAMPAIGN_CANCEL`, nhật ký ghi FAILED; tạo / sửa workspace trùng tên 409, mã có `-`, SĐT sai 400 có thông báo theo `Accept-Language`, SĐT người dùng sai 400); UI headless 17/17 (menu trái, ⋯ của MEMBER, chặn URL sửa, lỗi dưới ô SĐT / Mã / Tên, không lỗi JS).
- Mục 15 trên cùng cụm: smoke API 18/18 (409 `SEGMENT_IN_USE` kèm mã chiến dịch, `archivable`, tệp lưu trữ không có trong danh sách READY của wizard và không xem được thuê bao, khôi phục, sai trạng thái 409, tạo lại tệp FAILED với điều kiện cũ / mới → BUILDING → READY, điều kiện sai 400 và giữ FAILED, nhật ký ARCHIVE / UNARCHIVE / UPDATE kể cả lần bị chặn); UI headless 18/18 (tooltip lý do lỗi, menu ⋯ theo trạng thái, bấm trong menu không mở chi tiết, toast, khung Tệp đã lưu trữ, hộp thoại Sửa điều kiện & tạo lại, trang tự cập nhật khi dựng xong) và 6/6 khi gỡ `SEGMENT_MANAGE` khỏi MEMBER (BE 403, FE ẩn mọi nút; ma trận đã khôi phục).
- Mục 16 (tên ≤ 120): `SegmentNameTest` 4 test; smoke API + UI 13/13 (JSON 120 / 121 ký tự, import 121 ký tự 400 có thông báo theo `Accept-Language`, import 120 ký tự kèm khoảng trắng, trùng khác hoa thường 409; ô Tên dừng ở 120, tự điền theo tên file dài bị cắt, lỗi trùng dưới ô rồi biến mất khi sửa); chạy lại UI mục 17 sau khi sửa `Field`: 17/17.
- Mục 18(a): `MemberServiceTest` thêm 4 test (27); smoke API + UI 22/22 (3 tài khoản cùng email / SĐT: 409 khi thêm, `candidates` theo email khác hoa thường và theo SĐT trả 3 dòng có trạng thái và tư cách thành viên, không có email / SĐT, khớp username chỉ 1, thiếu `identifier` 400, MEMBER 403; popup hiện danh sách, tài khoản khoá / đang là thành viên không chọn được, chọn rồi thêm thành công).
- Mục 8: `TestWhitelistServiceTest` 5 test, `CampaignServiceTest` thêm `testSendBlockedOutsideWhitelist` (44), `RepositoryQueryValidationTest` biên dịch 4 truy vấn mới; Flyway áp V15; smoke API 34/34 (SA 200 / OWNER 403, thiếu `X-Workspace-Id` 400, chuẩn hoá `020 5555 1234` → `8562055551234`, ghi chú bỏ khoảng trắng, trùng 409, sai 400 field `isdn`, `/available` chỉ có số bật, bắn thử: số bật 200, có số tắt / ngoài danh sách / sai định dạng 400 nêu đúng số, message tiếng Anh theo `Accept-Language`, bật lại thì gửi được, PUT không gửi `enabled` giữ nguyên, đổi số thì số cũ bị chặn, xoá 200 rồi 404, nhật ký CREATE / UPDATE / DELETE kể cả lần lỗi, không có workspaceId, TEST_SEND FAILED kèm mã và SUCCESS có từng số); UI headless 37/37 (thẻ trống, lỗi định dạng / trùng dưới ô kèm toast, thêm số tắt, bật trên dòng, sửa điền sẵn, xoá có xác nhận; wizard chỉ hiện số bật, chip ↔ ô nhập, đếm 2/10, số trùng tính một lần, `020…` khớp chip, số tắt bị báo và khoá nút, gửi 2 số ra kết quả từng số × kênh, SA tắt số giữa chừng → lỗi đỏ và chip biến mất, whitelist trống → nhắc liên hệ quản trị; không lỗi JS).
- Mục 14: `NotificationServiceTest` 7 test (người nhận chờ duyệt theo ma trận và bỏ trùng, người tạo, người tạo bị khoá / không còn, lỗi ghi không lan ra, đánh dấu một / tất cả), `CampaignServiceTest` kiểm sự kiện phát ra ở gửi duyệt / duyệt / từ chối / job (45), `RepositoryQueryValidationTest` biên dịch truy vấn mới (19), `MethodSecurityPropagationTest` 3/3; Flyway áp V16; smoke API 36/36 (SSE `text/event-stream` + `X-Accel-Buffering: no` + sự kiện `ready`, không token 401, thiếu `X-Workspace-Id` 400, không là thành viên 403, chờ duyệt chỉ tới owner + admin, SSE chỉ tới người nhận, duyệt kèm `status`, từ chối kèm lý do, job Đang chạy / Hoàn thành với `actor = system`, đánh dấu đã đọc / lọc / 404 với thông báo của người khác / đánh dấu tất cả / SSE `READ`, `status` sai 400, nhân bản không sinh thông báo, đọc không ghi nhật ký); UI headless 44/44 (chuông trống, nhãn số hiện sau ~160 ms khi người khác gửi duyệt mà không tải lại trang, bấm dòng → `/approvals?focus=` và hết nhãn, chuông người tạo khi bị từ chối / được duyệt, trang lịch sử: cột, giờ tới giây, 3 tab theo URL, đánh dấu từng dòng / tất cả kèm toast, "99+" khi 120 chưa đọc, tiếng Anh, 20 mục / trang, không lỗi JS).
- Mục 7.1: `CampaignCostTest` 10 test (số tin SMS, số kỳ lặp theo ngày / tuần / tháng, `every` + `maxRuns`, trùng giờ, khung cũ, chặn trên, công thức, không có bảng giá, làm tròn), `CampaignServiceTest` thêm `costOnSave`, `budgetMax` (47); smoke API 20/20 (không có bảng giá LOCKED → 0, công thức ONCE với SMS 170 ký tự = 2 tin và phí theo thời hạn 10 %, lặp 3 ngày = 3 kỳ, Theo sự kiện = 1 kỳ, TEST lấy `testLimit`, tệp workspace khác 404, thiếu `X-Workspace-Id` 400, không token 401, lưu ghi `expectedCost` = `budget.expected` bỏ qua số FE gửi, ngân sách âm 400, lưu nháp với ngân sách thấp được, gửi duyệt 400 nêu hai con số, ngân sách bằng chi phí gửi được); UI headless 16/16 (chưa gọi API trước bước 6, 7.300 ₭ đúng công thức, tên bảng giá, bảng cách tính không có nhóm đối chứng, placeholder ngân sách, chặn gửi duyệt, chiến dịch lặp chưa có ngày kết thúc = 1 kỳ kèm lời nhắc, không có bảng giá → 0 ₭, không lỗi JS); FE `check-i18n` 1406 key. Sau mục 7.1, `./mvnw clean verify` qua 377 test, 0 lỗi.
- Mục 6: `SegmentSubtractTest` 7 test (tạo, kiểm A / B, tệp phải Sẵn sàng và cùng workspace, ước tính, dựng, tạo lại, khôi phục tệp kẹt BUILDING), `CampaignServiceTest` thêm `excludeCampaigns`, `exclusionCandidates` (49); Flyway áp V17; smoke API 44/44 (ước tính A − B và A − (B1, B2), id trùng bỏ qua, tạo → READY đúng thành viên, nhật ký, lọc `type=SUBTRACT`, tệp SUBTRACT làm A được; thiếu A / thiếu B / A trong B / 21 tệp B 400, tệp không có hoặc workspace khác 404, không là thành viên 403, B đang lưu trữ 409 nêu tên tệp, tên trùng 409; tạo lại khi B lưu trữ 409, sau khi khôi phục B thì READY và bỏ qua `conditions`; ứng viên gồm chiến dịch Đang chạy của BCD, tìm theo mã không phân biệt hoa thường, bỏ `excludeId`; lưu bỏ id trùng giữ thứ tự, chiến dịch không chạy / không tồn tại / chính nó / 21 id 400, id đã lưu giữ khi chiến dịch đó Hoàn thành, `null` giữ, `[]` xoá, nhân bản và tạo mới); UI headless 31/31 (khối Chiến dịch loại trừ: danh sách hai workspace, thêm, chip, đếm, tìm; bước tổng quan; lưu nháp ghi DB; tab Thiết lập; khung duyệt có nhãn Hoàn thành; tab Phép trừ tệp: lỗi khi chưa chọn, tóm tắt, Ước tính "Còn lại: 2", chọn B làm A thì bỏ khỏi B; tạo tệp; chi tiết A − B; tệp lỗi chỉ có Tạo lại; bộ lọc loại ở bước 2; không lỗi JS); FE `check-i18n` 1429 key.
- Mục 10: `GoalCategoryServiceTest` 4 test (chuẩn hoá mã / tên, mã sai dạng, trùng mã / tên, sửa giữ mã, `findEnabled`), `DashboardExcelServiceTest` 2 test (5 sheet theo ngôn ngữ, KPI / kỳ so sánh, chỉ chiến dịch có lúc chạy trong kỳ, gom theo nhóm / mục tiêu), `CampaignServiceTest` thêm `goalCategory` (50); Flyway áp V18; smoke API 42/42 (4 mục mặc định, SA 200 / OWNER 403, `/available` thiếu header 400, thêm / trùng mã / trùng tên khác hoa thường 409, mã sai / tên trống 400, sửa không đổi mã, tắt thì biến khỏi `/available`, nhật ký; chiến dịch chọn mục đã tắt / không có 400 `goal.categoryId`, mục đã lưu rồi bị tắt vẫn lưu được, nhân bản, bỏ chọn; xuất Excel đúng tên tệp, 5 sheet vi / en / lo, KPI khớp `/dashboard/summary`, kỳ so sánh, Top 5 chỉ tiêu đề, 91 ngày 400 envelope, nhật ký `EXPORT` có workspace, dòng mục tiêu đếm đúng chiến dịch chạy trong kỳ); UI headless 28/28 (thẻ SA: thêm, trùng mã báo dưới ô, ô Mã khoá khi sửa, tắt / bật; wizard bước 5 chọn mục, xem lại, lưu; chi tiết, khung duyệt; mục đã tắt hiện "(đã tắt)"; nút Xuất Excel tải `dashboard-BSD-<from>_<to>.xlsx`; không lỗi JS); `check-i18n` 1455 key. Sau mục 10: `./mvnw clean verify` qua 394 test (domain 269, infra 47, api 29, web 49; đếm cả lớp `@Nested`), 0 lỗi; `npm run lint` 0 lỗi, `npm run build` qua; đã xuất lại `docs/openapi.yaml` và chạy `gen:api`.
- **Sửa kèm — luồng thông báo SSE treo trình duyệt** (phát hiện khi chạy UI mục 6): Chrome giữ trang cũ trong back/forward cache cùng `fetch` của `/notifications/stream` đang mở, nên sau 5 lần chuyển trang toàn phần (gõ URL, mở link cùng tab) 6 kết nối / host bị chiếm hết và mọi request kế tiếp, kể cả tải trang, đứng chờ. `useNotificationStream` nay đóng luồng ở `pagehide` và nối lại ở `pageshow` khi trang được khôi phục từ bfcache. Kiểm: 8 lần chuyển trang rồi mở wizard → tải trong 0,5 s (trước: treo); bấm Back → trang từ bfcache nối lại đúng 1 luồng.

### Phản hồi bổ sung — 18/12/2026

| # | Yêu cầu | Đã làm | Còn lại |
|---|---|---|---|
| P2 | Thông báo duyệt chiến dịch: 3 popup theo thời gian chạy (Ngay lập tức, Theo lịch, Theo chu kỳ), có tiêu đề xác nhận và thông tin lịch chạy. | FE: `ReviewDialog` nhận `campaignId`, tải chi tiết chiến dịch và chọn tiêu đề / mô tả theo `schedule.type` (`approval.confirm.{now,once,recurring}*`). Khung lịch chạy: kiểu chạy, bắt đầu, kết thúc, các khung thời gian (chu kỳ), giờ im lặng, và dòng "chạy ngay khi duyệt" / "chạy lúc …". Dùng ở trang Phê duyệt và khối Phê duyệt nhanh của Dashboard. Không đổi BE. | — |
| P3 | Cấu hình gửi tin: tách SMS, USSD, WhatsApp thành 3 bản ghi riêng, chi tiết từng loại có thông tin riêng. Người dùng chốt: mỗi đầu số một kênh; 3 tab con; USSD chưa kết nối, chỉ thông tin; WhatsApp kết nối qua WhatsApp Cloud API của Meta. | Migration **V19**: cột `CHANNEL` (một kênh, không đổi sau khi tạo) thay `CHANNELS`; duy nhất theo `(CHANNEL, LOWER(CODE))`; bản ghi cũ nhiều kênh được tách (bản gốc giữ kênh đầu theo SMS → USSD → WhatsApp, kênh còn lại thành bản sao cùng phạm vi workspace và chính sách, chỉ bản SMS giữ gateway); cột `WA_*` (Phone Number ID, WABA ID, phiên bản Graph API, access token mã hoá bằng `SecretCipher`). BE: SMS giữ loại + gateway; USSD luôn Đầu số ngắn, không có kết nối (kiểm kết nối → 400 `ussdNoConnection`); WhatsApp luôn Brandname, kiểm kết nối = `GET` chỉ đọc tới Graph API (`WhatsAppCloudProbe`, không gửi tin), token không bao giờ trả về (`hasAccessToken`), để trống khi sửa thì giữ, đổi số / phiên bản / token thì xoá kết quả kiểm cũ. Kiểm đầu số khi gửi duyệt, xoá (`SENDER_IN_USE`) và `/available` tra theo kênh của hành động + mã. FE `/admin/sending` tab Đầu số: 3 tab con có đếm số bản ghi, nút thêm và mô tả theo kênh; drawer hiện kênh cố định, ô Loại chỉ chọn được ở SMS, USSD ẩn tab Kết nối, WhatsApp có form Cloud API. | Gửi tin WhatsApp thật qua Cloud API và gateway USSD thuộc engine đợt 3 (chưa có đặc tả gateway USSD). Chiến dịch vẫn lưu `senderId` là mã, tra theo (kênh, mã). |
| P4 | Báo cáo thuê bao hằng ngày `all_report_stl_new` (ảnh chụp theo ngày, khoá `isdn`): tạo bảng riêng, đổ dữ liệu vào, tệp khách hàng lấy dữ liệu ở đó thay vì OCS. Người dùng chốt: bỏ cột định danh cá nhân; giữ N ngày, partition theo `day`; nạp bằng cả tiến trình đồng bộ lẫn SUPER_ADMIN tải CSV; mở rộng thuộc tính tệp theo cột thật. | Migration **V20**: `LADS_SUBSCRIBER_SNAPSHOT` (`PARTITION BY LIST (DAY)`, khoá `(DAY, ISDN)`, 272 cột nguồn trừ 14 cột định danh), sổ ngày `…_DAY`, bảng giá trị `…_VALUE` (top 200), `LADS_SEGMENT.SNAPSHOT_DAY`; cách nạp đồng bộ mới `DAY_PARTITION`. Gói `domain/subscriber` (`SnapshotWriter`, `SubscriberSnapshotStore`, `SubscriberSnapshotService`, `CsvRecordReader`). Tệp QUERY và điều kiện hành trình đọc ngày mới nhất; `snapshotDay` trên tệp và `/segments/estimate`; `GET /segments/subscriber-snapshot`. Màn mới `/admin/subscriber-data` (SUPER_ADMIN: danh sách ngày + tải `.csv` / `.csv.gz`); form tiến trình đồng bộ có nút "Bảng ảnh chụp thuê bao". `/segment-attributes`: 48 trường, 8 nhóm, giá trị gợi ý lấy từ dữ liệu. Hợp đồng §22. | Tạm làm: giữ 7 ngày (env `UNICAMPAIGN_SUBSCRIBER_RETENTION_DAYS`); bảng `lads_subscriber_profile` giữ nhưng không dùng; điều kiện cũ trên `device_type` / `is_smartphone` / `province` / `package` / `g_volume_gb` không còn hợp lệ khi tạo / dựng lại tệp; giới hạn tải 10MB (nén `.gz`). **Cần PO xác nhận** nhãn suy từ tên cột: `is_15c3d`, `num_register_day`, `infras_data_4g/5g`, đơn vị `v_duration`, `g_volume`; nghĩa mã `act_status`, `cust_type_id`, `vip` (cột `vip` có trong nguồn nhưng chưa đưa vào thuộc tính tệp). `lads_stg_f013` cũng phải lưu ISDN dạng `856…` để điều kiện sự kiện khớp (đã làm ở P5). |
| P5 | Đọc bảng định nghĩa `Datalake data tables.xlsx` cùng mẫu `f013_vas_month_stream.csv` và `mtx_items_stream.csv`, rồi ánh xạ các trường dữ liệu nghiệp vụ đúng định nghĩa. | Tài liệu đối chiếu `docs/datalake_mapping.md`. Sửa 13 nhãn lệch định nghĩa, ví dụ `data_package` "Chu kỳ gói data" → "Gói data đang dùng", `act_status`, `product_code`, `t_org_charge`, `balance_basic`; bỏ đơn vị tự đặt "(MB)". Thêm 18 thuộc tính lọc có định nghĩa (`status`, `t_prom_charge`, `g_org_charge`, `g_tot_charge`, 11 `bal_*`, `model`, `laostv_volumeup/down`): `/segment-attributes` có 66 trường. **V21**: cột `STATUS` thành chữ, vì Datalake khai báo string. Bảng thành viên tệp dùng đúng tên trường, bỏ nhãn "Data (GB)" sai đơn vị. **Sửa lỗi**: đồng bộ vào `lads_stg_*` tự chuẩn hoá `isdn` về `856…`; trước đây f013 (`20…`) không bao giờ khớp ảnh chụp. Test mới `SnapshotAttributeColumnsTest` đối chiếu thuộc tính với cột V20 / V21. | Chưa làm `special_package` (cần phép "chứa") và `device_type` (trường dự phòng, nguồn trống). U-Money (`mtx_items_stream`) mới có ánh xạ đề xuất, chưa có bảng staging hay điều kiện. f013 chưa lưu `action_no` / `sub_type` / `baltype`. **Cần PO trả lời** Q1–Q9 ở `docs/datalake_mapping.md` §4: mã `act_status` / `status`, `data_package` khác `real_package_data`, đơn vị lưu lượng / số dư, `infras_data_4g` là số hay hạ tầng, gia hạn và `action_no` có tính là đăng ký VAS không, U-Money dùng cho điều kiện nào. File mẫu `mtx_items_stream.csv` đã qua Excel nên các số dài bị đổi sang dạng `E+`; cần bản xuất thẳng. |
| P6 | (19/12) Tệp khách hàng > bộ lọc Loại: làm rõ các lựa chọn. Hai loại "Theo sự kiện" (`EVENT`) và "Từ kết quả chiến dịch" (`CAMPAIGN_OUTCOME`) có trong SRS UC-10 nhưng không có cách tạo (engine đợt 3 mới sinh), nên lọc theo chúng luôn ra rỗng. Người dùng chốt: ẩn hai loại này. | FE: hằng `SEGMENT_FILTER_TYPES` (`types.ts`) = Từ thuộc tính, Từ file, Phép trừ tệp, dùng chung cho bộ lọc `/segments` và bộ lọc Bước 2 wizard. Cột Loại và BE (`?type=`) vẫn nhận đủ 5 loại. | Lệch SRS UC-10 (bảng bộ lọc ghi 4 loại: có `EVENT` / `CAMPAIGN_OUTCOME`, thiếu Phép trừ tệp): nhờ BSD sửa SRS. Thêm lại hai loại vào hằng khi đợt 3 sinh được tệp đó. |
| P7 | (19/12) Kiểm tra điều kiện dừng được ghi nhận ở đâu và lấy dữ liệu theo từng điều kiện. | Chỉ kiểm, không sửa. Cấu hình nằm trong JSON chiến dịch (`goal`: `stopOnGoal`, `maxNoResponse`, `conditions`, `attributionWindowDays`; `budget.max`; `sendConditions` từng hành động), cú pháp kiểm khi gửi duyệt. Chưa có bảng nào ghi lượt gửi, mốc vào hành trình, click, phản hồi, chuyển đổi hay chi phí thực tế (V1–V21), nên ngoài hết `endAt` (`CampaignLifecycleJob`) chưa điều kiện dừng nào chạy. Nguồn đánh giá khi có engine: thuộc tính → `lads_subscriber_snapshot` ngày mới nhất (trễ 1 ngày, chỉ thấy trạng thái); `vas_registered` → `LADS_STG_F013` với `sta_datetime ≥` mốc vào hành trình. | Đợt 3 cần: bảng thuê bao × chiến dịch (mốc vào hành trình, lúc đạt mục tiêu, số lần không phản hồi, lý do dừng), nhật ký gửi (trạng thái, chi phí), bảng click link tracking; API import file kết quả cho `MANUAL_FILE`. **Cần PO trả lời**: "không phản hồi" là gì (không click / không nhắn lại / không chuyển đổi); định dạng file kết quả; điều kiện thuộc tính trong mục tiêu là "đang ở trạng thái" hay "chuyển sang trạng thái" sau khi nhận tin. |
| P8 | (19/12) Tệp khách hàng: lọc theo số điện thoại (vd `isdn = 856…`). | Thuộc tính mới `isdn` "Số thuê bao" (nhóm Hồ sơ, đầu danh sách; cũng dùng được ở điều kiện hành trình). Phép bằng / khác / thuộc (nhiều số cách dấu phẩy, ≤ 200). `SegmentSqlBuilder` chuẩn hoá từng giá trị bằng `IsdnNormalizer` nên `020 5555 1234`, `2055551234`, `+856…` khớp cùng thuê bao; không phải số → 400 dưới ô giá trị. Ô nhập có gợi ý cách nhập. `/segment-attributes` 67 trường. | Danh sách dài hơn 200 số vẫn nên dùng import file. |
| P9 | (19/12) Wizard > Bắn tin thử báo "Chưa kết nối gateway SMS — tin thử chưa được gửi" dù server đã cấu hình đầu số SOAP. | Nguyên nhân: bắn thử chiến dịch là hàm giữ chỗ, luôn trả FAILED. Nay gửi thật: SMS đi qua gateway SOAP sendMT của đầu số đã chọn (cùng đường "Gửi tin thử" của đầu số), với nội dung **đang soạn** trong wizard (`actionGroups`, chưa cần lưu). Bỏ nhóm đối chứng; quà viễn thông không cộng; Email / WhatsApp / USSD báo chưa hỗ trợ. Từng số × tin có SENT / FAILED kèm lý do. **Tạm làm:** `{{chữ}}` gửi thành "chữ URL" (URL gốc, chưa đếm click). | PO: tin thử có cần cộng quà thật qua CGGW không? Link trong SMS thật nên gửi dạng nào (URL gốc, link rút gọn qua trang chuyển hướng)? Đầu số dùng SMPP / HTTP khi nào có đặc tả gửi? |
| P10 | (19/12) Chiến dịch đang chạy nhưng không có tin nào được gửi; gửi bằng SMS gateway; trước mắt chỉ gửi cho một số được chỉ định. | Nguyên nhân: chưa có bộ máy gửi, RUNNING chỉ là trạng thái. Nay có bộ máy gửi bản đầu (V22, contract §23): chiến dịch STATIC vào RUNNING được lập danh sách một lần (tệp lúc lập, Thử nghiệm lấy `testLimit` số đầu, chia nhóm theo %, bỏ nhóm đối chứng, mỗi hành động SMS một tin, hạn = lúc lập + "chờ X phút"), rồi gửi qua gateway SOAP sendMT của đầu số. Áp khung giờ không gửi (chiến dịch + đầu số / chung), hạn mức ngày, TPS, gửi lại khi chưa tới được gateway, chiến dịch loại trừ; tạm dừng thì chờ, kết thúc / huỷ thì bỏ tin chờ. Báo cáo chiến dịch (đã gửi, lỗi, tỉ lệ gửi nhóm, theo ngày), dashboard (KH đã tiếp cận, xu hướng, kênh SMS), Excel dashboard và "Đã gửi hôm nay" của đầu số lấy số thật. **Chỉ gửi số trong whitelist:** chế độ mặc định `WHITELIST` chỉ gửi tới số đang bật trong whitelist bắn thử (số được chỉ định đã có trong whitelist trên server); số khác bỏ qua (SKIPPED, không gửi lại khi đổi chế độ). Số điện thoại không ghi trong code. **Tạm làm:** lịch Theo chu kỳ chỉ gửi một lần mỗi thuê bao × hành động; `sendMTResult` khác 0 và lỗi hết thời gian chờ → lỗi, không gửi lại; TPS mặc định 10 tin/giây mỗi đầu số; `{{chữ}}` → "chữ URL" như P9; chưa xử lý Email / WhatsApp / USSD, quà viễn thông, chiến dịch theo sự kiện, điều kiện hành trình, mục tiêu, ngân sách. | PO: khi nào chuyển sang gửi mọi thuê bao (`ALL`)? TPS thật của gateway SOAP? Nghĩa các mã `sendMTResult` khác 0 — mã nào nên gửi lại? Hết thời gian chờ có gửi lại không (rủi ro khách nhận hai lần)? Lịch Theo chu kỳ: gửi lại mỗi khung (đếm `maxRuns`) hay một lần? Gateway có báo nhận (DLR) không? Chi phí thực tế = tin SENT × đơn giá báo giá? Hiển thị: CP00024 ghi "Ngay bây giờ" nhưng vẫn hiện thời gian bắt đầu 20/12/2026 09:00 — cần xem lại (chưa sửa). |

**Kiểm tra P2, P3**
- P2: `tsc -b`, lint, `check-i18n`, build; UI headless 23/23 (3 loại lịch ở trang Phê duyệt và Dashboard, nội dung khung lịch) và 7/7 với en / lo.
- P3: `SenderNumberServiceTest` 31 test (USSD không gateway, kênh cố định khi sửa, cùng mã khác kênh, WhatsApp: tạo, để trống = chưa cấu hình, giá trị sai, giữ / xoá token, kiểm kết nối), `CampaignServiceTest` 50, `WhatsAppCloudProbeTest` 5 (fake `HttpServer`: OK, token sai (190) / thiếu quyền (10) → AUTH_FAILED, id không tồn tại (100) → REJECTED, phản hồi không phải JSON → PROTOCOL_ERROR, cổng đóng, `toString` không lộ token), `RepositoryQueryValidationTest` 20. Flyway áp V19 trên cụm PostgreSQL tạm (lần đầu lỗi vì xoá ràng buộc duy nhất sau khi chèn bản sao, đã sửa thứ tự; PostgreSQL rollback nên không để lại dữ liệu dở). Smoke API với Graph API giả: tách V19 đúng, tạo WhatsApp không trả token, cùng mã khác kênh được, trùng mã cùng kênh khác hoa thường 409, lỗi kiểm dữ liệu, kiểm kết nối OK / AUTH_FAILED, giữ token khi để trống, USSD kiểm kết nối 400, PUT không đổi kênh, `/available` theo kênh và workspace, `SENDER_IN_USE`, nhật ký "Thêm đầu số WHATSAPP …" không chứa token. UI headless 24/24 (vi / en / lo: 3 tab con, cột theo kênh, drawer USSD không có Kết nối, form WhatsApp, lỗi dưới ô).
- Sau P2, P3: `./mvnw clean verify` qua 408 test (domain 278, infra 52, api 29, web 49), 0 lỗi; `npm run lint` 0 lỗi, `npm run build` qua, `check-i18n` 1493 key; đã xuất lại `docs/openapi.yaml` và chạy `gen:api`.

**Figma:** cập nhật sau khi commit — popup duyệt (3 loại lịch, cả Phê duyệt nhanh ở Dashboard) và tab Đầu số / drawer đầu số của `/admin/sending`.

### Yêu cầu bổ sung — 21/12/2026

| # | Yêu cầu | Đã làm | Còn lại |
|---|---|---|---|
| 21/12-4 | Khi chạy chương trình bị lỗi hoặc hết thời gian khuyến mại thì gửi mail cho người tạo và người phê duyệt. Người dùng chốt: SUPER_ADMIN cấu hình máy chủ SMTP trên màn quản trị; "lỗi" = có tin gửi lỗi, gom theo khoảng (mặc định 1 giờ). | V25, contract §26. Tab "Email cảnh báo" ở `/admin/sending`: máy chủ SMTP (mật khẩu mã hoá), người gửi, link web, ngôn ngữ thư, bật / tắt từng loại cảnh báo, khoảng gom lỗi; kiểm tra kết nối, gửi thư thử, nhật ký thư (xem nội dung). Thư báo lỗi: mỗi chiến dịch tối đa một thư mỗi khoảng, nêu số tin lỗi và 5 nguyên nhân chính. Thư hết thời gian: một lần khi chiến dịch chuyển Hoàn thành. Người nhận = người tạo + người duyệt gần nhất, theo email tài khoản. Thư xếp hàng rồi gửi nền, lỗi thì thử lại 3 lần. **Khác SRS:** BR-23.4 ghi "không gửi email" — yêu cầu này thay câu đó cho hai loại thư trên. | PO: máy chủ SMTP của Unitel (địa chỉ, cổng, tài khoản)? Có gửi thêm cho người khác (OWNER workspace, danh sách cố định)? "Hết thời gian khuyến mại" hiện hiểu là chiến dịch hết `endAt`; có cần báo trước khi hết không? |
| 21/12-6 | Kiểm tra tổng số khách hàng thoả điều kiện chiến dịch ở các thời điểm khác nhau. Người dùng chốt: hiển thị số khách hàng dự kiến của lần gửi tin tiếp theo. | Contract §27. Thẻ "Lần gửi tin tiếp theo" trên trang chi tiết chiến dịch: thời điểm dự kiến, số khách hàng và tin SMS dự kiến, phần bị trừ (nhóm đối chứng, chiến dịch loại trừ, ngoài whitelist), tự làm mới mỗi phút. Đã lập danh sách gửi thì đọc tin còn chờ; chưa lập thì ước tính từ tệp như bộ máy gửi tin. Tệp lọc theo thuộc tính có thêm số thoả điều kiện trên ngày dữ liệu mới nhất. | Chưa tính khung giờ không gửi / hạn mức / TPS của đầu số vào thời điểm. Lịch Theo chu kỳ vẫn chỉ một lần (P10), nên chưa có "các lần sau". |
| 21/12-5 | Khi click tạo chiến dịch, bỏ dropdown popup và vào thẳng màn hình Tạo chiến dịch. | Nút "Tạo chiến dịch" (danh sách, chi tiết nhóm) mở thẳng `/campaigns/new`; hình thức Chính thức / Thử nghiệm chọn ở bước 1 của wizard, mặc định Chính thức. | — |
| 21/12-TT | (Yêu cầu thêm cùng ngày) Tạo tệp khách hàng làm màn riêng, không hiển thị popup. | Trang `/segments/new` (quyền SEGMENT_MANAGE): thông tin tệp, chọn nguồn bằng 3 thẻ (thuộc tính thuê bao / file Excel / phép trừ tệp), thanh Huỷ / Tạo tệp dính đáy; tạo xong mở trang chi tiết tệp. Hộp thoại cũ bị bỏ; link cũ `/segments?create=1` chuyển sang trang mới. | — |
| 21/12-NC | Đặc tả "Nhóm chiến dịch & Chuỗi chiến dịch kế thừa (trigger tự động)": quản lý nhóm, cây chiến dịch dễ hiểu, chiến dịch kế thừa từ kết quả chiến dịch khác trong nhóm. Người dùng chốt phạm vi: (A) nhóm làm đủ; (B) chuỗi chỉ làm phần thiết kế, chưa làm bộ máy chạy chuỗi. | V23, contract §25. **Nhóm:** mô tả, xoá mềm (chiến dịch về "Không thuộc nhóm"; còn chuỗi chưa kết thúc thì chặn, P-07), tên duy nhất không phân biệt hoa thường / dấu, tìm không dấu; tab "Nhóm chiến dịch" (thanh trạng thái theo màu, sắp xếp, tìm), màn Chi tiết nhóm `/campaigns/groups/:id` với hai chế độ xem **Danh sách** (cây thụt lề, đường nối) và **Cây** (sơ đồ khối, mũi tên nguồn → kế thừa có nhãn đối tượng), thêm chiến dịch có sẵn (≤ 100 / lần), gỡ khỏi nhóm, tạo chiến dịch trong nhóm. Danh sách chiến dịch: lọc nhóm / "Chưa thuộc nhóm", lọc nhiều trạng thái, cột Nhóm, sắp xếp theo bắt đầu / kết thúc / ngày tạo. Wizard: ô Nhóm tìm + tạo nhanh, khoá khi mở từ Chi tiết nhóm hoặc chiến dịch thuộc chuỗi. **Chuỗi:** chiến dịch kế thừa (nguồn, gốc, đối tượng Chưa đạt / Đạt mục tiêu / Gửi WhatsApp lỗi), lịch tương đối "Sau khoảng thời gian" / "Ngày cố định trong kỳ" theo kỳ của gốc với xem trước 4 kỳ và lưới ngày, mục tiêu lấy theo gốc, "Lưu và tạo chiến dịch kế thừa (tiếp)"; gửi duyệt cả chuỗi (P-01), gói duyệt chuỗi ở màn Phê duyệt (duyệt / từ chối cả gói, 409 khi gói vừa đổi), tạm dừng / tiếp tục / dừng / nhân bản chuỗi ở gốc (P-02/03/04/08), khoá sửa khi đã duyệt (P-06), rút chuỗi khi lưu nháp lúc chờ duyệt (P-05), nhãn "Cần sửa" khi nguồn đổi (P-09, "Vẫn lưu" = `confirmAffected`), thẻ "Chuỗi kế thừa" ở Chi tiết chiến dịch. 9 mã audit mới. | **P11 — bộ máy chạy chuỗi (chưa làm):** chốt tệp của chiến dịch kế thừa lúc chạy từ kết quả lần chạy nguồn cùng kỳ (chưa đạt / đạt mục tiêu cần đánh giá mục tiêu — P7; gửi WhatsApp lỗi cần gửi WhatsApp thật — P3), kích hoạt đợt theo kỳ của gốc, bỏ qua kỳ khi tạm dừng, chuyển Hoàn thành khi hết kỳ. Trước khi có P11, chiến dịch kế thừa đã duyệt nằm ở Chờ lịch chạy (không có ngày bắt đầu riêng, không có tệp) tới ngày kết thúc của gốc và không gửi tin nào. **Cần PO trả lời:** (1) nguồn hợp lệ chặt hơn IN-03 — nguồn phải là chiến dịch độc lập Nháp / Bị từ chối hoặc thành viên chuỗi còn sửa được (không lấy chiến dịch đã chạy làm nguồn); (2) nhật ký: ghi một dòng audit cho mỗi thao tác chuỗi (`SUBMIT_CHAIN`, `PAUSE_CHAIN`…) trên gốc, không ghi riêng từng chiến dịch như đặc tả; (3) giới hạn số tầng / số chiến dịch của một chuỗi; (4) TEST trong chuỗi: `testLimit` áp mỗi lần chạy hay cả chuỗi. |

### Checklist 24/12/2026 (đối chiếu SRS)

| # | Yêu cầu | Đã làm | Còn lại |
|---|---|---|---|
| 24/12-5 | Chạy thử lấy khách ngẫu nhiên | Mẫu `testLimit` số xếp theo md5(isdn:mau:campaignId): ngẫu nhiên nhưng cố định theo chiến dịch | — |
| 24/12-7.2 | Đã chi thực tế và tự dừng khi chạm ngân sách (BR-06.16) | V34: mỗi tin ghi đơn giá, số phần SMS, chi phí; báo cáo `totals.spent` thật; kiểm trước mỗi tin, chạm trần → chiến dịch Hoàn thành, lịch sử `AUTO_STOP`, thông báo `CAMPAIGN_AUTO_STOPPED` (contract §19) | Hệ số công thức chi phí dự kiến (Q7.x) |
| 24/12-11 | Chạy lại chiến dịch (BR-08.8) | V35, contract §6 (dưới bảng chiến dịch): tệp thuê bao gửi lỗi + Nháp "(chạy lại)" phải gửi duyệt; menu ⋯, dòng "Chạy lại từ" | Q11.6 |
| 24/12-9 | Quy tắc chống làm phiền (BR-06.15, BR-06.18, BR-21.6) | V36, contract §32: danh sách không gửi (5 loại, nhập tay / import), Frequency Cap ngày / tuần, mã ACT_STATUS bị chặn, đầu số Unitel; tab "Chống làm phiền" ở `/admin/sending`. Mặc định tắt hết | Opt-out qua MO, loại trùng liên workspace, chống tặng lặp X ngày; tham số N / M / X (Q9.1–Q9.12) |
| 24/12-16a | Import tệp: lọc ngoài Unitel / rời mạng / khoá 2 chiều (BR-11.7 ý 3) | Dùng chung cấu hình §32; `importStats.filtered`, chi tiết tệp có dòng "Bị lọc" | File dòng lỗi (16c); danh sách đầu số và mã ACT_STATUS chính thức (Q16.1, Q9.5) |
| 24/12-10 | Dashboard: chi phí, top chiến dịch, theo nhóm / mục tiêu, doanh thu (UC-04 trường 12–15) | Contract §33: khối Chi phí và hiệu quả, Top 5 (tạm theo tỷ lệ gửi thành công), Hiệu quả theo nhóm / mục tiêu (Đã chi thật), khối Doanh thu và hành vi thuê bao "Chưa có dữ liệu" | Doanh thu / ARPU, kích hoạt lại, nâng gói, app (Q10.2); xếp Top theo ROI (Q10.9); Excel dashboard chưa có Đã chi |

### Mâu thuẫn cần chốt

Chỗ SRS_UniCampaign khác quyết định đã có, khác code hiện tại, hoặc tự mâu thuẫn. Chưa sửa theo SRS ở các điểm này.

| # | SRS nói | Hiện tại / quyết định trước | Đề xuất |
|---|---|---|---|
| M1 | UC-07: biểu đồ của tab Báo cáo chiến dịch lọc theo chu kỳ **Ngày / Tuần / Tháng**, không có Từ ngày – Đến ngày. | Người dùng chốt 17/12: mọi bộ lọc thời gian dùng chung mẫu 1 / 7 / 30 ngày + khoảng ngày (tham số `bucket` đã bỏ). | Giữ quyết định 17/12, nhờ BSD sửa SRS; hoặc thêm lại chu kỳ Tuần / Tháng cạnh bộ lọc ngày. |
| M2 | Vấn đề tồn đọng #1 nhắc tham số cá nhân hoá `{{name}}`, `{{isdn}}`, `{{package}}` trong nội dung. | Người dùng chốt 17/12: nội dung chỉ có `{{văn bản hiển thị}}` của link tracking, không có tham số cá nhân hoá. | Giữ quyết định 17/12, báo BSD. |
| M3 | BR-02.2: workspace Đã khoá chặn **mọi** người dùng, kể cả SUPER_ADMIN; SA chỉ thấy nó ở trang Quản trị workspace để mở khoá. | SUPER_ADMIN vẫn mở được workspace đã khoá (chỉ người không phải admin bị 403). | Hỏi PO rồi sửa `PermissionEvaluator` và `/me` nếu đồng ý. |
| M4 | BR-14.3: mọi workspace luôn có ≥ 1 OWNER ACTIVE. | Dữ liệu demo `DevDataSeeder` tạo workspace BCD không có OWNER, cố ý để thử trường hợp này. | Giữ cho môi trường dev; không ảnh hưởng prod. Nếu cần, gán OWNER cho BCD trong seeder. |
| M5 | BR-06.4 chỉ nêu 160 / 153 ký tự mỗi tin (GSM-7). | Tin tiếng Lào / tiếng Việt có dấu là UCS-2: 70 / 67 ký tự mỗi tin. Bộ đếm FE hiện theo 160 / 153. | Hỏi BSD có tính UCS-2 cho chi phí và giới hạn 459 không. |
| M6 | Vấn đề tồn đọng #3: thống nhất mật khẩu tối thiểu 8 ký tự, chưa chốt. | FE yêu cầu 8, BE nhận từ 6. | Chờ PO; khi chốt chỉ sửa một hằng số ở BE. |
| M7 | BR-06.6: chi phí nhóm = (KH × % phân bổ / 100) × Σ(Đơn giá × Số tin × Số kỳ) **+ Phí theo thời hạn** — phí nằm ngoài phép nhân số KH. | Bảng giá có `timePrice` (Kip hoặc % đơn giá) theo loại hành động; hành động quà có `validityDays`. Tạm làm theo câu chữ: cộng phí một lần cho mỗi hành động của nhóm. | Hỏi PO / BSD: phí theo thời hạn tính một lần cho cả nhóm, cho mỗi KH, hay × số ngày hiệu lực? Khi chốt chỉ sửa `CampaignCostCalculator`. |

## 1. Nguyên tắc

- **Hiện trạng đã kiểm trong code.** Phần "Hiện trạng" của mỗi mục được kiểm trực tiếp trong code, dẫn `đường-dẫn:dòng` tại commit trên. Code đổi sau đó thì số dòng có thể lệch.
- **Không tự quyết nghiệp vụ.** Quy tắc nào SRS/PYC chưa nói rõ thì ghi thành câu hỏi `Qx.y`. Phần đó chỉ chuẩn bị kỹ thuật; logic nghiệp vụ chưa viết cho tới khi PO trả lời. Nếu có nhiều phương án, tài liệu liệt kê cả mà không chọn.
- **Đề xuất kỹ thuật có thể đổi.** Với lựa chọn thuần kỹ thuật (tên bảng, tên mã lỗi, cách lưu), tài liệu đưa đề xuất; team đổi được.
- **Checklist chung.** Mọi thay đổi theo checklist ở [mục 6](#6-checklist-chung-cho-mỗi-thay-đổi), gồm cả việc cập nhật Figma sau khi commit.

**Ký hiệu**

| Ký hiệu | Nghĩa |
|---|---|
| ✅ | đã có |
| 🟡 | có một phần |
| ❌ | chưa có |
| ⛔ | phụ thuộc engine gửi tin đợt 3 hoặc nguồn dữ liệu BI chưa có |

**Cỡ việc** (ước lượng thô, chỉ phần code BE + FE, chưa gồm QA và Figma):

| Cỡ | Thời gian |
|---|---|
| S | ≤ 1 ngày |
| M | 2–4 ngày |
| L | ≥ 1 tuần |

## 2. Bối cảnh ảnh hưởng tới cả kế hoạch

1. **SRS V1.0 không mô tả phần lớn 20 mục.** SRS không có các phần sau, vì vậy các mục này đến từ PYC/QA và quy tắc chi tiết phải chốt với PO:
   - quy trình duyệt chiến dịch, vòng đời trạng thái;
   - đổi mật khẩu, bắn tin thử;
   - chống làm phiền, loại trừ giữa tệp/chiến dịch;
   - chuông thông báo, ma trận quyền.

   SRS chỉ có quy tắc cụ thể ở 4 chỗ:
   - Dashboard SuperAdmin so với tuần trước (3.1).
   - Giới hạn chạy thử mặc định 10 KH (3.2.1.3).
   - Import tệp: xlsx/xls, cần ít nhất 1 dòng hợp lệ, có số hợp lệ/lỗi và cờ file lỗi (3.5.1.1).
   - Quy tắc thành viên cơ bản (3.4).
2. **Chưa có engine gửi tin (đợt 3).**
   - Không có bảng người nhận theo chiến dịch, nhật ký gửi, delivery hay chi phí thực tế. Mọi số liệu gửi, chi phí và chuyển đổi hiện bằng 0.
   - Các mục 5, 6, 7.2, 9 và một phần mục 10 chỉ làm trước được phần cấu hình và dữ liệu. Logic thực thi phải gắn vào engine.
   - LaoAds (`D:\laoads`, chỉ đọc) đã có bảng `LADS_CAMPAIGN_RUN / TARGET / MESSAGE` và khuôn loại trừ khi nạp người nhận (`StopConditions`, `CampaignRunner`). Nên port các phần này khi dựng engine.
3. **Dữ liệu thuê bao chưa đủ.**
   - Từ V20 (P4) tệp QUERY đọc `lads_subscriber_snapshot`: ảnh chụp theo ngày, giữ N ngày gần nhất (mặc định 7), nạp bằng tiến trình đồng bộ `DAY_PARTITION` hoặc SUPER_ADMIN tải CSV. Các môi trường chưa nạp ngày nào. `lads_subscriber_profile` cũ giữ nhưng không dùng.
   - Bảng này có cột `VIP` và `CUST_TYPE_ID` nhưng chưa rõ nghĩa từng mã; không có cột rời mạng.
   - Các chỉ số như "kích hoạt lại", "ARPU tăng thêm", hay việc lọc thuê bao rời mạng đều cần thêm luồng đồng bộ BI.

## 3. Tổng hợp

| # | Mục | Hiện trạng | Phụ thuộc | Câu hỏi | Cỡ | Giai đoạn |
|---|---|---|---|---|---|---|
| 1 | Bộ lọc thời gian dashboard | 🟡 có date picker, mặc định 7 ngày; tối đa đang là 365; so sánh kiểu "đầu kỳ" | — | Q1.1–Q1.4 | S–M | 1 |
| 2 | Vòng đời trạng thái | 🟡 (c) đã có; (a), (b) chưa | — | Q2.1–Q2.6 | M | 1 / 2 |
| 3 | Đổi mật khẩu | 🟡 nút chưa xét ô "Nhập lại" | — | Q3.1–Q3.2 | S | 1 |
| 4 | Trang đăng nhập | 🟡 đã gọn một lần (17/12) | — | Q4.1 | S | 1 |
| 5 | Chạy thử lấy ngẫu nhiên | ✅ (24/12/2026) mẫu ngẫu nhiên cố định theo chiến dịch | — | Q5.1–Q5.3 | S (+ engine) | 3 |
| 6 | Chiến dịch loại trừ, A−B | ❌ | ⛔ phần đối soát | Q6.1–Q6.6 | M + engine | 2 / 3 |
| 7 | Chi phí dự kiến, ngân sách tối đa | 🟡 công thức thiếu 3 hệ số; ✅ Đã chi + tự dừng (V34, 24/12/2026) | — | Q7.1–Q7.9 | M + M | 2 / 3 |
| 8 | Bắn tin thử chỉ tới whitelist | ❌ | — | Q8.1–Q8.3 | M | 2 |
| 9 | Quy tắc chống làm phiền | 🟡 (V36, 24/12/2026) danh sách không gửi, Frequency Cap, ACT_STATUS, đầu số; ❌ opt-out MO, liên workspace, tặng lặp | ⛔ tham số BSD + MO | Q9.1–Q9.8 | L | 3 |
| 10 | Bổ sung Dashboard tổng quan | 🟡 (24/12/2026) chi phí, Top, theo nhóm / mục tiêu; ❌ doanh thu / hành vi thuê bao | ⛔ BI | Q10.1–Q10.5 | L | 2 / 3 |
| 11 | Chạy lại chiến dịch | ✅ (V35, 24/12/2026) | — | Q11.1–Q11.5 ✅, Q11.6 | M | 2 |
| 12 | Gom 3 nút vào menu ⋮ | ❌ (đã có `DropdownMenu`) | — | Q12.1–Q12.3 | S | 1 |
| 13 | Popup huỷ: nút "Đóng" | ❌ (nút đang ghi "Huỷ") | — | — | S | 1 |
| 14 | Chuông thông báo | 🟡 chuông chỉ liệt kê chiến dịch chờ duyệt | — | Q14.1–Q14.4 | L | 2 |
| 15 | Lưu trữ tệp KH, tệp thất bại | 🟡 có trạng thái, chưa có thao tác | — | Q15.1–Q15.3 | M | 2 |
| 16 | Import tệp KH: lọc, thống kê, file lỗi | 🟡 (a) lọc đầu số / ACT_STATUS (V36), (b) thống kê; ❌ (c) file lỗi | (a) cần danh sách chính thức | Q16.1–Q16.5 | M | 2 |
| 17 | Validate workspace | 🟡 | — | Q17.1–Q17.4 | S–M | 2 |
| 18 | Quản lý thành viên | 🟡 | — | Q18.1–Q18.4 | M | 2 |
| 19 | Bộ lọc nhật ký | 🟡 phần lớn đã có | — | Q19.1–Q19.3 | S | 1 |
| 20 | Tách quyền | ❌ | — | Q20.1–Q20.3 | M | 2 |

## 4. Chi tiết từng mục

> Hiện trạng và phương án ở mục này viết trước khi đọc SRS_UniCampaign. Chỗ nào khác SRS thì làm theo SRS: xem cột "Trả lời" ở [mục 7](#7-bảng-câu-hỏi-chờ-po-trả-lời), [Tiến độ](#tiến-độ) và [lộ trình](#5-lộ-trình-đề-xuất). Ví dụ: nhân bản vẫn ghi `CREATE` (không thêm `DUPLICATE`); thông báo đẩy tức thời (không polling); mọi thao tác chiến dịch vào menu ⋯.

Đường dẫn viết tắt:

| Viết tắt | Đường dẫn |
|---|---|
| `BE/` | `unicampaign-backend/` |
| `FE/` | `unicampaign-web/src/` |
| `CS` | `BE/unicampaign-domain/.../domain/campaign/CampaignService.java` |
| `MIG/` | `BE/unicampaign-infra/src/main/resources/db/migration/` |

### Mục 1 — Dashboard theo bộ lọc thời gian

**Yêu cầu**
- Date picker chọn từ ngày – đến ngày; mặc định 7 ngày gần nhất; tối đa 90 ngày.
- Đổi khoảng thì biểu đồ xu hướng và số liệu theo kênh cập nhật theo.
- Kỳ so sánh là N ngày liền trước Start Date.

**Hiện trạng**
- ✅ Đã có date picker `DateRangeFilter`: lịch 2 tháng, chặn ngày tương lai, preset 1/7/30 ngày. Mặc định `lastDays(7)` (`FE/pages/dashboard/DashboardPage.tsx:43`).
- ✅ KPI, xu hướng và theo kênh đều nhận khoảng ngày. Query key có `from`/`to`, nên đổi khoảng là tự tải lại (`FE/features/campaign/api.ts:39-61`). Hai khối "Đang chạy" và "Phê duyệt nhanh" không theo khoảng, đúng bản chất của chúng.
- ❌ Giới hạn tối đa đang là **365 ngày**:
  - FE: `DashboardPage.tsx:33`; tab Báo cáo chiến dịch `CampaignDetailPage.tsx:80`.
  - BE: `DashboardService.java:32`, trả 400 `INVALID_PARAM` key `dateRangeTooLong`; có test bám số 365.
- ❌ So sánh hiện là **cuối kỳ so với đầu kỳ**: snapshot lúc 00:00 ngày `from` (`DashboardService.summary()`), đúng như contract đang ghi. Chưa có khái niệm "kỳ trước N ngày".
- ⛔ Xu hướng và theo kênh luôn trả 0 vì chưa có engine. `trend()` / `channels()` chưa lọc theo workspace, phải sửa khi có dữ liệu thật.
- Dashboard SuperAdmin (`/admin/dashboard`) dùng `periodDays = 7` cố định, không có date picker.

**SRS (3.1)**
- Chỉ có dashboard SuperAdmin.
- So với tuần trước theo công thức (kỳ này − kỳ trước) / kỳ trước × 100%.
- Không có dữ liệu kỳ trước thì ẩn %, *hoặc* ghi "Không có dữ liệu so sánh". SRS ghi cả hai, chưa chọn.
- Không nói tới giới hạn 90 ngày.

**Hướng phát triển**
- BE:
  - Đặt `MAX_DAYS = 90` và sửa test.
  - `Range` thêm `previous()` = [from − N, from − 1], với N là số ngày của khoảng đang chọn.
  - `summary()` trả `value`, `previousValue`, `changePct`; `changePct` = null khi kỳ trước bằng 0.
  - Cập nhật contract, openapi, `types.ts`.
- FE:
  - `maxDays={90}`.
  - Nhãn "so với đầu kỳ" đổi thành "so với N ngày trước", tooltip ghi rõ khoảng của kỳ trước.
  - Trường hợp null xử lý theo Q1.4.
- Khi engine đợt 3 có dữ liệu: trend/channels lọc theo workspace và có kỳ trước tương tự.

**Cần PO chốt**
- **Q1.1** Cả 3 KPI đang có (đang chạy, tổng chiến dịch, chờ duyệt) đều là chỉ số tồn kho. "So với kỳ trước" nghĩa là:
  - (A) giá trị cuối kỳ này so với giá trị cuối kỳ trước, hay
  - (B) đổi sang đếm số phát sinh trong kỳ (số chiến dịch tạo mới / bắt đầu chạy) rồi so hai kỳ?
- **Q1.2** Giữ preset 1/7/30 ngày (đã chốt 17/12), hay thêm preset 90 ngày?
- **Q1.3** Giới hạn 90 ngày có áp cho tab Báo cáo của chiến dịch không? Dashboard SuperAdmin có cần date picker như dashboard workspace không?
- **Q1.4** Khi kỳ trước bằng 0 hoặc không có dữ liệu: ẩn % hay hiện "Không có dữ liệu so sánh"?

### Mục 2 — Vòng đời trạng thái chiến dịch

Các trạng thái hiện có: `DRAFT, PENDING_APPROVAL, SCHEDULED, RUNNING, PAUSED, COMPLETED, REJECTED, CANCELLED` (`CampaignEnums.java:9`).
- Chuyển trạng thái nằm trong `CS`; javadoc ở dòng 56-68 mô tả máy trạng thái.
- `CampaignLifecycleJob` chạy mỗi phút, gọi `CS.advanceByTime` (dòng 274-293).

#### 2(a) Chỉ xoá chiến dịch chưa từng chạy

**Hiện trạng**
- Được xoá khi ở DRAFT, REJECTED hoặc CANCELLED (`CS:94`). Đây là xoá cứng (`repo.delete`, `CS:263-271`).
- Hệ quả: chiến dịch CANCELLED *sau khi đã chạy* vẫn xoá được, trái với yêu cầu.
- Không có cột hay cờ "đã từng chạy". Chỉ suy ra được từ JSON `HISTORY` (START / RESUME / APPROVE chạy ngay), theo logic trong `CampaignRunState.java`.
- FE: nút Xoá chỉ có trong menu dòng ở danh sách (`FE/pages/campaigns/campaignActions.tsx:51`). Điều kiện ở FE lặp lại tập trạng thái của BE. Trang chi tiết không có nút Xoá.

**Hướng phát triển**
- Thêm cột `FIRST_STARTED_AT TIMESTAMPTZ` bằng migration mới, backfill từ `HISTORY`.
- Ghi cột khi chiến dịch lần đầu sang RUNNING: do job, hoặc do duyệt chạy ngay.
- `delete()` chặn khi cột này đã có giá trị: 409, mã lỗi mới (đề xuất `CAMPAIGN_ALREADY_RAN`).
- DTO trả thêm cờ `deletable`, để FE không phải lặp lại quy tắc.

**Cần PO chốt**
- **Q2.1** Chiến dịch bị huỷ khi còn chờ duyệt hoặc đã lên lịch (chưa chạy lần nào) thì vẫn được xoá, đúng không?
- **Q2.2** Chiến dịch đã chạy thì chỉ giữ lại, hay cần thêm thao tác "Lưu trữ" để ẩn khỏi danh sách?

#### 2(b) Chờ duyệt mà hết hạn thì chuyển sang Đã huỷ

**Hiện trạng ❌**
- Job không xử lý PENDING_APPROVAL.
- `approve` không kiểm `endAt` (`CS:179-192`). Duyệt muộn thì chiến dịch vẫn sang RUNNING, rồi tick sau mới thành COMPLETED.
- Chiến dịch không có `endAt` (gửi ngay, hoặc một lần không có ngày kết thúc) thì không bao giờ hết hạn.

**Hướng phát triển**
- `advanceByTime` thêm nhánh: PENDING_APPROVAL có hạn ≤ now → CANCELLED, actor là hệ thống, ghi lịch sử theo Q2.4.
- `approve` từ chối duyệt chiến dịch đã quá hạn, với mã lỗi mới.
- Thêm test.
- Nếu thêm action lịch sử mới thì sửa cả `CampaignRunState.STATE_ACTIONS`, i18n `campaign.history.*` và `check-i18n.mjs`.

**Cần PO chốt**
- **Q2.3** "Hết hạn" tính theo mốc nào?
  - Theo `endAt`, hay theo `startAt`?
  - Chiến dịch chờ duyệt đã qua `startAt` nhưng chưa tới `endAt`: duyệt thì chạy ngay phần còn lại, hay cũng huỷ?
  - Chiến dịch không có `endAt` thì hết hạn khi nào?
- **Q2.4** Lịch sử ghi là "Huỷ" (người thực hiện: hệ thống), hay một hành động riêng "Hết hạn duyệt"? Có báo cho người tạo không (liên quan mục 14)?
- **Q2.5** DRAFT/REJECTED đã quá hạn có cần xử lý gì không, hay giữ nguyên để người dùng sửa lịch?

#### 2(c) Tạm dừng mà hết lịch chạy thì chuyển sang Hoàn thành

**Hiện trạng ✅** Đã có: job chuyển cả RUNNING và PAUSED có `endAt ≤ now` sang COMPLETED (`CS:283`). Test mới phủ trường hợp RUNNING.

**Hướng phát triển** Thêm test cho PAUSED; không đổi logic.

**Cần PO chốt**
- **Q2.6** "Hết lịch chạy" là qua `endAt`. Với lịch lặp có `maxRuns`, chạy đủ số lần trước `endAt` có cũng tính là hết lịch không? Phần đếm số lần chạy thuộc engine đợt 3.

### Mục 3 — Đổi mật khẩu

**Hiện trạng** (`FE/pages/profile/ProfilePage.tsx`)
- 🟡 Nút "Đổi mật khẩu" chỉ bị disable khi thiếu mật khẩu hiện tại hoặc mật khẩu mới (`:95`); **chưa xét ô "Nhập lại"**.
- ✅ Khi thành công: xoá trắng cả 3 ô (`:33-34`) và hiện toast **"Đổi mật khẩu thành công"**, theo quy ước `notifyOk` chung ("<thao tác> thành công", chốt 17/12).
- FE đòi tối thiểu 8 ký tự, BE chỉ đòi 6 (`ChangePasswordRequest.java:8`, tối đa 100). FE không chặn mức tối đa 100.
- Nhập sai mật khẩu cũ: BE trả 400 `WRONG_PASSWORD`, không làm đăng xuất. Đổi xong thì các phiên khác bị thu hồi.

**Hướng phát triển**
- Thêm điều kiện `!form.confirm` vào disable.
- Đặt `maxLength={100}`.
- Đổi câu thông báo nếu Q3.1 chọn như vậy.

**Cần PO chốt**
- **Q3.1** Thông báo thành công: giữ quy ước chung "Đổi mật khẩu thành công", hay dùng đúng chữ "Đã đổi mật khẩu" (thành ngoại lệ duy nhất của quy ước)?
- **Q3.2** Có thống nhất độ dài tối thiểu 8 ký tự cho cả BE không? (Hiện contract ghi BE 6, FE 8.)

### Mục 4 — Trang đăng nhập: ẩn bớt chữ

**Hiện trạng**
- Trang đã được làm gọn một lần ngày 17/12 (commit `93cf495`): bỏ chữ ở panel trái và bỏ gợi ý tài khoản demo.
- Chữ còn lại (`FE/pages/auth/LoginPage.tsx`, key ở `vi.json:283-297`):
  - **Panel trái** (màn ≥ lg): "UniCampaign" + "by Unitel", hình minh hoạ các kênh, dòng "© {năm} Star Telecom Co., Ltd (Unitel)".
  - **Form:**
    - Bộ chọn ngôn ngữ.
    - Tiêu đề "Đăng nhập"; phụ đề "Chào mừng trở lại! Đăng nhập để tiếp tục làm việc.".
    - Nhãn và placeholder: "vd: nguyen.van.a", "••••••••".
    - Nút "Đăng nhập", dải phân cách "hoặc".
    - Nút "Đăng nhập bằng VSA". Nút này luôn hiện ở trạng thái disable, kèm tooltip, khi máy chủ chưa bật VSA.

**SRS** Không có mục riêng cho trang đăng nhập.

**Cần PO chốt**
- **Q4.1** Ẩn những chữ nào? Ứng viên:
  - phụ đề;
  - "by Unitel";
  - dòng ©;
  - placeholder ví dụ;
  - dải "hoặc" và nút VSA khi VSA chưa bật.

### Mục 5 — Chạy thử: chọn khách hàng ngẫu nhiên

**Hiện trạng**
- ⛔ Chưa có chỗ nào chọn người nhận, vì chưa có engine. Chế độ TEST chỉ ảnh hưởng tới con số:
  - Số KH = min(số thuê bao của tệp, `testLimit`), và chi phí tính theo số này (`CS:829-833`, FE `CampaignWizardPage.tsx:155`).
  - Tức là hiện **chưa có** logic "lấy N KH đầu tiên"; yêu cầu này cần làm ngay trong engine.
- `LADS_SEGMENT_MEMBER` không có cột thứ tự. Câu chữ trên UI cũng không nói "đầu tiên" (`vi.json:642`).
- `testLimit` nhận 1..1000, wizard để trống. SRS 3.2.1.3 ghi mặc định là **10**.

**Hướng phát triển**
- Khi engine đợt 3 dựng danh sách người nhận cho chiến dịch TEST:
  - Lấy mẫu ngẫu nhiên bằng SQL: `ORDER BY random() LIMIT n`; với tệp rất lớn thì dùng `TABLESAMPLE`, thiếu thì bù.
  - Lưu mẫu vào bảng người nhận của chiến dịch, để các bước và kỳ sau dùng đúng tập đó.
- Sửa câu gợi ý trên UI thành "chọn ngẫu nhiên".

**Cần PO chốt**
- **Q5.1** Lấy mẫu một lần (lúc duyệt, hay lúc bắt đầu chạy) rồi giữ cố định, hay mỗi kỳ lặp lấy mẫu lại?
- **Q5.2** Nhóm đối chứng có được chia bên trong mẫu thử không?
- **Q5.3** Giới hạn mặc định đặt 10 như SRS, hay để trống như hiện nay?

### Mục 6 — Loại trùng, loại trừ giữa tệp và chiến dịch; phép trừ A−B

**Yêu cầu**
- Bước 2 có trường "Chiến dịch loại trừ": tìm và chọn trong các chiến dịch đang chạy trên toàn hệ thống.
- Trước khi gửi, loại mọi thuê bao đã nằm trong tập đối tượng của các chiến dịch loại trừ.
- Dùng cho trường hợp nhiều chiến dịch tặng quà chạy cùng một giai đoạn.

**Hiện trạng ❌**
- Không có phép tập hợp nào (hợp, giao, trừ) trên tệp KH, cả ở UniCampaign lẫn LaoAds.
- Tập đối tượng chỉ được nạp vào `LADS_SEGMENT_MEMBER(SEGMENT_ID, ISDN)` theo từng tệp (`MIG/V3:109-114`). Chưa có bảng người nhận theo chiến dịch.
- Mỗi chiến dịch có đúng một `SEGMENT_ID` (`Campaign.java:82-84`).
- Tệp QUERY là ảnh chụp một lần lúc tạo, không tự làm mới.
- Bước 2 của wizard (`FE/pages/campaigns/wizard/CampaignWizardPage.tsx:332-367`) chỉ cho chọn một tệp READY, cùng ô `testLimit` khi ở chế độ TEST.
- `GET /campaigns` chỉ trả chiến dịch của workspace hiện tại (`CampaignRepository.java:17`). Không có endpoint liệt kê chiến dịch của mọi workspace cho người dùng thường.

**SRS** Không có.

**Hướng phát triển**
- Phần cấu hình làm được ngay khi chốt:
  - Campaign JSON thêm `excludeCampaignIds` (danh sách id), không cần thêm cột.
  - Endpoint picker `GET /campaigns/exclusion-candidates?q=` trả các chiến dịch "active" theo Q6.1, trong phạm vi Q6.3, chỉ gồm id, mã, tên, workspace và thời gian chạy.
  - Wizard bước 2 có ô chọn nhiều, có tìm kiếm.
  - Kiểm khi gửi duyệt: không tự loại trừ chính mình; chiến dịch được chọn phải còn tồn tại.
- Phần đối soát ⛔ (engine đợt 3): khi nạp người nhận vào bảng người nhận của chiến dịch (port `LADS_CAMPAIGN_TARGET` từ LaoAds), loại các ISDN thuộc tập của chiến dịch loại trừ bằng `NOT EXISTS`, rồi ghi số bị loại vào báo cáo.
- Phép trừ A−B ở mức tệp (nếu Q6.5 cần): thêm loại tệp "tổ hợp" `COMPOSITE` = tệp A trừ các tệp B…, dựng bằng `EXCEPT` vào `LADS_SEGMENT_MEMBER`.

**Cần PO chốt**
- **Q6.1** "Chiến dịch đang chạy (active)" gồm những trạng thái nào: chỉ RUNNING, hay cả SCHEDULED, PAUSED, PENDING_APPROVAL?
- **Q6.2** Loại theo toàn bộ tệp KH của chiến dịch loại trừ, hay chỉ những thuê bao đã thực sự nhận tin hoặc quà? Có tính nhóm đối chứng không?
- **Q6.3** Người dùng workspace A có được thấy và chọn chiến dịch của workspace B không? (Nếu có thì sẽ lộ tên chiến dịch giữa các workspace.) Hay chỉ trong workspace của mình, trừ SUPER_ADMIN?
- **Q6.4** Đối soát vào lúc nào: lúc duyệt, lúc bắt đầu chạy, hay trước mỗi lần gửi? Chiến dịch loại trừ kết thúc giữa chừng thì còn loại nữa không?
- **Q6.5** Có cần thêm phép trừ tệp A−B ở màn Tệp khách hàng (tạo tệp mới = A trừ B), hay chỉ cần loại trừ theo chiến dịch trong wizard?
- **Q6.6** Có cần loại trùng *tự động* giữa các chiến dịch tặng quà chạy song song, không cần người dùng chọn? (Phần này giao với mục 9, ý 4.)

### Mục 7 — Chi phí dự kiến và ngân sách tối đa

#### 7.1 Công thức chi phí dự kiến

Yêu cầu: chi phí = số KH × % nhóm × đơn giá × số tin SMS ghép × số kỳ lặp + phí theo thời hạn.

**Hiện trạng**
- BE `CampaignCostCalculator.java:23-43` tính: Σ (nhóm không phải đối chứng) số KH × % nhóm × Σ đơn giá các bước, theo bảng giá đang LOCKED.
- FE có một công thức trùng (`CampaignWizardPage.tsx:153-156`).

| Hệ số | Tình trạng |
|---|---|
| Số KH (chế độ TEST đã giới hạn theo `testLimit`) | ✅ |
| % nhóm, loại trừ nhóm đối chứng | ✅ |
| Đơn giá theo loại hành động | ✅ |
| Số tin SMS ghép | ❌ Chỉ hiển thị ở bộ đếm (`ActionsStep.tsx:232`). Bộ đếm dùng 160/153 ký tự, chưa có Unicode 70/67, nên tin tiếng Lào hoặc tiếng Việt có dấu bị đếm thiếu phần. |
| Số kỳ lặp | ❌ Lịch lặp tính như chạy 1 lần. `maxRuns` có thể trống, nghĩa là chạy tới `endAt`. |
| Phí theo thời hạn | ❌ Bảng giá có `timePrice` / `timePricePercentage` (`PriceQuoteItem.java:47-52`) nhưng không dùng. `validityDays` chỉ có ở 4 loại `ADD_*`. |

- Có **hai con số** cùng gọi là chi phí:
  - `EXPECTED_COST`: BE tính khi lưu; hiển thị ở danh sách và trang phê duyệt.
  - `BUDGET_EXPECTED`: FE tự tính rồi gửi lên; hiển thị ở tab Thiết lập.
  - Sửa công thức thì phải sửa ở cả hai chỗ.

**Hướng phát triển**
- Chỉ giữ một nguồn tính, ở BE:
  - `CampaignCostCalculator` tính đủ các hệ số.
  - Thêm endpoint xem trước chi phí (`POST /campaigns/cost-estimate`) để wizard gọi.
  - Bỏ công thức ở FE; `BUDGET_EXPECTED` lấy theo giá trị BE.
- Thêm bộ đếm tin ghép GSM-7/UCS-2 dùng chung cho bộ đếm trên UI và cho phần tính chi phí. FE mirror giống cách làm của `actionMeta.ts`.
- Số kỳ lặp đếm từ lịch (khung giờ, ngày trong tuần, ngày trong tháng) trong khoảng `startAt`–`endAt`, chặn trên bởi `maxRuns`.

**Cần PO chốt**
- **Q7.1** Số tin ghép: đếm theo chuẩn GSM-7 (160/153) và UCS-2 (70/67)? Tin có link tracking thì đếm theo văn bản hiển thị (quy ước 18/12), hay theo độ dài URL thật được gửi?
- **Q7.2** Số kỳ lặp khi `maxRuns` để trống: đếm mọi lần chạy theo lịch trong `startAt`–`endAt`? Lịch "gửi ngay" và "một lần" tính là 1?
- **Q7.3** "Phí theo thời hạn" tính thế nào: `timePrice` × số ngày hiệu lực, hay % của đơn giá, hay cả hai? Áp cho những loại hành động nào?
- **Q7.4** Các bước có điều kiện gửi (journey) có làm giảm số KH dự kiến không, hay chi phí dự kiến là mức trần (mọi KH nhận mọi bước)?
- **Q7.5** Chiến dịch đã tạo trước đây có tính lại chi phí theo công thức mới không?

#### 7.2 Chạm ngân sách tối đa thì tự dừng

Hướng "bổ sung code tự dừng" đã có trong yêu cầu; các chi tiết bên dưới cần chốt.

**Hiện trạng**
- `BUDGET_MAX` đã lưu (`MIG/V3`, `Campaign.java:133`). Hiển thị ở 3 chỗ:
  - KPI "Đã chi / Ngân sách tối đa" trên tab Báo cáo;
  - tab Thiết lập;
  - trang Phê duyệt.
- Chỉ FE kiểm ngân sách tối đa ≥ chi phí dự kiến (`CampaignWizardPage.tsx:172`); BE không kiểm.
- Chi phí thực tế luôn bằng 0 (`CampaignDtos.java:151`). Không có bảng giao dịch hay chi phí nào.
- **Không có code nào so sánh chi phí với ngân sách hay tự dừng.** Câu "Chiến dịch tự dừng khi chi phí thực tế vượt mức này" (`vi.json:605`) hiện chỉ là mô tả.

**Hướng phát triển**
- Thêm bảng sổ chi phí `LADS_CAMPAIGN_COST_LEDGER` (chiến dịch, bước, số tin/lượt, đơn giá, thành tiền, thời điểm). Engine đợt 3 ghi vào bảng này sau mỗi lô gửi hoặc cộng.
- `BudgetGuard` (domain):
  - Trước mỗi lô, nếu đã chi + chi phí của lô > ngân sách tối đa thì không gửi lô đó.
  - Chuyển trạng thái theo Q7.6, ghi lịch sử và nhật ký, phát thông báo (mục 14).
  - Viết và test được ngay bằng sổ chi phí giả lập; khi có engine thì gắn vào.
- BE kiểm ngân sách tối đa ≥ chi phí dự kiến khi gửi duyệt.
- "Đã chi" trên báo cáo đọc từ sổ chi phí.

**Cần PO chốt**
- **Q7.6** Khi chạm ngân sách thì chuyển trạng thái nào?
  - Tạm dừng: cho tăng ngân sách rồi tiếp tục.
  - Hoàn thành, hoặc Huỷ.
- **Q7.7** Dừng *trước* khi vượt (không gửi lô sẽ làm vượt), hay cho phép vượt trong lô đang gửi?
- **Q7.8** Có ngưỡng cảnh báo sớm không (ví dụ 80%)? Gửi cảnh báo cho ai?
- **Q7.9** Ngân sách tối đa có bắt buộc nhập không? (Hiện được để trống; khi trống, báo cáo lấy ngân sách dự kiến làm mốc.)

### Mục 8 — Bắn tin thử chỉ tới số nội bộ (whitelist)

**Hiện trạng ❌** Chưa có khái niệm whitelist ở BE, FE hay DB. Hiện có ba đường gửi thử:

| Đường gửi | Quyền | Kiểm số | Ghi chú |
|---|---|---|---|
| Bắn tin thử trong wizard, `POST /campaigns/test-send` | `CAMPAIGN_CREATE` | Chỉ kiểm định dạng số Lào; 1–20 số (FE cắt còn 10) | Chưa gửi thật (trả "chưa kết nối gateway"); **không ghi nhật ký** |
| Gửi tin thử qua đầu số, `POST /settings/sender-numbers/{id}/test-send` | SUPER_ADMIN | Định dạng | Gửi SMS thật; có nhật ký `TEST_SEND` |
| Cộng thử CGGW, `POST /settings/charging-gateway/test-charge` | SUPER_ADMIN | Định dạng | Đổi số dư thật; có nhật ký `TEST_CHARGE` |

**SRS** Không có.

**Hướng phát triển**
- Bảng `LADS_TEST_WHITELIST`: ISDN đã chuẩn hoá, ghi chú, người tạo; phạm vi theo Q8.2.
- CRUD dành cho SUPER_ADMIN: một tab trong "Cài đặt gửi tin", có import từ file nếu cần.
- Kiểm whitelist ở các đường đã chốt: số ngoài danh sách trả 400, mã lỗi mới (đề xuất `TEST_ISDN_NOT_ALLOWED`), kèm danh sách số bị chặn.
- Wizard gợi ý số từ whitelist.
- Ghi nhật ký `TEST_SEND` cho bắn tin thử của chiến dịch.
- Thống nhất giới hạn 10 hay 20 số giữa FE và BE.

**Cần PO chốt**
- **Q8.1** Whitelist áp cho đường nào: chỉ bắn tin thử chiến dịch, hay cả gửi thử qua đầu số và cộng thử CGGW?
- **Q8.2** Một danh sách chung cho toàn hệ thống, hay mỗi workspace một danh sách? Ai quản lý danh sách?
- **Q8.3** Mỗi lần bắn thử tối đa bao nhiêu số: 10 hay 20?

### Mục 9 — Quy tắc chống làm phiền khách hàng

Yêu cầu gồm 6 ý:
1. Blacklist / danh sách từ chối nhận quảng cáo; không gửi cho thuê bao VIP, nội bộ, doanh nghiệp.
2. Opt-out bằng tin nhắn từ chối.
3. Giới hạn số tin quảng cáo trên mỗi thuê bao theo ngày/tuần, áp cho toàn hệ thống (frequency cap).
4. Loại trùng thuê bao giữa các chiến dịch chạy song song của nhiều workspace.
5. Loại thuê bao đã rời mạng hoặc bị khoá 2 chiều tại thời điểm gửi.
6. Không tặng ưu đãi lặp lại cho cùng thuê bao trong X ngày.

**Hiện trạng ❌**
- Không có bảng hay entity nào cho blacklist, opt-out, DND hay frequency cap. Đã rà toàn repo và migration V1–V12.
- `LADS_NOTIFICATION_SETTING` (một dòng) và phần ghi đè theo từng đầu số (`RETRY_*`, `SILENT_*`, `DAILY_LIMIT`, `MIG/V7`) chỉ lưu cấu hình, chưa có gì thực thi. `DAILY_LIMIT` là giới hạn số tin mỗi ngày **của đầu số**, không phải của từng thuê bao.
- `lads_subscriber_snapshot` (V20, thay `lads_subscriber_profile`):
  - Có `ACT_STATUS` (00–03, nhãn "Trạng thái 2 chiều"). Ý nghĩa từng mã chưa có tài liệu.
  - Có cột `VIP` và `CUST_TYPE_ID` (loại khách hàng) từ nguồn, nhưng chưa rõ nghĩa từng mã và chưa đưa vào thuộc tính tệp. **Không có** cột doanh nghiệp, nội bộ hay rời mạng.
  - Chưa nạp ngày nào ở các môi trường.
- Không có luồng nhận tin MO, nên chưa có opt-out bằng SMS. Hiện chỉ có gửi MT qua SOAP.
- Không có lịch sử gửi theo thuê bao, nên chưa làm được các ý 3, 4, 6.
- Bảng nạp từ nguồn ngoài qua module đồng bộ chỉ được ghi vào `lads_subscriber_snapshot` (V20, trước là `lads_subscriber_profile`) và `lads_stg_*` (`SyncSql.normalizeTarget`).
- LaoAds (`D:\laoads`) cũng **không có** blacklist, opt-out hay frequency cap. Có thể dùng làm khuôn:
  - `reentryDays` / `stopOnGoal` (loại trong phạm vi một chiến dịch), gần với ý 6;
  - `LADS_CAMPAIGN_MESSAGE.SENT_AT`, nguồn để đếm tần suất;
  - `SenderPolicy` / `SenderThrottle`.
- Yêu cầu ghi "hệ thống cũ đã có Blacklist Rules", tức LaoAds bản production cũ. Repo `D:\laoads` không có phần này, nên cần lấy đặc tả hoặc dữ liệu từ hệ thống cũ.

**SRS** Không có cả 6 ý.

**Hướng phát triển** (cần engine đợt 3 cho mọi bước thực thi):
- Một bước lọc chung, `RecipientFilterChain`, chạy khi nạp người nhận và trước mỗi lô gửi. Mỗi quy tắc là một bộ lọc riêng; bộ lọc nào loại thuê bao thì ghi lý do để báo cáo đếm được.

| Ý | Dữ liệu cần | Ghi chú |
|---|---|---|
| 1 | Bảng `LADS_CONTACT_BLOCKLIST` (ISDN, loại: từ chối QC / VIP / nội bộ / doanh nghiệp, nguồn, thời hạn) | CRUD + import dành cho SUPER_ADMIN, hoặc đồng bộ vào `lads_stg_*` nếu nguồn là BI |
| 2 | Luồng nhận MO từ gateway (chưa có), cú pháp từ chối | Ghi vào blocklist với loại "opt-out" |
| 3 | Bảng tin đã gửi theo thuê bao (port `LADS_CAMPAIGN_MESSAGE`) | Đếm theo cửa sổ ngày/tuần trên mọi workspace |
| 4 | Như ý 3, cộng bảng người nhận theo chiến dịch | Giao với mục 6 |
| 5 | Cột trạng thái thuê bao còn mới (đồng bộ BI hằng ngày) | Định nghĩa mã theo Q9.5 |
| 6 | Lịch sử tặng ưu đãi theo thuê bao (từ sổ chi phí / CGGW) | Khoá so sánh theo Q9.7 |

- Cấu hình ngưỡng (ý 3, 6) đặt trong "Cài đặt gửi tin", dành cho SUPER_ADMIN.

**Cần PO chốt**
- **Q9.1** Danh sách blacklist, VIP, nội bộ, doanh nghiệp lấy từ đâu: hệ thống cũ (cần đặc tả "Blacklist Rules" và dữ liệu), BI/OCS, hay nhập tay?
- **Q9.2** Áp dụng cho mọi loại tin, hay chỉ tin quảng cáo? Tin thông báo hoặc tặng quà có được miễn không?
- **Q9.3** Opt-out: cú pháp, đầu số nhận, và câu trả lời xác nhận là gì? Gateway nào chuyển tin MO về? Có cơ chế đăng ký nhận lại không?
- **Q9.4** Ngưỡng tần suất: bao nhiêu tin mỗi ngày và mỗi tuần cho một thuê bao? Tính chung mọi kênh hay riêng từng kênh? Vượt ngưỡng thì bỏ tin hay dời sang hôm sau?
- **Q9.5** Mã `ACT_STATUS` nào là khoá 2 chiều? Nhận biết thuê bao rời mạng bằng cách nào: không còn trong snapshot, hay có một cột hoặc nguồn riêng?
- **Q9.6** Ý 4: hai workspace cùng nhắm một thuê bao cùng lúc thì chiến dịch nào được ưu tiên (duyệt trước, bắt đầu trước, hay theo mức ưu tiên)?
- **Q9.7** Ý 6: "cùng ưu đãi" xác định theo cùng loại hành động (ví dụ `ADD_DATA`), cùng gói/`BalTypeID`, hay cùng chiến dịch? X ngày đặt toàn hệ thống hay theo từng chiến dịch?
- **Q9.8** SUPER_ADMIN có được bỏ qua quy tắc cho từng chiến dịch không (ví dụ tin khẩn)?

### Mục 10 — Bổ sung Dashboard tổng quan

Yêu cầu bổ sung:
- doanh thu / ARPU tăng thêm;
- số thuê bao kích hoạt lại, số nâng cấp gói, số người dùng app mới;
- tổng chi phí đã chi so với hiệu quả;
- top chiến dịch hiệu quả nhất / kém nhất;
- hiệu quả theo nhóm chiến dịch / theo mục tiêu;
- danh mục tiêu chuẩn cấu hình được (thêm được danh mục mới);
- xuất Excel báo cáo.

**Hiện trạng**
- Dashboard workspace có 4 KPI: đang chạy, tổng, chờ duyệt, KH đã tiếp cận (luôn 0). Biểu đồ xu hướng và theo kênh đều luôn 0.
- Tab Báo cáo của chiến dịch có KPI, phễu, theo kênh, và theo nhóm A/B có cột Uplift. Tuy nhiên `spent` = 0 và `uplift` = null.
- ❌ Chưa có chỉ số nào trong danh sách bổ sung ở trên.
- Nguồn dữ liệu:
  - Không có bảng nạp tiền, ARPU, sự kiện kích hoạt hay dữ liệu app.
  - `lads_subscriber_snapshot` (V20) có vài cột gần nghĩa (`T_ORG_CHARGE`, `RE_AMOUNT`, `RE_TIMES`, `BALANCE_BASIC`, `ACT_STATUS`, `DATA_PACKAGE`, `LOGIN_SUPERAPP`), lịch sử chỉ N ngày gần nhất (mặc định 7), và chưa nạp ở các môi trường.
  - Bảng staging duy nhất là `LADS_STG_F013` (đăng ký VAS). Log giao dịch U-Money `mtx_items_stream` mới có ánh xạ đề xuất (`docs/datalake_mapping.md` §3).
- **Nhóm chiến dịch** đã là bảng thật (`LADS_CAMPAIGN_GROUP`, theo workspace). Trang Chiến dịch có tab "Nhóm chiến dịch". API chỉ có GET và POST, chưa sửa hay xoá được.
- **Mục tiêu** chỉ gồm chế độ đo (`AUTO_OCS / MANUAL_FILE / NONE`, enum cố định) và mô tả tự do. Không có danh mục mục tiêu như "kích hoạt lại / nâng gói / app".
- Xuất Excel hiện có: nhật ký, lịch sử đồng bộ, top workspace (dashboard SuperAdmin), file mẫu import. **Chưa có xuất báo cáo.**
- Uplift: đã có cấu trúc nhóm đối chứng (`isControl`, không tính phí) nhưng chưa có phép tính.

**SRS** Chỉ có Dashboard SuperAdmin (3.1):
- 4 thẻ số liệu, phê duyệt nhanh, top công ty;
- xuất .xlsx đúng dữ liệu đang hiển thị (3.1.7). SRS chưa chốt khi không có dữ liệu: báo "không có dữ liệu" hay xuất file chỉ có tiêu đề.

Không có chỉ số nào trong danh sách bổ sung.

**Hướng phát triển** (chia 3 phần):
- **10a — làm được khi chốt:**
  - Danh mục cấu hình được: sửa/xoá nhóm chiến dịch; thêm danh mục mục tiêu chuẩn nếu Q10.1 chọn, và wizard chọn mục tiêu từ danh mục này.
  - Xuất Excel dashboard bằng SXSSF, theo mẫu `AuditExcelService`.
  - Khung các widget "top chiến dịch" và "hiệu quả theo nhóm/mục tiêu"; khi chưa có dữ liệu thì hiện đúng số 0.
- **10b — cần engine đợt 3:** chi phí thực tế (sổ chi phí ở mục 7.2), số chuyển đổi, uplift so với nhóm đối chứng, top chiến dịch theo hiệu quả.
- **10c — cần nguồn BI mới:**
  - Luồng đồng bộ có lịch sử theo ngày (`APPEND_SNAPSHOT` vào `lads_stg_*`) cho doanh thu/ARPU, trạng thái thuê bao, gói cước, người dùng app.
  - Job tổng hợp theo chiến dịch và theo nhóm/mục tiêu.

**Cần PO chốt**
- **Q10.1** "Danh mục tiêu chuẩn" là danh mục nhóm chiến dịch, danh mục mục tiêu, hay cả hai? Dùng chung toàn hệ thống (SUPER_ADMIN quản lý) hay riêng từng workspace? Ai được thêm, sửa, xoá?
- **Q10.2** Định nghĩa từng chỉ số và nguồn BI tương ứng:
  - Doanh thu/ARPU tăng thêm: nhóm nhận tin trừ nhóm đối chứng, hay so trước/sau chiến dịch? Cửa sổ ghi nhận bao nhiêu ngày?
  - Kích hoạt lại: từ trạng thái nào sang trạng thái nào?
  - Nâng cấp gói: từ gói nào lên gói nào?
  - Người dùng app mới: app nào, lấy từ nguồn nào?
- **Q10.3** Top hiệu quả xếp hạng theo tiêu chí gì: tỷ lệ chuyển đổi, uplift, hay ROI (doanh thu tăng thêm / chi phí)? Lấy bao nhiêu chiến dịch? Chỉ tính chiến dịch đã hoàn thành?
- **Q10.4** Bản xuất Excel gồm những phần nào? Áp cho dashboard workspace, dashboard SuperAdmin, báo cáo chiến dịch, hay cả ba?
- **Q10.5** Các khối bổ sung đặt ở dashboard workspace, dashboard SuperAdmin, hay cả hai?

### Mục 11 — Chạy lại chiến dịch

**Hiện trạng ✅ (24/12/2026, V35)** Làm theo SRS BR-08.8: menu ⋯ "Chạy lại" trên chiến dịch Hoàn thành / Đã huỷ có thuê bao gửi lỗi, quyền Tạo chiến dịch. BE tạo tệp "Thuê bao gửi lỗi – CPxxxxx – …" (CAMPAIGN_OUTCOME) và một Nháp "X (chạy lại)" kế thừa cấu hình, phải gửi duyệt. Trang chi tiết bản chạy lại có dòng "Chạy lại từ". Nhãn RESUME trong lịch sử đã đổi thành "Tiếp tục".

- **Q11.6 (mới)** Thuê bao có ít nhất 1 tin lỗi được gửi lại **toàn bộ** hành động (đang làm vậy, vì nháp kế thừa đủ hành động), hay chỉ hành động bị lỗi?

**Lưu ý trùng từ:** lịch sử đang hiển thị hành động RESUME là "Chạy lại" (`vi.json:412`), còn mô tả huỷ ghi "không thể chạy lại" (`vi.json:402`). Khi làm mục này nên đổi nhãn RESUME trong lịch sử thành "Tiếp tục", giống bộ lọc nhật ký.

Các thao tác vòng đời hiện có (`CampaignController.java:95-182`, `CampaignApprovalController.java:56-79`):

| Thao tác | Quyền | Trạng thái nguồn → đích |
|---|---|---|
| Gửi duyệt | `CAMPAIGN_SUBMIT` | DRAFT / REJECTED → PENDING_APPROVAL |
| Duyệt / Từ chối | `CAMPAIGN_APPROVE` | PENDING_APPROVAL → SCHEDULED / RUNNING / REJECTED |
| Tạm dừng / Tiếp tục | `CAMPAIGN_UPDATE` | RUNNING ⇄ PAUSED |
| Huỷ | `CAMPAIGN_UPDATE` | PENDING_APPROVAL / SCHEDULED / RUNNING / PAUSED → CANCELLED |
| Nhân bản | `CAMPAIGN_CREATE` | mọi trạng thái → bản DRAFT mới |
| Xoá | `CAMPAIGN_DELETE` | DRAFT / REJECTED / CANCELLED |

**SRS** Không có. Nút Play trong SRS chỉ có nghĩa "bắt đầu / tiếp tục".

**Phương án** (PO chọn):
- **A.** Chạy lại = tạo một chiến dịch mới từ chiến dịch cũ, giữ cấu hình, nhập khoảng thời gian mới rồi gửi duyệt. Báo cáo và lịch sử tách riêng theo từng chiến dịch. Gần với Nhân bản; phần làm thêm nhỏ.
- **B.** Chạy lại tại chỗ: chiến dịch COMPLETED/CANCELLED quay lại chờ duyệt / lên lịch với khoảng thời gian mới. Báo cáo phải tách theo "lần chạy", nên phần làm thêm lớn hơn.

**Cần PO chốt**
- **Q11.1** Chọn phương án A hay B?
- **Q11.2** Trạng thái nào được chạy lại (COMPLETED, CANCELLED, …)?
- **Q11.3** Chạy lại có phải duyệt lại không?
- **Q11.4** Tệp KH dựng lại (tệp QUERY lấy dữ liệu mới), hay dùng đúng tập cũ?
- **Q11.5** Dùng quyền nào: `CAMPAIGN_CREATE`, `CAMPAIGN_UPDATE`, hay một quyền riêng?

### Mục 12 — Gom Nhân bản / Huỷ chiến dịch / Tạm dừng vào nút ⋮

**Hiện trạng**
- Header trang chi tiết chiến dịch (`FE/pages/campaigns/CampaignDetailPage.tsx:391-432`) đang có các nút:
  - **Nhân bản:** mọi trạng thái, cần `CAMPAIGN_CREATE`.
  - **Huỷ chiến dịch:** chờ duyệt, lên lịch, đang chạy, tạm dừng; cần `CAMPAIGN_UPDATE`.
  - **Tạm dừng:** khi đang chạy.
  - Ngoài ra có Tiếp tục, Chỉnh sửa, Gửi duyệt.
- Đã có sẵn `DropdownMenu` (`FE/components/ui/dropdown-menu.tsx`, có variant `destructive`). Tiền lệ menu đặt trên header: `SyncProcessDetailPage.tsx:90-126`.
- Các menu hiện có trong hệ thống đều dùng icon ⋯ (nằm ngang).
- Trang chi tiết có các tab Báo cáo / Thiết lập / Lịch sử, **không có tab tên "Dashboard"**. Trang Tổng quan không có 3 nút này.

**Hướng phát triển**
- Nút icon ⋮ trên header, mở menu gồm Nhân bản, Tạm dừng, và Huỷ chiến dịch (màu đỏ, tách bằng đường kẻ).
- Mục nào hiện hay ẩn vẫn theo quyền và trạng thái như hiện nay; menu không còn mục nào thì ẩn luôn nút.
- Sau khi commit, cập nhật khung "chi tiết chiến dịch" trên Figma.

**Cần PO chốt**
- **Q12.1** "Dashboard" trong yêu cầu là header của trang chi tiết chiến dịch, đúng không?
- **Q12.2** Tiếp tục, Chỉnh sửa, Gửi duyệt vẫn để là nút riêng?
- **Q12.3** Dùng icon ⋮ (dọc) như yêu cầu, hay ⋯ cho giống các menu khác trong hệ thống?

### Mục 13 — Popup xác nhận Huỷ chiến dịch: đổi nút thành "Đóng"

**Hiện trạng**
- Dialog nằm ở `FE/pages/campaigns/campaignActions.tsx:56-68`, dùng chung cho danh sách và trang chi tiết.
- Nút đóng hiện ghi **"Huỷ"** (`common.cancel`), nằm cạnh nút "Huỷ chiến dịch", nên dễ nhầm.
  - Trong code không có chuỗi "Hủy bỏ"; ảnh chụp trong yêu cầu có thể là từ bản cũ hơn.
- `ConfirmDialog` gắn cứng `common.cancel` (`FE/components/common/dialogs.tsx:48`), không có prop để đổi nhãn. Key này còn được dùng ở khoảng 11 màn khác.

**Hướng phát triển**
- Thêm prop `cancelLabel` cho `ConfirmDialog`, mặc định giữ "Huỷ".
- Dialog huỷ chiến dịch truyền `common.close` ("Đóng", key đã có).
- Không đổi key chung. Hiện không còn dialog nào khác có nút xác nhận là "Huỷ …".
- Sau khi commit, cập nhật Figma.

Không có câu hỏi.

### Mục 14 — Thông báo (chuông)

**Hiện trạng**
- 🟡 Đã có chuông trên Topbar (`FE/components/layout/Topbar.tsx:81-124`), nhưng:
  - chỉ liệt kê tối đa 5 chiến dịch chờ duyệt, và chỉ cho người có `CAMPAIGN_APPROVE`;
  - không có trạng thái đã đọc / chưa đọc;
  - không tự làm mới.
- Không có bảng hay endpoint thông báo; không có WebSocket/SSE.
- Các sự kiện có sẵn để phát thông báo:
  - gửi duyệt, duyệt, từ chối, tạm dừng, tiếp tục, huỷ chiến dịch;
  - job chuyển chiến dịch sang đang chạy / hoàn thành;
  - tệp KH dựng thất bại;
  - đồng bộ dữ liệu thất bại.
- Đã có mẫu phát sự kiện sau commit để dùng lại: `SegmentService` + `SegmentBuildListener` (`@TransactionalEventListener(AFTER_COMMIT)`).

**SRS** Không có. Thông báo duy nhất SRS mô tả là email gửi OWNER khi công ty được duyệt.

**Hướng phát triển**
- Bảng `LADS_NOTIFICATION`: người nhận, workspace, loại, tham số (JSON), link, thời điểm, thời điểm đã đọc. Lưu loại + tham số chứ không lưu câu chữ, để FE hiển thị theo ngôn ngữ đang chọn.
- Listener `AFTER_COMMIT` cho từng sự kiện.
- API:
  - `GET /notifications`: phân trang, kèm số chưa đọc;
  - `POST /notifications/{id}/read`;
  - `POST /notifications/read-all`.
- FE: chuông có badge số chưa đọc, tự làm mới bằng `refetchInterval`; click vào thông báo thì mở trang liên quan.
- Job xoá thông báo cũ.

**Cần PO chốt**
- **Q14.1** Danh sách sự kiện và người nhận của từng sự kiện. Ví dụ cần xác nhận:
  - gửi duyệt → người có quyền duyệt trong workspace;
  - duyệt / từ chối → người tạo;
  - tự huỷ vì hết hạn duyệt, chạm ngân sách → người tạo, hay cả OWNER?
  - tệp KH lỗi → người tạo;
  - đồng bộ lỗi → SUPER_ADMIN.
- **Q14.2** Thông báo được lưu bao lâu?
- **Q14.3** Tự làm mới định kỳ (30–60 giây) là đủ, hay cần realtime?
- **Q14.4** Có gửi kèm email không?

### Mục 15 — Tệp khách hàng: Lưu trữ và xử lý tệp thất bại

**Hiện trạng**
- 🟡 Trạng thái `ARCHIVED` đã có ở mọi lớp: enum, CHECK trong DB, badge, nhãn "Lưu trữ", bộ lọc trên `SegmentsPage`. Tuy nhiên **không có code nào chuyển tệp sang ARCHIVED**: không có endpoint, service hay nút.
- `FAILED` chỉ xảy ra với tệp QUERY (dựng nền thất bại):
  - Lý do lỗi đã được lưu ở `ERROR_MESSAGE` (1000 ký tự) và BE trả trong `SegmentDto.errorMessage`.
  - **FE không hiển thị lý do lỗi**: type `Segment` thiếu field này.
  - Trang chi tiết của tệp FAILED vẫn hiện spinner kèm dòng "đang xử lý hoặc thất bại" (`SegmentDetailPage.tsx:79-81`). Đây là lỗi hiển thị hiện có.
- Tệp FILE lỗi khi import thì trả 400 ngay, không tạo bản ghi FAILED.
- Không có endpoint dựng lại hay thử lại. `SegmentBuildRecovery` chỉ dựng lại các tệp bị kẹt BUILDING lúc khởi động.
- LaoAds có `POST /segments/{id}/retry` (chỉ cho tệp FAILED) và FE hiện lý do lỗi kèm nút "Chạy lại". Có thể port. LaoAds cũng không có lưu trữ.

**SRS (3.5.2)** Có danh sách, tìm kiếm, xoá đơn và xoá hàng loạt. Mục 3.5.3 "Xoá tệp" để trống. Không nói tới lưu trữ hay tệp thất bại.

**Hướng phát triển**
- Lưu trữ: `POST /segments/{id}/archive` (và `/unarchive` nếu Q15.1 cho khôi phục), audit `ARCHIVE` / `UNARCHIVE`, thêm nút trên danh sách và trang chi tiết. Tệp đã lưu trữ không hiện trong wizard (wizard đã chỉ lấy tệp READY).
- Tệp thất bại:
  - FE thêm `errorMessage` vào type và hiện lý do lỗi; sửa trang chi tiết để không quay spinner với tệp FAILED.
  - `POST /segments/{id}/rebuild` dựng lại tại chỗ cho tệp QUERY FAILED, port từ LaoAds `retry`.

**Cần PO chốt**
- **Q15.1** Lưu trữ có khôi phục lại được không? Tệp đang được chiến dịch (chưa kết thúc) dùng thì có được lưu trữ không?
- **Q15.2** "Tạo lại" là dựng lại tại chỗ cùng điều kiện, hay mở form tạo mới đã điền sẵn điều kiện để sửa?
- **Q15.3** Tệp FILE import lỗi hiện không lưu lại bản ghi nào. Có cần lưu thành tệp FAILED (kèm lý do) để xem lại không?

### Mục 16 — Import tệp khách hàng

**Hiện trạng**
- **(a) Lọc thuê bao ❌**
  - `IsdnNormalizer` chỉ kiểm định dạng số Lào: nhận +856/00856/0…, đầu 20 (10 số) hoặc 30 (9 số), và dạng số mũ của Excel.
  - **Không có danh sách đầu số Unitel**, không đối chiếu với `lads_subscriber_snapshot` (rời mạng, khoá 2 chiều).
- **(b) Thống kê kết quả 🟡**
  - Parser đã đếm tổng số dòng và số dòng lỗi (`ParseResult(isdns, totalRows, invalidRows)`). Số dòng trùng suy ra được = tổng − lỗi − số hợp lệ.
  - Các con số này **chỉ ghi vào log** (`SegmentService.java:103-104`). `POST /segments/import` trả `SegmentDto` không kèm thống kê.
  - FE chỉ hiện toast "đang xử lý".
- **(c) File dòng lỗi ❌** Parser chỉ tăng biến đếm; không lưu dòng lỗi, không có endpoint tải về.
- Nhận csv/xls/xlsx (xlsx đọc bằng SAX), tối đa 1.000.000 dòng.
- Ô tên tệp ở FE giới hạn 120 ký tự, BE cho 255.
- LaoAds có `ImportResult(segment, invalidRows)` và `AppendResult(added, duplicates, invalidRows)` để tham khảo; LaoAds cũng không xuất được dòng lỗi.

**SRS (3.5.1.1)**
- Chỉ nhận **.xlsx/.xls**; code hiện nhận thêm csv.
- Cần ít nhất 1 bản ghi hợp lệ.
- JSON mẫu có `totalMemberCount`, `validMemberCount`, `invalidMemberCount`, `errorSummary`, `errorFileAvailable`. Tức là SRS có ý định trả thống kê và có file lỗi, nhưng không mô tả màn hình hay định dạng file lỗi.

**Hướng phát triển**
- **(b)** Response import thêm `stats { totalRows, valid, duplicate, invalid, filtered }`, theo tên field của SRS nếu PO muốn khớp. Lưu thống kê vào tệp (cột mới hoặc JSON) để xem lại trên trang chi tiết. FE hiện bảng tóm tắt sau khi import.
- **(c)** Parser thu dòng lỗi (số dòng, giá trị gốc, lý do). Lưu tối đa N dòng vào bảng `LADS_SEGMENT_IMPORT_ERROR` hoặc file tạm có hạn lưu. Thêm endpoint `GET /segments/{id}/import-errors/export` trả xlsx, và nút "Tải dòng lỗi" trên FE.
- **(a)** Lọc theo danh sách đầu số Unitel ngay ở parser (không cần dữ liệu khác). Lọc rời mạng/khoá 2 chiều bằng cách đối chiếu ngày mới nhất của `lads_subscriber_snapshot` sau khi nạp; chỉ có tác dụng khi bảng này đã được đồng bộ. Dòng bị lọc ghi lý do vào file lỗi.

**Cần PO chốt**
- **Q16.1** Danh sách đầu số Unitel chính thức để lọc "không phải Unitel" là gì?
- **Q16.2** Lọc rời mạng/khoá 2 chiều dựa trên snapshot OCS (`lads_subscriber_snapshot`, ngày mới nhất) có chấp nhận được không? Khi bảng này còn trống thì bỏ qua bước lọc, hay chặn import?
- **Q16.3** Dòng trùng trong file: tính là "lỗi" (có trong file lỗi), hay chỉ thống kê riêng?
- **Q16.4** File lỗi: định dạng xlsx (dòng, giá trị, lý do)? Lưu tối đa bao nhiêu dòng và trong bao lâu?
- **Q16.5** Có giữ cho phép import csv không, hay chỉ xlsx/xls như SRS?

### Mục 17 — Quản lý workspace: validate

**Hiện trạng**

| Trường | BE | DB | FE |
|---|---|---|---|
| Mã | Regex `^[A-Za-z0-9_-]{2,32}$`, viết HOA; trùng → 409 `WORKSPACE_CODE_DUPLICATE` | `VARCHAR(32)` unique | Ép HOA, chỉ giữ `[A-Z0-9_]` (**bỏ `-`** mà BE cho phép), `maxLength` 20, không kiểm tối thiểu 2 |
| Tên | ≤ 255, **không kiểm trùng** khi tạo hay sửa | `VARCHAR(255)`, không unique | Không có `maxLength` |
| SĐT liên hệ | Chỉ kiểm ≤ 32, **không kiểm định dạng** (SĐT người dùng cũng vậy) | `VARCHAR(32)` | Không kiểm |
| Email liên hệ | `@Email` | — | `type="email"` |
| Mô tả | ≤ 1000 | — | Không có `maxLength` |

- Contract §4 không ghi quy chuẩn của mã. SRS chỉ có "Tên rút gọn" và không có các quy tắc trên.

**Hướng phát triển**
- Chốt một quy chuẩn rồi áp giống nhau ở BE (Bean Validation), FE (`maxLength`, regex), DB và contract.
- Tên duy nhất toàn hệ thống:
  - Kiểm trong service, không phân biệt hoa thường, bỏ khoảng trắng thừa.
  - Thêm unique index trên `LOWER(TRIM(NAME))` sau khi đã rà dữ liệu trùng ở các môi trường.
  - Trùng thì trả 409, mã lỗi mới.
- SĐT: dùng lại `IsdnNormalizer` nếu Q17.3 chọn chỉ số Lào.

**Cần PO chốt**
- **Q17.1** Quy chuẩn Mã workspace: ký tự nào được phép (có `-` không), độ dài 2–20 hay 2–32?
- **Q17.2** Tên trùng có so không phân biệt hoa thường và khoảng trắng không? Nếu dữ liệu hiện có đã trùng tên thì xử lý thế nào?
- **Q17.3** Định dạng SĐT: chỉ số Lào, hay cho cả số quốc tế? Có áp luôn cho SĐT của người dùng không?
- **Q17.4** Độ dài tối đa của từng trường: tên, mô tả, email, SĐT.

### Mục 18 — Quản lý thành viên workspace

**Hiện trạng** (`BE/.../MemberService.java`, `MemberRules.java`)
- **(a)** Thêm thành viên tìm tài khoản theo thứ tự username → email (không phân biệt hoa thường) → SĐT. Nếu nhiều tài khoản khớp, hệ thống **lặng lẽ lấy tài khoản đầu tiên** (`MemberService.java:121-137`). Email và SĐT không unique.
- **(b)** Không chặn thêm tài khoản đang LOCKED. Gán OWNER lúc tạo workspace cũng không chặn.
- **(c)** Không đếm số OWNER. OWNER không tự đổi vai trò của mình được, nhưng SUPER_ADMIN hạ được OWNER cuối cùng. Seed `BCD` hiện cũng không có OWNER.
- **(d)** Chưa có chuyển giao chủ sở hữu. Hiện phải làm 2 bước: nâng người mới lên OWNER, rồi một OWNER khác hoặc SUPER_ADMIN hạ người cũ. OWNER duy nhất không tự rời workspace được.
- **(e)** Khi workspace vừa bị gỡ mà tab vẫn đang mở:
  - BE trả 403 `FORBIDDEN` chung chung, không phân biệt với thiếu quyền.
  - FE chỉ xử lý 401. `/me` được cache 5 phút, nên trong thời gian đó các trang báo lỗi 403; chỉ khi `/me` tải lại mới chuyển sang chọn workspace.

**SRS (3.4)**
- Thêm thành viên bằng LaoID / SĐT / Email.
- Không tìm thấy → "Không tìm thấy tài khoản"; đã là thành viên → "Thành viên đã tồn tại".
- Chỉ OWNER sửa vai trò; không tự sửa vai trò của mình; không gỡ Chủ sở hữu.
- Không nói tới các ý (a)–(e).

**Hướng phát triển**
- (a) Khi nhiều tài khoản khớp thì không chọn bừa; xử lý theo Q18.1.
- (b) Chỉ cho thêm tài khoản ACTIVE; ngược lại trả 409, mã lỗi mới.
- (c) Trước khi hạ hoặc gỡ một OWNER, đếm số OWNER còn ACTIVE; nếu là người cuối cùng thì trả 409 (đề xuất `LAST_OWNER`).
- (d) Endpoint `POST /workspaces/{id}/members/transfer-ownership` chạy trong một transaction, kèm audit mới (đề xuất `TRANSFER_OWNER`) và dialog trên trang Thành viên.
- (e)
  - BE trả 403 với mã riêng (đề xuất `WORKSPACE_ACCESS_REVOKED`) khi người dùng không còn membership ACTIVE.
  - `client.ts` bắt mã này: xoá cache `me`, hiện thông báo, rồi chuyển về `/` để `HomeRedirect` / chọn workspace xử lý tiếp.

**Cần PO chốt**
- **Q18.1** Email/SĐT khớp nhiều tài khoản thì làm gì?
  - Báo lỗi và yêu cầu nhập username; hay
  - hiện danh sách để chọn (người thêm sẽ thấy thông tin của các tài khoản khác).
  - Có nên bắt email/SĐT của người dùng là duy nhất không?
- **Q18.2** Workspace có được phép không có OWNER không (như BCD hiện nay)? SUPER_ADMIN có bị chặn hạ OWNER cuối cùng không?
- **Q18.3** Chuyển giao chủ sở hữu:
  - OWNER cũ trở thành ADMIN hay MEMBER?
  - Ai được chuyển giao: OWNER hiện tại, SUPER_ADMIN?
  - Người nhận có bắt buộc đã là thành viên không?
- **Q18.4** Khi người dùng bị gỡ khỏi workspace đang mở, hiển thị câu thông báo gì?

### Mục 19 — Nhật ký hệ thống: bộ lọc hành động

**Hiện trạng**

Trang nhật ký lọc được theo hành động, đối tượng và trạng thái (`FE/pages/audit/AuditLogPage.tsx:19-20`).

| Hành động yêu cầu | Hiện trạng |
|---|---|
| Xuất Excel | ✅ `EXPORT` có trong bộ lọc |
| Tạm dừng / Tiếp tục / Huỷ | ✅ `PAUSE` / `RESUME` / `CANCEL` |
| Khoá áp dụng bảng giá | ✅ Hành động "Khoá" + đối tượng "Bảng giá". Dòng nhật ký này không gắn workspace, nên chỉ SUPER_ADMIN thấy. |
| Nhân bản | ❌ Đang ghi là `CREATE`, nên không lọc riêng được |
| Bắn tin thử | 🟡 Gửi thử qua đầu số có `TEST_SEND`; bắn tin thử của chiến dịch **không ghi nhật ký** |

- Ngoài ra: `UNLOCK` có trong bộ lọc nhưng không chỗ nào ghi; khoá/mở khoá người dùng và workspace đều ghi là `UPDATE`.
- SRS (3.1.8–3.1.9) chỉ có nhật ký cho SuperAdmin, không có bộ lọc.

**Hướng phát triển**
- Thêm mã `DUPLICATE` cho nhân bản chiến dịch.
- Ghi `@Auditable(TEST_SEND)` cho bắn tin thử của chiến dịch.
- Ghi `LOCK` / `UNLOCK` cho khoá và mở khoá người dùng, workspace (theo Q19.3).
- Cập nhật `ACTIONS`, `DYNAMIC.auditAction`, i18n 3 ngôn ngữ, contract §8.

**Cần PO chốt**
- **Q19.1** Bộ lọc giữ dạng hành động + đối tượng (ví dụ "Khoá" + "Bảng giá"), hay cần mục gộp riêng như "Khoá áp dụng bảng giá"? Yêu cầu có thể được viết khi xem một bản deploy cũ hơn commit hiện tại; cần xác nhận còn thiếu gì.
- **Q19.2** OWNER có cần thấy các thao tác hệ thống ảnh hưởng tới workspace của mình (ví dụ khoá bảng giá) không?
- **Q19.3** Khoá/mở khoá người dùng và workspace có đổi sang ghi `LOCK` / `UNLOCK` không? (Dữ liệu cũ vẫn là `UPDATE`.)

### Mục 20 — Phân quyền: tách "Xem tệp KH", "Huỷ chiến dịch", "Xem nhật ký"

**Hiện trạng** Có 13 mã quyền: `WORKSPACE_VIEW/UPDATE`, `MEMBER_ADD`, `MEMBER_MANAGE`, `CAMPAIGN_VIEW/CREATE/UPDATE/SUBMIT/APPROVE/DELETE`, `SEGMENT_MANAGE`, `SECRET_KEY_MANAGE`, `REPORT_VIEW`.

| Chức năng | Quyền đang dùng |
|---|---|
| Xem tệp KH (danh sách, chi tiết, thuê bao trong tệp) | `CAMPAIGN_VIEW` (`SegmentController.java:81,94,101`; route và menu). Wizard cũng đọc `/segments`. |
| Tạo / import / xoá tệp KH | `SEGMENT_MANAGE` |
| Huỷ chiến dịch | `CAMPAIGN_UPDATE` (BE `CampaignController.java:158`, FE `campaignActions.tsx:49`) |
| Xem nhật ký workspace | SUPER_ADMIN hoặc `REPORT_VIEW` (quyền này cũng dùng cho Dashboard) |

**SRS** Không có danh mục quyền.
- 3.5.2 ghi xem danh sách tệp cần "quyền quản lý Segment".
- Nhật ký chỉ SuperAdmin xem.

**Hướng phát triển**
- Thêm 3 mã (tên đề xuất): `SEGMENT_VIEW`, `CAMPAIGN_CANCEL`, `AUDIT_VIEW`.
- Migration thêm các dòng ma trận mặc định theo Q20.1.
- Sửa `@PreAuthorize` và các guard ở FE (route, nav, nút).
- Cập nhật `Permission.java`, messages 4 file, `types.ts`, i18n `perm.*`, `DYNAMIC.perm`.
- Sửa test (đang khẳng định 13 quyền → 16); cập nhật contract §2 và CLAUDE.md (số quyền mặc định của từng vai trò).
- Trang Vai trò tự hiện quyền mới vì đọc từ `/admin/permissions`.

**Cần PO chốt**
- **Q20.1** Mặc định vai trò nào có từng quyền mới? Để nâng cấp mà không đổi hành vi, có thể cấp cho vai trò đang giữ quyền cũ:
  - `SEGMENT_VIEW` ← `CAMPAIGN_VIEW`;
  - `CAMPAIGN_CANCEL` ← `CAMPAIGN_UPDATE`;
  - `AUDIT_VIEW` ← `REPORT_VIEW`.

  Cần PO xác nhận cách cấp này.
- **Q20.2** Người có quyền tạo chiến dịch nhưng không có "Xem tệp KH" có chọn được tệp trong wizard không?
- **Q20.3** "Xem nhật ký" tách hẳn khỏi `REPORT_VIEW`, tức người xem dashboard không còn xem được nhật ký?

## 5. Lộ trình đề xuất

Cập nhật 18/12 sau khi đọc SRS_UniCampaign. Giai đoạn 1 đã xong (xem [Tiến độ](#tiến-độ)).

**Giai đoạn 2 — SRS đã đặc tả đủ, không phụ thuộc engine.** Mỗi dòng là một đợt nhỏ, đề xuất làm theo thứ tự:

| # | Việc | Căn cứ SRS | Cỡ |
|---|---|---|---|
| 1 | **Mục 20 — 16 quyền.** Thêm `SEGMENT_VIEW` (cả 3 vai trò), `CAMPAIGN_CANCEL` (OWNER, ADMIN), `AUDIT_VIEW` (OWNER, ADMIN); mặc định OWNER 16 / ADMIN 13 / MEMBER 8. Nhật ký tách khỏi `REPORT_VIEW`. MEMBER chỉ được sửa / tạm dừng / tiếp tục / huỷ chiến dịch do mình tạo (403 nếu của người khác). Migration bổ sung quyền cho dữ liệu ma trận đã có. | UC-20, BR-20.3, BR-20.4, BR-08.9 | M |
| 2 | **Mục 17 — validate workspace.** Mã `^[A-Za-z0-9_-]{2,32}$`, in hoa, không đổi sau khi tạo (FE hiện bỏ "-" và cắt 20 ký tự — sai); tên duy nhất không phân biệt hoa thường sau khi chuẩn hoá khoảng trắng; SĐT `^[+]?[0-9\s\-().]{8,32}$` gồm 8–15 chữ số; độ dài các trường. | BR-13.2, BR-13.3, BR-18.2, BR-18.3 | S |
| 3 | **Mục 15 — tệp khách hàng.** Lưu trữ (chỉ khi không còn chiến dịch chưa kết thúc tham chiếu) / Khôi phục; Tạo lại tại chỗ cho tệp FAILED (điều kiện cũ, sửa điều kiện, hoặc tải file mới); tooltip lý do lỗi trên badge; nhật ký ARCHIVE / UNARCHIVE. | UC-10, UC-12, BR-10.3, BR-12.2 | M |
| 4 | **Mục 16 (phần rõ).** Tên tệp ≤ 120 ký tự. | UC-11 | S |
| 5 | **Mục 18(a) — chọn tài khoản khớp.** Khi trùng email / SĐT, trả danh sách để chọn thay vì chỉ báo lỗi. | UC-14 bước 3a–5b | S |
| 6 | **Mục 8 — whitelist bắn thử.** Danh sách chung do SA quản lý ở tab Chính sách gửi chung (có cờ kích hoạt); bắn thử chiến dịch chỉ tới số trong whitelist; giao diện tối đa 10 số, BE 1..20; nhật ký ghi từng số và kết quả. | BR-06.17, UC-21 | M |
| 7 | **Mục 14 — thông báo.** Bảng thông báo lưu bền (tiêu đề, nội dung, đã đọc); sự kiện: Chờ duyệt → người có quyền duyệt; Đã duyệt / Đang chạy, Bị từ chối (kèm lý do), Hoàn thành, Tự dừng → người tạo; đẩy tức thời (SSE hoặc WebSocket — kế hoạch cũ đề xuất polling, SRS yêu cầu realtime); chuông có số chưa đọc (ẩn khi 0, "99+"), 5–10 mục, "Đánh dấu tất cả đã đọc", trang lịch sử lọc Tất cả / Chưa đọc / Đã đọc, 20 mục / trang; không gửi email. | UC-23, BR-23.4 | L |
| 8 | **Mục 7.1 — chi phí dự kiến.** Công thức đầy đủ (số tin ghép, số kỳ lặp, phí theo thời hạn), chốt lúc tạo / lưu, nhân bản tính lại; ngân sách tối đa không bắt buộc, nếu có thì ≥ chi phí dự kiến (BE kiểm). | BR-06.4, BR-06.6, BR-06.16 | M |
| 9 | **Mục 6 (phần cấu hình).** Trường "Chiến dịch loại trừ" (chọn nhiều chiến dịch Đang chạy toàn hệ thống, tìm theo tên / mã), hiện ở tab Cài đặt và màn duyệt; tab "Phép trừ tệp" A − B trong popup tạo tệp, có nút Ước tính. | BR-06.11, UC-11, BR-11.4 | M |
| 10 | **Mục 10 (phần không cần BI).** Danh mục "Mục tiêu chuẩn" do SA quản lý; khung xuất Excel dashboard. | UC-04, UC-21, BR-04.6 | M |

Phát hiện khi làm việc 3 (chưa xếp vào bảng): SRS còn đặc tả **làm mới tệp Từ thuộc tính** — chế độ "Chốt một lần" / "Làm mới tự động theo lịch" (ngày / tuần / tháng + giờ chạy) khi tạo tệp, nút "Làm mới dữ liệu" và "Cấu hình lịch làm mới" trên trang chi tiết, mốc "Lần làm mới gần nhất", job chạy sau đồng bộ dữ liệu ngày, bỏ qua tệp Lưu trữ / Đang tạo (UC-11, UC-12, BR-11.3, BR-12.4). Phần làm mới thủ công làm được ngay (giống Tạo lại nhưng từ Sẵn sàng); phần giữ danh sách đã chốt cho chiến dịch Một lần cần engine đợt 3. Cỡ M, đề xuất làm sau việc 4.

**Giai đoạn 3 — gắn với engine gửi tin đợt 3 và nguồn BI**
- Port bảng người nhận / tin gửi từ LaoAds trước.
- Sau đó: 5 (lấy mẫu ngẫu nhiên), 6 (đối soát loại trừ trước khi gửi), 7.2 (tự dừng khi chạm ngân sách), 9 (6 lớp chống làm phiền, thông số chờ BSD — vấn đề tồn đọng #6), 10 (chỉ số kinh doanh, top 5 ROI), 11 (chạy lại: cần số thuê bao gửi lỗi), 16(a) (lọc ngoại mạng, cần danh sách đầu số Unitel).

## 6. Checklist chung cho mỗi thay đổi

- **DB / BE:**
  - Migration bằng version mới (V13 trở đi); không sửa file đã chạy.
  - Repository mới thêm vào `RepositoryQueryValidationTest`.
- **Lỗi và contract:**
  - `ErrorCode` mới kèm `messages*.properties` (4 file).
  - Cập nhật `docs/API_CONTRACT_V1.md`.
  - Export `openapi.yaml` → `npm run gen:api` → sửa tay `types.ts`.
- **i18n:**
  - Đủ vi / en / lo.
  - Enum mới thêm vào `DYNAMIC` của `check-i18n.mjs` (perm, auditAction, campaign.history, …).
  - Chạy `node scripts/check-i18n.mjs`.
- **Thao tác người dùng:**
  - Mọi thao tác tạo / sửa / xoá / đổi trạng thái báo kết quả qua `notifyOk` / `notifyFail`.
  - Thao tác mới có `@Auditable`.
- **Kiểm tra:**
  - `./mvnw clean verify`, `npm run lint`, `npm run build`.
  - Kiểm UI trên BE thật (cluster PostgreSQL tạm).
- **Figma:** cập nhật sau khi commit (quy tắc ưu tiên cao trong CLAUDE.md).
- **CLAUDE.md:** cập nhật khi đổi quy tắc chung (số quyền, vòng đời, …).

## 7. Bảng câu hỏi chờ PO trả lời

Cột "Trả lời" điền ngày 18/12/2026 theo SRS_UniCampaign: ✅ SRS trả lời rõ · 🟡 trả lời một phần · ⚪ SRS không nói (vẫn cần PO / BSD). M1–M7 là [mâu thuẫn cần chốt](#mâu-thuẫn-cần-chốt).

| Mã | Câu hỏi (rút gọn) | Trả lời |
|---|---|---|
| Q1.1 | KPI tồn kho so kỳ trước: so giá trị cuối kỳ (A) hay đổi sang đếm phát sinh trong kỳ (B)? | ✅ (A): so giá trị cuối kỳ với kỳ so sánh = N ngày liền trước Ngày bắt đầu, cả 4 KPI (UC-04, màn hình dòng 4–7). Đã làm. |
| Q1.2 | Giữ preset 1/7/30 hay thêm 90 ngày? | ⚪ Không nói; SRS chỉ ghi mặc định 7 ngày, tối đa 90. Giữ 1 / 7 / 30. |
| Q1.3 | Giới hạn 90 ngày áp cho tab Báo cáo chiến dịch? Dashboard SA có date picker? | 🟡 Dashboard SA: không có bộ chọn ngày, so với mốc hiện tại − 7 ngày (UC-04 bước 2B) — khớp code. Tab Báo cáo chiến dịch: chu kỳ Ngày / Tuần / Tháng (UC-07) — mâu thuẫn M1. |
| Q1.4 | Kỳ trước = 0: ẩn % hay ghi "Không có dữ liệu so sánh"? | ✅ Trả null, hiện "không có dữ liệu so sánh", không hiện 100% / Infinity (UC-04 bước 3B). Đã đúng. |
| Q2.1 | Chiến dịch huỷ khi chưa chạy vẫn được xoá? | ✅ Có: Đã huỷ từ Chờ duyệt / Chờ lịch chạy xoá được (2.4.2). Đã làm. |
| Q2.2 | Chiến dịch đã chạy: chỉ giữ lại hay thêm Lưu trữ? | ✅ Chỉ giữ lại, không có lưu trữ chiến dịch (2.4.2). |
| Q2.3 | Hết hạn duyệt tính theo endAt hay startAt; chiến dịch không có endAt thì sao? | ✅ Theo `endAt`, chỉ với chiến dịch có `endAt`; không duyệt được và tự chuyển Đã huỷ (2.4.2, UC-09). Đã làm, kể cả chuyển ngay khi bấm Duyệt. |
| Q2.4 | Lịch sử ghi "Huỷ" hay "Hết hạn duyệt"; có báo người tạo? | 🟡 Lịch sử ghi người thực hiện hệ thống kèm ghi chú (BR-07.6) — đã làm. Báo người tạo: UC-23 không có sự kiện này. |
| Q2.5 | DRAFT/REJECTED quá hạn có xử lý gì không? | ⚪ Không nói. Không xử lý. |
| Q2.6 | Chạy đủ maxRuns trước endAt có tính là hết lịch? | ⚪ Không nói (engine). |
| Q3.1 | Toast "Đổi mật khẩu thành công" hay đúng chữ "Đã đổi mật khẩu"? | ✅ "Đã đổi mật khẩu" (UC-03 bước 5). Đã sửa. |
| Q3.2 | Thống nhất tối thiểu 8 ký tự ở BE? | 🟡 Màn hình yêu cầu ≥ 8; SRS để là vấn đề tồn đọng #3 — mâu thuẫn M6. |
| Q4.1 | Ẩn những chữ nào trên trang đăng nhập? | ✅ UC-01 mô tả đủ các thành phần; trang hiện tại đã khớp, không phải sửa. |
| Q5.1 | Mẫu thử lấy một lần hay mỗi kỳ lấy lại? | ⚪ Chỉ nói lấy ngẫu nhiên tối đa 1.000 thuê bao theo tệp (BR-05.1). Engine. |
| Q5.2 | Nhóm đối chứng chia trong mẫu thử? | ⚪ Không nói. |
| Q5.3 | testLimit mặc định 10 (SRS) hay để trống? | ✅ Để trống, bắt buộc nhập 1..1.000 ở Bước 2 (BR-05.1, UC-06). Code đã đúng. |
| Q6.1 | "Active" gồm những trạng thái nào? | ✅ Chỉ chiến dịch Đang chạy (BR-06.11). Đã làm (đợt 2): chỉ chọn được chiến dịch `RUNNING`. |
| Q6.2 | Loại theo cả tệp hay chỉ thuê bao đã nhận; có tính nhóm đối chứng? | 🟡 Loại toàn bộ thuê bao trong tập đối tượng của chiến dịch loại trừ (BR-06.11). Nhóm đối chứng: không nói. Engine đợt 3 làm theo tập đối tượng; nhóm đối chứng vẫn chờ PO. |
| Q6.3 | Được chọn chiến dịch của workspace khác không? | ✅ Có: chiến dịch Đang chạy "trên hệ thống", tìm theo tên / mã (BR-06.11). Đã làm (đợt 2): `GET /campaigns/exclusion-candidates` trả mã, tên, workspace của chiến dịch Đang chạy mọi workspace. |
| Q6.4 | Đối soát lúc duyệt, lúc bắt đầu hay trước mỗi lần gửi? | ✅ Trước khi gửi tin (BR-06.11) — engine. Đợt 2 chỉ lưu cấu hình; tạm giữ id đã chọn khi chiến dịch đó kết thúc, engine chỉ loại theo chiến dịch còn chạy lúc gửi. |
| Q6.5 | Có cần phép trừ tệp A−B ở màn Tệp KH? | ✅ Có: tab "Phép trừ tệp" trong popup tạo tệp; A = 1 tệp Sẵn sàng, B = một hoặc nhiều tệp; kết quả là tệp độc lập mới (UC-11, BR-11.4). Đã làm (đợt 2): tab "Phép trừ tệp (A − B)", tối đa 20 tệp B, có Ước tính. |
| Q6.6 | Có cần loại trùng tự động giữa các chiến dịch tặng quà song song? | 🟡 Là một trong 6 lớp chống làm phiền (BR-06.18); thông số chờ BSD (vấn đề tồn đọng #6). |
| Q7.1 | Đếm tin ghép GSM-7/UCS-2; link tracking đếm theo chữ hiển thị hay URL? | 🟡 ≤ 160 ký tự = 1 tin, trên 160 thì 153 ký tự / tin, tối đa 459 (BR-06.4); UCS-2 không nói — mâu thuẫn M5. Link tracking: người dùng chốt 18/12 đếm theo văn bản hiển thị. Đã làm (đợt 2 việc 8): 160 / 153 theo văn bản hiển thị. |
| Q7.2 | Số kỳ lặp khi maxRuns trống? | ✅ Chạy 1 lần hoặc vô hạn (Theo sự kiện, Lặp lại không có ngày kết thúc) ⇒ Số kỳ lặp = 1 (BR-06.6). Đã làm: lặp có ngày kết thúc thì đếm mọi lần chạy của các khung trong khoảng chạy (áp `maxRuns`). |
| Q7.3 | Cách tính "phí theo thời hạn" và loại hành động áp dụng? | 🟡 Cộng "Phí theo thời hạn" trong công thức mỗi nhóm, theo bảng giá (cố định Kip hoặc % đơn giá) (BR-06.6). Loại hành động áp dụng: không nói. Đã làm (tạm): `timePricePercentage` ? đơn giá × % : `timePrice`, cộng một lần mỗi hành động của nhóm, mọi loại hành động có giá trong bảng — mâu thuẫn M7. |
| Q7.4 | Điều kiện journey có làm giảm chi phí dự kiến? | ⚪ Không nói. Không giảm. Đã làm: không giảm. |
| Q7.5 | Tính lại chi phí cho chiến dịch cũ? | ✅ Chốt lúc tạo / lưu; nhân bản tính lại; gửi duyệt lại hoặc duyệt giữ nguyên (BR-06.6) ⇒ không tính lại chiến dịch cũ. Chưa có bảng giá LOCKED ⇒ 0 ₭, không chặn duyệt. Đã làm: lưu và nhân bản tính lại; gửi duyệt / duyệt không tính lại. |
| Q7.6 | Chạm ngân sách: Tạm dừng, Hoàn thành hay Huỷ? | 🟡 "Tự động dừng" và báo người tạo "Tự dừng" (BR-06.16, UC-23); không nói trạng thái đích. **Người dùng chốt 24/12:** chuyển Hoàn thành, lịch sử ghi AUTO_STOP, báo người tạo (đã làm, 0a05c40). |
| Q7.7 | Dừng trước khi vượt hay cho vượt trong lô đang gửi? | ⚪ Chỉ nói "chạm hoặc vượt" thì dừng (BR-06.16). **Người dùng chốt 24/12:** kiểm trước từng tin, không gửi tin làm vượt ngân sách; đơn giá chốt lúc gửi ghi trên từng tin (đã làm, 0a05c40). |
| Q7.8 | Ngưỡng cảnh báo sớm và người nhận? | ⚪ Không nói. |
| Q7.9 | Ngân sách tối đa có bắt buộc? | ✅ Không bắt buộc; nếu > 0 thì phải ≥ chi phí dự kiến (BR-06.16). Đã làm: BE kiểm khi gửi duyệt, âm bị chặn khi lưu. |
| Q8.1 | Whitelist áp cho đường gửi thử nào? | ✅ Bắn tin thử ở Bước 6 wizard chiến dịch, kể cả hành động cộng ưu đãi (cộng thật) (BR-06.17). Đã làm (đợt 2 việc 6): chỉ chặn `POST /campaigns/test-send`. |
| Q8.2 | Danh sách chung hay theo workspace; ai quản lý? | ✅ Một danh sách chung, SA quản lý ở UC-21 tab Chính sách gửi chung, có cờ kích hoạt (BR-06.17, UC-21). Đã làm: cờ bật / tắt trên từng số (tạm làm, xem Tiến độ đợt 2 việc 6). |
| Q8.3 | Tối đa 10 hay 20 số mỗi lần? | ✅ Giao diện tối đa 10 số, BE nhận 1..20 mỗi lần gọi (UC-06). Đã làm: FE 10, BE 1..20. |
| Q9.1 | Nguồn blacklist / VIP / nội bộ / doanh nghiệp? | 🟡 Danh sách Blacklist / VIP / nội bộ / doanh nghiệp do SA quản lý tập trung (BR-06.18, BR-21.6); nguồn dữ liệu không nói. |
| Q9.2 | Áp cho mọi loại tin hay chỉ quảng cáo? | 🟡 Lớp 1 ghi "không gửi tin quảng cáo" (BR-06.18); chi tiết chờ BSD. |
| Q9.3 | Cú pháp, đầu số và gateway nhận opt-out? | 🟡 Có cơ chế cú pháp Opt-out (BR-21.6); cú pháp, đầu số chờ BSD (vấn đề tồn đọng #6). |
| Q9.4 | Ngưỡng tần suất ngày/tuần; theo kênh; vượt thì bỏ hay dời? | 🟡 Giới hạn số tin quảng cáo / thuê bao / ngày và tuần (BR-21.6); ngưỡng chờ BSD. |
| Q9.5 | Mã khoá 2 chiều; cách nhận biết rời mạng? | ⚪ Chờ BSD (vấn đề tồn đọng #6). |
| Q9.6 | Ưu tiên chiến dịch nào khi trùng giữa các workspace? | ⚪ Chờ BSD. |
| Q9.7 | "Cùng ưu đãi" xác định thế nào; X ngày ở đâu? | ⚪ Chờ BSD (X ngày là thông số cấu hình). |
| Q9.8 | SUPER_ADMIN có được bỏ qua quy tắc? | ⚪ Không nói. |
| Q9.9 | (24/12) Giá trị N tin/ngày, M tin/tuần, X ngày chống tặng lặp? | ⚪ Chờ BSD (SRS vấn đề tồn đọng #6). Đã làm ô cấu hình N, M (mặc định tắt); X chưa làm vì bộ máy chưa thực thi hành động tặng. |
| Q9.10 | (24/12) Frequency Cap tính mọi tin chiến dịch hay chỉ tin quảng cáo? Có loại tin nào được miễn? | ⚪ SRS: "không tính tin giao dịch / cấu hình miễn trừ" nhưng hệ thống chưa phân loại tin. Tạm làm: tính mọi tin SMS / WhatsApp của chiến dịch. |
| Q9.11 | (24/12) Danh sách không gửi nạp từ nguồn nào (hệ thống cũ, BI/OCS, hay SA nhập tay)? | ⚪ Tạm làm: SA nhập tay hoặc import file. |
| Q9.12 | (24/12) Opt-out: gateway nào chuyển tin MO về, cú pháp đăng ký nhận lại? | ⚪ Chưa có luồng nhận MO. |
| Q10.1 | Danh mục tiêu chuẩn là nhóm, mục tiêu hay cả hai; phạm vi; ai quản lý? | ✅ Danh mục "Mục tiêu chuẩn" do SA quản lý ở UC-21 (thêm / sửa / bật tắt). Đã làm (đợt 2): V18 + thẻ ở tab Chính sách gửi chung, wizard bước 5 chọn từ danh mục. |
| Q10.2 | Định nghĩa và nguồn BI của từng chỉ số hiệu quả? | 🟡 Quy tắc tính ở BR-04.5 (so với nhóm đối chứng, không có thì so trước / sau); nguồn BI chưa có. |
| Q10.3 | Tiêu chí và số lượng top hiệu quả? | ✅ Top 5 chiến dịch theo ROI (UC-04, BR-04.6). |
| Q10.4 | Nội dung và phạm vi xuất Excel? | ✅ .xlsx theo workspace và khoảng ngày đang chọn (kèm kỳ so sánh), các sheet Tổng quan KPI, Xu hướng theo ngày, Hiệu quả theo kênh, Top 5 chiến dịch ROI…; quyền `REPORT_VIEW` (BR-04.6). Đã làm (đợt 2): `GET /dashboard/export`, 5 sheet; số liệu kinh doanh = 0 tới khi có engine / BI. |
| Q10.5 | Khối bổ sung đặt ở dashboard nào? | ✅ Dashboard workspace (UC-04). |
| Q10.6 | Tên mục tiêu chuẩn có cần đủ 3 ngôn ngữ (vi / en / lo)? | ⚪ SRS không nói. Tạm làm: một tên như SA nhập (giống tên nhóm chiến dịch); 4 mục mặc định đặt tên tiếng Việt. |
| Q10.7 | Chọn mục tiêu chuẩn ở bước 5 có bắt buộc? | ⚪ SRS không ghi bắt buộc. Tạm làm: không bắt buộc; chiến dịch chưa chọn vào dòng "(Chưa chọn mục tiêu)" khi xuất Excel. |
| Q10.9 | (24/12) Khi chưa có doanh thu, Top 5 xếp theo gì? | ⚪ Tạm làm: tỷ lệ gửi thành công (hoà: gửi nhiều hơn). ROI cần doanh thu tăng thêm và VAT (%) chưa có nguồn. |
| Q10.10 | (24/12) Nguồn "người dùng app mới" (đăng ký / đăng nhập app lần đầu)? | ⚪ Chưa có nguồn; snapshot chỉ có cờ `LOGIN_SUPERAPP` theo ngày. |
| Q10.8 | Sheet "Hiệu quả theo Nhóm & Mục tiêu" tính những chiến dịch nào? | ⚪ SRS chỉ nói "phát sinh số liệu trong kỳ" — chưa có số liệu gửi. Tạm làm: chiến dịch có lúc Đang chạy trong khoảng ngày (dựng từ lịch sử). |
| Q11.1 | Chạy lại: phương án A (bản mới) hay B (tại chỗ)? | ✅ (A) bản mới: chiến dịch mới chỉ gồm thuê bao gửi lỗi của lần chạy gốc, kế thừa cấu hình và nội dung (BR-08.8). |
| Q11.2 | Trạng thái nào được chạy lại? | ✅ Hoàn thành, hoặc Đã huỷ sau khi chạy, với số gửi lỗi > 0 (BR-08.8, UC-08). |
| Q11.3 | Có phải duyệt lại? | ✅ Bắt buộc phê duyệt (BR-08.8). |
| Q11.4 | Tệp KH dựng lại hay dùng tập cũ? | ✅ Tập thuê bao gửi lỗi của lần chạy gốc (BR-08.8). |
| Q11.5 | Quyền dùng cho chạy lại? | ✅ Quyền Tạo chiến dịch; Thành viên cũng được (sinh chiến dịch mới của chính mình) (UC-08, BR-08.9). |
| Q11.6 | Chạy lại gửi lại toàn bộ hành động cho thuê bao có ≥ 1 tin lỗi, hay chỉ hành động bị lỗi? | ⚪ SRS chỉ nói "thuê bao gửi lỗi". Tạm làm: toàn bộ hành động (Nháp kế thừa đủ, người dùng tự bớt hành động trước khi gửi duyệt). |
| Q12.1 | "Dashboard" = header trang chi tiết chiến dịch? | ✅ Header trang Chi tiết chiến dịch và cuối mỗi dòng danh sách (UC-05, UC-07, UC-08). Đã làm. |
| Q12.2 | Tiếp tục / Chỉnh sửa / Gửi duyệt giữ là nút riêng? | ✅ Không: mọi thao tác nằm trong ⋯ (UC-07, UC-08). Đã làm. |
| Q12.3 | Icon ⋮ hay ⋯? | ✅ ⋯ (UC-08). |
| Q14.1 | Sự kiện và người nhận thông báo? | ✅ Chờ duyệt → người có quyền duyệt; Đã duyệt / Đang chạy, Bị từ chối (kèm lý do), Hoàn thành, Tự dừng → người tạo (UC-23). Đã làm (đợt 2 việc 7) trừ Tự dừng (engine đợt 3); các điểm tạm làm xem Tiến độ đợt 2 việc 7. |
| Q14.2 | Thời gian lưu thông báo? | ⚪ Lưu lịch sử, không nói thời hạn. Đã làm: lưu không thời hạn, chưa có job xoá. |
| Q14.3 | Làm mới định kỳ hay realtime? | ✅ Đẩy tức thời (BR-23.4) — khác đề xuất polling của kế hoạch. Đã làm: SSE, kèm tải lại số đếm 60 s/lần làm dự phòng. |
| Q14.4 | Có gửi email kèm? | ✅ Không gửi email (BR-23.4). Đã làm: không gửi email. |
| Q15.1 | Lưu trữ có khôi phục được; tệp đang dùng có được lưu trữ? | ✅ Khôi phục được (Lưu trữ → Sẵn sàng); chỉ lưu trữ khi không còn chiến dịch chưa kết thúc tham chiếu (UC-10, BR-10.3). |
| Q15.2 | "Tạo lại" là dựng lại tại chỗ hay mở form điền sẵn? | ✅ Tại chỗ: dựng lại với điều kiện cũ, sửa điều kiện rồi dựng, hoặc tải file mới cho tệp File; không tạo bản ghi mới (BR-12.2). |
| Q15.3 | Lưu tệp FILE import lỗi thành bản ghi FAILED? | 🟡 Không: file sai định dạng hoặc 0 số hợp lệ bị từ chối ngay, không tạo tệp (UC-11, BR-11.7). FAILED dành cho lỗi khi dựng, phải lưu lý do (BR-12.2). |
| Q16.1 | Danh sách đầu số Unitel chính thức? | ⚪ SRS yêu cầu đối chiếu đầu số mạng Unitel nhưng không liệt kê (BR-11.7). Vẫn cần danh sách. |
| Q16.2 | Lọc rời mạng/khoá theo snapshot OCS; khi bảng trống thì sao? | 🟡 Đối chiếu trạng thái trên `LADS_SUBSCRIBER_PROFILE` (BR-11.7); bảng trống thì sao: không nói. |
| Q16.3 | Dòng trùng có tính là lỗi? | ✅ Không: đếm riêng "số dòng trùng đã loại" (BR-11.7). Đã làm. |
| Q16.4 | Định dạng, số dòng tối đa, thời hạn lưu file lỗi? | 🟡 "Tuỳ chọn xuất danh sách dòng lỗi" (BR-11.7); không nói định dạng, số dòng, thời hạn. |
| Q16.5 | Giữ cho import csv hay chỉ xlsx/xls? | ✅ Giữ csv (UTF-8, tự bỏ BOM, phân tách bằng `,` `;` hoặc tab) (BR-11.5). Code đã đúng. |
| Q17.1 | Quy chuẩn ký tự và độ dài của Mã workspace? | ✅ `^[A-Za-z0-9_-]{2,32}$`, chuẩn hoá in hoa, duy nhất (UC-18, BR-18.3). Đã sửa FE (đợt 2). |
| Q17.2 | Cách so trùng tên; xử lý dữ liệu đã trùng? | 🟡 Tên duy nhất toàn hệ thống, so sau khi chuẩn hoá khoảng trắng, không phân biệt hoa thường (BR-13.2, BR-18.2). Dữ liệu đã trùng: không nói. **Tạm làm:** không thêm unique index; workspace đã trùng vẫn sửa được nếu không đổi tên. |
| Q17.3 | Định dạng SĐT; áp cả cho người dùng? | 🟡 `^[+]?[0-9\s\-().]{8,32}$`, gồm 8–15 chữ số (BR-13.3). Người dùng: UC-19 chỉ ghi "đúng định dạng SĐT nếu nhập". **Tạm làm:** dùng chung quy chuẩn BR-13.3. |
| Q17.4 | Độ dài tối đa từng trường? | ✅ Tên 1–255, mô tả ≤ 1.000, người liên hệ ≤ 255, email ≤ 255, username chủ sở hữu 1–64 (BR-13.3, BR-18.3). |
| Q18.1 | Trùng nhiều tài khoản: báo lỗi hay cho chọn; email/SĐT có unique? | ✅ Nhập tên đăng nhập chính xác hoặc chọn từ danh sách tài khoản khớp (UC-14); email / SĐT không bắt buộc duy nhất (BR-19.3). Đã làm cả hai cách (đợt 2 việc 5). |
| Q18.2 | Workspace được phép không có OWNER? SA có bị chặn? | ✅ Luôn ≥ 1 OWNER ACTIVE, kể cả khi SA thao tác (BR-14.3). Đã làm; dữ liệu demo BCD trái quy tắc (M4). |
| Q18.3 | Chuyển giao: vai trò OWNER cũ, ai được chuyển, người nhận phải là thành viên? | ✅ Hai bước thủ công: nâng / thêm OWNER mới, rồi hạ OWNER cũ, gỡ nếu rời đơn vị (BR-14.9). Không cần endpoint. |
| Q18.4 | Câu thông báo khi bị gỡ khỏi workspace đang mở? | ⚪ Không nói. Giữ câu hiện tại. |
| Q19.1 | Bộ lọc dạng hành động + đối tượng hay mục gộp; còn thiếu gì? | ✅ Giữ hành động + đối tượng; "Tạo mới" gồm cả nhân bản (UC-17). Đã làm. |
| Q19.2 | OWNER có thấy thao tác hệ thống ảnh hưởng workspace mình? | ✅ Không (BR-17.1). Đã làm. |
| Q19.3 | Khoá/mở khoá ghi LOCK/UNLOCK thay cho UPDATE? | ✅ Ghi LOCK / UNLOCK (BR-17.5) — đã có từ trước. |
| Q20.1 | Vai trò mặc định của 3 quyền mới? | ✅ `SEGMENT_VIEW`: cả 3 vai trò; `CAMPAIGN_CANCEL`, `AUDIT_VIEW`: OWNER, ADMIN ⇒ OWNER 16 / ADMIN 13 / MEMBER 8 (UC-20). |
| Q20.2 | Wizard có cần quyền Xem tệp KH để chọn tệp? | ⚪ Không nói. **Tạm làm:** GET `/segments` (danh sách) cho cả người có `CAMPAIGN_CREATE` hoặc `CAMPAIGN_UPDATE`, để wizard chọn được tệp; chi tiết và thuê bao của tệp vẫn cần `SEGMENT_VIEW`. Cần PO xác nhận. |
| Q20.3 | Xem nhật ký tách hẳn khỏi REPORT_VIEW? | ✅ Có (BR-20.3). |
