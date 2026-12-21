# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repo layout

Monorepo for **UniCampaign / UNICAMP** — Unitel Laos' multi-channel campaign platform (rebuild of the existing Next.js LaoAds). It deliberately reuses infrastructure from the sibling project **Unitel BOC** (`D:\gboc\Unitel-BOC`, read-only reference — never edit it from here).

```
unicampaign/
├── unicampaign-backend/     Spring Boot 3.5.4 · Java 21 · Maven multi-module · PostgreSQL (own cluster)
├── unicampaign-web/         React 19 · Vite 8 · TS 6 · Tailwind v4 · TanStack Query 5 · zustand · i18next (vi/en/lo) · recharts 3
├── docs/API_CONTRACT_V1.md        ← the FE↔BE contract (read before touching either side)
├── docs/dev/                      ← detail notes moved out of this file (table below)
├── docs/tinh_nang_bo_sung.md      ← extra items from 2026-12-18, open PO questions (M*, P* ids), what is built
├── docs/datalake_mapping.md       ← Unitel Datalake field definitions ↔ snapshot columns / filter labels / staging tables, open PO questions
├── docs/DANH_GIA_KE_THUA_BOC.md   ← what was inherited from BOC + roadmap
├── docs/openapi.yaml              ← springdoc export, input of FE `gen:api`
└── docker-compose.yml             ← deployment only (not for local dev)
```

Read the matching file before you change that area:

| File | Covers |
|---|---|
| `docs/dev/features.md` | One section per feature: campaigns & segments, per-sender config and gateways (SMPP / SOAP / WhatsApp), CGGW, U-Money, alert emails, next send, journey conditions, schedule frames, tracking links, test whitelist, sending engine, notifications, data sync, subscriber snapshot, campaign groups & chains. Also where the requirement documents live |
| `docs/dev/backend.md` | Modules, env vars, DB / Flyway / PostgreSQL details, `@perm` and audit internals, contract deviations, VSA, dev seed accounts, throwaway-PostgreSQL smoke tests |
| `docs/dev/frontend.md` | Key files (`client.ts`, guards, stores, routes), shared components, design system, i18n, Windows Vite quirks |
| `docs/dev/authorization.md` | Roles, the 16 permission codes and defaults, member rules, per-request permission and user-state checks |
| `docs/dev/deployment.md` | Docker images, per-server `deploy.py`, the VPN runbook and known failures |

`SRS_UniCampaign.docx` at the repo root (gitignored) specifies this product and is the first reference for business rules. Convert it to text in a scratch dir (python-docx) and grep numbered lines (`^3\.2\.1`): it has no Word heading styles.

## Rules for every task

- **Language:** all in-product text, comments-where-needed, test `@DisplayName`s and commit messages are Vietnamese; identifiers stay English. Commit messages must NOT include a `Co-Authored-By` line (user preference).
- **Public repo:** never commit secrets or the real DB host / password (they go in gitignored `.env.local.ps1` / `.env.prod`), `/*.docx`, `/*.xlsx`, `docs/*.xlsx`, or a real `all_report_stl_new` export (subscriber PII).
- **No mock data** (user decision 2026-11-28): the FE always calls the real BE and every screen shows DB data. Where a backend source doesn't exist yet, the BE returns honest zeros / empty and the UI shows that. The only demo data is what `DevDataSeeder` writes (dev/uat). Don't reintroduce MSW or fixtures.
- **Never against production:** a BE pointed at a DB runs Flyway on first connect, and the dev/uat profiles seed demo accounts. Smoke-test on a throwaway PostgreSQL cluster (`docs/dev/backend.md`). `UNICAMPAIGN_DISPATCH_MODE` stays `WHITELIST` until the PO says otherwise: the server's segments hold real subscribers.
- **Tests never reach real services** (SMS gateway, CGGW, Meta, U-Money, SMTP): use the JDK `HttpServer` / `ServerSocket` fakes already in the test suites.
- **Result toasts:** every create / update / delete / state change / export reports through `notifyOk` / `notifyFail` in `src/lib/notify.ts` (label via `t('notify.action.…')`), never a bare `toast.success/error`.

### ⚠️ HIGH PRIORITY — committed UI changes must also update Figma (user rule 2026-12-15, timing 2026-12-17)
Whenever a screen, field, column, label, state or dialog changes in `unicampaign-web`, the Figma design must be updated to match. A UI task is not done until Figma matches.

**When:** only after the UI change is committed to git. Do not redraw Figma while the UI is still being iterated locally; local tweaks change often. Once the commit lands, update Figma from the committed code.

