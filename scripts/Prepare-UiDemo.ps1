. "$PSScriptRoot\Common.ps1"
Set-ProjectJava
$secrets=Read-LocalSecrets
$uiAccountPath=Join-Path $RuntimeDirectory 'ui-demo-accounts.json'
if (-not (Test-Path -LiteralPath $uiAccountPath)) {
    $uiPassword='Ui1-'+[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(18))
    @{password=$uiPassword;admin='ui_admin_stage4';teacher='ui_teacher_stage4';student='ui_student_stage4'} | ConvertTo-Json | Set-Content -LiteralPath $uiAccountPath -Encoding utf8
}
$uiAccounts=Get-Content -LiteralPath $uiAccountPath -Raw | ConvertFrom-Json
if ($uiAccounts.PSObject.Properties.Name -contains 'customized' -and $uiAccounts.customized) {
    Write-Output 'Custom demo accounts already configured; no accounts or passwords reset.'
    return
}
$env:UI_TEST_PASSWORD=$uiAccounts.password
$env:DB_URL='jdbc:mysql://127.0.0.1:3307/campus?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&characterEncoding=UTF-8&allowPublicKeyRetrieval=true&sslMode=DISABLED'
$env:DB_USER='campus_app'
$env:DB_PASSWORD=$secrets.appPassword
$dependencies=@(
    (Get-ChildItem -Path (Join-Path $ProjectRoot '.tools/m2/org/springframework/security/spring-security-crypto/*/*.jar') | Select-Object -First 1).FullName,
    (Get-ChildItem -Path (Join-Path $ProjectRoot '.tools/m2/org/springframework/spring-jcl/*/*.jar') | Select-Object -First 1).FullName,
    (Get-ChildItem -Path (Join-Path $ProjectRoot '.tools/m2/com/mysql/mysql-connector-j/*/*.jar') | Select-Object -First 1).FullName
)
try {
    & (Join-Path $JavaDirectory 'bin/java.exe') --class-path ($dependencies -join [IO.Path]::PathSeparator) (Join-Path $PSScriptRoot 'UiDemoFixture.java')
    if($LASTEXITCODE -ne 0){throw 'UI fixture preparation failed.'}
}finally {Remove-Item Env:UI_TEST_PASSWORD -ErrorAction SilentlyContinue;Remove-Item Env:DB_PASSWORD -ErrorAction SilentlyContinue}
Write-Output 'UI account credentials are stored locally in .runtime/ui-demo-accounts.json; not copied to source or frontend.'
