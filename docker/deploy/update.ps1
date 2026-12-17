# Updates an existing installation to a release that has database changes, in one command:
#   powershell -ExecutionPolicy Bypass -File update.ps1 -Tag 1.0.16 -Sql sql\1.0.16-insert-code-values.sql
#
# Pulls the new images while the old version still runs, stops the app, backs up the database,
# applies the migrations in api-<Tag>, runs the SQL script and starts the app. Clients, loans and
# users are kept. Also moves the old single-stack layout to the separate database stack.
# -Yes skips the confirmation question.
param(
    [Parameter(Mandatory = $true)][ValidatePattern('^[A-Za-z0-9._-]+$')][string]$Tag,
    [string]$Sql,
    [switch]$Yes
)
# Checked before common.ps1, which would create a new .env with passwords that don't fit the existing database.
if (-not (Test-Path "$PSScriptRoot\.env")) {
    throw 'No .env in this folder. Copy these files into the existing deploy folder (the one with .env). For a first install use start.ps1.'
}
. "$PSScriptRoot\common.ps1"

if (-not (Test-DbVolume)) { throw "No database volume $dbVolume on this PC. For a first install use start.ps1." }
if ($Sql -and -not (Test-Path $Sql)) { throw "SQL script not found: $Sql" }
$oldTag = Get-EnvValue 'IMAGE_TAG' ''
if (-not $oldTag) { throw 'IMAGE_TAG is not set in .env.' }

Write-Host "Update $oldTag -> $Tag (project $project, database volume $dbVolume)"
$newImages = @("${repo}:api-$Tag", "${repo}:frontend-$Tag")
if ((Test-Path images\score-images.tar) -and ($newImages | Where-Object { -not (Test-Image $_) })) {
    Invoke-Docker load -i images\score-images.tar
}
foreach ($image in $newImages) { if (-not (Test-Image $image)) { Invoke-Docker pull $image } }

if (-not $Yes) {
    $answer = Read-Host 'Images are ready. The app will be offline for several minutes. Type YES to continue'
    if ($answer -ne 'YES') { Write-Host 'Cancelled; nothing was changed.'; return }
}

$backup = ''
$migrating = $false
try {
    Initialize-DbResources | Out-Null
    Write-Host 'Stopping the app ...'
    Invoke-Docker compose stop frontend api

    # Same one-time pin as start.ps1: the database stays on the image it already runs.
    $legacyDbTag = Remove-LegacyDbContainer
    if (-not (Get-EnvValue 'DB_IMAGE_TAG' '')) {
        $pin = $legacyDbTag
        if (-not $pin) { $pin = $oldTag }
        Set-EnvValue 'DB_IMAGE_TAG' $pin
        Write-Host "Pinned DB_IMAGE_TAG=$pin in .env."
    }
    Invoke-DbCompose up -d --no-recreate
    Wait-Healthy (Get-DbContainerId) 'db'

    Backup-Db
    $backup = 'data\backups\' + (Get-ChildItem data\backups\db-*.sql | Sort-Object LastWriteTime | Select-Object -Last 1).Name
    Write-Host 'Before the update:'
    Invoke-SqlFile sql\summary.sql

    Set-EnvValue 'IMAGE_TAG' $Tag
    $migrating = $true
    Invoke-ApiMigration
    if ($Sql) { Invoke-SqlFile $Sql }

    Invoke-Docker compose up -d
    Wait-Api
    Write-Host 'After the update (clients, loans, transactions and users must match):'
    Invoke-SqlFile sql\summary.sql
} catch {
    Write-Host ''
    Write-Host "UPDATE FAILED: $_" -ForegroundColor Red
    if ($migrating) {
        Write-Host "The database may be partly updated. To go back to ${oldTag}:"
        Write-Host '  1. powershell -ExecutionPolicy Bypass -File start.ps1 -Action down'
        Write-Host "  2. powershell -ExecutionPolicy Bypass -File db.ps1 -Action sql -File $backup -Database mysql"
        Write-Host "  3. set IMAGE_TAG=$oldTag in .env, then run start.ps1"
    } else {
        Write-Host "The database was not changed. Run start.ps1 to start $oldTag again."
    }
    exit 1
}

Write-Host ''
Write-Host "Updated to $Tag. Open http://localhost:$(Get-EnvValue 'WEB_PORT' '9002')/ and check a loan before staff start using it."
Write-Host "Backup from before the update: $backup (previous version: $oldTag)"
