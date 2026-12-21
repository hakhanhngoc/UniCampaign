# Deployment

Moved out of `CLAUDE.md` on 2026-12-21 so that file keeps only the rules most tasks need. Read it before building, deploying or reading deploy logs. Keep this file current when the area changes.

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

## Runbook: build → deploy → read logs (agreed with the user 2026-11-28)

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
