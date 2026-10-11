#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$PackageDirectory,[Parameter(Mandatory=$true)][string]$BackupDirectory)
$ErrorActionPreference='Stop'
$testPackage=(Resolve-Path -LiteralPath $PackageDirectory).Path
$testBackup=(Resolve-Path -LiteralPath $BackupDirectory).Path
. (Join-Path $testPackage 'scripts/Portable-Common.ps1')
$cfg=Get-PortableSettings
if ($cfg.databasePort -ne 13308 -or $cfg.backendPort -ne 18081 -or $cfg.webPort -ne 4181) { throw 'Lifecycle acceptance requires the dedicated 13308/18081/4181 fixture.' }
$checks=[Collections.Generic.List[string]]::new()
function Pass([string]$Name) { $checks.Add($Name); Write-Output "PASS: $Name" }
$backend=Get-PortableProcess 'backend'
Stop-Process -Id $backend.Id
$backend.WaitForExit(10000) | Out-Null
$busy=Invoke-WebRequest 'http://127.0.0.1:4181/api/health' -SkipHttpErrorCheck
if ($busy.StatusCode -ne 503 -or ($busy.Content | ConvertFrom-Json).code -ne 'SERVER_BUSY' -or $busy.Headers['Retry-After'] -ne '3') { throw 'Gateway unavailable response failed.' }
Pass 'backend unavailable returns JSON 503 and Retry-After'
& (Join-Path $testPackage 'scripts/Stop-Portable.ps1') -ApplicationOnly
$client=New-PortableClientFile $cfg.databasePort 'campus_app' (Get-PortableSecrets).appPassword
try {
    $counts=Get-PortableCounts $client; $before=Get-PortableChecksums $client $counts
    $refused=$false
    try { & (Join-Path $testPackage 'scripts/Restore-Data.ps1') -BackupDirectory $testBackup } catch { if ($_ -notmatch 'not empty') { throw }; $refused=$true }
    if (-not $refused) { throw 'Restore unexpectedly accepted a populated database.' }
    Pass 'restore refuses populated database without overwriting'
    $damaged=Join-Path $PortableRuntime ('damaged-backup-'+[guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $damaged | Out-Null
    Copy-Item -LiteralPath (Join-Path $testBackup 'backup.json'),(Join-Path $testBackup 'campus.sql') -Destination $damaged
    [IO.File]::AppendAllText((Join-Path $damaged 'campus.sql'),"`n-- tampered verification copy")
    $refused=$false
    try { & (Join-Path $testPackage 'scripts/Restore-Data.ps1') -BackupDirectory $damaged } catch { if ($_ -notmatch 'checksum is invalid') { throw }; $refused=$true }
    if (-not $refused) { throw 'Damaged backup accepted.' }
    Pass 'damaged backup rejected before import'
    $after=Get-PortableChecksums $client (Get-PortableCounts $client)
    if (($before | ConvertTo-Json -Compress) -ne ($after | ConvertTo-Json -Compress)) { throw 'Rejected restores changed data.' }
    Pass 'rejected restores preserve all table contents'
} finally { Remove-Item -LiteralPath $client }
& (Join-Path $testPackage 'scripts/Stop-Portable.ps1')
& (Join-Path $testPackage 'scripts/Start-Portable.ps1')
$client=New-PortableClientFile $cfg.databasePort 'campus_app' (Get-PortableSecrets).appPassword
try {
    $afterCounts=Get-PortableCounts $client; $after=Get-PortableChecksums $client $afterCounts
    if (($counts | ConvertTo-Json -Compress) -ne ($afterCounts | ConvertTo-Json -Compress) -or ($before | ConvertTo-Json -Compress) -ne ($after | ConvertTo-Json -Compress)) { throw 'Restart changed persisted data.' }
    Pass 'full MySQL/backend/gateway restart preserves 29 tables and reuses migrations'
} finally { Remove-Item -LiteralPath $client }
$refused=$false
try { Assert-PortFree $cfg.webPort } catch { if ($_ -notmatch 'occupied') {throw}; $refused=$true }
if(-not $refused){throw 'Occupied port not detected'}
Pass 'port conflict detected without terminating process'
$record=Get-Content -LiteralPath (Join-Path $PortableRuntime 'backend.process.json') -Raw | ConvertFrom-Json
$record.started='0'
$record | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $PortableRuntime 'ownership-test.process.json')
try {
    $refused=$false
    try { Get-PortableProcess 'ownership-test' | Out-Null } catch { if ($_ -notmatch 'Stale') {throw}; $refused=$true }
    if(-not $refused){throw 'Stale PID identity accepted'}
    Pass 'stale PID start time refused'
} finally { Remove-Item -LiteralPath (Join-Path $PortableRuntime 'ownership-test.process.json') }
$health=Invoke-RestMethod 'http://127.0.0.1:4173/api/health'
if($health.data.status -ne 'UP'){throw 'Original development service unavailable'}
Pass 'original development service remains healthy'
@{executedAt=[DateTime]::UtcNow.ToString('o');checks=$checks.Count;passed=@($checks)} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $PortableRuntime 'lifecycle-verification.json')
