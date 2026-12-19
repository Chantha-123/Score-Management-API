# Runs the UI with Grunt on this PC against the API + DB containers of docker\deploy, so UI
# changes show up on save (LiveReload) instead of needing a new frontend image.
# Deployment is unchanged: build-images.ps1 still builds all three images (API, UI, DB).
#
#   powershell -ExecutionPolicy Bypass -File docker\grunt-ui.ps1               # start Grunt (Ctrl+C to stop)
#   powershell -ExecutionPolicy Bypass -File docker\grunt-ui.ps1 -Action stop  # back to the Docker UI image
#
# start: makes sure Docker, the DB and the API are running, stops the Docker frontend container
#        (it uses the same port 9002 as Grunt), waits for the API, then runs Grunt in this window.
# stop:  starts the Docker frontend container again (run it after Ctrl+C on Grunt).
#
# Grunt calls the API at https://localhost:8443 (self-signed certificate): open
# https://localhost:8443/fineract-provider/actuator/health once and accept it, or login fails.
# Without Ruby + Compass the SCSS is not recompiled; the committed app\styles\styles.css is used.
param(
    [ValidateSet('start', 'stop')][string]$Action = 'start',
    # Defaulted below: Windows PowerShell 5.1 leaves $PSScriptRoot empty in param defaults.
    [string]$FrontendPath
)
$ErrorActionPreference = 'Stop'
if (-not $FrontendPath) { $FrontendPath = Join-Path $PSScriptRoot '..\..\Score-Management-System-Frontend' }
$deployDir = Join-Path $PSScriptRoot 'deploy'
$envFile = Join-Path $deployDir '.env'
if (-not (Test-Path $envFile)) { throw "No $envFile. Install the test stack first with docker\deploy\start.ps1." }

function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "docker $($args -join ' ') failed with exit code $LASTEXITCODE" }
}

function Get-EnvValue([string]$name, [string]$default) {
    $line = Get-Content $envFile | Where-Object { $_ -match "^$name=" } | Select-Object -First 1
    if ($line) { $value = $line.Substring($name.Length + 1).Trim(); if ($value) { return $value } }
    return $default
}

# `docker info` writes to stderr when the engine is down; 5.1 would turn that into an error under 'Stop'.
function Test-DockerEngine {
    $ErrorActionPreference = 'Continue'
    try { & docker info 2>$null | Out-Null; return ($LASTEXITCODE -eq 0) } catch { return $false }
}

function Wait-DockerEngine {
    if (Test-DockerEngine) { return }
    $desktop = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
    if (-not (Test-Path $desktop)) { throw 'Docker is not running and Docker Desktop was not found. Start Docker first.' }
    Write-Host '==> Starting Docker Desktop...'
    Start-Process $desktop
    $deadline = (Get-Date).AddMinutes(3)
    while (-not (Test-DockerEngine)) {
        if ((Get-Date) -gt $deadline) { throw 'Docker did not become ready within 3 minutes.' }
        Start-Sleep -Seconds 2
    }
}

function Test-PortListening([int]$port) {
    [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
}

$apiPort = [int](Get-EnvValue 'API_PORT' '8443')
$webPort = [int](Get-EnvValue 'WEB_PORT' '9002')
$gruntPort = 9002   # fixed in the frontend's Gruntfile.js (connect.options.port)

Wait-DockerEngine
Push-Location $deployDir
try {
    if ($Action -eq 'stop') {
        Write-Host '==> Starting the Docker frontend container again'
        Invoke-Docker compose start frontend
        Write-Host "Docker UI: http://localhost:$webPort  (press Ctrl+F5 in the browser)"
        return
    }

    # Containers that already exist are only started, never recreated or upgraded.
    Write-Host '==> Making sure the database and API containers are running'
    Invoke-Docker compose -f compose.db.yml start
    Invoke-Docker compose start api
    Write-Host '==> Stopping the Docker frontend container (Grunt uses the same port)'
    Invoke-Docker compose stop frontend
} finally {
    Pop-Location
}

if ($apiPort -ne 8443) {
    Write-Warning "API_PORT is $apiPort, but Gruntfile.js opens the UI with baseApiUrl=https://localhost:8443. Change the ?baseApiUrl= in the browser address to port $apiPort."
}
if (Test-PortListening $gruntPort) {
    throw "Port $gruntPort is still in use (another Grunt window?). Close it and run this script again."
}

Write-Host "==> Waiting for the API on https://localhost:$apiPort (can take a minute after a restart)"
$healthUrl = "https://localhost:$apiPort/fineract-provider/actuator/health"
$deadline = (Get-Date).AddMinutes(5)
while ($true) {
    # curl.exe ships with Windows 10+; -k because the API uses a self-signed certificate.
    $code = & curl.exe -k -s -o NUL -w '%{http_code}' $healthUrl
    if ($code -eq '200') { break }
    if ((Get-Date) -gt $deadline) { throw "The API did not answer at $healthUrl within 5 minutes. Check: docker logs $(Get-EnvValue 'PROJECT_NAME' 'score-test')-api-1" }
    Start-Sleep -Seconds 3
}

$FrontendPath = (Resolve-Path $FrontendPath).Path
$grunt = Join-Path $FrontendPath 'node_modules\.bin\grunt.cmd'
if (-not (Test-Path $grunt)) {
    $grunt = 'grunt'
    if (-not (Get-Command grunt -ErrorAction SilentlyContinue)) { throw "Grunt not found. Run 'npm install' in $FrontendPath." }
}

# 'grunt serve' compiles SCSS with Compass first; without Ruby/Compass that step fails, so run the
# same tasks minus compass:dev (SCSS edits are then not recompiled while watching).
if (Get-Command compass -ErrorAction SilentlyContinue) {
    $tasks = @('serve')
} else {
    Write-Warning 'Compass (Ruby) is not installed: SCSS changes will not be compiled. HTML/JS/translation changes reload normally.'
    $tasks = @('clean:server', 'copy:server', 'connect:livereload', 'watch')
}

Write-Host ''
Write-Host "UI (Grunt): http://localhost:${gruntPort}/?baseApiUrl=https://localhost:$apiPort/fineract-provider/api/v1"
Write-Host "First time: open $healthUrl and accept the certificate warning, or login fails."
Write-Host 'Press Ctrl+C to stop Grunt, then run: docker\grunt-ui.ps1 -Action stop  (to bring the Docker UI back)'
Write-Host ''
Push-Location $FrontendPath
try {
    & $grunt @tasks
} finally {
    Pop-Location
}
