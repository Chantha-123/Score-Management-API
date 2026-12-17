# Dumps this laptop's app data (fineract_default) to data\fineract_default.sql so
# another laptop can start with the same data (import-data.ps1 there).
#   powershell -ExecutionPolicy Bypass -File export-data.ps1
# fineract_tenants is not exported: its connection row holds this laptop's
# DB_PASSWORD, and each laptop keeps its own.
. "$PSScriptRoot\common.ps1"

$dbId = Get-DbContainerId
if (-not $dbId) { throw 'The db container is not running; start it first (start.ps1 or db.ps1 -Action up).' }

# Dump inside the container and copy the file out: piping a native command's
# output through PowerShell 5.1 re-encodes it and corrupts the SQL. No double quotes
# inside sh -c: PowerShell 5.1 strips them from native-command arguments.
Write-Host 'Dumping fineract_default ...'
Invoke-DbCompose exec -T db sh -c 'MYSQL_PWD=$MARIADB_ROOT_PASSWORD mariadb-dump -uroot --single-transaction --routines --triggers --events --databases fineract_default > /tmp/fineract_default.sql'
New-Item -ItemType Directory -Force data | Out-Null
Invoke-Docker cp "${dbId}:/tmp/fineract_default.sql" data\fineract_default.sql
Invoke-DbCompose exec -T db rm -f /tmp/fineract_default.sql

Write-Host ("Done: data\fineract_default.sql ({0:N1} MB)." -f ((Get-Item data\fineract_default.sql).Length / 1MB))
Write-Host 'Copy the data folder next to the other laptop''s start.ps1 and run import-data.ps1 there.'
