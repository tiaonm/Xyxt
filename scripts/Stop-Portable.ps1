#requires -Version 7.4
param([switch]$ApplicationOnly)
. "$PSScriptRoot/Portable-Common.ps1"
foreach ($name in @('web','backend')) {
    $proc=Get-PortableProcess $name
    if ($proc) { Stop-Process -Id $proc.Id; if (-not $proc.WaitForExit(15000)) { throw "$name did not stop." }; Write-Output "$name stopped." }
}
if (-not $ApplicationOnly) {
    $proc=Get-PortableProcess 'database'
    if ($proc) {
        $cfg=Get-PortableSettings; $secrets=Get-PortableSecrets
        $client=New-PortableClientFile $cfg.databasePort 'root' $secrets.rootPassword
        try { Invoke-PortableClient (Join-Path $PortableMysql 'mysqladmin.exe') @("--defaults-file=$client",'shutdown') | Out-Null; if (-not $proc.WaitForExit(30000)) { throw 'Database shutdown pending; do not move files.' } }
        finally { Remove-Item -LiteralPath $client }
        Write-Output 'Database stopped gracefully.'
    }
}
