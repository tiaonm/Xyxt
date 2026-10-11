param([switch]$SkipTests)
. "$PSScriptRoot\Common.ps1"
Set-ProjectJava
$secrets = Read-LocalSecrets
$env:CAMPUS_TEST_DB_PASSWORD = $secrets.testPassword
$mavenArguments = @('-B', '-ntp', '-f', (Join-Path $ProjectRoot 'backend\pom.xml'), "-Dmaven.repo.local=$(Join-Path $ProjectRoot '.tools\m2')", 'verify')
if ($SkipTests) { $mavenArguments += '-DskipTests' }
& $MavenCommand @mavenArguments
if ($LASTEXITCODE -ne 0) { throw 'Backend build or tests failed.' }
