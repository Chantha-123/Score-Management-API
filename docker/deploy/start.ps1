# Starts the test stack on this laptop (Windows / Docker Desktop).
#   powershell -ExecutionPolicy Bypass -File start.ps1 [-Action up|down|ps|logs|pull|load]
# Updating: set IMAGE_TAG in .env and run again. Only the API and UI images change; the database keeps
# its current image (set DB_IMAGE_TAG in .env to change it on purpose).
param([ValidateSet('up', 'down', 'ps', 'logs', 'pull', 'load')][string]$Action = 'up')
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "docker $($args -join ' ') failed with exit code $LASTEXITCODE" }
}

function Get-EnvValue([string]$name, [string]$default) {
    $line = Get-Content .env | Where-Object { $_ -match "^$name=" } | Select-Object -First 1
    if ($line) { $value = $line.Substring($name.Length + 1).Trim(); if ($value) { return $value } }
    return $default
}

# `docker images -q` prints nothing (and no stderr) for a missing image. `docker image inspect`
# writes "No such image" to stderr, which Windows PowerShell 5.1 turns into a terminating error here.
function Test-Image([string]$image) { [bool](& docker images -q $image) }

function New-Secret { -join ((48..57) + (97..122) | Get-Random -Count 24 | ForEach-Object { [char]$_ }) }

if (-not (Test-Path .env)) {
    (Get-Content .env.example) `
        -replace '^DB_ROOT_PASSWORD=$', "DB_ROOT_PASSWORD=$(New-Secret)" `
        -replace '^DB_PASSWORD=$', "DB_PASSWORD=$(New-Secret)" |
        Set-Content -Encoding ascii .env
    Write-Host 'Created .env with generated database passwords (keep this file).'
}

$repo = Get-EnvValue 'IMAGE_REPO' 'pichoudam/mini_pawnshop_v1'
$tag = Get-EnvValue 'IMAGE_TAG' ''
if (-not $tag) { throw 'Set IMAGE_TAG in .env to the pushed version (e.g. IMAGE_TAG=1.0.0).' }

# IMAGE_TAG updates only the API and UI. The database image is ignored on updates: unless DB_IMAGE_TAG
# is set in .env, keep the db-<tag> the existing db container runs (first install: db-IMAGE_TAG).
$dbTag = Get-EnvValue 'DB_IMAGE_TAG' ''
if (-not $dbTag) {
    # Windows PowerShell 5.1 turns native stderr into a terminating error under 'Stop': no db container
    # (or docker hiccup) just means "use IMAGE_TAG".
    try {
        $dbId = "$(& docker compose ps -a -q db)".Trim()
        if ($dbId) {
            $dbImage = "$(& docker inspect -f '{{.Config.Image}}' $dbId)".Trim()
            if ($dbImage -match ':db-(.+)$') { $dbTag = $Matches[1] }
        }
    } catch { }
    if (-not $dbTag) { $dbTag = $tag }
}
$env:DB_IMAGE_TAG = $dbTag   # read by compose.yml for the db service image
Write-Host "Images: api/frontend ${repo}:*-$tag, database ${repo}:db-$dbTag"

function Get-ImageName([string]$svc) { if ($svc -eq 'db') { "${repo}:db-$dbTag" } else { "${repo}:$svc-$tag" } }
function Get-MissingServices { foreach ($svc in 'db', 'api', 'frontend') { if (-not (Test-Image (Get-ImageName $svc))) { $svc } } }
function Get-MissingImages { foreach ($svc in Get-MissingServices) { Get-ImageName $svc } }

# Offline laptops: images\score-images.tar (build-images.ps1 -Export) instead of Docker Hub.
if ($Action -eq 'load' -or ($Action -eq 'up' -and (Test-Path images\score-images.tar) -and (Get-MissingImages))) {
    Write-Host 'Loading images from images\score-images.tar ...'
    Invoke-Docker load -i images\score-images.tar
}

# Pull refreshes API and UI; the database image is pulled only when it is not on this laptop yet.
if ($Action -eq 'pull' -or ($Action -eq 'up' -and (Get-MissingImages))) {
    $services = @('api', 'frontend')
    if (Get-MissingServices | Where-Object { $_ -eq 'db' }) { $services += 'db' }
    Write-Host "Pulling $($services -join ', ') from Docker Hub ..."
    Invoke-Docker compose pull @services
}

if ($Action -in 'load', 'pull') {
    $missing = Get-MissingImages
    if ($missing) { throw "Image(s) not found: $($missing -join ', ')" }
    Write-Host 'All images present.'; return
}

switch ($Action) {
    'down' { Invoke-Docker compose down; return }
    'ps' { Invoke-Docker compose ps; return }
    'logs' { Invoke-Docker compose logs -f --tail 100; return }
}

Invoke-Docker compose up -d
Write-Host 'Waiting for the API to become healthy (first start runs DB migrations, several minutes) ...'
$apiId = (& docker compose ps -q api).Trim()
$deadline = (Get-Date).AddMinutes(15)
do {
    Start-Sleep -Seconds 10
    $state = (& docker inspect -f '{{.State.Health.Status}}' $apiId).Trim()
    Write-Host "  api: $state"
} until ($state -eq 'healthy' -or (Get-Date) -gt $deadline)
if ($state -ne 'healthy') { throw 'API did not become healthy; check: start.ps1 -Action logs' }

$webPort = Get-EnvValue 'WEB_PORT' '9002'
$apiPort = Get-EnvValue 'API_PORT' '8443'
# Only adapters with a default gateway are real LAN/Wi-Fi links (skips WSL, Hyper-V, VirtualBox).
$ips = Get-NetIPConfiguration -ErrorAction SilentlyContinue |
    Where-Object { $_.IPv4DefaultGateway -and $_.NetAdapter.Status -eq 'Up' } |
    ForEach-Object { $_.IPv4Address.IPAddress }
Write-Host ''
Write-Host 'Ready. Login: mifos / password (change it after first login).'
Write-Host "  This laptop : http://localhost:${webPort}/   (no certificate prompt needed)"
foreach ($ip in $ips) {
    Write-Host "  LAN         : http://${ip}:${webPort}/"
}
Write-Host "  Do not add ?baseApiUrl=https://...:${apiPort}/ to the UI URL: it bypasses the proxy and needs the self-signed cert accepted."
Write-Host '  LAN access needs the firewall rule once: run open-firewall.ps1 as Administrator.'

$dbBind = Get-EnvValue 'DB_BIND_ADDRESS' '127.0.0.1'
$dbPort = Get-EnvValue 'DB_PORT' '3306'
Write-Host ''
Write-Host 'DBeaver (MariaDB): database fineract_default, user fineract, password = DB_PASSWORD in .env'
Write-Host "  This laptop : localhost:${dbPort}"
if ($dbBind -eq '127.0.0.1') {
    Write-Host '  Other PCs   : disabled (set DB_BIND_ADDRESS=0.0.0.0 in .env, rerun, then open-firewall.ps1 -IncludeDb)'
} else {
    foreach ($ip in $ips) { Write-Host "  LAN         : ${ip}:${dbPort}   (needs open-firewall.ps1 -IncludeDb once)" }
}
