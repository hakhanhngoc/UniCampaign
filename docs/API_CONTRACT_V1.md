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
| `CAMPAIGN_CANCEL` — huỷ chiến dịch (V14) | ✔ | ✔ | |
| `CAMPAIGN_DELETE` | ✔ | ✔ | |
| `SEGMENT_VIEW` — xem tệp khách hàng (V14) | ✔ | ✔ | ✔ |
| `SEGMENT_MANAGE` | ✔ | ✔ | ✔ |
| `SECRET_KEY_MANAGE` | ✔ | | |
| `REPORT_VIEW` | ✔ | ✔ | ✔ |
| `AUDIT_VIEW` — xem nhật ký (V14) | ✔ | ✔ | |

Theo quyết định PO ngày 28/11/2026 (QA DEV-003): chỉ OWNER đổi vai trò, gỡ thành viên, sửa workspace; ADMIN chỉ thêm thành viên vai trò ADMIN/MEMBER (SRS 3.3.4, 3.4.2–3.4.4). Ma trận mặc định áp dụng qua migration V6 (OWNER 13 quyền, ADMIN 10, MEMBER 7); SUPER_ADMIN vẫn sửa được ma trận. Workspace không có OWNER thì chỉ SUPER_ADMIN đổi vai trò / gỡ / sửa workspace được.

Từ 2026-12-18 (SRS UniCampaign UC-20, BR-20.3, migration V14): 16 quyền, mặc định OWNER 16 / ADMIN 13 / MEMBER 8. `SEGMENT_VIEW` tách khỏi `CAMPAIGN_VIEW` (xem danh sách / chi tiết / thuê bao của tệp), `CAMPAIGN_CANCEL` tách khỏi `CAMPAIGN_UPDATE` (POST `/campaigns/{id}/cancel`), `AUDIT_VIEW` tách khỏi `REPORT_VIEW` (`/audit-logs`). V14 chỉ cấp quyền mới cho role thuộc bộ mặc định **và** đang có quyền cũ tương ứng, nên ma trận SA đã chỉnh không bị nới thêm. Hệ quả: MEMBER mặc định không còn huỷ chiến dịch và xem nhật ký.

**Thành viên chỉ thao tác chiến dịch của mình** (SRS BR-08.9, BR-20.4): workspace role `MEMBER` dù có `CAMPAIGN_UPDATE` / `CAMPAIGN_CANCEL` chỉ được sửa (PUT, kể cả `?submit=true`), tạm dừng, tiếp tục, huỷ chiến dịch có `createdBy` = mình (không phân biệt hoa thường); ngược lại 403 `FORBIDDEN` (key `error.FORBIDDEN.campaignOwner`). Thứ tự kiểm: 404 → 403 → 409. OWNER, ADMIN, SUPER_ADMIN không bị giới hạn. Xem, nhân bản, gửi duyệt (POST `/submit`) theo ma trận như cũ.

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
| PUT | `/workspaces/{id}` | `WORKSPACE_UPDATE` | body `{ name, description, contactName, contactEmail, contactPhone }`. Mã không đổi được. Tên trùng workspace khác → 409 `WORKSPACE_NAME_DUPLICATE` (chỉ kiểm khi tên đổi) |
| GET | `/admin/workspaces?page&size&query&status` | SUPER_ADMIN | page `Workspace` (+ `memberCount`) |
| POST | `/admin/workspaces` | SUPER_ADMIN | `{ code, name, description?, ownerUsername }` → tạo + gán OWNER. Trùng code → 409 `WORKSPACE_CODE_DUPLICATE`; trùng tên → 409 `WORKSPACE_NAME_DUPLICATE`; owner đang bị khoá → 409 `MEMBER_USER_LOCKED` (2026-12-18) |
| PATCH | `/admin/workspaces/{id}/status` | SUPER_ADMIN | `{ status: 'ACTIVE' \| 'LOCKED' }` |

```ts
Workspace = { id: number; code: string; name: string; description: string | null; status: 'ACTIVE' | 'LOCKED';
              contactName: string | null; contactEmail: string | null; contactPhone: string | null;
              memberCount: number; createdAt: string; updatedAt: string | null }
```

Quy chuẩn dữ liệu (SRS BR-13.2, BR-13.3, BR-18.2, BR-18.3; BE kiểm từ 2026-12-18, sai thì 400 `VALIDATION_ERROR` kèm `errors[]`):

| Trường | Quy tắc |
|---|---|
| `code` | `^[A-Za-z0-9_-]{2,32}$`, lưu chữ HOA, duy nhất, không đổi sau khi tạo |
| `name` | 1–255 ký tự, lưu đã bỏ khoảng trắng đầu / cuối. Duy nhất toàn hệ thống: so sau khi bỏ khoảng trắng đầu / cuối, gộp khoảng trắng giữa, không phân biệt hoa thường ("Phòng  bsd" trùng "Phòng BSD"). Chưa có unique index vì dữ liệu cũ có thể đã trùng |
| `description` | ≤ 1000 |
| `contactName` / `contactEmail` | ≤ 255; email đúng định dạng |
| `contactPhone` | ≤ 32; sau khi bỏ khoảng trắng đầu / cuối khớp `^[+]?[0-9\s\-().]{8,32}$` và có 8–15 chữ số (`error.validation.phone`). Trống = xoá |
| `ownerUsername` | 1–64 |

## 5. Thành viên 🏢 (`{id}` trong path phải trùng `X-Workspace-Id`)

| Method | Path | Quyền | Body / Query |
|---|---|---|---|
| GET | `/workspaces/{id}/members` | `WORKSPACE_VIEW` | `?page&size&query&role&status` — query tìm theo tên/username/email |
| POST | `/workspaces/{id}/members` | `MEMBER_ADD` | `{ identifier /* username, email hoặc SĐT */, role }` → 404 `USER_NOT_FOUND`, 409 `MEMBER_DUPLICATE`, 403 `OWNER_ONLY` (ADMIN gán OWNER); từ 2026-12-18: tài khoản đang bị khoá → 409 `MEMBER_USER_LOCKED`; `identifier` khớp nhiều hơn một tài khoản (vd. hai user cùng SĐT) → 409 `MEMBER_IDENTIFIER_AMBIGUOUS`, nhập username hoặc chọn từ `GET …/members/candidates` |
| GET | `/workspaces/{id}/members/candidates` | `MEMBER_ADD` | `?identifier=` (bắt buộc) → `[{ username, fullName, status: 'ACTIVE' \| 'LOCKED', membership: 'ACTIVE' \| 'REVOKED' \| null }]`: tài khoản khớp cùng thứ tự với POST (Username → Email không phân biệt hoa thường → SĐT), tối đa 20, không khớp → `[]`. Không trả email / SĐT, không ghi nhật ký. FE gọi khi POST trả `MEMBER_IDENTIFIER_AMBIGUOUS` để người dùng chọn đích danh @username (SRS BR-14.6, 2026-12-18); tài khoản khoá hoặc đang là thành viên hiện nhưng không chọn được |
| GET | `/workspaces/{id}/members/user-options` | `MEMBER_ADD` | `?query=` (tuỳ chọn) → cùng dạng `candidates`: tài khoản có họ tên hoặc username chứa `query` (không phân biệt hoa thường; trống = mọi tài khoản), xếp theo họ tên, tối đa 20. Không khớp email / SĐT, không trả email / SĐT. Nguồn của ô chọn người dùng có tìm kiếm trong dialog Thêm thành viên (2026-12-23): FE gửi POST với `identifier` = username đã chọn, nên không còn gặp `MEMBER_IDENTIFIER_AMBIGUOUS` từ giao diện |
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

`phone` (tạo và sửa) dùng chung quy chuẩn SĐT của §4 (SRS UC-19: "đúng định dạng SĐT nếu nhập"; từ 2026-12-18). Email / SĐT không bắt buộc duy nhất (BR-19.3).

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
ActionType = 'TOP_UP' | 'ADD_MONEY' | 'ADD_PROMOTION' | 'ADD_DATA' | 'ADD_SMS' | 'ADD_CALL_MINUTES'
           | 'NOTIFICATION_SMS' | 'NOTIFICATION_WHATSAPP' | 'NOTIFICATION_USSD'
// 2026-12-28 (V37): bỏ hẳn ADD_PACKAGE, REGISTER_CRBT, REGISTER_LAOTV, NOTIFICATION_EMAIL — gửi lên → 400; kênh EMAIL bỏ theo (§34)
PriceItemInput = { actionType: ActionType; unitPrice: number; timePrice: number; timePricePercentage: boolean }
PriceQuote = { id: number; name: string; note: string | null; status: 'DRAFT' | 'LOCKED' | 'ENDED'; currency: 'LAK';
               items: PriceItemInput[]; lockedAt: string | null; lockedBy: string | null;
               createdAt: string; createdBy: string | null; updatedAt: string | null }
```

## 8. Nhật ký hệ thống

| Method | Path | Quyền |
|---|---|---|
| GET | `/audit-logs?page&size&actor&actionType&entityType&status&from&to` | SUPER_ADMIN: tất cả; còn lại cần `AUDIT_VIEW` (trước V14 là `REPORT_VIEW`) + 🏢 (chỉ log của workspace đó) |
| GET | `/audit-logs/export?…cùng filter` | như trên; trả file `.xlsx` (không bọc envelope), có cột Trạng thái và Mã lỗi; cột Chi tiết (JSON) chỉ có ở chế độ DEV |
| GET | `/audit-logs/mode` | như trên → `{ mode: 'PROD' \| 'DEV' }` (từ 2026-12-22, V30) |
| GET | `/audit-logs/{id}/external-calls` | như trên, **chỉ chế độ DEV** (PROD → 403 `FORBIDDEN`, key `error.FORBIDDEN.auditProdMode`) → `ExternalCall[]` theo thứ tự gọi; người không phải SUPER_ADMIN chỉ mở được dòng của workspace đang chọn (dòng khác → 404) |
| GET | `/audit-logs/external-calls?page&size&system&source&failed&q&from&to` | SUPER_ADMIN, **chỉ DEV** → trang `ExternalCallSummary` (không kèm header / thân); `failed=true` = lỗi mạng hoặc HTTP ≥ 400; `q` tìm "chứa" (phân biệt hoa thường) trong URL / request / response; `from`/`to` như danh sách nhật ký (≤ 90 ngày) |
| GET | `/audit-logs/external-calls/{id}` | SUPER_ADMIN, **chỉ DEV** → `ExternalCall` |

`from`, `to` (cả danh sách và export, từ 2026-12-18 theo SRS UniCampaign BR-17.6): để trống một hoặc cả hai mốc thì không giới hạn; nhập cả hai thì `from > to` → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRange`) và **Đến − Từ > 90 ngày** → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRangeTooLong`). FE chặn sớm hơn một ngày: lịch chỉ cho chọn tối đa 90 ngày tính cả hai đầu.

```ts
AuditLog = { id: number; actor: string; actionType: string; entityType: string; entityId: string | null;
             summary: string | null; detailJson: string | null; workspaceId: number | null; ip: string | null; createdAt: string;
             status: 'SUCCESS' | 'FAILED'; errorCode: string | null /* statusCode client nhận khi FAILED */;
             externalCallCount: number | null /* V30: số lần gọi hệ thống ngoài trong thao tác; null ở PROD */ }

ExternalSystem = 'SMS_SOAP' | 'SMPP' | 'SMS_HTTP' | 'CGGW' | 'UMONEY' | 'ADA_WHATSAPP' | 'BCCS3' | 'SMTP' | 'VSA'
ExternalCallSummary = { id: number; system: ExternalSystem; operation: string; method: string | null; url: string | null;
             responseStatus: number | null; error: string | null; durationMs: number | null; startedAt: string;
             source: 'USER' | 'ENGINE'; requestId: string | null; actorId: number | null; workspaceId: number | null }
ExternalCall = ExternalCallSummary & { requestHeaders: string | null; requestBody: string | null; requestLength: number | null;
             responseHeaders: string | null; responseBody: string | null; responseLength: number | null }
