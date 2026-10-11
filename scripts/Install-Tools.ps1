. "$PSScriptRoot\Common.ps1"
$toolsDirectory = Join-Path $ProjectRoot '.tools'
$downloadsDirectory = Join-Path $toolsDirectory 'downloads'
New-Item -ItemType Directory -Force -Path $downloadsDirectory | Out-Null
$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'tools-manifest.json') -Raw | ConvertFrom-Json
foreach ($tool in $manifest) {
    $archive = Join-Path $downloadsDirectory $tool.archive
    if (-not (Test-Path -LiteralPath $archive)) {
        Write-Output "Downloading $($tool.name)..."
        Invoke-WebRequest -Uri $tool.url -OutFile $archive -TimeoutSec 900
    }
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $tool.sha256) {
        throw "Checksum mismatch for $($tool.name). The archive was not extracted."
    }
    $executable = Join-Path $toolsDirectory $tool.executable
    if (-not (Test-Path -LiteralPath $executable)) {
        Expand-Archive -LiteralPath $archive -DestinationPath (Join-Path $toolsDirectory $tool.destination) -Force
    }
    Write-Output "$($tool.name): checksum verified and ready."
}
