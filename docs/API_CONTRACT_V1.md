# UniCampaign — Hợp đồng API v1 (đợt 1)

Base URL: `{host}/api/v1` (BE context-path `/api`, controller prefix `/v1`). Dev: `http://localhost:8095/api/v1`.

Tài liệu này là **nguồn chung** cho BE (`unicampaign-backend`) và FE (`unicampaign-web`). Khi BE chạy được, springdoc sinh `docs/openapi.yaml` → FE `npm run gen:api`. Cho tới lúc đó, FE type tay theo file này (`src/api/types.ts`).

## 1. Quy ước chung

### Envelope (giữ đúng định dạng SRS LaoAds)

Thành công:
```json
{ "success": true, "data": <T>, "message": null, "statusCode": "OK" }
```
Danh sách phân trang (page bắt đầu từ 0):
```json
{ "success": true, "data": [<T>...], "statusCode": "OK",
  "metaData": { "totalPages": 3, "currentPage": 0, "pageSize": 10, "totalItems": 25 } }
```
Lỗi (HTTP status đúng ngữ nghĩa 400/401/403/404/409/500):
```json
{ "success": false, "data": null, "message": "Thông báo đã dịch theo Accept-Language",
  "statusCode": "MEMBER_DUPLICATE", "requestId": "a1b2c3", "errors": [{ "field": "role", "message": "..." }] }
```
`statusCode` lỗi chuẩn: `UNAUTHORIZED` (401), `TOKEN_EXPIRED` (401), `FORBIDDEN` (403), `NOT_FOUND` (404), `VALIDATION_ERROR` (400, có `errors`), `INVALID_PARAM` (400), `BAD_REQUEST_BODY` (400), `CONFLICT` (409), `INTERNAL_ERROR` (500), cộng các mã nghiệp vụ ở từng mục (mã thêm đợt QA 28/11/2026: `SELF_APPROVAL_FORBIDDEN` 403, `CAMPAIGN_NAME_DUPLICATE` 409 — §9; mã thêm 2026-12-18: `MEMBER_USER_LOCKED`, `MEMBER_IDENTIFIER_AMBIGUOUS`, `LAST_OWNER` 409 — §4, §5).

### Header
- `Authorization: Bearer <accessToken>` — mọi endpoint trừ `/auth/login`, `/auth/refresh`, `/auth/vsa/*`.
- `X-Workspace-Id: <id>` — bắt buộc với endpoint **thuộc workspace** (đánh dấu 🏢). Thiếu → 400 `WORKSPACE_REQUIRED`; user không phải thành viên ACTIVE (và không phải SUPER_ADMIN) → 403.
- `Accept-Language: vi | en | lo` — chọn ngôn ngữ `message`.

### Kiểu dữ liệu
- `id`: số nguyên (Long) dạng JSON number.
- Thời gian: ISO-8601 có offset, vd `2026-11-15T09:30:00+07:00`.
- JSON field: camelCase.

## 2. Phân quyền

- **System role** (trên user): `SUPER_ADMIN` | `USER`. SUPER_ADMIN qua mọi kiểm tra quyền, kể cả không là thành viên workspace.
- **Workspace role** (trên thành viên): `OWNER` | `ADMIN` | `MEMBER`.
- **Permission** (ma trận role → permission, SUPER_ADMIN sửa được):

| Code | OWNER | ADMIN | MEMBER |
|---|---|---|---|
| `WORKSPACE_VIEW` | ✔ | ✔ | ✔ |
| `WORKSPACE_UPDATE` | ✔ | | |
| `MEMBER_ADD` — thêm thành viên | ✔ | ✔ | |
| `MEMBER_MANAGE` — đổi vai trò / gỡ thành viên | ✔ | | |
| `CAMPAIGN_VIEW` | ✔ | ✔ | ✔ |
| `CAMPAIGN_CREATE` | ✔ | ✔ | ✔ |
| `CAMPAIGN_UPDATE` | ✔ | ✔ | ✔ |
| `CAMPAIGN_SUBMIT` | ✔ | ✔ | ✔ |
| `CAMPAIGN_APPROVE` | ✔ | ✔ | |
| `CAMPAIGN_DELETE` | ✔ | ✔ | |
| `SEGMENT_MANAGE` | ✔ | ✔ | ✔ |
| `SECRET_KEY_MANAGE` | ✔ | | |
| `REPORT_VIEW` | ✔ | ✔ | ✔ |

Theo quyết định PO ngày 28/11/2026 (QA DEV-003): chỉ OWNER đổi vai trò, gỡ thành viên, sửa workspace; ADMIN chỉ thêm thành viên vai trò ADMIN/MEMBER (SRS 3.3.4, 3.4.2–3.4.4). Ma trận mặc định áp dụng qua migration V6 (OWNER 13 quyền, ADMIN 10, MEMBER 7); SUPER_ADMIN vẫn sửa được ma trận. Workspace không có OWNER thì chỉ SUPER_ADMIN đổi vai trò / gỡ / sửa workspace được.

Quy tắc thành viên (SRS 3.4): chỉ OWNER được gán/thu hồi vai trò OWNER; không đổi vai trò của chính mình; không gỡ OWNER; không tự gỡ mình; không thêm trùng.

## 3. Auth

| Method | Path | Body | Trả về `data` |
|---|---|---|---|
| POST | `/auth/login` | `{ username, password }` | `AuthTokens` |
| POST | `/auth/refresh` | `{ refreshToken }` | `AuthTokens` (refresh token xoay vòng, token cũ bị thu hồi) |
| POST | `/auth/logout` | `{ refreshToken }` | `null` |
| GET | `/auth/vsa/config` | — | `{ enabled: boolean, loginUrl: string \| null }` |
| POST | `/auth/vsa/login` | `{ ticket, service }` | `AuthTokens` — 400 `VSA_DISABLED` nếu chưa cấu hình |
| POST | `/auth/change-password` | `{ oldPassword, newPassword }` | `null` — sai mật khẩu cũ → **400** `WRONG_PASSWORD` (không 401) |
| GET | `/me` | — | `MeResponse` |

```ts
AuthTokens = { accessToken: string; refreshToken: string; expiresIn: number /*giây*/; user: UserDto }
UserDto = { id: number; username: string; fullName: string | null; email: string | null; phone: string | null;
            systemRole: 'SUPER_ADMIN' | 'USER'; status: 'ACTIVE' | 'LOCKED'; lastLoginAt: string | null; createdAt: string }
MeResponse = { user: UserDto; workspaces: MyWorkspace[] }
MyWorkspace = { id: number; code: string; name: string; status: 'ACTIVE' | 'LOCKED';
                role: 'OWNER' | 'ADMIN' | 'MEMBER' | null /* null khi SUPER_ADMIN không là thành viên */;
                permissions: string[] /* SUPER_ADMIN: toàn bộ */ }
```
Access token 30 phút; refresh token 7 ngày (lưu hash). 401 `TOKEN_EXPIRED` khi access token hết hạn → FE gọi `/auth/refresh` một lần rồi gửi lại request.
Khoá tài khoản / đổi `systemRole` có hiệu lực từ request kế tiếp: trạng thái và system role đọc theo DB mỗi request (cache ≤ 60 giây, evict ngay khi SUPER_ADMIN đổi), token cũ của user bị khoá / không còn tồn tại → 401 `UNAUTHORIZED` (QA DEV-002). DB không truy cập được → tạm dùng claim trong token.

## 4. Workspace

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/workspaces/my` | đăng nhập | = `MeResponse.workspaces` (chỉ ACTIVE) |
| GET | `/workspaces/{id}` | `WORKSPACE_VIEW` (theo ma trận, như danh sách thành viên — QA DEV-102) hoặc SUPER_ADMIN | `Workspace` |
| PUT | `/workspaces/{id}` | `WORKSPACE_UPDATE` | body `{ name, description, contactName, contactEmail, contactPhone }` |
| GET | `/admin/workspaces?page&size&query&status` | SUPER_ADMIN | page `Workspace` (+ `memberCount`) |
| POST | `/admin/workspaces` | SUPER_ADMIN | `{ code, name, description?, ownerUsername }` → tạo + gán OWNER. Trùng code → 409 `WORKSPACE_CODE_DUPLICATE`; owner đang bị khoá → 409 `MEMBER_USER_LOCKED` (2026-12-18) |
| PATCH | `/admin/workspaces/{id}/status` | SUPER_ADMIN | `{ status: 'ACTIVE' \| 'LOCKED' }` |

```ts
Workspace = { id: number; code: string; name: string; description: string | null; status: 'ACTIVE' | 'LOCKED';
              contactName: string | null; contactEmail: string | null; contactPhone: string | null;
              memberCount: number; createdAt: string; updatedAt: string | null }
