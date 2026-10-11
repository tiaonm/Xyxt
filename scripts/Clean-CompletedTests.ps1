#requires -Version 7.4
param([switch]$Apply)
. "$PSScriptRoot/Portable-Common.ps1"
$cleanupRoot=$PortableRoot
$runtimeRoot=$PortableRuntime
foreach($port in @(13307,13308,8081,4180,4181)){Assert-PortFree $port}
$plan=[Collections.Generic.List[object]]::new()
$oldInstances=@('交付验收 空库','交付验收 恢复')
$oldDirectories=@('换机验证 portable 64edb1','leave-ui','acl-check','package-20261009-215649-38258e','package-20261009-223835-d3e67c','release-20261010-142853-9d2081','release-20261010-174335-bd988f','release-20261010-174336-198ec8')
$base=if($env:CAMPUS_RUNTIME_ROOT){[IO.Path]::GetFullPath($env:CAMPUS_RUNTIME_ROOT)}else{Join-Path $env:LOCALAPPDATA 'CampusRuntime'}
foreach($name in $oldInstances) {
    $instance=[IO.Path]::GetFullPath((Join-Path $runtimeRoot $name))
    if(-not (Test-Path -LiteralPath $instance)){continue}
    $hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($instance))).Substring(0,12)
    $alias=Join-Path $base "release-$hash"
    $expectedData=$alias+'-data'
    $secret=Get-Content -LiteralPath (Join-Path $instance '.runtime/portable-secrets.json') -Raw | ConvertFrom-Json
    if([IO.Path]::GetFullPath($secret.dataPath) -ne $expectedData -or $secret.databasePort -notin @(13307,13308)){throw 'Unexpected test database location.'}
    foreach($processFile in Get-ChildItem -LiteralPath (Join-Path $instance '.runtime') -Filter '*.process.json') {
        $record=Get-Content -LiteralPath $processFile.FullName -Raw | ConvertFrom-Json
        $proc=Get-Process -Id $record.id -ErrorAction SilentlyContinue
        if($proc -and $proc.Path -eq $record.executable -and $proc.StartTime.ToUniversalTime().Ticks.ToString() -eq $record.started){throw "Test instance still running: $name. Stop it before cleanup."}
    }
    if((Get-Item -LiteralPath $alias).LinkType -ne 'Junction' -or (Get-Item -LiteralPath $alias).Target -ne $instance){throw 'Unexpected test alias.'}
    if((Get-Item -LiteralPath $expectedData).LinkType){throw 'Physical test data directory must not be a link.'}
    $plan.Add(@{path=$expectedData;kind='isolated-physical-database';boundary=$expectedData})
    $plan.Add(@{path=$alias;kind='junction-only';boundary=$alias})
    $plan.Add(@{path=$instance;kind='completed-test-instance';boundary=$instance})
}
foreach($name in $oldDirectories){$path=Join-Path $runtimeRoot $name;if(Test-Path -LiteralPath $path){$plan.Add(@{path=$path;kind='completed-test-directory';boundary=$path})}}
$activeLogs=@('backend.log','backend-error.log','frontend-preview.log','frontend-preview-error.log','mysql-error.log','mysql-launch.log','mysql-launch-error.log')
foreach($file in Get-ChildItem -LiteralPath $runtimeRoot -File -Filter '*.log'){if($file.Name -notin $activeLogs){$plan.Add(@{path=$file.FullName;kind='completed-test-log';boundary=$file.FullName})}}
foreach($file in Get-ChildItem -LiteralPath (Join-Path $cleanupRoot 'docs/screenshots') -File -ErrorAction SilentlyContinue){$plan.Add(@{path=$file.FullName;kind='test-screenshot';boundary=$file.FullName})}
foreach($name in @('admin-login-confirmation.jpg','peak-load-100.json','peak-load-1000.json','peak-load-1000-initial.json','peak-load-1000-zero-ramp.json','capacity-config-check.env','portable-check.env','ReleaseTestUsers.java','Repair-LeaveTestMigration.ps1','SeedLeaveUi.java','Start-LeaveUi.ps1','Update-RequestedAccounts.ps1','UpdateRequestedAccounts.java','Verify-RequestedAccounts.ps1')){$path=Join-Path $runtimeRoot $name;if(Test-Path -LiteralPath $path){$plan.Add(@{path=$path;kind='temporary-test-artifact';boundary=$path})}}
# Keep compact evidence for both successful and failed load runs before removing temporary copies.
if($Apply){
    foreach($name in @('peak-load-1000-initial.json','peak-load-1000-zero-ramp.json')){$source=Join-Path $runtimeRoot $name;if(Test-Path -LiteralPath $source){Copy-Item -LiteralPath $source -Destination (Join-Path $cleanupRoot ('docs/'+$name)) -Force}}
}
$plan | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $cleanupRoot 'docs/test-cleanup-plan.json') -Encoding utf8
if(-not $Apply){Write-Output "Planned $($plan.Count) cleanup targets; no deletions. See docs/test-cleanup-plan.json";return}
$script:deletedFiles=0L;$script:deletedBytes=0L;$script:deletedLinks=0L
function Remove-TestTree([string]$Path,[string]$Boundary) {
    $absolute=[IO.Path]::GetFullPath($Path);$allowed=[IO.Path]::GetFullPath($Boundary)
    if($absolute -ne $allowed -and -not $absolute.StartsWith($allowed+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Cleanup path escaped its approved boundary.'}
    $item=Get-Item -LiteralPath $absolute -Force
    # Do not recurse through a junction: several old instances point to the real tool directory.
    if($item.Attributes -band [IO.FileAttributes]::ReparsePoint){Remove-Item -LiteralPath $absolute -Force;$script:deletedLinks++;return}
    if($item.PSIsContainer){foreach($child in Get-ChildItem -LiteralPath $absolute -Force){Remove-TestTree $child.FullName $allowed};Remove-Item -LiteralPath $absolute -Force}
    else{$script:deletedBytes+=$item.Length;$script:deletedFiles++;Remove-Item -LiteralPath $absolute -Force}
}
foreach($entry in $plan){Remove-TestTree $entry.path $entry.boundary}
foreach($file in @('13-stage4-verification.md','14-account-security.md','15-leave-workflow.md')) {
    $path=Join-Path $cleanupRoot ('docs/'+$file)
    $text=Get-Content -LiteralPath $path -Raw
    $text=[regex]::Replace($text,'!?\[([^\]]+)\]\(screenshots/[^)]+\)','$1（原测试截图已按用户要求清理）')
    $text += "`n`n清理说明：用户在 2026-10-10 要求删除已完成测试的截图、临时日志和隔离测试数据。本文件保留历史文字结论；上文提及的临时日志和截图可能已删除，最新简要证据见 stage5-*.json。业务数据库和测试源代码保留。`n"
    $text | Set-Content -LiteralPath $path -Encoding utf8
}
@{executedAt=[DateTime]::UtcNow.ToString('o');targets=$plan.Count;files=$script:deletedFiles;bytes=$script:deletedBytes;junctionsRemovedWithoutFollowing=$script:deletedLinks;kept=@('live campus database','formal backups','release ZIPs','application source and tests','compact verification reports','live service logs','Codex crash diagnostic')} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $cleanupRoot 'docs/test-cleanup-result.json') -Encoding utf8
Write-Output "Cleaned $($script:deletedFiles) files, $($script:deletedBytes) bytes. Removed links without following targets."
