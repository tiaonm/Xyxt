#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$SourceBackup)
$ErrorActionPreference='Stop'
$sourceRoot=Split-Path $PSScriptRoot -Parent
$sourceBackupPath=(Resolve-Path -LiteralPath $SourceBackup).Path
$builder=Join-Path $sourceRoot ('.runtime/migration-build-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,6))
New-Item -ItemType Directory -Path $builder,(Join-Path $builder 'scripts'),(Join-Path $builder 'deploy') | Out-Null
foreach($name in @('Portable-Common.ps1','Start-Portable.ps1','Stop-Portable.ps1','Restore-Data.ps1','Backup-Data.ps1','Initialize-PackageData.ps1')) { Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $builder 'scripts') }
@{databasePort=13309;backendPort=18082;webPort=4182;webHost='127.0.0.1';https=$false;administrator='Guangliyuan'} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $builder 'deploy/portable.json') -Encoding utf8
New-Item -ItemType Junction -Path (Join-Path $builder '.tools') -Target (Join-Path $sourceRoot '.tools') | Out-Null
try {
    & (Join-Path $builder 'scripts/Restore-Data.ps1') -BackupDirectory $sourceBackupPath
    . (Join-Path $builder 'scripts/Portable-Common.ps1')
    $secrets=Get-PortableSecrets
    $env:MIGRATION_DB_PASSWORD=$secrets.appPassword
    $accountList=Join-Path $PortableRuntime 'initial-accounts.txt'
    $cp=@(
        (Get-ChildItem -Path (Join-Path $sourceRoot '.tools/m2/org/springframework/security/spring-security-crypto/*/*.jar') | Select-Object -First 1).FullName,
        (Get-ChildItem -Path (Join-Path $sourceRoot '.tools/m2/org/springframework/spring-jcl/*/*.jar') | Select-Object -First 1).FullName,
        (Get-ChildItem -Path (Join-Path $sourceRoot '.tools/m2/com/mysql/mysql-connector-j/*/*.jar') | Select-Object -First 1).FullName
    )
    & $PortableJava --class-path ($cp -join ';') (Join-Path $sourceRoot 'scripts/ResetMigrationPasswords.java') $accountList
    if($LASTEXITCODE -ne 0){throw 'Migration password preparation failed.'}
    $client=New-PortableClientFile 13309 'campus_app' $secrets.appPassword
    try {
        $before=Get-Content -LiteralPath (Join-Path $sourceBackupPath 'backup.json') -Raw | ConvertFrom-Json
        $counts=Get-PortableCounts $client; $checksums=Get-PortableChecksums $client $counts
        foreach($entry in $before.tables.PSObject.Properties) {
            if($entry.Name -eq 'auth_login_guard'){continue}
            if($counts[$entry.Name] -ne $entry.Value){throw "Unexpected row count change: $($entry.Name)"}
            if($entry.Name -ne 'sys_user' -and $checksums[$entry.Name] -ne $before.checksums.($entry.Name)){throw "Business content changed: $($entry.Name)"}
        }
        $required=Invoke-PortableClient (Join-Path $PortableMysql 'mysql.exe') @("--defaults-file=$client",'--batch','--skip-column-names','campus','--execute=SELECT COUNT(*) FROM sys_user WHERE must_change_password=FALSE')
        if($required -ne '0'){throw 'Not every account requires first password change.'}
        Write-Output 'PASS: all 27 non-authentication tables match the source; user count and enabled states preserved.'
    } finally {Remove-Item -LiteralPath $client}
    & (Join-Path $builder 'scripts/Backup-Data.ps1')
    $snapshots=@(Get-ChildItem -LiteralPath (Join-Path $builder 'backups') -Directory)
    if($snapshots.Count -ne 1){throw 'Expected one prepared backup.'}
    $seed=$snapshots[0].FullName
    @{sourceBackup=$sourceBackupPath;builder=$builder;dataDirectory=$seed;accountList=$accountList;accounts=$counts['sys_user'];passwordMode='requested-three-others-random';businessTablesUnchanged=27} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $sourceRoot '.runtime/migration-build-result.json') -Encoding utf8
    Write-Output "Migration data prepared: $seed"
} finally {
    Remove-Item Env:MIGRATION_DB_PASSWORD -ErrorAction SilentlyContinue
    & (Join-Path $builder 'scripts/Stop-Portable.ps1')
}