```

## 5. Thành viên 🏢 (`{id}` trong path phải trùng `X-Workspace-Id`)

| Method | Path | Quyền | Body / Query |
|---|---|---|---|
| GET | `/workspaces/{id}/members` | `WORKSPACE_VIEW` | `?page&size&query&role&status` — query tìm theo tên/username/email |
| POST | `/workspaces/{id}/members` | `MEMBER_ADD` | `{ identifier /* username, email hoặc SĐT */, role }` → 404 `USER_NOT_FOUND`, 409 `MEMBER_DUPLICATE`, 403 `OWNER_ONLY` (ADMIN gán OWNER); từ 2026-12-18: tài khoản đang bị khoá → 409 `MEMBER_USER_LOCKED`; `identifier` khớp nhiều hơn một tài khoản (vd. hai user cùng SĐT) → 409 `MEMBER_IDENTIFIER_AMBIGUOUS`, nhập username để chọn đúng người |
| PUT | `/workspaces/{id}/members/{memberId}/role` | `MEMBER_MANAGE` | `{ role }` → 400 `CANNOT_CHANGE_SELF`, 403 `OWNER_ONLY`; hạ vai trò OWNER ACTIVE cuối cùng của workspace → 409 `LAST_OWNER` (áp dụng cả SUPER_ADMIN, 2026-12-18) |
| DELETE | `/workspaces/{id}/members/{memberId}` | `MEMBER_MANAGE` | → 400 `CANNOT_REMOVE_OWNER` / `CANNOT_REMOVE_SELF` |

```ts
Member = { id: number; userId: number; username: string; fullName: string | null; email: string | null; phone: string | null;
           role: 'OWNER' | 'ADMIN' | 'MEMBER'; status: 'ACTIVE' | 'REVOKED'; joinedAt: string }
```

## 6. Quản trị user & ma trận quyền (SUPER_ADMIN)

| Method | Path | Body |
|---|---|---|
| GET | `/admin/users?page&size&query&status&systemRole` | page `UserDto` |
| POST | `/admin/users` | `{ username, fullName, email?, phone?, password, systemRole }` → 409 `USERNAME_DUPLICATE` |
| PUT | `/admin/users/{id}` | `{ fullName, email?, phone?, systemRole }` |
| PATCH | `/admin/users/{id}/status` | `{ status: 'ACTIVE' \| 'LOCKED' }` — không tự khoá mình (400 `CANNOT_LOCK_SELF`) |
| POST | `/admin/users/{id}/reset-password` | `{ newPassword }` |
| GET | `/admin/permissions` | `PermissionDef[]` = `{ code, group: 'WORKSPACE'\|'MEMBER'\|'CAMPAIGN'\|'SEGMENT'\|'SECRET_KEY'\|'REPORT', description }` |
| GET | `/admin/roles` | `RoleDef[]` = `{ code: 'OWNER'\|'ADMIN'\|'MEMBER', name, permissions: string[] }` |
| PUT | `/admin/roles/{code}/permissions` | `{ permissions: string[] }` → `RoleDef` |

## 7. Bảng giá (Quản lý chi phí)

Đọc: mọi user đăng nhập. Ghi: SUPER_ADMIN. Một thời điểm chỉ có **1** bảng `LOCKED` (đang áp dụng); khoá bảng mới → bảng LOCKED cũ chuyển `ENDED`.

| Method | Path | Ghi chú |
|---|---|---|
| GET | `/price-quotes?page&size&status` | page `PriceQuote` (sort createdAt desc) |
| GET | `/price-quotes/active` | bảng LOCKED hiện hành hoặc `null` |
| GET | `/price-quotes/{id}` | `PriceQuote` |
| POST | `/price-quotes` | `{ name, note?, items: PriceItemInput[] }` → tạo `DRAFT` |
| PUT | `/price-quotes/{id}` | chỉ khi `DRAFT`, ngược lại 409 `PRICE_QUOTE_NOT_DRAFT` |
| POST | `/price-quotes/{id}/lock` | `DRAFT` → `LOCKED` |
| DELETE | `/price-quotes/{id}` | chỉ `DRAFT` |

```ts
ActionType = 'TOP_UP' | 'ADD_MONEY' | 'ADD_PROMOTION' | 'ADD_DATA' | 'ADD_SMS' | 'ADD_CALL_MINUTES' | 'ADD_PACKAGE'
           | 'REGISTER_CRBT' | 'REGISTER_LAOTV' | 'NOTIFICATION_SMS' | 'NOTIFICATION_EMAIL' | 'NOTIFICATION_WHATSAPP' | 'NOTIFICATION_USSD'
PriceItemInput = { actionType: ActionType; unitPrice: number; timePrice: number; timePricePercentage: boolean }
PriceQuote = { id: number; name: string; note: string | null; status: 'DRAFT' | 'LOCKED' | 'ENDED'; currency: 'LAK';
               items: PriceItemInput[]; lockedAt: string | null; lockedBy: string | null;
               createdAt: string; createdBy: string | null; updatedAt: string | null }
```

## 8. Nhật ký hệ thống

| Method | Path | Quyền |
|---|---|---|
| GET | `/audit-logs?page&size&actor&actionType&entityType&status&from&to` | SUPER_ADMIN: tất cả; còn lại cần `REPORT_VIEW` + 🏢 (chỉ log của workspace đó) |
| GET | `/audit-logs/export?…cùng filter` | như trên; trả file `.xlsx` (không bọc envelope), có cột Trạng thái và Mã lỗi |

`from`, `to` (cả danh sách và export, từ 2026-12-18 theo SRS UniCampaign BR-17.6): để trống một hoặc cả hai mốc thì không giới hạn; nhập cả hai thì `from > to` → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRange`) và **Đến − Từ > 90 ngày** → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRangeTooLong`). FE chặn sớm hơn một ngày: lịch chỉ cho chọn tối đa 90 ngày tính cả hai đầu.

```ts
AuditLog = { id: number; actor: string; actionType: string; entityType: string; entityId: string | null;
             summary: string | null; detailJson: string | null; workspaceId: number | null; ip: string | null; createdAt: string;
             status: 'SUCCESS' | 'FAILED'; errorCode: string | null /* statusCode client nhận khi FAILED */ }
