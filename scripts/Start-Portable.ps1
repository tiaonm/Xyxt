#requires -Version 7.4
param([switch]$DatabaseOnly)
. "$PSScriptRoot/Portable-Common.ps1"
$cfg=Get-PortableSettings
foreach ($exe in @($PortableJava,(Join-Path $PortableMysql 'mysqld.exe'),$PortableCaddy)) { if (-not (Test-Path -LiteralPath $exe)) { throw 'Run scripts/Install-PortableRuntime.ps1 first.' } }
$alias=Initialize-PortableStorage
$data=$alias+'-data'
$secretPath=Join-Path $PortableRuntime 'portable-secrets.json'
if (-not (Test-Path -LiteralPath $secretPath)) {
    if (Test-Path -LiteralPath $data) { throw 'Existing data has no credentials. Refusing to initialize or reset it.' }
    function New-ReleasePassword { 'Initial9!' + [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)) }
    @{rootPassword=(New-ReleasePassword);appPassword=(New-ReleasePassword);bootstrapPassword=(New-ReleasePassword);dataPath=$data;databasePort=$cfg.databasePort} | ConvertTo-Json | Set-Content -LiteralPath $secretPath -Encoding utf8
    Protect-PortablePath $secretPath
}
$secrets=Get-PortableSecrets
if ($secrets.dataPath -ne $data -or $secrets.databasePort -ne $cfg.databasePort) { throw 'Existing data belongs to another directory or database port. Use logical backup/restore into a clean package.' }
if (-not (Get-PortableProcess 'database')) {
    Assert-PortFree $cfg.databasePort
    New-Item -ItemType Directory -Path $data -Force | Out-Null
    Protect-PortablePath $data
    $base=(Join-Path $alias '.tools/mysql/mysql-8.4.11-winx64').Replace('\','/')
    $normalizedData=$data.Replace('\','/')
    $ini=Join-Path $PortableRuntime 'portable-mysql.ini'
    @"
[mysqld]
basedir=$base
datadir=$normalizedData
innodb-log-group-home-dir=$normalizedData
port=$($cfg.databasePort)
bind-address=127.0.0.1
mysqlx=0
character-set-server=utf8mb4
collation-server=utf8mb4_0900_ai_ci
default-time-zone=+00:00
innodb-buffer-pool-size=128M
log-error=$normalizedData/mysql-error.log
"@ | Set-Content -LiteralPath $ini -Encoding utf8NoBOM
    $dbExe=Join-Path $alias '.tools/mysql/mysql-8.4.11-winx64/bin/mysqld.exe'
    $dbArgs=@("--defaults-file=$alias/.runtime/portable-mysql.ini")
    $bootstrap=Join-Path $PortableRuntime 'portable-bootstrap.sql'
    if (-not (Test-Path -LiteralPath (Join-Path $data 'mysql'))) {
        Invoke-PortableClient $dbExe ($dbArgs + '--initialize-insecure') | Out-Null
        @"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$($secrets.rootPassword)';
CREATE DATABASE campus CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'campus_app'@'localhost' IDENTIFIED BY '$($secrets.appPassword)';
GRANT ALL PRIVILEGES ON campus.* TO 'campus_app'@'localhost';
"@ | Set-Content -LiteralPath $bootstrap -Encoding utf8NoBOM
    }
    if (Test-Path -LiteralPath $bootstrap) { $dbArgs += "--init-file=$alias/.runtime/portable-bootstrap.sql" }
    $dbProc=Start-PortableProcess 'database' $dbExe $dbArgs
    $client=New-PortableClientFile $cfg.databasePort 'root' $secrets.rootPassword
    try {
        $ready=$false
        for ($i=0;$i -lt 90;$i++) {
            if ($dbProc.HasExited) { throw 'Database exited. See physical data directory/mysql-error.log.' }
            try { Invoke-PortableClient (Join-Path $PortableMysql 'mysql.exe') @("--defaults-file=$client",'--connect-timeout=1','--execute=SELECT 1') | Out-Null; $ready=$true; break } catch { Start-Sleep -Milliseconds 500 }
        }
        if (-not $ready) { throw 'Database startup timed out.' }
        if (Test-Path -LiteralPath $bootstrap) { Remove-Item -LiteralPath $bootstrap }
    } finally { Remove-Item -LiteralPath $client }
}
if ($DatabaseOnly) { Write-Output 'Database ready. This command did not start the application backend.'; return }
& "$PSScriptRoot/Initialize-PackageData.ps1"
if (-not (Get-PortableProcess 'backend')) {
    Assert-PortFree $cfg.backendPort
    $jars=@(Get-ChildItem -LiteralPath (Join-Path $PortableRoot 'backend') -Filter 'campus-server-*.jar' -File)
    if ($jars.Count -ne 1) { throw 'Expected exactly one release backend JAR.' }
    $childEnv=@{
        DB_URL="jdbc:mysql://127.0.0.1:$($cfg.databasePort)/campus?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&characterEncoding=UTF-8&allowPublicKeyRetrieval=true&sslMode=DISABLED"
        DB_USER='campus_app';DB_PASSWORD=$secrets.appPassword;BOOTSTRAP_USERNAME=$cfg.administrator;BOOTSTRAP_PASSWORD=$secrets.bootstrapPassword
        SERVER_ADDRESS='127.0.0.1';SERVER_PORT=[string]$cfg.backendPort;COOKIE_SECURE=$cfg.https.ToString().ToLowerInvariant()
        SPRING_PROFILES_ACTIVE='portable';DEMO_ENABLED='false';DEMO_PASSWORD=''
    }
    $backend=Start-PortableProcess 'backend' $PortableJava @('-Duser.timezone=UTC','-jar',$jars[0].FullName) $childEnv
    $ready=$false
    for ($i=0;$i -lt 120;$i++) {
        if ($backend.HasExited) { throw 'Backend exited. See .runtime/backend.log and backend-error.log.' }
        try { $health=Invoke-RestMethod "http://127.0.0.1:$($cfg.backendPort)/api/health" -TimeoutSec 1; if ($health.data.status -eq 'UP') { $ready=$true; break } } catch { }
        Start-Sleep -Milliseconds 500
    }
    if (-not $ready) { throw 'Backend startup timed out.' }
}
$scheme=if ($cfg.https) { 'https' } else { 'http' }
$site="${scheme}://$($cfg.webHost):$($cfg.webPort)"
if (-not (Get-PortableProcess 'web')) {
    Assert-PortFree $cfg.webPort
    $frontend=Join-Path $PortableRoot 'frontend/dist'
    if (-not (Test-Path -LiteralPath (Join-Path $frontend 'index.html'))) { throw 'Frontend distribution missing.' }
    $config=(Get-Content -LiteralPath (Join-Path $PortableRoot 'deploy/Caddyfile.template') -Raw).Replace('__SITE__',$site).Replace('__FRONTEND__',$frontend.Replace('\','/')).Replace('__BACKEND_PORT__',[string]$cfg.backendPort)
    $configPath=Join-Path $PortableRuntime 'Caddyfile'
    $config | Set-Content -LiteralPath $configPath -Encoding utf8NoBOM
    Invoke-PortableClient $PortableCaddy @('validate','--config',$configPath,'--adapter','caddyfile') | Out-Null
    $web=Start-PortableProcess 'web' $PortableCaddy @('run','--config',$configPath,'--adapter','caddyfile') @{XDG_DATA_HOME=(Join-Path $PortableRuntime 'caddy-data');XDG_CONFIG_HOME=(Join-Path $PortableRuntime 'caddy-config')}
    Start-Sleep -Milliseconds 700
    if ($web.HasExited) { throw 'Web server exited. See .runtime/web-error.log.' }
}
Write-Output "Campus ready: $site"
if (Test-Path -LiteralPath (Join-Path $PortableRoot 'migration/backup.json')) { Write-Output 'Initial web passwords: credentials/initial-accounts.txt. All accounts require a first password change; restarts preserve changed passwords.' }
else { Write-Output 'New installation only: .runtime/portable-secrets.json (bootstrapPassword), with mandatory first password change. Restored databases keep their existing web credentials.' }
