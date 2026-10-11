param([ValidateRange(10,1000)][int]$Users=1000,[ValidateRange(0,30000)][int]$RampMilliseconds=1000)
. "$PSScriptRoot\Common.ps1"
Set-ProjectJava
$taskSecrets = Read-LocalSecrets
$env:CAMPUS_TEST_DB_PASSWORD = $taskSecrets.testPassword
$report = Join-Path $RuntimeDirectory "peak-load-$Users.json"
& $MavenCommand -B -ntp -f (Join-Path $ProjectRoot 'backend\pom.xml') "-Dmaven.repo.local=$ProjectRoot/.tools/m2" '-Dtest=PeakLoadIT#loginThenGradesAndMixedPeak' '-Dcampus.loadTest=true' "-Dcampus.loadUsers=$Users" "-Dcampus.loadRampMs=$RampMilliseconds" "-Dcampus.loadReport=$report" test
if ($LASTEXITCODE -ne 0) { throw 'Peak load verification failed. Inspect the Maven log and partial JSON report.' }
Write-Output "Peak load report: $report"