```
- `status` (QA DEV-001, migration V4): thao tác `@Auditable` thất bại vẫn được ghi một bản `FAILED` kèm `errorCode` = `statusCode` client nhận — gồm lỗi nghiệp vụ, bị từ chối quyền (`FORBIDDEN`), `@perm` trả 400 (`WORKSPACE_REQUIRED`, `INVALID_PARAM`), đăng nhập sai (`UNAUTHORIZED`, actor = username đã nhập) / tài khoản khoá (`USER_LOCKED`); VSA thất bại actor = `vsa`. Lỗi `@Valid` (400 trước khi vào method) không ghi. Bản ghi cũ trước V4 = `SUCCESS`. `status` sai giá trị → 400 `INVALID_PARAM`.
- `actionType` (đúng các mã BE ghi): `LOGIN | CREATE | UPDATE | DELETE | SUBMIT | APPROVE | REJECT | PAUSE | RESUME | CANCEL | LOCK | UNLOCK | CHANGE_ROLE | CHANGE_PASSWORD | RESET_PASSWORD | IMPORT | EXPORT | TEST | TEST_SEND` (`TEST` = kiểm tra kết nối gateway của đầu số; `TEST_SEND` = gửi tin thử qua đầu số §11 **và**, từ 2026-12-18, bắn thử chiến dịch `POST /campaigns/test-send` với entityType `CAMPAIGN`). Nhân bản chiến dịch ghi `CREATE` kèm summary "Nhân bản chiến dịch id=… → mã bản sao" (SRS UniCampaign BR-17.5: nhân bản thuộc nhóm Tạo mới).
- `workspaceId` của bản ghi: chỉ thao tác trong workspace (thành viên, chiến dịch, tệp…) gắn workspace. Thao tác quản trị hệ thống lên workspace (tạo, khoá / mở khoá qua `/admin/workspaces`) **không** gắn `workspaceId` từ 2026-12-18, nên OWNER không thấy chúng trong nhật ký workspace (SRS UniCampaign BR-17.1).
- `entityType`: `USER | WORKSPACE | MEMBER | ROLE_PERMISSION | PRICE_QUOTE | CAMPAIGN | CAMPAIGN_GROUP | SEGMENT | SENDER_NUMBER | NOTIFICATION_SETTING | AUDIT_LOG | DASHBOARD` (đăng nhập ghi `USER`, sửa ma trận ghi `ROLE_PERMISSION`).

## 9. Đợt 2 — chiến dịch, tệp khách hàng, cài đặt gửi tin (BE có từ 2026-11-28, migration V3)

Shape = phần "Đợt 2" của `unicampaign-web/src/api/types.ts`. Mọi endpoint (trừ `/settings/*`, `/segment-attributes`) cần `X-Workspace-Id`.

| Nhóm | Endpoint | Quyền |
|---|---|---|
| Tổng quan | GET `/dashboard/summary`, `/dashboard/trend`, `/dashboard/channels` — cùng tham số `from`, `to` (xem dưới bảng) | REPORT_VIEW |
| Nhóm | GET / POST `/campaign-groups` | VIEW / CREATE |
| Chiến dịch | GET `/campaigns` (`query,status,mode,groupId`), GET `/campaigns/{id}`, GET `/campaigns/{id}/report?from&to` (khoảng ngày như dashboard, xem dưới bảng) | CAMPAIGN_VIEW / REPORT_VIEW |
| | POST `/campaigns[?submit=true]`, PUT `/campaigns/{id}[?submit=true]` (chỉ DRAFT/REJECTED, khác → 409 `CAMPAIGN_LOCKED`) | CREATE / UPDATE (+ SUBMIT khi submit) |
| | POST `/campaigns/{id}/submit` · `/pause` · `/resume` · `/cancel` · `/duplicate`; DELETE `/campaigns/{id}` (DRAFT/REJECTED/CANCELLED **và chưa từng chạy**, xem dưới bảng) | SUBMIT · UPDATE · CREATE · DELETE |
| | POST `/campaigns/test-send` `{campaignId?, isdns[1..20]}` | CREATE |
| Phê duyệt | GET `/campaign-approvals`; POST `/campaign-approvals/{id}/approve` · `/reject` `{reason}` (bắt buộc) | CAMPAIGN_APPROVE |
| Tệp KH | GET `/segment-attributes` (`?scope=JOURNEY` thêm thuộc tính sự kiện cho điều kiện hành trình — §14); GET `/segments` (`query,type,status`), `/segments/{id}`, `/segments/{id}/members` | CAMPAIGN_VIEW |
| | POST `/segments` (chỉ QUERY, JSON), POST `/segments/import` (**multipart**: `name`, `description?`, `file` .xlsx/.xls/.csv ≤ 10MB — đuôi khác, kể cả `.txt`, → 400 `SEGMENT_FILE_INVALID`; `Segment` trả về có `importStats`, xem dưới bảng), POST `/segments/estimate`, POST `/segments/bulk-delete` | SEGMENT_MANAGE |
| | POST `/segments/sql-preview` — cùng body với `/estimate` (`{conditions}`), trả `{sql}`: câu `SELECT isdn FROM lads_subscriber_profile WHERE …` do chính bộ dựng WHERE sinh ra, giá trị điền sẵn thành literal (chuỗi `'…'` nhân đôi nháy, số, `TRUE/FALSE`, `DATE '…'`), mỗi điều kiện một dòng. Chỉ để xem — khi chạy thật BE luôn bind tham số. Không truy vấn DB; điều kiện sai → 400 `VALIDATION_ERROR` kèm `errors[{field: "conditions[i]…"}]` như khi tạo tệp | SEGMENT_MANAGE |
| | GET `/segments/import-template` — file mẫu `.xlsx` (không bọc envelope, `Content-Disposition: attachment; filename=segment-template.xlsx`): sheet đầu, dòng 1 `ISDN`, 2 số mẫu hợp lệ; import nguyên file → 2 thuê bao (QA DEV-013) | SEGMENT_MANAGE |
| Cài đặt | GET `/settings/notification` (chính sách gửi chung) | đăng nhập |
| | PUT `/settings/notification` | SUPER_ADMIN |
| | Đầu số + cấu hình từng đầu số: xem §11 (`/settings/sender-numbers…`; danh sách đầy đủ chỉ SUPER_ADMIN, wizard dùng `/available`) | |

**Khoảng thời gian của dashboard và báo cáo chiến dịch** (2026-12-17): `from`, `to` dạng `yyyy-MM-dd`, ngày theo giờ Lào, **tính cả hai đầu**; FE mặc định 7 ngày gần nhất (`from` = hôm nay − 6, `to` = hôm nay). Mọi bộ lọc thời gian của FE (dashboard, báo cáo chiến dịch, nhật ký, lịch sử đồng bộ) dùng chung một mẫu: nút chọn nhanh 1 / 7 / 30 ngày gần nhất (1 = hôm nay) + ô "Ngày bắt đầu – Ngày kết thúc" mở lịch; lịch không cho chọn ngày tương lai; dashboard không cho khoảng dài quá **90 ngày** (từ 2026-12-18, yêu cầu bổ sung mục 1), báo cáo chiến dịch vẫn 365 ngày.
- `/campaigns/{id}/report`: thiếu cả hai → 7 ngày gần nhất; `timeseries` mỗi ngày của khoảng một điểm (0 cho tới khi có engine gửi tin). `totals` và `groups` chưa phụ thuộc khoảng (target theo tệp). Tham số cũ `bucket` (DAY/WEEK/MONTH) đã bỏ.
- Thiếu cả hai → `summary` lấy `periodDays` (mặc định 7), `trend` lấy `days` (mặc định 30) ngày kết thúc hôm nay (tham số cũ, giữ cho tương thích). Thiếu `to` → hôm nay; thiếu `from` → `to` − 6.
- `from > to` → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRange`); dài hơn 90 ngày (`/dashboard/*`) hoặc 365 ngày (`/campaigns/{id}/report`) → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRangeTooLong`); ngày sai định dạng → 400 `INVALID_PARAM`.
- `summary` (`DashboardSummary` thêm `from`, `to` đã áp dụng; `periodDays` = số ngày của khoảng): mỗi chỉ số so **cuối kỳ** với **đầu kỳ** (00:00 ngày `from`), công thức `growth` như §10 (QA DEV-016). Cuối kỳ = 00:00 ngày sau `to`, hoặc hiện tại nếu `to` là hôm nay.
  - `totalCampaigns`: số chiến dịch tạo trước cuối kỳ vs trước đầu kỳ (khoảng tới hôm nay: tổng hiện tại).
  - `runningCampaigns`: số đang chạy tại cuối kỳ vs đầu kỳ, dựng từ lịch sử như §10 (khoảng tới hôm nay: số `RUNNING` hiện tại).
  - `pendingApprovals`: số chờ duyệt tại cuối kỳ vs đầu kỳ, dựng từ lịch sử (mục trạng thái mới nhất là `SUBMIT`); khoảng tới hôm nay: số `PENDING_APPROVAL` hiện tại. Có so sánh từ 2026-12-18 (SRS UniCampaign UC-04: cả 4 KPI hiện % so với N ngày liền trước Ngày bắt đầu; đầu kỳ chính là cuối của N ngày đó).
  - `reachedCustomers`: 0 tới khi có engine gửi tin; `previousTotal = 0`, `growth = null`.
- `trend`: một điểm cho mỗi ngày trong khoảng; `channels`: theo khoảng. Cả hai vẫn bằng 0 tới khi có engine gửi tin (đợt 3).

Trạng thái chiến dịch: submit DRAFT/REJECTED → PENDING_APPROVAL (cần tệp READY, ≥ 1 nhóm có hành động, tổng phân bổ 100%, mỗi hành động `NOTIFICATION_SMS` ở nhóm không đối chứng có đầu số; thiếu → 400 kèm `errors`); approve → RUNNING (lịch NOW / đã tới giờ) hoặc SCHEDULED; job mỗi phút SCHEDULED → RUNNING → COMPLETED theo giờ; sai trạng thái → 409 `INVALID_TRANSITION`.
Bổ sung 2026-12-18 (yêu cầu bổ sung mục 2, 15, 16 — `docs/tinh_nang_bo_sung.md`):
- Job mỗi phút: PAUSED có `endAt` ≤ hiện tại → COMPLETED (như RUNNING); PENDING_APPROVAL có `endAt` ≤ hiện tại → **CANCELLED**, lịch sử `{actor: "system", action: "CANCEL", note: "Hết thời gian chạy khi chưa được duyệt"}`.
- Duyệt chiến dịch đã quá `endAt` (job chưa kịp chạy) → BE chuyển ngay sang **CANCELLED** (lịch sử như job), rồi trả 409 `CAMPAIGN_LOCKED` (`error.CAMPAIGN_LOCKED.expired`). Thay đổi trạng thái được lưu dù request trả lỗi; FE tải lại chiến dịch sau cả khi lỗi (SRS UniCampaign UC-09).
- Tiếp tục (`/resume`) chiến dịch Tạm dừng đã quá `endAt` → BE chuyển ngay sang **COMPLETED** (lịch sử `{actor: "system", action: "COMPLETE"}`), rồi trả 409 `CAMPAIGN_LOCKED` (`error.CAMPAIGN_LOCKED.resumeExpired`) (SRS UniCampaign 2.4.2, UC-08).
- Chỉ xoá được chiến dịch **chưa từng chạy**: trạng thái DRAFT/REJECTED/CANCELLED, lịch sử không có START/RESUME/PAUSE/COMPLETE, cũng không có APPROVE vào lúc đã tới giờ bắt đầu. Chiến dịch đã chạy rồi bị huỷ → 409 `CAMPAIGN_LOCKED` (`error.CAMPAIGN_LOCKED.delete`). `CampaignSummary` / `CampaignDetail` có thêm `deletable: boolean` (đúng điều kiện trên) để FE ẩn nút Xoá.
- `Segment.importStats` (tệp FILE import từ 2026-12-18, migration V13; tệp cũ và tệp QUERY không có field này): `{ totalRows, valid, duplicate, invalid }` = số dòng dữ liệu đã đọc (bỏ dòng tiêu đề, dòng trống), số thuê bao hợp lệ đã lưu, số dòng trùng số đã gặp trong file, số dòng không phải số hợp lệ. `Segment.errorMessage` = lý do khi `status = FAILED`.
Mã lỗi mới: `SENDER_CODE_DUPLICATE`, `SEGMENT_NAME_DUPLICATE`, `GROUP_NAME_DUPLICATE` (409), `SEGMENT_NOT_READY` (409), `SEGMENT_FILE_INVALID` (400), `CAMPAIGN_LOCKED`, `INVALID_TRANSITION` (409); 2026-12-18: `MEMBER_USER_LOCKED`, `MEMBER_IDENTIFIER_AMBIGUOUS`, `LAST_OWNER` (409, §4–§5).

Bổ sung đợt QA 28/11/2026 (migration V5):
- **Tên chiến dịch** (QA DEV-004): trùng (đã trim, không phân biệt hoa thường) với chiến dịch khác **cùng workspace** → 409 `CAMPAIGN_NAME_DUPLICATE` khi tạo; khi sửa chỉ kiểm nếu tên đổi (giữ nguyên tên thì không chặn, kể cả dữ liệu cũ đã trùng). Workspace khác không chặn. Nhân bản đặt tên `X (bản sao)`, đã có thì `X (bản sao 2)`, `X (bản sao 3)`… (cắt tên gốc để ≤ 255 ký tự, giữ hậu tố).
- **`testLimit`** (QA DEV-005, `CampaignInput` / `CampaignDetail`): `mode = TEST` bắt buộc số nguyên 1..1000, thiếu / ngoài khoảng → 400 `VALIDATION_ERROR` `errors[{field: "testLimit"}]`; `OFFICIAL` → lưu `null`. `targetCount` TEST = min(tổng thuê bao của tệp, `testLimit`), `expectedCost` tính trên `targetCount` đó. Chiến dịch TEST có trước V5 nhận 1000.
- **`eventTemplate`** (QA DEV-006): `'SIM_ACTIVATION_D0' | 'TOPUP_FIRST_TIME' | 'PACKAGE_EXPIRING_D3' | 'BIRTHDAY'`; `type = EVENT` bắt buộc (thiếu → 400 `errors[{field: "eventTemplate"}]`, mã ngoài danh mục → 400 `VALIDATION_ERROR`), `STATIC` → `null`. `description` độc lập với template. Dữ liệu cũ `description = 'EVT:<mã>'` đã được V5 chuyển sang `eventTemplate`. Danh mục / engine sự kiện thuộc đợt 3.
- **Đầu số** (QA DEV-014, mở rộng ở V7 §11): kiểm **khi gửi duyệt** (`?submit=true` hoặc `/submit`), không kiểm khi lưu nháp. Hành động SMS có `senderId` rỗng → 400 `errors[{field: "actionGroups[i].actions[j].senderId", message: "Chưa chọn đầu số gửi"}]`. Mọi hành động (nhóm không đối chứng) có `senderId` khác rỗng: đầu số phải tồn tại (không phân biệt hoa thường), **đang bật**, **workspace được phép dùng** và **hỗ trợ kênh** của hành động (SMS / USSD / WhatsApp) — sai → cùng field, `error.validation.senderUnavailable` "Đầu số X không dùng được cho hành động này (…)". Đầu số bị tắt **sau khi** đã gửi duyệt / đã duyệt không bị chặn ở đây — engine gửi tin đợt 3 xử lý tại thời điểm gửi.
- **Không tự duyệt** (QA DEV-010, PO 28/11/2026): `POST /campaign-approvals/{id}/approve` · `/reject` khi `createdBy` (bản nhân bản = người nhân bản) = người gọi và người gọi không phải SUPER_ADMIN → 403 `SELF_APPROVAL_FORBIDDEN`; trạng thái / lịch sử không đổi. Thứ tự kiểm: quyền `CAMPAIGN_APPROVE` (403 `FORBIDDEN`) → lý do từ chối (400) → tồn tại (404) → tự duyệt (403) → trạng thái (409). `GET /campaign-approvals` vẫn trả cả chiến dịch do chính mình tạo.
Giới hạn hiện tại: chưa có engine gửi tin / gateway (đợt 3) → tỉ lệ gửi/mở/chuyển đổi, báo cáo, số liệu gửi ở dashboard = 0, bắn thử trả FAILED; tệp QUERY đếm trên `LADS_SUBSCRIBER_PROFILE`, bảng này trống tới khi có job đồng bộ OCS/BI.

## 10. Dashboard Super Admin (BE có từ 2026-11-29 — QA DEV-022 + DEV-016, quyết định PO 28/11/2026)

SRS 3.1.1–3.1.4, 3.1.6, 3.1.7 ("Công ty" = Workspace). Tất cả `hasRole('SUPER_ADMIN')`, **không** cần `X-Workspace-Id`; user khác (kể cả OWNER) → 403 `FORBIDDEN`. FE: trang `/admin/dashboard` ("Tổng quan hệ thống").

| Method | Path | Trả về `data` |
|---|---|---|
| GET | `/admin/dashboard/summary?periodDays=7` | `AdminDashboardSummary` |
| GET | `/admin/dashboard/top-workspaces?limit=10` | `TopWorkspace[]` |
| GET | `/admin/dashboard/export/top-workspaces?limit=10` | file `.xlsx` (không bọc envelope), `Content-Disposition: attachment; filename=top-workspaces.xlsx` |

```ts
Metric = { total: number; previousTotal: number | null; growth: number | null }
AdminDashboardSummary = { activeWorkspaces: Metric; runningCampaigns: Metric; totalCampaigns: Metric; totalUsers: Metric; periodDays: number }
TopWorkspace = { rank: number; id: number; code: string; name: string; status: 'ACTIVE' | 'LOCKED'; campaignCount: number }
```
- `periodDays` mặc định 7, kẹp 1–365; `limit` mặc định 10, kẹp 1–50 (không báo lỗi). T₀ = now − `periodDays` ngày.
- `growth = round((total − previousTotal) × 100 / previousTotal, 2)` khi `previousTotal > 0`; `previousTotal = 0` ⇒ `growth = null` ("không có dữ liệu so sánh", SRS TH2) — không trả Infinity / NaN / 100%.
- `totalUsers` / `totalCampaigns`: tổng hiện tại (mọi trạng thái) vs số bản ghi có `createdAt ≤ T₀` (chiến dịch đã xoá cứng không đếm lại được).
- `activeWorkspaces`: số workspace `ACTIVE` hiện tại vs số workspace tạo tới T₀ mà sự kiện nhật ký `WORKSPACE` `LOCK`/`UNLOCK` `SUCCESS` mới nhất ≤ T₀ không phải `LOCK` (không có sự kiện ⇒ ACTIVE).
- `runningCampaigns`: số `RUNNING` hiện tại vs số đang chạy tại T₀, dựng từ lịch sử chiến dịch: mục mới nhất ≤ T₀ là `START`/`RESUME` ⇒ chạy; `APPROVE` ⇒ chạy nếu lịch NOW / `startAt` null / `startAt ≤` lúc duyệt; `PAUSE`/`CANCEL`/`COMPLETE`/`REJECT`/`SUBMIT`/`CREATE` hoặc không có mục ⇒ không chạy. Cùng hàm dùng cho `/dashboard/summary` của workspace (§9, tại đầu / cuối khoảng đã chọn).
- Top: chỉ workspace có ≥ 1 chiến dịch (gồm cả LOCKED), giảm dần theo số chiến dịch, hoà theo `code` tăng dần, `rank` 1, 2, 3…; không có ⇒ `[]`. Excel: đúng danh sách đó (cùng `limit`), cột Hạng / Mã workspace / Tên workspace / Trạng thái / Số chiến dịch (tiêu đề theo `Accept-Language`), không có dữ liệu ⇒ chỉ dòng tiêu đề. Xuất Excel ghi nhật ký `EXPORT` / `DASHBOARD`.
- DB lỗi ⇒ 503 `DB_UNAVAILABLE`; FE báo lỗi trên từng khối, không hiện số sai (SRS TH1).

## 11. Cấu hình từng đầu số (BE có từ 2026-11-30 — migration V7, chuyển từ LaoAds commit `fc8d3c9`)

Mỗi đầu số / brandname có cấu hình riêng: **kênh** (`SMS | USSD | WHATSAPP`), **kết nối gateway** (SMPP 3.4, HTTP API hoặc SOAP `sendMT` — SOAP từ V9, 2026-12-08; kèm "kiểm tra kết nối"), **phạm vi workspace** (mọi workspace hoặc danh sách) và **chính sách gửi riêng** (trường `null` = theo chính sách chung `/settings/notification`). Đầu số có trước V7 giữ hành vi cũ: kênh SMS, mọi workspace, chưa cấu hình gateway, theo chính sách chung.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/sender-numbers` | SUPER_ADMIN | `SenderDto[]` (đổi từ "đăng nhập" — wizard dùng `/available`) |
| GET `/settings/sender-numbers/{id}` | SUPER_ADMIN | `SenderDto` |
| POST `/settings/sender-numbers` | SUPER_ADMIN | body `SenderRequest` → `SenderDto`; trùng mã (không phân biệt hoa thường) → 409 `SENDER_CODE_DUPLICATE` |
| PUT `/settings/sender-numbers/{id}` | SUPER_ADMIN | body `SenderRequest` **đầy đủ**; `gateway.password` rỗng = giữ mật khẩu đã lưu |
| PATCH `/settings/sender-numbers/{id}/enabled` | SUPER_ADMIN | `{enabled}` → `SenderDto` |
| DELETE `/settings/sender-numbers/{id}` | SUPER_ADMIN | còn chiến dịch chưa kết thúc / huỷ (kể cả Nháp, Bị từ chối) dùng đầu số → 409 `SENDER_IN_USE` (message nêu ≤ 5 mã chiến dịch) — khi đó tắt đầu số |
| POST `/settings/sender-numbers/{id}/test-connection` | SUPER_ADMIN | theo cấu hình **đã lưu**; SMPP: `bind_transceiver` rồi `unbind` (không gửi tin), HTTP: `GET` URL (Basic auth nếu có user, Bearer nếu chỉ có mật khẩu), SOAP (từ V10, 2026-12-09): mở TCP tới host:port của `url` (mặc định 80 / 443; quá giờ → `TIMEOUT`, bị từ chối → `REFUSED`, sai host → `UNKNOWN_HOST`), rồi thử `GET <url>?WSDL` (≤ 2 MB, không gửi tài khoản) chỉ để báo thêm: trả WSDL không có `sendMT` → `PROTOCOL_ERROR`; có `sendMT` → `OK`; không có WSDL (gateway đóng kết nối khi nhận GET — gateway Unitel chỉ nhận POST —, HTTP lỗi, quá giờ, trang khác) vẫn `OK` kèm ghi chú; `latencyMs` = thời gian mở TCP; tài khoản / ServiceId chỉ được kiểm khi gửi tin thử; chưa cấu hình → 400 `VALIDATION_ERROR` field `gateway.protocol`; kết quả lưu vào `gateway.lastTest`; audit `TEST` |
| POST `/settings/sender-numbers/{id}/test-send` | SUPER_ADMIN | body `{isdn, content}` → `TestSendResultDto`; **gửi một tin thật** qua cấu hình đã lưu — hiện chỉ SOAP (khác → 400 field `gateway.protocol`, `testSendSoapOnly`). `isdn` chuẩn hoá như import tệp (`IsdnNormalizer`, sai → 400 field `isdn`), `content` bắt buộc, ≤ 459 ký tự sau khi bỏ khoảng trắng hai đầu (field `content`). Không cần đầu số đang bật; không ghi DB (không đổi `lastTest`); audit `TEST_SEND` (detail có số nhận + nội dung). Lỗi gateway vẫn trả 200 với `ok = false` |
| GET `/settings/sender-numbers/available?channel=` | CAMPAIGN_VIEW + `X-Workspace-Id` | `AvailableSenderDto[]` — đầu số đang bật, trong phạm vi workspace, hỗ trợ kênh (bỏ `channel` = mọi kênh; kênh lạ → 400); thứ tự theo `id` (phần tử đầu = đầu số mặc định của wizard) |

```ts
TestResultDto = { ok: boolean; code: 'OK'|'TIMEOUT'|'REFUSED'|'UNKNOWN_HOST'|'AUTH_FAILED'|'REJECTED'|'PROTOCOL_ERROR'|'ERROR';
                  detail: string | null; latencyMs: number | null; testedAt: string }
TestSendResultDto = { ok: boolean; code: /* như TestResultDto */; detail: string | null; latencyMs: number | null; sentAt: string;
                  receiver: string /* số đã chuẩn hoá 856… */ }
