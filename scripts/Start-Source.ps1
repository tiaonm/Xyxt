#requires -Version 7.4
param(
    [ValidateSet('Prepare','Build','Backend','Frontend')][string]$Mode = 'Prepare',
    [string]$RuntimeDirectory = (Join-Path (Split-Path $PSScriptRoot -Parent) '../app'),
    [ValidateRange(1024,65535)][int]$BackendPort = 8080,
    [ValidateRange(1024,65535)][int]$FrontendPort = 5173,
    [switch]$AllowOnline
)
$ErrorActionPreference = 'Stop'
$sourceRoot = Split-Path $PSScriptRoot -Parent
$sourceScripts = $PSScriptRoot
$dependencyRoot=Join-Path $sourceRoot '../devtools'
$mavenRepository=Join-Path $sourceRoot '.tools/offline-m2'
$npmCache=Join-Path $sourceRoot '.tools/offline-npm-cache'
if ($BackendPort -eq $FrontendPort) { throw 'Backend and frontend ports must be different.' }
$runtimeRoot = (Resolve-Path -LiteralPath $RuntimeDirectory).Path
if ($runtimeRoot -eq $sourceRoot) { throw 'Use the extracted installation directory as RuntimeDirectory, not the source directory.' }
foreach ($file in @('scripts/Portable-Common.ps1','scripts/Start-Portable.ps1','scripts/Initialize-PackageData.ps1','deploy/portable.json','migration/backup.json')) {
    if (-not (Test-Path -LiteralPath (Join-Path $runtimeRoot $file))) { throw "Missing $file. Extract the with-data installation ZIP to ../app first." }
}
. (Join-Path $runtimeRoot 'scripts/Portable-Common.ps1')
$cfg = Get-PortableSettings
if ($BackendPort -eq $cfg.databasePort -or $FrontendPort -eq $cfg.databasePort) { throw 'Application ports must differ from the database port.' }
if (-not (Test-Path -LiteralPath $PortableJava)) { throw 'Run Install.cmd in the installation directory first.' }
$javaVersion = (& $PortableJava -version 2>&1 | Out-String)
if ($LASTEXITCODE -ne 0 -or $javaVersion -notmatch 'version "21(?:\.|\+|\")') { throw 'The installation must provide Java 21.' }

