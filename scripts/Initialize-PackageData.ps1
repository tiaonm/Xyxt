#requires -Version 7.4
. "$PSScriptRoot/Portable-Common.ps1"
$seed=Join-Path $PortableRoot 'migration'
$seedFile=Join-Path $seed 'backup.json'
if (-not (Test-Path -LiteralPath $seedFile)) { return }
$manifest=Get-Content -LiteralPath $seedFile -Raw | ConvertFrom-Json
$markerPath=Join-Path $PortableRuntime 'package-data-imported.json'
$cfg=Get-PortableSettings
$secrets=Get-PortableSecrets
if (Test-Path -LiteralPath $markerPath) {
    $marker=Get-Content -LiteralPath $markerPath -Raw | ConvertFrom-Json
    if ($marker.sha256 -ne $manifest.sha256 -or $marker.dataPath -ne $secrets.dataPath -or $marker.databasePort -ne $cfg.databasePort) { throw 'The imported database belongs to a different package or instance; automatic import refused.' }
    return
}
if (Get-PortableProcess 'backend') { throw 'Cannot initialize packaged data while backend is running.' }
if ((Get-FileHash -LiteralPath (Join-Path $seed 'campus.sql') -Algorithm SHA256).Hash -ne $manifest.sha256) { throw 'Packaged data checksum mismatch.' }
$client=New-PortableClientFile $cfg.databasePort 'campus_app' $secrets.appPassword
try {
    $tables=Get-PortableCounts $client
    if ($tables.Count -ne 0) {
        # Recover only an exactly completed import whose marker write was interrupted.
        if ($tables.Count -ne @($manifest.tables.PSObject.Properties).Count) { throw 'Existing database differs from packaged data. No rows or passwords were overwritten.' }
        $checksums=Get-PortableChecksums $client $tables
        foreach ($entry in $manifest.tables.PSObject.Properties) {
            if (-not $tables.Contains($entry.Name) -or $tables[$entry.Name] -ne $entry.Value -or $checksums[$entry.Name] -ne $manifest.checksums.($entry.Name)) { throw 'Existing database differs from packaged data. No rows or passwords were overwritten.' }
        }
    }
} finally { Remove-Item -LiteralPath $client }
if ($tables.Count -eq 0) { & "$PSScriptRoot/Restore-Data.ps1" -BackupDirectory $seed }
@{sha256=$manifest.sha256;dataPath=$secrets.dataPath;databasePort=$cfg.databasePort;importedAt=[DateTime]::UtcNow.ToString('o')} | ConvertTo-Json | Set-Content -LiteralPath $markerPath -Encoding utf8
Write-Output 'Packaged accounts and data are ready. Initialization will not repeat on later starts.'