GatewayDto    = { protocol: 'NONE'|'SMPP'|'HTTP'|'SOAP'; host; port; systemType; url; username; hasPassword: boolean /* không bao giờ trả mật khẩu */;
                  tps: number | null; serviceId: string | null; sessionId: string | null; mtStatus: string | null /* 3 trường chỉ SOAP */;
                  lastTest: TestResultDto | null }
PolicyDto     = { retryMaxAttempts; retryIntervalMinutes; silentHoursEnabled: boolean | null; silentFrom; silentTo; dailyLimit }  // null = theo chung
SenderDto     = { id; code; kind: 'SHORTCODE'|'BRANDNAME'; description; enabled; channels: string[]; allWorkspaces: boolean; workspaceIds: number[];
                  gateway: GatewayDto; policy: PolicyDto; sentToday: number /* 0 tới khi có engine gửi tin (đợt 3) */;
                  createdAt; createdBy; updatedAt; updatedBy }
AvailableSenderDto = { id; code; kind; description; channels: string[] }
SenderRequest = { code; kind; description; enabled; channels: string[]; allWorkspaces: boolean; workspaceIds: number[];
                  gateway: { protocol; host; port; systemType; url; username; password /* rỗng = giữ */; clearPassword?: boolean; tps; serviceId;
                             sessionId /* rỗng = '0' */; mtStatus /* rỗng = '1' */ } | null;
                  policy: PolicyDto | null }
