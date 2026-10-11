#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$SourceArchive,[string]$DeliveryArchive)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
function Read-ZipJson($Zip,[string]$Name){
    $entry=$Zip.GetEntry($Name)
    if(-not $entry){throw "Missing manifest: $Name"}
    $reader=[IO.StreamReader]::new($entry.Open(),[Text.Encoding]::UTF8)
    try{return $reader.ReadToEnd() | ConvertFrom-Json}finally{$reader.Dispose()}
}
function Get-EntryHash($Entry){
    $stream=$Entry.Open()
    try{return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($stream))}finally{$stream.Dispose()}
}
function Test-SourceEntries($Zip,[string]$Prefix){
    $manifest=Read-ZipJson $Zip ($Prefix+'source-manifest.json')
    if($manifest.businessDataIncluded -ne $false){throw 'Source manifest must exclude business data.'}
    $listed=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach($record in $manifest.files){
        $name=$record.path
        if($name -match '(^|/)(\.runtime|\.tools|\.git|node_modules|target|dist|backups|releases|credentials)(/|$)' -or $name -match '\.(log|pid|png|jpg|zip)$' -or $name -match '(^|/)\.env(\.|$)' -and $name -notmatch '\.env\.example$'){throw "Forbidden source entry: $name"}
        if(-not $listed.Add($name)){throw "Duplicate source path: $name"}
        $entry=$Zip.GetEntry($Prefix+$name)
        if(-not $entry -or (Get-EntryHash $entry) -ne $record.sha256){throw "Source hash mismatch: $name"}
    }
    $actual=@($Zip.Entries | Where-Object {$_.FullName.StartsWith($Prefix,[StringComparison]::Ordinal) -and -not $_.FullName.EndsWith('/')})
    if($actual.Count -ne $listed.Count+1){throw 'Source contains files outside its manifest.'}
    foreach($required in @('backend/pom.xml','frontend/package-lock.json','campus.code-workspace','scripts/Start-Source.ps1','docs/21-source-handoff.md','backend/src/main/resources/db/migration/V1__campus_schema.sql')){if(-not $listed.Contains($required)){throw "Required source file missing: $required"}}
    return $listed.Count
}
$source=(Resolve-Path -LiteralPath $SourceArchive).Path
$sourceHash=(Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash
if((Get-Content -LiteralPath "$source.sha256" -Raw) -notmatch $sourceHash){throw 'Source ZIP sidecar mismatch.'}
$zip=[IO.Compression.ZipFile]::OpenRead($source)
try{$sourceCount=Test-SourceEntries $zip ''}finally{$zip.Dispose()}
$result=[ordered]@{executedAt=[DateTime]::UtcNow.ToString('o');source=[IO.Path]::GetFileName($source);sourceFiles=$sourceCount;sourceSha256=$sourceHash;sourceFilesVerified=$true}
if($DeliveryArchive){
    $delivery=(Resolve-Path -LiteralPath $DeliveryArchive).Path
    $zip=[IO.Compression.ZipFile]::OpenRead($delivery)
    try{
        $manifest=Read-ZipJson $zip 'delivery-manifest.json'
        $count=Test-SourceEntries $zip 'source/'
        if($count -ne $sourceCount -or $manifest.source.standaloneZipSha256 -ne $sourceHash){throw 'Combined source differs from standalone source.'}
        $extras=if($manifest.offlineComponents){@($manifest.offlineComponents)}else{@()}
        foreach($item in @($manifest.installer,$manifest.maven,$manifest.guide)+$extras){
            $entry=$zip.GetEntry($item.path)
            if(-not $entry -or (Get-EntryHash $entry) -ne $item.sha256){throw "Combined file checksum mismatch: $($item.path)"}
        }
        $sourceManifestHash=(Get-EntryHash $zip.GetEntry('source/source-manifest.json'))
        $sourceZip=[IO.Compression.ZipFile]::OpenRead($source)
        try{if($sourceManifestHash -ne (Get-EntryHash $sourceZip.GetEntry('source-manifest.json'))){throw 'Source manifests differ.'}}finally{$sourceZip.Dispose()}
        if($manifest.format -eq 2){
            foreach($required in @('devtools/maven-repository.zip','devtools/npm-cache.zip','devtools/offline-dependencies.json')){if(-not $zip.GetEntry($required)){throw "Offline bundle missing $required"}}
            foreach($pattern in @('^prerequisites/PowerShell-.*-win-x64\.msi$','^prerequisites/node-.*-x64\.msi$','^prerequisites/VSCodeUserSetup-x64-.*\.exe$','^prerequisites/VC_redist\.x64\.exe$')){
                if(@($extras | Where-Object {$_.path -match $pattern -and $_.signature -eq 'Valid'}).Count -ne 1){throw "Missing verified Windows installer: $pattern"}
            }
        }
        if($zip.Entries.Count -ne $sourceCount+6+$extras.Count){throw 'Unexpected files in combined ZIP.'}
        $result.combinedFiles=$zip.Entries.Count
        $result.installerSha256=$manifest.installer.sha256
        $result.offlineComponents=$extras.Count
    }finally{$zip.Dispose()}
    $deliveryHash=(Get-FileHash -LiteralPath $delivery -Algorithm SHA256).Hash
    if((Get-Content -LiteralPath "$delivery.sha256" -Raw) -notmatch $deliveryHash){throw 'Combined ZIP sidecar mismatch.'}
    $result.delivery=[IO.Path]::GetFileName($delivery);$result.deliverySha256=$deliveryHash;$result.allCombinedHashesVerified=$true
}
$result | ConvertTo-Json -Depth 5
