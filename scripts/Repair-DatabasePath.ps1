. "$PSScriptRoot\Common.ps1"
# Run only while the project database is stopped. Retain the complete original as a backup.
$probe = [Net.Sockets.TcpClient]::new()
try {
    if ($probe.ConnectAsync('127.0.0.1',3307).Wait(500) -and $probe.Connected) { throw 'Stop MySQL before repairing its storage path.' }
} catch [AggregateException] { } finally { $probe.Dispose() }
$source = [IO.Path]::GetFullPath((Join-Path $RuntimeDirectory 'mysql-data'))
$destination = (Get-AsciiProjectRoot) + '-data'
if (-not (Test-Path -LiteralPath $source)) { throw 'Existing database directory not found.' }
$sourceItem = Get-Item -LiteralPath $source
if ($sourceItem.LinkType) {
    if ($sourceItem.LinkType -eq 'Junction' -and $sourceItem.Target -eq $destination) { Write-Output 'Database already uses persistent ASCII storage.'; return }
    throw 'Unexpected database link. Refusing to modify it.'
}
if (Test-Path -LiteralPath $destination) { throw 'Destination already exists. Inspect it before retrying; nothing has been overwritten.' }
New-Item -ItemType Directory -Path $destination -Force | Out-Null
$files = Get-ChildItem -LiteralPath $source -Recurse -File | Where-Object { $_.Extension -ne '.dmp' }
foreach ($file in $files) {
    $relative = [IO.Path]::GetRelativePath($source,$file.FullName)
    $target = Join-Path $destination $relative
    New-Item -ItemType Directory -Path (Split-Path $target -Parent) -Force | Out-Null
    Copy-Item -LiteralPath $file.FullName -Destination $target
    if ((Get-FileHash -LiteralPath $file.FullName).Hash -ne (Get-FileHash -LiteralPath $target).Hash) { throw 'Database copy verification failed; original remains intact.' }
}
$backup = [IO.Path]::GetFullPath((Join-Path $RuntimeDirectory ('mysql-data-before-path-repair-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))))
$runtimeFull = [IO.Path]::GetFullPath($RuntimeDirectory) + [IO.Path]::DirectorySeparatorChar
if (-not $source.StartsWith($runtimeFull,[StringComparison]::OrdinalIgnoreCase) -or -not $backup.StartsWith($runtimeFull,[StringComparison]::OrdinalIgnoreCase)) { throw 'Backup path is outside project runtime.' }
Move-Item -LiteralPath $source -Destination $backup
New-Item -ItemType Junction -Path $source -Target $destination | Out-Null
Write-Output "Verified $($files.Count) database files. Original preserved at $backup. Active data: $destination"