```
- **Chế độ nhật ký** (từ 2026-12-22, migration V30): biến môi trường `UNICAMPAIGN_AUDIT_MODE` = `PROD` (mặc định; profile dev mặc định `DEV`) hoặc `DEV`, đổi phải deploy lại. Cả hai chế độ **ghi** như nhau; PROD chỉ ẩn: `detailJson` và `externalCallCount` trả `null`, Excel không có cột Chi tiết, các endpoint `external-calls` trả 403. Chuyển sang DEV thì thấy cả bản ghi cũ.
- **Nhật ký gọi hệ thống ngoài** (`LADS_EXTERNAL_CALL`): mỗi lần BE gọi SMS gateway (SOAP sendMT, kiểm tra kết nối SMPP / HTTP / SOAP), CGGW, U-Money, ADA, BCCS3, SMTP, VSA ghi request gửi đi và response nhận về **nguyên văn, không che** (kể cả mật khẩu CGGW, client secret / mật khẩu U-Money, Bearer token, mật khẩu ADA, `x-api-key` BCCS3, AUTH SMTP — quyết định của người dùng 22/12/2026). `source = USER` khi gọi trong một request người dùng: `requestId` trùng `requestId` của dòng audit nên `/audit-logs/{id}/external-calls` tìm ra; `ENGINE` cho bộ máy chạy nền (gửi tin chiến dịch, cảnh báo email, nạp tệp BCCS3…), chỉ xem ở danh sách SUPER_ADMIN. Header request là header BE tự đặt (Host / Content-Length / User-Agent do JDK thêm không có). SMPP ghi PDU dạng hex; SMTP ghi thư MIME làm request và toàn bộ hội thoại SMTP làm response; stream BCCS3 giữ tối đa 1.000.000 byte đầu (`responseLength` = tổng byte). Thân dài hơn `UNICAMPAIGN_EXTERNAL_LOG_MAX_BODY` (mặc định 1.000.000 ký tự) bị cắt, `requestLength` / `responseLength` giữ độ dài thật. Tự xoá sau `UNICAMPAIGN_EXTERNAL_LOG_RETENTION_DAYS` ngày (mặc định 7, 03:40 hằng ngày).
- `status` (QA DEV-001, migration V4): thao tác `@Auditable` thất bại vẫn được ghi một bản `FAILED` kèm `errorCode` = `statusCode` client nhận — gồm lỗi nghiệp vụ, bị từ chối quyền (`FORBIDDEN`), `@perm` trả 400 (`WORKSPACE_REQUIRED`, `INVALID_PARAM`), đăng nhập sai (`UNAUTHORIZED`, actor = username đã nhập) / tài khoản khoá (`USER_LOCKED`); VSA thất bại actor = `vsa`. Lỗi `@Valid` (400 trước khi vào method) không ghi. Bản ghi cũ trước V4 = `SUCCESS`. `status` sai giá trị → 400 `INVALID_PARAM`.
- `actionType` (đúng các mã BE ghi): `LOGIN | CREATE | UPDATE | DELETE | SUBMIT | APPROVE | REJECT | PAUSE | RESUME | CANCEL | LOCK | UNLOCK | CHANGE_ROLE | CHANGE_PASSWORD | RESET_PASSWORD | IMPORT | EXPORT | TEST | TEST_SEND | RERUN` (`TEST` = kiểm tra kết nối gateway của đầu số; `TEST_SEND` = gửi tin thử qua đầu số §11 **và**, từ 2026-12-18, bắn thử chiến dịch `POST /campaigns/test-send` với entityType `CAMPAIGN`). Nhân bản chiến dịch ghi `CREATE` kèm summary "Nhân bản chiến dịch id=… → mã bản sao" (SRS UniCampaign BR-17.5: nhân bản thuộc nhóm Tạo mới).
- `workspaceId` của bản ghi: chỉ thao tác trong workspace (thành viên, chiến dịch, tệp…) gắn workspace. Thao tác quản trị hệ thống lên workspace (tạo, khoá / mở khoá qua `/admin/workspaces`) **không** gắn `workspaceId` từ 2026-12-18, nên OWNER không thấy chúng trong nhật ký workspace (SRS UniCampaign BR-17.1).
- `entityType`: `USER | WORKSPACE | MEMBER | ROLE_PERMISSION | PRICE_QUOTE | CAMPAIGN | CAMPAIGN_GROUP | SEGMENT | SENDER_NUMBER | NOTIFICATION_SETTING | AUDIT_LOG | DASHBOARD` (đăng nhập ghi `USER`, sửa ma trận ghi `ROLE_PERMISSION`).

## 9. Đợt 2 — chiến dịch, tệp khách hàng, cài đặt gửi tin (BE có từ 2026-11-28, migration V3)

Shape = phần "Đợt 2" của `unicampaign-web/src/api/types.ts`. Mọi endpoint (trừ `/settings/*`, `/segment-attributes`) cần `X-Workspace-Id`.

| Nhóm | Endpoint | Quyền |
|---|---|---|
| Tổng quan | GET `/dashboard/summary`, `/dashboard/trend`, `/dashboard/channels` — cùng tham số `from`, `to` (xem dưới bảng); GET `/dashboard/export` (.xlsx, §21) | REPORT_VIEW |
| Nhóm | GET / POST `/campaign-groups` | VIEW / CREATE |
| Chiến dịch | GET `/campaigns` (`query,status,mode,groupId`), GET `/campaigns/{id}`, GET `/campaigns/{id}/report?from&to&channel` (khoảng ngày như dashboard, xem dưới bảng) | CAMPAIGN_VIEW / REPORT_VIEW |
| | POST `/campaigns[?submit=true]`, PUT `/campaigns/{id}[?submit=true]` (chỉ DRAFT/REJECTED, khác → 409 `CAMPAIGN_LOCKED`) | CREATE / UPDATE (+ SUBMIT khi submit) |
| | POST `/campaigns/{id}/submit` · `/pause` · `/resume` · `/cancel` · `/duplicate`; DELETE `/campaigns/{id}` (DRAFT/REJECTED/CANCELLED **và chưa từng chạy**, xem dưới bảng) | SUBMIT · UPDATE · UPDATE · CANCEL · CREATE · DELETE (MEMBER: chỉ chiến dịch của mình, §2) |
| | POST `/campaigns/{id}/rerun` — Chạy lại cho thuê bao gửi lỗi (2026-12-24, xem dưới bảng) → `CampaignDetailDto` của Nháp mới; audit `RERUN` CAMPAIGN | CREATE (MEMBER được, Nháp mới là của họ) |
| | POST `/campaigns/test-send` `{campaignId?, isdns[1..20], actionGroups?[≤10]}` — gửi nội dung đang soạn, SMS gửi thật (§17); mọi số phải nằm trong whitelist bắn thử đang bật (§17), có số sai định dạng hoặc ngoài whitelist → 400 `TEST_ISDN_NOT_ALLOWED` cho cả yêu cầu (message liệt kê các số bị chặn, giữ cách viết của người dùng) | CREATE |
| | POST `/campaigns/cost-estimate` — chi phí dự kiến của bản nháp đang soạn (không lưu), xem §19 | CREATE hoặc UPDATE |
| | GET `/campaigns/exclusion-candidates` (`query`, `excludeId`) — chiến dịch Đang chạy của mọi workspace để chọn làm Chiến dịch loại trừ, xem §20 | CREATE hoặc UPDATE |
| Phê duyệt | GET `/campaign-approvals`; POST `/campaign-approvals/{id}/approve` · `/reject` `{reason}` (bắt buộc) | CAMPAIGN_APPROVE |
| Tệp KH | GET `/segment-attributes` (`?scope=JOURNEY` thêm thuộc tính sự kiện cho điều kiện hành trình — §14). Từ V20 mỗi thuộc tính có `group` (8 nhóm) và `options` lấy từ dữ liệu ngày mới nhất, xem §22 | đăng nhập |
| | GET `/segments/subscriber-snapshot` → `{day, rowCount}` của ngày dữ liệu thuê bao tệp QUERY đang đọc (cả hai `null` khi chưa nạp ngày nào) — dòng "Nguồn" của hộp thoại tạo tệp, §22 | SEGMENT_VIEW hoặc SEGMENT_MANAGE |
| | GET `/segments` (`query,type,status`) | SEGMENT_VIEW, hoặc CAMPAIGN_CREATE / CAMPAIGN_UPDATE (wizard chọn tệp) |
| | GET `/segments/{id}`, `/segments/{id}/members` | SEGMENT_VIEW |
| | POST `/segments` (chỉ QUERY, JSON), POST `/segments/import` (**multipart**: `name`, `description?`, `file` .xlsx/.xls/.csv ≤ 10MB — đuôi khác, kể cả `.txt`, → 400 `SEGMENT_FILE_INVALID`; `Segment` trả về có `importStats`, xem dưới bảng), POST `/segments/estimate` (trả `{estimatedCount, snapshotDay}` — ngày dữ liệu đã đếm, `null` khi chưa có ngày nào), POST `/segments/bulk-delete`. Tên tệp: bắt buộc, ≤ 120 ký tự, lưu đã bỏ khoảng trắng đầu / cuối — JSON: `name` trống hoặc > 120 ký tự → 400 `VALIDATION_ERROR` `errors[{field: "name"}]`; import: tên trống hoặc > 120 ký tự sau khi bỏ khoảng trắng → 400 `INVALID_PARAM`, kiểm trước khi đọc file; trùng tệp khác cùng workspace, không phân biệt hoa thường → 409 `SEGMENT_NAME_DUPLICATE`. Tên cũ dài hơn vẫn giữ nguyên (cột 255). SRS UC-11, BR-11.1 | SEGMENT_MANAGE |
| | POST `/segments/sql-preview` — cùng body với `/estimate` (`{conditions}`), trả `{sql}`: câu `SELECT isdn FROM lads_subscriber_snapshot WHERE day = :snapshot_day AND (…)` do chính bộ dựng WHERE sinh ra (`:snapshot_day` = ngày dữ liệu mới nhất, BE thay khi chạy thật), giá trị điền sẵn thành literal (chuỗi `'…'` nhân đôi nháy, số, `TRUE/FALSE`, `DATE '…'`), mỗi điều kiện một dòng. Chỉ để xem — khi chạy thật BE luôn bind tham số. Không truy vấn DB; điều kiện sai → 400 `VALIDATION_ERROR` kèm `errors[{field: "conditions[i]…"}]` như khi tạo tệp | SEGMENT_MANAGE |
| | POST `/segments/subtract`, POST `/segments/subtract/estimate` — phép trừ tệp A − B, xem §20 | SEGMENT_MANAGE |
| | GET `/segments/import-template` — file mẫu `.xlsx` (không bọc envelope, `Content-Disposition: attachment; filename=segment-template.xlsx`): sheet đầu, dòng 1 `ISDN`, 2 số mẫu hợp lệ; import nguyên file → 2 thuê bao (QA DEV-013) | SEGMENT_MANAGE |
| | POST `/segments/{id}/archive` (READY → ARCHIVED; còn chiến dịch chưa kết thúc — Nháp, Chờ duyệt, Bị từ chối, Đã lên lịch, Đang chạy, Tạm dừng — dùng tệp → 409 `SEGMENT_IN_USE` kèm mã chiến dịch), POST `/segments/{id}/unarchive` (ARCHIVED → READY), POST `/segments/{id}/rebuild` (tệp QUERY hoặc SUBTRACT FAILED → BUILDING, dựng lại tại chỗ; QUERY: body tuỳ chọn `{conditions}` thay điều kiện, vắng = điều kiện đã lưu; SUBTRACT: bỏ qua body, xem §20). Sai trạng thái → 409 `INVALID_TRANSITION`. Trả `Segment`. Nhật ký: `ARCHIVE` / `UNARCHIVE` / `UPDATE` ("Tạo lại tệp KH …"). SRS BR-10.3, BR-12.2, BR-12.3 (2026-12-18) | SEGMENT_MANAGE |
| Thông báo | `/notifications/**` — chuông + lịch sử thông báo, luồng SSE `/notifications/stream`, xem §18 | thành viên workspace (stream: đăng nhập) |
| Cài đặt | GET `/settings/notification` (chính sách gửi chung, gồm `testModeMaxCustomers` = trần `testLimit` của chiến dịch Thử nghiệm) | đăng nhập |
| | PUT `/settings/notification` (`testModeMaxCustomers` 1–1 000 000; bỏ trống = giữ giá trị đang lưu) | SUPER_ADMIN |
| | `/settings/test-whitelist/**` — whitelist số bắn thử, xem §17 | SUPER_ADMIN (GET `/available`: CAMPAIGN_CREATE + `X-Workspace-Id`) |
| | Đầu số + cấu hình từng đầu số: xem §11 (`/settings/sender-numbers…`; danh sách đầy đủ chỉ SUPER_ADMIN, wizard dùng `/available`) | |

**Khoảng thời gian của dashboard và báo cáo chiến dịch** (2026-12-17): `from`, `to` dạng `yyyy-MM-dd`, ngày theo giờ Lào, **tính cả hai đầu**; FE mặc định 7 ngày gần nhất (`from` = hôm nay − 6, `to` = hôm nay). Mọi bộ lọc thời gian của FE (dashboard, báo cáo chiến dịch, nhật ký, lịch sử đồng bộ) dùng chung một mẫu: nút chọn nhanh 1 / 7 / 30 ngày gần nhất (1 = hôm nay) + ô "Ngày bắt đầu – Ngày kết thúc" mở lịch; lịch không cho chọn ngày tương lai; dashboard không cho khoảng dài quá **90 ngày** (từ 2026-12-18, yêu cầu bổ sung mục 1), báo cáo chiến dịch vẫn 365 ngày.
- `/campaigns/{id}/report`: thiếu cả hai → 7 ngày gần nhất; `timeseries` mỗi ngày của khoảng một điểm (`sent` = số tin SMS chiến dịch gửi thành công trong ngày, §23). `totals` và `groups` chưa phụ thuộc khoảng (target theo tệp). Tham số cũ `bucket` (DAY/WEEK/MONTH) đã bỏ. `channel` (tuỳ chọn, `SMS|WHATSAPP|USSD`, 21/12/2026; `EMAIL` bỏ từ V37) chỉ tính tin của kênh đó: `totals.sent/failed`, `timeseries`, `groups[].sentRate` và `channels` (chỉ còn dòng của kênh đó); `totals.target` không đổi. `channels` có một dòng cho mỗi kênh đã có tin `SENT` / `FAILED`, theo thứ tự SMS → WhatsApp → USSD. Lượt cộng CGGW (§34) không có dòng ở `channels`.
- Thiếu cả hai → `summary` lấy `periodDays` (mặc định 7), `trend` lấy `days` (mặc định 30) ngày kết thúc hôm nay (tham số cũ, giữ cho tương thích). Thiếu `to` → hôm nay; thiếu `from` → `to` − 6.
- `from > to` → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRange`); dài hơn 90 ngày (`/dashboard/*`) hoặc 365 ngày (`/campaigns/{id}/report`) → 400 `INVALID_PARAM` (`error.INVALID_PARAM.dateRangeTooLong`); ngày sai định dạng → 400 `INVALID_PARAM`.
- `summary` (`DashboardSummary` thêm `from`, `to` đã áp dụng; `periodDays` = số ngày của khoảng): mỗi chỉ số so **cuối kỳ** với **đầu kỳ** (00:00 ngày `from`), công thức `growth` như §10 (QA DEV-016). Cuối kỳ = 00:00 ngày sau `to`, hoặc hiện tại nếu `to` là hôm nay.
  - `totalCampaigns`: số chiến dịch tạo trước cuối kỳ vs trước đầu kỳ (khoảng tới hôm nay: tổng hiện tại).
  - `runningCampaigns`: số đang chạy tại cuối kỳ vs đầu kỳ, dựng từ lịch sử như §10 (khoảng tới hôm nay: số `RUNNING` hiện tại).
  - `pendingApprovals`: số chờ duyệt tại cuối kỳ vs đầu kỳ, dựng từ lịch sử (mục trạng thái mới nhất là `SUBMIT`); khoảng tới hôm nay: số `PENDING_APPROVAL` hiện tại. Có so sánh từ 2026-12-18 (SRS UniCampaign UC-04: cả 4 KPI hiện % so với N ngày liền trước Ngày bắt đầu; đầu kỳ chính là cuối của N ngày đó).
  - `reachedCustomers` (từ 2026-12-19, §23): số thuê bao khác nhau nhận ít nhất một tin SMS chiến dịch thành công trong kỳ; `previousTotal` = cùng số đo trên N ngày liền trước `from`, `growth` như §10.
- `trend`: một điểm cho mỗi ngày trong khoảng, `sent` = số tin SMS chiến dịch gửi thành công trong ngày; `channels`: theo khoảng, SMS `sent` = số tin gửi thành công, `failed` = số tin lỗi (§23). Tỷ lệ gửi thành công = `sent` ÷ (`sent` + `failed`): gateway nhận request gửi tin là gửi thành công, gateway giao tới thuê bao được hay không không tính (PO 21/12/2026). `opens` / `clicks` / `conversions`, `delivered` và các kênh khác SMS vẫn bằng 0 (chưa có nguồn).

Trạng thái chiến dịch: submit DRAFT/REJECTED → PENDING_APPROVAL (cần tệp READY, ≥ 1 nhóm có hành động, tổng phân bổ 100%, mỗi hành động `NOTIFICATION_SMS` ở nhóm không đối chứng có đầu số; thiếu → 400 kèm `errors`); approve → RUNNING (lịch NOW / đã tới giờ) hoặc SCHEDULED; job mỗi phút SCHEDULED → RUNNING → COMPLETED theo giờ; sai trạng thái → 409 `INVALID_TRANSITION`.
Bổ sung 2026-12-18 (yêu cầu bổ sung mục 2, 15, 16 — `docs/tinh_nang_bo_sung.md`):
- Job mỗi phút: PAUSED có `endAt` ≤ hiện tại → COMPLETED (như RUNNING); PENDING_APPROVAL có `endAt` ≤ hiện tại → **CANCELLED**, lịch sử `{actor: "system", action: "CANCEL", note: "Hết thời gian chạy khi chưa được duyệt"}`.
- Duyệt chiến dịch đã quá `endAt` (job chưa kịp chạy) → BE chuyển ngay sang **CANCELLED** (lịch sử như job), rồi trả 409 `CAMPAIGN_LOCKED` (`error.CAMPAIGN_LOCKED.expired`). Thay đổi trạng thái được lưu dù request trả lỗi; FE tải lại chiến dịch sau cả khi lỗi (SRS UniCampaign UC-09).
- Tiếp tục (`/resume`) chiến dịch Tạm dừng đã quá `endAt` → BE chuyển ngay sang **COMPLETED** (lịch sử `{actor: "system", action: "COMPLETE"}`), rồi trả 409 `CAMPAIGN_LOCKED` (`error.CAMPAIGN_LOCKED.resumeExpired`) (SRS UniCampaign 2.4.2, UC-08).
- Chỉ xoá được chiến dịch **chưa từng chạy**: trạng thái DRAFT/REJECTED/CANCELLED, lịch sử không có START/RESUME/PAUSE/COMPLETE, cũng không có APPROVE vào lúc đã tới giờ bắt đầu. Chiến dịch đã chạy rồi bị huỷ → 409 `CAMPAIGN_LOCKED` (`error.CAMPAIGN_LOCKED.delete`). `CampaignSummary` / `CampaignDetail` có thêm `deletable: boolean` (đúng điều kiện trên) để FE ẩn nút Xoá.
- `Segment.importStats` (tệp FILE import từ 2026-12-18, migration V13; tệp cũ và tệp QUERY không có field này): `{ totalRows, valid, duplicate, invalid }` = số dòng dữ liệu đã đọc (bỏ dòng tiêu đề, dòng trống), số thuê bao hợp lệ đã lưu, số dòng trùng số đã gặp trong file, số dòng không phải số hợp lệ. `Segment.errorMessage` = lý do khi `status = FAILED`. `Segment.referencedBy` = số chiến dịch dùng tệp ở mọi trạng thái (xoá được khi = 0, SRS BR-10.1); `Segment.archivable` (2026-12-18) = `status = READY` và không còn chiến dịch chưa kết thúc dùng tệp — FE hiện nút Lưu trữ theo cờ này.
Mã lỗi mới: `SENDER_CODE_DUPLICATE`, `SEGMENT_NAME_DUPLICATE`, `GROUP_NAME_DUPLICATE` (409), `SEGMENT_NOT_READY` (409), `SEGMENT_FILE_INVALID` (400), `CAMPAIGN_LOCKED`, `INVALID_TRANSITION` (409); 2026-12-18: `MEMBER_USER_LOCKED`, `MEMBER_IDENTIFIER_AMBIGUOUS`, `LAST_OWNER` (409, §4–§5).

Bổ sung đợt QA 28/11/2026 (migration V5):
- **Tên chiến dịch** (QA DEV-004): trùng (đã trim, không phân biệt hoa thường) với chiến dịch khác **cùng workspace** → 409 `CAMPAIGN_NAME_DUPLICATE` khi tạo; khi sửa chỉ kiểm nếu tên đổi (giữ nguyên tên thì không chặn, kể cả dữ liệu cũ đã trùng). Workspace khác không chặn. Nhân bản đặt tên `X (bản sao)`, đã có thì `X (bản sao 2)`, `X (bản sao 3)`… (cắt tên gốc để ≤ 255 ký tự, giữ hậu tố).
- **Chạy lại** (SRS BR-08.8, yêu cầu bổ sung mục 11, V35): chỉ chiến dịch `COMPLETED` / `CANCELLED` có thuê bao gửi lỗi (khác → 409 `INVALID_TRANSITION`, key `rerunStatus` / `rerunNoFailed`). BE tạo tệp `CAMPAIGN_OUTCOME` (source `CAMPAIGN`, `READY`) tên "Thuê bao gửi lỗi – CPxxxxx – dd/MM/yyyy HH:mm:ss" gồm các số có ít nhất một tin `FAILED` (đã hết lần gửi lại; `SKIPPED` không tính), rồi tạo chiến dịch `DRAFT` kế thừa hành động / nội dung / lịch / mục tiêu như Nhân bản, tên "X (chạy lại)", dùng tệp đó, `rerunOf` = chiến dịch gốc; chế độ thử: `testLimit` = min(số thuê bao lỗi, trần). Nháp phải gửi duyệt như thường. Chiến dịch gốc ghi lịch sử `RERUN`. `CampaignSummaryDto.rerunSubscribers` / `CampaignDetailDto.rerunSubscribers` = số thuê bao sẽ được chạy lại (0 khi trạng thái không cho phép — FE ẩn mục "Chạy lại"); `CampaignDetailDto.rerunOf` = `{id, code, name}` hoặc `null`.
- **Lưu nháp chỉ cần tên** (user 2026-12-22): POST / PUT `/campaigns` không kèm `?submit=true` chỉ bắt buộc `name` ≥ 3 ký tự sau khi trim (thiếu → 400 field `name` `required`, ngắn hơn → 400 `nameMin`); thiếu tệp, hành động, lịch, `testLimit`, `eventTemplate` vẫn lưu được ở trạng thái Nháp. Giá trị đã gửi mà sai (testLimit ngoài khoảng, số thuê bao thử, thời gian, ngân sách âm, chiến dịch loại trừ, nguồn kế thừa…) vẫn 400 ngay khi lưu. Gửi duyệt (`?submit=true` hoặc POST `/campaigns/{id}/submit`) kiểm đủ: tệp READY, hành động, phân bổ, lịch, đầu số, `testLimit` (TEST), `eventTemplate` (EVENT)… → 400 `VALIDATION_ERROR` liệt kê từng `errors[].field`, chiến dịch giữ Nháp.
- **`testLimit`** (QA DEV-005, `CampaignInput` / `CampaignDetail`): `mode = TEST` cần số nguyên 1..`testModeMaxCustomers` (trần cấu hình ở `/settings/notification`, V27, mặc định 1000 — không còn gán cứng), ngoài khoảng → 400 `VALIDATION_ERROR` `errors[{field: "testLimit"}]` (tham số = trần hiện hành) khi lưu; thiếu chỉ bị chặn khi gửi duyệt; trần mới chỉ kiểm khi lưu lại, chiến dịch đã lưu giữ `testLimit` của mình; `OFFICIAL` → lưu `null`. `targetCount` TEST = min(tổng thuê bao của tệp, `testLimit`), `expectedCost` tính trên `targetCount` đó. Chiến dịch TEST có trước V5 nhận 1000.
- **`eventTemplate`** (QA DEV-006): `'SIM_ACTIVATION_D0' | 'TOPUP_FIRST_TIME' | 'PACKAGE_EXPIRING_D3' | 'BIRTHDAY'`; `type = EVENT` bắt buộc khi gửi duyệt (thiếu → 400 `errors[{field: "eventTemplate"}]`; nháp lưu được khi chưa chọn), mã ngoài danh mục → 400 `VALIDATION_ERROR` khi lưu, `STATIC` → `null`. `description` độc lập với template. Dữ liệu cũ `description = 'EVT:<mã>'` đã được V5 chuyển sang `eventTemplate`. Danh mục / engine sự kiện thuộc đợt 3.
- **Đầu số** (QA DEV-014, mở rộng ở V7 §11): kiểm **khi gửi duyệt** (`?submit=true` hoặc `/submit`), không kiểm khi lưu nháp. Hành động SMS có `senderId` rỗng → 400 `errors[{field: "actionGroups[i].actions[j].senderId", message: "Chưa chọn đầu số gửi"}]`. Mọi hành động (nhóm không đối chứng) có `senderId` khác rỗng: đầu số phải tồn tại (không phân biệt hoa thường), **đang bật**, **workspace được phép dùng** và **hỗ trợ kênh** của hành động (SMS / USSD / WhatsApp) — sai → cùng field, `error.validation.senderUnavailable` "Đầu số X không dùng được cho hành động này (…)". Đầu số bị tắt **sau khi** đã gửi duyệt / đã duyệt không bị chặn ở đây — engine gửi tin đợt 3 xử lý tại thời điểm gửi.
- **Không tự duyệt** (QA DEV-010, PO 28/11/2026): `POST /campaign-approvals/{id}/approve` · `/reject` khi `createdBy` (bản nhân bản = người nhân bản) = người gọi và người gọi không phải SUPER_ADMIN → 403 `SELF_APPROVAL_FORBIDDEN`; trạng thái / lịch sử không đổi. Thứ tự kiểm: quyền `CAMPAIGN_APPROVE` (403 `FORBIDDEN`) → lý do từ chối (400) → tồn tại (404) → tự duyệt (403) → trạng thái (409). `GET /campaign-approvals` vẫn trả cả chiến dịch do chính mình tạo.
Giới hạn hiện tại: bộ máy gửi tin (§23) mới gửi SMS qua đầu số SOAP, nên chỉ số tin đã gửi / lỗi, tỉ lệ gửi của nhóm và KH đã tiếp cận là thật; báo nhận, mở, click, chuyển đổi, chi phí thực tế = 0; bắn thử chỉ gửi được SMS qua đầu số SOAP (§17); tệp QUERY đếm trên ngày mới nhất của `LADS_SUBSCRIBER_SNAPSHOT` (từ V20, §22; trước đó là `LADS_SUBSCRIBER_PROFILE`, nay giữ nhưng không dùng) — chưa nạp ngày nào thì ước tính và dựng tệp ra 0. `Segment.snapshotDay` = ngày dữ liệu tệp QUERY được dựng từ.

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

Mỗi đầu số / brandname có cấu hình riêng: **kênh** (`SMS | USSD | WHATSAPP`), **kết nối** theo kênh, **phạm vi workspace** (mọi workspace hoặc danh sách) và **chính sách gửi riêng** (trường `null` = theo chính sách chung `/settings/notification`). Đầu số có trước V7 giữ hành vi cũ: kênh SMS, mọi workspace, chưa cấu hình gateway, theo chính sách chung.

**Mỗi bản ghi một kênh (V19, người dùng chốt 2026-12-18).** `channel` bắt buộc khi thêm và **cố định** sau khi tạo (PUT bỏ qua `channel` gửi lên). Cùng một mã được có ở nhiều kênh: mỗi kênh là một bản ghi riêng; trùng mã chỉ xét trong cùng kênh (không phân biệt hoa thường, chỉ mục `LADS_SENDER_CHANNEL_CODE_UX` trên `(CHANNEL, LOWER(CODE))`). Mỗi kênh một bộ thông tin:
- **SMS**: `kind` `SHORTCODE | BRANDNAME` + kết nối gateway (SMPP 3.4, HTTP API hoặc SOAP `sendMT` — SOAP từ V9, 2026-12-08; kèm "kiểm tra kết nối"). `whatsapp` = `null`.
- **USSD**: luôn `SHORTCODE`; chưa có tài liệu USSD gateway nên **không có kết nối** (`gateway` / `whatsapp` = `null`; kiểm tra kết nối → 400 `ussdNoConnection`).
- **WHATSAPP**: luôn `BRANDNAME`; kết nối **ADA WhatsApp Business API** (V28, người dùng chốt 22/12/2026 theo "WABA API Collection Guide" v2.4 của ADA; thay WhatsApp Cloud API của Meta ở V19): `whatsapp` = địa chỉ API, email + mật khẩu đăng nhập ADA BMP (mật khẩu mã hoá), số WhatsApp gửi đi (`from`), WABA ID. `gateway` = `null`. V28 bỏ các cột Cloud API nên brand WhatsApp phải nhập lại kết nối.

V19 tách bản ghi cũ nhiều kênh: bản ghi gốc giữ kênh đầu tiên theo thứ tự SMS → USSD → WHATSAPP, mỗi kênh còn lại thành một bản ghi mới cùng mã, loại, mô tả, trạng thái, phạm vi workspace và chính sách (`updatedBy = system`); kết nối gateway chỉ còn ở bản ghi SMS. Chiến dịch không đổi: hành động vẫn lưu `senderId` = mã, BE tra theo (kênh của hành động, mã).

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/sender-numbers` | SUPER_ADMIN | `SenderDto[]` (đổi từ "đăng nhập" — wizard dùng `/available`) |
| GET `/settings/sender-numbers/{id}` | SUPER_ADMIN | `SenderDto` |
| POST `/settings/sender-numbers` | SUPER_ADMIN | body `SenderRequest` → `SenderDto`; trùng mã trong cùng kênh (không phân biệt hoa thường) → 409 `SENDER_CODE_DUPLICATE` |
| PUT `/settings/sender-numbers/{id}` | SUPER_ADMIN | body `SenderRequest` **đầy đủ**; kênh không đổi; `gateway.password` / `whatsapp.password` rỗng = giữ giá trị đã lưu |
| PATCH `/settings/sender-numbers/{id}/enabled` | SUPER_ADMIN | `{enabled}` → `SenderDto` |
| DELETE `/settings/sender-numbers/{id}` | SUPER_ADMIN | còn chiến dịch chưa kết thúc / huỷ (kể cả Nháp, Bị từ chối) có hành động **cùng kênh** dùng mã này → 409 `SENDER_IN_USE` (message nêu ≤ 5 mã chiến dịch) — khi đó tắt đầu số |
| POST `/settings/sender-numbers/{id}/test-connection` | SUPER_ADMIN | theo cấu hình **đã lưu**. **WhatsApp** (V28): đăng nhập ADA `POST {apiUrl}/user/login` body `{email, password}` (không gửi tin, không giữ token; timeout = `probe-timeout`). Tài liệu ADA không mô tả phản hồi đăng nhập: HTTP 200 và `errorCode` không có / 0 → `OK` (ghi chú có nhận được trường token không); 4xx, hoặc 200 kèm `errorCode` khác 0 → `AUTH_FAILED` "HTTP n, errorCode=…: message"; HTTP khác → `REJECTED`; 200 không phải JSON → `PROTOCOL_ERROR`; chưa có email / mật khẩu → 400 `whatsappNotConfigured`; kết quả lưu vào `whatsapp.lastTest`. **USSD** → 400 `ussdNoConnection`. **SMS**: SMPP: `bind_transceiver` rồi `unbind` (không gửi tin), HTTP: `GET` URL (Basic auth nếu có user, Bearer nếu chỉ có mật khẩu), SOAP (từ V10, 2026-12-09): mở TCP tới host:port của `url` (mặc định 80 / 443; quá giờ → `TIMEOUT`, bị từ chối → `REFUSED`, sai host → `UNKNOWN_HOST`), rồi thử `GET <url>?WSDL` (≤ 2 MB, không gửi tài khoản) chỉ để báo thêm: trả WSDL không có `sendMT` → `PROTOCOL_ERROR`; có `sendMT` → `OK`; không có WSDL (gateway đóng kết nối khi nhận GET — gateway Unitel chỉ nhận POST —, HTTP lỗi, quá giờ, trang khác) vẫn `OK` kèm ghi chú; `latencyMs` = thời gian mở TCP; tài khoản / ServiceId chỉ được kiểm khi gửi tin thử; chưa cấu hình → 400 `VALIDATION_ERROR` field `gateway.protocol`; kết quả lưu vào `gateway.lastTest`; audit `TEST` |
| POST `/settings/sender-numbers/{id}/test-send` | SUPER_ADMIN | body `{isdn, content}` → `TestSendResultDto`; **gửi một tin thật** qua cấu hình đã lưu — hiện chỉ SOAP (khác → 400 field `gateway.protocol`, `testSendSoapOnly`). `isdn` chuẩn hoá như import tệp (`IsdnNormalizer`, sai → 400 field `isdn`), `content` bắt buộc, ≤ 459 ký tự sau khi bỏ khoảng trắng hai đầu (field `content`). Không cần đầu số đang bật; không ghi DB (không đổi `lastTest`); audit `TEST_SEND` (detail có số nhận + nội dung). Lỗi gateway vẫn trả 200 với `ok = false` |
| GET `/settings/sender-numbers/available?channel=` | CAMPAIGN_VIEW + `X-Workspace-Id` | `AvailableSenderDto[]` — đầu số đang bật, trong phạm vi workspace, đúng kênh (bỏ `channel` = mọi kênh, khi đó một mã có thể xuất hiện nhiều lần với kênh khác nhau; kênh lạ → 400); thứ tự theo `id` (phần tử đầu = đầu số mặc định của wizard) |

```ts
TestResultDto = { ok: boolean; code: 'OK'|'TIMEOUT'|'REFUSED'|'UNKNOWN_HOST'|'AUTH_FAILED'|'REJECTED'|'PROTOCOL_ERROR'|'ERROR';
                  detail: string | null; latencyMs: number | null; testedAt: string }
TestSendResultDto = { ok: boolean; code: /* như TestResultDto */; detail: string | null; latencyMs: number | null; sentAt: string;
                  receiver: string /* số đã chuẩn hoá 856… */ }
