# Run against a throwaway Oracle database, separate from the local Compose project.
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$project = 'logiflow-cqrs-' + [guid]::NewGuid().ToString('N')
$compose = @('compose', '--project-name', $project, '--env-file', (Join-Path $root '.env'),
             '-f', (Join-Path $PSScriptRoot 'compose.cqrs.yaml'))

& docker @compose config --quiet
if ($LASTEXITCODE -ne 0) { throw 'Invalid Oracle test configuration' }
try {
    & docker @compose run --rm --build checks
    if ($LASTEXITCODE -ne 0) { throw 'Oracle validation failed. Keep SDA-68 open.' }
    Write-Host 'SDA-68 Oracle tests passed' -ForegroundColor Green
} finally {
    # Only the unique project created by this invocation has this volume.
    & docker @compose down --volumes
    if ($LASTEXITCODE -ne 0) { Write-Warning "Check temporary Docker project $project" }
}
