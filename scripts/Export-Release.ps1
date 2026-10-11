#requires -Version 7.4
param([switch]$IncludeRuntimes,[string]$OutputDirectory,[string]$DataDirectory,[string]$AccountListPath)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$withData=-not [string]::IsNullOrWhiteSpace($DataDirectory)
if ($withData -ne (-not [string]::IsNullOrWhiteSpace($AccountListPath))) { throw 'DataDirectory and AccountListPath must be provided together.' }
if (-not $OutputDirectory) { $OutputDirectory=Join-Path $root 'releases' }
[xml]$pom=Get-Content -LiteralPath (Join-Path $root 'backend/pom.xml') -Raw
$version=[string]$pom.project.version
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid version.' }
$suffix=(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,6)
$stage=Join-Path $root ".runtime/release-$suffix"
New-Item -ItemType Directory -Path $stage,$OutputDirectory,(Join-Path $stage 'backend'),(Join-Path $stage 'frontend'),(Join-Path $stage 'scripts'),(Join-Path $stage 'deploy'),(Join-Path $stage 'docs') -Force | Out-Null
if($withData){. "$PSScriptRoot/Portable-Common.ps1";Protect-PortablePath $stage}
Copy-Item -LiteralPath (Join-Path $root "backend/target/campus-server-$version.jar") -Destination (Join-Path $stage 'backend')
Copy-Item -LiteralPath (Join-Path $root 'frontend/dist') -Destination (Join-Path $stage 'frontend') -Recurse
foreach ($name in @('Portable-Common.ps1','Start-Portable.ps1','Stop-Portable.ps1','Install-PortableRuntime.ps1','Backup-Data.ps1','Restore-Data.ps1','Verify-Release.ps1','Initialize-PackageData.ps1')) { Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $stage 'scripts') }
foreach ($name in @('portable.json','runtime-manifest.json','Caddyfile.template')) { Copy-Item -LiteralPath (Join-Path $root "deploy/$name") -Destination (Join-Path $stage 'deploy') }
foreach ($name in @('17-windows-release.md','18-stage5-verification.md','16-concurrency.md','peak-load-1000-20261010.json','stage5-test-results.json','stage5-fresh-http.json','stage5-restored-http.json','stage5-lifecycle.json')) { Copy-Item -LiteralPath (Join-Path $root "docs/$name") -Destination (Join-Path $stage 'docs') }
Copy-Item -LiteralPath (Join-Path $root 'docs/17-windows-release.md') -Destination (Join-Path $stage 'README.md')
if ($withData) {
    $dataManifest=Get-Content -LiteralPath (Join-Path $DataDirectory 'backup.json') -Raw | ConvertFrom-Json
    if ($dataManifest.format -ne 1 -or -not $dataManifest.tables.sys_user -or -not $dataManifest.checksums -or (Get-FileHash -LiteralPath (Join-Path $DataDirectory 'campus.sql') -Algorithm SHA256).Hash -ne $dataManifest.sha256) { throw 'Packaged database backup is invalid.' }
    New-Item -ItemType Directory -Path (Join-Path $stage 'migration'),(Join-Path $stage 'credentials') | Out-Null
    Copy-Item -LiteralPath (Join-Path $DataDirectory 'backup.json'),(Join-Path $DataDirectory 'campus.sql') -Destination (Join-Path $stage 'migration')
    Copy-Item -LiteralPath $AccountListPath -Destination (Join-Path $stage 'credentials/initial-accounts.txt')
    Copy-Item -LiteralPath (Join-Path $root 'docs/19-data-package.md') -Destination (Join-Path $stage 'README.md')
    foreach($name in @('19-data-package.md','20-data-package-verification.md','seed-package-verification.json','seed-package-http-first.json','seed-package-http-restart.json')){if(Test-Path -LiteralPath (Join-Path $root ('docs/'+$name))){Copy-Item -LiteralPath (Join-Path $root ('docs/'+$name)) -Destination (Join-Path $stage 'docs')}}
}
foreach ($entry in @{Start='Start-Portable';Stop='Stop-Portable';Install='Install-PortableRuntime'}.GetEnumerator()) {
    $lines=@('@echo off','where pwsh >nul 2>nul','if errorlevel 1 (','  echo Install PowerShell 7.4 or newer first: https://aka.ms/powershell-release?tag=stable','  pause','  exit /b 1',')',('pwsh -NoLogo -NoProfile -File "%~dp0scripts\'+$entry.Value+'.ps1"'),'pause')
    $lines -join "`r`n" | Set-Content -LiteralPath (Join-Path $stage ($entry.Key+'.cmd')) -Encoding ascii
}
$runtimeSources=@()
if ($IncludeRuntimes) {
    $tools=Get-Content -LiteralPath (Join-Path $root 'deploy/runtime-manifest.json') -Raw | ConvertFrom-Json
    foreach ($tool in $tools) {
        $source=Join-Path $root ('.tools/downloads/'+$tool.archive)
        if ((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -ne $tool.sha256) { throw "Runtime archive checksum mismatch: $($tool.name)" }
        $runtimeSources += @{source=$source;path=('.tools/downloads/'+$tool.archive);sha256=$tool.sha256;bytes=(Get-Item -LiteralPath $source).Length}
    }
}
$files=foreach ($file in Get-ChildItem -LiteralPath $stage -File -Recurse -Force) { @{path=[IO.Path]::GetRelativePath($stage,$file.FullName).Replace('\','/');sha256=(Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash;bytes=$file.Length} }
foreach ($entry in $runtimeSources) { $files += @{path=$entry.path;sha256=$entry.sha256;bytes=$entry.bytes} }
@{product='campus';version=$version;stage=5;createdAt=[DateTime]::UtcNow.ToString('o');windowsArchitecture='x64';requires='PowerShell 7.4+; Windows VC++ 2019/2022 x64 runtime for MySQL';runtimeArchivesIncluded=[bool]$IncludeRuntimes;databaseDataIncluded=$withData;initialAccountListIncluded=$withData;files=@($files)} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $stage 'manifest.json') -Encoding utf8
$kind=if ($IncludeRuntimes) { 'windows-x64-offline' } else { 'windows-x64-online' }
if ($withData) { $kind += '-with-data' }
$archive=Join-Path ([IO.Path]::GetFullPath($OutputDirectory)) "campus-$version-$kind-$suffix.zip"
$zip=[IO.Compression.ZipFile]::Open($archive,[IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($file in Get-ChildItem -LiteralPath $stage -File -Recurse -Force) { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$file.FullName,[IO.Path]::GetRelativePath($stage,$file.FullName).Replace('\','/'),[IO.Compression.CompressionLevel]::Fastest) | Out-Null }
    # Archives are already compressed: stream directly into ZIP, avoiding a duplicate 500 MB staging copy.
    foreach ($entry in $runtimeSources) { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$entry.source,$entry.path,[IO.Compression.CompressionLevel]::NoCompression) | Out-Null }
} finally { $zip.Dispose() }
if($withData){Protect-PortablePath $archive}
(Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash+'  '+[IO.Path]::GetFileName($archive) | Set-Content -LiteralPath ($archive+'.sha256') -Encoding ascii
Write-Output "Packaging workspace (runtime archives are streamed into ZIP): $stage"
Write-Output "Release archive: $archive"