GatewayDto    = { protocol: 'NONE'|'SMPP'|'HTTP'|'SOAP'; host; port; systemType; url; username; hasPassword: boolean /* không bao giờ trả mật khẩu */;
                  tps: number | null; serviceId: string | null; sessionId: string | null; mtStatus: string | null /* 3 trường chỉ SOAP */;
                  lastTest: TestResultDto | null }
WhatsAppDto   = { apiUrl: string | null; email: string | null; hasPassword: boolean /* không bao giờ trả mật khẩu */;
                  fromNumber: string | null; businessAccountId: string | null; lastTest: TestResultDto | null;
                  webhookToken: string | null /* V31: URL webhook = <gốc>/api/v1/webhooks/ada/{webhookToken} (§30) */ }
PolicyDto     = { retryMaxAttempts; retryIntervalMinutes; silentHoursEnabled: boolean | null; silentFrom; silentTo; dailyLimit }  // null = theo chung
SenderDto     = { id; code; channel: 'SMS'|'USSD'|'WHATSAPP'; kind: 'SHORTCODE'|'BRANDNAME'; description; enabled; allWorkspaces: boolean;
                  workspaceIds: number[]; gateway: GatewayDto | null /* chỉ SMS */; whatsapp: WhatsAppDto | null /* chỉ WHATSAPP */;
                  policy: PolicyDto; sentToday: number /* tin chiến dịch gửi thành công hôm nay (giờ Lào) qua đầu số này, §23; bắn thử không tính */;
                  createdAt; createdBy; updatedAt; updatedBy }
AvailableSenderDto = { id; code; channel; kind; description }
SenderRequest = { code; channel /* bắt buộc khi thêm, bỏ qua khi sửa */; kind /* chỉ SMS cần; USSD → SHORTCODE, WHATSAPP → BRANDNAME */;
                  description; enabled; allWorkspaces: boolean; workspaceIds: number[];
                  gateway: { protocol; host; port; systemType; url; username; password /* rỗng = giữ */; clearPassword?: boolean; tps; serviceId;
                             sessionId /* rỗng = '0' */; mtStatus /* rỗng = '1' */ } | null /* chỉ đọc ở SMS */;
                  whatsapp: { apiUrl /* rỗng = https://bizmsgapi.ada-asia.com/prod */; email; password /* rỗng = giữ */;
                              clearPassword?: boolean; fromNumber; businessAccountId } | null /* chỉ đọc ở WHATSAPP */;
                  policy: PolicyDto | null }
```

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`):
- `code`: `^[A-Za-z0-9_]{2,32}$`, lưu **đúng hoa thường như nhập** (là brandname / `source_addr`, SMSC phân biệt hoa thường — từ 2026-12-08; trước đó bị viết hoa). Kiểm tra trùng và đối chiếu `senderId` của chiến dịch vẫn không phân biệt hoa thường.
- `channel`: `SMS | USSD | WHATSAPP`, thiếu hoặc lạ → `channelRequired` (V19; thay `channels` + `brandnameSmsOnly` / `whatsappBrandOnly` cũ). `kind` chỉ bắt buộc với SMS.
- `whatsapp.*` (chỉ WHATSAPP): bỏ trống cả email, số gửi đi, WABA ID và mật khẩu mới = chưa cấu hình kết nối (hợp lệ, gỡ cấu hình đã lưu). Đã nhập thì `email` bắt buộc, đúng dạng email ≤ 254 (`email`); phải có mật khẩu (mới gửi hoặc đã lưu và không `clearPassword`), ≤ 256, không ký tự điều khiển, giữ nguyên ký tự (không trim); `fromNumber` bắt buộc, 8–15 chữ số có mã quốc gia (`whatsappFromNumber`); `businessAccountId` tuỳ chọn, chỉ chữ số ≤ 32 (`digitsOnly`); `apiUrl` http/https ≤ 500 (`urlInvalid`), rỗng = mặc định. Đổi địa chỉ / email / mật khẩu → xoá `lastTest`; đổi số gửi đi / WABA ID thì giữ. Mật khẩu mã hoá như mật khẩu gateway (`WA_PASSWORD_ENC`).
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

Kéo dữ liệu từ CSDL nguồn (OCS / BI / BCCS3…) vào bảng của UniCampaign theo lịch. Dùng chính: đồng bộ OCS `all_report_stl_new` vào `lads_subscriber_snapshot` bằng cách nạp `DAY_PARTITION` (bảng tệp QUERY đọc, §22), các bảng nguồn khác (`f013_vas_month_stream`, `mtx_items_stream`, `sale_trans`…) vào bảng `stg_*` / `lads_stg_*` riêng.

- **CSDL nguồn** (`LADS_DB_CONNECTION`): `sourceType` `ORACLE | HIVE | POSTGRES | MYSQL | MARIADB`; URL phải đúng tiền tố (`jdbc:oracle:`, `jdbc:hive2:`, `jdbc:postgresql:`, `jdbc:mysql:`/`jdbc:mariadb:`). URL chứa tham số cho phép driver nạp class / file / giải tuần tự (`autoDeserialize`, `allowLoadLocalInfile`, `socketFactory`…) → 400. Mật khẩu mã hoá như mật khẩu gateway (§11), không bao giờ trả về (`hasPassword`).
- **Tiến trình** (`LADS_SYNC_PROCESS`): `sqlCommand` (chỉ `SELECT` / `WITH`; `;` cuối câu bị bỏ) chạy trên nguồn → nạp vào `targetTable` (bảng PostgreSQL trong schema hiện hành, lưu chữ thường). Tên cột kết quả (alias) phải trùng tên cột đích; nhãn `bảng.cột` của Hive được bỏ tiền tố. Bảng đích **không được** là bảng hệ thống `lads_*`, trừ `lads_subscriber_snapshot` (chỉ bảng cha, không phải partition `_dYYYYMMDD`) và `lads_stg_*`. `scheduleCron` cú pháp Quartz (giây phút giờ ngày tháng thứ [năm]) theo **giờ Lào**; trống = chỉ chạy tay.
- **Cách nạp** (`loadStrategy`) — xoá + INSERT trong **một transaction** trên bảng đích (lỗi giữa chừng = rollback, người đọc thấy dữ liệu cũ tới lúc commit):
  - `TRUNCATE_LOAD`: `DELETE FROM` toàn bảng rồi nạp lại (không dùng `TRUNCATE` để không khoá người đọc).
  - `APPEND_SNAPSHOT`: xoá dòng `snapshot_date` = ngày chạy (giờ Lào) rồi nạp; bảng đích bắt buộc có cột `snapshot_date`. Chạy lại lần lỗi dùng lại ngày của lần gốc.
  - `APPEND_ALL`: nạp thêm; nếu bảng có `run_id` thì dọn dữ liệu của các lần FAILED sau lần SUCCESS gần nhất.
  - `DAY_PARTITION` (V20): chỉ dùng cho `lads_subscriber_snapshot`, và bảng này chỉ nạp được bằng cách này — lệch một trong hai → 400 `VALIDATION_ERROR` `errors[{field: "loadStrategy"}]` (`error.validation.syncDayPartition`). SELECT cần cột `day` (int `yyyyMMdd` hoặc date) và `isdn`; mỗi ngày gặp trong kết quả được xoá và nạp lại trong cùng transaction; cột không có trong bảng bị bỏ qua và liệt kê (sql-preview hiện chúng là "Bỏ qua", câu INSERT có `ON CONFLICT (day, isdn) DO NOTHING`). Thiếu `day` / `isdn` → lần chạy FAILED (`error.SYNC_TARGET_INVALID.snapshotColumns`). Chi tiết §22.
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

CGGW (Charging Gateway) là web service SOAP `processCharging` cộng / trừ tài khoản OCS của thuê bao (tiền, khuyến mại, data, SMS, phút gọi) — dùng cho các hành động viễn thông của chiến dịch. Một cấu hình cho cả hệ thống, bảng `LADS_CHARGING_GATEWAY` (đúng 1 dòng ID = 1, chưa có dòng = chưa cấu hình). Bộ máy gửi chiến dịch cộng tài nguyên qua cấu hình này từ 2026-12-28 (§34), chỉ khi `enabled`.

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

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`): `url` http/https ≤ 1000 (có thể kèm `?wsdl`); `username` ≤ 128, `providerId` / `serviceId` ≤ 64 — bắt buộc, chỉ ASCII in được; `cmd` `^[A-Za-z0-9_]{1,64}$`; mật khẩu ≤ 256, không ký tự điều khiển; timeout 1–120 giây. Đổi URL / tài khoản / providerId / serviceId / lệnh / mật khẩu → xoá `lastTest`. Cộng thử: `isdn` chuẩn hoá như import tệp (sai → field `isdn`); `balTypeId` 1–9999; `amount` 1–10¹² (số nguyên, đơn vị theo loại tài khoản — CGGW / OCS quy định); `addDays` 0–3650 (bỏ trống = 7, mặc định theo tài liệu CGGW); `contents` ≤ 200 (bỏ trống = `UniCampaign test`).

`processCharging` theo "Tài liệu tích hợp API CGGW — cộng data qua SOAP" v1.0 (luồng Super App đang chạy production): `POST <url bỏ ?wsdl>`, envelope SOAP 1.2 (`xmlns:env="http://www.w3.org/2003/05/soap-envelope"`), `Content-Type: text/xml; charset=utf-8`, `SOAPAction: processCharging`, HTTP/1.1, mỗi request một kết nối mới (CGGW không hỗ trợ keep-alive); phần tử hàm không gắn namespace, thứ tự `msisdn, username, password, reqTime (yyyyMMddHHmmss giờ Lào), providerid, serviceId, requestId (<msisdn>_<yyyyMMddHHmmssSSS>), cmd, contents, charging, BalTypeID, AddDays`. BalTypeID đã biết: `13` = DATA (đang dùng production), `20` = UPOINT. `ProcessAuthen{username, password, cmd, providerid}` không có trong tài liệu — giữ mẫu cũ SOAP 1.1, `SOAPAction: "urn:ProcessAuthen"`.

Phản hồi: CGGW trả SOAP 1.2, phần tử gói tên `methodResponse`; `ErrorCode` / `Description` lồng trong `return` → đọc theo tên, bỏ qua namespace. 401/403 → `AUTH_FAILED`; SOAP Fault → `REJECTED`; HTTP khác 200 → `REJECTED`. `processCharging` (theo tài liệu): thẻ `ErrorCode` **đầu tiên** = `0` → `OK`; khác 0 (kể cả rỗng) → `REJECTED` kèm nguyên văn; không có thẻ → `PROTOCOL_ERROR`; không xét `return`. `ProcessAuthen`: có `return` là `OK` kèm nguyên văn — ý nghĩa mã chưa được đội CGGW xác nhận (tài khoản thử trả `return=202`, 2026-12-09), nên tài khoản chỉ chắc đúng khi cộng thử thành công.

Mã lỗi mới: không (dùng `VALIDATION_ERROR`, key `error.validation.chargingNotConfigured`). Audit mới: action `TEST_CHARGE`, entity `CHARGING_GATEWAY`.

## 14. Điều kiện hành trình chiến dịch (BE có từ 2026-12-14 — migration V12)

Thêm vào JSON hành động / mục tiêu của chiến dịch (`CampaignInput` / `CampaignDetail`, không đổi bảng `LADS_CAMPAIGN`). Body cũ không có các trường này vẫn hợp lệ.

```ts
CampaignAction += { validityDays?: number | null      // hạn dùng (ngày) của quà; chỉ ADD_DATA, ADD_SMS, ADD_CALL_MINUTES, ADD_PROMOTION — loại khác BE lưu null
                    sendConditions?: SegmentCondition[] } // điều kiện gửi bước này; thiếu / null → []
CampaignGoal   += { conditions?: SegmentCondition[] }   // điều kiện đạt mục tiêu (chế độ AUTO_OCS); thiếu / null → []
```

- **Thuộc tính dùng được**: mọi thuộc tính tệp QUERY (§9, từ V20 là `LADS_SUBSCRIBER_SNAPSHOT` — §22) + thuộc tính sự kiện. Hiện có một: `vas_registered` (nhóm / kiểu `EVENT`, phép `EQ | NEQ | IN`, giá trị = mã gói ≤ 64 ký tự, `IN` = danh sách cách dấu phẩy). Nghĩa: thuê bao có dòng trong `LADS_STG_F013` với `vas_service` = mã gói và `sta_datetime` ≥ lúc thuê bao vào hành trình (`NEQ` = không có dòng nào như thế). AND ưu tiên hơn OR, không có ngoặc như tệp QUERY — "(A hoặc B) và C" phải viết `A AND C OR B AND C`.
- **Kiểm tra**: lưu nháp chỉ chặn danh sách > 20 điều kiện (400 `VALIDATION_ERROR`, `errors[{field: "actionGroups[i].actions[j].sendConditions" | "goal.conditions"}]`, key `error.validation.segmentTooMany`). Gửi duyệt kiểm thêm: `validityDays` 1..3650 (`actionGroups[i].actions[j].validityDays`, key `error.validation.validityDays`); cú pháp từng điều kiện như tạo tệp, đường dẫn `actionGroups[i].actions[j].sendConditions[k].field|operator|value` và `goal.conditions[k]…` — điều kiện đạt chỉ kiểm khi `goal.mode = AUTO_OCS`. AUTO_OCS không có điều kiện đạt vẫn gửi duyệt được (FE cảnh báo: chưa đo được chuyển đổi tự động).
- `GET /segment-attributes?scope=JOURNEY` — như không có `scope` cộng thêm `{field: 'vas_registered', group: 'EVENT', dataType: 'EVENT', options: []}`. Thuộc tính sự kiện **không** dùng được cho tệp (`/segments`, `/segments/estimate`, `/segments/sql-preview` → 400).
- `POST /campaigns/conditions/sql-preview` `{conditions: SegmentCondition[1..20]}` → `{sql}` — quyền `CAMPAIGN_CREATE` hoặc `CAMPAIGN_UPDATE`, cần `X-Workspace-Id`. Như `/segments/sql-preview` nhưng thuộc tính sự kiện thành `EXISTS (SELECT 1 FROM lads_stg_f013 e WHERE e.isdn = lads_subscriber_snapshot.isdn AND e.vas_service = … AND e.sta_datetime >= :journey_start)`. Không truy vấn DB; điều kiện sai → 400 kèm `errors[{field: "conditions[i]…"}]`.

Bảng `LADS_STG_F013` (V12): `ISDN VARCHAR(20) NOT NULL, VAS_SERVICE VARCHAR(64) NOT NULL, DESCRIPTION VARCHAR(255), STA_DATETIME TIMESTAMPTZ, AMOUNT NUMERIC(14,2), RUN_ID BIGINT, SNAPSHOT_DATE DATE`, index `(ISDN, VAS_SERVICE, STA_DATETIME)` và `(SNAPSHOT_DATE)`. Nạp bằng tiến trình đồng bộ §12: nguồn BI `f013_vas_month_stream` → đích `lads_stg_f013`, `APPEND_SNAPSHOT` hằng ngày; câu SELECT đặt alias đúng tên cột (`isdn, vas_service, description, sta_datetime, amount`). `sta_datetime` dạng chuỗi `yyyyMMddHHmmss`, `yyyy-MM-dd HH:mm:ss` hoặc `yyyyMMdd` được đổi sang thời điểm theo múi giờ của BE (container prod `Asia/Vientiane`). Từ 18/12/2026, khi nạp vào mọi bảng `lads_stg_*`, cột `isdn` được chuẩn hoá về `856…` như ảnh chụp thuê bao (f013 trả 10 số `20…`, trước đây điều kiện không bao giờ khớp). Giá trị không nhận ra là số thuê bao được giữ nguyên, và câu SELECT không cần tự ghép `856`. Nghĩa từng trường f013 và các câu hỏi còn mở: `docs/datalake_mapping.md` §2.

Giới hạn hiện tại: BE mới lưu, kiểm tra và cho xem SQL. Xét điều kiện gửi lúc tới lượt từng bước, ghi nhận chuyển đổi theo điều kiện đạt, dừng gửi khi đạt (`stopOnGoal`) / sau N lần không phản hồi (`maxNoResponse`) và truyền `validityDays` thành `AddDays` của CGGW (bỏ trống = 7) thuộc engine đợt 3.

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
  | `actionGroups[i].actions[j].content` | `error.validation.unknownParam` "Nội dung có mã chưa gắn link tracking: {{name}}, {{Xem}}" | Mã không khớp văn bản của link nào; liệt kê các mã không trùng, giữ cách viết của người dùng |
  | `…trackingLinks[k].text` | `error.validation.trackingLinkText` | Văn bản trống, quá 100 ký tự, có ngoặc nhọn / xuống dòng |
  | `…trackingLinks[k].text` | `error.validation.trackingLinkDuplicate` "Link {{promo}} bị trùng" | Hai link cùng văn bản |
  | `…trackingLinks[k].url` | `error.validation.trackingLink` "URL của {{promo}} phải bắt đầu bằng http:// hoặc https://…" | URL không hợp lệ |

  FE báo lỗi ngay dưới ô nhập và chặn chuyển bước / lưu.

Giới hạn hiện tại: bắn thử (§17) và bộ máy gửi tin (§23) tạm gửi `{{chữ}}` thành "chữ URL" (URL gốc). Chưa có link tracking riêng từng thuê bao, chưa có endpoint chuyển hướng và chưa đếm click. Engine dùng `MessageParams.usedLinks(links, subject, content)` để tạo bản ghi tracking, rồi `MessageParams.render(text, links, link -> …)` để dựng phần hiển thị theo kênh: Email là thẻ `<a>` có chữ là `text`. SMS thường không có siêu liên kết, nên engine phải chọn cách gửi kèm link tracking. Khi đó tin thực tế dài hơn số ký tự đếm ở wizard.

## 17. Whitelist số bắn thử (BE có từ 2026-12-18 — migration V15)

SRS BR-06.17, UC-06 trường 17, UC-21 tab "Chính sách gửi chung". Một danh sách chung cho cả hệ thống (bảng `LADS_TEST_WHITELIST`), SUPER_ADMIN quản lý ở `/admin/sending` → tab Chính sách gửi chung. `POST /campaigns/test-send` chỉ gửi tới số **đang bật** trong danh sách. Bắn thử qua đầu số (§11 `test-send`) và cộng thử CGGW (§13) không bị whitelist chặn: hai thao tác đó chỉ SUPER_ADMIN làm được.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/test-whitelist` | SUPER_ADMIN | `WhitelistDto[]` (cả số đang tắt), sắp theo `isdn` |
| GET `/settings/test-whitelist/available` | CAMPAIGN_CREATE + `X-Workspace-Id` | `{isdn, note}[]` — chỉ số đang bật; wizard bước Xem lại cho chọn nhanh. Cùng quyền với `POST /campaigns/test-send` |
| POST `/settings/test-whitelist` | SUPER_ADMIN | body `WhitelistRequest` → `WhitelistDto`; `enabled` vắng = bật. Nhật ký `CREATE` entityType `TEST_WHITELIST` |
| PUT `/settings/test-whitelist/{id}` | SUPER_ADMIN | body `WhitelistRequest`; `enabled` vắng = giữ nguyên. Nhật ký `UPDATE` |
| DELETE `/settings/test-whitelist/{id}` | SUPER_ADMIN | trả bản ghi vừa xoá (xoá hẳn). Nhật ký `DELETE` |

```ts
WhitelistDto     = { id; isdn /* 856… */; note: string | null; enabled: boolean; createdAt; createdBy; updatedAt: string | null; updatedBy: string | null }
WhitelistRequest = { isdn: string /* bắt buộc, ≤ 32 */; note?: string | null /* ≤ 255, bỏ khoảng trắng hai đầu, rỗng = null */; enabled?: boolean }
```

- `isdn` chuẩn hoá như import tệp (`IsdnNormalizer`: `020…`, `+856…`, `00856…`, `20XXXXXXXX` → `856…`); sai → 400 `VALIDATION_ERROR` field `isdn` (`error.validation.isdn`). Trùng số khác (sau chuẩn hoá) → 409 `TEST_WHITELIST_DUPLICATE`. Id không có → 404 `NOT_FOUND` (`error.notFound.testWhitelist`).
- Các thao tác whitelist là hành động hệ thống: nhật ký không ghi `workspaceId`, OWNER không thấy (như `/admin/workspaces`). Nhật ký `TEST_SEND` của chiến dịch vẫn ghi `workspaceId`, detail có danh sách số và kết quả từng số × kênh; lần bị chặn ghi `FAILED` + `errorCode = TEST_ISDN_NOT_ALLOWED`.
- FE: tối đa 10 số mỗi lần (BE nhận 1..20), số trùng gửi một lần, báo trước số ngoài whitelist và khoá nút "Gửi thử"; khi BE vẫn trả `TEST_ISDN_NOT_ALLOWED` (SA vừa tắt số), FE tải lại `/available`.
- Bản nháp vẫn lưu `testIsdns` mà không kiểm whitelist.

**Bắn thử gửi thật (từ 2026-12-19).** Body `{campaignId?, isdns, actionGroups?}`:
- `actionGroups` (≤ 10, cùng dạng với `CampaignInput.actionGroups`) là nội dung **đang soạn** trong wizard, chưa cần lưu. Vắng thì lấy chiến dịch đã lưu `campaignId` (trong workspace của header). Cả hai vắng thì không có gì để gửi.
- Chỉ lấy hành động gửi tin (SMS / Email / WhatsApp / USSD) của các nhóm **không phải** nhóm đối chứng. Quà viễn thông (`ADD_*`) không được cộng và không có dòng kết quả. Hai hành động cùng kênh, cùng đầu số, cùng nội dung chỉ gửi một lần.
- Kết quả: `TestSendResult[] = { isdn /* 856… */; channel; status: 'SENT' | 'FAILED'; detail }`, mỗi số × tin một dòng, theo thứ tự hành động. Có từ 2 tin SMS trở lên thì `detail` mở đầu "Tin k/n · ". Lỗi một số/tin không làm hỏng cả yêu cầu (vẫn HTTP 200).
- **SMS gửi thật** qua đầu số đã chọn (`senderId`, so không phân biệt hoa thường với đầu số SMS đang bật, dùng được cho workspace). Gateway = cấu hình SOAP sendMT của đầu số (§11), cùng đường "Gửi tin thử" của đầu số; nguồn gửi là mã lưu ở đầu số, không phải chữ trong JSON chiến dịch. `SENT` = gateway nhận yêu cầu (`sendMTResult` ghi trong `detail`). `FAILED` kèm lý do: chưa chọn đầu số / chưa có nội dung; nội dung sau khi chèn link quá 459 ký tự; đầu số không có, đang tắt hoặc không dùng cho workspace; đầu số chưa có kết nối SOAP (SMPP / HTTP chưa gửi thử được); không giải mã được mật khẩu gateway; gateway lỗi / hết giờ.
- Link tracking (§16): **tạm làm** — `{{chữ}}` được thay bằng "chữ URL" (URL gốc, chưa qua trang chuyển hướng, chưa đếm click). Tin thật vì vậy dài hơn số ký tự wizard đếm.
- **WhatsApp gửi thật** (từ 2026-12-23, §30): tin template qua ADA của brand đã chọn (`senderId`). `FAILED` kèm lý do: chưa chọn brand / template / ngôn ngữ, template có header ảnh / video / tài liệu mà chưa có link, còn tham số trống, brand không dùng được, ADA từ chối (vd `errorCode=11201` template chưa có / đang duyệt). Có từ 2 tin WhatsApp trở lên thì `detail` mở đầu "Tin k/n · ".
- Email / USSD: `FAILED` "Chưa kết nối gateway … — gửi thử hiện chỉ hỗ trợ SMS".
- FE chờ tối đa 180 s (mỗi tin SMS gửi tuần tự, timeout gateway 15 s).

