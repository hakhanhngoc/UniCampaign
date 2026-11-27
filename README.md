# UniCampaign (UNICAMP) — Nền tảng chiến dịch marketing đa kênh của Unitel

Monorepo xây mới hệ thống UniCampaign, kế thừa hạ tầng đã chạy ổn định của **Unitel BOC** (mẫu kết nối DB chịu lỗi, JWT, audit, i18n…) và làm mới hoàn toàn giao diện theo nhận diện Unitel.

```
unicampaign/
├── unicampaign-backend/   Java 21 · Spring Boot 3.5 · Maven multi-module · PostgreSQL (cụm riêng, không dùng chung DB với BOC)
├── unicampaign-web/       React 19 · Vite 8 · TypeScript 6 · Tailwind v4 · TanStack Query · i18n vi/en/lo
├── docs/
│   ├── API_CONTRACT_V1.md        hợp đồng API đợt 1 (nguồn chung FE ↔ BE)
│   └── DANH_GIA_KE_THUA_BOC.md   đánh giá kế thừa BOC + lộ trình
└── docker-compose.yml            triển khai (build image → đẩy lên server không internet)
```

Tài liệu gốc (SRS, file quản lý dự án, ước lượng…) nằm ở thư mục gốc nhưng **không được commit** (xem `.gitignore`).

## Chạy nhanh

### Chỉ xem giao diện (không cần BE, không cần VPN)
```bash
cd unicampaign-web
npm install
npm run dev:mock        # http://localhost:5173 — toàn bộ API được mock
```
Tài khoản demo: `superadmin/superadmin` · `owner_bsd/owner` · `admin_bsd/admin` · `member_bsd/member`.

### FE + BE thật
```bash
# BE — mặc định nối PostgreSQL local localhost:5432/unicampaign (user postgres, mật khẩu qua UNICAMPAIGN_DB_PASSWORD).
#      Tạo DB một lần: createdb -U postgres unicampaign
# Cụm PostgreSQL thật (cần VPN): đặt UNICAMPAIGN_DB_URL/_USERNAME/_PASSWORD trong unicampaign-backend/.env.local.ps1
#      (gitignored, mẫu: .env.local.ps1.example) rồi chạy .\start-dev.ps1
cd unicampaign-backend
./mvnw -pl unicampaign-web -am spring-boot:run      # http://localhost:8095/api

# FE
cd unicampaign-web
npm run dev                                     # hybrid: BE thật + mock phần BE đợt 1 chưa có
```

## Chế độ API của FE (`VITE_API_MODE`)

| Mode | Gọi BE thật | Mock (MSW) |
|---|---|---|
| `mock` | — | toàn bộ |
| `hybrid` (mặc định dev) | auth, workspace, thành viên, quản trị, bảng giá, nhật ký | dashboard, chiến dịch, phê duyệt, tệp KH, cấu hình gửi tin |
| `real` (mặc định Docker) | toàn bộ | — |

## Phạm vi đợt 1

- **BE**: đăng nhập (tài khoản nội bộ + adapter VSA/CAS), refresh token, `/me`, workspace, thành viên (quy tắc SRS 3.4), ma trận vai trò–quyền, quản trị người dùng, bảng giá (khoá/áp dụng), nhật ký + xuất Excel.
- **FE**: toàn bộ màn hình — Tổng quan, Chiến dịch (danh sách, chi tiết, wizard 6 bước, A/B + nhóm đối chứng, khung giờ không gửi, bắn tin thử), Phê duyệt, Tệp khách hàng (bộ lọc thuộc tính, import file), Workspace, Thành viên, Bảng giá, Nhật ký, Quản trị (workspace, người dùng, phân quyền, cấu hình gửi tin), dark mode, responsive.
- Đợt sau: segment engine, campaign engine, gateway SMS/WhatsApp/Email/USSD, OCS/Upoint, đo chuyển đổi — xem `docs/DANH_GIA_KE_THUA_BOC.md`.
