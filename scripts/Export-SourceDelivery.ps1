#requires -Version 7.4
param(
    [string]$InstallerPath,
    [string]$OfflineDirectory,
    [string]$OutputDirectory,
    [switch]$SourceOnly
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$release=if($OutputDirectory){[IO.Path]::GetFullPath($OutputDirectory)}else{Join-Path $root 'releases'}
New-Item -ItemType Directory -Path $release -Force | Out-Null
New-Item -ItemType Directory -Path (Join-Path $root '.runtime') -Force | Out-Null
$stamp=Get-Date -Format 'yyyyMMdd-HHmmss'
$name="campus-source-$stamp"
$sourceZip=Join-Path $release "$name.zip"
$files=[Collections.Generic.List[string]]::new()
foreach($relative in @('README.md','.gitignore','campus.code-workspace','backend/pom.xml','frontend/package.json','frontend/package-lock.json','frontend/index.html','frontend/tsconfig.json','frontend/vite.config.ts','frontend/.npmrc','frontend/.env.example')){
    if(-not(Test-Path -LiteralPath (Join-Path $root $relative))){throw "Missing required source file: $relative"}
    $files.Add($relative)
}
foreach($directory in @('backend/src','frontend/src','frontend/public','frontend/tests','scripts','deploy','docs')){
    foreach($file in Get-ChildItem -LiteralPath (Join-Path $root $directory) -File -Recurse){
        if(($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0){throw 'Source export cannot contain links.'}
        $relative=[IO.Path]::GetRelativePath($root,$file.FullName).Replace('\','/')
        if($directory -eq 'docs' -and ($file.Extension -ne '.md' -and $file.Extension -ne '.json')){continue}
        if($relative -match '^docs/(test-cleanup-|migration-cleanup-|source-delivery-verification)'){continue}
        if($relative -match '(^|/)(\.runtime|\.tools|\.git|node_modules|target|dist|backups|releases|credentials|migration)(/|$)' -and $relative -notmatch '^backend/src/main/resources/db/migration/'){throw "Unexpected source path: $relative"}
        $files.Add($relative)
    }
}
$files=@($files | Sort-Object -Unique)
$records=@(foreach($file in $files){@{path=$file;sha256=(Get-FileHash -LiteralPath (Join-Path $root $file) -Algorithm SHA256).Hash}})
$manifest=@{createdAt=[DateTime]::UtcNow.ToString('o');kind='source';businessDataIncluded=$false;files=$records;excluded=@('.runtime','.tools','backend/target','frontend/node_modules','frontend/dist','backups','releases','credentials','business SQL snapshots','test screenshots and logs','machine-specific cleanup manifests')}
$manifestText=$manifest | ConvertTo-Json -Depth 6
function Add-ZipFile($Zip,[string]$Path,[string]$Entry,[bool]$Store=$false){
    $level=if($Store){[IO.Compression.CompressionLevel]::NoCompression}else{[IO.Compression.CompressionLevel]::Optimal}
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Zip,$Path,$Entry,$level) | Out-Null
}
function Add-ZipText($Zip,[string]$Entry,[string]$Value){
    $stream=$Zip.CreateEntry($Entry).Open()
    $writer=[IO.StreamWriter]::new($stream,[Text.UTF8Encoding]::new($false))
    try{$writer.Write($Value)}finally{$writer.Dispose()}
}
$zip=[IO.Compression.ZipFile]::Open($sourceZip,[IO.Compression.ZipArchiveMode]::Create)
try{
    foreach($file in $files){Add-ZipFile $zip (Join-Path $root $file) $file}
    Add-ZipText $zip 'source-manifest.json' $manifestText
}finally{$zip.Dispose()}
$sourceHash=(Get-FileHash -LiteralPath $sourceZip -Algorithm SHA256).Hash
"$sourceHash  $([IO.Path]::GetFileName($sourceZip))" | Set-Content -LiteralPath "$sourceZip.sha256" -Encoding utf8NoBOM
$result=[ordered]@{sourceZip=$sourceZip;sourceFiles=$files.Count;sourceSha256=$sourceHash}
if(-not $SourceOnly){
    if(-not $OfflineDirectory){throw 'Specify -OfflineDirectory containing verified downloads and devtools dependencies.'}
    $offlineRoot=(Resolve-Path -LiteralPath $OfflineDirectory).Path
    $downloads=Get-Content -LiteralPath (Join-Path $offlineRoot 'downloads/downloads-manifest.json') -Raw | ConvertFrom-Json
    $extras=[Collections.Generic.List[object]]::new()
    foreach($item in $downloads.files | Where-Object bundlePath){
        if($item.bundlePath -notmatch '^prerequisites/[a-zA-Z0-9_.-]+\.(msi|exe)$' -or $item.signature -ne 'Valid'){throw 'Invalid offline software manifest.'}
        $path=Join-Path $offlineRoot ('downloads/'+$item.name)
        if((Get-FileHash -LiteralPath $path).Hash -ne $item.sha256){throw "Offline installer hash mismatch: $($item.name)"}
        $extras.Add(@{file=$path;path=$item.bundlePath;sha256=$item.sha256;url=$item.url;signature=$item.signature;signer=$item.signer})
    }
    if($extras.Count -ne 4){throw 'Expected PowerShell, Node.js, VS Code and VC++ installers.'}
    foreach($name in @('maven-repository.zip','npm-cache.zip','offline-dependencies.json')){
        $path=Join-Path $offlineRoot ('devtools/'+$name)
        $extras.Add(@{file=$path;path='devtools/'+$name;sha256=(Get-FileHash -LiteralPath $path).Hash})
    }
    if(-not $InstallerPath){throw 'Specify the already verified with-data installer path.'}
    $installer=(Resolve-Path -LiteralPath $InstallerPath).Path
    $installerHash=(Get-FileHash -LiteralPath $installer -Algorithm SHA256).Hash
    $sidecar=Get-Content -LiteralPath "$installer.sha256" -Raw
    if($sidecar -notmatch ('(?i)'+$installerHash)){throw 'Installer checksum sidecar mismatch.'}
    $check=[IO.Compression.ZipFile]::OpenRead($installer)
    try{foreach($entry in @('Install.cmd','Start.cmd','migration/backup.json','credentials/initial-accounts.txt')){if(-not $check.GetEntry($entry)){throw "Not a with-data installer: $entry missing."}}}finally{$check.Dispose()}
    $maven=Join-Path $root '.tools/downloads/maven.zip'
    $mavenTool=Get-Content -LiteralPath (Join-Path $root 'scripts/tools-manifest.json') -Raw | ConvertFrom-Json | Where-Object archive -eq 'maven.zip'
    if((Get-FileHash -LiteralPath $maven -Algorithm SHA256).Hash -ne $mavenTool.sha256){throw 'Maven archive checksum mismatch.'}
    $guide=Join-Path $root 'docs/21-source-handoff.md'
    $guideHash=(Get-FileHash -LiteralPath $guide -Algorithm SHA256).Hash
    $bundle=Join-Path $release "campus-complete-delivery-$stamp.zip"
    $zip=[IO.Compression.ZipFile]::Open($bundle,[IO.Compression.ZipArchiveMode]::Create)
    try{
        foreach($file in $files){Add-ZipFile $zip (Join-Path $root $file) ('source/'+$file)}
        Add-ZipText $zip 'source/source-manifest.json' $manifestText
        Add-ZipFile $zip $installer 'installer/campus-windows-with-data.zip' $true
        Add-ZipFile $zip $maven 'devtools/maven.zip' $true
        foreach($item in $extras){Add-ZipFile $zip $item.file $item.path ($item.path.EndsWith('.zip'))}
        Add-ZipFile $zip $guide '换电脑操作指南.md'
        Add-ZipText $zip 'README.txt' "请先阅读同目录《换电脑操作指南.md》。`r`n先从 prerequisites 安装 VC++ 和 PowerShell；开发源码另安装其中的 Node.js 与 VS Code。`r`n将 installer/campus-windows-with-data.zip 解压到同级 app，运行 app/Install.cmd，再运行 app/Start.cmd。`r`n直接使用：http://127.0.0.1:4180。源码模式：http://127.0.0.1:5173。`r`n当前版本的安装程序、Java/MySQL/Caddy/Maven 工具及 Maven/npm 依赖缓存都已包含；VS Code 扩展按用户要求自行安装。`r`n先按指南在 source 中离线准备环境，再用 VS Code 打开 source/campus.code-workspace。`r`n本交付包包含私人业务数据及初始账号密码；不要公开上传。`r`n新增或升级依赖时，需要重新准备对应依赖。`r`n"
        Add-ZipText $zip 'delivery-manifest.json' (@{format=2;createdAt=[DateTime]::UtcNow.ToString('o');installer=@{path='installer/campus-windows-with-data.zip';sha256=$installerHash;originalName=[IO.Path]::GetFileName($installer)};maven=@{path='devtools/maven.zip';sha256=$mavenTool.sha256};guide=@{path='换电脑操作指南.md';sha256=$guideHash};offlineComponents=@($extras | ForEach-Object {$record=@{};foreach($key in $_.Keys){if($key -ne 'file'){$record[$key]=$_[$key]}};$record});source=@{manifest='source/source-manifest.json';files=$files.Count;standaloneZipSha256=$sourceHash}} | ConvertTo-Json -Depth 6)
    }finally{$zip.Dispose()}
    $bundleHash=(Get-FileHash -LiteralPath $bundle -Algorithm SHA256).Hash
    . (Join-Path $PSScriptRoot 'Portable-Common.ps1')
    Protect-PortablePath $bundle
    "$bundleHash  $([IO.Path]::GetFileName($bundle))" | Set-Content -LiteralPath "$bundle.sha256" -Encoding utf8NoBOM
    $result.deliveryZip=$bundle; $result.deliverySha256=$bundleHash
}
$result | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $root '.runtime/source-delivery-result.json') -Encoding utf8
$result | ConvertTo-Json