Mã lỗi mới: `TEST_WHITELIST_DUPLICATE` (409), `TEST_ISDN_NOT_ALLOWED` (400).

## 18. Thông báo trong ứng dụng (BE có từ 2026-12-18 — migration V16)

SRS UC-23, BR-23.1–23.4. Thông báo lưu bền trong `LADS_NOTIFICATION`, cô lập theo cặp (workspace, người nhận), đẩy tức thời qua SSE; không gửi email.

| Sự kiện chiến dịch | `type` | Người nhận | `params` |
|---|---|---|---|
| Gửi duyệt (→ PENDING_APPROVAL) | `CAMPAIGN_PENDING_APPROVAL` | thành viên ACTIVE của workspace (tài khoản ACTIVE) có `CAMPAIGN_APPROVE` theo ma trận, hoặc SUPER_ADMIN là thành viên | `code`, `name`, `actor` (người gửi) |
| Duyệt | `CAMPAIGN_APPROVED` | người tạo (tài khoản ACTIVE) | `code`, `name`, `actor`, `status` (trạng thái sau duyệt: `SCHEDULED` / `RUNNING`) |
| Từ chối | `CAMPAIGN_REJECTED` | người tạo | `code`, `name`, `actor`, `reason` |
| Job: tới giờ chạy (→ RUNNING) | `CAMPAIGN_STARTED` | người tạo | `code`, `name`, `actor = system` |
| Job: hết hạn (→ COMPLETED) | `CAMPAIGN_COMPLETED` | người tạo | `code`, `name`, `actor = system` |
| Bộ máy gửi tin: Đã chi chạm Ngân sách tối đa (→ COMPLETED, V34) | `CAMPAIGN_AUTO_STOPPED` | người tạo | `code`, `name`, `actor = system`, `reason` ("Tự dừng do chạm ngân sách tối đa: Đã chi x ₭, ngân sách tối đa y ₭") |

Mỗi người nhận chỉ có một thông báo cho một sự kiện (người tạo cũng là người duyệt không bị trùng — BR-23.2). Thông báo ghi sau khi giao dịch đổi trạng thái commit, trong giao dịch riêng: lỗi ghi thông báo chỉ log cảnh báo, không làm hỏng thao tác chiến dịch. BE chỉ lưu `type` + `params`; FE dịch tiêu đề / nội dung theo ngôn ngữ đang chọn.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/notifications?status=ALL\|UNREAD\|READ&page&size` | thành viên ACTIVE của workspace + `X-Workspace-Id` (SUPER_ADMIN mọi workspace) | `NotificationDto[]` của chính người gọi, mới nhất trước, có `metaData`. `status` sai → 400 `INVALID_PARAM` |
| GET `/notifications/unread-count` | như trên | `{ count }` |
| POST `/notifications/{id}/read` | như trên | → `NotificationDto`; đã đọc rồi thì giữ `readAt` cũ. Không phải của mình / khác workspace → 404 `NOT_FOUND` (`error.notFound.notification`) |
| POST `/notifications/read-all` | như trên | → `{ updated }` — mọi thông báo chưa đọc của người gọi trong workspace |
| GET `/notifications/stream` | đã đăng nhập (không cần `X-Workspace-Id`) | `text/event-stream`, header `X-Accel-Buffering: no`. Sự kiện `ready` khi mở, `notification` với `data = { workspaceId, kind: "NEW" \| "READ" }` khi số đếm của người dùng đổi (ở bất kỳ workspace nào), chú thích `:ping` mỗi 25 s. Kết nối đóng sau 30 phút; client nối lại |

```ts
NotificationDto = { id; type: NotificationType; campaignId: number | null; params: Record<string, string>; createdAt; readAt: string | null }
```

- Các thao tác đọc không ghi nhật ký hệ thống.
- SSE: `EventSource` không gửi được header `Authorization`, nên FE đọc luồng bằng `fetch`. Hết hạn token → 401 như mọi API; FE làm mới token rồi nối lại. Mỗi người dùng giữ tối đa 8 kết nối (tab), kết nối cũ nhất bị đóng. Danh sách kết nối nằm trong bộ nhớ một tiến trình BE: chạy nhiều instance BE thì cần chuyển sang kênh dùng chung (Redis / PostgreSQL `LISTEN/NOTIFY`); FE vẫn tải lại số đếm mỗi 60 s làm dự phòng.
- Chưa có: thông báo "Tự dừng" (chạm ngân sách / điều kiện dừng — cần engine đợt 3); thời hạn lưu (SRS không nói, chưa có job xoá).

## 19. Chi phí dự kiến và ngân sách (BE có từ 2026-12-18 — không đổi bảng)

SRS UniCampaign BR-06.4, BR-06.6, BR-06.16, BR-15.2. Chỉ BE tính; FE hỏi `/campaigns/cost-estimate` và hiển thị, không giữ công thức riêng.

```
chi phí = làm tròn( Σ nhóm không đối chứng [ số KH của nhóm × Σ hành động (đơn giá × số tin SMS × số kỳ lặp) + Σ hành động phí theo thời hạn ] )
```

- Bảng giá: bảng `LOCKED` hiện hành (§7). Không có → mọi đơn giá 0, chi phí 0, không chặn gì (BR-15.2); `priceQuoteId` / `priceQuoteName` = `null`.
- Số KH của nhóm = `targetCount` × `allocationPercent` / 100, không làm tròn. `targetCount` như §9 (TEST: min(tệp, `testLimit`)).
- Số tin SMS (chỉ `NOTIFICATION_SMS`) đếm trên văn bản hiển thị (§16: `{{text}}` tính là `text`): ≤ 160 ký tự = 1 tin, dài hơn = ⌈độ dài / 153⌉ (459 ký tự = 3 tin). Hành động khác = 1.
- Phí theo thời hạn của loại hành động: `timePricePercentage` = true → đơn giá × `timePrice` / 100, ngược lại = `timePrice`. **Tạm làm**: cộng một lần cho mỗi hành động trong nhóm, đúng câu chữ SRS; không nhân số KH, số kỳ hay `validityDays`. Chờ PO chốt (mâu thuẫn M7 trong `docs/tinh_nang_bo_sung.md`).
- Số kỳ lặp:
  - NOW / ONCE = 1.
  - RECURRING = số lần chạy của mọi khung (§15) trong `startAt`–`endAt` theo giờ Lào. Hai khung trùng giờ tính một lần, `maxRuns` áp cho từng khung, chặn trên 100 000.
  - EVENT, hoặc RECURRING chưa có `endAt` / chưa có khung → ước tính cho **1 kỳ** (`perCycle = true`). FE nhắc đặt Ngân sách tối đa.
- Làm tròn HALF_UP tới Kip.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| POST `/campaigns/cost-estimate` | `CAMPAIGN_CREATE` hoặc `CAMPAIGN_UPDATE` + `X-Workspace-Id` | Body `{ segmentId?, mode, testLimit?, type, actionGroups (≤ 10), schedule, startAt?, endAt? }` (cùng field với `CampaignInput`) → `CostEstimate`. Không lưu, không ghi nhật ký. Tệp không thuộc workspace → 404; chưa chọn tệp → `targetCount` 0. Thời gian sai định dạng coi như trống |

```ts
CostEstimate = { targetCount; runs; perCycle: boolean; priceQuoteId: number | null; priceQuoteName: string | null; total: number;
  groups: { groupId; name; allocationPercent; recipients; perRecipient; timeFee; cost;
            actions: { actionId; type: ActionType; unitPrice; smsParts; runs; lineCost; timeFee }[] }[] }
```

`total` là số nguyên Kip; các số tiền khác giữ 2 chữ số thập phân. `groups` chỉ có nhóm không đối chứng; `cost` = `recipients` × `perRecipient` + `timeFee`; `lineCost` = `unitPrice` × `smsParts` × `runs`.

- Lưu chiến dịch (POST / PUT, kể cả nháp): BE tính lại bằng cùng hàm và ghi cả `expectedCost` lẫn `budget.expected`. Giá trị `budget.expected` FE gửi lên bị bỏ qua.
- `budget.max` < 0 → 400 `VALIDATION_ERROR` `errors[{field: "budget.max"}]` (`error.validation.budgetMaxNegative`), kể cả khi lưu nháp.
- Gửi duyệt (`?submit=true` hoặc `/submit`): `budget.max` > 0 mà nhỏ hơn chi phí dự kiến → 400 `errors[{field: "budget.max"}]`, `error.validation.budgetMax` "Ngân sách tối đa (m ₭) phải lớn hơn hoặc bằng chi phí dự kiến (e ₭)" (BR-06.16). `max` trống hoặc 0 = không giới hạn. Lưu nháp không chặn.
- **Đã chi và tự dừng (V34, 2026-12-24, BR-06.16, mục 2.4.3):** mỗi tin bộ máy gửi tin (§23) đẩy tới gateway ghi `UNIT_PRICE` (đơn giá của loại hành động trong bảng giá LOCKED **lúc gửi**), `SMS_PARTS` (như chi phí dự kiến) và `COST` vào `LADS_CAMPAIGN_SEND`. `COST` = đơn giá × số tin SMS ghép khi gửi thành công; lỗi sau khi hết số lần gửi lại → 0 nếu bật Hoàn tài nguyên (`refundOnFailure`, mặc định bật), ngược lại tính đủ; đang gửi lại, bị bỏ qua, lỗi trước khi tới gateway → `NULL` (không phát sinh chi phí). Đã chi = `SUM(COST)`; `GET /campaigns/{id}/report` trả trong `totals.spent` (cả chiến dịch, không lọc theo khoảng ngày / kênh). **Trước mỗi tin**, chiến dịch có `budget.max` > 0 mà Đã chi ≥ `budget.max`, hoặc Đã chi + chi phí tin này > `budget.max` → chiến dịch **tự dừng**: RUNNING → COMPLETED (SRS không có trạng thái "Tự dừng"; quyết định 24/12/2026), lịch sử `AUTO_STOP` do `system` kèm số liệu, thông báo `CAMPAIGN_AUTO_STOPPED` (§18); tin đó và các tin còn chờ → SKIPPED. Đã chi vì vậy không bao giờ vượt ngân sách. Chưa tính phí theo thời hạn (chỉ áp cho quà viễn thông, bộ máy chưa cộng quà).

## 20. Phép trừ tệp (A − B) và chiến dịch loại trừ (BE có từ 2026-12-18 — migration V17)

Yêu cầu bổ sung mục 6 (`docs/tinh_nang_bo_sung.md`); SRS UniCampaign UC-06 trường 8, BR-06.11, UC-11, BR-11.4. V17 thêm `SUBTRACT` vào loại tệp, `SEGMENT` vào nguồn tệp, cột `LADS_SEGMENT.SUBTRACT_SOURCE` (JSONB) và `LADS_CAMPAIGN.EXCLUDE_CAMPAIGN_IDS` (JSONB, mặc định `[]`).

### Phép trừ tệp

Tệp mới (`type = SUBTRACT`, `source = SEGMENT`) gồm các thuê bao thuộc tệp gốc A nhưng không thuộc tệp loại trừ B nào. BE dựng nền như tệp QUERY (BUILDING → READY / FAILED). Danh sách được tính **một lần**: đổi, lưu trữ hay xoá A / B sau đó không làm tệp mới thay đổi.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| POST `/segments/subtract` | SEGMENT_MANAGE | Body `{ name, description?, baseSegmentId, excludeSegmentIds }` → `Segment` (BUILDING). Tên như §9 (≤ 120 ký tự, trùng → 409 `SEGMENT_NAME_DUPLICATE`). Nhật ký `CREATE` SEGMENT "Tạo tệp KH "…" (phép trừ tệp)" |
| POST `/segments/subtract/estimate` | SEGMENT_MANAGE | Body `{ baseSegmentId, excludeSegmentIds }` → `{ estimatedCount }`. Không lưu, không ghi nhật ký |
| POST `/segments/{id}/rebuild` | SEGMENT_MANAGE | Tệp SUBTRACT FAILED: dựng lại với cùng A, B; bỏ qua `conditions`. A, B được kiểm lại như khi tạo, tên A / B cập nhật theo tên hiện tại |

Kiểm tra, giống nhau ở tạo và ước tính:
- Thiếu A → 400 `VALIDATION_ERROR` `errors[{field: "baseSegmentId"}]`. Không có B → `excludeSegmentIds`. Hơn 20 tệp B sau khi bỏ id trùng → `excludeSegmentIds` (`error.validation.subtractExcludesMax`). A nằm trong B → `excludeSegmentIds` (`subtractSame`).
- A / B không tồn tại hoặc thuộc workspace khác → 404. Không ở trạng thái READY → 409 `SEGMENT_NOT_READY` (`error.SEGMENT_NOT_READY.source`, message nêu tên tệp).
- Tệp SUBTRACT dùng được làm A / B của phép trừ khác.

`Segment.subtract`, chỉ có ở tệp SUBTRACT: `{ baseId, baseName, excludes: { id, name }[] }`, tên ghi lúc tạo hoặc tạo lại. Tệp SUBTRACT có `conditions = []`, không có `importStats`.

### Chiến dịch loại trừ

Khách hàng đang nhận một trong các chiến dịch được chọn sẽ không nhận chiến dịch đang soạn (BR-06.11).

- `CampaignInput.excludeCampaignIds?: number[]`. Khi lưu (POST / PUT, kể cả nháp):
  - vắng hoặc `null` → giữ danh sách đã lưu; `[]` → xoá hết. Id trùng bị bỏ, giữ thứ tự.
  - Hơn 20 → 400 `errors[{field: "excludeCampaignIds"}]` (`excludeCampaignsMax`). Chứa chính chiến dịch → `excludeCampaignSelf`.
  - Id **mới** (chưa có trong danh sách đã lưu) phải là chiến dịch `RUNNING`, workspace nào cũng được. Không chạy hoặc không tồn tại → cùng một lỗi `excludeCampaignNotRunning` "Chiến dịch #id không ở trạng thái Đang chạy", để không lộ id nào có thật.
  - Id đã lưu được giữ dù chiến dịch đó đã kết thúc. Gửi duyệt và duyệt không kiểm lại.
- Nhân bản sao chép danh sách.
- `CampaignDetail.excludeCampaignIds: number[]` và `excludeCampaigns: CampaignRef[]`, cùng thứ tự. Chiến dịch đã chạy không xoá được, nên mọi id đã lưu đều có `CampaignRef`.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/campaigns/exclusion-candidates?query&excludeId` | `CAMPAIGN_CREATE` hoặc `CAMPAIGN_UPDATE` + `X-Workspace-Id` | Tối đa 20 chiến dịch `RUNNING` của **mọi workspace**, tìm theo tên hoặc mã (không phân biệt hoa thường), bỏ `excludeId` (chiến dịch đang sửa), bắt đầu gần nhất trước → `CampaignRef[]` |

```ts
CampaignRef = { id; code; name; status: CampaignStatus; startAt; endAt; workspaceCode; workspaceName }
```

FE: wizard bước 2 có khối "Chiến dịch loại trừ" (tìm, thêm, bỏ, đếm n/20; chiến dịch đã chọn mà nay không chạy hiện nhãn trạng thái); bước tổng quan, tab Thiết lập của chi tiết chiến dịch và khung duyệt liệt kê `mã · tên · workspace`, không gắn link vì chiến dịch có thể thuộc workspace khác.

**Tạm làm, chờ PO** (Q6.2, Q6.4 trong `docs/tinh_nang_bo_sung.md`): tối đa 20 chiến dịch loại trừ và 20 tệp B; giữ id đã lưu khi chiến dịch loại trừ kết thúc; chưa xét nhóm đối chứng của chiến dịch loại trừ.

**Khi gửi** (từ 2026-12-19, §23): ngay trước mỗi tin, bộ máy gửi đối chiếu thuê bao với tệp của những chiến dịch loại trừ còn `RUNNING` lúc đó; thuộc một tệp → tin `SKIPPED`, ghi mã chiến dịch loại trừ. Chưa có: hiện số bị loại trong báo cáo.

## 21. Danh mục Mục tiêu chuẩn và xuất Excel dashboard (BE có từ 2026-12-18 — migration V18)

Yêu cầu bổ sung mục 10, phần không cần BI (`docs/tinh_nang_bo_sung.md`); SRS UniCampaign UC-21 tab Chính sách gửi chung, UC-06 bước 10 / trường 15, UC-04 bước 7A / trường 15–16, BR-04.5, BR-04.6.

### Danh mục Mục tiêu chuẩn

