#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$BackupDirectory)
. "$PSScriptRoot/Portable-Common.ps1"
if (Get-PortableProcess 'backend') { throw 'Stop the backend before restore.' }
$backup=(Resolve-Path -LiteralPath $BackupDirectory).Path
$manifest=Get-Content -LiteralPath (Join-Path $backup 'backup.json') -Raw | ConvertFrom-Json
$sql=Join-Path $backup 'campus.sql'
if ($manifest.format -ne 1 -or $manifest.database -ne 'campus' -or -not $manifest.tables.sys_user -or -not $manifest.checksums -or @($manifest.checksums.PSObject.Properties).Count -ne @($manifest.tables.PSObject.Properties).Count -or (Get-FileHash -LiteralPath $sql -Algorithm SHA256).Hash -ne $manifest.sha256) { throw 'Backup format or checksum is invalid; nothing imported.' }
& "$PSScriptRoot/Start-Portable.ps1" -DatabaseOnly
$cfg=Get-PortableSettings; $secret=Get-PortableSecrets
$client=New-PortableClientFile $cfg.databasePort 'campus_app' $secret.appPassword
try {
    $tables=Get-PortableCounts $client
    if ($tables.Count -ne 0) { throw 'Target database is not empty. Restore refused; no tables deleted or overwritten.' }
    # Only restore backups you trust. The app-scoped database user cannot change MySQL system accounts.
    Invoke-PortableClient (Join-Path $PortableMysql 'mysql.exe') @("--defaults-file=$client",'--binary-mode','campus') $sql | Out-Null
    $restored=Get-PortableCounts $client
    if ($restored.Count -ne @($manifest.tables.PSObject.Properties).Count) { throw 'Restored table count differs.' }
    foreach ($entry in $manifest.tables.PSObject.Properties) { if (-not $restored.Contains($entry.Name) -or $restored[$entry.Name] -ne $entry.Value) { throw "Restored row count differs: $($entry.Name)" } }
    if (-not $manifest.checksums -or @($manifest.checksums.PSObject.Properties).Count -ne $restored.Count) { throw 'Table checksums missing in backup manifest.' }
    $checksums=Get-PortableChecksums $client $restored
    foreach ($entry in $manifest.checksums.PSObject.Properties) { if ($checksums[$entry.Name] -ne $entry.Value) { throw "Restored content checksum differs: $($entry.Name)" } }
    Write-Output "PASS: restored $($restored.Count) tables with matching row counts and content checksums. Existing web usernames/password hashes preserved."
} finally { Remove-Item -LiteralPath $client }
