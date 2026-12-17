# Builds the API and frontend images as tags of one Docker Hub repository
# (<Repo>:api-<Tag>, <Repo>:frontend-<Tag>) and optionally pushes them, so a
# testing laptop only needs docker\deploy's small files and pulls the images itself.
#
# The database image (<Repo>:db-<Tag>) is NOT part of a normal release: deployed databases
# never take a new image from a deploy. Build it only with -IncludeDb, when the DBA needs a
# new MariaDB server image (applied with db.ps1 -Action upgrade-image) or for fresh installs.
#
#   docker login                       # once, as the Docker Hub account that owns the repo
#   powershell -ExecutionPolicy Bypass -File docker\build-images.ps1 -Tag 1.0.0 -Push
#
# Options: -Repo pichoudam/mini_pawnshop_v1  -FrontendPath ..\Score-Management-System-Frontend
#          -NoBuild (push/export what is already built)  -Export (also write deploy\images\score-images.tar for offline laptops)
#          -IncludeDb (also build/push/export <Repo>:db-<Tag>)
param(
    [Parameter(Mandatory = $true)][string]$Tag,
    [string]$Repo = 'pichoudam/mini_pawnshop_v1',
    # Defaulted below: Windows PowerShell 5.1 leaves $PSScriptRoot empty in param defaults.
    [string]$FrontendPath,
    [switch]$Push,
    [switch]$NoBuild,
    [switch]$Export,
    [switch]$IncludeDb
)
$ErrorActionPreference = 'Stop'
if (-not $FrontendPath) { $FrontendPath = Join-Path $PSScriptRoot '..\..\Score-Management-System-Frontend' }
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$env:DOCKER_BUILDKIT = '1'

function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "docker $($args -join ' ') failed with exit code $LASTEXITCODE" }
}

$dbImage = "${Repo}:db-$Tag"
$apiImage = "${Repo}:api-$Tag"
$frontendImage = "${Repo}:frontend-$Tag"
$images = @($apiImage, $frontendImage)
if ($IncludeDb) { $images = @($dbImage) + $images }

if (-not $NoBuild) {
    $FrontendPath = (Resolve-Path $FrontendPath).Path

    if ($IncludeDb) {
        Write-Host "==> Building $dbImage"
        Invoke-Docker build -f (Join-Path $repoRoot 'docker\db\Dockerfile') -t $dbImage $repoRoot
    }

    Write-Host "==> Building $apiImage (first build takes several minutes)"
    Invoke-Docker build --target production -t $apiImage $repoRoot

    Write-Host "==> Building $frontendImage"
    Invoke-Docker build --target production -t $frontendImage $FrontendPath
}

if ($Push) {
    foreach ($image in $images) {
        Write-Host "==> Pushing $image"
        Invoke-Docker push $image
    }
    Write-Host "Pushed. On the testing laptop set IMAGE_TAG=$Tag in docker\deploy\.env and run start.ps1 (or start.sh)."
    Write-Host 'If this release changes the database schema, the DBA then runs db.ps1 -Action migrate there.'
}

if ($Export) {
    $outDir = Join-Path $PSScriptRoot 'deploy\images'
    New-Item -ItemType Directory -Force $outDir | Out-Null
    $tar = Join-Path $outDir 'score-images.tar'
    Write-Host "==> Exporting images to $tar"
    Invoke-Docker save -o $tar @images
    Write-Host ("Done. {0:N0} MB. For offline laptops: copy it to docker\deploy\images and run start.ps1 -Action load." -f ((Get-Item $tar).Length / 1MB))
}
