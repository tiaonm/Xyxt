param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [string]$JavaPath,
    [string]$JarPath,
    [switch]$CheckConfig
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$configFile = (Resolve-Path -LiteralPath $ConfigPath).Path
$capacityKeys = @('AUTH_CONCURRENCY','READ_CONCURRENCY','WRITE_CONCURRENCY','DB_POOL_SIZE','HTTP_THREADS','HTTP_CONNECTIONS','HTTP_ACCEPT_QUEUE','LOGIN_SOURCE_LIMIT','GRADE_CACHE_ENTRIES','GRADE_CACHE_SECONDS')
$allowedKeys = @('DB_URL','DB_USER','DB_PASSWORD','BOOTSTRAP_USERNAME','BOOTSTRAP_PASSWORD','SERVER_ADDRESS','SERVER_PORT','COOKIE_SECURE','SPRING_PROFILES_ACTIVE','DEMO_ENABLED','DEMO_PASSWORD') + $capacityKeys
$settings = @{}
$lineNumber = 0
foreach ($line in Get-Content -LiteralPath $configFile -Encoding utf8) {
    $lineNumber++
    if ([string]::IsNullOrWhiteSpace($line) -or $line.TrimStart().StartsWith('#')) { continue }
    if ($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw "Invalid configuration syntax on line $lineNumber." }
    $key = $Matches[1]
    $value = $Matches[2]
    if ($key -notin $allowedKeys) { throw "Unsupported configuration key on line $lineNumber." }
    if ($settings.ContainsKey($key)) { throw "Duplicate configuration key: $key." }
    # Only a matching outer quote pair is removed. No interpolation or evaluation.
    if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) {
        $value = $value.Substring(1,$value.Length-2)
    }
    $settings[$key] = $value
}
foreach ($required in @('DB_URL','DB_USER','DB_PASSWORD')) {
    if (-not $settings.ContainsKey($required) -or [string]::IsNullOrWhiteSpace($settings[$required]) -or $settings[$required] -eq 'CHANGE_ME') {
        throw "Configure $required before starting. Configuration values are not printed."
    }
}
if (-not $settings.DB_URL.StartsWith('jdbc:mysql://')) { throw 'DB_URL must be a MySQL JDBC URL.' }
if ($settings.BOOTSTRAP_PASSWORD -eq 'CHANGE_ME') { throw 'Set BOOTSTRAP_PASSWORD for a new database, or leave it empty for an existing database.' }
$defaults = @{ BOOTSTRAP_USERNAME='admin'; BOOTSTRAP_PASSWORD=''; SERVER_ADDRESS='127.0.0.1'; SERVER_PORT='8080'; COOKIE_SECURE='false'; SPRING_PROFILES_ACTIVE='portable'; DEMO_ENABLED='false'; DEMO_PASSWORD='' }
foreach ($key in $defaults.Keys) { if (-not $settings.ContainsKey($key)) { $settings[$key]=$defaults[$key] } }
$portNumber = 0
if (-not [int]::TryParse($settings.SERVER_PORT,[ref]$portNumber) -or $portNumber -lt 1 -or $portNumber -gt 65535) { throw 'SERVER_PORT must be between 1 and 65535.' }
foreach ($key in @('COOKIE_SECURE','DEMO_ENABLED')) { if ($settings[$key] -notin @('true','false')) { throw "$key must be true or false." } }
if ([string]::IsNullOrWhiteSpace($settings.SERVER_ADDRESS)) { throw 'SERVER_ADDRESS must not be empty.' }
foreach ($key in $capacityKeys) {
    if ($settings.ContainsKey($key)) {
        $capacityValue = 0
        if (-not [int]::TryParse($settings[$key],[ref]$capacityValue) -or $capacityValue -lt 1) { throw "$key must be a positive integer." }
    }
}
if (-not $JarPath) {
    $candidates = @()
    foreach ($directory in @((Join-Path $projectRoot 'backend\target'),(Join-Path $projectRoot 'backend'))) {
        if (Test-Path -LiteralPath $directory) { $candidates += Get-ChildItem -LiteralPath $directory -Filter 'campus-server-*.jar' -File }
    }
    if ($candidates.Count -ne 1) { throw 'Specify -JarPath: expected exactly one campus-server JAR in backend or backend/target.' }
    $JarPath = $candidates[0].FullName
}
$JarPath = (Resolve-Path -LiteralPath $JarPath).Path
if (-not $JavaPath) {
    $bundled = Join-Path $projectRoot '.tools\java\jdk-21.0.12.1+1\bin\java.exe'
    if (Test-Path -LiteralPath $bundled) { $JavaPath=$bundled }
    elseif ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) { $JavaPath=Join-Path $env:JAVA_HOME 'bin\java.exe' }
    else {
        $installed = Get-Command java -ErrorAction SilentlyContinue
        if ($installed) { $JavaPath=$installed.Source } else { throw 'Java 21 is required. Install it or pass -JavaPath.' }
    }
}
$JavaPath = (Resolve-Path -LiteralPath $JavaPath).Path
$versionText = (& $JavaPath -version 2>&1 | Out-String)
if ($LASTEXITCODE -ne 0 -or $versionText -notmatch 'version "21(?:\.|\+|\")') { throw 'Use Java 21 to match the validated project runtime.' }
if ($CheckConfig) {
    Write-Output 'PASS: configuration syntax, required keys, Java 21 and backend JAR found. Database connection has not been tested.'
    return
}
$previous = @{}
foreach ($key in $allowedKeys) {
    $previous[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
    [Environment]::SetEnvironmentVariable($key,$settings[$key],'Process')
}
try {
    Write-Output "Starting standalone backend on configured port $portNumber. Use Ctrl+C to stop."
    & $JavaPath '-Duser.timezone=UTC' '-jar' $JarPath
    if ($LASTEXITCODE -ne 0) { throw "Backend exited with code $LASTEXITCODE. See the startup messages above." }
} finally {
    foreach ($key in $allowedKeys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
}