```

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`):
- `code`: `^[A-Za-z0-9_]{2,32}$`, lưu **đúng hoa thường như nhập** (là brandname / `source_addr`, SMSC phân biệt hoa thường — từ 2026-12-08; trước đó bị viết hoa). Kiểm tra trùng và đối chiếu `senderId` của chiến dịch vẫn không phân biệt hoa thường.
- `channels`: ít nhất một kênh; brandname không dùng USSD (`brandnameSmsOnly`); đầu số ngắn không dùng WhatsApp (`whatsappBrandOnly`).
- `workspaceIds`: bắt buộc khi `allWorkspaces = false`, mọi id phải tồn tại.
- `gateway.*`:
  - SMPP: cần `host` + `port` 1–65535 + `username` ≤ 15; `systemType` ≤ 12; mật khẩu ≤ 64 (chuẩn SMPP 3.4 là 8, nhưng SMSC Unitel cấp mật khẩu dài hơn); chỉ ASCII.
  - HTTP: cần `url` http/https; `username` ≤ 128; mật khẩu ≤ 256.
  - SOAP: cần `url` http/https (địa chỉ `Service.asmx`, ≤ 1000) + `username` ≤ 128 + `serviceId` ≤ 64 (cả hai chỉ ASCII); mật khẩu ≤ 256, không ký tự điều khiển. `sessionId` chỉ chữ số, ≤ 19 (rỗng → `0`); `mtStatus` chỉ chữ số, ≤ 9 (rỗng → `1`) — sai → message key `digitsOnly`. `serviceId` / `sessionId` / `mtStatus` chỉ lưu cho SOAP (giao thức khác → `null`).
  - `tps` 1–10 000.
  - Đổi endpoint (kể cả `serviceId`) hoặc mật khẩu → xoá `lastTest` cũ; đổi `sessionId` / `mtStatus` thì giữ.
- `policy.*`: `retryMaxAttempts` 0–10, `retryIntervalMinutes` 1–1440; `silentFrom/To` dạng `HH:mm` khi `silentHoursEnabled = true` (`false` = đầu số này không chặn giờ); `dailyLimit` 1–100 000 000.

Mật khẩu gateway mã hoá AES-256-GCM trong DB (`GW_PASSWORD_ENC`, định dạng `v1:…`). Khoá lấy từ `UNICAMPAIGN_SECRETS_KEY`; nếu bỏ trống thì suy ra từ JWT secret (BE log cảnh báo — đổi JWT secret sẽ phải nhập lại mật khẩu gateway). Không giải mã được → kết quả kiểm tra `ERROR` "nhập lại mật khẩu". Chính sách riêng / giới hạn tin/ngày / TPS sẽ được engine gửi tin (đợt 3) áp dụng; hiện chỉ lưu cấu hình.

SOAP `sendMT` (web service ASMX, namespace `http://tempuri.org/`): `POST <url>`, `Content-Type: text/xml; charset=utf-8`, `SOAPAction: "http://tempuri.org/sendMT"`; header SOAP `AuthHeader{Username, Password}`; body `sendMT{SessionId, ServiceId, Sender=<mã đầu số>, Receiver=856…, ContentType=1, Content=<hex UTF-16BE chữ thường, 4 chữ số / ký tự>, Status}` — `SessionId` / `ServiceId` / `Status` lấy từ cấu hình đầu số (V10; đầu số SOAP có trước V10 nhận `0` / `1`), `ContentType` cố định 1. Timeout kết nối + chờ phản hồi `unicampaign.gateway.send-timeout` (mặc định 15 s mỗi bước). Kết quả: 401/403 → `AUTH_FAILED`; có `faultstring` → `REJECTED` "SOAP Fault: …"; HTTP khác 200 → `REJECTED`; 200 không có `sendMTResponse` → `PROTOCOL_ERROR`; còn lại `OK` "Gateway đã nhận yêu cầu, sendMTResult=…" (`sendMTResult=0` đã thấy khi tin tới máy nhận, 2026-12-09; các giá trị khác chưa được đội SMS gateway giải thích — `OK` chỉ nghĩa là gateway nhận yêu cầu). Nếu WSDL khai `soapAction` khác, kết quả kiểm tra kết nối nêu rõ giá trị đó.

Mã lỗi mới: `SENDER_IN_USE` (409).

## 12. Đồng bộ dữ liệu (BE có từ 2026-12-02 — migration V8, chuyển từ BOC module Sync)

Kéo dữ liệu từ CSDL nguồn (OCS / BI / BCCS3…) vào bảng của UniCampaign theo lịch. Dùng chính: đồng bộ OCS `all_report_stl_new` vào `lads_subscriber_profile` (bảng tệp QUERY đọc), các bảng nguồn khác (`f013_vas_month_stream`, `mtx_items_stream`, `sale_trans`…) vào bảng `stg_*` / `lads_stg_*` riêng.