V18 thêm bảng `LADS_GOAL_CATEGORY` (một danh mục chung toàn hệ thống) và 4 mục mặc định: `REACTIVATION` Kích hoạt lại, `PACKAGE_UPGRADE` Nâng cấp gói, `APP_NEW_USER` Người dùng app mới, `REVENUE_ARPU` Tăng doanh thu/ARPU. SUPER_ADMIN thêm, sửa, bật / tắt; **không xoá**.

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/goal-categories` | SUPER_ADMIN | `GoalCategory[]`, cả mục đang tắt, theo thứ tự tạo |
| GET `/settings/goal-categories/available` | `CAMPAIGN_CREATE` hoặc `CAMPAIGN_UPDATE` + `X-Workspace-Id` | Mục đang bật `{ id, code, name, description }[]` cho wizard bước 5 |
| POST `/settings/goal-categories` | SUPER_ADMIN | Body `{ code, name, description?, enabled? }` (`enabled` vắng = bật). Nhật ký `CREATE` GOAL_CATEGORY |
| PUT `/settings/goal-categories/{id}` | SUPER_ADMIN | Body `{ name, description?, enabled? }` (`enabled` vắng = giữ nguyên; `code` bị bỏ qua). Nhật ký `UPDATE` GOAL_CATEGORY "… (bật)/(tắt)" |

```ts
GoalCategory = { id; code; name; description: string | null; enabled; createdAt; createdBy; updatedAt; updatedBy }
```

- `code`: BE viết hoa rồi kiểm `^[A-Z][A-Z0-9_]{0,31}$`, sai → 400 `errors[{field: "code"}]`. Không đổi được sau khi tạo: engine / BI đợt 3 nhận biết mục tiêu theo mã (BR-04.5 "chiến dịch gắn mục tiêu Nâng cấp gói").
- `name`: bắt buộc, ≤ 100 ký tự, lưu đúng như SA nhập (một chuỗi, không dịch theo ngôn ngữ). Trống / quá dài → 400 field `name`.
- Trùng mã, hoặc trùng tên không phân biệt hoa thường → 409 `GOAL_CATEGORY_DUPLICATE` (key `.code` / `.name`). Id không có → 404.

Chiến dịch: `CampaignGoal.categoryId?: number | null`, lưu trong JSON `goal` (không thêm cột).
- Khi lưu (POST / PUT, kể cả nháp), id **khác** bản đã lưu phải là mục đang bật; không có hoặc đã tắt → 400 `errors[{field: "goal.categoryId"}]` (`error.validation.goalCategory`). Id đã lưu được giữ dù mục đó bị tắt sau này. `null` = bỏ chọn. Nhân bản sao chép.
- `CampaignDetail.goalCategory: { id, code, name, enabled } | null` (BE tra; `enabled = false` khi mục đã tắt).

FE: thẻ "Danh mục Mục tiêu chuẩn" dưới whitelist bắn thử ở tab Chính sách gửi chung của `/admin/sending`; wizard bước 5 có ô "Mục tiêu chuẩn" (tuỳ chọn; mục đã lưu mà nay đã tắt vẫn hiện kèm "(đã tắt)"); bước tổng quan, tab Thiết lập của chi tiết chiến dịch và khung duyệt hiện tên mục tiêu.

### Xuất Excel dashboard workspace

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| GET `/dashboard/export?from&to` | REPORT_VIEW + `X-Workspace-Id` | File `.xlsx` (không bọc envelope), `Content-Disposition: attachment; filename="dashboard-<MÃ WS>-<from>_<to>.xlsx"`. Khoảng ngày như §9 (tối đa 90 ngày); lỗi trả envelope JSON. Nhật ký `EXPORT` DASHBOARD, có `workspaceId` |

5 sheet, tên sheet và tiêu đề cột theo `Accept-Language` (vi / en / lo):
1. **Tổng quan KPI**: workspace, kỳ báo cáo, kỳ so sánh (N ngày liền trước `from`), thời điểm xuất, ghi chú; bảng Chỉ số / Kỳ này / Kỳ so sánh / Thay đổi (%). 4 KPI vận hành lấy đúng như `/dashboard/summary`; chỉ tiêu kinh doanh (doanh thu / ARPU tăng thêm, kích hoạt lại, nâng cấp gói, người dùng app mới, đã chi, lợi nhuận gộp) = 0, ROI để trống.
2. **Xu hướng theo ngày**: như `/dashboard/trend`.
3. **Hiệu quả theo kênh**: như `/dashboard/channels`.
4. **Top 5 chiến dịch ROI**: hai bảng "hiệu quả nhất" / "kém nhất" (Hạng, Mã, Tên, Chế độ, Nhóm, Mục tiêu chuẩn, Đã chi, Lợi nhuận gộp, ROI). Hiện chỉ có dòng tiêu đề vì chưa chiến dịch nào có chi phí thực tế.
5. **Hiệu quả theo Nhóm & Mục tiêu**: hai bảng, theo nhóm chiến dịch và theo mục tiêu chuẩn ("(Không có nhóm)", "(Chưa chọn mục tiêu)"). Số chiến dịch và KH mục tiêu (`targetCount`) đếm thật trên các chiến dịch **có lúc Đang chạy trong kỳ** (dựng từ lịch sử như §10); đã chi / chuyển đổi / doanh thu / lợi nhuận = 0, tỷ lệ chuyển đổi và ROI để trống.

FE: nút "Xuất Excel" cạnh bộ chọn khoảng thời gian ở `/dashboard`, xuất đúng khoảng đang lọc; lỗi báo qua `notifyFail`.

**Tạm làm, chờ PO** (Q10.6–Q10.8 trong `docs/tinh_nang_bo_sung.md`): tên mục tiêu một chuỗi, không dịch; mục tiêu chuẩn không bắt buộc; chiến dịch tính vào sheet Nhóm & Mục tiêu = có lúc Đang chạy trong kỳ.

**Chưa có, cần nguồn chi phí / BI**: số tin SMS đã gửi và KH đã tiếp cận đã lấy từ bộ máy gửi tin (§23), còn chỉ tiêu kinh doanh (BR-04.5), chi phí thực tế, ROI và xếp hạng Top 5; các khối trường 12–15 trên màn Dashboard.

## 22. Dữ liệu thuê bao — ảnh chụp theo ngày (BE có từ 2026-12-18 — migration V20)

Báo cáo thuê bao hằng ngày của OCS (`all_report_stl_new`, mỗi dòng một cặp `day` + `isdn`) được nạp vào `LADS_SUBSCRIBER_SNAPSHOT` và thay `LADS_SUBSCRIBER_PROFILE` làm dữ liệu của tệp QUERY (§9) và điều kiện hành trình (§14).

- **Bảng**: `PARTITION BY LIST (DAY)`, khoá `(DAY, ISDN)`, 272 cột của nguồn trừ 14 cột định danh cá nhân (tên, địa chỉ, ngày sinh, IMSI, IMEI, serial, cust_id, email, liên hệ, fax, giấy tờ tuỳ thân) — các cột này không bao giờ được lưu. ISDN lưu dạng `856…` (nguồn 10 số `20…`); cờ 0/1 (kể cả `"0.0"`/`"1.0"`) thành boolean; `act_status` là mã 2 ký tự (`00`–`03`), giữ dạng chuỗi.
- **Ngày đang dùng** = ngày mới nhất trong sổ đăng ký `LADS_SUBSCRIBER_SNAPSHOT_DAY`. Một ngày chỉ vào sổ khi đã nạp xong (cùng transaction với dữ liệu), nên tệp không bao giờ đọc ngày nạp dở. Nạp lại một ngày = xoá và nạp lại toàn bộ ngày đó.
- **Giữ lại**: `UNICAMPAIGN_SUBSCRIBER_RETENTION_DAYS` ngày gần nhất (mặc định 7, tối thiểu 1); ngày cũ hơn bị gỡ sau mỗi lần nạp (lỗi gỡ chỉ ghi log).
- **Hai đường nạp**: tiến trình đồng bộ đích `lads_subscriber_snapshot` + `DAY_PARTITION` (§12), hoặc SUPER_ADMIN tải file (dưới).

| Endpoint | Mô tả | Quyền |
|---|---|---|
| GET `/admin/subscriber-data` | `{retentionDays, latestDay, days: [{day, rowCount, skippedRows, source: 'SYNC' \| 'UPLOAD', sourceRef, loadedAt, loadedBy}]}`, mới nhất trước. `sourceRef` = tên tiến trình hoặc tên file | SUPER_ADMIN |
| POST `/admin/subscriber-data/import` | **multipart** `file` (`.csv` / `.csv.gz`, UTF-8 nghiêm ngặt, ≤ 10MB — nén gzip cho file lớn) + `day?` (`yyyy-MM-dd`, chỉ cần khi file không có cột `day`). Dòng đầu là tên cột như nguồn (nhận tiền tố `bảng.`), bắt buộc `isdn`; dấu phân cách tự nhận (`,` `;` hoặc tab, hoà thì lấy `,`). Trả `{fileName, days: [{day, rows, skipped}], rows, skipped, ignoredColumns, pruned}`: `ignoredColumns` = cột file không có trong bảng (vd cột định danh), `pruned` = ngày cũ đã gỡ. ISDN sai / trùng bị bỏ và đếm vào `skipped`. Nhật ký `IMPORT` / `SUBSCRIBER_SNAPSHOT` | SUPER_ADMIN |
| GET `/segments/subscriber-snapshot` | `{day, rowCount}` của ngày đang dùng (`null` khi chưa có) — cho hộp thoại tạo tệp | SEGMENT_VIEW hoặc SEGMENT_MANAGE, cần `X-Workspace-Id` |

Lỗi tải file — 400 `INVALID_PARAM`, **không ghi gì** (cả file một transaction), `message` nêu số dòng của file và tên cột khi có: `snapshotFileType` (đuôi khác `.csv` / `.csv.gz`), `snapshotEmpty`, `snapshotEncoding` (không phải UTF-8), `snapshotRead`, `snapshotNoDay` (không có cột `day` và không gửi `day`), `snapshotNoValidRow` (không dòng nào có ISDN hợp lệ), `snapshotRow` (thiếu cột `isdn`, số ô lệch dòng tiêu đề, giá trị không đổi được sang kiểu cột, ngày sai…). Quá 10MB → 400 `INVALID_PARAM` (`error.INVALID_PARAM.fileTooLarge`).

**Thuộc tính tệp QUERY** (`/segment-attributes`): 67 trường trong 8 nhóm `group` = `PROFILE | LOCATION | PACKAGE | USAGE | RECHARGE | BALANCE | DEVICE | SERVICE` (nhóm `EVENT` chỉ có ở `?scope=JOURNEY`). Không còn danh sách giá trị cố định: thuộc tính `listed` lấy `options` từ bảng `LADS_SUBSCRIBER_SNAPSHOT_VALUE` (200 giá trị nhiều thuê bao nhất của ngày mới nhất); giá trị đã lưu không còn trong danh sách vẫn hợp lệ. Thuộc tính `DATE` so sánh `cột::date`, giá trị `yyyy-MM-dd` (sai định dạng → 400 `conditions[i].value`). `isdn` (số thuê bao, nhóm `PROFILE`, kiểu `STRING`): mỗi giá trị được chuẩn hoá về `856…` như import file (`020 5555 1234`, `2055551234`, `+856…`); không phải số thuê bao → 400 `conditions[i].value`. Trường cũ không còn (`device_type`, `is_smartphone`, `province`, `package`, `g_volume_gb`…) → 400 khi tạo / ước tính / dựng lại tệp; tệp READY đã dựng không bị ảnh hưởng.

Nghĩa và nhãn các trường theo bảng định nghĩa Datalake của Unitel: xem `docs/datalake_mapping.md` §1. Ngày 18/12/2026 có ba thay đổi:
- Thêm 18 trường có định nghĩa: `status`, `t_prom_charge`, `g_org_charge`, `g_tot_charge`, 11 trường `bal_*`, `model`, `laostv_volumeup`, `laostv_volumedown`.
- **V21** đổi cột `STATUS` từ `INTEGER` sang `VARCHAR(16)`, vì Datalake khai báo string.
- `GET /segments/{id}/members` trả `attributes` theo đúng tên trường (`province_code_active`, `real_package_data`, `g_volume`) thay cho `province` / `package` / `g_volume_gb`.

Chưa đưa vào lọc: `special_package` (danh sách gói cách nhau bằng dấu phẩy, cần phép "chứa") và `device_type` (trường dự phòng, nguồn để trống).

**Tạm làm, chờ PO**: số ngày giữ lại mặc định là 7. Các điểm sau cần PO xác nhận, danh sách câu hỏi ở `docs/datalake_mapping.md` §4:
- nhãn của các trường chưa có trong bảng định nghĩa Datalake (`is_15c3d`, `num_register_day`, `v_duration`…);
- đơn vị lưu lượng và số dư (`g_volume`, `laostv_*`, `bal_*`);
- nghĩa của `infras_data_4g/5g`: Datalake ghi string "hạ tầng", còn dữ liệu là số.

## 23. Bộ máy gửi tin chiến dịch — bản đầu, chỉ SMS (BE có từ 2026-12-19 — migration V22)

Không có endpoint mới. Mỗi tin là một dòng `LADS_CAMPAIGN_SEND` (chiến dịch × hành động × thuê bao, duy nhất), trạng thái `PENDING → SENDING → SENT | FAILED | SKIPPED`; báo cáo chiến dịch (§10), dashboard và `sentToday` của đầu số (§11) đọc từ bảng này. Gửi qua `sendMT` của đầu số SOAP, cùng đường với bắn thử (§17).

**Chế độ** — biến môi trường `UNICAMPAIGN_DISPATCH_MODE`:

| Giá trị | Ý nghĩa |
|---|---|
| `WHITELIST` (mặc định) | Chỉ gửi tới số đang bật trong whitelist bắn thử (§17). Số khác → `SKIPPED` ("Chưa bật gửi cho mọi thuê bao — hiện chỉ gửi tới số trong whitelist bắn thử"). `SKIPPED` là trạng thái cuối: đổi sang `ALL` sau đó không gửi lại các tin này |
| `ALL` | Gửi mọi thuê bao của tệp |
| `OFF` | Không lập danh sách, không gửi |

Giá trị sai → `WHITELIST` kèm cảnh báo trong log.

**Lập danh sách gửi** — job nền một luồng, mỗi 5 giây. Chiến dịch `STATIC` đang `RUNNING` chưa lập (`LADS_CAMPAIGN.SEND_PLANNED_AT` null) được lập **một lần**:
- Thuê bao = thành viên tệp (`LADS_SEGMENT_MEMBER`) lúc lập. Chiến dịch Thử nghiệm lấy mẫu ngẫu nhiên `testLimit` số: xếp theo `md5(isdn:mau:campaignId)` rồi lấy `testLimit` số đầu — ngẫu nhiên nhưng cố định theo chiến dịch, nên mọi hành động và phần ước tính lần gửi tiếp theo ra cùng tập khách; chiến dịch khác (kể cả bản nhân bản) ra mẫu khác. Thuê bao vào tệp sau lúc lập không nhận tin.
- Chia nhóm theo `allocationPercent` cộng dồn; thuê bao rơi vào nhóm nào cố định theo `md5(isdn:campaignId)`. Nhóm đối chứng không nhận tin.
- Mỗi hành động SMS của nhóm một tin. Hạn gửi = lúc lập + `delayMinutes`; nhóm tuần tự cộng dồn các bước trước, nhóm song song tính riêng từng bước. Hành động khác SMS chưa tạo tin.

**Gửi** — chỉ tin tới hạn của chiến dịch đang `RUNNING`: tạm dừng thì tin chờ; chiến dịch COMPLETED / CANCELLED thì tin chờ thành `SKIPPED`. Mỗi tin kiểm theo thứ tự:
1. Hành động không còn trong chiến dịch → `SKIPPED`.
2. Thiếu đầu số / nội dung, nội dung quá 459 ký tự → `FAILED`.
3. Chế độ `WHITELIST` và số không trong whitelist → `SKIPPED`.
4. Thuộc tệp của chiến dịch loại trừ còn `RUNNING` (§20) → `SKIPPED`, ghi mã chiến dịch đó.
5. Đầu số không dùng được (tắt, không cho workspace, không có gateway SOAP) → `FAILED`.
6. Đang trong khung giờ không gửi của chiến dịch (`schedule.silentHours`) hoặc của đầu số (đầu số không đặt thì theo cấu hình chung) → dời tới hết khung, giờ Lào, qua nửa đêm được.
7. Đầu số đã đủ `dailyLimit` tin SENT từ 00:00 giờ Lào → dời sang 00:00 hôm sau.
8. Giữ TPS từng đầu số: `GW_TPS` của đầu số, không đặt thì `unicampaign.dispatch.default-tps` (10).
9. Gửi: `sendMTResult = 0` → `SENT`. Khác 0 → `FAILED`, không gửi lại (chưa rõ nghĩa mã). Từ chối kết nối / sai địa chỉ (chắc chắn chưa tới gateway) → gửi lại sau `retryIntervalMinutes`, tối đa `retryMaxAttempts` lần (của đầu số, không đặt thì chung). Lỗi khác (hết thời gian chờ, xác thực…) → `FAILED`, không gửi lại để khách không nhận hai lần.

Nội dung: `{{chữ}}` thành "chữ URL" như bắn thử. BE khởi động lại thì tin còn `SENDING` → `FAILED` (không biết gateway đã nhận chưa). Log `[DISPATCH]` che giữa số thuê bao.

**Số liệu**:
- `/campaigns/{id}/report`: `totals.sent` / `totals.failed` = số tin `SENT` / `FAILED` của chiến dịch (mọi lúc); `timeseries[].sent` = tin `SENT` mỗi ngày; `groups[].sentRate` = số thuê bao nhận ≥ 1 tin `SENT` của nhóm ÷ target nhóm (tối đa 1); `channels` = một dòng cho mỗi kênh đã có tin `SENT` / `FAILED` (`sent`, `failed` của kênh đó; `?channel=` chỉ giữ dòng của kênh đã chọn). Tỷ lệ gửi thành công (tổng và theo kênh) = `sent` ÷ (`sent` + `failed`), không dùng `delivered`. `delivered` (từ V31) = tin `SENT` mà webhook ADA báo `DELIVERED` / `READ` — hiện chỉ WhatsApp, SMS chưa có DLR (§30). `opens`, `clicks`, `conversions`, `spent` = 0.
- Dashboard (§10): `summary.reachedCustomers`, `trend[].sent`, `channels` SMS `sent`; Excel dashboard (§21) dùng cùng số.
- `/settings/sender-numbers` `sentToday` (§11).

**Tạm làm, chờ PO** (P10 trong `docs/tinh_nang_bo_sung.md`):
- lịch Theo chu kỳ chỉ gửi một lần cho mỗi thuê bao × hành động (chưa chạy từng khung, chưa đếm `maxRuns`);
- WhatsApp gửi qua ADA từ 2026-12-23 (§30); chưa xử lý: Email / USSD, quà viễn thông qua CGGW, chiến dịch theo sự kiện, điều kiện gửi theo hành trình (§14), mục tiêu và dừng khi đạt mục tiêu, chi phí thực tế và ngân sách, báo nhận (DLR);
- TPS mặc định, cách xử lý mã `sendMTResult` khác 0 và lỗi hết thời gian chờ.

## 24. Kết nối ví U-Money (BE có từ 2026-12-21 — migration V24)

U-Money là ví điện tử của Unitel, gọi qua REST, xác thực OAuth2 `grant_type=password`. Một cấu hình cho cả hệ thống, bảng `LADS_UMONEY_GATEWAY` (đúng 1 dòng ID = 1, chưa có dòng = chưa cấu hình). Lưu cấu hình, kiểm tra kết nối (lấy token, không chuyển tiền) và cộng thử tiền vào ví (`creditAccount`, tiền thật, từ 2026-12-22 theo `UMoney_CreditAccount_Guide.docx` v1.0 ngày 04/12/2026). Hành động chiến dịch "Cộng tiền U-Money" chưa gọi U-Money: cần PO chốt (SRS BR-06.14, Mục 6 dòng 5).

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/umoney-gateway` | SUPER_ADMIN | `UMoneyGatewayDto`; `configured = false` khi chưa lưu lần nào (các trường còn lại là mặc định) |
| PUT `/settings/umoney-gateway` | SUPER_ADMIN | `UMoneyGatewayRequest` → `UMoneyGatewayDto`; audit `UPDATE` / `UMONEY_GATEWAY` |
| POST `/settings/umoney-gateway/test-connection` | SUPER_ADMIN | lấy token theo cấu hình **đã lưu** → `TestResultDto` (như §11), lưu vào `lastTest`; chưa cấu hình → 400 `VALIDATION_ERROR` field `baseUrl` (`umoneyNotConfigured`); audit `TEST` |
| POST `/settings/umoney-gateway/test-credit` | SUPER_ADMIN | **tiền thật**: `TestCreditRequest` → `TestCreditDto` theo cấu hình **đã lưu** (bật hay tắt đều được); không lưu kết quả vào cấu hình; audit `TEST` / `UMONEY_GATEWAY`, summary kèm số, số tiền, `status`, `merchantTransId`, `transId` |

```ts
UMoneyGatewayDto = { configured: boolean; baseUrl; tokenPath /* mặc định '/ewallet/token' */; creditPath /* mặc định '/api/v1.0/partner/creditAccount' */;
                     clientId; hasClientSecret: boolean; username; hasPassword: boolean /* không bao giờ trả bí mật */; merchantService;
                     connectTimeoutSeconds; readTimeoutSeconds; enabled: boolean; lastTest: TestResultDto | null; updatedAt; updatedBy }
UMoneyGatewayRequest = { baseUrl; tokenPath /* rỗng = mặc định */; creditPath /* rỗng = mặc định */; clientId;
                         clientSecret /* rỗng = giữ; lần đầu bắt buộc */; username; password /* rỗng = giữ; lần đầu bắt buộc */;
                         merchantService; connectTimeoutSeconds /* null = 10 */; readTimeoutSeconds /* null = 10 */; enabled: boolean }
TestCreditRequest = { phoneNumber /* mọi dạng IsdnNormalizer nhận, phải có trong whitelist bắn thử đang bật */;
                      amount: number /* Kip, 1–100000 */; content /* bắt buộc, ≤ 200, hiện cho khách */ }
TestCreditDto = { status: 'SUCCESS' | 'FAILED' | 'UNKNOWN'; httpStatus: number | null; responseCode; message; transId; transDate /* nguyên văn U-Money, null khi không có */;
                  detail; latencyMs; phoneNumber /* đã chuẩn hoá 856… */; amount; merchantService; merchantTransId /* UUID mới mỗi lần; của lần gọi cuối */;
                  merchantTransDate /* yyyyMMddHHmmss giờ Lào */; at;
                  firstAttempt: CreditAttempt | null /* lần đầu bị U-Money từ chối khi đã gửi lại; null = không gửi lại */ }
CreditAttempt = { merchantTransId; merchantTransDate; httpStatus: number | null; responseCode; message; detail }
```

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`): `baseUrl` http/https ≤ 1000 (bỏ `/` ở cuối); `tokenPath` / `creditPath` bắt đầu bằng `/`, ASCII in được, không khoảng trắng, ≤ 200 (key `umoneyPath`); `clientId` / `username` ≤ 128, `merchantService` ≤ 64 — bắt buộc, chỉ ASCII in được; `clientId` không chứa `:`; client secret / mật khẩu ≤ 256, không ký tự điều khiển; timeout 1–120 giây. Đổi `baseUrl` / `tokenPath` / `clientId` / `username` / một bí mật → xoá `lastTest`; đổi `creditPath` / `merchantService` / timeout / bật-tắt thì giữ.

Request lấy token (theo cấu hình mẫu của hệ thống Unitel khác, khối `u-money.auth` / `u-money.param`): `POST <baseUrl><tokenPath>`, `Authorization: Basic base64(clientId:clientSecret)`, `Content-Type: application/x-www-form-urlencoded`, thân `grant_type=password&username=…&password=…`.

Phản hồi: `OK` khi HTTP 200 có `access_token` (tìm cả trong đối tượng lồng; `detail` kèm `token_type` / `expires_in`, không bao giờ kèm token). 401 / 403, hoặc mã lỗi OAuth2 `invalid_client` / `invalid_grant` / `unauthorized_client` / `unauthorized` / `access_denied` → `AUTH_FAILED`; 200 không có token hoặc không phải JSON → `PROTOCOL_ERROR`; HTTP khác → `REJECTED`. `detail` lấy `error` / `error_description` / `message` / `description` của phản hồi.

Không lưu `merchant-service` ở cấp gốc, `request-otp` và các tham số pool kết nối của cấu hình mẫu: UniCampaign chỉ cộng tiền khuyến mại, chưa rõ hai giá trị đầu dùng cho luồng nào.

Cộng thử (`creditAccount`): lấy token như trên (không cache), rồi `POST <baseUrl><creditPath>`, `Authorization: Bearer <access_token>`, `Content-Type: application/json`, `Accept-Language: lo` khi người dùng chọn tiếng Lào, còn lại `en`. Thân `{ phoneNumber, merchantService, amount, merchantTransId, merchantTransDate, content }`; U-Money trừ ví merchant `merchantService`, cộng ví thuê bao. Kết quả:
- `SUCCESS`: HTTP 2xx và `responseCode` là `00`, `0` hoặc `00000` (tài liệu chưa chốt mã chuẩn).
- `FAILED`, chắc chắn chưa cộng: không lấy được token, không kết nối được, U-Money trả `responseCode` khác, hoặc HTTP 4xx không có `responseCode`.
- `UNKNOWN`, đã gửi nhưng không rõ kết quả: hết thời gian chờ phản hồi, đứt kết nối, HTTP 2xx / 5xx không có `responseCode`, hoặc phản hồi không phải JSON. Phải đối soát với U-Money bằng `merchantTransId` trước khi thử lại, vì lần thử lại dùng mã mới.
- U-Money từ chối rõ ràng bằng HTTP 401, `responseCode` `99998`, hoặc `message` chứa "Invalid access token": chưa cộng tiền. Lấy token mới và gửi lại đúng 1 lần với **`merchantTransId` mới** (cùng số, số tiền, `merchantService`, nội dung; `merchantTransDate` lúc gửi lại). Lý do: U-Money lưu cả mã của lần bị từ chối, gửi lại mã cũ nhận `10130 Transaction Id duplicate`. `99998` không chỉ là token hết hạn: trên môi trường thật (23/12/2026) U-Money trả `99998 service config not found` ở lần cộng đầu tiên vào một số, các lần sau vào cùng số đều `00000`. Kết quả: `status` / `responseCode` / `transId` của lần gửi lại, `merchantTransId` của lần gửi lại, `firstAttempt` là lần bị từ chối, `detail` = "Lần 1 bị từ chối (…) → gửi lại với merchantTransId mới: …". Lần gửi lại vẫn bị từ chối thì dừng, không gọi lần thứ ba.

Kiểm tra cộng thử (400 `VALIDATION_ERROR`): `phoneNumber` sai định dạng → key `isdn`, ngoài whitelist → `umoneyNotWhitelisted`; `amount` thiếu hoặc ngoài 1–100.000 → `required` / `range`; `content` trống / > 200 → `required` / `maxLength`; chưa cấu hình → `umoneyNotConfigured`.

Mã lỗi mới: không (dùng `VALIDATION_ERROR`, key `error.validation.umoneyNotConfigured` / `umoneyPath` / `umoneyNotWhitelisted`). Audit mới: entity `UMONEY_GATEWAY`.

## 25. Nhóm chiến dịch & chuỗi chiến dịch kế thừa (BE có từ 2026-12-21 — migration V23)

Đặc tả "Nhóm chiến dịch & Chuỗi chiến dịch kế thừa (trigger tự động)" (21/12/2026). Phần (A) nhóm chiến dịch làm đủ. Phần (B) chuỗi chỉ làm phần **thiết kế**: cấu trúc chuỗi, wizard kế thừa, lịch tương đối, gói duyệt chuỗi, quy tắc khoá, thao tác chuỗi ở gốc, nhãn "Cần sửa" (P-09). Bộ máy chạy chuỗi (chốt tệp từ kết quả nguồn lúc chạy, kích hoạt theo kỳ) chưa làm — P11 trong `docs/tinh_nang_bo_sung.md`.

### 25.1 Nhóm chiến dịch

Bảng `LADS_CAMPAIGN_GROUP` thêm `DESCRIPTION` (≤ 500), `STATUS` `ACTIVE | DELETED` (xoá mềm), `NAME_NORMALIZED` (trim, chữ thường, bỏ dấu tiếng Việt). Tên duy nhất giữa các nhóm ACTIVE của workspace theo tên đã chuẩn hoá ("Tết" = "tet"). Chiến dịch thêm `NAME_FOLD` để tìm tên không phân biệt hoa thường / dấu.

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/campaign-groups` | CAMPAIGN_VIEW | phân trang `CampaignGroupDto`; `query` tìm theo tên (không dấu); `sort` = `createdAt` (mặc định) \| `name`, `dir` = `desc` (mặc định) \| `asc` |
| GET `/campaign-groups/options` | CAMPAIGN_VIEW | `GroupOptionDto[]` (`{id, name}`), mới tạo trước, `query`, `limit` ≤ 200 (mặc định 50) — bộ lọc và trường Nhóm ở wizard |
| POST `/campaign-groups` | CAMPAIGN_CREATE | `{name, description}` → `CampaignGroupDto`; tên trống / > 255, mô tả > 500 → 400; trùng → 409 `GROUP_NAME_DUPLICATE`; audit `CREATE` / `CAMPAIGN_GROUP` |
| GET `/campaign-groups/{id}` | CAMPAIGN_VIEW | không có / đã xoá → 404 |
| PUT `/campaign-groups/{id}` | CAMPAIGN_UPDATE | sửa tên / mô tả, lỗi như tạo; audit `UPDATE` |
| DELETE `/campaign-groups/{id}` | CAMPAIGN_DELETE | `GroupDeleteResultDto {id, name, ungrouped}`: mọi chiến dịch về "Không thuộc nhóm", không xoá chiến dịch. Còn chuỗi chưa kết thúc → 409 `GROUP_HAS_ACTIVE_CHAIN` (P-07); audit `DELETE` |
| GET `/campaign-groups/{id}/tree` | CAMPAIGN_VIEW | `GroupTreeDto` (25.3); `page`, `size`, `query` |
| GET `/campaign-groups/{id}/candidates` | CAMPAIGN_UPDATE | phân trang `CampaignSummaryDto`: chiến dịch độc lập chưa thuộc nhóm nào, mọi trạng thái; `query`, `status` lặp lại được |
| POST `/campaign-groups/{id}/campaigns` | CAMPAIGN_UPDATE | `{campaignIds}` (1..100) → `{requested, added, skipped}`; bỏ qua chiến dịch đã thuộc nhóm khác, thuộc chuỗi, không còn, hoặc không do mình tạo (Thành viên); audit `ADD_TO_GROUP` |
| DELETE `/campaign-groups/{id}/campaigns/{campaignId}` | CAMPAIGN_UPDATE | gỡ chiến dịch độc lập khỏi nhóm → `CampaignSummaryDto`; không thuộc nhóm → 409 `CONFLICT`; thuộc chuỗi → 409 `CHAIN_LOCKED` (`.groupRemove`); Thành viên gỡ chiến dịch của người khác → 403; audit `REMOVE_FROM_GROUP` |

