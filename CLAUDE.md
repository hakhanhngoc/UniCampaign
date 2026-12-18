# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repo layout

Monorepo for **UniCampaign / UNICAMP** — Unitel Laos' multi-channel campaign platform (rebuild of the existing Next.js LaoAds). It deliberately reuses infrastructure from the sibling project **Unitel BOC** (`D:\gboc\Unitel-BOC`, read-only reference — never edit it from here).

```
unicampaign/
├── unicampaign-backend/     Spring Boot 3.5.4 · Java 21 · Maven multi-module · PostgreSQL (own cluster)
├── unicampaign-web/         React 19 · Vite 8 · TS 6 · Tailwind v4 · TanStack Query 5 · zustand · i18next (vi/en/lo) · recharts 3
├── docs/API_CONTRACT_V1.md        ← the FE↔BE contract (read before touching either side)
├── docs/DANH_GIA_KE_THUA_BOC.md   ← what was inherited from BOC + roadmap
├── docs/openapi.yaml              ← springdoc export, input of FE `gen:api`
└── docker-compose.yml             ← deployment only (not for local dev)
```

The **source requirements** (SRS_LAOADS.docx ~67MB, the project-management sheet, …) are not in this repo: on the dev machine they live under `D:\laoads\docs\` (mostly `requirements/`). `D:\laoads` is a *separate* repo — the LaoAds-named codebase. UniCampaign was cut from its commit `f301e72` (2026-11-15); LaoAds moved further afterwards (per-sender config — since ported, see V7 — Audience API, content params…) — not a checkout of this one. Never copy the documents in here: `/*.docx`, `/*.xlsx` and `docs/*.xlsx` are gitignored because the PM sheet contains a VSA ticket URL and a password-like string, and the repo is public. To read them, convert to text in a scratch dir (python-docx / openpyxl); the SRS has no Word heading styles, so grep numbered lines (`^3\.2\.1`) to navigate. The exception is **`SRS_UniCampaign.docx`** (SRS-UNICAMP-V1, 28/11/2026, UC-01…UC-23) at the repo root, also gitignored: it specifies *this* product and is the first reference for business rules. `docs/tinh_nang_bo_sung.md` tracks the 20 extra items from 2026-12-18, with the open PO questions and what is already built.

**All in-product text, comments-where-needed, test `@DisplayName`s and commit messages are Vietnamese**; identifiers stay English. Commit messages must NOT include a `Co-Authored-By` line (user preference).

## The contract (`docs/API_CONTRACT_V1.md`)

- Base `/api/v1` (BE context-path `/api`, controllers under `/v1`). Dev BE port **8095** (BOC dev already uses 8090 — both run side by side).
- **Envelope** (kept from the old LaoAds SRS, *not* BOC's ProblemDetail): `{ success, data, message, statusCode, metaData?, requestId?, errors? }`. Paging: page index from **0**, `metaData = { totalPages, currentPage, pageSize, totalItems }`.
- Headers: `Authorization: Bearer`, **`X-Workspace-Id`** (required on workspace-scoped endpoints; missing → 400 `WORKSPACE_REQUIRED`), `Accept-Language: vi|en|lo` (picks `message` language).
- Expired access token → 401 `TOKEN_EXPIRED` (FE refreshes once). Wrong old password on change-password → **400** `WRONG_PASSWORD` (not 401, so the FE doesn't auto-logout).
- `docs/openapi.yaml` (springdoc export; identical copy in `unicampaign-backend/docs/`) → `npm run gen:api` in `unicampaign-web` → `src/api/schema.ts` (generated — never hand-edit). **Nothing imports `schema.ts` yet**: FE code uses the hand-written `src/api/types.ts`, whose *Core* section mirrors the contract and whose *Đợt 2* section holds the campaign/segment/settings types. When a BE DTO changes: re-export, regenerate, then update `types.ts` by hand.

## Authorization model (both sides must agree)

- **System role** on the user: `SUPER_ADMIN | USER`. SUPER_ADMIN passes every check, even without workspace membership.
- **Workspace role** on membership: `OWNER | ADMIN | MEMBER`, mapped to 16 permission codes via an editable matrix (`WORKSPACE_VIEW/UPDATE`, `MEMBER_ADD`, `MEMBER_MANAGE`, `CAMPAIGN_VIEW/CREATE/UPDATE/SUBMIT/APPROVE/CANCEL/DELETE`, `SEGMENT_VIEW/MANAGE`, `SECRET_KEY_MANAGE`, `REPORT_VIEW`, `AUDIT_VIEW`). Defaults are in the contract §2; since V6 (PO decision 2026-11-28) `MEMBER_ADD` = add members, `MEMBER_MANAGE` = change role / remove, and by default only OWNER has `MEMBER_MANAGE` + `WORKSPACE_UPDATE`. V14 (SRS UC-20, 2026-12-18) split `SEGMENT_VIEW` from `CAMPAIGN_VIEW`, `CAMPAIGN_CANCEL` from `CAMPAIGN_UPDATE` and `AUDIT_VIEW` from `REPORT_VIEW`: OWNER 16, ADMIN 13, MEMBER 8. A new permission code must also go into `DYNAMIC.perm` of `check-i18n.mjs`.
- A campaign's creator can't approve/reject it (403 `SELF_APPROVAL_FORBIDDEN`) unless SUPER_ADMIN; the FE mirrors this in `src/features/campaign/selfApproval.ts`.
- A workspace MEMBER may edit, pause, resume and cancel only campaigns they created (SRS BR-08.9 / BR-20.4), whatever the matrix grants: the controller passes `@perm.ownCampaignsOnly()` into `CampaignService` (403 `FORBIDDEN`, key `error.FORBIDDEN.campaignOwner`); the FE mirrors it in `src/features/campaign/ownership.ts`.
- Member rules (SRS 3.4): only an OWNER may grant/revoke OWNER; nobody changes their own role; OWNER can't be removed; you can't remove yourself; no duplicate membership. Since 2026-12-18 (409s): a locked account can't be added or made a new workspace's OWNER (`MEMBER_USER_LOCKED`); an email/phone matching more than one account is rejected rather than picking one (`MEMBER_IDENTIFIER_AMBIGUOUS`); the last ACTIVE OWNER can't be demoted, not even by SUPER_ADMIN (`LAST_OWNER`).
- The FE hides UI by permission (`useCan()`, `<Can>`, `RequirePermission`) — that is UX only; the BE enforces with `@PreAuthorize("@perm.has('…')")`.
- Every screen follows the editable matrix, so a role can lose any permission: "home" is never hard-coded. Route `/` (`HomeRedirect`) goes to `firstAllowedPath()` in `nav.ts` — the first sidebar item the user may open (`/dashboard` needs `REPORT_VIEW`; the price list needs nothing). Login, workspace select/switch, VSA callback and the 403/404 "back" links all navigate to `/`. Pages hide tabs the user can't load (e.g. the campaign Report tab without `REPORT_VIEW`) instead of showing an endless skeleton (QA DEV-103/104).
- Permissions are resolved per request, not carried in the token: the JWT holds only `id`/`username`/`systemRole`/`sid`, and `PermissionEvaluator` looks up the caller's ACTIVE membership in an ACTIVE workspace, then maps role → permissions through the Caffeine cache `auth.role-permissions` (5-min TTL, evicted when the matrix is edited).
- The token's `sr` (system role) claim is **not trusted** either: `JwtAuthenticationFilter` reads status + system role per request via `UserStateService` (cache `auth.user-state`, 60 s TTL, evicted when an SA locks a user or changes their system role), so a lock or demotion bites on the next request (401 for a locked user). When the DB is unreachable it falls back to the claims behind a circuit breaker: the first failed lookup opens a 10 s window in which the filter doesn't wait for Hikari's ~5 s timeout; afterwards a single request probes again. To test DB-down behaviour, use users whose state isn't cached yet (login doesn't fill that cache).
- `CacheConfig` wraps the cache manager in `TransactionAwareCacheManagerProxy`, so evictions run after commit.
- "Workspace" replaces the old LaoAds "company": created by SUPER_ADMIN, no approval flow, no LaoCRM. Login is **VSA** (Viettel CAS-style SSO) + local accounts; LaoID is not used.

## Frontend (`unicampaign-web/`)

```bash
npm install            # .npmrc sets legacy-peer-deps (openapi-typescript peers TS5; we use TS6 — same as BOC)
npm run dev            # :5173, /api proxied to :8095 (VITE_PROXY_TARGET) — needs a running BE
npm run build          # tsc -b && vite build (if Rolldown runs out of memory on a low-RAM machine, set RAYON_NUM_THREADS=1)
npm run lint           # 0 errors expected; ~13 react-refresh "only-export-components" warnings are accepted (shadcn-style files)
node scripts/check-i18n.mjs   # every t('key') must exist in vi/en/lo — run after adding strings (--unused lists orphans)
npm run gen:api        # ../docs/openapi.yaml → src/api/schema.ts
```
There is no test runner in the FE. Verify UI changes against a running BE (local PostgreSQL or a throwaway cluster, see ⚠️ in Backend) and look at the page; headless Chrome via `puppeteer-core` + the installed Chrome works for scripted checks.

The Vite dev proxy strips the `Origin` header on `/api` (same-origin via proxy) — otherwise the BE's CORS filter 403s whenever Vite auto-increments to a port outside the whitelist (BOC hit this as troubleshooting #3).

### ⚠️ HIGH PRIORITY — committed UI changes must also update Figma (user rule 2026-12-15, timing 2026-12-17)
Whenever a screen, field, column, label, state or dialog changes in `unicampaign-web`, the Figma design must be updated to match. A UI task is not done until Figma matches.

**When:** only after the UI change is committed to git. Do not redraw Figma while the UI is still being iterated locally; local tweaks change often. Once the commit lands, update Figma from the committed code.

The screens are drawn by a local Figma dev plugin that lives outside this public repo (`D:\UniCampain\unicampaign-figma-plugin`; its README lists the plugin-API gotchas).
1. Edit the matching screen in `src/*.js`. Frames 01–06 were drawn via MCP, so patch those in `patchBase()`.
2. Run `node build.mjs`, then `node tools/mock-figma.mjs code.js <group>`.
3. Run that group in Figma Desktop: Plugins → Development → UniCampaign – vẽ màn hình.
4. Export the affected frames and check them.

If a UI change is left uncommitted, say in the reply that Figma will be updated after the commit. If Figma can't be updated after a commit, say so explicitly.

### No mock data (user decision 2026-11-28)
MSW, `src/mocks/`, `public/mockServiceWorker.js`, `.env.mock`, `dev:mock` and `VITE_API_MODE` were **removed**: the FE always calls the real BE and every screen shows DB data. Don't reintroduce fixtures or fake numbers; where a backend source doesn't exist yet (sending engine, OCS/BI sync — đợt 3) the BE returns honest zeros/empty and the UI shows that. The only "demo" data is what `DevDataSeeder` writes into the DB (dev/uat profiles). Hooks for campaigns, approvals, segments, dashboard and sending settings live in `src/features/campaign/api.ts`.

**Starting Vite on Windows:** start it from a cwd spelled `d:\…` (lowercase, as the VS Code terminal and `Set-Location 'd:\…'` give). Git Bash `cd /d/…` yields `D:\…`. The `@` alias (`import.meta.dirname`) and Vite's root then spell the same files differently, so Vite 8's dep optimizer bundles **two copies of React** and the page goes blank with "Invalid hook call". If that happens, restart from `d:\…` with `--force`.

Every Vite server shares the `node_modules/.vite` cache. A server whose root is spelled differently re-optimizes that cache under the others, so don't run such servers side by side.

### Key files
- `src/api/client.ts` — axios: adds JWT, `X-Workspace-Id` (from `useUiStore`), `Accept-Language`; unwraps the envelope into `ApiError(status, statusCode, message, errors)`; single-flight refresh on 401 `TOKEN_EXPIRED`, then `forceLogout()` → `/login?redirect=`. Use `request<T>()` / `requestPage<T>()` (returns `{items, meta}`) / `download()`; `cleanParams()` drops empty/NaN params (`NaN != null` is true — don't rely on `!= null`). A 403 on a request carrying `X-Workspace-Id` fires `WORKSPACE_FORBIDDEN_EVENT`; `RequireAuth` then refetches `/me` and, if the open workspace is gone, toasts `errors.workspaceRevoked` before redirecting.
- `src/api/queryClient.ts` — no retry on 4xx, one retry otherwise, `staleTime` 30s.
- `src/lib/notify.ts` — every create / update / delete / state change (approve, lock, enable, archive…) and export reports its result here, never through a bare `toast.success/error` (user rule 2026-12-17). `notifyOk(action, detail?)` shows "<action> thành công". `notifyFail(action, error)` shows "<action> thất bại" with "Nguyên nhân: …": the BE message plus field errors, and the request id on 5xx. Pass the label as `t('notify.action.…')` at the call site so `check-i18n` sees the key. Inline form errors stay, and the toast comes on top of them. Test results (connection, test send, test charge) and sync-run toasts keep their own wording.
- `src/stores/auth.ts` (`unicampaign_auth`: tokens + user) and `src/stores/ui.ts` (`unicampaign_ui`: workspaceId, sidebar, theme). Switching workspace must `removeQueries` for everything except `me`/`auth` (see `WorkspaceSwitcher`, `SelectWorkspacePage`).
- `src/features/<domain>/api.ts` — TanStack Query hooks per domain; workspace-scoped query keys include the workspace id. Mutations invalidate their list keys + related keys (e.g. member changes also invalidate `['workspace', id]`; role-matrix changes invalidate `me`).
- `src/features/auth/permissions.tsx` — `useCurrentWorkspace()`, `useCan()`, `useIsSuperAdmin()`, `<Can>`.
- `src/components/layout/guards.tsx` — `RequireAuth` (token → `/me` → valid workspace, auto-selects when the user has exactly one) and `RequirePermission`.
- `src/routes.tsx` — every page is lazy-loaded; route-level permission is declared here. A new page also needs an item (with `perm`/`superAdmin`) in `src/components/layout/nav.ts`, and `nav.<key>` in all three locales **and** in `DYNAMIC.nav` of `check-i18n.mjs` (the sidebar uses `` t(`nav.${key}`) ``).
- `src/components/common/` — reuse these instead of rolling new ones: `PageHeader`, `DataTable` (pagination, checkbox selection with `isRowSelectable`, and an STT column by default: pass `numbered={false}` when a table already numbers its rows, e.g. a rank. Auto-layout tables let headers wrap instead of scrolling sideways), `FormDialog` + `Field`, `ConfirmDialog`, `SearchInput` (debounced), `DateRangeFilter` (every time filter: 1 / 7 / 30-day presets + a two-month range calendar, no future days; `clearable` for lists, `maxDays` where the BE caps the range — 90 on the dashboard and the audit log, 365 on the campaign report tab; `lastDays(n)` in `src/lib/dateRange.ts`), `StatCard`, `ChartCard` (chart ↔ table toggle), `EmptyState`, status badges + `CHANNEL_META` in `status.tsx`, filter conditions in `ConditionEditor.tsx` (`ConditionRows`, `SqlPreview` with `scope: 'segment' | 'journey'`, read-only `ConditionSummary`; helpers `isComplete` / `MAX_CONDITIONS` in `src/lib/conditions.ts`). Its operator lists per data type mirror `ALLOWED` in `SegmentSqlBuilder`.
- `src/components/ui/` — shadcn-style primitives on the unified `radix-ui` package (`Slot.Root`, `Dialog`, …). `SheetContent` = right-side drawer built on Dialog.

### Design system (`src/index.css`)
- Brand from the Unitel logo: `--brand-500 #F85000` (accents, focus ring, active nav, charts). Primary buttons use `--brand-600 #D24400` because white text on #F85000 is only 3.4:1 (fails WCAG AA); #D24400 is 4.58:1. Don't swap them.
- Tokens are CSS variables mapped through `@theme inline`; dark mode = `.dark` class on `<html>` (set pre-render in `index.html` from `unicampaign_theme`). Always use tokens (`bg-card`, `text-muted-foreground`, `bg-success-soft`…), never raw hex in components.
- Fonts: Inter Variable + **Noto Sans Lao Variable** fallback (Inter has no Lao glyphs).
- Charts follow the dataviz rules: single axis only, single-series charts use `--series-brand`, channel colours are **fixed per channel** (`--series-1..4` = SMS/Email/WhatsApp/USSD, validated for CVD on `#fff` and `#17181c`), legend whenever ≥2 series, and every `ChartCard` offers a table view (needed because two light-mode series colours are < 3:1).

### i18n
Single `translation` namespace per language in `src/locales/{vi,en,lo}.json` (vi = fallback). `scripts/check-i18n.mjs` scans static `t('…')` keys; keys built dynamically (`` t(`campaignStatus.${s}`) ``) or chosen inside ternaries must be listed in its `DYNAMIC` map — add new enums there. Lao text is a best-effort translation and needs native review. Number/percent formatting goes through `src/lib/format.ts` (`Intl` with `LOCALE_MAP`); relative time uses `Intl.RelativeTimeFormat` because date-fns has no Lao locale. Never shorten a person's name for greetings — Lao names put the given name first, Vietnamese last.

### React 19 / react-hooks v7 lint rules that bite
- No `setState` inside `useEffect` to sync props/reset forms: derive (`edits ?? serverData`), adjust state during render (see `SearchInput`), reset in the event handler, or mount the dialog only while open (see `CreateSegmentDialog`).
- No impure calls in render (`Date.now()` → `useState(() => Date.now())`).
- Don't create components from function calls in render (`const I = actionIcon(t); <I/>` at component top level fails) — use `React.createElement(actionIcon(t), props)`.

## Backend (`unicampaign-backend/`)

Reuses BOC's backend infrastructure — see BOC's CLAUDE.md "Critical: schema sharing & resilience patterns" for the reasoning behind each piece.

```bash
./mvnw clean verify                              # build + ~200 unit tests (JUnit 5 + Mockito; no DB or Docker needed)
./mvnw -pl unicampaign-web -am spring-boot:run        # dev profile, :8095/api — non-web modules set spring-boot.run.skip, so -am is safe
./mvnw -pl unicampaign-domain test -Dtest=ClassName#method                                    # domain has no internal deps
./mvnw -pl unicampaign-web -am test -Dtest=JwtUtilTest -Dsurefire.failIfNoSpecifiedTests=false   # infra/api/web tests
.\start-dev.ps1                                  # Windows; loads gitignored .env.local.ps1 (template: .env.local.ps1.example); tees to logs/be-*.log
./scripts/export-openapi.sh [port]               # running BE → unicampaign-backend/docs/openapi.yaml; copy to ../docs/openapi.yaml, then FE `npm run gen:api`
```

Outside `unicampaign-domain`, a single test needs `-am`: the sibling SNAPSHOT modules aren't in `~/.m2`, so plain `-pl` can't resolve them (installing them instead invites the stale-JAR pitfall `start-dev.ps1` warns about). With `-am`, add `-Dsurefire.failIfNoSpecifiedTests=false` or surefire fails in the upstream modules that don't contain the test. springdoc runs while the DB is down, so export the spec against an unreachable DB URL (see ⚠️ below) — with the **dev** profile: `application-prod.yml` disables `/v3/api-docs` and Swagger UI (QA DEV-105, they 404 in prod). Ignore the export script's own comment about copying into `unicampaign-web/`: `gen:api` reads the repo-root `docs/openapi.yaml`.

Modules (`com.unitel.unicampaign`) — `infra` and `api` each depend only on `domain`; `web` depends on both:
- `unicampaign-domain` — entities, repositories, services, `PermissionEvaluator` + `RolePermissionService`, `ErrorCode` / `UniCampaignException`, the `@Auditable` annotation, `CacheNames`, the `VsaClient` port. No spring-web dependency.
- `unicampaign-infra` — `DatabaseBootstrap`, Caffeine `CacheConfig`, `SchedulingConfig` (no-op Flyway startup strategy), `CasVsaClient`, `RefreshTokenCleanupJob`, Flyway `db/migration`, the Quartz sync scheduler, and the source JDBC drivers (ojdbc8, MariaDB, Hive) at runtime scope.
- `unicampaign-hive-shaded` — pom only, no `src`: re-shades `hive-jdbc:4.0.1:standalone` without its bundled `org.slf4j` and StAX service files, which otherwise break Logback/Hibernate at startup (copied from BOC `boc-hive-shaded`). Its jar only exists after `package`, so `spring-boot:run -am` and reactor `test` runs have no Hive driver — use the packaged jar to test Hive sources. The BE `Dockerfile` copies its pom.
- `unicampaign-api` — controllers + DTOs, the `ApiResponse` envelope, and in `api/common` the `@perm` bean (`PermissionGuard`), request-scoped `WorkspaceContext`, `CurrentUser`, `PageParams`, `@WorkspaceScoped`.
- `unicampaign-web` — `UniCampaignApplication`, security (JWT filter, `EnvelopeAuthHandler`), `GlobalExceptionHandler`, `AuditAspect`, request-id / workspace-header filters, both DataSource beans, `StartupValidator`, `DevDataSeeder`, health, `application*.yml`, `messages*.properties`.

| Env var | Notes |
|---|---|
| `UNICAMPAIGN_DB_URL` / `_USERNAME` / `_PASSWORD` | dev defaults to a **local** PostgreSQL (`jdbc:postgresql://localhost:5432/unicampaign`, user `postgres`; create it once with `createdb -U postgres unicampaign`); uat/prod have no defaults. No password default anywhere; never commit the real cluster's host or password (public repo) — they go in `.env.local.ps1` / `.env.prod` |
| `UNICAMPAIGN_DB_SCHEMA` | default `public`; **lowercase only** (Flyway quotes the name, Hibernate doesn't). Also sets both pools' `search_path` (Hikari `schema`) for raw SQL |
| `UNICAMPAIGN_JWT_SECRET` | ≥ 32 bytes; only the dev profile has a default |
| `UNICAMPAIGN_SECRETS_KEY` | AES-GCM key for secrets stored in the DB (sender gateway passwords, `SecretCipher`). Empty → derived from the JWT secret with a startup warning. Set it before the first gateway password is saved — changing it (or the JWT secret it falls back to) makes stored passwords undecryptable, so they must be re-entered |
| `UNICAMPAIGN_CORS_ALLOWED_ORIGINS` | required in prod (dev allows localhost:5173–5175) |
| `UNICAMPAIGN_VSA_ENABLED` / `_CAS_URL` / `_SERVICE_URL` | VSA off by default |
| `SERVER_PORT` | dev default **8095** — 8091 is permanently taken on the dev machine by an unrelated Java app |

- **DB = UniCampaign's own PostgreSQL cluster** (user decision 2026-11-27: no longer shared with BOC's Oracle; two nodes behind a VIP — always connect to the VIP). `PostgreSQLDialect` is set explicitly on purpose: without it Hibernate can't pick a dialect while the DB is down and startup fails — ignore the HHH90000025 "does not need to be specified" warning.
- **Naming**: objects keep the historical `LADS_` prefix (it's in every `@Table`/`@SequenceGenerator`); unquoted identifiers fold to lowercase, so never double-quote names in migrations. Flyway history `lads_flyway_history`, `baseline-on-migrate` (baseline 0), `clean-disabled: true` in every profile.
- **Migrations**: never edit an applied `V*` file — add a new version. (V1/V2 were rewritten for PostgreSQL in place because no real DB had applied them.) The dev profile runs `flyway.repair()` before migrating, so in dev an edited file only gets its checksum re-synced (the change never runs) while UAT/prod fail validation. Patterns to keep: one `LADS_<TABLE>_SEQ` per table + `@SequenceGenerator(allocationSize = 1)` (no IDENTITY/SERIAL); `TIMESTAMPTZ` for `Instant`, always set by the app; `BOOLEAN`; `TEXT` for long strings — never `@Lob` on a `String` (on PostgreSQL that maps to a large object); partial unique indexes for "at most one" rules (`LADS_PQ_ONE_LOCKED_UX`).
- **PostgreSQL pitfalls already hit**: in JPQL, `(:p IS NULL OR …)` works for String/Long/enum params but fails for a null `Instant` (42P18 "could not determine data type of parameter") — pass sentinel bounds instead (see `AuditService`). Raw SQL (`AuditWriter`, which swallows errors into a warn log): `nextval('SEQ')`, bind `OffsetDateTime` in UTC — a `LocalDateTime` is read in the session time zone (the JVM's, +07:00) and lands 7 h off. `@Transactional(readOnly = true)` is enforced (`BEGIN READ ONLY`), unlike Oracle — no writes in such methods.
- **Starts while the DB is down** (copied from BOC — do not regress): Hikari `initialization-fail-timeout: -1` + fail-fast timeouts on both pools, lazy JPA repositories, `DatabaseBootstrap` pings every 30s, runs `flyway.migrate()` once reachable, then publishes `DatabaseReadyEvent`. The dev seeder (`DevDataSeeder`) listens to that event — unlike BOC, whose seeder runs before migration and fails on a fresh DB. New DB-touching startup code must hang off the same event (or be try/catch-wrapped).
- Full `/actuator/health` is 503 while the DB is down (by design) → container healthchecks use `/actuator/health/liveness`.
- ⚠️ Pointing a running BE at the real cluster **runs Flyway on first connect**, and the dev/uat profiles also seed the demo accounts (`superadmin/superadmin`…) — never run them against production data. To start without any DB, use an unreachable URL (`UNICAMPAIGN_DB_URL=jdbc:postgresql://127.0.0.1:1/none`). To smoke-test for real, use a throwaway cluster from the local PG install (`initdb -D <scratch> -A trust -U postgres`, `pg_ctl -o "-p 55432" -l <log> start`, `createdb`) or Testcontainers `postgresql` (wired in the pom, unused). On Windows, redirect `pg_ctl start` output to a file — piping it hangs the shell because the server inherits the pipe; even `*>` redirection can hang PowerShell, so `Start-Process pg_ctl … -RedirectStandardOutput` is the reliable form. On the dev machine Docker Desktop publishes `127.0.0.1:55432` for the QA container `unicampaign-pg-dev`; a throwaway cluster started on 55432 then binds only `::1`, so pick another port (e.g. 55441). V1/V2, the seeder and every endpoint group passed that way on PostgreSQL 18 (2026-11-27, also with a non-`public` schema); **not yet run against the real cluster**.
- Repositories bootstrap lazily, so JPQL errors would only surface on first request — `RepositoryQueryValidationTest` builds the metamodel without a DB and compiles every `@Query`/derived query; **add every new repository to it**. `MethodSecurityPropagationTest` locks in that `@perm` 400s pass through `@PreAuthorize`.
- `@perm.has(p)` / `hasForPath(#id, p)` read `X-Workspace-Id` (missing → 400 `WORKSPACE_REQUIRED`, non-numeric → 400 `INVALID_PARAM`; `hasForPath` also 400s when it ≠ the path `{id}`); `hasIn(#id, p)` / `isMemberOf(#id)` use the path id and ignore the header. A LOCKED workspace → 403 for non-admins.
- Endpoint pattern (see `MemberController`): `@RequestMapping(ApiPaths.V1 + "…")`, `@PreAuthorize` with `hasRole('SUPER_ADMIN')` and/or `@perm.*`, `@Auditable(...)` on mutations, return `ApiResponse.ok(dto)` / `ApiResponse.page(page, Dto::from)`. `@WorkspaceScoped` only documents the header in OpenAPI; `@perm` does the enforcing. Business errors: throw `UniCampaignException` with an `ErrorCode` and a Vietnamese default message; `GlobalExceptionHandler` takes the HTTP status from the enum and translates `error.<CODE>` (or the `withKey(…)` key) by `Accept-Language`.
- `@Auditable` SpEL exposes `#result` (envelope data), `#currentUser`, `#workspaceHeader`; `detailJson` masks keys containing password/token/secret/ticket. Only workspace/member actions record `workspaceId`, so OWNERs don't see system-admin actions (SRS BR-17.1: `/admin/workspaces` create / lock / unlock record none). Duplicating a campaign logs `CREATE` (BR-17.5). The audit list/export reject `to − from` > 90 days (BR-17.6; either bound empty = no limit).
- Since V4 the audit log also records **failed** operations (`STATUS` SUCCESS/FAILED + `ERROR_CODE` = the client's `statusCode`), including 403s from `@PreAuthorize` and 400s from `@perm`. That only works because `AuditAspect` is ordered `HIGHEST_PRECEDENCE + 10`: after `ExposeInvocationInterceptor` (it binds `@annotation(auditable)`) and before the `@PreAuthorize` interceptor — `AuditAspectOrderTest` locks this in. `summary` texts are fixed Vietnamese strings stored at write time, so they don't follow the UI language.
- Keep `messages.properties` + `_vi` / `_en` / `_lo` in sync; parameterised messages need `''` for a literal quote.
- Contract deviations the FE already handles: extra codes (the "Bổ sung" group in `ErrorCode.java`) `USER_LOCKED` 403, `DB_UNAVAILABLE` 503, `VSA_UNAVAILABLE` 503, `EXPORT_TOO_LARGE` 400 (returned as a JSON envelope *inside the blob* — `download()` parses it), `METHOD_NOT_ALLOWED` 405; every success is HTTP 200 (creates too); removing a member sets `REVOKED` and re-adding reactivates the same row; usernames are lowercased; workspace codes uppercased; BE minimum password length is 6 (FE asks for 8); paging params are clamped, not rejected.
- VSA: CAS 2.0 `serviceValidate`; the VSA user must already exist locally (else 403 `VSA_USER_NOT_PROVISIONED`); `service` must start with the configured service-url. FE callback route: `/auth/vsa/callback`.
- Dev seed (dev/uat only): `superadmin/superadmin`, `owner_bsd/owner`, `admin_bsd/admin`, `member_bsd/member`; workspaces `BSD`, `BCD` (BCD has no owner); a DRAFT price quote covering all 13 action types. Idempotent. The login page does not list them, not even in dev builds: since 2026-12-17 it looks the same as production (user decision).
- The read-only Hikari pool (`readOnlyDataSource` / `readOnlyJdbc` JdbcTemplate beans) is configured for future OCS/segment reads but nothing uses it yet.
- **Đợt 2 (V3, 2026-11-28) — campaigns, segments, sending settings**:
  - Packages `domain/{settings,segment,campaign}`, controllers in `api/{settings,segment,campaign}`. DTO field names mirror `src/api/types.ts`; the state machine copies what the old mock did (see `CampaignService` javadoc).
  - Nested campaign structures (action groups, schedule, goal, history) and segment conditions are **JSONB** via `@JdbcTypeCode(SqlTypes.JSON)` on records. A record component named `isControl` keeps that JSON name. Replace the list (`addHistory`) instead of mutating it so dirty checking sees the change.
  - Campaign codes come from their own `LADS_CAMPAIGN_CODE_SEQ`: the INSERT needs `CODE`, and `nextval` fails inside `readOnly` transactions.
  - QUERY segments: `SegmentSqlBuilder` turns conditions into a WHERE over the newest day of `lads_subscriber_snapshot` (see Subscriber snapshot below). Columns come only from the `SegmentAttribute` whitelist and every value is bound. After commit, `SegmentBuildListener` materialises `LADS_SEGMENT_MEMBER` asynchronously (BUILDING → READY/FAILED). `SegmentBuildRecovery` (infra) rebuilds stuck ones on `DatabaseReadyEvent`. With no snapshot day loaded, estimates and builds count 0.
  - FILE segments: `POST /segments/import`, multipart. `SegmentFileParser` reads csv/xls and streams xlsx with SAX, so large files don't fill the heap. `IsdnNormalizer` turns numbers into `856…`. Since V13 the import stores row / duplicate / invalid counts, returned as `importStats` (null for QUERY segments and older imports).
  - `CampaignLifecycleJob` (infra, every minute) moves SCHEDULED → RUNNING → COMPLETED by time, and PAUSED past `endAt` → COMPLETED.
  - Lifecycle rules from SRS UniCampaign 2.4.2 (2026-12-18): only campaigns that never ran can be deleted (`CampaignRunState.hasEverRun` reads the history; DTOs expose `deletable` so the FE doesn't repeat the rule); the job cancels PENDING_APPROVAL campaigns past `endAt` (history `CANCEL` by `system`); approving or resuming a campaign past `endAt` moves it at once (CANCELLED / COMPLETED, by `system`) and then returns 409 `CAMPAIGN_LOCKED` (`.expired` / `.resumeExpired`). Those methods use `@Transactional(noRollbackFor = UniCampaignException.class)` so the move commits, and the FE campaign mutations invalidate `onSettled` so the new status shows after the error.
  - **No sending engine yet** (đợt 3): delivery stats, reports and dashboard send metrics are 0, and test-send returns FAILED "chưa kết nối gateway".
  - Expected cost (SRS BR-06.6, contract §19) is computed only in the BE: `CampaignCostCalculator` + `SmsParts` (160 / 153 on the display text) + `ScheduleRuns` (runs of every frame between `startAt` and `endAt` in Lao time; EVENT or an open-ended RECURRING campaign counts 1 cycle, `perCycle`). Prices come from the LOCKED quote; with none every price is 0 and nothing is blocked. Saving and duplicating recompute `expectedCost` **and** `budget.expected` (the FE value is ignored); submit / approve don't. The wizard's review step calls `POST /campaigns/cost-estimate` (`useCostEstimate`, `CostBreakdown.tsx`) and keeps no formula of its own. On submit, `budget.max` > 0 below the expected cost → 400 `budget.max`. The time fee is added once per action per group — a literal reading of the SRS, pending PO (M7 in `docs/tinh_nang_bo_sung.md`).
  - Segment subtraction and excluded campaigns (V17, contract §20). A `SUBTRACT` segment (`source = SEGMENT`) = members of base segment A not in any of up to 20 segments B, all READY in the same workspace. It is built like QUERY (`SegmentService.BUILT_TYPES`, async `NOT EXISTS` over `LADS_SEGMENT_MEMBER`) and is a one-off snapshot: `subtractSource` keeps the ids and names. Rebuilding a FAILED one re-checks A / B and ignores `conditions`.
  - `Campaign.excludeCampaignIds` (JSONB) holds up to 20 campaigns from **any** workspace. On save only ids new to the list must be RUNNING; stored ids stay after those campaigns end. `null` keeps the list. Detail DTOs carry `excludeCampaigns` (`CampaignRef`, built in `CampaignController.detail`). `GET /campaigns/exclusion-candidates` lists RUNNING campaigns system-wide. Nothing removes recipients yet: the đợt-3 engine must check, before each send, the targets of the excluded campaigns that are still RUNNING.
  - Standard goals and dashboard export (V18, contract §21). `LADS_GOAL_CATEGORY` is one system-wide catalogue (SUPER_ADMIN adds / edits / enables, never deletes; `code` is fixed after creation so the đợt-3 engine / BI can key on it). A campaign stores `goal.categoryId` in the goal JSON: only an id new to the campaign must be enabled, a stored one survives disabling. Detail DTOs carry `goalCategory`. `GET /dashboard/export` (`DashboardExcelService`) writes the 5-sheet workbook of BR-04.6 with `dashboard.xlsx.*` headers; business metrics stay 0 / empty and Top 5 ROI is headers-only until the engine records spend.
  - QA round 1 (V4–V6, 2026-11-29): campaign names are unique per workspace, case-insensitive (409 `CAMPAIGN_NAME_DUPLICATE`; duplicates get "(bản sao n)"); TEST campaigns need `testLimit` 1..1000 (V5 column `TEST_LIMIT`, the wizard leaves it empty on purpose); EVENT campaigns need `eventTemplate` (V5 `EVENT_TEMPLATE`); an SMS action needs a sender, checked on submit (see per-sender config below); `GET /segments/import-template` serves the import sample; `/admin/dashboard/*` is the SUPER_ADMIN system overview. QA notes live in the local-only `qa-review/` (excluded via `.git/info/exclude`, not `.gitignore`).
  - Smoke-tested on PostgreSQL 18 (50/50 API checks + UI E2E against the real BE incl. a real file import).
- **Per-sender configuration (V7, 2026-11-30 — ported from LaoAds commit `fc8d3c9`, contract §11)**:
  - Each `LADS_SENDER_NUMBER` row carries its workspace scope (`ALL_WORKSPACES` + `LADS_SENDER_WORKSPACE`), its connection, and a policy override (`RETRY_*`, `SILENT_*`, `DAILY_LIMIT`; `NULL` = global `LADS_NOTIFICATION_SETTING`). Rows from before V7 behave as before: SMS only, every workspace, no gateway.
  - **One channel per row (V19, user decision 2026-12-18).** `CHANNEL` is `SMS|USSD|WHATSAPP` and fixed after creation (PUT ignores it).
    - The same code may exist once per channel: uniqueness is `(CHANNEL, LOWER(CODE))`, and every lookup of a campaign `senderId` (`senderCheck`, `codesUsingSender`, `/available`) keys on the action's channel (`channelOf(ActionType)`) plus the code.
    - SMS has a `kind` and the `GW_*` gateway. USSD is always `SHORTCODE` with no connection (no USSD gateway spec yet). WhatsApp is always `BRANDNAME` and connects through Meta's **WhatsApp Cloud API** (`WA_*`: Phone Number ID, WABA ID, Graph API version, `SecretCipher`-encrypted access token). Its test result reuses the `GW_TEST_*` columns.
    - V19 split older multi-channel rows: the original keeps the first of SMS → USSD → WHATSAPP, each other channel became a copy with the same scope and policy, and only the SMS row kept the gateway.
    - The FE `/admin/sending` "Đầu số" tab has three sub-tabs; the drawer hides "Kết nối" for USSD.
  - `SenderNumberController` owns `/settings/sender-numbers/**`: CRUD, `PATCH /{id}/enabled`, `DELETE` (409 `SENDER_IN_USE` while a not-finished campaign has an action of the same channel using the code — `CampaignService.codesUsingSender` scans the action JSON), `POST /{id}/test-connection`, and `GET /available?channel=` for the wizard (CAMPAIGN_VIEW + workspace header). The full list is SUPER_ADMIN-only now; `SettingsController` keeps only `/settings/notification`.
  - WhatsApp test connection = `WhatsAppCloudProbe` (infra/gateway, port `WhatsAppProbe`): a read-only `GET {graph-url}/{version}/{phoneNumberId}` with the Bearer token, no message sent. `unicampaign.gateway.whatsapp-graph-url` (env `UNICAMPAIGN_WHATSAPP_GRAPH_URL`, default `https://graph.facebook.com`) lets smoke tests point it at a local fake; tests must use the JDK `HttpServer` fake in `WhatsAppCloudProbeTest`, never Meta.
  - Gateway passwords are encrypted with `SecretCipher` (domain/common, `v1:` + base64(IV‖ciphertext)) and never returned — DTOs expose `hasPassword`; an empty password on PUT keeps the stored one, `clearPassword` removes it, and changing the endpoint clears the stored test result.
  - Sender codes keep their case (user decision 2026-12-08): the code is the brandname / `source_addr`, and Unitel's SMSC is case-sensitive ("Unitel" ≠ "UNITEL"). Before that the BE and the FE uppercased codes, so older campaigns may store `senderId` in upper case. Uniqueness checks and `senderId` lookups therefore stay case-insensitive. The đợt-3 engine must take `source_addr` from the sender row, not from the campaign JSON.
  - SMPP passwords may be up to 64 characters (ASCII), not SMPP 3.4's 8: Unitel's SMSC issues longer ones (user decision 2026-12-08). The FE only warns above 8. The probe writes the field as is; the đợt-3 engine must not use an SMPP client that enforces the 9-octet limit (jSMPP's `StringValidator` does).
  - `GatewayConnectionProbe` (infra/gateway, port `ConnectionProbe` in domain) does a raw SMPP `bind_transceiver`/`unbind` or an HTTP GET with `unicampaign.gateway.probe-timeout` (default 5 s); it is called outside any transaction.
  - On submit, `CampaignService.validateForSubmit(c, SenderCheck)` requires every non-empty `senderId` to match a row of the action's channel (`channelOf(ActionType)`) that is enabled and allowed for the campaign's workspace; an empty one is only an error for SMS. The wizard reads `/available` per channel and auto-fills the workspace's first SMS sender.
  - Not ported (needs the đợt-3 sending engine): `SenderPolicy`/`SenderThrottle`/dispatcher use of the policy, TPS and daily limit; sending WhatsApp messages through the Cloud API. `sentToday` is always 0. Also still only in `D:\laoads`: Audience API segments, WhatsApp template catalogue.
  - **SOAP sendMT (V9, 2026-12-08; V10, 2026-12-09)**: a third gateway protocol, `SOAP`, for the SMS gateway's ASMX web service (`url` = the `Service.asmx` address, `username`/password go in the SOAP `AuthHeader`). Per-sender `sendMT` fields: `GW_SERVICE_ID` (V9), `GW_SESSION_ID` / `GW_MT_STATUS` (V10, digits only, blank → `0` / `1`); `ContentType` is fixed at 1. The real gateway answers only `POST sendMT` and closes the connection on a `GET` (no WSDL), so test connection = a TCP connect to host:port (that decides OK/TIMEOUT/REFUSED), then an informational `GET <url>?WSDL`: only a WSDL *without* `sendMT` fails (PROTOCOL_ERROR); no WSDL is still OK. It never checks credentials. `POST /{id}/test-send` (audit `TEST_SEND`) sends **one real SMS** through `MtGateway` (port in domain) → `SoapSendMtClient` (infra). The client sends `Sender` = the sender code and `Content` as lowercase UTF-16BE hex, and uses `unicampaign.gateway.send-timeout` (15 s). It is the first real send path, and the đợt-3 engine should reuse it. SOAPAction `http://tempuri.org/sendMT` works against the real gateway (`sendMTResult=0` with the SMS delivered, 2026-12-09); other `sendMTResult` values are not documented by the SMS gateway team yet. Tests must never target a real gateway: use the JDK `HttpServer` / `ServerSocket` fakes in `SoapSendMtClientTest` and `GatewayConnectionProbeTest`.
- **CGGW charging gateway (V11, 2026-12-09, contract §13)**: one system-wide connection (`LADS_CHARGING_GATEWAY`, single row ID = 1, password via `SecretCipher`) to the SOAP Charging Gateway that credits / debits OCS balances for campaign telecom actions. Packages `domain/charging` (`ChargingGatewayService`, port `ChargingGateway`), `infra/gateway/CggwSoapClient`, `api/settings/ChargingGatewayController` (`/settings/charging-gateway/**`, SUPER_ADMIN); FE tab "Dịch vụ viễn thông (CGGW)" on `/admin/sending`.
  - The request copies a working sample from another Unitel system: SOAP 1.1, unqualified `processCharging`, element order as the sample, plus `BalTypeID` / `AddDays` even though the WSDL doesn't declare them; `SOAPAction` `urn:processCharging`. A `…?wsdl` URL is POSTed without the `?wsdl`. CGGW answers SOAP 1.2 with a generic `methodResponse` wrapper, so `return` / `ErrorCode` / `Description` are read by local name.
  - Test connection = `ProcessAuthen` (no balance change). Its return codes are undocumented (the test account gets `return=202`), so it only proves CGGW answered. "Cộng thử" (`POST /test-charge`, audit `TEST_CHARGE`) calls `processCharging` for real and **changes a real balance**; it counts as OK only for `return = 0` with an empty / 0 `ErrorCode`. Tests must use the JDK `HttpServer` fakes in `CggwSoapClientTest`.
  - Not done (needs the đợt-3 engine): mapping each `ActionType` (`ADD_DATA`, `ADD_SMS`…) to a `BalTypeID` and unit, and honouring `enabled`. The `BalTypeID` catalogue Unitel sent lives in the FE (`ChargingGatewayCard`, `charging.balType.*`).
- **Journey conditions (V12, 2026-12-14, contract §14)**: per-action `sendConditions`, `goal.conditions` and `validityDays` (gift types in `CampaignService.VALIDITY_TYPES` only) live in the campaign JSON, so there are no new columns. They reuse `SegmentCondition`.
  - Fields = the `SegmentAttribute` whitelist plus `EventAttribute`, which is journey-only (`SegmentSqlBuilder.buildJourney` / `previewJourney` / `validateJourney`; `/segment-attributes?scope=JOURNEY`). An event attribute becomes `EXISTS` over its `lads_stg_*` table, with the journey start bound as a UTC `OffsetDateTime`; the preview prints `:journey_start`.
  - AND binds tighter than OR and there are no parentheses, so "(A or B) and C" must be entered as `A AND C OR B AND C`.
  - Saving a draft only rejects more than 20 conditions. Syntax and the 1..3650 validity range are checked on submit, and goal conditions only when the goal mode is `AUTO_OCS`.
  - `LADS_STG_F013` (VAS registrations) is filled by a sync process from BI `f013_vas_month_stream` (APPEND_SNAPSHOT, aliases = column names). `SyncValueCoercer` reads compact `yyyyMMddHHmmss` / `yyyyMMdd` strings.
  - A new event attribute needs an `EventAttribute` constant, a staging-table migration, and `attr.<field>` in the three locales and in `DYNAMIC.attr`.
  - Nothing evaluates these conditions yet: per-step filtering, conversion detection, `stopOnGoal` / `maxNoResponse` and passing `validityDays` as CGGW `AddDays` all belong to the đợt-3 engine.
- **Schedule frames (2026-12-17, contract §15)**: the "Thời gian chạy" step follows the LaoAds v2 design. `RECURRING` now holds `advanced` + up to 10 `ScheduleFrame`s in the campaign JSON, so there are no new columns.
  - The old single-recurrence fields (`every/unit/weekdays/sendTime`) are only read. The FE turns them into one frame on load (`loadSchedule` in `src/features/campaign/schedule.ts`) and saves them as null, and the BE still accepts them on submit.
  - Null advanced fields mean "derive from `startAt`". Weekdays use JS `getDay()` numbering (0 = Sunday).
  - Frames run only within `startAt`–`endAt`, and `CampaignLifecycleJob` still uses only those two. Firing each frame and counting `maxRuns` belong to the đợt-3 engine.
- **Tracking links (2026-12-17, contract §16)**: the only dynamic code allowed in a message is `{{display text}}` of a link attached to that action (user decision: no personalisation params). Each SMS/Email action stores `trackingLinks: [{text, url}]` in its JSON, so there are no new columns. The rules live in `MessageParams` (domain/campaign), and the FE mirrors them in `actionMeta.ts`.
  - The wizard's "Chèn link tracking" button opens a Google Docs-style popover (display text + URL + "Áp dụng"). The display text is also the token: `mtung` + `abc.xyz` puts `{{mtung}}` in the content and stores `https://abc.xyz` (a missing scheme gets `https://`). It replaces the selection, or else that URL if it is already typed in the content, or else inserts at the caret. A URL-looking selection pre-fills the URL field. The link list under the button edits URLs and unlinks (the token turns back into plain text).
  - The SMS counter and the 459-character limit count the display text, not the token (`displayText`; user decision 2026-12-18).
  - The selection is recorded on the textarea's blur, because React's `onSelect` misses programmatic selection changes.
  - On submit, a `{{…}}` matching no link text → 400 `error.validation.unknownParam`; bad links → `trackingLinkText` / `trackingLinkDuplicate` / `trackingLink`. Matching is exact after trimming (case-sensitive). Drafts only reject more than 10 links (`trackingLinksMax`), and the wizard blocks the rest.
  - Nothing renders links yet. The đợt-3 engine should use `MessageParams.usedLinks` / `render`, and add the click-redirect endpoint (LaoAds has `/api/v1/t/{token}`). Plain SMS has no hyperlinks, so it must decide how the tracked URL is sent; the real SMS is then longer than the wizard's count. URLs typed without the button stay untracked.
- **Test-send whitelist (V15, 2026-12-18, contract §17)**: `POST /campaigns/test-send` only reaches numbers that are enabled in `LADS_TEST_WHITELIST`, one system-wide list managed by SUPER_ADMIN (`/settings/test-whitelist`, card in the "Chính sách gửi chung" tab of `/admin/sending`). Any other number → 400 `TEST_ISDN_NOT_ALLOWED` for the whole request. Sender test-send and CGGW test-charge are not checked.
  - The wizard reads `/available` (`CAMPAIGN_CREATE`). FE `normalizeIsdn` in `src/lib/validation.ts` mirrors `IsdnNormalizer`, so change both together.
- **In-app notifications (V16, 2026-12-18, contract §18)**: `LADS_NOTIFICATION` rows per (workspace, recipient) store only `type` + `params` JSONB; the FE translates them (`src/features/notification/present.ts`).
  - `CampaignService` publishes `CampaignNotice` events; `NotificationService` writes them `AFTER_COMMIT` in a `REQUIRES_NEW` transaction and swallows failures, so a notification bug never breaks a campaign action. Pending → ACTIVE members with `CAMPAIGN_APPROVE`; approved / rejected / started / completed → the creator. No notice for pause, resume, manual or expired cancel.
  - Push = SSE `GET /notifications/stream` (`NotificationStreams`, in-memory per BE process — several BE instances would need a shared channel). `SecurityConfig` permits `DispatcherType.ASYNC`, otherwise async SSE dispatches fail auth. The FE reads the stream with `fetch` (EventSource can't send `Authorization`) in `useNotificationStream`, mounted by the Topbar bell; on 401 it calls `refreshSession()` from `client.ts` (the same single-flight refresh as axios). Headless tests must not wait for `networkidle0` while the stream is open. The hook closes the stream on `pagehide` and reopens it on a bfcache `pageshow`: Chrome keeps back/forward-cached pages' fetches open, so before this fix 5 full navigations filled the 6-connections-per-host limit and every later request hung.
  - Other endpoints use `@perm.inWorkspace()` (ACTIVE member of the header workspace, or SUPER_ADMIN). The history page `/notifications` needs no permission and has no sidebar item: it is opened from the bell (SRS UC-23).
- **Data sync (V8, 2026-12-02 — ported from the BOC Sync module, contract §12)**:
  - Packages `domain/sync`, `infra/sync`, `api/sync` (`/admin/sync/**`, SUPER_ADMIN). Source DBs (`LADS_DB_CONNECTION`, password via `SecretCipher`) feed processes (`LADS_SYNC_PROCESS`: a SELECT on the source → a UniCampaign table, Quartz cron in **Lao time**, load strategy) with dependencies and run history. Main use: OCS `all_report_stl_new` → `lads_subscriber_snapshot` (strategy `DAY_PARTITION`), which QUERY segments read.
  - `SyncEngine` is rewritten, not copied: BOC loaded the whole result into RAM. It streams (fetch size 2000, batches of 1000, progress every 50 000 rows), runs cleanup + INSERT in one target transaction, coerces values to the target column type (`SyncValueCoercer` — Hive returns flags/dates as strings), and closes runs with conditional UPDATEs. A `save()` of the entity loaded at run start would overwrite edits made during a long run (BOC bug).
  - `TRUNCATE_LOAD` runs `DELETE FROM`, not `TRUNCATE`. On PostgreSQL, TRUNCATE holds ACCESS EXCLUSIVE until commit, which would block every segment estimate for the whole load. The target connection raises its network timeout to 2 h, because the main pool's `socketTimeout` is 30 s.
  - Targets: `SyncSql.normalizeTarget` rejects every `lads_*` table except `lads_subscriber_snapshot` (the parent only, never a `_dYYYYMMDD` partition) and `lads_stg_*`. Source SQL must start with SELECT/WITH: the PG driver executes a DELETE before reporting "no results".
  - `SyncRunner` uses its own thread pool, not `@Async`: adding another `Executor` bean makes Spring Boot drop `applicationTaskExecutor`, which `AuditWriter` uses. Scheduled runs execute on Quartz threads (RAM store, 4 threads).
  - `SyncBootstrap` re-registers triggers and fails leftover RUNNING runs on `DatabaseReadyEvent`. The partial unique index `LADS_SYNC_HIST_ONE_RUNNING_UX` allows one RUNNING run per process.
  - Smoke-test with a second database on the throwaway cluster as the "source" (e.g. `createdb ocs`, then add it as a POSTGRES source). Oracle / Hive / MySQL sources have not been tested against real servers yet.
- **Subscriber snapshot (V20, 2026-12-18, contract §22)** — the daily OCS report `all_report_stl_new`, one row per (`day`, `isdn`), replaces `LADS_SUBSCRIBER_PROFILE` (kept, unused) as the data behind QUERY segments.
  - `LADS_SUBSCRIBER_SNAPSHOT` is `PARTITION BY LIST (DAY)`, PK `(DAY, ISDN)`, with the source's 272 non-personal columns. The 14 identity columns (name, address, birth date, IMSI, IMEI, serial, cust_id, email, contact, fax, ID-card fields) are dropped: never add them back (user decision 2026-12-18). ISDN is stored as `856…` (`IsdnNormalizer`); the source has 10 digits `20…`. 0/1 flags (`"0.0"`/`"1.0"` too) are BOOLEAN; `act_status` is a 2-character code (`00`–`03`), so it stays text.
  - Package `domain/subscriber`: `SnapshotWriter` (one writer per load, inside the caller's transaction), `SubscriberSnapshotStore` (JDBC), `SubscriberSnapshotService`, `CsvRecordReader`.
  - A new day's partition is created on a separate autocommit connection as `CREATE TABLE … (LIKE parent)` + `CHECK` + `ATTACH PARTITION`. ATTACH only takes SHARE UPDATE EXCLUSIVE, so it doesn't wait on the open load transaction, which then sees the partition. `CREATE TABLE … PARTITION OF` would need ACCESS EXCLUSIVE: don't switch to it.
  - Each day met in the input is deleted and reloaded in the load's single transaction. `LADS_SUBSCRIBER_SNAPSHOT_DAY` (the registry) and `LADS_SUBSCRIBER_SNAPSHOT_VALUE` (top 200 values per listed attribute) are written in that same transaction. Segments read only `MAX(day)` of the registry, so a half-loaded day is never visible.
  - After each commit, days beyond `UNICAMPAIGN_SUBSCRIBER_RETENTION_DAYS` (default 7, minimum 1) are deleted, their partitions detached concurrently and dropped. Prune errors are only logged.
  - Two ways in:
    - Sync process with target `lads_subscriber_snapshot` and strategy `DAY_PARTITION`. The two go together: either one without the other → 400 on `loadStrategy`. The SELECT needs `day` (yyyyMMdd int or date) and `isdn`; other columns not in the table are skipped and listed.
    - `/admin/subscriber-data` (SUPER_ADMIN): `GET` overview + `POST /import` multipart `.csv` / `.csv.gz` (strict UTF-8; optional `day` when the file has no `day` column; 10 MB multipart limit). The FE page has the same path; audit `IMPORT` / `SUBSCRIBER_SNAPSHOT`. Errors are 400 `INVALID_PARAM` with `snapshot*` keys and name the file line.
  - `SegmentAttribute` (48 fields in 8 `AttributeGroup`s) has no fixed option lists any more. `listed` attributes get `options` from the newest day's value table. DATE attributes compare `col::date`. `Segment.snapshotDay` records the day a QUERY segment was built from, `/segments/estimate` returns `snapshotDay`, and `GET /segments/subscriber-snapshot` (SEGMENT_VIEW/MANAGE) gives the create dialog its source line.
  - Never commit a real `all_report_stl_new` export: it holds subscriber PII. `/*.csv` is excluded locally via `.git/info/exclude`. Load samples only into a throwaway cluster.

## Deployment

`docker-compose.yml` builds `unicampaign-be` (prod profile, :8080 in container, host port `UNICAMPAIGN_BE_PORT` default 8391) and `unicampaign-fe` (nginx :80, host port `UNICAMPAIGN_FE_PORT` default 8392; proxies `/api/` → `unicampaign-be:8080`, `client_max_body_size 25m`, 300s read timeout for Excel imports). Unitel servers have no internet: build locally, `docker save | gzip`, ship, `docker load` (BOC's `scripts/deploy_prod.py` is the reference for a scripted version). Prod env lives in a gitignored `.env.prod` at the repo root. `VITE_*` values are baked into the FE image at build time. `StartupValidator` refuses to start uat/prod with a missing or `DEV-ONLY-*` JWT secret, empty DB credentials, empty prod CORS origins, or VSA enabled without its URLs.

Per-server deploys live in `deploy/server-<IP>/`. The folder is **gitignored** because it holds internal IPs and accounts and this repo is public. It contains:
- `docker-compose.yml`: images only, no `build:`. docker-compose v1 rejects missing build paths.
- `nginx.conf`: mounted over the FE image's config.
- `.env.prod`: the secrets.
- `deploy.py`: modeled on BOC, but asks for the SSH password (or reads `UNICAMPAIGN_SSH_PASSWORD`) and never stores it.

Run `python deploy.py`:
1. **Build** (needs internet and Docker Desktop): `docker build`, then `docker save | gzip` to `dist/`.
2. **Push** (on VPN): it pauses until you connect.
   - SFTP-uploads the compose file and `nginx.conf`, forcing LF.
   - Uploads `.env.prod` only if the server has none, or with `--update-env`.
   - Streams the images into `docker load`, then runs `compose up -d --no-build`.
   - Smoke-tests.

The dev machine loses internet on VPN, which is why the two phases are separate.

Two more modes:
- `--status`: read-only server facts.
- `--install-docker`: the current target server is CentOS Stream 10 with no internet. This mode installs Docker from `dist/docker-offline`:
  - Docker's official **static binaries** go to `/usr/local/bin`, alongside the compose plugin and systemd units.
  - `iptables-nft` RPMs are included because the CentOS 10 core group lacks `iptables`.
  - RPM `docker-ce` was tried and broke dependencies: it drags in rpm, selinux-policy and systemd upgrades when the server is older than the bundle.
  - Rehearsed end to end in a `--network none` centos:stream10 container.

### Runbook: build → deploy → read logs (agreed with the user 2026-11-28)

The user runs the VPN part, because Claude has no internet while the VPN is up. Every `deploy.py` run writes its full output to `deploy/server-<IP>/dist/logs/deploy-<yyyyMMdd-HHmmss>-<mode>.log`. The last line is `[KẾT QUẢ] THÀNH CÔNG` / `THẤT BẠI (exit N)` / `NGƯỜI DÙNG HUỶ`. The SSH password goes through getpass and never reaches the log.

**1. Claude, with internet:** build and package from the committed code. Check in this order:
- Docker Desktop is running (start `C:\Program Files\Docker\Docker\Docker Desktop.exe` if not).
- `python deploy.py --build-only`, run from PowerShell in `d:\…\deploy\server-<IP>`.
- `dist/manifest.json` and `unicampaign-images.tar.gz` exist.
- Optional local preflight: `docker compose -p uc-preflight up -d --no-build`, BE `healthy`, FE + `/api` liveness 200, then `down` and delete `logs/`.

**2. User, on VPN.** Windows PowerShell. Each command asks for the SSH password. At yes/no prompts type `yes`. Turn the VPN off when done.
```powershell
cd D:\UniCampain\UniCampaign\deploy\server-<IP>
python deploy.py --install-docker   # cài Docker offline nếu server chưa có (đã có thì tự bỏ qua)
python deploy.py --push-only        # upload compose/nginx/.env.prod, docker load, compose up, smoke test
python deploy.py --status           # chụp tình trạng server (chỉ đọc): container, health, log BE, mạng tới DB
```

**3. Claude, after the VPN is off:** read the newest logs in `dist/logs/`, in order install-docker → push-only → status.
- **Success:** report the URL `http://<IP>:8392`, BE health (DB UP?), Flyway/migration lines and container status.
- **Failure:** quote the failing step and its error line, explain the cause, and propose a concrete fix. The user should only need one more VPN round. Known failures and fixes:

| Log line | Cause | Fix |
|---|---|---|
| `Không SSH được … timed out` | VPN off, or firewall blocks :22 | Reconnect VPN; if it persists, ask infra to open port 22 |
| `Sai mật khẩu SSH` | Typo / paste with trailing newline | Retype; `confirm()` already drains leftover keys |
| `chưa chạy được docker` / `docker: command not found` | Docker not installed | Run `--install-docker` first |
| `không dùng được sudo` | Account lacks sudo | Infra runs `INSTALL_DOCKER_SCRIPT` as root |
| `BE container: unhealthy` / `DB … KHÔNG tới được` | Server can't reach the DB VIP:5432, or pg_hba | Infra opens the route / pg_hba for the app server IP |
| `permission denied for schema public` (BE log) | DB user lacks CREATE | `GRANT CREATE ON SCHEMA public TO <user>` |
| `port is already allocated` | 8391/8392 busy on server | Change ports in compose + CORS in `.env.prod`, then `--push-only --update-env` |
