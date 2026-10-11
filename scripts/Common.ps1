$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path $PSScriptRoot -Parent
$JavaDirectory = Join-Path $ProjectRoot '.tools\java\jdk-21.0.12.1+1'
$MavenCommand = Join-Path $ProjectRoot '.tools\maven\apache-maven-3.9.11\bin\mvn.cmd'
$MySqlDirectory = Join-Path $ProjectRoot '.tools\mysql\mysql-8.4.11-winx64'
$RuntimeDirectory = Join-Path $ProjectRoot '.runtime'
function Get-AsciiProjectRoot {
    $hash = [Convert]::ToHexString([System.Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($ProjectRoot))).Substring(0,12)
    $base = if ($env:CAMPUS_RUNTIME_ROOT) { $env:CAMPUS_RUNTIME_ROOT } else { Join-Path $env:LOCALAPPDATA 'CampusRuntime' }
    $path = [IO.Path]::GetFullPath((Join-Path $base ('project-' + $hash)))
    if ($path -match '[^\x20-\x7E]') { throw 'Set CAMPUS_RUNTIME_ROOT to a persistent ASCII directory, for example C:\CampusRuntime.' }
    return $path
}
function Set-ProjectJava {
    if (-not (Test-Path (Join-Path $JavaDirectory 'bin\java.exe'))) { throw 'Project JDK is missing. See docs/07-backend-setup.md.' }
    $env:JAVA_HOME = $JavaDirectory
    $env:PATH = (Join-Path $JavaDirectory 'bin') + ';' + $env:PATH
}
function Read-LocalSecrets {
    $path = Join-Path $RuntimeDirectory 'local-secrets.json'
    if (-not (Test-Path $path)) { throw 'Run scripts/Start-Database.ps1 first.' }
    return Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
}