```ts
CampaignGroupDto = { id; name; description: string | null; campaignCount; runningCount;
                     statusCounts: Partial<Record<CampaignStatus, number>>; hasActiveChain: boolean /* true → không xoá được */;
                     createdAt; createdBy; updatedAt: string | null }
```

`GET /campaigns` thêm: `status` chọn nhiều (lặp lại hoặc `A,B`), `groupId`, `ungrouped=true` (chỉ chiến dịch chưa thuộc nhóm), `sort` = `createdAt` \| `startAt` \| `endAt`, `dir`; `query` tìm tên không dấu hoặc mã. Chiến dịch tạo với `groupId` của nhóm đã xoá → 404 (`error.notFound.campaignGroupCreate`).

### 25.2 Chuỗi kế thừa — mô hình

Chiến dịch kế thừa trỏ về chiến dịch **nguồn** (`PARENT_CAMPAIGN_ID`) và **gốc** của chuỗi (`ROOT_CAMPAIGN_ID`; gốc trỏ về chính nó, chiến dịch độc lập để `NULL`). Cột mới ở `LADS_CAMPAIGN`: `INHERIT_TYPE`, `CHAIN_CONTROL` (chỉ ở gốc), `APPROVAL_PACKAGE_ID`, `NEEDS_REVIEW` + `NEEDS_REVIEW_REASONS` (JSONB), `PACKAGE_UPDATED`. Mọi DTO chiến dịch có:

```ts
chain: null /* độc lập */ | {
  role: 'ROOT' | 'INHERITED'; rootId; parentId: number | null; inheritType: InheritType | null;
  phase: 'EDITABLE' /* gốc Nháp / Bị từ chối */ | 'PENDING' /* chờ duyệt */ | 'ACTIVE' /* đã duyệt, còn chiến dịch chưa xong */ | 'FINISHED';
  childCount /* kế thừa trực tiếp */; chainSize /* cả chuỗi, kể cả gốc */; control: 'NORMAL' | 'PAUSED' | 'STOPPED' /* đọc từ gốc */;
  approvalPackageId: string | null; needsReview: boolean; needsReviewReasons: NeedsReviewReason[]; packageUpdated: boolean }
InheritType = 'NOT_CONVERTED' /* chưa đạt mục tiêu */ | 'CONVERTED' /* đạt mục tiêu */ | 'FAILED_DELIVERY' /* gửi WhatsApp lỗi */
NeedsReviewReason = 'SOURCE_NO_WHATSAPP' | 'SCHEDULE_TOO_EARLY' | 'SCHEDULE_AFTER_NEXT_ROOT' | 'SCHEDULE_AFTER_ROOT_END' | 'SCHEDULE_KIND_MISMATCH' | 'SCHEDULE_NO_DAY'
```

Chi tiết chiến dịch thêm `parentCampaignId`, `inheritType` (ghi được) và `parentCampaign`, `rootCampaign` (`{id, code, name, mode, status}`, chỉ đọc).

**Tạo chiến dịch kế thừa** = POST `/campaigns` với `groupId` + `parentCampaignId` + `inheritType`. BE ép: `type = STATIC`, `segmentId = null` (tệp chốt lúc chạy), `startAt = null`, `endAt` = ngày kết thúc của gốc, mục tiêu (`mode`, `categoryId`, `conditions`, `description`) lấy theo gốc — chỉ `attributionWindowDays`, `maxNoResponse`, `stopOnGoal` cấu hình riêng. `mode` tự chọn (TEST cần `testLimit`, áp cho từng lần chạy). Đã là kế thừa thì luôn là kế thừa; chiến dịch độc lập / gốc không đổi sang kế thừa khi sửa (BE bỏ qua `parentCampaignId`).

Nguồn hợp lệ (`GET /campaigns/chain-sources?groupId=&excludeId=`, CAMPAIGN_CREATE hoặc CAMPAIGN_UPDATE → `ChainSourceDto[]` `{id, code, name, mode, status, role, hasWhatsapp, rootId, rootName}`): cùng nhóm, theo danh sách cố định, mục tiêu `AUTO_OCS`; gốc chạy một lần (Ngay bây giờ / Theo lịch) hoặc theo chu kỳ mà mọi khung cùng đơn vị tuần hoặc tháng, mỗi 1 tuần / tháng; chuỗi chưa gửi duyệt. Chặt hơn IN-03: nguồn phải là chiến dịch độc lập Nháp / Bị từ chối, hoặc thành viên của chuỗi còn sửa được (câu hỏi PO). `excludeId` bỏ chiến dịch đang sửa và mọi chiến dịch phía sau nó. Nguồn sai → 400 field `parentCampaignId` (`chainSource`); `FAILED_DELIVERY` mà nguồn không có hành động WhatsApp → 400 field `inheritType` (`inheritWhatsapp`).

**Lịch tương đối** — trong JSON `schedule`, không có cột mới:

```ts
schedule = { type: 'AFTER_INTERVAL' | 'FIXED_DAY_IN_PERIOD'; startAt: null; endAt: null; silentHours?;
             relative: { offsetDays?: number /* AFTER_INTERVAL: 1..366 ngày sau lần chạy của nguồn cùng kỳ */;
                         fixedDay?: { mode: 'DAY_OF_MONTH'; day: 1..31 | -1 /* cuối tháng */ }
                                  | { mode: 'WEEKDAY'; weekday: 0..6 /* 0 = CN */; week?: 1..4 | -1 /* chỉ kỳ tháng */ };
                         runTime: 'HH:mm' } }
```

Mỗi lần chạy của gốc mở một **kỳ** (gốc chạy một lần: một kỳ tới ngày kết thúc); chiến dịch kế thừa chạy một đợt mỗi kỳ. Kỳ theo tuần chỉ chọn thứ (không `week`, không `DAY_OF_MONTH`). Đợt chạy phải sau ngày chạy của nguồn ít nhất 1 ngày (`TOO_EARLY`), trước lần chạy kế tiếp của gốc (`AFTER_NEXT_ROOT`) và — gốc chạy một lần — trước ngày kết thúc của gốc (`AFTER_ROOT_END`); kỳ cuối của gốc lặp mà đợt rơi sau ngày kết thúc thì bỏ qua (`skipped`). Lỗi khác: `KIND_MISMATCH`, `NO_DAY`, `INCOMPLETE`, `SOURCE_SKIPPED`.

POST `/campaigns/chain-schedule/preview` (CAMPAIGN_CREATE hoặc CAMPAIGN_UPDATE, không lưu) `{parentCampaignId, schedule}` →

```ts
ChainPreviewDto = { rootId; rootCode; rootName; kind: 'WEEK' | 'MONTH'; tentative: boolean /* gốc Ngay bây giờ chưa duyệt: kỳ tính tạm theo hôm nay */;
                    once: boolean; rootEndAt: string | null;
                    periods: { index; periodStart; periodEnd; sourceAt; runAt; error: ChainRunError | null; skipped: boolean }[] /* tối đa 4 */;
                    error: ChainRunError | null /* lỗi đầu tiên ở mọi kỳ */;
                    dayOptions: { mode; day; week; weekday; date /* yyyy-MM-dd ở kỳ đầu */; enabled /* false = không hợp lệ ở mọi kỳ */ }[] }
```

### 25.3 Cây chiến dịch của nhóm

`GroupTreeDto = { group: CampaignGroupDto; items: TreeNode[]; totalItems; totalPages; page; size; chainCount; independentCount; inheritBlocked: null | 'EMPTY' | 'NO_SOURCE' }` — phân trang theo dòng cấp cao nhất (gốc và chiến dịch độc lập, mới tạo trước); chiến dịch kế thừa đi cùng gốc. `query` giữ nguyên nhánh có chiến dịch khớp (`match = true` ở dòng khớp). `inheritBlocked` ≠ null → khoá nút "Tạo chiến dịch kế thừa" (nhóm trống / không có nguồn hợp lệ).

`TreeNode = { campaign: CampaignSummaryDto; role; depth; chainSize; firstRunAt: string | null /* kế thừa: lần chạy dự kiến đầu tiên */; match: boolean; children: TreeNode[] }`

### 25.4 Gửi duyệt, duyệt gói, vận hành, sửa

- **Gửi duyệt** một chiến dịch bất kỳ của chuỗi (POST `/{id}/submit` hoặc lưu `?submit=true`) gửi **cả chuỗi** (P-01): mọi chiến dịch cùng `approvalPackageId`, audit `SUBMIT_CHAIN`. Chưa đủ điều kiện → 400 `CHAIN_INVALID` nêu tên, `errors[].field` dạng `<mã chiến dịch>:<trường>`.
- `GET /campaign-approvals` vẫn liệt kê từng chiến dịch; thành viên chuỗi có `chain.approvalPackageId`. Duyệt / từ chối lẻ một thành viên chuỗi → 409 `CHAIN_LOCKED` (`.package`).
- GET `/campaign-approvals/chains/{rootId}` (CAMPAIGN_APPROVE) → `ChainPackageDto { packageId; rootId; members: { campaign: CampaignDetailDto; depth; firstRunAt; feasible }[] /* thứ tự cây */; warnings: string[] /* tên chiến dịch không còn lần chạy khả thi */ }`. `rootId` không phải gốc → 409 `CHAIN_LOCKED`.
- POST `/campaign-approvals/chains/{rootId}/approve` \| `/reject` `{packageId, reason}` (lý do bắt buộc khi từ chối, ≤ 1000): `packageId` khác gói hiện hành → 409 `CHAIN_CHANGED`; người tạo của bất kỳ chiến dịch nào trong gói → 403 `SELF_APPROVAL_FORBIDDEN` (trừ SUPER_ADMIN); quá ngày kết thúc của gốc → cả chuỗi Đã huỷ, 409. Audit `APPROVE_CHAIN` / `REJECT_CHAIN`.
- **Pause / resume / cancel** ở gốc áp cho cả chuỗi (P-02, P-08, P-03; audit `PAUSE_CHAIN`, `RESUME_CHAIN`, `STOP_CHAIN`); ở chiến dịch kế thừa → 409 `CHAIN_LOCKED` (`.rootOnly`).
- **Duplicate** gốc đã gửi duyệt = nhân bản cả chuỗi thành chuỗi Nháp mới (P-04, audit `CLONE_CHAIN`); chiến dịch kế thừa của chuỗi đã gửi duyệt → 409 `CHAIN_LOCKED` (`.cloneRoot`).
- **Xoá**: chiến dịch còn kế thừa phía sau → 409 `CHAIN_LOCKED` (`.hasChildren`); chuỗi đang chờ duyệt → 409 (`.pending`). `deletable` của DTO đã tính các quy tắc này.
- **Sửa** (PUT): chuỗi đã duyệt → 409 `CHAIN_LOCKED` (`.approved`, P-06). Chuỗi đang chờ: lưu nháp rút cả chuỗi về Nháp (P-05); gửi duyệt gửi lại cả gói, chiến dịch vừa sửa có `packageUpdated = true`; không đổi nguồn (400 `chainSource`). Đổi nhóm của chiến dịch thuộc chuỗi → 409 `CHAIN_LOCKED` (`.group`).
- **Ảnh hưởng phía sau** (P-09): lưu làm chiến dịch phía sau không còn hợp lệ (nguồn bỏ WhatsApp, đổi lịch gốc…) → 409 `CHAIN_AFFECTED`, `message` nêu tên. Gọi lại với `?confirmAffected=true` thì lưu và gắn nhãn "Cần sửa" (`needsReview`) cho các chiến dịch đó; chiến dịch đang có kế thừa mà thôi đủ điều kiện làm nguồn (đổi sang Theo sự kiện, bỏ AUTO_OCS…) → 409 `CHAIN_LOCKED` (`.sourceIneligible`), không có "Vẫn lưu".

Mã lỗi mới: `GROUP_NAME_DUPLICATE` 409, `GROUP_HAS_ACTIVE_CHAIN` 409, `CHAIN_LOCKED` 409, `CHAIN_AFFECTED` 409, `CHAIN_INVALID` 400, `CHAIN_CHANGED` 409. Audit mới: `SUBMIT_CHAIN`, `APPROVE_CHAIN`, `REJECT_CHAIN`, `PAUSE_CHAIN`, `RESUME_CHAIN`, `STOP_CHAIN`, `CLONE_CHAIN`, `ADD_TO_GROUP`, `REMOVE_FROM_GROUP`; entity `CAMPAIGN_GROUP`.

## 26. Email cảnh báo chiến dịch (BE có từ 2026-12-21 — migration V25)

Yêu cầu 21/12/2026, mục 4: khi chiến dịch có tin gửi lỗi hoặc hết thời gian chạy thì gửi email cho người tạo và người phê duyệt. Mục này **thay** câu "không gửi email" của SRS BR-23.4; thông báo trong ứng dụng (§18) giữ nguyên.

Một máy chủ SMTP cho cả hệ thống, bảng `LADS_MAIL_SETTING` (đúng 1 dòng ID = 1, chưa có dòng = chưa cấu hình, không gửi thư). Thư được xếp vào `LADS_MAIL_OUTBOX` rồi job nền (mỗi phút, luồng riêng) gửi đi, nên lỗi máy chủ mail không làm hỏng thao tác chiến dịch.

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/mail` | SUPER_ADMIN | `MailSettingsDto`; `configured = false` khi chưa lưu lần nào (các trường còn lại là mặc định: cổng 587, STARTTLS, tên gửi "UniCampaign", VI, 10 giây, hai loại cảnh báo bật, 60 phút) |
| PUT `/settings/mail` | SUPER_ADMIN | `MailSettingsRequest` → `MailSettingsDto`; audit `UPDATE` / `MAIL_SETTING` |
| POST `/settings/mail/test-connection` | SUPER_ADMIN | kết nối + đăng nhập theo cấu hình **đã lưu**, không gửi thư → `TestResultDto` (như §11), lưu vào `lastTest`; chưa cấu hình → 400 `VALIDATION_ERROR` field `host` (`mailNotConfigured`); audit `TEST` |
| POST `/settings/mail/test-mail` | SUPER_ADMIN | `{ to }` → gửi **một thư thật** theo cấu hình đã lưu (không cần đang bật) → `TestResultDto`, không lưu; lỗi máy chủ mail vẫn 200 với `ok = false`; audit `TEST_SEND` |
| GET `/settings/mail/outbox?status&page&size` | SUPER_ADMIN | nhật ký thư, mới nhất trước, `metaData` phân trang; `status` trống = mọi trạng thái |

```ts
MailSettingsDto = { configured: boolean; host; port; security: 'NONE' | 'STARTTLS' | 'SSL'; username /* null = không đăng nhập */;
                    hasPassword: boolean /* không bao giờ trả mật khẩu */; fromAddress; fromName; appUrl; language: 'VI' | 'EN' | 'LO';
                    timeoutSeconds; enabled: boolean; alertFailure: boolean; alertCompleted: boolean; failureIntervalMinutes;
                    lastTest: TestResultDto | null; updatedAt; updatedBy }
MailSettingsRequest = { host; port; security; username /* trống = không đăng nhập, xoá mật khẩu đã lưu */;
                        password /* rỗng = giữ; bắt buộc khi có username mà chưa lưu mật khẩu */; clearPassword: boolean;
                        fromAddress; fromName; appUrl /* rỗng = thư không có link */; language /* null = VI */;
                        timeoutSeconds /* null = 10 */; enabled: boolean; alertFailure: boolean; alertCompleted: boolean;
                        failureIntervalMinutes /* null = 60 */ }
MailOutboxDto = { id; kind: 'CAMPAIGN_SEND_FAILED' | 'CAMPAIGN_COMPLETED'; campaignId; workspaceId; recipients: string[]; subject; body;
                  status: 'PENDING' | 'SENT' | 'FAILED' | 'SKIPPED'; attempts; lastError /* "MÃ: chi tiết" hoặc lý do bỏ qua */;
                  failedCount /* thư báo lỗi */; periodFrom; periodTo; createdAt; nextAt; sentAt }
```

Kiểm tra (400 `VALIDATION_ERROR` kèm `errors[].field`): `host` bắt buộc, chỉ chữ / số / `.` `_` `-` `:` `[` `]`, ≤ 255; `port` bắt buộc 1–65535; `username` ≤ 255, mật khẩu ≤ 256 (không trim), không ký tự điều khiển; `fromAddress` bắt buộc, email hợp lệ ≤ 255 (key `email`); `fromName` ≤ 100; `appUrl` http/https ≤ 500 (bỏ `/` ở cuối); `language` VI / EN / LO; `timeoutSeconds` 1–120; `failureIntervalMinutes` 5–1440. Đổi máy chủ / cổng / bảo mật / tài khoản / mật khẩu → xoá `lastTest`. Tắt (`enabled` true → false) → thư `PENDING` thành `SKIPPED`.

Mật khẩu mã hoá bằng `SecretCipher` (như mật khẩu gateway, §11). SSL = SMTPS (thường cổng 465); STARTTLS bắt buộc nâng cấp TLS (thường 587); NONE = không mã hoá (thường 25). `timeoutSeconds` áp cho kết nối, đọc và ghi. Mã kết quả: `OK`, `AUTH_FAILED`, `TIMEOUT`, `REFUSED`, `UNKNOWN_HOST`, `PROTOCOL_ERROR` (lỗi TLS), `REJECTED` (máy chủ từ chối người nhận / thư, mã 4xx–5xx), `ERROR`.

**Khi nào xếp thư** (chỉ khi đã cấu hình, `enabled` và loại cảnh báo tương ứng bật):
- `CAMPAIGN_SEND_FAILED` — mỗi phút, mỗi chiến dịch có tin `FAILED` (§23) mới trong 24 giờ qua, và đã qua `failureIntervalMinutes` kể từ thư báo lỗi trước của chiến dịch đó: một thư gom các tin lỗi từ cuối khoảng của thư trước (lần đầu: từ tin lỗi đầu tiên) tới lúc xếp — số tin lỗi, tối đa 5 nguyên nhân nhiều nhất, tổng đã gửi / lỗi / không gửi / còn chờ của chiến dịch.
- `CAMPAIGN_COMPLETED` — khi chiến dịch chuyển sang Hoàn thành do hết thời gian chạy (job vòng đời, hoặc tiếp tục khi đã quá `endAt`), một lần mỗi chiến dịch, kèm tổng kết gửi tin.

**Người nhận**: người tạo chiến dịch và người phê duyệt gần nhất (mục `APPROVE` cuối của lịch sử), lấy `email` trong tài khoản; bỏ tài khoản không ACTIVE hoặc không có email hợp lệ, bỏ trùng. Không còn ai → thư `SKIPPED` với lý do. Ngôn ngữ thư theo `language` (`mail.*` trong `messages*.properties`); thời gian ghi giờ Lào. Link "Xem chiến dịch" = `appUrl + /campaigns/{id}`.

**Gửi**: lỗi → thử lại sau 5 rồi 10 phút; hết 3 lần → `FAILED`. Mỗi thư gửi một lần cho cả danh sách người nhận.

Mã lỗi mới: không (key `error.validation.email` / `mailNotConfigured`). Audit mới: entity `MAIL_SETTING`.

## 27. Lần gửi tin tiếp theo của chiến dịch (BE có từ 2026-12-21 — không đổi bảng)

Yêu cầu 21/12/2026, mục 6: xem số khách hàng thoả điều kiện chiến dịch sẽ nhận tin ở lần gửi tiếp theo, và lúc nào. FE hiện thẻ "Lần gửi tin tiếp theo" trên đầu trang chi tiết chiến dịch (ẩn khi đã kết thúc), tự làm mới mỗi phút.

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/campaigns/{id}/next-send` | CAMPAIGN_VIEW + workspace header | `NextSendDto` |

```ts
NextSendDto = { state: 'UPCOMING' | 'SENT_ALL' | 'ENDED' | 'EVENT_UNSUPPORTED' | 'NO_SEGMENT' | 'NO_SMS' | 'DISPATCH_OFF';
                dispatchMode: 'WHITELIST' | 'ALL' | 'OFF'; planned: boolean; at /* null = ngay khi được duyệt */;
                paused: boolean; awaitingApproval: boolean;
                customers; messages;            // dự kiến nhận / gửi ở đợt tiếp theo
                candidates; excluded; notWhitelisted;   // khách hàng của đợt trước khi trừ, và phần bị trừ
                segmentMembers; controlOrUnassigned;    // chỉ khi planned = false
                remainingMessages;                      // chỉ khi planned = true: tin còn chờ ở mọi đợt
                segmentSnapshotDay; latestSnapshotDay; latestDayCount /* yyyy-MM-dd; tệp lọc theo thuộc tính */ }
```