- **CSDL nguồn** (`LADS_DB_CONNECTION`): `sourceType` `ORACLE | HIVE | POSTGRES | MYSQL | MARIADB`; URL phải đúng tiền tố (`jdbc:oracle:`, `jdbc:hive2:`, `jdbc:postgresql:`, `jdbc:mysql:`/`jdbc:mariadb:`). URL chứa tham số cho phép driver nạp class / file / giải tuần tự (`autoDeserialize`, `allowLoadLocalInfile`, `socketFactory`…) → 400. Mật khẩu mã hoá như mật khẩu gateway (§11), không bao giờ trả về (`hasPassword`).
- **Tiến trình** (`LADS_SYNC_PROCESS`): `sqlCommand` (chỉ `SELECT` / `WITH`; `;` cuối câu bị bỏ) chạy trên nguồn → nạp vào `targetTable` (bảng PostgreSQL trong schema hiện hành, lưu chữ thường). Tên cột kết quả (alias) phải trùng tên cột đích; nhãn `bảng.cột` của Hive được bỏ tiền tố. Bảng đích **không được** là bảng hệ thống `lads_*`, trừ `lads_subscriber_profile` và `lads_stg_*`. `scheduleCron` cú pháp Quartz (giây phút giờ ngày tháng thứ [năm]) theo **giờ Lào**; trống = chỉ chạy tay.
- **Cách nạp** (`loadStrategy`) — xoá + INSERT trong **một transaction** trên bảng đích (lỗi giữa chừng = rollback, người đọc thấy dữ liệu cũ tới lúc commit):
  - `TRUNCATE_LOAD`: `DELETE FROM` toàn bảng rồi nạp lại (không dùng `TRUNCATE` để không khoá người đọc).
  - `APPEND_SNAPSHOT`: xoá dòng `snapshot_date` = ngày chạy (giờ Lào) rồi nạp; bảng đích bắt buộc có cột `snapshot_date`. Chạy lại lần lỗi dùng lại ngày của lần gốc.
  - `APPEND_ALL`: nạp thêm; nếu bảng có `run_id` thì dọn dữ liệu của các lần FAILED sau lần SUCCESS gần nhất.
  - Bảng đích có cột `run_id` / `snapshot_date` thì engine tự ghi (cột cùng tên trong SELECT bị bỏ qua).
- Giá trị được đổi theo kiểu cột đích (chuỗi `'0'/'1'` → boolean, chuỗi số → số, `yyyyMMdd` → date…); không đổi được → lần chạy FAILED "Dòng n, cột x: …".
- **Phụ thuộc** (`LADS_SYNC_DEPENDENCY`): A chỉ chạy khi mọi tiến trình nó phụ thuộc có lần SUCCESS bắt đầu trong `lookbackHours` (1–720, mặc định 24) giờ gần nhất; không thoả → lần chạy `BLOCKED` kèm `blockedReason`. Tự trỏ / trùng / tạo vòng lặp → 409 `SYNC_DEPENDENCY_INVALID`.
- **Lần chạy** (`LADS_SYNC_RUN_HISTORY`): `RUNNING → SUCCESS | FAILED`, hoặc `BLOCKED`. Mỗi tiến trình tối đa 1 lần RUNNING (index một phần). Chạy tay trả về ngay, nạp nền; `rows` tăng dần (mỗi 50 000 dòng) rồi là tổng khi xong. BE khởi động lại → lần RUNNING dở dang chuyển FAILED. Lưu lại câu INSERT / câu dọn đã dùng.
- Lưu trữ (DELETE) là **xoá mềm**: tiến trình bị tắt + gỡ lịch, khôi phục vẫn ở trạng thái tắt; CSDL nguồn lưu trữ thì tiến trình cũ vẫn chạy, nhưng không gắn mới được (409 `SYNC_ARCHIVED`).

Mọi endpoint: SUPER_ADMIN, tiền tố `/admin/sync`.

| Endpoint | Ghi chú |
|---|---|
| GET `/databases?includeArchived=` · GET `/databases/{id}` | `DbConnectionDto` |
| POST `/databases` · PUT `/databases/{id}` | `DbConnectionRequest`; `password` rỗng = giữ, `clearPassword` = xoá; đổi URL / tài khoản / mật khẩu → xoá kết quả kiểm tra cũ; trùng tên → 409 `SYNC_NAME_DUPLICATE` |
| DELETE `/databases/{id}` · POST `/databases/{id}/unarchive` | lưu trữ / khôi phục (audit `ARCHIVE` / `UNARCHIVE`) |
| POST `/databases/{id}/test-connection` | luôn 200 `{ok, message, testedAt}`, lưu vào CSDL nguồn; timeout kết nối 15 s |
| GET `/processes?includeArchived=` · GET `/processes/{id}` | `SyncProcessDto` (đang chạy → `lastStatus = RUNNING`); chi tiết thêm `sqlCommand`, `recentRuns` (5), `dependencies`, `dependents` |
| POST `/processes` · PUT `/processes/{id}` | `SyncProcessRequest`; `dependencies` chỉ dùng khi tạo; cron sai / câu không phải SELECT → 400 `VALIDATION_ERROR`; bảng đích sai / bảng hệ thống → 400 `SYNC_TARGET_INVALID` |
| DELETE `/processes/{id}` · POST `/processes/{id}/unarchive` | lưu trữ / khôi phục |
| POST `/processes/{id}/run?retryOf=&force=` | → `SyncRunDto` `RUNNING` (nạp nền) hoặc `BLOCKED`. Đang chạy → 409 `SYNC_ALREADY_RUNNING`. `retryOf`: lần FAILED/BLOCKED của chính tiến trình (khác → 409 `SYNC_RETRY_INVALID`). `force`: bỏ qua phụ thuộc và thay lần RUNNING đang treo (lần cũ → FAILED). Audit `RUN` |
| GET `/processes/{id}/sql-preview` | `SqlPreview` — chỉ đọc metadata cột trên nguồn (không nạp); nguồn lỗi → 400 `SYNC_SOURCE_ERROR` |
| POST `/processes/{id}/create-target-table` | tạo bảng đích theo cột nguồn (+ `run_id BIGINT`, `snapshot_date DATE`); đã có → 400 `SYNC_TARGET_INVALID` |
| GET `/processes/{id}/dependencies` · `/dependents` | `DependencyDto[]` |
| POST `/processes/{id}/dependencies` · PUT/DELETE `/processes/{id}/dependencies/{depId}` | `{dependsOnId, lookbackHours}` |
| GET `/cron/preview?expr=&count=` | `{valid, message, nextRuns[]}` (giờ Lào, tối đa 10) |
| GET `/history?processId&status&from&to&page&size` · GET `/history/{runId}` | `SyncRunDto` (mới nhất trước; `from`/`to` như nhật ký §8) |
| GET `/history/export?…` | `.xlsx` (không bọc envelope), tối đa 10 000 dòng → 400 `EXPORT_TOO_LARGE` |

```ts
DbConnectionDto = { id; name; sourceType: 'ORACLE'|'HIVE'|'POSTGRES'|'MYSQL'|'MARIADB'; connectionUrl; username; hasPassword: boolean;
                    description; enabled; lastTestAt; lastTestStatus: 'OK'|'FAILED'|null; lastTestMessage;
                    usedByProcesses: number; activeUsedByProcesses: number; archived; archivedAt; archivedBy; createdAt; createdBy; updatedAt; updatedBy }
DbConnectionRequest = { name; sourceType; connectionUrl; username?; password?; clearPassword?; description?; enabled? }
SyncProcessDto  = { id; name; databaseId; databaseName; sourceType; scheduleCron: string | null; targetTable;
                    enabled; loadStrategy: 'TRUNCATE_LOAD'|'APPEND_SNAPSHOT'|'APPEND_ALL'; lastRunAt; lastStatus: 'RUNNING'|'SUCCESS'|'FAILED'|null;
                    rowsLast: number | null; scheduled: boolean; archived; archivedAt; createdAt; createdBy; updatedAt; updatedBy }
SyncProcessDetailDto = SyncProcessDto & { connectionUrl; username; databaseArchived: boolean; sqlCommand;
                    recentRuns: SyncRunDto[]; dependencies: DependencyDto[]; dependents: DependencyDto[] }
SyncProcessRequest = { name; databaseId; sqlCommand; targetTable; scheduleCron?; loadStrategy?; enabled?;
                    dependencies?: { dependsOnId: number; lookbackHours?: number }[] }
DependencyDto   = { id; processId; processName; dependsOnId; dependsOnName; lookbackHours }
SyncRunDto      = { id; processId; processName; startedAt; endedAt; status: 'RUNNING'|'SUCCESS'|'FAILED'|'BLOCKED'; rows: number | null;
                    durationSec; runBy: 'SCHEDULER'|'MANUAL'; runByUser; errorMessage; snapshotDate; retryOf; blockedReason; insertSql; cleanupSql }
SqlPreview      = { insertSql; cleanupSql; mapping: { name; typeLabel; existsInTarget: boolean | null; meta: boolean }[];
                    strategy; targetExists: boolean; createTableDdl: string | null; canCreateTarget: boolean; cannotCreateReason: string | null }
```

Mã lỗi mới: `SYNC_NAME_DUPLICATE`, `SYNC_ARCHIVED`, `SYNC_ALREADY_RUNNING`, `SYNC_DEPENDENCY_INVALID`, `SYNC_RETRY_INVALID` (409), `SYNC_SOURCE_ERROR`, `SYNC_TARGET_INVALID` (400). Thông báo lỗi trong lịch sử chạy là tiếng Việt cố định (như tóm tắt nhật ký).

## 13. Kết nối CGGW — cộng / trừ tài khoản thuê bao (BE có từ 2026-12-09 — migration V11)

