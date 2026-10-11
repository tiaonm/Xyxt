. "$PSScriptRoot\Common.ps1"
$expectedVite = Join-Path $ProjectRoot 'frontend\node_modules\vite\bin\vite.js'
foreach ($modeName in @('dev','preview')) {
    $frontendPidPath = Join-Path $RuntimeDirectory "frontend-$modeName.pid"
    if (-not (Test-Path -LiteralPath $frontendPidPath)) { continue }
    $frontendPid = [int](Get-Content -LiteralPath $frontendPidPath -Raw).Trim()
    $frontendProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$frontendPid" -ErrorAction SilentlyContinue
    if ($frontendProcess) {
        if ($frontendProcess.Name -ne 'node.exe' -or -not $frontendProcess.CommandLine.Contains($expectedVite)) { throw 'PID belongs to another process. Refusing to stop it.' }
        Stop-Process -Id $frontendPid -ErrorAction Stop
        Wait-Process -Id $frontendPid -Timeout 10 -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $frontendPidPath
    Write-Output "Project frontend $modeName stopped."
}
