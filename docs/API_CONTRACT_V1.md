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
`statusCode` lỗi chuẩn: `UNAUTHORIZED` (401), `TOKEN_EXPIRED` (401), `FORBIDDEN` (403), `NOT_FOUND` (404), `VALIDATION_ERROR` (400, có `errors`), `INVALID_PARAM` (400), `BAD_REQUEST_BODY` (400), `CONFLICT` (409), `INTERNAL_ERROR` (500), cộng các mã nghiệp vụ ở từng mục (mã thêm đợt QA 28/11/2026: `SELF_APPROVAL_FORBIDDEN` 403, `CAMPAIGN_NAME_DUPLICATE` 409 — §9).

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
| POST | `/admin/workspaces` | SUPER_ADMIN | `{ code, name, description?, ownerUsername }` → tạo + gán OWNER. Trùng code → 409 `WORKSPACE_CODE_DUPLICATE` |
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
| POST | `/workspaces/{id}/members` | `MEMBER_ADD` | `{ identifier /* username, email hoặc SĐT */, role }` → 404 `USER_NOT_FOUND`, 409 `MEMBER_DUPLICATE`, 403 `OWNER_ONLY` (ADMIN gán OWNER) |
| PUT | `/workspaces/{id}/members/{memberId}/role` | `MEMBER_MANAGE` | `{ role }` → 400 `CANNOT_CHANGE_SELF`, 403 `OWNER_ONLY` |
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

```ts
AuditLog = { id: number; actor: string; actionType: string; entityType: string; entityId: string | null;
             summary: string | null; detailJson: string | null; workspaceId: number | null; ip: string | null; createdAt: string;
             status: 'SUCCESS' | 'FAILED'; errorCode: string | null /* statusCode client nhận khi FAILED */ }
```
- `status` (QA DEV-001, migration V4): thao tác `@Auditable` thất bại vẫn được ghi một bản `FAILED` kèm `errorCode` = `statusCode` client nhận — gồm lỗi nghiệp vụ, bị từ chối quyền (`FORBIDDEN`), `@perm` trả 400 (`WORKSPACE_REQUIRED`, `INVALID_PARAM`), đăng nhập sai (`UNAUTHORIZED`, actor = username đã nhập) / tài khoản khoá (`USER_LOCKED`); VSA thất bại actor = `vsa`. Lỗi `@Valid` (400 trước khi vào method) không ghi. Bản ghi cũ trước V4 = `SUCCESS`. `status` sai giá trị → 400 `INVALID_PARAM`.
- `actionType` (đúng các mã BE ghi): `LOGIN | CREATE | UPDATE | DELETE | SUBMIT | APPROVE | REJECT | PAUSE | RESUME | CANCEL | LOCK | UNLOCK | CHANGE_ROLE | CHANGE_PASSWORD | RESET_PASSWORD | IMPORT | EXPORT | TEST` (`TEST` = kiểm tra kết nối gateway của đầu số, §11).
- `entityType`: `USER | WORKSPACE | MEMBER | ROLE_PERMISSION | PRICE_QUOTE | CAMPAIGN | CAMPAIGN_GROUP | SEGMENT | SENDER_NUMBER | NOTIFICATION_SETTING | AUDIT_LOG | DASHBOARD` (đăng nhập ghi `USER`, sửa ma trận ghi `ROLE_PERMISSION`).

## 9. Đợt 2 — chiến dịch, tệp khách hàng, cài đặt gửi tin (BE có từ 2026-11-28, migration V3)

Shape = phần "Đợt 2" của `unicampaign-web/src/api/types.ts`. Mọi endpoint (trừ `/settings/*`, `/segment-attributes`) cần `X-Workspace-Id`.

