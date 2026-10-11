param([string]$OutputDirectory)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
[xml]$pom = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\pom.xml') -Raw
$version = [string]$pom.project.version
if ($version -notmatch '^\d+\.\d+\.\d+(?:-[A-Za-z0-9.-]+)?$') { throw 'Unexpected project version.' }
$jarName = "campus-server-$version.jar"
$jarPath = Join-Path $projectRoot "backend\target\$jarName"
if (-not (Test-Path -LiteralPath $jarPath)) { throw 'Run scripts/Build-Backend.ps1 before exporting.' }
if (-not $OutputDirectory) { $OutputDirectory=Join-Path $projectRoot 'releases' }
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$outputRoot = (Resolve-Path -LiteralPath $OutputDirectory).Path
$suffix = (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,6)
$staging = Join-Path $projectRoot ".runtime\package-$suffix"
New-Item -ItemType Directory -Force -Path (Join-Path $staging 'backend'),(Join-Path $staging 'scripts'),(Join-Path $staging 'deploy') | Out-Null
# Deliberate allowlist: never copy .runtime, credentials, raw database files, logs or .tools.
Copy-Item -LiteralPath $jarPath -Destination (Join-Path $staging "backend\$jarName")
Copy-Item -LiteralPath (Join-Path $projectRoot 'scripts\Run-Backend.ps1') -Destination (Join-Path $staging 'scripts')
Copy-Item -LiteralPath (Join-Path $projectRoot 'deploy\backend.env.example') -Destination (Join-Path $staging 'deploy')
Copy-Item -LiteralPath (Join-Path $projectRoot 'docs\09-portability.md') -Destination (Join-Path $staging 'README.md')
$manifest = [ordered]@{
    component='campus-backend'; version=$version; stage=4;
    javaMajor=21; validatedDatabase='MySQL 8.4.11'; frontendIncluded=$false; databaseDataIncluded=$false;
    jar=$jarName; jarSha256=(Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash.ToLowerInvariant()
}
$manifest | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $staging 'manifest.json') -Encoding utf8
$archive = Join-Path $outputRoot "campus-backend-$version-$suffix.zip"
[System.IO.Compression.ZipFile]::CreateFromDirectory($staging,$archive)
Write-Output "Backend-only package created: $archive"
Write-Output 'Includes JAR, configuration template and portable launcher. Requires Java 21 and a MySQL database on the destination.'
