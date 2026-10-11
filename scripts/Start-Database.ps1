. "$PSScriptRoot\Common.ps1"
$databaseExe = Join-Path $MySqlDirectory 'bin\mysqld.exe'
if (-not (Test-Path $databaseExe)) { throw 'Project MySQL is missing. See docs/07-backend-setup.md.' }
New-Item -ItemType Directory -Force -Path $RuntimeDirectory | Out-Null
$dataDirectory = Join-Path $RuntimeDirectory 'mysql-data'
$configPath = Join-Path $RuntimeDirectory 'mysql.ini'
$secretPath = Join-Path $RuntimeDirectory 'local-secrets.json'
$pidPath = Join-Path $RuntimeDirectory 'mysql.pid'
$asciiRoot = Get-AsciiProjectRoot
$aliasDatabaseExe = Join-Path $asciiRoot '.tools\mysql\mysql-8.4.11-winx64\bin\mysqld.exe'
if (Test-Path $pidPath) {
    $existingId = [int](Get-Content -LiteralPath $pidPath -Raw).Trim()
    $existing = Get-Process -Id $existingId -ErrorAction SilentlyContinue
    if ($existing -and ($existing.Path -eq $databaseExe -or $existing.Path -eq $aliasDatabaseExe)) { Write-Output 'Project MySQL is already running on 127.0.0.1:3307.'; return }
}
$portProbe = [System.Net.Sockets.TcpClient]::new()
try {
    $connected = $portProbe.ConnectAsync('127.0.0.1',3307).Wait(1000)
    if ($connected -and $portProbe.Connected) { throw 'Port 3307 is in use by another process. Existing databases will not be changed.' }
} catch [System.AggregateException] { } finally { $portProbe.Dispose() }
if (-not (Test-Path $secretPath)) {
    if (Test-Path (Join-Path $dataDirectory 'mysql')) { throw 'Existing data has no credential file. Refusing to reset it.' }
    function New-LocalPassword { return 'Local1-' + [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(24)) }
    [ordered]@{ rootPassword=(New-LocalPassword); appPassword=(New-LocalPassword); testPassword=(New-LocalPassword); bootstrapPassword=(New-LocalPassword); demoPassword=(New-LocalPassword) } |
        ConvertTo-Json | Set-Content -LiteralPath $secretPath -Encoding utf8
}
$secrets = Read-LocalSecrets
# MySQL's Windows native path handling needs an ASCII alias for Chinese workspace names.
# This junction points back into this project; database files remain in .runtime.
if (Test-Path -LiteralPath $asciiRoot) {
    $existingLink = Get-Item -LiteralPath $asciiRoot
    if ($existingLink.LinkType -ne 'Junction' -or $existingLink.Target -ne $ProjectRoot) { throw 'ASCII alias already exists with another target.' }
} else {
    New-Item -ItemType Directory -Path (Split-Path $asciiRoot -Parent) -Force | Out-Null
    New-Item -ItemType Junction -Path $asciiRoot -Target $ProjectRoot | Out-Null
}
$normalizedBase = (Join-Path $asciiRoot '.tools\mysql\mysql-8.4.11-winx64').Replace('\','/')
$physicalData = $asciiRoot + '-data'
if (-not (Test-Path -LiteralPath $dataDirectory)) {
    if (Test-Path -LiteralPath $physicalData) { throw 'Unattached database storage exists. Inspect it before starting.' }
    New-Item -ItemType Directory -Path $physicalData -Force | Out-Null
    New-Item -ItemType Junction -Path $dataDirectory -Target $physicalData | Out-Null
}
$dataLink = Get-Item -LiteralPath $dataDirectory
if ($dataLink.LinkType -ne 'Junction' -or $dataLink.Target -ne $physicalData) { throw 'Run scripts/Repair-DatabasePath.ps1 while MySQL is stopped to preserve and relocate the existing database.' }
# A junction alone does not fix MySQL native rename operations; datadir must be the physical ASCII path.
$normalizedData = $physicalData.Replace('\','/')
$normalizedRuntime = (Join-Path $asciiRoot '.runtime').Replace('\','/')
$databaseExe = Join-Path $asciiRoot '.tools\mysql\mysql-8.4.11-winx64\bin\mysqld.exe'
@"
[mysqld]
basedir=$normalizedBase
datadir=$normalizedData
innodb-log-group-home-dir=$normalizedData
port=3307
bind-address=127.0.0.1
mysqlx=0
character-set-server=utf8mb4
collation-server=utf8mb4_0900_ai_ci
default-time-zone=+00:00
log-error=$normalizedRuntime/mysql-error.log
pid-file=$normalizedRuntime/mysql.pid
innodb-buffer-pool-size=128M
"@ | Set-Content -LiteralPath $configPath -Encoding utf8
$firstRun = -not (Test-Path (Join-Path $dataDirectory 'mysql'))
if ($firstRun) {
    Push-Location $ProjectRoot
    try { & $databaseExe "--defaults-file=$asciiRoot/.runtime/mysql.ini" --initialize-insecure }
    finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { throw 'MySQL initialization failed. See .runtime/mysql-error.log.' }
}
$processArguments = @('"--defaults-file=' + $asciiRoot + '/.runtime/mysql.ini"')
$initFile = Join-Path $RuntimeDirectory 'mysql-bootstrap.sql'
if ($firstRun -or (Test-Path -LiteralPath $initFile)) {
    @"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$($secrets.rootPassword)';
CREATE DATABASE IF NOT EXISTS campus CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS campus_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'campus_app'@'localhost' IDENTIFIED BY '$($secrets.appPassword)';
CREATE USER IF NOT EXISTS 'campus_test'@'localhost' IDENTIFIED BY '$($secrets.testPassword)';
GRANT ALL PRIVILEGES ON campus.* TO 'campus_app'@'localhost';
GRANT ALL PRIVILEGES ON campus_test.* TO 'campus_test'@'localhost';
"@ | Set-Content -LiteralPath $initFile -Encoding utf8
    $processArguments += '"--init-file=' + $asciiRoot + '/.runtime/mysql-bootstrap.sql"'
}
$process = Start-Process -FilePath $databaseExe -ArgumentList $processArguments -WorkingDirectory $asciiRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $RuntimeDirectory 'mysql-launch.log') -RedirectStandardError (Join-Path $RuntimeDirectory 'mysql-launch-error.log')
for ($attempt=0; $attempt -lt 40; $attempt++) {
    Start-Sleep -Milliseconds 500
    if ($process.HasExited) { throw 'MySQL exited. See .runtime/mysql-error.log.' }
    $probe = [System.Net.Sockets.TcpClient]::new()
    try {
        if ($probe.ConnectAsync('127.0.0.1',3307).Wait(200) -and $probe.Connected) {
            if (Test-Path -LiteralPath $initFile) { Remove-Item -LiteralPath $initFile }
            Write-Output 'Project MySQL is running on 127.0.0.1:3307. Credentials are in .runtime/local-secrets.json.'
            return
        }
    } catch [System.AggregateException] { } finally { $probe.Dispose() }
}
throw 'MySQL startup timed out. See .runtime/mysql-error.log.'