CGGW (Charging Gateway) là web service SOAP `processCharging` cộng / trừ tài khoản OCS của thuê bao (tiền, khuyến mại, data, SMS, phút gọi) — dùng cho các hành động viễn thông của chiến dịch. Một cấu hình cho cả hệ thống, bảng `LADS_CHARGING_GATEWAY` (đúng 1 dòng ID = 1, chưa có dòng = chưa cấu hình). Chưa có engine thực thi chiến dịch (đợt 3): hiện chỉ lưu cấu hình, kiểm tra kết nối và cộng thử; cách ghép từng `ActionType` với `BalTypeID` / đơn vị làm cùng engine.

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/charging-gateway` | SUPER_ADMIN | `ChargingGatewayDto`; `configured = false` khi chưa lưu lần nào (các trường còn lại là mặc định) |
| PUT `/settings/charging-gateway` | SUPER_ADMIN | `ChargingGatewayRequest` → `ChargingGatewayDto`; audit `UPDATE` / `CHARGING_GATEWAY` |
| POST `/settings/charging-gateway/test-connection` | SUPER_ADMIN | gọi `ProcessAuthen` theo cấu hình **đã lưu** (không đổi số dư) → `TestResultDto` (như §11), lưu vào `lastTest`; chưa cấu hình → 400 `VALIDATION_ERROR` field `url` (`chargingNotConfigured`); audit `TEST` |
| POST `/settings/charging-gateway/test-charge` | SUPER_ADMIN | body `{isdn, balTypeId, amount, addDays?, contents?}` → `ChargingTestChargeResultDto`; **gọi `processCharging` thật — đổi số dư thật**. Không cần cấu hình đang bật; không ghi DB; audit `TEST_CHARGE` (detail có số + tham số). Lỗi CGGW vẫn trả 200 với `ok = false` |

```ts
ChargingGatewayDto = { configured: boolean; url; username; hasPassword: boolean /* không bao giờ trả mật khẩu */; providerId; serviceId;
                       cmd /* mặc định 'ModifyBalReturnAllBal' */; connectTimeoutSeconds; readTimeoutSeconds; enabled: boolean;
                       lastTest: TestResultDto | null; updatedAt; updatedBy }
ChargingGatewayRequest = { url; username; password /* rỗng = giữ; lần đầu bắt buộc */; providerId; serviceId; cmd /* rỗng = mặc định */;
                           connectTimeoutSeconds /* null = 10 */; readTimeoutSeconds /* null = 10 */; enabled: boolean }
ChargingTestChargeResultDto = { ok: boolean; code: /* như TestResultDto */; detail: string | null; latencyMs: number | null; chargedAt: string;
                                receiver: string /* 856… */; requestId: string; returnValue: string | null; errorCode: string | null; description: string | null }
```

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`): `url` http/https ≤ 1000 (có thể kèm `?wsdl`); `username` ≤ 128, `providerId` / `serviceId` ≤ 64 — bắt buộc, chỉ ASCII in được; `cmd` `^[A-Za-z0-9_]{1,64}$`; mật khẩu ≤ 256, không ký tự điều khiển; timeout 1–120 giây. Đổi URL / tài khoản / providerId / serviceId / lệnh / mật khẩu → xoá `lastTest`. Cộng thử: `isdn` chuẩn hoá như import tệp (sai → field `isdn`); `balTypeId` 1–9999; `amount` 1–10¹² (số nguyên, đơn vị theo loại tài khoản — CGGW / OCS quy định); `addDays` 0–3650 (bỏ trống = 0); `contents` ≤ 200 (bỏ trống = `UniCampaign test`).

Request (theo mẫu đang chạy ở hệ thống khác của Unitel): `POST <url bỏ ?wsdl>`, SOAP 1.1, `Content-Type: text/xml; charset=utf-8`, `SOAPAction: "urn:processCharging"` (theo WSDL); phần tử hàm không gắn namespace, thứ tự `msisdn, charging, username, password, reqTime (yyyyMMddHHmmss giờ Lào), providerid, serviceId, requestId (<msisdn>_<yyyyMMddHHmmssSSS>), cmd, BalTypeID, AddDays, contents` — WSDL của CGGW không khai `BalTypeID` / `AddDays` nhưng mẫu có. `ProcessAuthen{username, password, cmd, providerid}`, `SOAPAction: "urn:ProcessAuthen"`.

Phản hồi: CGGW trả SOAP 1.2, phần tử gói tên `methodResponse` → đọc `return`, `ErrorCode`, `Description` theo tên. 401/403 → `AUTH_FAILED`; SOAP Fault → `REJECTED`; HTTP khác 200 → `REJECTED`; không có `return` → `PROTOCOL_ERROR`. `processCharging`: `OK` khi `return = 0` và `ErrorCode` rỗng / 0, còn lại `REJECTED` kèm nguyên văn. `ProcessAuthen`: có `return` là `OK` kèm nguyên văn — ý nghĩa mã chưa được đội CGGW xác nhận (tài khoản thử trả `return=202`, 2026-12-09), nên tài khoản chỉ chắc đúng khi cộng thử thành công.

Mã lỗi mới: không (dùng `VALIDATION_ERROR`, key `error.validation.chargingNotConfigured`). Audit mới: action `TEST_CHARGE`, entity `CHARGING_GATEWAY`.

## 14. Điều kiện hành trình chiến dịch (BE có từ 2026-12-14 — migration V12)

Thêm vào JSON hành động / mục tiêu của chiến dịch (`CampaignInput` / `CampaignDetail`, không đổi bảng `LADS_CAMPAIGN`). Body cũ không có các trường này vẫn hợp lệ.

```ts
CampaignAction += { validityDays?: number | null      // hạn dùng (ngày) của quà; chỉ ADD_DATA, ADD_SMS, ADD_CALL_MINUTES, ADD_PROMOTION — loại khác BE lưu null
                    sendConditions?: SegmentCondition[] } // điều kiện gửi bước này; thiếu / null → []
CampaignGoal   += { conditions?: SegmentCondition[] }   // điều kiện đạt mục tiêu (chế độ AUTO_OCS); thiếu / null → []
```

- **Thuộc tính dùng được**: mọi thuộc tính tệp QUERY (§9, `LADS_SUBSCRIBER_PROFILE`) + thuộc tính sự kiện. Hiện có một: `vas_registered` (nhóm / kiểu `EVENT`, phép `EQ | NEQ | IN`, giá trị = mã gói ≤ 64 ký tự, `IN` = danh sách cách dấu phẩy). Nghĩa: thuê bao có dòng trong `LADS_STG_F013` với `vas_service` = mã gói và `sta_datetime` ≥ lúc thuê bao vào hành trình (`NEQ` = không có dòng nào như thế). AND ưu tiên hơn OR, không có ngoặc như tệp QUERY — "(A hoặc B) và C" phải viết `A AND C OR B AND C`.
- **Kiểm tra**: lưu nháp chỉ chặn danh sách > 20 điều kiện (400 `VALIDATION_ERROR`, `errors[{field: "actionGroups[i].actions[j].sendConditions" | "goal.conditions"}]`, key `error.validation.segmentTooMany`). Gửi duyệt kiểm thêm: `validityDays` 1..3650 (`actionGroups[i].actions[j].validityDays`, key `error.validation.validityDays`); cú pháp từng điều kiện như tạo tệp, đường dẫn `actionGroups[i].actions[j].sendConditions[k].field|operator|value` và `goal.conditions[k]…` — điều kiện đạt chỉ kiểm khi `goal.mode = AUTO_OCS`. AUTO_OCS không có điều kiện đạt vẫn gửi duyệt được (FE cảnh báo: chưa đo được chuyển đổi tự động).
- `GET /segment-attributes?scope=JOURNEY` — như không có `scope` cộng thêm `{field: 'vas_registered', group: 'EVENT', dataType: 'EVENT', options: []}`. Thuộc tính sự kiện **không** dùng được cho tệp (`/segments`, `/segments/estimate`, `/segments/sql-preview` → 400).
- `POST /campaigns/conditions/sql-preview` `{conditions: SegmentCondition[1..20]}` → `{sql}` — quyền `CAMPAIGN_CREATE` hoặc `CAMPAIGN_UPDATE`, cần `X-Workspace-Id`. Như `/segments/sql-preview` nhưng thuộc tính sự kiện thành `EXISTS (SELECT 1 FROM lads_stg_f013 e WHERE e.isdn = lads_subscriber_profile.isdn AND e.vas_service = … AND e.sta_datetime >= :journey_start)`. Không truy vấn DB; điều kiện sai → 400 kèm `errors[{field: "conditions[i]…"}]`.

Bảng `LADS_STG_F013` (V12): `ISDN VARCHAR(20) NOT NULL, VAS_SERVICE VARCHAR(64) NOT NULL, DESCRIPTION VARCHAR(255), STA_DATETIME TIMESTAMPTZ, AMOUNT NUMERIC(14,2), RUN_ID BIGINT, SNAPSHOT_DATE DATE`, index `(ISDN, VAS_SERVICE, STA_DATETIME)` và `(SNAPSHOT_DATE)`. Nạp bằng tiến trình đồng bộ §12: nguồn BI `f013_vas_month_stream` → đích `lads_stg_f013`, `APPEND_SNAPSHOT` hằng ngày; câu SELECT đặt alias đúng tên cột (`isdn, vas_service, description, sta_datetime, amount`). `sta_datetime` dạng chuỗi `yyyyMMddHHmmss` hoặc `yyyyMMdd` được đổi sang thời điểm theo múi giờ của BE (container prod `Asia/Vientiane`).

Giới hạn hiện tại: BE mới lưu, kiểm tra và cho xem SQL. Xét điều kiện gửi lúc tới lượt từng bước, ghi nhận chuyển đổi theo điều kiện đạt, dừng gửi khi đạt (`stopOnGoal`) / sau N lần không phản hồi (`maxNoResponse`) và truyền `validityDays` thành `AddDays` của CGGW thuộc engine đợt 3.

