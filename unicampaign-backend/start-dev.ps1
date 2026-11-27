# Chạy UniCampaign BE profile dev (port 8095, context-path /api).
#
# Secret KHÔNG nằm trong repo. Thứ tự lấy giá trị:
#   1. Env var đã có sẵn trong shell (UNICAMPAIGN_DB_URL / _USERNAME / _PASSWORD / _SCHEMA)
#   2. File .env.local.ps1 cạnh script này (gitignored) — copy từ .env.local.ps1.example rồi điền
#
# Không đặt gì → PostgreSQL local localhost:5432/unicampaign, user postgres (xem application-dev.yml).
# Cụm PostgreSQL thật của UniCampaign: đặt UNICAMPAIGN_DB_URL / _USERNAME / _PASSWORD trong .env.local.ps1.
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$localEnv = Join-Path $PSScriptRoot ".env.local.ps1"
if (Test-Path $localEnv) {
    . $localEnv
    Write-Host "Đã nạp $localEnv"
}

if (-not $env:UNICAMPAIGN_DB_PASSWORD) {
    Write-Warning "Chưa có UNICAMPAIGN_DB_PASSWORD — BE vẫn start (A+A+) nhưng không kết nối được DB."
}

$env:SPRING_PROFILES_ACTIVE = "dev"

$logDir = Join-Path $PSScriptRoot "logs"
New-Item -ItemType Directory -Force $logDir | Out-Null
$logFile = Join-Path $logDir "be-$(Get-Date -Format 'yyyyMMdd-HHmmss').log"
Write-Host "Log: $logFile"

# -am: build kèm unicampaign-domain/infra/api từ source (tránh lấy JAR cũ trong ~/.m2 — multi-module pitfall của BOC).
# Các module không phải web có spring-boot.run.skip=true nên chỉ unicampaign-web chạy app.
.\mvnw.cmd -pl unicampaign-web -am spring-boot:run 2>&1 | Tee-Object -FilePath $logFile
