param([switch]$Demo)
. "$PSScriptRoot\Common.ps1"
Set-ProjectJava
$secrets = Read-LocalSecrets
$jarPath = Join-Path $ProjectRoot 'backend\target\campus-server-0.1.0.jar'
if (-not (Test-Path $jarPath)) { throw 'Build the backend first with scripts/Build-Backend.ps1.' }
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3307/campus?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&characterEncoding=UTF-8&allowPublicKeyRetrieval=true&sslMode=DISABLED'
$env:DB_USER = 'campus_app'
$env:DB_PASSWORD = $secrets.appPassword
$env:BOOTSTRAP_PASSWORD = $secrets.bootstrapPassword
$env:DEMO_ENABLED = if ($Demo) { 'true' } else { 'false' }
$env:DEMO_PASSWORD = if ($Demo) { $secrets.demoPassword } else { '' }
$env:SPRING_PROFILES_ACTIVE = if ($Demo) { 'local,demo' } else { 'local' }
$javaExe = Join-Path $JavaDirectory 'bin\java.exe'
$pidPath = Join-Path $RuntimeDirectory 'backend.pid'
if (Test-Path $pidPath) {
    $existingId = [int](Get-Content $pidPath -Raw).Trim()
    $existing = Get-Process -Id $existingId -ErrorAction SilentlyContinue
    if ($existing -and $existing.Path -eq $javaExe) { Write-Output 'Project backend is already running.'; return }
}
$probe = [System.Net.Sockets.TcpClient]::new()
try {
    if ($probe.ConnectAsync('127.0.0.1',8080).Wait(1000) -and $probe.Connected) { throw 'Port 8080 is occupied; no existing process will be replaced.' }
} catch [System.AggregateException] { } finally { $probe.Dispose() }
$process = Start-Process -FilePath $javaExe -ArgumentList @('-Duser.timezone=UTC','-jar',('"' + $jarPath + '"')) -WorkingDirectory $ProjectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $RuntimeDirectory 'backend.log') -RedirectStandardError (Join-Path $RuntimeDirectory 'backend-error.log')
$process.Id | Set-Content -LiteralPath $pidPath
for ($attempt=0; $attempt -lt 60; $attempt++) {
    Start-Sleep -Milliseconds 500
    if ($process.HasExited) { throw 'Backend exited. See .runtime/backend.log and backend-error.log.' }
    try {
        $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/health' -TimeoutSec 1
        if ($health.data.status -eq 'UP' -and $health.data.application -eq 'campus-server') {
            Write-Output "Backend ready (PID $($process.Id)): http://127.0.0.1:8080/api/health"
            Write-Output 'Initial passwords are in .runtime/local-secrets.json.'
            return
        }
    } catch [System.Net.Http.HttpRequestException] { } catch [System.Threading.Tasks.TaskCanceledException] { }
}
throw 'Backend startup timed out. See .runtime/backend.log.'
