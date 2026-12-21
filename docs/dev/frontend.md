# Frontend notes (`unicampaign-web/`)

Moved out of `CLAUDE.md` on 2026-12-21 so that file keeps only the rules most tasks need. Read it before larger FE work: key files, shared components, design system, i18n. Keep this file current when the area changes.


```bash
npm install            # .npmrc sets legacy-peer-deps (openapi-typescript peers TS5; we use TS6 — same as BOC)
npm run dev            # :5173, /api proxied to :8095 (VITE_PROXY_TARGET) — needs a running BE
npm run build          # tsc -b && vite build (if Rolldown runs out of memory on a low-RAM machine, set RAYON_NUM_THREADS=1)
npm run lint           # 0 errors expected; ~13 react-refresh "only-export-components" warnings are accepted (shadcn-style files)
node scripts/check-i18n.mjs   # every t('key') must exist in vi/en/lo — run after adding strings (--unused lists orphans)
npm run gen:api        # ../docs/openapi.yaml → src/api/schema.ts
```
There is no test runner in the FE. Verify UI changes against a running BE (local PostgreSQL or a throwaway cluster, see ⚠️ in `backend.md`) and look at the page; headless Chrome via `puppeteer-core` + the installed Chrome works for scripted checks.

The Vite dev proxy strips the `Origin` header on `/api` (same-origin via proxy) — otherwise the BE's CORS filter 403s whenever Vite auto-increments to a port outside the whitelist (BOC hit this as troubleshooting #3).

## No mock data (user decision 2026-11-28)
MSW, `src/mocks/`, `public/mockServiceWorker.js`, `.env.mock`, `dev:mock` and `VITE_API_MODE` were **removed**: the FE always calls the real BE and every screen shows DB data. Don't reintroduce fixtures or fake numbers; where a backend source doesn't exist yet (delivery reports, opens/clicks, conversions, spend, BI) the BE returns honest zeros/empty and the UI shows that. The only "demo" data is what `DevDataSeeder` writes into the DB (dev/uat profiles). Hooks for campaigns, approvals, segments, dashboard and sending settings live in `src/features/campaign/api.ts`.

**Starting Vite on Windows:** start it from a cwd spelled `d:\…` (lowercase, as the VS Code terminal and `Set-Location 'd:\…'` give). Git Bash `cd /d/…` yields `D:\…`. The `@` alias (`import.meta.dirname`) and Vite's root then spell the same files differently, so Vite 8's dep optimizer bundles **two copies of React** and the page goes blank with "Invalid hook call". If that happens, restart from `d:\…` with `--force`.

Every Vite server shares the `node_modules/.vite` cache. A server whose root is spelled differently re-optimizes that cache under the others, so don't run such servers side by side.