## 15. Lịch chạy theo khung thời gian (BE có từ 2026-12-17 — không đổi bảng)

Màn "Thời gian chạy" theo SRS 3.2.5 và thiết kế LaoAds v2: ba cách chạy `ONCE` (Theo lịch, mặc định), `NOW` (Ngay bây giờ), `RECURRING` (Theo chu kỳ). Mọi thứ nằm trong JSON `schedule` của chiến dịch (`CampaignInput` / `CampaignDetail`), không có cột mới. Body cũ vẫn hợp lệ.

```ts
CampaignSchedule = { type: 'NOW' | 'ONCE' | 'RECURRING'
                     startAt: string | null; endAt: string | null   // RECURRING: "Khoảng thời gian chạy"
                     silentHours: SilentHours
                     advanced?: boolean | null                       // "Cài đặt nâng cao"
                     frames?: ScheduleFrame[] | null                 // chỉ RECURRING, tối đa 10; loại khác FE gửi null
                     every?; unit?; weekdays?; sendTime? }            // cũ (một chu kỳ) — chỉ còn để đọc, FE mới gửi null
ScheduleFrame = { unit: 'DAY' | 'WEEK' | 'MONTH'
                  sendTime: string                     // 'HH:mm', giờ Lào
                  every?: number | null                // lặp mỗi n đơn vị, 1..99
                  weekdays?: number[] | null           // WEEK: 0 = CN, 1 = T2 … 6 = T7
                  monthMode?: 'DAY' | 'WEEKDAY' | null // MONTH: theo ngày trong tháng | theo thứ của tuần thứ n
                  monthDay?: number | null             // monthMode DAY: 1..31, -1 = ngày cuối tháng
                  weekOrdinal?: number | null          // monthMode WEEKDAY: 1..4, -1 = tuần cuối
                  weekday?: number | null              // monthMode WEEKDAY: 0..6
                  maxRuns?: number | null }            // "Hoàn thành sau số lần lặp", 1..1000; null = lặp tới hết khoảng chạy
```

- **Tắt nâng cao** (`advanced` false / null): mỗi khung lặp mỗi 1 đơn vị, vào thứ / ngày của `startAt`, không giới hạn số lần. BE bỏ qua các trường nâng cao; FE chỉ gửi `{unit, every: 1, sendTime}`.
- **Bật nâng cao**: trường nâng cao để null nghĩa là lấy theo `startAt` (WEEK → thứ của `startAt`; MONTH → `monthMode = DAY`, ngày của `startAt`). FE điền sẵn các giá trị đó và chỉ gửi trường đúng với `unit`.
- Các khung chạy song song trong khoảng `startAt` → `endAt`; hai khung trùng một thời điểm chỉ chạy một lần.
- `ONCE`: `endAt` tuỳ chọn. Thiết kế chỉ có ngày bắt đầu, nhưng thiếu `endAt` thì chiến dịch không tự kết thúc theo giờ (`CampaignLifecycleJob`), nên FE vẫn cho nhập. `NOW`: chạy khi được duyệt.
- **Lịch cũ** (`unit` + `every` + `weekdays` + `sendTime`, không có `frames`) vẫn gửi duyệt được. FE mở nó thành một khung (bật nâng cao khi `every ≠ 1` hoặc WEEK có `weekdays`) và lưu lại theo dạng mới.

**Kiểm tra** (400 `VALIDATION_ERROR`, key thuộc `error.validation.*`, thông báo có số khung đếm từ 1):
- Lưu nháp: hơn 10 khung → `errors[{field: "schedule.frames"}]` (`scheduleFramesMax`).
- Gửi duyệt, `RECURRING`: thiếu `endAt` → `schedule.endAt` (`endRequired`); không có khung và không có `unit` cũ → `schedule.frames` (`scheduleFrames`). Với mỗi khung `i`: thiếu `unit` → `schedule.frames[i].unit` (`frameUnit`); `sendTime` sai `HH:mm` → `.sendTime` (`frameTime`).
- Chỉ khi bật nâng cao: `every` ngoài 1..99 → `.every` (`frameEvery`); WEEK có `weekdays` rỗng / ngoài 0..6 → `.weekdays` (`frameWeekdays`); MONTH có `monthDay`, `weekOrdinal` hoặc `weekday` ngoài khoảng → `.monthDay` (`frameMonth`); `maxRuns` ngoài 1..1000 → `.maxRuns` (`frameMaxRuns`).

Giới hạn hiện tại: `CampaignLifecycleJob` vẫn chỉ dùng `startAt` / `endAt` để chuyển SCHEDULED → RUNNING → COMPLETED. Chạy từng khung đúng giờ, đếm `maxRuns` và áp khung giờ không gửi thuộc engine đợt 3.

## 16. Link tracking trong nội dung tin (BE có từ 2026-12-17, không đổi bảng, không có endpoint mới)

Nội dung tin chỉ có **một** loại mã động: link tracking (SRS 3.2.3.6). Hành động SMS và Email có nút "Chèn link tracking", mở popover kiểu chèn link của Google Docs với ô "Văn bản hiển thị", ô "URL gốc" và nút "Áp dụng". Văn bản hiển thị cũng là mã trong nội dung. Ví dụ nhập `mtung` + `abc.xyz` thì nội dung hiện `{{mtung}}`, còn URL lưu riêng trong hành động:

```json
{ "type": "NOTIFICATION_SMS", "content": "Bấm {{mtung}} để nhận ưu đãi",
  "trackingLinks": [ { "text": "mtung", "url": "https://abc.xyz" } ] }
```

- `CampaignAction.trackingLinks: { text, url }[]` nằm trong JSON hành động, không có cột mới. BE chỉ giữ trường này cho SMS / Email (loại khác → `[]`) và trim hai trường khi lưu.
- **Áp dụng** lưu link (văn bản đã có thì đổi URL) rồi đặt `{{văn bản}}` vào nội dung theo thứ tự ưu tiên:
  1. Thay chữ đang bôi đen. Chữ bôi đen trông như URL (`abc.com`) thì điền sẵn ô URL, chữ khác thì điền sẵn ô văn bản.
  2. Không bôi đen: thay URL đó nếu đã gõ sẵn trong nội dung.
  3. Không thì chèn tại con trỏ, trừ khi chỉ đổi URL của mã đã có trong nội dung.
- URL thiếu giao thức được thêm `https://`. Dưới nút là danh sách `{{văn bản}} → URL`, có nút sửa URL, nút bỏ link và nhãn "Chưa dùng". Bỏ link biến `{{văn bản}}` trong nội dung lại thành chữ thường.
- Người nhận thấy văn bản hiển thị. Bấm vào thì qua link tracking riêng của từng thuê bao (engine đợt 3), click được ghi nhận rồi chuyển hướng tới URL gốc. **Số ký tự SMS tính theo văn bản hiển thị**: `{{mtung}}` đếm 5 ký tự, không phải 9 (`MessageParams.displayText`, FE `displayText`). URL gõ tay (không qua nút) được gửi nguyên văn và **không** được theo dõi.
- Quy tắc:
  - Văn bản hiển thị: 1–100 ký tự, mọi chữ (kể cả tiếng Việt, tiếng Lào, khoảng trắng), không có `{`, `}` hay xuống dòng. So khớp mã ↔ link phân biệt hoa thường và bỏ khoảng trắng hai đầu (`{{ mtung }}` khớp `mtung`).
  - URL: `http://` hoặc `https://`, không khoảng trắng hay ngoặc nhọn, tối đa 2000 ký tự.
  - Tối đa 10 link mỗi hành động.
- Không có tham số cá nhân hoá: `{{name}}`, `{{isdn}}`… là mã chưa gắn link.
- **Lưu nháp**: quá 10 link → 400 `error.validation.trackingLinksMax`.
- **Gửi duyệt** (`?submit=true` hoặc `/submit`, nhóm không đối chứng) trả 400 `VALIDATION_ERROR` với các lỗi sau:

  | Field | Mã lỗi | Khi nào |
  |---|---|---|
  | `actionGroups[i].actions[j].content` \| `…subject` | `error.validation.unknownParam` "Nội dung có mã chưa gắn link tracking: {{name}}, {{Xem}}" | Mã không khớp văn bản của link nào; liệt kê các mã không trùng, giữ cách viết của người dùng |
  | `…trackingLinks[k].text` | `error.validation.trackingLinkText` | Văn bản trống, quá 100 ký tự, có ngoặc nhọn / xuống dòng |
  | `…trackingLinks[k].text` | `error.validation.trackingLinkDuplicate` "Link {{promo}} bị trùng" | Hai link cùng văn bản |
  | `…trackingLinks[k].url` | `error.validation.trackingLink` "URL của {{promo}} phải bắt đầu bằng http:// hoặc https://…" | URL không hợp lệ |

  FE báo lỗi ngay dưới ô nhập và chặn chuyển bước / lưu.

Giới hạn hiện tại: chưa có engine nên chưa có link tracking thật, chưa có endpoint chuyển hướng và chưa đếm click. Engine dùng `MessageParams.usedLinks(links, subject, content)` để tạo bản ghi tracking, rồi `MessageParams.render(text, links, link -> …)` để dựng phần hiển thị theo kênh: Email là thẻ `<a>` có chữ là `text`. SMS thường không có siêu liên kết, nên engine phải chọn cách gửi kèm link tracking. Khi đó tin thực tế dài hơn số ký tự đếm ở wizard.
