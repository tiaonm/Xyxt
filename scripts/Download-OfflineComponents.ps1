#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
$ProgressPreference='SilentlyContinue'
$dest=[IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $dest -Force | Out-Null
$items=[Collections.Generic.List[object]]::new()
function Fetch([string]$Url,[string]$Name,[string]$ExpectedHash,[string]$BundlePath,[switch]$Unsigned){
    $path=Join-Path $dest $Name
    if(-not (Test-Path -LiteralPath $path)){Write-Host "Downloading $Name"; Invoke-WebRequest -Uri $Url -OutFile $path -TimeoutSec 900}
    $hash=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
    if($ExpectedHash -and $hash -ne $ExpectedHash){throw "Official checksum mismatch: $Name"}
    $signature=$null
    if(-not $Unsigned){
        $signature=Get-AuthenticodeSignature -LiteralPath $path
        if($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'Microsoft Corporation|OpenJS Foundation'){throw "Publisher signature verification failed: $Name ($($signature.Status))"}
    }
    $record=@{name=$Name;url=$Url;sha256=$hash;bytes=(Get-Item -LiteralPath $path).Length;bundlePath=$BundlePath;officialHashVerified=[bool]$ExpectedHash;signature=if($signature){[string]$signature.Status}else{'not-applicable'};signer=if($signature){$signature.SignerCertificate.Subject}else{$null}}
    $items.Add($record)
    Write-Host "Verified $Name"
}
$ps=Invoke-RestMethod 'https://api.github.com/repos/PowerShell/PowerShell/releases/tags/v7.6.6' -Headers @{'User-Agent'='Campus-Offline-Delivery'} -TimeoutSec 60
$psAsset=$ps.assets | Where-Object name -eq 'PowerShell-7.6.6-win-x64.msi'
if($ps.prerelease -or -not $psAsset -or $psAsset.digest -notmatch '^sha256:([a-fA-F0-9]{64})$'){throw 'PowerShell official release metadata invalid.'}
Fetch $psAsset.browser_download_url $psAsset.name $Matches[1] ('prerequisites/'+$psAsset.name)
$nodeVersion='24.21.0'
$hashText=(Invoke-WebRequest "https://nodejs.org/dist/v$nodeVersion/SHASUMS256.txt" -TimeoutSec 60).Content
foreach($name in @("node-v$nodeVersion-x64.msi","node-v$nodeVersion-win-x64.zip")){
    $match=[regex]::Match($hashText,'(?m)^([a-fA-F0-9]{64})\s+'+[regex]::Escape($name)+'\s*$')
    if(-not $match.Success){throw "Official Node checksum missing: $name"}
    $bundle=if($name.EndsWith('.msi')){'prerequisites/'+$name}else{''}
    Fetch "https://nodejs.org/dist/v$nodeVersion/$name" $name $match.Groups[1].Value $bundle -Unsigned:($name.EndsWith('.zip'))
}
$code=Invoke-RestMethod 'https://update.code.visualstudio.com/api/update/win32-x64-user/stable/latest' -TimeoutSec 60
if($code.url -notmatch '^https://vscode\.download\.prss\.microsoft\.com/' -or $code.sha256hash -notmatch '^[a-fA-F0-9]{64}$'){throw 'VS Code official metadata invalid.'}
$codeName=[IO.Path]::GetFileName(([uri]$code.url).AbsolutePath)
Fetch $code.url $codeName $code.sha256hash ('prerequisites/'+$codeName)
Fetch 'https://aka.ms/vc14/vc_redist.x64.exe' 'VC_redist.x64.exe' '' 'prerequisites/VC_redist.x64.exe'
@{downloadedAt=[DateTime]::UtcNow.ToString('o');platform='windows-x64';files=@($items)} | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $dest 'downloads-manifest.json') -Encoding utf8
$items | Select-Object name,bytes,signature,officialHashVerified | Format-Table -AutoSize
