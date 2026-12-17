# Deploys / starts the app (API + UI) on this laptop (Windows / Docker Desktop).
#   powershell -ExecutionPolicy Bypass -File start.ps1 [-Action up|down|ps|logs|pull|load]
#
# Deploying a new version: set IMAGE_TAG in .env and run again. Only the API and UI containers
# change. The database is a separate stack (compose.db.yml) that this script never recreates,
# upgrades or migrates: it only creates it on the very first install and starts it if stopped.
# Database changes are made by the DBA with db.ps1.
param([ValidateSet('up', 'down', 'ps', 'logs', 'pull', 'load')][string]$Action = 'up')
. "$PSScriptRoot\common.ps1"

$tag = Get-EnvValue 'IMAGE_TAG' ''
if (-not $tag) { throw 'Set IMAGE_TAG in .env to the pushed version (e.g. IMAGE_TAG=1.0.0).' }

switch ($Action) {
    # App only: the database keeps running (stop it with db.ps1 -Action stop).
    'down' { Invoke-Docker compose down; return }
    'ps' { Invoke-Docker compose ps; Invoke-DbCompose ps; return }
    'logs' { Invoke-Docker compose logs -f --tail 100; return }
}

# DB_IMAGE_TAG is pinned once, then left alone: IMAGE_TAG never moves the database image.
$freshDb = $false
if ($Action -eq 'up') {
    $legacyDbTag = Remove-LegacyDbContainer
    $freshDb = Initialize-DbResources
    if (-not (Get-EnvValue 'DB_IMAGE_TAG' '')) {
        $pin = $legacyDbTag
        if (-not $pin) {
            $dbImage = Get-DockerOutput inspect -f '{{.Config.Image}}' (Get-DbContainerId)
            if ($dbImage -match ':db-(.+)$') { $pin = $Matches[1] }
        }
        if (-not $pin) { $pin = $tag }
        Set-EnvValue 'DB_IMAGE_TAG' $pin
        Write-Host "Pinned DB_IMAGE_TAG=$pin in .env (changed only by the DBA from now on)."
    }
}
$dbTag = Get-EnvValue 'DB_IMAGE_TAG' $tag
$appImages = @("${repo}:api-$tag", "${repo}:frontend-$tag")
$dbImage = "${repo}:db-$dbTag"
Write-Host "App: ${repo}:api/frontend-$tag   Database (untouched): $dbImage"

function Get-MissingAppImages { $appImages | Where-Object { -not (Test-Image $_) } }

# Offline laptops: images\score-images.tar (build-images.ps1 -Export) instead of Docker Hub.
if ($Action -eq 'load' -or ($Action -eq 'up' -and (Test-Path images\score-images.tar) -and (Get-MissingAppImages))) {
    Write-Host 'Loading images from images\score-images.tar ...'
    Invoke-Docker load -i images\score-images.tar
}
if ($Action -eq 'pull' -or ($Action -eq 'up' -and (Get-MissingAppImages))) {
    Write-Host 'Pulling api, frontend from Docker Hub ...'
    Invoke-Docker compose pull api frontend
}
# The database image is fetched only for a first install (never re-pulled on a deploy).
if ($Action -eq 'up' -and -not (Get-DbContainerId) -and -not (Test-Image $dbImage)) {
    Write-Host "Pulling $dbImage (first install) ..."
    Invoke-Docker pull $dbImage
}
if ($Action -in 'load', 'pull') {
    $missing = Get-MissingAppImages
    if ($missing) { throw "Image(s) not found: $($missing -join ', ')" }
    Write-Host 'App images present.'; return
}

# --no-recreate: an existing db container is only started if stopped, never replaced,
# whatever changed in .env or compose.db.yml.
Write-Host 'Database: starting if stopped (never recreated by a deploy) ...'
Invoke-DbCompose up -d --no-recreate
Wait-Healthy (Get-DbContainerId) 'db'

if ($freshDb) {
    # Empty database: the API must create the tenant store and bring the schema to its version once.
    Invoke-ApiMigration
    Invoke-Docker compose up -d frontend
} else {
    Invoke-Docker compose up -d
    Write-Host 'Waiting for the API to become healthy ...'
    Wait-Api
}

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
Write-Host ''
Write-Host 'If this release has database changes, the DBA applies them: db.ps1 -Action migrate (or -Action sql -File <script>).'

$dbBind = Get-EnvValue 'DB_BIND_ADDRESS' '127.0.0.1'
$dbPort = Get-EnvValue 'DB_PORT' '3306'
Write-Host ''
Write-Host 'DBeaver (MariaDB): database fineract_default, user fineract, password = DB_PASSWORD in .env'
Write-Host "  This laptop : localhost:${dbPort}"
if ($dbBind -eq '127.0.0.1') {
    Write-Host '  Other PCs   : disabled (set DB_BIND_ADDRESS=0.0.0.0 in .env, run db.ps1 -Action up, then open-firewall.ps1 -IncludeDb)'
} else {
    foreach ($ip in $ips) { Write-Host "  LAN         : ${ip}:${dbPort}   (needs open-firewall.ps1 -IncludeDb once)" }
}
