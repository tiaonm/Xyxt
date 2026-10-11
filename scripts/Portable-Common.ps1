#requires -Version 7.4
$ErrorActionPreference = 'Stop'
$PortableRoot = Split-Path $PSScriptRoot -Parent
$PortableRuntime = Join-Path $PortableRoot '.runtime'
$PortableTools = Join-Path $PortableRoot '.tools'
$PortableJava = Join-Path $PortableTools 'java/jdk-21.0.12.1+1/bin/java.exe'
$PortableMysql = Join-Path $PortableTools 'mysql/mysql-8.4.11-winx64/bin'
$PortableCaddy = Join-Path $PortableTools 'caddy/caddy.exe'
function Get-PortableSettings {
    $cfg = Get-Content -LiteralPath (Join-Path $PortableRoot 'deploy/portable.json') -Raw | ConvertFrom-Json
    foreach ($key in @('databasePort','backendPort','webPort')) {
        if ($cfg.$key -isnot [long] -and $cfg.$key -isnot [int]) { throw "Invalid port: $key" }
        if ($cfg.$key -lt 1024 -or $cfg.$key -gt 65535) { throw "Port outside 1024-65535: $key" }
    }
    if (@($cfg.databasePort,$cfg.backendPort,$cfg.webPort | Select-Object -Unique).Count -ne 3) { throw 'Ports must be distinct.' }
    if ($cfg.webHost -notmatch '^[a-zA-Z0-9][a-zA-Z0-9.-]*$' -or $cfg.https -isnot [bool]) { throw 'Invalid webHost or https setting.' }
    if ($cfg.administrator -notmatch '^[a-zA-Z0-9_.-]{3,64}$') { throw 'Invalid administrator username.' }
    return $cfg
}
function Get-PortableAlias {
    $base = if ($env:CAMPUS_RUNTIME_ROOT) { $env:CAMPUS_RUNTIME_ROOT } else { Join-Path $env:LOCALAPPDATA 'CampusRuntime' }
    $hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($PortableRoot))).Substring(0,12)
    $path = [IO.Path]::GetFullPath((Join-Path $base "release-$hash"))
    if ($path -match '[^\x20-\x7E]') { throw 'Set CAMPUS_RUNTIME_ROOT to an ASCII directory, for example C:\CampusRuntime.' }
    return $path
}
function Protect-PortablePath([string]$Path) {
    $isDirectory=(Get-Item -LiteralPath $Path).PSIsContainer
    # Build only a DACL; copying an existing security descriptor can request SACL privileges.
    $acl = if ($isDirectory) { [Security.AccessControl.DirectorySecurity]::new() } else { [Security.AccessControl.FileSecurity]::new() }
    $acl.SetAccessRuleProtection($true,$false)
    $inherit = if ($isDirectory) { 'ContainerInherit,ObjectInherit' } else { 'None' }
    foreach ($identity in @([Security.Principal.WindowsIdentity]::GetCurrent().User, [Security.Principal.SecurityIdentifier]::new('S-1-5-18'))) {
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($identity,'FullControl',$inherit,'None','Allow'))
    }
    if ($isDirectory) { [IO.FileSystemAclExtensions]::SetAccessControl([IO.DirectoryInfo]::new($Path),$acl) }
    else { [IO.FileSystemAclExtensions]::SetAccessControl([IO.FileInfo]::new($Path),$acl) }
}
function Initialize-PortableStorage {
    New-Item -ItemType Directory -Path $PortableRuntime -Force | Out-Null
    Protect-PortablePath $PortableRuntime
    $alias = Get-PortableAlias
    if (Test-Path -LiteralPath $alias) {
        $link = Get-Item -LiteralPath $alias
        if ($link.LinkType -ne 'Junction' -or $link.Target -ne $PortableRoot) { throw 'Runtime alias points to another directory.' }
    } else {
        New-Item -ItemType Directory -Path (Split-Path $alias -Parent) -Force | Out-Null
        New-Item -ItemType Junction -Path $alias -Target $PortableRoot | Out-Null
    }
    return $alias
}
function Assert-PortFree([int]$Port) {
    $probe = [Net.Sockets.TcpClient]::new()
    try { if ($probe.ConnectAsync('127.0.0.1',$Port).Wait(500) -and $probe.Connected) { throw "Port $Port is occupied. No existing service was stopped." } }
    catch [AggregateException] { } finally { $probe.Dispose() }
}
function Get-PortableProcess([string]$Name) {
    $file = Join-Path $PortableRuntime "$Name.process.json"
    if (-not (Test-Path -LiteralPath $file)) { return $null }
    $record = Get-Content -LiteralPath $file -Raw | ConvertFrom-Json
    $proc = Get-Process -Id $record.id -ErrorAction SilentlyContinue
    if (-not $proc) { return $null }
    if ($proc.Path -ne $record.executable -or $proc.StartTime.ToUniversalTime().Ticks.ToString() -ne $record.started) { throw "Stale $Name PID belongs to another process. Refusing to operate on it." }
    return $proc
}
function Start-PortableProcess([string]$Name,[string]$Executable,[string[]]$Arguments,[hashtable]$Environment=@{}) {
    $quoted = foreach ($arg in $Arguments) { if ($arg.Contains('"')) { throw 'Unsupported quote in process argument.' }; '"' + $arg + '"' }
    $proc = Start-Process -FilePath $Executable -ArgumentList $quoted -WorkingDirectory $PortableRoot -WindowStyle Hidden -PassThru -Environment $Environment -RedirectStandardOutput (Join-Path $PortableRuntime "$Name.log") -RedirectStandardError (Join-Path $PortableRuntime "$Name-error.log")
    # MainModule/Path can be empty immediately after process creation on Windows.
    # Record the executable we actually launched instead of that transient property.
    @{id=$proc.Id;executable=[IO.Path]::GetFullPath($Executable);started=$proc.StartTime.ToUniversalTime().Ticks.ToString()} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $PortableRuntime "$Name.process.json") -Encoding utf8
    return $proc
}
function Get-PortableSecrets {
    return Get-Content -LiteralPath (Join-Path $PortableRuntime 'portable-secrets.json') -Raw | ConvertFrom-Json
}
function Invoke-PortableClient([string]$Executable,[string[]]$Arguments,[string]$InputFile) {
    $start = [Diagnostics.ProcessStartInfo]::new($Executable)
    $start.UseShellExecute=$false; $start.CreateNoWindow=$true
    $start.RedirectStandardOutput=$true; $start.RedirectStandardError=$true
    $start.StandardOutputEncoding=[Text.Encoding]::UTF8
    foreach ($arg in $Arguments) { $start.ArgumentList.Add($arg) }
    if ($InputFile) { $start.RedirectStandardInput=$true }
    $proc = [Diagnostics.Process]::Start($start)
    $outTask=$proc.StandardOutput.ReadToEndAsync(); $errTask=$proc.StandardError.ReadToEndAsync()
    if ($InputFile) {
        $stream = [IO.File]::OpenRead($InputFile)
        try { $stream.CopyTo($proc.StandardInput.BaseStream) } finally { $stream.Dispose(); $proc.StandardInput.Close() }
    }
    $proc.WaitForExit()
    $output=$outTask.GetAwaiter().GetResult(); $errorText=$errTask.GetAwaiter().GetResult()
    if ($proc.ExitCode -ne 0) { throw "Database utility failed ($($proc.ExitCode)): $errorText" }
    return $output.TrimEnd()
}
function New-PortableClientFile([int]$Port,[string]$User,[string]$Password) {
    if ($Password -match '[\r\n]') { throw 'Invalid database credential.' }
    $path = Join-Path $PortableRuntime ('client-' + [guid]::NewGuid().ToString('N') + '.ini')
    $escaped=$Password.Replace('\','\\').Replace('"','\"')
    "[client]`nhost=127.0.0.1`nport=$Port`nuser=$User`npassword=`"$escaped`"`ndefault-character-set=utf8mb4`n" | Set-Content -LiteralPath $path -Encoding utf8NoBOM
    Protect-PortablePath $path
    # The native MySQL client cannot open a defaults file through a Chinese path.
    return Join-Path (Get-PortableAlias) ('.runtime/' + [IO.Path]::GetFileName($path))
}
function Get-PortableCounts([string]$Client) {
    $exe = Join-Path $PortableMysql 'mysql.exe'
    $tables=Invoke-PortableClient $exe @("--defaults-file=$Client",'--batch','--skip-column-names','campus','--execute=SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type=''BASE TABLE'' ORDER BY table_name')
    $counts=[ordered]@{}
    if ($tables) { foreach ($table in ($tables -split '\r?\n')) {
        if ($table -notmatch '^[a-zA-Z0-9_]+$') { throw 'Unexpected table name.' }
        $counts[$table]=[long](Invoke-PortableClient $exe @("--defaults-file=$Client",'--batch','--skip-column-names','campus',"--execute=SELECT COUNT(*) FROM $table"))
    } }
    return $counts
}
function Get-PortableChecksums([string]$Client,[System.Collections.IDictionary]$Tables) {
    $checksums=[ordered]@{}
    foreach ($table in $Tables.Keys) {
        if ($table -notmatch '^[a-zA-Z0-9_]+$') { throw 'Unexpected table name.' }
        $line=Invoke-PortableClient (Join-Path $PortableMysql 'mysql.exe') @("--defaults-file=$Client",'--batch','--skip-column-names','campus',"--execute=CHECKSUM TABLE $table EXTENDED")
        $value=($line -split "`t")[-1]
        if ($value -notmatch '^\d+$') { throw "Unable to checksum $table" }
        $checksums[$table]=$value
    }
    return $checksums
}
