#requires -Version 7.4
. "$PSScriptRoot/Portable-Common.ps1"
$manifest=Get-Content -LiteralPath (Join-Path $PortableRoot 'deploy/runtime-manifest.json') -Raw | ConvertFrom-Json
$downloads=Join-Path $PortableTools 'downloads'
New-Item -ItemType Directory -Force -Path $downloads | Out-Null
foreach ($tool in $manifest) {
    $archive=Join-Path $downloads $tool.archive
    if (-not (Test-Path -LiteralPath $archive)) { Write-Output "Downloading $($tool.name)..."; Invoke-WebRequest -Uri $tool.url -OutFile $archive -TimeoutSec 900 }
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $tool.sha256) { throw "Checksum mismatch: $($tool.name). No extraction performed." }
    if (-not (Test-Path -LiteralPath (Join-Path $PortableTools $tool.executable))) { Expand-Archive -LiteralPath $archive -DestinationPath (Join-Path $PortableTools $tool.destination) -Force }
    Write-Output "$($tool.name): archive verified, runtime ready."
}