The screens are drawn by a local Figma dev plugin that lives outside this public repo (`D:\UniCampain\unicampaign-figma-plugin`; its README lists the plugin-API gotchas).
1. Edit the matching screen in `src/*.js`. Frames 01–06 were drawn via MCP, so patch those in `patchBase()`.
2. Run `node build.mjs`, then `node tools/mock-figma.mjs code.js <group>`.
3. Run that group in Figma Desktop: Plugins → Development → UniCampaign – vẽ màn hình.
4. Export the affected frames and check them.

If a UI change is left uncommitted, say in the reply that Figma will be updated after the commit. If Figma can't be updated after a commit, say so explicitly.

## The contract (`docs/API_CONTRACT_V1.md`)

- Base `/api/v1` (BE context-path `/api`, controllers under `/v1`). Dev BE port **8095** (BOC dev already uses 8090 — both run side by side).
- **Envelope** (kept from the old LaoAds SRS, *not* BOC's ProblemDetail): `{ success, data, message, statusCode, metaData?, requestId?, errors? }`. Paging: page index from **0**, `metaData = { totalPages, currentPage, pageSize, totalItems }`. Every success is HTTP 200, creates too.
- Headers: `Authorization: Bearer`, **`X-Workspace-Id`** (required on workspace-scoped endpoints; missing → 400 `WORKSPACE_REQUIRED`), `Accept-Language: vi|en|lo` (picks `message` language).
- Expired access token → 401 `TOKEN_EXPIRED` (FE refreshes once). Wrong old password on change-password → **400** `WRONG_PASSWORD` (not 401, so the FE doesn't auto-logout).
- `docs/openapi.yaml` (springdoc export; identical copy in `unicampaign-backend/docs/`) → `npm run gen:api` in `unicampaign-web` → `src/api/schema.ts` (generated — never hand-edit). **Nothing imports `schema.ts` yet**: FE code uses the hand-written `src/api/types.ts`, whose *Core* section mirrors the contract and whose *Đợt 2* section holds the campaign/segment/settings types. When a BE DTO changes: re-export, regenerate, then update `types.ts` by hand.

## Authorization (both sides must agree — full rules in `docs/dev/authorization.md`)

- System role `SUPER_ADMIN | USER`; SUPER_ADMIN passes every check. Workspace role `OWNER | ADMIN | MEMBER` maps to 16 permission codes through an editable matrix. A new permission code must also go into `DYNAMIC.perm` of `check-i18n.mjs`.
- The BE enforces with `@PreAuthorize("@perm.has('…')")`. The FE only hides UI (`useCan()`, `<Can>`, `RequirePermission`).
- A role can lose any permission, so "home" is never hard-coded: `/` goes to the first sidebar item the user may open, and pages hide tabs the user can't load.
- Permissions, account lock and system role are looked up per request (cached), not trusted from the JWT.
- A campaign's creator can't approve it (`SELF_APPROVAL_FORBIDDEN`), and a MEMBER may edit / pause / resume / cancel only campaigns they created. The FE mirrors both (`selfApproval.ts`, `ownership.ts` in `src/features/campaign/`).

## Frontend (`unicampaign-web/`) — details in `docs/dev/frontend.md`

```bash
npm install            # .npmrc sets legacy-peer-deps (openapi-typescript peers TS5; we use TS6 — same as BOC)
npm run dev            # :5173, /api proxied to :8095 (VITE_PROXY_TARGET) — needs a running BE
npm run build          # tsc -b && vite build (if Rolldown runs out of memory on a low-RAM machine, set RAYON_NUM_THREADS=1)
npm run lint           # 0 errors expected; ~13 react-refresh "only-export-components" warnings are accepted (shadcn-style files)
node scripts/check-i18n.mjs   # every t('key') must exist in vi/en/lo — run after adding strings (--unused lists orphans)
npm run gen:api        # ../docs/openapi.yaml → src/api/schema.ts
```

- There is no test runner. Verify UI changes against a running BE and look at the page; headless Chrome via `puppeteer-core` + the installed Chrome works for scripted checks.
- **Windows:** start Vite from a cwd spelled `d:\…` (lowercase). `D:\…` makes Vite bundle two copies of React and the page goes blank with "Invalid hook call"; restart from `d:\…` with `--force`. Don't run Vite servers whose roots are spelled differently side by side.
- Call the BE through `request<T>()` / `requestPage<T>()` / `download()` in `src/api/client.ts`. Query hooks live in `src/features/<domain>/api.ts`; workspace-scoped query keys include the workspace id, and mutations invalidate their list keys and related keys.
- Reuse `src/components/common/` (`PageHeader`, `DataTable`, `FormDialog` + `Field`, `ConfirmDialog`, `SearchInput`, `DateRangeFilter`, `StatCard`, `ChartCard`, `EmptyState`, status badges, `ConditionEditor`) and the primitives in `src/components/ui/` instead of rolling new ones.
- A new page needs its route and permission in `src/routes.tsx`, an item in `src/components/layout/nav.ts`, and `nav.<key>` in all three locales **and** in `DYNAMIC.nav` of `check-i18n.mjs`.
- Styling: always tokens (`bg-card`, `text-muted-foreground`, `bg-success-soft`…), never raw hex. Primary buttons use `--brand-600` #D24400, not `--brand-500` #F85000 (white text on #F85000 fails WCAG AA). Channel colours are fixed per channel, and every `ChartCard` offers a table view.
- i18n: one `translation` namespace per language in `src/locales/{vi,en,lo}.json` (vi = fallback). Keys built dynamically or chosen in ternaries must be listed in the `DYNAMIC` map of `check-i18n.mjs`. Never shorten a person's name for greetings.
- React 19 / react-hooks v7 lint: no `setState` inside `useEffect` to sync props or reset forms; no impure calls in render (`Date.now()` → `useState(() => Date.now())`); no components created from function calls in render (use `React.createElement`).

## Backend (`unicampaign-backend/`) — details in `docs/dev/backend.md`

```bash
./mvnw clean verify                              # build + ~400 unit tests (JUnit 5 + Mockito; no DB or Docker needed)
./mvnw -pl unicampaign-web -am spring-boot:run        # dev profile, :8095/api — non-web modules set spring-boot.run.skip, so -am is safe
./mvnw -pl unicampaign-domain test -Dtest=ClassName#method                                    # domain has no internal deps
./mvnw -pl unicampaign-web -am test -Dtest=JwtUtilTest -Dsurefire.failIfNoSpecifiedTests=false   # infra/api/web tests
.\start-dev.ps1                                  # Windows; loads gitignored .env.local.ps1 (template: .env.local.ps1.example); tees to logs/be-*.log
./scripts/export-openapi.sh [port]               # running BE → unicampaign-backend/docs/openapi.yaml; copy to ../docs/openapi.yaml, then FE `npm run gen:api`
```

- Modules (`com.unitel.unicampaign`): `domain` (entities, repositories, services, `ErrorCode`, ports; no spring-web), `api` (controllers, DTOs, `@perm`; depends on `domain`), `infra` (jobs, gateway clients, Flyway migrations, caches; depends on `domain`), `web` (app, security, exception handler, `application*.yml`, `messages*.properties`; depends on `api` + `infra`), and `hive-shaded` (pom only: the re-shaded Hive JDBC driver `infra` uses).
- Endpoint pattern (see `MemberController`): `@RequestMapping(ApiPaths.V1 + "…")`, `@PreAuthorize` with `hasRole('SUPER_ADMIN')` and/or `@perm.*`, `@Auditable(...)` on mutations, return `ApiResponse.ok(dto)` / `ApiResponse.page(page, Dto::from)`. Business errors: throw `UniCampaignException` with an `ErrorCode` and a Vietnamese default message. Keep `messages.properties` + `_vi` / `_en` / `_lo` in sync; parameterised messages need `''` for a literal quote.
- Migrations: never edit an applied `V*` file — add a new version. Objects keep the `LADS_` prefix and are never double-quoted; one `LADS_<TABLE>_SEQ` + `@SequenceGenerator(allocationSize = 1)` per table; `TIMESTAMPTZ` for `Instant`; `TEXT` for long strings, never `@Lob` on a `String`; partial unique indexes for "at most one" rules.
- PostgreSQL pitfalls: a null `Instant` in JPQL `(:p IS NULL OR …)` fails (42P18), so pass sentinel bounds; bind raw-SQL times as UTC `OffsetDateTime`; `@Transactional(readOnly = true)` really is read-only.
- The BE must start while the DB is down: new DB-touching startup code hangs off `DatabaseReadyEvent` (or is try/catch-wrapped). Repositories bootstrap lazily, so **add every new repository to `RepositoryQueryValidationTest`**.

## Deployment — details in `docs/dev/deployment.md`

`docker-compose.yml` builds the prod images. Per-server deploys live in the gitignored `deploy/server-<IP>/` and run through `python deploy.py`: Claude builds while it has internet, the user runs the VPN part, then Claude reads `dist/logs/` and reports. Follow the runbook in `docs/dev/deployment.md`.
