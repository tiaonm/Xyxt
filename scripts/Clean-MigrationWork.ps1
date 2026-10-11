#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$ReleaseArchive)
. "$PSScriptRoot/Portable-Common.ps1"
$root=$PortableRoot
$runtime=$PortableRuntime
$archive=(Resolve-Path -LiteralPath $ReleaseArchive).Path
$verified=Get-Content -LiteralPath (Join-Path $root 'docs/migration-release-verification.json') -Raw | ConvertFrom-Json
$entry=@($verified.archives | Where-Object archive -eq ([IO.Path]::GetFileName($archive)))
if($entry.Count -ne 1 -or -not $entry[0].databaseDataIncluded -or (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $entry[0].sha256){throw 'Final data release must pass verification before cleanup.'}
foreach($port in @(13307,18080,4180,13309,18082,4182)){Assert-PortFree $port}
$prepared=Get-Content -LiteralPath (Join-Path $runtime 'migration-build-result.json') -Raw | ConvertFrom-Json
$builder=[IO.Path]::GetFullPath($prepared.builder)
if(-not $builder.StartsWith($runtime+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($builder) -notmatch '^migration-build-\d{8}-\d{6}-[0-9a-f]{6}$'){throw 'Unexpected builder directory.'}
$preserved=Join-Path $root ('backups/migration-seed-'+(Get-Date -Format 'yyyyMMdd-HHmmss'))
if(Test-Path -LiteralPath $preserved){throw 'Preservation destination exists.'}
New-Item -ItemType Directory -Path $preserved | Out-Null
Protect-PortablePath $preserved
foreach($file in @('campus.sql','backup.json')){Copy-Item -LiteralPath (Join-Path $prepared.dataDirectory $file) -Destination $preserved}
Copy-Item -LiteralPath $prepared.accountList -Destination (Join-Path $preserved 'initial-accounts.txt')
$snapshot=Get-Content -LiteralPath (Join-Path $preserved 'backup.json') -Raw | ConvertFrom-Json
if((Get-FileHash -LiteralPath (Join-Path $preserved 'campus.sql') -Algorithm SHA256).Hash -ne $snapshot.sha256){throw 'Preserved migration backup checksum failed.'}
$plan=[Collections.Generic.List[string]]::new()
$base=if($env:CAMPUS_RUNTIME_ROOT){[IO.Path]::GetFullPath($env:CAMPUS_RUNTIME_ROOT)}else{Join-Path $env:LOCALAPPDATA 'CampusRuntime'}
foreach($instance in @($builder,(Join-Path $runtime '含数据包验收'))){
    $hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($instance))).Substring(0,12)
    $alias=Join-Path $base "release-$hash"
    $data=$alias+'-data'
    $s=Get-Content -LiteralPath (Join-Path $instance '.runtime/portable-secrets.json') -Raw | ConvertFrom-Json
    if([IO.Path]::GetFullPath($s.dataPath) -ne $data -or $s.databasePort -notin @(13307,13309) -or (Get-Item -LiteralPath $data).LinkType){throw 'Unexpected isolated database location.'}
    if((Get-Item -LiteralPath $alias).LinkType -ne 'Junction' -or (Get-Item -LiteralPath $alias).Target -ne $instance){throw 'Unexpected database alias.'}
    $plan.Add($data);$plan.Add($alias);$plan.Add($instance)
}
if([IO.Path]::GetFileName($archive) -notmatch '-with-data-(\d{8}-\d{6}-[0-9a-f]{6})\.zip$'){throw 'Unexpected release name.'}
$stage=Join-Path $runtime ('release-'+$Matches[1])
$plan.Add($stage)
$plan.Add((Join-Path $runtime 'release-20261010-183514-e94517'))
foreach($name in @('campus-0.1.0-windows-x64-online-with-data-20261010-183514-e94517.zip','campus-0.1.0-windows-x64-online-with-data-20261010-183514-e94517.zip.sha256')){$plan.Add((Join-Path $root ('releases/'+$name)))}
$script:removedBytes=0L;$script:removedFiles=0L;$script:removedLinks=0L
function Remove-CheckedTree([string]$Path,[string]$Boundary){
    $absolute=[IO.Path]::GetFullPath($Path);$approved=[IO.Path]::GetFullPath($Boundary)
    if($absolute -ne $approved -and -not $absolute.StartsWith($approved+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Cleanup escaped approved path.'}
    $item=Get-Item -LiteralPath $absolute -Force
    if($item.Attributes -band [IO.FileAttributes]::ReparsePoint){Remove-Item -LiteralPath $absolute -Force;$script:removedLinks++;return}
    if($item.PSIsContainer){foreach($child in Get-ChildItem -LiteralPath $absolute -Force){Remove-CheckedTree $child.FullName $approved};Remove-Item -LiteralPath $absolute -Force}
    else{$script:removedBytes+=$item.Length;$script:removedFiles++;Remove-Item -LiteralPath $absolute -Force}
}
foreach($path in $plan){if(Test-Path -LiteralPath $path){Remove-CheckedTree $path $path}}
$prepared.builder=$null;$prepared.dataDirectory=$preserved;$prepared.accountList=Join-Path $preserved 'initial-accounts.txt'
$prepared | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtime 'migration-build-result.json') -Encoding utf8
@{executedAt=[DateTime]::UtcNow.ToString('o');files=$script:removedFiles;bytes=$script:removedBytes;linksRemovedWithoutFollowing=$script:removedLinks;preservedSnapshot=$preserved;preservedRelease=[IO.Path]::GetFileName($archive);removedPaths=@($plan)} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $root 'docs/migration-cleanup-result.json') -Encoding utf8
Write-Output "Removed $($script:removedFiles) temporary files ($($script:removedBytes) bytes); private migration snapshot preserved: $preserved"