function Assert-SourceNode {
    if (-not (Get-Command node -ErrorAction SilentlyContinue) -or -not (Get-Command npm.cmd -ErrorAction SilentlyContinue)) { throw 'Install Node.js 22.12+ (22.x) or 24.x LTS, then reopen the terminal.' }
    $nodeText = & node --version
    if ($LASTEXITCODE -ne 0 -or $nodeText -notmatch '^v(\d+)\.(\d+)\.(\d+)') { throw 'Unable to determine Node.js version.' }
    $major=[int]$Matches[1]; $minor=[int]$Matches[2]
    if (-not (($major -eq 20 -and $minor -ge 19) -or ($major -eq 22 -and $minor -ge 12) -or $major -ge 23)) { throw 'Node.js does not satisfy frontend/package.json engines.' }
}
function Initialize-SourceDependencies {
    $manifestPath=Join-Path $dependencyRoot 'offline-dependencies.json'
    if(-not(Test-Path -LiteralPath $manifestPath)){
        if($AllowOnline){return}
        throw 'Offline dependencies missing. Extract the complete delivery ZIP, keeping source and devtools side by side. Online downloads require the explicit -AllowOnline option.'
    }
    $manifest=Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if($manifest.platform -ne 'windows-x64'){throw 'Unsupported offline dependency platform.'}
    if(-not $AllowOnline){
        foreach($entry in @($manifest.pom,$manifest.frontendLock)){
            if($entry.path -notin @('backend/pom.xml','frontend/package-lock.json')){throw 'Invalid dependency fingerprint path.'}
            if((Get-FileHash -LiteralPath (Join-Path $sourceRoot $entry.path) -Algorithm SHA256).Hash -ne $entry.sha256){throw 'Dependency definitions differ from the offline bundle. Restore the matching files, rebuild the dependency bundle, or explicitly use -AllowOnline.'}
        }
    }
    $manifestHash=(Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash
    $marker=Join-Path $sourceRoot '.tools/offline-dependencies-ready.json'
    if(Test-Path -LiteralPath $marker){
        $ready=Get-Content -LiteralPath $marker -Raw | ConvertFrom-Json
        if($ready.sha256 -eq $manifestHash -and (Test-Path -LiteralPath $mavenRepository) -and (Test-Path -LiteralPath (Join-Path $npmCache '_cacache'))){return}
    }
    foreach($pair in @(@{name='maven-repository.zip';target=$mavenRepository},@{name='npm-cache.zip';target=$npmCache})){
        $entry=@($manifest.archives | Where-Object name -eq $pair.name)
        if($entry.Count -ne 1){throw 'Offline dependency manifest incomplete.'}
        $archive=Join-Path $dependencyRoot $pair.name
        if((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $entry[0].sha256){throw "Offline dependency checksum mismatch: $($pair.name)"}
        Expand-Archive -LiteralPath $archive -DestinationPath $pair.target -Force
    }
    @{sha256=$manifestHash} | ConvertTo-Json | Set-Content -LiteralPath $marker -Encoding utf8
    Write-Host 'Verified and unpacked offline Maven/npm dependencies.'
}
function Get-SourceMaven {
    $tool = @(Get-Content -LiteralPath (Join-Path $sourceScripts 'tools-manifest.json') -Raw | ConvertFrom-Json) | Where-Object archive -eq 'maven.zip'
    if (-not $tool) { throw 'Maven manifest missing.' }
    $archive = Join-Path $sourceRoot '.tools/downloads/maven.zip'
    New-Item -ItemType Directory -Path (Split-Path $archive -Parent) -Force | Out-Null
    if (-not (Test-Path -LiteralPath $archive)) {
        $bundled = Join-Path $sourceRoot '../devtools/maven.zip'
        if (Test-Path -LiteralPath $bundled) { Copy-Item -LiteralPath $bundled -Destination $archive }
        elseif($AllowOnline) { Write-Host 'Downloading Maven (-AllowOnline enabled).'; Invoke-WebRequest -Uri $tool.url -OutFile $archive -TimeoutSec 900 }
        else { throw 'Bundled devtools/maven.zip is missing. No online download was attempted.' }
    }
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $tool.sha256) { throw 'Maven archive checksum mismatch. Nothing was extracted.' }
    $command = Join-Path $sourceRoot ('.tools/' + $tool.executable)
    if (-not (Test-Path -LiteralPath $command)) { Expand-Archive -LiteralPath $archive -DestinationPath (Join-Path $sourceRoot '.tools/maven') }
    return $command
}
function Build-SourceBackend {
    Initialize-SourceDependencies
    $maven = Get-SourceMaven
    $settingsPath=Join-Path $sourceRoot '.tools/offline-maven-settings.xml'
    $escapedRepository=[Security.SecurityElement]::Escape($mavenRepository)
    $offlineText=(-not [bool]$AllowOnline).ToString().ToLowerInvariant()
    "<settings xmlns=`"http://maven.apache.org/SETTINGS/1.2.0`"><localRepository>$escapedRepository</localRepository><offline>$offlineText</offline></settings>" | Set-Content -LiteralPath $settingsPath -Encoding utf8
    $workspacePath=Join-Path $sourceRoot 'campus.code-workspace'
    if(Test-Path -LiteralPath $workspacePath){
        $workspace=Get-Content -LiteralPath $workspacePath -Raw | ConvertFrom-Json -AsHashtable
        if(-not $workspace.settings){$workspace.settings=@{}}
        $workspace.settings['java.import.maven.offline.enabled']=-not [bool]$AllowOnline
        $workspace.settings['java.configuration.maven.userSettings']=$settingsPath
        $workspace.settings['java.configuration.runtimes']=@(@{name='JavaSE-21';path=(Split-Path (Split-Path $PortableJava -Parent) -Parent);default=$true})
        $workspace.settings['maven.executable.path']=$maven
        $workspace.settings['maven.executable.options']=@('-s',$settingsPath)
        $workspace | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $workspacePath -Encoding utf8
    }
    $oldJava = $env:JAVA_HOME
    try {
        $env:JAVA_HOME = Split-Path (Split-Path $PortableJava -Parent) -Parent
        $arguments=@('-B','-ntp','-s',$settingsPath,'-f',(Join-Path $sourceRoot 'backend/pom.xml'),"-Dmaven.repo.local=$mavenRepository",'-DskipTests','package')
        if(-not $AllowOnline){$arguments=@('-o')+$arguments}
        & $maven @arguments
        if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' }
    } finally { $env:JAVA_HOME = $oldJava }
}
function Start-SourceDatabase {
    if (Get-PortableProcess 'backend') { throw 'The installed backend is running. Run its Stop.cmd first, then retry this source command.' }
    & (Join-Path $runtimeRoot 'scripts/Start-Portable.ps1') -DatabaseOnly
    & (Join-Path $runtimeRoot 'scripts/Initialize-PackageData.ps1')
}

if ($Mode -in @('Prepare','Build')) {
    Assert-SourceNode
    if (Get-PortableProcess 'backend') { throw 'Run Stop.cmd in the installation directory before preparing source mode.' }
    Build-SourceBackend
    Push-Location (Join-Path $sourceRoot 'frontend')
    $oldNotifier=$env:npm_config_update_notifier
    try {
        $env:npm_config_update_notifier='false'
        $arguments=@('ci','--cache',$npmCache,'--no-audit','--no-fund')
        if(-not $AllowOnline){$arguments+='--offline'}
        & npm.cmd @arguments
        if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
        & npm.cmd run build
        if ($LASTEXITCODE -ne 0) { throw 'Frontend type check or build failed.' }
    } finally { $env:npm_config_update_notifier=$oldNotifier; Pop-Location }
    if($Mode -eq 'Build'){Write-Output 'Source build completed. Database was not started. Integration tests were not executed.'; return}
    Start-SourceDatabase
    Write-Output 'Source prepared with the installation database. Integration tests were not run against this business database.'
    Write-Output 'Next: run -Mode Backend and -Mode Frontend in two terminals. Initial accounts are in app/credentials/initial-accounts.txt.'
    return
}
if ($Mode -eq 'Frontend') {
    Assert-SourceNode
    if (-not (Test-Path -LiteralPath (Join-Path $sourceRoot 'frontend/node_modules/vite/bin/vite.js'))) { throw 'Run -Mode Prepare first.' }
    Assert-PortFree $FrontendPort
    $oldTarget = $env:CAMPUS_API_TARGET
    Push-Location (Join-Path $sourceRoot 'frontend')
    try {
        $env:CAMPUS_API_TARGET = "http://127.0.0.1:$BackendPort"
        & npm.cmd run dev -- --host 127.0.0.1 --port $FrontendPort
        if ($LASTEXITCODE -ne 0) { throw 'Frontend exited. Read the terminal output above.' }
    } finally { $env:CAMPUS_API_TARGET = $oldTarget; Pop-Location }
    return
}
Assert-PortFree $BackendPort
Build-SourceBackend
Start-SourceDatabase
$jars = @(Get-ChildItem -LiteralPath (Join-Path $sourceRoot 'backend/target') -Filter 'campus-server-*.jar' -File)
if ($jars.Count -ne 1) { throw 'Expected exactly one built backend JAR.' }
$secrets = Get-PortableSecrets
$settings = @{
    DB_URL="jdbc:mysql://127.0.0.1:$($cfg.databasePort)/campus?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&characterEncoding=UTF-8&allowPublicKeyRetrieval=true&sslMode=DISABLED"
    DB_USER='campus_app'; DB_PASSWORD=$secrets.appPassword; BOOTSTRAP_USERNAME=$cfg.administrator; BOOTSTRAP_PASSWORD=''
    SERVER_ADDRESS='127.0.0.1'; SERVER_PORT=[string]$BackendPort; COOKIE_SECURE='false'
    SPRING_PROFILES_ACTIVE='portable'; DEMO_ENABLED='false'; DEMO_PASSWORD=''
}
$previous = @{}
foreach ($key in $settings.Keys) { $previous[$key]=[Environment]::GetEnvironmentVariable($key,'Process'); [Environment]::SetEnvironmentVariable($key,$settings[$key],'Process') }
try {
    Write-Output "Source backend: http://127.0.0.1:$BackendPort. Database belongs to the installation directory. Ctrl+C stops this backend."
    & $PortableJava '-Duser.timezone=UTC' '-jar' $jars[0].FullName
    if ($LASTEXITCODE -ne 0) { throw 'Backend exited. Read the terminal output above.' }
} finally {
    foreach ($key in $settings.Keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
}