Tính đúng như bộ máy gửi tin (§23):
- **Đã lập danh sách gửi** (`planned = true`): đợt tiếp theo = các tin `PENDING` có hạn trong 1 phút kể từ hạn sớm nhất; `at` = hạn đó (đã quá thì là bây giờ). Hết tin chờ → `SENT_ALL`.
- **Chưa lập** (chờ duyệt, chờ tới giờ chạy): chia thành viên tệp vào nhóm như lúc lập (`md5(isdn:campaignId)`, Thử nghiệm lấy cùng mẫu ngẫu nhiên `testLimit` số như lúc lập, nhóm đối chứng không nhận), lấy bước SMS / WhatsApp sớm nhất của các nhóm (`NO_SMS` = không nhóm nhận tin nào có hành động thuộc hai kênh này). `at` = bây giờ (đang chạy / tạm dừng) hoặc `startAt` + `delayMinutes` của bước đó, dời qua khung giờ không gửi của chiến dịch; chờ duyệt mà `startAt` đã qua → `null`.
- Cả hai trừ số thuộc tệp của chiến dịch loại trừ còn `RUNNING` (`excluded`) và — chế độ `WHITELIST` — số ngoài whitelist bắn thử (`notWhitelisted`). `messages` = số tin của các khách hàng còn lại.
- Tệp lọc theo thuộc tính (QUERY) dựng từ ngày dữ liệu cũ hơn ngày mới nhất: `latestDayCount` = số thuê bao thoả điều kiện tệp trên ngày mới nhất (tệp không tự dựng lại).
- Không tính: khung giờ không gửi / hạn mức ngày / TPS của đầu số, nên `at` là sớm nhất có thể.

## 28. Khách chưa đạt mục tiêu của chiến dịch (BE có từ 2026-12-22 — không đổi bảng)

Lấy danh sách khách đã nhận tin nhưng chưa đạt mục tiêu: tạo tệp khách hàng từ danh sách này hoặc xuất Excel. FE hiện thẻ "Khách chưa đạt mục tiêu" ở tab Báo cáo của trang chi tiết chiến dịch (chỉ khi chiến dịch đã chạy).

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/campaigns/{id}/not-converted` | REPORT_VIEW + workspace header | `NotConvertedSummaryDto` |
| POST `/campaigns/{id}/not-converted/segment` | SEGMENT_MANAGE + workspace header | body `{ name (≤120, bắt buộc), description? (≤500) }` → `SegmentDto` (type `CAMPAIGN_OUTCOME`, source `CAMPAIGN`, `READY`); audit CREATE SEGMENT |
| GET `/campaigns/{id}/not-converted/export` | SEGMENT_MANAGE + workspace header | `.xlsx`, không bọc envelope; audit EXPORT CAMPAIGN |

```ts
NotConvertedSummaryDto = { measurable: boolean; reason: 'GOAL_NOT_AUTO' | 'GOAL_NO_CONDITIONS' | null;
                           snapshotDay /* yyyy-MM-dd, null = chưa có ảnh chụp thuê bao */; sent; notConverted }
```

- **Tập nền** là các số có ít nhất một tin `SENT` của chiến dịch (§23). Mỗi số lấy thời điểm nhận tin đầu tiên.
- **Đạt** nghĩa là số thoả `goal.conditions` (cùng cú pháp điều kiện của tệp, §9):
  - thuộc tính hồ sơ được so trên ảnh chụp thuê bao **ngày mới nhất** (§22);
  - thuộc tính sự kiện (vd. `vas_registered`) chỉ tính sự kiện **từ lúc số đó nhận tin đầu tiên**.

  Số không có trong ảnh chụp tính là chưa đạt.
- **Chưa đạt** là phần còn lại của tập nền.
- Chỉ đo được với mục tiêu `AUTO_OCS` có điều kiện. Các trường hợp khác trả `measurable = false` kèm `reason`. Khi đó POST / export trả 400 `INVALID_PARAM`; không có khách nào chưa đạt cũng trả 400 `INVALID_PARAM`.
- Tệp tạo ra là **danh sách chốt lúc tạo** và không tự cập nhật. Trùng tên tệp trả 409 `SEGMENT_NAME_DUPLICATE`. Mô tả để trống thì dùng mô tả mặc định (mã chiến dịch, ngày dữ liệu).
- File Excel có:
  - tiêu đề, ngày dữ liệu, số lượng;
  - các cột STT, Số thuê bao (**đầy đủ**, khác với API thành viên tệp vốn che số), Nhận tin đầu tiên (giờ Lào).

  Tối đa 200 000 dòng, vượt quá trả 400 `EXPORT_TOO_LARGE`. Tiêu đề và cột theo `Accept-Language`.

## 29. Tệp khách hàng từ BCCS3 Audience API (BE có từ 2026-12-22 — migration V29)

Nguồn thứ tư của tệp khách hàng (người dùng chọn "Thêm nguồn mới", 2026-12-22): danh sách thuê bao lấy từ **BCCS3 Audience API** theo "Tài liệu API tích hợp" — header `x-api-key`, phản hồi bọc `{ success, data }`, `GET /catalog/tables`, `GET /catalog/tables/{table}/columns`, `POST /audiences/verify`, `POST /audiences/stream` (`application/x-ndjson`, mỗi dòng một JSON). Tài liệu không ghi định dạng `data`; BE đọc theo bộ Postman của nhà phát triển (đã dùng ở LaoAds): bảng là mảng chuỗi hoặc `{tableName|name}`, cột là `{colName|columnName|name, dataType|type}`, verify là `{valid, message}`.

### 29.1 Cấu hình kết nối (SUPER_ADMIN)

Một cấu hình cho cả hệ thống, bảng `LADS_BCCS3_SOURCE` (đúng 1 dòng ID = 1; API key mã hoá bằng `SecretCipher`, không bao giờ trả về). FE: thẻ "Kết nối BCCS3 Audience API" trên trang Dữ liệu thuê bao (`/admin/subscriber-data`).

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/bccs3-source` | SUPER_ADMIN | `Bccs3SourceDto`; `configured = false` khi chưa lưu lần nào |
| PUT `/settings/bccs3-source` | SUPER_ADMIN | `Bccs3SourceRequest` → `Bccs3SourceDto`; audit `UPDATE` / `BCCS3_SOURCE` |
| POST `/settings/bccs3-source/test-connection` | SUPER_ADMIN | gọi `GET /catalog/tables` theo cấu hình **đã lưu** (bật hay tắt đều được) → `TestResultDto` (như §11), lưu vào `lastTest`; chưa cấu hình → 400 `BCCS3_NOT_CONFIGURED`; audit `TEST` |

```ts
Bccs3SourceDto = { configured: boolean; baseUrl /* gồm prefix, vd http://host:8082/api/v1/internal/bbcs3 */; hasApiKey: boolean;
                   connectTimeoutSeconds; readTimeoutSeconds; streamIdleSeconds; enabled: boolean; lastTest: TestResultDto | null; updatedAt; updatedBy }
Bccs3SourceRequest = { baseUrl; apiKey /* rỗng = giữ; lần đầu bắt buộc */; connectTimeoutSeconds /* null = 10 */;
                       readTimeoutSeconds /* null = 10 */; streamIdleSeconds /* null = 120 */; enabled: boolean }
```

Kiểm tra (400 `VALIDATION_ERROR`): `baseUrl` http/https ≤ 1000 (bỏ `/` ở cuối); `apiKey` ≤ 256, ASCII in được, không khoảng trắng; timeout kết nối / phản hồi 1–120 giây; `streamIdleSeconds` 1–3600. Đổi `baseUrl` hoặc nhập API key mới → xoá `lastTest`. Kết quả kiểm tra: 401 / 403 → `AUTH_FAILED`; 400 / 404 / 422 hoặc `success = false` → `REJECTED`; quá giờ → `TIMEOUT`; không phải JSON → `PROTOCOL_ERROR`; lỗi khác → `ERROR`.

### 29.2 Tạo tệp AUDIENCE (SEGMENT_MANAGE + workspace header)

| Method + path | Ghi chú |
|---|---|
| GET `/segments/audience/bccs3/availability` | `{ configured, enabled }` — tạo tệp được khi cả hai `true` |
| GET `/segments/audience/bccs3/tables` | `string[]` (sắp theo tên) |
| GET `/segments/audience/bccs3/tables/{table}/columns` | `[{ name, dataType }]`, `dataType` chuẩn hoá về `BOOLEAN` / `INT` / `LONG` / `DOUBLE` / `DATE` / `STRING` (varchar → STRING, bigint → LONG, decimal → DOUBLE, datetime → DATE…); tên bảng ngoài `[A-Za-z0-9_.$]{1,128}` → 400 |
| POST `/segments/audience/bccs3/verify` | body `AudienceRequest` → `{ valid, message }`. Kiểm cục bộ trước (400 kèm `errors[].field` = `request.…`), rồi hỏi BCCS3; BCCS3 trả 400 / 422 → `valid = false` kèm lý do. **BCCS3 không trả số lượng** |
| POST `/segments/audience` | body `{ name (≤120), description? (≤1000), request: AudienceRequest }` → `SegmentDto` (type `AUDIENCE`, source `BCCS3`, `BUILDING`); BE kiểm cục bộ + verify với BCCS3 (từ chối → 400 `VALIDATION_ERROR` field `request`, key `audienceInvalid`), trùng tên → 409; audit CREATE SEGMENT |

```ts
AudienceRequest = { tableName; selectedColumns: [{ columnName; dataType; targetField }]; conditions: [{ columnName; operator; dataType; logicalOperator?; value }] }
// SegmentDto thêm: audience?: AudienceRequest (chỉ tệp AUDIENCE — request đã chuẩn hoá BE lưu ở LADS_SEGMENT.AUDIENCE_REQUEST)
```

Quy tắc request (BE `AudienceRequests`, FE `features/segment/audience.ts`):
- `selectedColumns`: 1–50 cột, tên `[A-Za-z0-9_$]`, không trùng; **đúng một** cột `targetField = 'PHONE'` (key `audiencePhoneColumn`); `targetField` trống = tên cột viết HOA.
- `conditions`: 0–20, luôn là mảng (không điều kiện gửi `[]`). Toán tử theo bảng 4.2 của tài liệu: `IS` / `NOT` mọi kiểu; `LIKE` / `NOT_LIKE` chỉ `STRING`; `GREATER_THAN` / `GREATER_EQUAL_THAN` / `LESS_THAN` / `LESS_EQUAL_THAN` mọi kiểu trừ `BOOLEAN` (sai → key `audienceOperator`). Giá trị đúng kiểu (`INT` trong 32 bit, `LONG` 64 bit, `DOUBLE` số thập phân, `DATE` `yyyy-MM-dd`, `BOOLEAN` `true` / `false`), ≤ 500 ký tự. `logicalOperator` mặc định `AND` cho điều kiện giữa, bỏ ở điều kiện cuối.

Nạp danh sách (`AudienceSegmentImporter`, nền sau commit như tệp QUERY): xoá thành viên cũ → `POST /audiences/stream` → mỗi dòng lấy key `PHONE` (không có thì tên cột gốc, không phân biệt hoa thường), chuẩn hoá về `856…` như import file, bỏ trùng, ghi theo lô 1 000 số (mỗi lô một transaction; `totalUsers` cập nhật sau mỗi 5 lô). Xong → `READY` kèm `importStats` như tệp FILE (`totalRows` = số dòng BCCS3 trả, `invalid` = dòng không có số hợp lệ, `duplicate` = phần còn lại, `valid` = `totalUsers`). Lỗi → xoá thành viên nạp dở, `FAILED` kèm `errorMessage`. Quá 1 000 000 dòng → `FAILED` (thu hẹp điều kiện). Stream không nhận dòng mới quá `streamIdleSeconds` → `FAILED`. Tạo lại (`POST /segments/{id}/rebuild`) chạy lại với request đã lưu, bỏ qua body. BE tắt giữa chừng → tệp còn `BUILDING` được nạp lại từ đầu khi DB sẵn sàng (BCCS3 không có offset). Tắt nguồn chỉ chặn tạo tệp mới; tệp đang nạp vẫn chạy tiếp.

Mã lỗi mới: `BCCS3_NOT_CONFIGURED` (400 — chưa cấu hình, hoặc đang tắt với key `.disabled`), `BCCS3_UNAVAILABLE` (503 — không gọi được BCCS3 / BCCS3 lỗi; key `.unauthorized` khi BCCS3 từ chối API key, `.decrypt` khi không giải mã được API key đã lưu). Key kiểm tra mới: `error.validation.audiencePhoneColumn`, `audienceOperator`, `audienceInvalid`. Audit mới: entity `BCCS3_SOURCE`.

## 30. Gửi tin chiến dịch qua WhatsApp — ADA (BE có từ 2026-12-23 — migration V31)

Theo "WABA API Collection Guide" v2.4 của ADA (PDF ở gốc repo, không commit). Brand WhatsApp và kết nối ADA cấu hình như §11 (V28). Tin chiến dịch luôn là **tin template** đã được Meta duyệt: tin thường (text / media) của ADA chỉ gửi được trong phiên 24 giờ sau khi khách nhắn tới, nên không dùng cho quảng cáo.

**Hành động `NOTIFICATION_WHATSAPP`** (JSON trong `actionGroups`):
```ts
CampaignAction += { templateId: string | null /* tên template trên ADA (templateName) */; whatsapp: WhatsAppMessage | null /* chỉ WhatsApp */ }
WhatsAppMessage = { templateLang: string | null /* en, lo… */; params: string[] /* {{1}}, {{2}}… của thân, theo thứ tự (templateData) */;
                    headerType: 'IMAGE'|'VIDEO'|'DOCUMENT'|'TEXT'|null; header: string | null /* link công khai của tệp header */;
                    buttonParams: string[] /* phần động của nút URL (templateButton = [[p1],[p2]…]) */ }
```
- Lưu (nháp hay không): BE bỏ khoảng trắng, `headerType` viết hoa, tối đa 20 tham số / 1024 ký tự mỗi tham số; hành động khác WhatsApp có `whatsapp = null`.
- Gửi duyệt: thêm vào quy tắc đầu số của §9 — WhatsApp **bắt buộc** `senderId` (brand) → `senderRequired`; `templateId` trống → field `actionGroups[i].actions[j].templateId` (`whatsappTemplate`); `whatsapp.templateLang` trống → `…whatsapp.templateLang` (`required`); header IMAGE / VIDEO / DOCUMENT mà thiếu link → `…whatsapp.header` (`whatsappHeader`), link không phải http(s) → `urlInvalid`; còn tham số thân / nút trống → `…whatsapp.params` (`whatsappParams`). Tham số là giá trị cố định, chưa cá nhân hoá theo thuê bao.

**Endpoint**

| Method / path | Quyền | Ghi chú |
|---|---|---|
| GET `/settings/sender-numbers/{id}/whatsapp-templates` | SUPER_ADMIN | `WhatsAppTemplatesDto` — mọi template của tài khoản ADA (đọc hết các trang `GET {apiUrl}/template?pageNo=N`, tối đa 30 trang). ADA lỗi (đăng nhập, mạng…) → 200 `ok = false` kèm `code` / `detail`. Không phải brand WhatsApp → 400 `whatsappOnly`; chưa cấu hình kết nối → 400 `whatsappNotConfigured` |
| POST `/settings/sender-numbers/{id}/whatsapp-test-send` | SUPER_ADMIN | body `{isdn, type?, templateName?, templateLang?, params?, headerType?, header?, buttonParams?, text?}` → `{ok, code, detail, latencyMs, sentAt, receiver, messageId}`; gửi **một tin thật**. `type = 'TEMPLATE'` (mặc định khi trống) cần `templateName` + `templateLang` → ADA `type=template`; `type = 'TEXT'` (2026-12-25) cần `text` (tối đa 4096 ký tự) → ADA `type=text`, `channel=FLOW` (tin không template: WhatsApp chỉ giao khi người nhận đã nhắn tới số doanh nghiệp trong 24 giờ qua; ngoài phiên ADA vẫn nhận gửi, lỗi về qua webhook). Thiếu trường theo loại → 400 lỗi theo trường; `type` lạ → 400 field `type` (`invalidValue`). `isdn` chuẩn hoá như §11 `test-send`. ADA từ chối → 200 `ok = false` (`REJECTED`, detail "HTTP 400, errorCode=11201: Template not exist (template chưa có hoặc Meta đang duyệt)"; 10702 sai số gửi; 10202 thiếu tham số); audit `TEST_SEND` |
| GET `/settings/sender-numbers/available/whatsapp-templates?sender=CODE` | CAMPAIGN_CREATE hoặc CAMPAIGN_UPDATE + `X-Workspace-Id` | như trên nhưng chỉ template `APPROVED` của brand `CODE` mà workspace dùng được (đang bật, trong phạm vi, đã cấu hình) — wizard chiến dịch. Brand không dùng được → 400 field `senderId` (`whatsappSender`) |
| POST `/webhooks/ada/{token}` | **công khai** (không JWT) | ADA gọi khi có sự kiện. `token` = `webhookToken` của brand (32 hex, sinh khi tạo brand, không đổi khi sửa); sai → 404. `eventType = "MessageStatus"`: `data.id` = mã tin lúc gửi, `data.status` = `sent|delivered|read|failed|accepted` → cập nhật trạng thái giao tin. Sự kiện khác (tin đến, ticket, `TEMPLATE_STATUS`) và JSON hỏng → 200, bỏ qua. Trả `{event, messageId, status, updated}`. Mỗi lần gọi được ghi nguyên văn vào nhật ký gọi hệ thống ngoài (§8) với `source = INBOUND` |

```ts
WhatsAppTemplateDto  = { id; name; language; status /* APPROVED | PENDING | REJECTED… */; category /* MARKETING… */;
                         headerType: 'IMAGE'|'VIDEO'|'DOCUMENT'|'TEXT'|null; header; body; footer;
                         bodyParams: number /* số {{n}} lớn nhất của thân */; buttonParams: number /* số nút URL có {{1}} */;
                         buttons: string[] /* nhãn nút */; bodyExamples: string[] /* giá trị mẫu ADA lưu */ }
WhatsAppTemplatesDto = { ok: boolean; code: /* như TestResultDto */; detail: string | null; templates: WhatsAppTemplateDto[] }
ExternalCallSource  += 'INBOUND'   // §8: hệ thống ngoài gọi vào (webhook)
```

**Gọi ADA** (`AdaWhatsAppClient`): đăng nhập `POST {apiUrl}/user/login {email, password}` lấy token, giữ trong bộ nhớ theo (địa chỉ, email, mật khẩu) tối đa 23 giờ (ADA cho 24 giờ); ADA trả `errorCode 10002` hoặc HTTP 401 → đăng nhập lại và gọi lại một lần. Gửi `POST {apiUrl}/message` Bearer token, body `{platform: "WA", from: <số gửi đi của brand>, to: <856…>, type: "template", templateName, templateLang, templateData, headerType?, header?, templateButton?}` (`headerType` IMAGE / VIDEO → `image`, DOCUMENT → `document`, TEXT → `text`; chỉ gửi khi có `header`). Thành công = HTTP 200 + `errorCode 0`, `data[0]` = mã tin. Timeout = `unicampaign.gateway.send-timeout` (15 s).

**Bộ máy gửi tin** (§23): lập danh sách gửi cho cả hành động SMS và WhatsApp (`LADS_CAMPAIGN_SEND.CHANNEL = WHATSAPP`); cùng quy tắc whitelist, chiến dịch loại trừ, khung giờ không gửi, hạn mức ngày (đếm theo kênh + mã), TPS mỗi brand. ADA nhận → `SENT`, `RESULT_CODE = 0`, `PROVIDER_MSG_ID` = mã tin. ADA từ chối → `FAILED` với `RESULT_CODE` = `errorCode` của ADA, không gửi lại; lỗi chưa tới được ADA (`REFUSED` / `UNKNOWN_HOST`) → gửi lại theo chính sách như SMS. Lần gửi tiếp theo (§27) tính cả hành động WhatsApp.

**Trạng thái giao tin** (V31): `LADS_CAMPAIGN_SEND.DELIVERY_STATUS` = `ACCEPTED | SENT | DELIVERED | READ | FAILED`, `DELIVERY_AT` = lúc nhận webhook. Chỉ tiến (ACCEPTED < SENT < DELIVERED < READ); `FAILED` ghi đè được ACCEPTED / SENT nhưng không ghi đè DELIVERED / READ; không gì ghi đè `FAILED`. `STATUS` của tin không đổi theo webhook. Báo cáo chiến dịch / dashboard: `delivered` = tin `SENT` có `DELIVERY_STATUS` DELIVERED / READ.

**Lưu ý triển khai**: ADA gọi webhook từ Internet — URL phải mở được từ bên ngoài (tên miền / IP công khai qua reverse proxy). Server nội bộ `10.120.x` không nhận được webhook; khi đó tin vẫn gửi bình thường, chỉ `delivered` = 0.

## 31. Trạng thái khách hàng theo số thuê bao (BE có từ 2026-12-24 — migration V33)

Lưu kết quả từng khách thay vì tính lại mỗi lần mở: `LADS_SUBSCRIBER_STATE` (khoá = số thuê bao, tổng hợp hiện tại) và `LADS_SUBSCRIBER_RUN_HISTORY` (lịch sử: một dòng mỗi số × lượt chạy của chiến dịch). Job nền ghi hai bảng này từ tin `SENT` (§23) và điều kiện mục tiêu (§28), mặc định mỗi 30 phút; API chỉ đọc. Chưa có màn hình FE.

| Method + path | Quyền | Ghi chú |
|---|---|---|
| GET `/subscriber-states/{isdn}` | REPORT_VIEW + workspace header | `SubscriberStateDto`: chỉ lượt chạy của workspace; `state` tính trên các lượt đó |
| GET `/admin/subscriber-states/{isdn}` | SUPER_ADMIN | `SubscriberStateDto`: `state` = dòng `LADS_SUBSCRIBER_STATE`, `history` của mọi workspace |
| GET `/campaigns/{id}/goal-results` | REPORT_VIEW + workspace header | `CampaignGoalCounts`; chiến dịch không thuộc workspace → 404 / 403 |

```ts
SubscriberStateDto = { isdn /* đã chuẩn hoá 856… */; state: StateDto | null /* null = chưa nhận tin nào */; history: RunDto[] /* mới nhất trước, tối đa 200 */ }
StateDto = { runCount; campaignCount; goalMetCount; noResponseStreak; goalStatus /* của lượt gần nhất */; lastCampaignId;
             firstSentAt; lastSentAt; lastConvertedAt; updatedAt }
RunDto = { id; campaignId; campaignCode; campaignName; workspaceId; runNo; groupKey; channels /* 'SMS,WHATSAPP' */;
           firstSentAt; lastSentAt; sentCount; failedCount; baselineMet: boolean | null; goalStatus; convertedAt; snapshotDay; evaluatedAt }
CampaignGoalCounts = { total; pending; converted; notConverted; unmeasurable; evaluatedAt /* lần đánh giá gần nhất */ }
GoalStatus = 'PENDING' | 'CONVERTED' | 'NOT_CONVERTED' | 'UNMEASURABLE'
```

