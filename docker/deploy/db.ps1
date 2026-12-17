# DBA tool for the database stack (compose.db.yml). App deploys (start.ps1) never change the
# database; everything that does goes through here, and every change takes a backup first.
#
#   powershell -ExecutionPolicy Bypass -File db.ps1 -Action <action> [...]
#
#   up             start the database, or recreate it to apply .env changes (DB_PORT, DB_BIND_ADDRESS)
#   stop           stop the database (stop the app first: start.ps1 -Action down)
#   ps | logs      status / follow logs
#   backup         dump fineract_tenants + fineract_default to data\backups\db-<time>.sql
#   migrate        backup, then apply the Liquibase changesets of the API image IMAGE_TAG
#   sql -File x    backup, then run SQL script x against fineract_default (-Database to change)
#   upgrade-image -Tag t   backup, then move the database container to image db-t (data kept)
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('up', 'stop', 'ps', 'logs', 'backup', 'migrate', 'sql', 'upgrade-image')][string]$Action,
    [string]$File,
    [ValidatePattern('^[A-Za-z0-9_]+$')][string]$Database = 'fineract_default',
    [string]$Tag
)
. "$PSScriptRoot\common.ps1"

if (-not (Get-EnvValue 'DB_IMAGE_TAG' '')) {
    throw 'DB_IMAGE_TAG is not set in .env. Run start.ps1 once (it pins it), or set it by hand.'
}

switch ($Action) {
    'up' {
        Initialize-DbResources | Out-Null
        Invoke-DbCompose up -d
        Wait-Healthy (Get-DbContainerId) 'db'
    }
    'stop' { Invoke-DbCompose stop }
    'ps' { Invoke-DbCompose ps }
    'logs' { Invoke-DbCompose logs -f --tail 100 }
    'backup' { Backup-Db }
    'migrate' {
        $tag = Get-EnvValue 'IMAGE_TAG' ''
        if (-not (Test-Image "${repo}:api-$tag")) { throw "${repo}:api-$tag is not on this laptop; run start.ps1 -Action pull first." }
        Backup-Db
        Write-Host "Applying the database changes shipped in api-$tag ..."
        Invoke-ApiMigration
        Invoke-Docker compose up -d frontend
        Write-Host 'Migration done.'
    }
    'sql' {
        if (-not $File -or -not (Test-Path $File)) { throw 'Give the script: db.ps1 -Action sql -File <path\to\script.sql>' }
        Assert-DbRunning | Out-Null
        Backup-Db
        Invoke-SqlFile $File $Database
        Write-Host 'Script applied. Restart the API if it caches what changed: docker compose restart api'
    }
    'upgrade-image' {
        if (-not $Tag) { throw 'Give the new database image tag: db.ps1 -Action upgrade-image -Tag <tag>' }
        $image = "${repo}:db-$Tag"
        if (-not (Test-Image $image)) { Invoke-Docker pull $image }
        Backup-Db
        # The data volume is kept; the image's initdb scripts run only on an empty volume, so a new
        # image changes the server, never the data.
        Set-EnvValue 'DB_IMAGE_TAG' $Tag
        Write-Host "Recreating the database container on $image ..."
        Invoke-DbCompose up -d
        Wait-Healthy (Get-DbContainerId) 'db'
        Write-Host "Database now runs $image."
    }
}
