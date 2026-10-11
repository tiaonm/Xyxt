#requires -Version 7.4
param([Parameter(Mandatory=$true)][string[]]$ArchivePaths,[string]$ReportPath)
$ErrorActionPreference='Stop'
$results=@()
foreach($path in $ArchivePaths) {
    $archive=(Resolve-Path -LiteralPath $path).Path
    $zip=[IO.Compression.ZipFile]::OpenRead($archive)
    try {
        $reader=[IO.StreamReader]::new($zip.GetEntry('manifest.json').Open())
        try {$manifest=$reader.ReadToEnd() | ConvertFrom-Json} finally {$reader.Dispose()}
        if($zip.Entries.Count -ne @($manifest.files).Count+1){throw 'Archive entry count differs from manifest'}
        foreach($entry in $manifest.files) {
            $allowed='^(backend/[^/]+\.jar|frontend/dist/.+|scripts/[^/]+\.ps1|deploy/[^/]+|docs/[^/]+|\.tools/downloads/(jdk21|mysql|caddy)\.zip|README\.md|(Start|Stop|Install)\.cmd)$'
            $privateAllowed=$manifest.databaseDataIncluded -and $entry.path -match '^(migration/(backup\.json|campus\.sql)|credentials/initial-accounts\.txt)$'
            if($entry.path -match '(^|/)\.\.?(/|$)' -or ($entry.path -notmatch $allowed -and -not $privateAllowed)){throw "Disallowed release path: $($entry.path)"}
            $item=$zip.GetEntry($entry.path)
            if(-not $item -or $item.Length -ne $entry.bytes){throw "Missing or wrong size: $($entry.path)"}
            $stream=$item.Open(); $sha=[Security.Cryptography.SHA256]::Create()
            try {$actual=[Convert]::ToHexString($sha.ComputeHash($stream))} finally {$stream.Dispose();$sha.Dispose()}
            if($actual -ne $entry.sha256){throw "Hash mismatch: $($entry.path)"}
        }
        $zipHash=(Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash
        if ((Get-Content -LiteralPath ($archive+'.sha256') -Raw).Split(' ')[0] -ne $zipHash){throw 'ZIP sidecar hash mismatch'}
        $results+=@{archive=[IO.Path]::GetFileName($archive);bytes=(Get-Item -LiteralPath $archive).Length;sha256=$zipHash;verifiedFiles=@($manifest.files).Count;runtimeArchivesIncluded=$manifest.runtimeArchivesIncluded;databaseDataIncluded=$manifest.databaseDataIncluded}
        Write-Output "PASS: $([IO.Path]::GetFileName($archive)), $(@($manifest.files).Count) file hashes and allowlist, ZIP checksum."
    } finally {$zip.Dispose()}
}
if($ReportPath){@{executedAt=[DateTime]::UtcNow.ToString('o');archives=$results} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $ReportPath -Encoding utf8}