- `{isdn}` nhận `+856…`, `00856…`, `020…`; không hợp lệ → 400 `VALIDATION_ERROR` (trường `isdn`).
- **Lượt chạy** chỉ có cho số có ít nhất một tin `SENT`; mốc = tin `SENT` đầu tiên. `runNo` hiện luôn 1 (chiến dịch lặp chỉ gửi một lần cho mỗi khách).
- **Trạng thái mục tiêu** của lượt chạy:
  - `PENDING` khi mới ghi nhận, nếu mục tiêu đo được (`AUTO_OCS` có điều kiện); ngược lại `UNMEASURABLE`.
  - `CONVERTED` khi thoả điều kiện mục tiêu (cùng cách đo với §28). Giữ nguyên dù dữ liệu sau đó đổi.
  - `NOT_CONVERTED` khi hết hạn mà chưa thoả: `attributionWindowDays` > 0 thì tính từ tin đầu tiên của khách; = 0 thì khi chiến dịch đã COMPLETED / CANCELLED. Cộng thêm 2 ngày chờ dữ liệu thuê bao về.
- `baselineMet` = khách đã thoả mục tiêu ở lần đánh giá đầu tiên (≤ 30 phút sau tin đầu tiên). Chỉ lưu, chưa dùng để tính Đạt (chờ PO, `docs/tep_ke_thua_dat_chua_dat.md` mục 1.1).
- `noResponseStreak` = số lượt `NOT_CONVERTED` liên tiếp kể từ lượt `CONVERTED` gần nhất.
- Số liệu trễ tối đa một chu kỳ job (`UNICAMPAIGN_SUBSCRIBER_STATE_INTERVAL`, mặc định `PT30M`).

## 32. Chống làm phiền khách hàng (BE có từ 2026-12-24 — migration V36)

SRS BR-06.15, BR-06.18, BR-21.6; yêu cầu bổ sung mục 9 và 16(a). Chỉ SUPER_ADMIN. FE: Cài đặt gửi tin → tab "Chống làm phiền". BSD chưa chốt tham số (SRS open issue #6), nên mọi quy tắc mặc định **tắt**.

| Method · Path | Body / query | Trả về |
|---|---|---|
| GET `/settings/contact-policy` | — | `{ freqCapDay, freqCapWeek, blockedActStatus: string[], unitelPrefixes: string[], updatedAt, updatedBy }` (null / `[]` = tắt) |
| PUT `/settings/contact-policy` | `{ freqCapDay?, freqCapWeek? (1–1000 hoặc null), blockedActStatus?, unitelPrefixes? }` — hai trường sau là chuỗi cách nhau dấu phẩy / chấm phẩy / khoảng trắng, trống = tắt | như GET. Sai → 400 `VALIDATION_ERROR` theo field (`error.validation.range` / `actStatus` / `prefix`). Đầu số `020` / `20` / `+856 20` lưu thành `85620`. Audit UPDATE `CONTACT_POLICY` |
| GET `/settings/contact-blocks` | `page, size, query?` (khớp một phần số hoặc ghi chú), `type?` | trang `ContactBlockDto { id, isdn, type, note, createdAt, createdBy }`, mới thêm trước |
| GET `/settings/contact-blocks/counts` | — | `{ BLACKLIST: n, VIP: n, INTERNAL: n, ENTERPRISE: n, OPT_OUT: n }` |
| POST `/settings/contact-blocks` | `{ isdn, type, note? (≤500) }` | `ContactBlockDto`. Số sai → 400 field `isdn`; đã có cùng loại → 409 `CONTACT_BLOCK_DUPLICATE`. Audit CREATE `CONTACT_BLOCK` |
| POST `/settings/contact-blocks/import` (multipart) | `type`, `note?`, `file` (.xlsx / .xls / .csv, cùng mẫu tệp khách hàng) | `{ totalRows, added, existing, duplicate, invalid }`; không có số hợp lệ → 400 `SEGMENT_FILE_INVALID`. Audit IMPORT |
| DELETE `/settings/contact-blocks/{id}` | — | `ContactBlockDto` đã xoá; không có → 404. Audit DELETE |

`type` ∈ `BLACKLIST | VIP | INTERNAL | ENTERPRISE | OPT_OUT`; một số có thể nằm ở nhiều loại.

**Áp khi gửi** (bộ máy gửi tin §23, sau whitelist và chiến dịch loại trừ, trước ngân sách): tin bị `SKIPPED` kèm lý do khi số thuộc danh sách không gửi; không khớp đầu số Unitel; `ACT_STATUS` ở ảnh chụp thuê bao ngày mới nhất (§22) nằm trong danh sách mã bị chặn (số không có trong ảnh chụp thì không chặn); hoặc đã nhận đủ `freqCapDay` tin `SENT` từ 00:00 hôm nay / `freqCapWeek` tin từ thứ Hai 00:00 (giờ Lào), đếm trên mọi chiến dịch và workspace. Tin bị bỏ qua không tính phí.

**Áp khi import tệp FILE** (BR-11.7 ý 3): số ngoài đầu số Unitel bị loại trước khi nạp, số có `ACT_STATUS` bị chặn bị xoá sau khi nạp. `Segment.importStats.filtered` = số đã loại; `totalRows = valid + duplicate + invalid + filtered`. Không còn số Unitel nào → 400 `SEGMENT_FILE_INVALID` (`error.SEGMENT_FILE_INVALID.noUnitel`).

**Chưa làm** (chờ PO / BSD): opt-out qua tin nhắn MO, loại trùng thuê bao giữa các workspace, chống tặng ưu đãi lặp trong X ngày.

## 33. Chi phí và hiệu quả trên Dashboard workspace (BE có từ 2026-12-24 — không đổi bảng)

SRS UC-04 trường 12–15, BR-04.5; yêu cầu bổ sung mục 10. GET `/dashboard/effectiveness?from&to` (hoặc `periodDays`, mặc định 7; tối đa 90 ngày như §21), quyền `REPORT_VIEW` + workspace header.

```
{ spent, sent, failed,
  best:  CampaignEffect[≤5], worst: CampaignEffect[≤5],
  byGroup: GroupEffect[], byGoal: GroupEffect[] }
CampaignEffect = { id, code, name, mode, group, goalCategory, sent, failed, successRate, spent }
GroupEffect    = { label (null = không có nhóm / chưa chọn mục tiêu), campaigns, sent, failed, spent }
```

- Chỉ tính tin đã chốt kết quả (`SENT` / `FAILED`) có `updated_at` trong kỳ, gom theo chiến dịch; `spent` = tổng chi phí đã ghi (V34; tin trước V34 không có chi phí).
- `successRate` = sent ÷ (sent + failed). Top **tạm xếp theo tỷ lệ gửi thành công** (hoà: gửi nhiều hơn, rồi mã), vì ROI cần doanh thu chưa có nguồn. `worst` lấy trong phần còn lại sau `best`, nên hai danh sách không trùng nhau.
- `byGroup` / `byGoal` sắp theo `spent` giảm dần. Chuyển đổi, doanh thu / ARPU, kích hoạt lại, nâng gói, người dùng app: chưa có nguồn, FE hiện "Chưa có dữ liệu". Excel dashboard (§21) chưa đổi.

## 34. Cộng tài nguyên qua CGGW trong bộ máy gửi; bỏ 4 loại hành động (BE có từ 2026-12-28 — migration V37)

Không có endpoint mới.

**Bỏ hẳn** `ADD_PACKAGE` (Đăng ký gói cước), `REGISTER_CRBT` (Đăng ký nhạc chờ), `REGISTER_LAOTV` (Đăng ký LaoTV), `NOTIFICATION_EMAIL` (Gửi Email) và kênh `EMAIL`. Gửi các giá trị này trong `ActionType` / `Channel` (chiến dịch, bảng giá, `?channel=` của báo cáo) → 400. V37 xoá dòng bảng giá và hành động chiến dịch cũ của bốn loại, xoá `EMAIL` khỏi danh sách kênh của chiến dịch. `subject` / `packageCode` của hành động vẫn có trong JSON nhưng BE luôn lưu `null`.

**Ánh xạ hành động → `BalTypeID`** (đề xuất gửi BOIT tạo tài khoản kết nối CGGW cho UniCampaign; BE `CggwGift`, FE `CGGW_BAL_TYPE`):

| ActionType | Tên hành động (dịch vụ đã đăng ký) | BalTypeID | Đơn vị nhập |
|---|---|---|---|
| `ADD_MONEY` | Cộng tiền tài khoản chính | 1 | Kip |
| `ADD_PROMOTION` | Cộng tiền tài khoản khuyến mại | 24 | Kip |
| `ADD_DATA` | Cộng data khuyến mại | 19 | MB |
| `ADD_SMS` | Cộng SMS | 12 | tin |
| `ADD_CALL_MINUTES` | Cộng phút gọi | 14 | phút |

BOIT đã tạo tài khoản và whitelist IP server `10.120.252.47` (28/12/2026): cộng thử thật `BalTypeID 1`, `charging 1` trả `ErrorCode 0 Success`.

`TOP_UP` (Cộng tiền U-Money) không qua CGGW và bộ máy chưa thực thi. Số lượng gửi đúng giá trị nhập (`charging` = `amount`), chờ BOIT xác nhận đơn vị OCS của từng BalTypeID.

**Gửi duyệt**: hành động trên ở nhóm không đối chứng có `amount` không phải số nguyên 1..999 999 (CGGW trả 201 khi `charging` ngoài (0, 1 000 000)) → 400 `VALIDATION_ERROR` field `actionGroups[i].actions[j].amount`, key `error.validation.giftAmount` (tham số: trần). Lưu nháp không kiểm.

**Lập danh sách** (§23): mỗi hành động trên của nhóm một dòng `LADS_CAMPAIGN_SEND` với `CHANNEL = 'CGGW'`, cùng cách chia nhóm / thời gian chờ như SMS.

**Thực thi** mỗi dòng, theo thứ tự:
1. `amount` sai (như trên) → `FAILED`.
2. Whitelist (chế độ `WHITELIST`), chiến dịch loại trừ, danh sách không gửi / số ngoài Unitel / rời mạng (§32) → `SKIPPED`. **Không** áp Frequency Cap, và lượt cộng không được đếm vào Frequency Cap của tin nhắn.
3. Khung giờ không gửi **của chiến dịch** → dời tới hết khung. Khung giờ, hạn mức ngày, TPS của đầu số không áp; giữ `default-tps` chung cho CGGW.
4. CGGW chưa cấu hình / `enabled = false` / không giải mã được mật khẩu → `FAILED` kèm lý do, không gọi, không tính phí.
5. Ngân sách tối đa (V34) như tin nhắn: chi phí một lượt = đơn giá bảng giá × 1.
6. Gọi `processCharging`: `BalTypeID` theo bảng trên; `AddDays` = `validityDays` của hành động, trống → 7, `ADD_MONEY` → 0; `contents` = `GIFT;WEB;UNICAMPAIGN;<mã chiến dịch>;<ActionType>` (đủ 5 trường `ACTION;Channel;CATE_NAME;ITEM_NAME;ITEM_TYPE` theo tài liệu VCGW); `requestId` = `<msisdn>_<yyyyMMddHHmmssSSS>_<id dòng>`; `reqTime` giờ Lào. Hai lượt liên tiếp cho cùng một số có `reqTime` khác giây (CGGW từ chối bộ msisdn + reqTime + providerid + serviceId + cmd + charging trùng trong 2 giờ).
7. Kết quả: `ErrorCode` `0` / `0|<số dư>` → `SENT`, `RESULT_CODE` = ErrorCode. CGGW từ chối → `FAILED`, `RESULT_CODE` = ErrorCode, rỗng thì `return` (vd `203`), không gửi lại. Từ chối kết nối / sai địa chỉ → gửi lại theo `retryIntervalMinutes` / `retryMaxAttempts` của cấu hình chung. Hết thời gian chờ và lỗi khác → `FAILED`, không gửi lại (CGGW có thể đã cộng). `DETAIL` bắt đầu bằng `BalTypeID <n> · `.

**Số liệu**: lượt cộng nằm trong `totals.sent` / `failed`, `timeseries`, `groups[].sentRate` của báo cáo chiến dịch (khi không lọc kênh), trong Đã chi, khách đã tiếp cận và thống kê theo chiến dịch của dashboard. Không có dòng trong `channels` (theo kênh nhắn tin). `nextSend` (§27) tính cả hành động cộng CGGW; trạng thái `NO_SMS` = nhóm nhận không có hành động nào bộ máy thực thi được.

## 35. USSD Push — đợt 1 (BE có từ 2026-12-29 — migration V38)

Nguồn: tài liệu "Đặc tả API USSD Push" v1.2 (28/12/2026, docx của đội USSD — không commit vì có IP nội bộ). BE gọi USSD thay FE (Basic Auth, IP server phải được đội USSD đăng ký). Đợt 1 chỉ **đọc** kịch bản; tạo / sửa kịch bản vẫn làm trên hệ thống USSD.

**Kết nối** (SUPER_ADMIN, một cấu hình, `LADS_USSD_GATEWAY` ID = 1, mật khẩu mã hoá, không trả về):
- `GET /settings/ussd-gateway` → `{ configured, baseUrl, username, hasPassword, timeoutSeconds, enabled, permissions[], lastTest, updatedAt, updatedBy }`.
- `PUT /settings/ussd-gateway` body `{ baseUrl, username, password, timeoutSeconds, enabled }`. `baseUrl` phải là http(s), kết thúc bằng `/ussd-push-api`, không có hai `/` liền nhau (`error.validation.ussdBaseUrl`); `password` trống = giữ (lần đầu bắt buộc); `timeoutSeconds` 1..120, trống = 15. Đổi địa chỉ / tài khoản / mật khẩu → xoá kết quả kiểm tra và quyền dò được.
- `POST /settings/ussd-gateway/test-connection` → `{ ok, code, detail, latencyMs, testedAt, permissions[] }`. Gọi API 01 (1 dòng) → `SCRIPT_VIEW`, rồi API 06 → `WEBSERVICE_VIEW`. `code` là `ConnectionTestCode` (401/403 → `AUTH_FAILED`).

**Kịch bản**: `GET /ussd/scripts?keyword&status&pushType&page&size` (SUPER_ADMIN, page từ 0, size ≤ 100) và `GET /ussd/scripts/{programId}`; cho wizard: `GET /ussd/scripts/available?keyword&page&size` (chỉ status = 1) và `GET /ussd/scripts/available/{programId}` (`CAMPAIGN_VIEW`, header workspace; kết nối phải đang bật, ngược lại 400 `USSD_NOT_CONFIGURED`). Trường như tài liệu USSD: `{ programId, name, pushType, status }`, chi tiết thêm `content, windows[], states[], transitions[]`.

**Báo cáo**: `GET /campaigns/{id}/ussd-report` (`REPORT_VIEW`) → API 10 theo mã chiến dịch: `{ configured, campaignCode, totalPushed, totalResponded, totalRegisterSuccess, totalRegisterFailed, totalRegisterUnknown, programs[{ programId, programName, menus[{ stateId, stateName, choices[{ input, nextStateName, totalSubscribers }] }] }] }`. Chưa cấu hình → `configured = false`, số 0.

**Lỗi**: chưa cấu hình / đang tắt → 400 `USSD_NOT_CONFIGURED`; kịch bản không có → 404; USSD từ chối (4xx) → 400 `USSD_REJECTED` kèm mã + message + `X-Request-Id` của USSD; sai tài khoản / IP chưa đăng ký / mất kết nối / USSD 5xx → 503 `USSD_UNAVAILABLE`. Mọi lần gọi ghi vào nhật ký gọi ngoài, hệ thống `USSD_PUSH`.

**Hành động `NOTIFICATION_USSD`**: chọn kịch bản, `programId` lưu dạng chuỗi trong `templateId`; không còn dùng đầu số / nội dung. Gửi duyệt khi chưa chọn → 400 field `actionGroups[i].actions[j].templateId`, key `error.validation.ussdScript`.

**Bộ máy gửi** (§23): hành động USSD được lập danh sách với `CHANNEL = 'USSD'`. Mỗi dòng: whitelist / loại trừ / chống làm phiền như SMS → kết nối chưa cấu hình / tắt → `FAILED` → ngân sách → khung giờ không gửi của chiến dịch và cấu hình chung (khung giờ của kịch bản do USSD tự chờ) → API 09 với `isdns = [số]`, `campaignId` = mã chiến dịch, `batchId` = `UC-<id dòng>`, `expiresAt` = ngày kết thúc chiến dịch (trống / đã qua → +24 giờ). `INSERTED` / `DUPLICATE` → `SENT` (`SENDER_CODE = P<programId>`, `RESULT_CODE` = kết quả, `DETAIL` có queueId). USSD 4xx → `FAILED`, không gửi lại. Hết thời gian chờ / không kết nối được / 5xx → gửi lại theo cấu hình chung, cùng `batchId` nên USSD không gửi hai lần. Bắn thử USSD chưa hỗ trợ.

## 36. USSD Push — đợt 2: soạn kịch bản và Webservice (BE có từ 2026-12-29 — không đổi bảng)

Tất cả SUPER_ADMIN, không cần header workspace. Tài khoản USSD cần quyền SCRIPT_ADMIN (kịch bản) / WEBSERVICE_ADMIN (Webservice); thiếu quyền → 503 `USSD_UNAVAILABLE.forbidden`. Body mirror tài liệu USSD; BE bỏ trường tuỳ chọn null của bước khi gửi.

**Kịch bản** (API 03 / 04):
- `POST /ussd/scripts`, `PUT /ussd/scripts/{programId}` body `{ name, pushType, status, windows[{from,to,status}], states[{stateId,name,type,charSet?,content?,webserviceId?,defaultNextStep?}], transitions[{fromStateId,input,toStateId}] }` → `{ programId, status, skippedCount, stateIdMap[{tempId,stateId}] }`. Bước mới stateId âm; sửa: bước cũ giữ stateId dương, bước cũ không gửi lên bị xoá, kịch bản phải đang tắt (USSD 409 `SCRIPT_IN_USE` → 400 `USSD_REJECTED`).
- `POST /ussd/scripts/{programId}/status` body `{ status }` → cùng kết quả. Tắt bỏ mọi thuê bao đang chờ gửi (`skippedCount`), không khôi phục.
- `POST /ussd/scripts/{programId}/test` body `{ isdn, requestKey? }` (SUPER_ADMIN, từ 2026-12-30) → `{ programId, isdn, isdnMasked, campaignId, batchId, result, queueId, expiresAt, viaProgramId, viaCopy }`: gửi thử kịch bản tới **đúng một số** qua API 09, **ở bất kỳ giờ nào** (từ 2026-12-30): đang trong khung giờ của kịch bản → gửi thẳng; ngoài giờ → qua bản sao `[TEST] #<programId> <8 hex> <tên>` (cùng bước / nhánh / Webservice, khung 00:00–23:59). Bản sao tạo lần đầu, dùng lại sau đó; 8 hex là dấu vân tay nội dung — khác thì tắt bản sao và ghi đè (API 04). Cần tài khoản USSD có SCRIPT_ADMIN, thiếu → 503 `error.USSD_UNAVAILABLE.testNeedsScriptAdmin`; kịch bản gốc tắt → 400 `error.USSD_REJECTED.testScriptDisabled`. `/ussd/scripts/available` ẩn bản sao. `isdn` phải là 20 + 8 chữ số hoặc 30 + 7 chữ số, có thể kèm `856` / `+856` / `0` ở đầu, không dấu cách; sai → 400 `VALIDATION_ERROR` field `isdn` (key `error.validation.ussdTestIsdn`), **không gọi USSD**. FE kiểm cùng quy tắc trước khi gọi. Kết nối phải đang bật; kịch bản tắt → 400 `USSD_REJECTED` (`SCRIPT_INACTIVE`). `campaignId` cố định `UC-TEST`, `batchId` = `UCT-<programId>-<requestKey>` (`requestKey` 8–64 ký tự chữ / số / "-", FE sinh một khoá cho mỗi số trong một lần mở hộp thoại; gửi lại cùng khoá → USSD trả DUPLICATE, không push trùng — FE tự gửi lại một lần khi lỗi mạng; trống → theo thời điểm), `expiresAt` = 1 giờ sau. `result` INSERTED / DUPLICATE. Nhật ký `TEST_SEND` `USSD_SCRIPT`, số đã che.

**Webservice** (API 06 / 07 / 08):
- `GET /ussd/webservices` → `[{ webserviceId, name, status, url, webserviceType, responseType, errorCodeTag, timeout, template, header }]` (không phân trang, cả bản tắt, không có tài khoản dịch vụ).
- `POST /ussd/webservices`, `PUT /ussd/webservices/{id}` body `{ name, status, url, webserviceType, responseType, errorCodeTag, timeout, template, header, credentials: KEEP|SET|CLEAR, username, password }` → `{ webserviceId, status }`. `credentials`: KEEP bỏ cả hai trường (thêm mới = không có tài khoản; sửa = giữ), SET gửi cả hai (bản đã mã hoá PassTranformer do đội USSD cấp — UniCampaign không lưu), CLEAR xoá (chỉ khi sửa).
- `POST /ussd/webservices/{id}/status` body `{ status }`. USSD không cho sửa / tắt Webservice đang được kịch bản bật dùng (`WS_IN_USE`).

**Lỗi**: BE kiểm tối thiểu (bắt buộc, độ dài, HH:mm, status 0/1, timeout 1..120000, SET đủ hai trường). USSD 400 có `field` (`INVALID_SCRIPT`, `INVALID_WEBSERVICE`, `INVALID_SECRET_ALIAS`, `VALIDATION_ERROR`) → 400 `VALIDATION_ERROR`, `errors[0].field` = đường dẫn của USSD (vd `states[2].content`), key `error.validation.ussdRejected` (tham số `<CODE>: <message>`). Thêm mới mà hết thời gian chờ / USSD 5xx → 503 `error.USSD_UNAVAILABLE.createUnknown`: có thể đã tạo, tải lại danh sách trước khi tạo lại. 404 → `error.notFound.ussdScript` / `error.notFound.ussdWebservice`. Mọi thao tác ghi nhật ký kiểm toán (`USSD_SCRIPT`, `USSD_WEBSERVICE`).

## 37. Hiệu quả theo hành động (BE có từ 2026-12-29 — không đổi bảng)

`GET /campaigns/{id}/action-stats` (`REPORT_VIEW`, header workspace) → mảng `{ groupId, groupName, actionId, step, type, channel, sent, failed, pending, skipped, delivered, opens, clicks, conversions, uplift }`: mỗi hành động của nhóm không đối chứng một dòng, theo thứ tự cấu hình, số liệu cả chiến dịch đếm từ `LADS_CAMPAIGN_SEND` theo `ACTION_ID`. `channel` null với hành động không nhắn tin. `opens` / `clicks` / `conversions` chưa có nguồn = 0, `uplift` chưa tính = null. FE: bảng ở tab Báo cáo, thay thẻ "Hiệu quả theo kênh" (từ 2026-12-30; tab Báo cáo đã cần `REPORT_VIEW`), không theo bộ lọc kênh / thời gian của tab; tỷ lệ gửi = sent / (sent + failed), tỷ lệ mở / click / chuyển đổi chia cho `sent`.
