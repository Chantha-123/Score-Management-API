# Shared helpers, dot-sourced by start.ps1, db.ps1, export-data.ps1 and import-data.ps1.
#
# Two compose projects share this folder and its .env:
#   compose.yml     app: api + frontend, project <PROJECT_NAME>      (start.ps1: every deploy)
#   compose.db.yml  db only, project <PROJECT_NAME>-db               (db.ps1: DBA only)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "docker $($args -join ' ') failed with exit code $LASTEXITCODE" }
}

# The database project. Never use plain `docker compose` for the db: that is the app project.
function Invoke-DbCompose { Invoke-Docker compose -f compose.db.yml @args }

function Get-EnvValue([string]$name, [string]$default) {
    $line = Get-Content .env | Where-Object { $_ -match "^$name=" } | Select-Object -First 1
    if ($line) { $value = $line.Substring($name.Length + 1).Trim(); if ($value) { return $value } }
    return $default
}

# Sets NAME=value in .env, replacing the line or appending it.
function Set-EnvValue([string]$name, [string]$value) {
    $lines = @(Get-Content .env)
    if ($lines | Where-Object { $_ -match "^$name=" }) {
        $lines = $lines | ForEach-Object { if ($_ -match "^$name=") { "$name=$value" } else { $_ } }
    } else {
        $lines += "$name=$value"
    }
    $lines | Set-Content -Encoding ascii .env
}

# `docker images -q` prints nothing (and no stderr) for a missing image. `docker image inspect`
# writes "No such image" to stderr, which Windows PowerShell 5.1 turns into a terminating error here.
function Test-Image([string]$image) { [bool](& docker images -q $image) }

# Output of a docker command that may legitimately fail (nothing found); '' instead of an error.
function Get-DockerOutput {
    $ErrorActionPreference = 'Continue'   # 5.1 would turn stderr into a terminating error under 'Stop'
    try { $out = & docker @args 2>$null; if ($LASTEXITCODE -eq 0) { return "$out".Trim() } } catch { }
    return ''
}

function New-Secret { -join ((48..57) + (97..122) | Get-Random -Count 24 | ForEach-Object { [char]$_ }) }

if (-not (Test-Path .env)) {
    (Get-Content .env.example) `
        -replace '^DB_ROOT_PASSWORD=$', "DB_ROOT_PASSWORD=$(New-Secret)" `
        -replace '^DB_PASSWORD=$', "DB_PASSWORD=$(New-Secret)" |
        Set-Content -Encoding ascii .env
    Write-Host 'Created .env with generated database passwords (keep this file).'
}

$project = Get-EnvValue 'PROJECT_NAME' 'score-test'
$repo = Get-EnvValue 'IMAGE_REPO' 'pichoudam/mini_pawnshop_v1'
$dbVolume = "${project}_database"
$dbNetwork = "${project}_dbnet"

function Test-DbVolume { [bool]((& docker volume ls -q) | Where-Object { $_ -eq $dbVolume }) }

# The external network and volume compose.db.yml / compose.yml expect. Returns $true when the
# data volume did not exist yet, i.e. this is a brand-new, empty database.
function Initialize-DbResources {
    if (-not ((& docker network ls --format '{{.Name}}') | Where-Object { $_ -eq $dbNetwork })) {
        Invoke-Docker network create $dbNetwork | Out-Null
    }
    if (Test-DbVolume) { return $false }
    Invoke-Docker volume create $dbVolume | Out-Null
    Write-Host "Created database volume $dbVolume (new, empty database)."
    return $true
}

# Id of the db container of the database project ('' if there is none).
function Get-DbContainerId { Get-DockerOutput compose -f compose.db.yml ps -a -q db }