| Nhóm | Endpoint | Quyền |
|---|---|---|
| Tổng quan | GET `/dashboard/summary?periodDays`, `/dashboard/trend?days`, `/dashboard/channels` | REPORT_VIEW |
| | `summary.runningCampaigns` có `previousTotal` = số đang chạy tại T₀ = now − periodDays (dựng từ lịch sử chiến dịch) và `growth`; `totalCampaigns` như cũ — công thức `growth` như §10 (QA DEV-016) | |
| Nhóm | GET / POST `/campaign-groups` | VIEW / CREATE |
| Chiến dịch | GET `/campaigns` (`query,status,mode,groupId`), GET `/campaigns/{id}`, GET `/campaigns/{id}/report` | CAMPAIGN_VIEW / REPORT_VIEW |
| | POST `/campaigns[?submit=true]`, PUT `/campaigns/{id}[?submit=true]` (chỉ DRAFT/REJECTED, khác → 409 `CAMPAIGN_LOCKED`) | CREATE / UPDATE (+ SUBMIT khi submit) |
| | POST `/campaigns/{id}/submit` · `/pause` · `/resume` · `/cancel` · `/duplicate`; DELETE `/campaigns/{id}` (DRAFT/REJECTED/CANCELLED) | SUBMIT · UPDATE · CREATE · DELETE |
| | POST `/campaigns/test-send` `{campaignId?, isdns[1..20]}` | CREATE |
| Phê duyệt | GET `/campaign-approvals`; POST `/campaign-approvals/{id}/approve` · `/reject` `{reason}` (bắt buộc) | CAMPAIGN_APPROVE |
| Tệp KH | GET `/segment-attributes`; GET `/segments` (`query,type,status`), `/segments/{id}`, `/segments/{id}/members` | CAMPAIGN_VIEW |
| | POST `/segments` (chỉ QUERY, JSON), POST `/segments/import` (**multipart**: `name`, `description?`, `file` .xlsx/.xls/.csv ≤ 10MB — đuôi khác, kể cả `.txt`, → 400 `SEGMENT_FILE_INVALID`), POST `/segments/estimate`, POST `/segments/bulk-delete` | SEGMENT_MANAGE |
| | GET `/segments/import-template` — file mẫu `.xlsx` (không bọc envelope, `Content-Disposition: attachment; filename=segment-template.xlsx`): sheet đầu, dòng 1 `ISDN`, 2 số mẫu hợp lệ; import nguyên file → 2 thuê bao (QA DEV-013) | SEGMENT_MANAGE |
| Cài đặt | GET `/settings/notification` (chính sách gửi chung) | đăng nhập |
| | PUT `/settings/notification` | SUPER_ADMIN |
| | Đầu số + cấu hình từng đầu số: xem §11 (`/settings/sender-numbers…`; danh sách đầy đủ chỉ SUPER_ADMIN, wizard dùng `/available`) | |

Trạng thái chiến dịch: submit DRAFT/REJECTED → PENDING_APPROVAL (cần tệp READY, ≥ 1 nhóm có hành động, tổng phân bổ 100%, mỗi hành động `NOTIFICATION_SMS` ở nhóm không đối chứng có đầu số; thiếu → 400 kèm `errors`); approve → RUNNING (lịch NOW / đã tới giờ) hoặc SCHEDULED; job mỗi phút SCHEDULED → RUNNING → COMPLETED theo giờ; sai trạng thái → 409 `INVALID_TRANSITION`.
Mã lỗi mới: `SENDER_CODE_DUPLICATE`, `SEGMENT_NAME_DUPLICATE`, `GROUP_NAME_DUPLICATE` (409), `SEGMENT_NOT_READY` (409), `SEGMENT_FILE_INVALID` (400), `CAMPAIGN_LOCKED`, `INVALID_TRANSITION` (409).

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
- `runningCampaigns`: số `RUNNING` hiện tại vs số đang chạy tại T₀, dựng từ lịch sử chiến dịch: mục mới nhất ≤ T₀ là `START`/`RESUME` ⇒ chạy; `APPROVE` ⇒ chạy nếu lịch NOW / `startAt` null / `startAt ≤` lúc duyệt; `PAUSE`/`CANCEL`/`COMPLETE`/`REJECT`/`SUBMIT`/`CREATE` hoặc không có mục ⇒ không chạy. Cùng hàm dùng cho `/dashboard/summary` của workspace (§9).
- Top: chỉ workspace có ≥ 1 chiến dịch (gồm cả LOCKED), giảm dần theo số chiến dịch, hoà theo `code` tăng dần, `rank` 1, 2, 3…; không có ⇒ `[]`. Excel: đúng danh sách đó (cùng `limit`), cột Hạng / Mã workspace / Tên workspace / Trạng thái / Số chiến dịch (tiêu đề theo `Accept-Language`), không có dữ liệu ⇒ chỉ dòng tiêu đề. Xuất Excel ghi nhật ký `EXPORT` / `DASHBOARD`.
- DB lỗi ⇒ 503 `DB_UNAVAILABLE`; FE báo lỗi trên từng khối, không hiện số sai (SRS TH1).

## 11. Cấu hình từng đầu số (BE có từ 2026-11-30 — migration V7, chuyển từ LaoAds commit `fc8d3c9`)

