#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$PackageDirectory)
$ErrorActionPreference='Stop'
$sourceScripts=$PSScriptRoot
$sourceRoot=Split-Path $sourceScripts -Parent
$testPackage=(Resolve-Path -LiteralPath $PackageDirectory).Path
if(-not $testPackage.StartsWith((Join-Path $sourceRoot '.runtime/'),[StringComparison]::OrdinalIgnoreCase)){throw 'Use a dedicated test directory inside .runtime.'}
. (Join-Path $testPackage 'scripts/Portable-Common.ps1')
$cfg=Get-PortableSettings
if($cfg.databasePort -ne 13307 -or $cfg.backendPort -ne 18080 -or $cfg.webPort -ne 4180){throw 'Expected isolated acceptance ports.'}
$base='http://127.0.0.1:4180'
$passed=[Collections.Generic.List[string]]::new()
function Check([bool]$Condition,[string]$Name){if(-not $Condition){throw "FAIL: $Name"};$passed.Add($Name);Write-Host "PASS: $Name"}
$seed=Get-Content -LiteralPath (Join-Path $testPackage 'migration/backup.json') -Raw | ConvertFrom-Json
Check (Test-Path -LiteralPath (Join-Path $PortableRuntime 'package-data-imported.json')) 'first startup created import marker'
$client=New-PortableClientFile $cfg.databasePort 'campus_app' (Get-PortableSecrets).appPassword
try {
    $counts=Get-PortableCounts $client; $checksums=Get-PortableChecksums $client $counts
    foreach($entry in $seed.tables.PSObject.Properties){Check ($counts[$entry.Name] -eq $entry.Value -and $checksums[$entry.Name] -eq $seed.checksums.($entry.Name)) "initial data matches package: $($entry.Name)"}
} finally {Remove-Item -LiteralPath $client}
$accounts=@(Import-Csv -LiteralPath (Join-Path $testPackage 'credentials/initial-accounts.txt') -Delimiter "`t" -Encoding utf8)
Check ($accounts.Count -eq $seed.tables.sys_user) 'account list covers every migrated user'
foreach($row in $accounts){
    $username=$row.'账号';$password=$row.'初始密码';$role=$row.'角色';$enabled=$row.'状态' -eq '启用'
    if($username -in @('Guangliyuan','Jiaoshi')){Check ($password -ceq 'admin') "$username requested temporary password"}
    elseif($username -eq 'Fengkaimao'){Check ($password -ceq '123456') "$username requested temporary password"}
    else{Check ($password.Length -ge 10 -and $password -cmatch '[a-z]' -and $password -cmatch '[A-Z]' -and $password -match '[0-9]' -and $password -match '[^A-Za-z0-9\s]' -and $password -notmatch '\s') "$username strong generated temporary password"}
    $session=[Microsoft.PowerShell.Commands.WebRequestSession]::new()
    $csrf=(Invoke-RestMethod "$base/api/auth/csrf" -WebSession $session).data
    $login=Invoke-WebRequest "$base/api/auth/login" -Method Post -ContentType 'application/json' -Body (@{username=$username;password=$password}|ConvertTo-Json) -WebSession $session -Headers @{$csrf.headerName=$csrf.token} -SkipHttpErrorCheck
    if(-not $enabled){Check ($login.StatusCode -eq 401) "$username remains disabled";continue}
    $identity=($login.Content | ConvertFrom-Json).data
    Check ($login.StatusCode -eq 200 -and $identity.username -ceq $username -and $identity.role -eq $role -and $identity.mustChangePassword) "$username initial login requires password change"
    $restricted=Invoke-WebRequest "$base/api/notifications" -WebSession $session -SkipHttpErrorCheck
    Check ($restricted.StatusCode -eq 403 -and ($restricted.Content | ConvertFrom-Json).code -eq 'PASSWORD_CHANGE_REQUIRED') "$username cannot bypass first password change"
}
$selected=@{admin='Guangliyuan';adminPassword='admin';teacher='Jiaoshi';teacherPassword='admin';student='Fengkaimao';studentPassword='123456'}
$selected | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $PortableRuntime 'seed-test-accounts.json') -Encoding utf8
& (Join-Path $sourceScripts 'Test-PortableHttp.ps1') -PackageDirectory $testPackage -AccountsPath (Join-Path $PortableRuntime 'seed-test-accounts.json')
Copy-Item -LiteralPath (Join-Path $PortableRuntime 'http-verification.json') -Destination (Join-Path $sourceRoot 'docs/seed-package-http-first.json') -Force
& (Join-Path $testPackage 'scripts/Stop-Portable.ps1') -ApplicationOnly
$client=New-PortableClientFile $cfg.databasePort 'campus_app' (Get-PortableSecrets).appPassword
try{$beforeCounts=Get-PortableCounts $client;$before=Get-PortableChecksums $client $beforeCounts}finally{Remove-Item -LiteralPath $client}
$markerPath=Join-Path $PortableRuntime 'package-data-imported.json'
$savedMarker=Get-Content -LiteralPath $markerPath -Raw
Remove-Item -LiteralPath $markerPath
try{
    $refused=$false
    try {& (Join-Path $testPackage 'scripts/Initialize-PackageData.ps1')}catch{if($_ -notmatch 'differs from packaged data'){throw};$refused=$true}
    Check $refused 'missing marker never overwrites an existing changed database'
}finally{$savedMarker | Set-Content -LiteralPath $markerPath -Encoding utf8}
& (Join-Path $testPackage 'scripts/Stop-Portable.ps1')
& (Join-Path $testPackage 'scripts/Start-Portable.ps1')
$client=New-PortableClientFile $cfg.databasePort 'campus_app' (Get-PortableSecrets).appPassword
try{
    $after=Get-PortableChecksums $client (Get-PortableCounts $client)
    Check (($before | ConvertTo-Json -Compress) -eq ($after | ConvertTo-Json -Compress)) 'restart preserves changed passwords and every table; no repeated import'
}finally{Remove-Item -LiteralPath $client}
& (Join-Path $sourceScripts 'Test-PortableHttp.ps1') -PackageDirectory $testPackage -AccountsPath (Join-Path $PortableRuntime 'verification-accounts.json')
Copy-Item -LiteralPath (Join-Path $PortableRuntime 'http-verification.json') -Destination (Join-Path $sourceRoot 'docs/seed-package-http-restart.json') -Force
@{executedAt=[DateTime]::UtcNow.ToString('o');accounts=$accounts.Count;checks=$passed.Count;passed=@($passed)} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $sourceRoot 'docs/seed-package-verification.json') -Encoding utf8
Write-Host "PASS: $($passed.Count) seeded package checks; three-role HTTP checks stored separately."
