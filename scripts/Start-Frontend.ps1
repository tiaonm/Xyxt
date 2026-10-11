param([switch]$Preview,[ValidateRange(0,65535)][int]$Port=0)
. "$PSScriptRoot\Common.ps1"
$frontendRoot = Join-Path $ProjectRoot 'frontend'
$vitePath = Join-Path $frontendRoot 'node_modules\vite\bin\vite.js'
if (-not (Test-Path -LiteralPath $vitePath)) { throw 'Run npm ci in frontend first.' }
if ($Preview -and -not (Test-Path -LiteralPath (Join-Path $frontendRoot 'dist\index.html'))) { throw 'Run npm run build in frontend first.' }
$nodePath = (Get-Command node.exe -ErrorAction Stop).Source
$nodeVersion = [version]((& $nodePath -p 'process.versions.node').Trim())
if ($nodeVersion -lt [version]'20.19.0' -or ($nodeVersion.Major -eq 21) -or ($nodeVersion.Major -eq 22 -and $nodeVersion -lt [version]'22.12.0')) { throw 'Use Node 20.19+ or Node 22.12+ (LTS recommended).' }
$modeName = if ($Preview) { 'preview' } else { 'dev' }
if ($Port -eq 0) { $Port = if ($Preview) { 4173 } else { 5173 } }
New-Item -ItemType Directory -Force -Path $RuntimeDirectory | Out-Null
$frontendPidPath = Join-Path $RuntimeDirectory "frontend-$modeName.pid"
if (Test-Path -LiteralPath $frontendPidPath) {
    $frontendPid = [int](Get-Content -LiteralPath $frontendPidPath -Raw).Trim()
    $existingFrontend = Get-CimInstance Win32_Process -Filter "ProcessId=$frontendPid" -ErrorAction SilentlyContinue
    if ($existingFrontend -and $existingFrontend.ExecutablePath -eq $nodePath -and $existingFrontend.CommandLine.Contains($vitePath)) { Write-Output "Project frontend $modeName is already running (PID $frontendPid)."; return }
}
$frontendProbe = [Net.Sockets.TcpClient]::new()
try { if ($frontendProbe.ConnectAsync('127.0.0.1',$Port).Wait(1000) -and $frontendProbe.Connected) { throw "Port $Port is occupied. No existing process will be replaced." } } catch [AggregateException] {} finally { $frontendProbe.Dispose() }
$frontendArgs = @(('"'+$vitePath+'"'))
if ($Preview) { $frontendArgs += 'preview' }
$frontendArgs += @('--host','127.0.0.1','--port',[string]$Port,'--strictPort')
$frontendProcess = Start-Process -FilePath $nodePath -ArgumentList $frontendArgs -WorkingDirectory $frontendRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $RuntimeDirectory "frontend-$modeName.log") -RedirectStandardError (Join-Path $RuntimeDirectory "frontend-$modeName-error.log")
$frontendProcess.Id | Set-Content -LiteralPath $frontendPidPath
for ($attempt=0;$attempt -lt 40;$attempt++) {
    Start-Sleep -Milliseconds 500
    if ($frontendProcess.HasExited) { throw "Frontend exited. See .runtime/frontend-$modeName-error.log." }
    try { $response=Invoke-WebRequest "http://127.0.0.1:$Port" -TimeoutSec 1; if ($response.StatusCode -eq 200) { Write-Output "Frontend $modeName ready: http://127.0.0.1:$Port"; return } } catch [Net.Http.HttpRequestException] {} catch [Threading.Tasks.TaskCanceledException] {}
}
throw 'Frontend startup timed out.'