Mỗi đầu số / brandname có cấu hình riêng: **kênh** (`SMS | USSD | WHATSAPP`), **kết nối gateway** (SMPP 3.4 hoặc HTTP API, kèm "kiểm tra kết nối"), **phạm vi workspace** (mọi workspace hoặc danh sách) và **chính sách gửi riêng** (trường `null` = theo chính sách chung `/settings/notification`). Đầu số có trước V7 giữ hành vi cũ: kênh SMS, mọi workspace, chưa cấu hình gateway, theo chính sách chung.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/sender-numbers` | SUPER_ADMIN | `SenderDto[]` (đổi từ "đăng nhập" — wizard dùng `/available`) |
| GET `/settings/sender-numbers/{id}` | SUPER_ADMIN | `SenderDto` |
| POST `/settings/sender-numbers` | SUPER_ADMIN | body `SenderRequest` → `SenderDto`; trùng mã (không phân biệt hoa thường) → 409 `SENDER_CODE_DUPLICATE` |
| PUT `/settings/sender-numbers/{id}` | SUPER_ADMIN | body `SenderRequest` **đầy đủ**; `gateway.password` rỗng = giữ mật khẩu đã lưu |
| PATCH `/settings/sender-numbers/{id}/enabled` | SUPER_ADMIN | `{enabled}` → `SenderDto` |
| DELETE `/settings/sender-numbers/{id}` | SUPER_ADMIN | còn chiến dịch chưa kết thúc / huỷ (kể cả Nháp, Bị từ chối) dùng đầu số → 409 `SENDER_IN_USE` (message nêu ≤ 5 mã chiến dịch) — khi đó tắt đầu số |
| POST `/settings/sender-numbers/{id}/test-connection` | SUPER_ADMIN | theo cấu hình **đã lưu**; SMPP: `bind_transceiver` rồi `unbind` (không gửi tin), HTTP: `GET` URL (Basic auth nếu có user, Bearer nếu chỉ có mật khẩu); chưa cấu hình → 400 `VALIDATION_ERROR` field `gateway.protocol`; kết quả lưu vào `gateway.lastTest`; audit `TEST` |
| GET `/settings/sender-numbers/available?channel=` | CAMPAIGN_VIEW + `X-Workspace-Id` | `AvailableSenderDto[]` — đầu số đang bật, trong phạm vi workspace, hỗ trợ kênh (bỏ `channel` = mọi kênh; kênh lạ → 400); thứ tự theo `id` (phần tử đầu = đầu số mặc định của wizard) |

```ts
TestResultDto = { ok: boolean; code: 'OK'|'TIMEOUT'|'REFUSED'|'UNKNOWN_HOST'|'AUTH_FAILED'|'REJECTED'|'PROTOCOL_ERROR'|'ERROR';
                  detail: string | null; latencyMs: number | null; testedAt: string }
GatewayDto    = { protocol: 'NONE'|'SMPP'|'HTTP'; host; port; systemType; url; username; hasPassword: boolean /* không bao giờ trả mật khẩu */;
                  tps: number | null; lastTest: TestResultDto | null }
PolicyDto     = { retryMaxAttempts; retryIntervalMinutes; silentHoursEnabled: boolean | null; silentFrom; silentTo; dailyLimit }  // null = theo chung
SenderDto     = { id; code; kind: 'SHORTCODE'|'BRANDNAME'; description; enabled; channels: string[]; allWorkspaces: boolean; workspaceIds: number[];
                  gateway: GatewayDto; policy: PolicyDto; sentToday: number /* 0 tới khi có engine gửi tin (đợt 3) */;
                  createdAt; createdBy; updatedAt; updatedBy }
AvailableSenderDto = { id; code; kind; description; channels: string[] }
SenderRequest = { code; kind; description; enabled; channels: string[]; allWorkspaces: boolean; workspaceIds: number[];
                  gateway: { protocol; host; port; systemType; url; username; password /* rỗng = giữ */; clearPassword?: boolean; tps } | null;
                  policy: PolicyDto | null }
```

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`):
- `code`: `^[A-Za-z0-9_]{2,32}$`, lưu chữ hoa.
- `channels`: ít nhất một kênh; brandname không dùng USSD (`brandnameSmsOnly`); đầu số ngắn không dùng WhatsApp (`whatsappBrandOnly`).
- `workspaceIds`: bắt buộc khi `allWorkspaces = false`, mọi id phải tồn tại.
- `gateway.*`:
  - SMPP: cần `host` + `port` 1–65535 + `username` ≤ 15; `systemType` ≤ 12; mật khẩu ≤ 8; chỉ ASCII.
  - HTTP: cần `url` http/https; `username` ≤ 128; mật khẩu ≤ 256.
  - `tps` 1–10 000.
  - Đổi endpoint hoặc mật khẩu → xoá `lastTest` cũ.
- `policy.*`: `retryMaxAttempts` 0–10, `retryIntervalMinutes` 1–1440; `silentFrom/To` dạng `HH:mm` khi `silentHoursEnabled = true` (`false` = đầu số này không chặn giờ); `dailyLimit` 1–100 000 000.

Mật khẩu gateway mã hoá AES-256-GCM trong DB (`GW_PASSWORD_ENC`, định dạng `v1:…`). Khoá lấy từ `UNICAMPAIGN_SECRETS_KEY`; nếu bỏ trống thì suy ra từ JWT secret (BE log cảnh báo — đổi JWT secret sẽ phải nhập lại mật khẩu gateway). Không giải mã được → kết quả kiểm tra `ERROR` "nhập lại mật khẩu". Chính sách riêng / giới hạn tin/ngày / TPS sẽ được engine gửi tin (đợt 3) áp dụng; hiện chỉ lưu cấu hình.

Mã lỗi mới: `SENDER_IN_USE` (409).