# Before the split the db ran inside the app project. Its container (not its data: the volume
# has the same name and is reused) must go so the database project can take over the port.
# Returns the db image tag it ran, or ''.
function Remove-LegacyDbContainer {
    $id = Get-DockerOutput ps -aq --filter "label=com.docker.compose.project=$project" --filter 'label=com.docker.compose.service=db'
    if (-not $id) { return '' }
    $image = Get-DockerOutput inspect -f '{{.Config.Image}}' $id
    Write-Host "Moving the database out of the app stack (container only; data volume $dbVolume is kept) ..."
    Get-DockerOutput compose stop api | Out-Null   # the API holds connections to it
    Invoke-Docker stop -t 60 $id | Out-Null
    Invoke-Docker rm $id | Out-Null
    if ($image -match ':db-(.+)$') { return $Matches[1] }
    return ''
}

# Waits until a container's healthcheck reports healthy.
function Wait-Healthy([string]$id, [string]$name, [int]$minutes = 15) {
    $deadline = (Get-Date).AddMinutes($minutes)
    while ($true) {
        $state = Get-DockerOutput inspect -f '{{.State.Health.Status}}' $id
        Write-Host "  ${name}: $state"
        if ($state -eq 'healthy' -or (Get-Date) -gt $deadline) { break }
        Start-Sleep -Seconds 10
    }
    if ($state -ne 'healthy') { throw "$name did not become healthy; check its logs (docker logs $id)." }
}

function Wait-Api { Wait-Healthy (Get-DockerOutput compose ps -q api) 'api' }

# Starts the API once with Liquibase on, so it applies the changesets in its image to the
# database, then restarts it with Liquibase off again (the normal state).
function Invoke-ApiMigration {
    Write-Host 'Starting the API with database migrations ON (can take several minutes) ...'
    $env:RUN_DB_MIGRATIONS = 'true'
    try {
        Invoke-Docker compose up -d --force-recreate api
        Wait-Api
    } finally {
        Remove-Item Env:RUN_DB_MIGRATIONS -ErrorAction SilentlyContinue
    }
    Write-Host 'Migrations applied. Restarting the API with migrations OFF ...'
    Invoke-Docker compose up -d --force-recreate api
    Wait-Api
}

function Assert-DbRunning {
    $id = Get-DbContainerId
    if (-not $id -or (Get-DockerOutput inspect -f '{{.State.Running}}' $id) -ne 'true') {
        throw 'The database is not running: db.ps1 -Action up'
    }
    return $id
}

# No double quotes inside sh -c: PowerShell 5.1 strips them from native-command arguments.
function Backup-Db {
    $id = Assert-DbRunning
    New-Item -ItemType Directory -Force data\backups | Out-Null
    $out = "data\backups\db-$(Get-Date -Format 'yyyyMMdd-HHmmss').sql"
    Write-Host "Backing up to $out ..."
    Invoke-DbCompose exec -T db sh -c 'MYSQL_PWD=$MARIADB_ROOT_PASSWORD mariadb-dump -uroot --single-transaction --routines --triggers --events --databases fineract_tenants fineract_default > /tmp/backup.sql'
    # Copy out instead of piping: PowerShell 5.1 re-encodes piped native output and corrupts SQL.
    Invoke-Docker cp "${id}:/tmp/backup.sql" $out
    Invoke-DbCompose exec -T db rm -f /tmp/backup.sql
    Write-Host ("Backup done: $out ({0:N1} MB). It holds real data: keep it private." -f ((Get-Item $out).Length / 1MB))
}

# Runs a SQL script as root. Takes no backup: callers do that first.
function Invoke-SqlFile([string]$file, [string]$database = 'fineract_default') {
    $id = Assert-DbRunning
    Write-Host "Running $file on $database ..."
    Invoke-Docker cp (Resolve-Path $file).Path "${id}:/tmp/dba-script.sql"
    try {
        # --binary-mode keeps the script's bytes (Khmer text) as-is; any error stops the script.
        Invoke-DbCompose exec -T db sh -c "MYSQL_PWD=`$MARIADB_ROOT_PASSWORD mariadb -uroot -t --default-character-set=utf8mb4 --binary-mode $database < /tmp/dba-script.sql"
    } finally {
        Invoke-DbCompose exec -T db rm -f /tmp/dba-script.sql
    }
}
