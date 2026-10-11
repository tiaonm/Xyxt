param([switch]$BackendOnly)
. "$PSScriptRoot\Common.ps1"
$backendPid = Join-Path $RuntimeDirectory 'backend.pid'
if (Test-Path -LiteralPath $backendPid) {
    $backendProcess = Get-Process -Id ([int](Get-Content $backendPid -Raw).Trim()) -ErrorAction SilentlyContinue
    if ($backendProcess) {
        $expectedJava = Join-Path $JavaDirectory 'bin\java.exe'
        if ($backendProcess.Path -ne $expectedJava) { throw 'Backend PID now belongs to another executable. Refusing to stop it.' }
        Stop-Process -Id $backendProcess.Id
        $backendProcess.WaitForExit(10000) | Out-Null
        Write-Output 'Project backend stopped.'
    }
    Remove-Item -LiteralPath $backendPid
}
if (-not $BackendOnly) {
    $asciiRoot = Get-AsciiProjectRoot
    $expectedMysql = Join-Path $asciiRoot '.tools\mysql\mysql-8.4.11-winx64\bin\mysqld.exe'
    $mysqlPid = Join-Path $RuntimeDirectory 'mysql.pid'
    if (Test-Path -LiteralPath $mysqlPid) {
        $mysqlProcess = Get-Process -Id ([int](Get-Content $mysqlPid -Raw).Trim()) -ErrorAction SilentlyContinue
        if ($mysqlProcess) {
            if ($mysqlProcess.Path -ne $expectedMysql) { throw 'MySQL PID now belongs to another executable. Refusing to stop it.' }
            $secrets = Read-LocalSecrets
            $clientFile = Join-Path $RuntimeDirectory 'mysql-stop-client.ini'
            @"
[client]
host=127.0.0.1
port=3307
user=root
password=$($secrets.rootPassword)
"@ | Set-Content -LiteralPath $clientFile -Encoding utf8
            try {
                & (Join-Path $asciiRoot '.tools\mysql\mysql-8.4.11-winx64\bin\mysqladmin.exe') "--defaults-extra-file=$asciiRoot/.runtime/mysql-stop-client.ini" shutdown
                if ($LASTEXITCODE -ne 0) { throw 'MySQL graceful shutdown failed.' }
                if (-not $mysqlProcess.WaitForExit(10000)) { throw 'MySQL is still shutting down; wait before restarting.' }
                Write-Output 'Project MySQL stopped.'
            } finally { Remove-Item -LiteralPath $clientFile }
        }
    }
}
