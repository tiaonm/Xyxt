#requires -Version 7.4
param([string]$OutputDirectory,[switch]$Development)
. "$PSScriptRoot/Portable-Common.ps1"
Initialize-PortableStorage | Out-Null
if ($Development) {
    $pidFile=Join-Path $PortableRuntime 'backend.pid'
    if ((Test-Path -LiteralPath $pidFile) -and (Get-Process -Id ([int](Get-Content -LiteralPath $pidFile -Raw)) -ErrorAction SilentlyContinue)) { throw 'Stop the development backend first with Stop-Services.ps1 -BackendOnly; keep MySQL running.' }
    $secret=Get-Content -LiteralPath (Join-Path $PortableRuntime 'local-secrets.json') -Raw | ConvertFrom-Json
    $port=3307; $password=$secret.appPassword
} else {
    if (Get-PortableProcess 'backend') { throw 'Run Stop-Portable.ps1 -ApplicationOnly before backup; keep MySQL running.' }
    $cfg=Get-PortableSettings; $secret=Get-PortableSecrets; $port=$cfg.databasePort; $password=$secret.appPassword
}
if (-not $OutputDirectory) { $OutputDirectory=Join-Path $PortableRoot 'backups' }
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$backup=Join-Path ([IO.Path]::GetFullPath($OutputDirectory)) ('campus-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,6))
New-Item -ItemType Directory -Path $backup | Out-Null
Protect-PortablePath $backup
$client=New-PortableClientFile $port 'campus_app' $password
$tempDump=Join-Path (Get-PortableAlias) ('.runtime/dump-'+[guid]::NewGuid().ToString('N')+'.sql')
try {
    $before=Get-PortableCounts $client
    $checksums=Get-PortableChecksums $client $before
    if (-not $before.Contains('flyway_schema_history') -or -not $before.Contains('sys_user')) { throw 'Not an initialized campus database.' }
    Invoke-PortableClient (Join-Path $PortableMysql 'mysqldump.exe') @("--defaults-file=$client",'--single-transaction','--skip-lock-tables','--no-tablespaces','--set-gtid-purged=OFF','--hex-blob','--routines','--events','--triggers','--skip-add-drop-table',"--result-file=$tempDump",'campus') | Out-Null
    $after=Get-PortableCounts $client
    $afterChecksums=Get-PortableChecksums $client $after
    if (($checksums | ConvertTo-Json -Compress) -ne ($afterChecksums | ConvertTo-Json -Compress)) { throw 'Table contents changed during backup; stop all writers and retry.' }
    if (($before | ConvertTo-Json -Compress) -ne ($after | ConvertTo-Json -Compress)) { throw 'Database changed during backup; retry with all writers stopped.' }
    $sql=Join-Path $backup 'campus.sql'
    Copy-Item -LiteralPath $tempDump -Destination $sql
    @{format=1;createdAt=[DateTime]::UtcNow.ToString('o');database='campus';mysql='8.4.11';sha256=(Get-FileHash -LiteralPath $sql -Algorithm SHA256).Hash;tables=$before;checksums=$checksums} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $backup 'backup.json') -Encoding utf8
    Write-Output "Verified logical backup: $backup"
    Write-Output 'Contains private business data and password hashes. Transfer the entire backup directory securely.'
} finally { Remove-Item -LiteralPath $client; if (Test-Path -LiteralPath $tempDump) { Remove-Item -LiteralPath $tempDump } }
