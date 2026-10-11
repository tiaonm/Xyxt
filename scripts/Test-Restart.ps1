. "$PSScriptRoot\Common.ps1"
& "$PSScriptRoot\Start-Database.ps1"
& "$PSScriptRoot\Start-Backend.ps1" -Demo
$before = & "$PSScriptRoot\Inspect-Database.ps1"
& "$PSScriptRoot\Stop-Services.ps1"
& "$PSScriptRoot\Start-Database.ps1"
& "$PSScriptRoot\Start-Backend.ps1" -Demo
$after = & "$PSScriptRoot\Inspect-Database.ps1"
if (Compare-Object $before $after) { throw 'Database counts changed after restart.' }
& "$PSScriptRoot\Smoke-Test.ps1"
Write-Output 'PASS: database/backend restart, migration reuse and unchanged demo row counts.'
$after