## Key files
- `src/api/client.ts` — axios: adds JWT, `X-Workspace-Id` (from `useUiStore`), `Accept-Language`; unwraps the envelope into `ApiError(status, statusCode, message, errors)`; single-flight refresh on 401 `TOKEN_EXPIRED`, then `forceLogout()` → `/login?redirect=`. Use `request<T>()` / `requestPage<T>()` (returns `{items, meta}`) / `download()`; `cleanParams()` drops empty/NaN params (`NaN != null` is true — don't rely on `!= null`). A 403 on a request carrying `X-Workspace-Id` fires `WORKSPACE_FORBIDDEN_EVENT`; `RequireAuth` then refetches `/me` and, if the open workspace is gone, toasts `errors.workspaceRevoked` before redirecting.
- `src/api/queryClient.ts` — no retry on 4xx, one retry otherwise, `staleTime` 30s.
- `src/lib/notify.ts` — every create / update / delete / state change (approve, lock, enable, archive…) and export reports its result here, never through a bare `toast.success/error` (user rule 2026-12-17). `notifyOk(action, detail?)` shows "<action> thành công". `notifyFail(action, error)` shows "<action> thất bại" with "Nguyên nhân: …": the BE message plus field errors, and the request id on 5xx. Pass the label as `t('notify.action.…')` at the call site so `check-i18n` sees the key. Inline form errors stay, and the toast comes on top of them. Test results (connection, test send, test charge) and sync-run toasts keep their own wording.
- `src/stores/auth.ts` (`unicampaign_auth`: tokens + user) and `src/stores/ui.ts` (`unicampaign_ui`: workspaceId, sidebar, theme). Switching workspace must `removeQueries` for everything except `me`/`auth` (see `WorkspaceSwitcher`, `SelectWorkspacePage`).
- `src/features/<domain>/api.ts` — TanStack Query hooks per domain; workspace-scoped query keys include the workspace id. Mutations invalidate their list keys + related keys (e.g. member changes also invalidate `['workspace', id]`; role-matrix changes invalidate `me`).
- `src/features/auth/permissions.tsx` — `useCurrentWorkspace()`, `useCan()`, `useIsSuperAdmin()`, `<Can>`.
- `src/components/layout/guards.tsx` — `RequireAuth` (token → `/me` → valid workspace, auto-selects when the user has exactly one) and `RequirePermission`. When `/me` fails without cached data (network, 5xx, or a 4xx other than 401), `RequireAuth` shows `SessionErrorScreen` (retry / sign out; network and 5xx retry on their own every 10 s). It must not redirect to `/login` while a token is still stored: the login page sends a logged-in user back to `/`, and the two redirected to each other endlessly while the BE was down ("Maximum update depth exceeded").
- `src/routes.tsx` — every page is lazy-loaded; route-level permission is declared here. A new page also needs an item (with `perm`/`superAdmin`) in `src/components/layout/nav.ts`, and `nav.<key>` in all three locales **and** in `DYNAMIC.nav` of `check-i18n.mjs` (the sidebar uses `` t(`nav.${key}`) ``).
- `src/components/common/` — reuse these instead of rolling new ones: `PageHeader`, `DataTable` (pagination, checkbox selection with `isRowSelectable`, and an STT column by default: pass `numbered={false}` when a table already numbers its rows, e.g. a rank. Auto-layout tables let headers wrap instead of scrolling sideways), `FormDialog` + `Field`, `ConfirmDialog`, `SearchInput` (debounced), `DateRangeFilter` (every time filter: 1 / 7 / 30-day presets + a two-month range calendar, no future days; `clearable` for lists, `maxDays` where the BE caps the range — 90 on the dashboard and the audit log, 365 on the campaign report tab; `lastDays(n)` in `src/lib/dateRange.ts`), `StatCard`, `ChartCard` (chart ↔ table toggle), `EmptyState`, status badges + `CHANNEL_META` in `status.tsx`, filter conditions in `ConditionEditor.tsx` (`ConditionRows`, `SqlPreview` with `scope: 'segment' | 'journey'`, read-only `ConditionSummary`; helpers `isComplete` / `MAX_CONDITIONS` in `src/lib/conditions.ts`). Its operator lists per data type mirror `ALLOWED` in `SegmentSqlBuilder`.
- `src/components/ui/` — shadcn-style primitives on the unified `radix-ui` package (`Slot.Root`, `Dialog`, …). `SheetContent` = right-side drawer built on Dialog.

## Design system (`src/index.css`)
- Brand from the Unitel logo: `--brand-500 #F85000` (accents, focus ring, active nav, charts). Primary buttons use `--brand-600 #D24400` because white text on #F85000 is only 3.4:1 (fails WCAG AA); #D24400 is 4.58:1. Don't swap them.
- Tokens are CSS variables mapped through `@theme inline`; dark mode = `.dark` class on `<html>` (set pre-render in `index.html` from `unicampaign_theme`). Always use tokens (`bg-card`, `text-muted-foreground`, `bg-success-soft`…), never raw hex in components.
- Fonts: Inter Variable + **Noto Sans Lao Variable** fallback (Inter has no Lao glyphs).
- Charts follow the dataviz rules: single axis only, single-series charts use `--series-brand`, channel colours are **fixed per channel** (`--series-1..4` = SMS/Email/WhatsApp/USSD, validated for CVD on `#fff` and `#17181c`), legend whenever ≥2 series, and every `ChartCard` offers a table view (needed because two light-mode series colours are < 3:1).

## i18n
Single `translation` namespace per language in `src/locales/{vi,en,lo}.json` (vi = fallback). `scripts/check-i18n.mjs` scans static `t('…')` keys; keys built dynamically (`` t(`campaignStatus.${s}`) ``) or chosen inside ternaries must be listed in its `DYNAMIC` map — add new enums there. Lao text is a best-effort translation and needs native review. Number/percent formatting goes through `src/lib/format.ts` (`Intl` with `LOCALE_MAP`); relative time uses `Intl.RelativeTimeFormat` because date-fns has no Lao locale. Never shorten a person's name for greetings — Lao names put the given name first, Vietnamese last.

## React 19 / react-hooks v7 lint rules that bite
- No `setState` inside `useEffect` to sync props/reset forms: derive (`edits ?? serverData`), adjust state during render (see `SearchInput`), reset in the event handler, or mount the dialog body only while open (see `AddExistingDialog`).
- No impure calls in render (`Date.now()` → `useState(() => Date.now())`).
- Don't create components from function calls in render (`const I = actionIcon(t); <I/>` at component top level fails) — use `React.createElement(actionIcon(t), props)`.
