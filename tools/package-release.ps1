param(
    [string]$Version,
    [string]$OutputDir,
    [string]$Settings,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$repo = Resolve-Path (Join-Path $PSScriptRoot '..')
Set-Location -LiteralPath $repo

function Get-ProjectVersion {
    $pom = [xml](Get-Content -LiteralPath (Join-Path $repo 'pom.xml') -Raw)
    return $pom.project.version
}

function Get-Maven {
    if ($env:MAVEN_HOME) {
        $candidate = Join-Path $env:MAVEN_HOME 'bin\mvn.cmd'
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    return 'mvn'
}

if (-not $Version) { $Version = Get-ProjectVersion }
if (-not $OutputDir) { $OutputDir = Join-Path $repo 'dist' }
if (-not (Test-Path -LiteralPath $OutputDir)) { New-Item -ItemType Directory -Path $OutputDir | Out-Null }

$target = Join-Path $repo 'target'
$thinJar = Join-Path $target ("sigma-jello-{0}.jar" -f $Version)
$depsFile = Join-Path $target 'deps-classpath.txt'
$mvn = Get-Maven
$pomFile = Join-Path $repo 'pom.xml'
if (-not $Settings) {
    $candidate = Join-Path $target 'mirror-settings.xml'
    if (Test-Path -LiteralPath $candidate) { $Settings = $candidate }
}
$settingsArgs = @()
if ($Settings) { $settingsArgs = @('-s', $Settings) }

if (-not $SkipBuild) {
    Write-Host "[1/6] mvn package ($Version)"
    & $mvn @settingsArgs -B "-Dmaven.test.skip=true" -f $pomFile package
    if ($LASTEXITCODE -ne 0) { throw "mvn package failed with exit code $LASTEXITCODE" }
}

if (-not (Test-Path -LiteralPath $thinJar)) { throw "missing thin jar: $thinJar" }

Write-Host '[2/6] resolving runtime classpath'
& $mvn @settingsArgs -B -f $pomFile -q `
    "org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath" `
    "-Dmdep.outputFile=$depsFile" "-Dmdep.includeScope=runtime"
if (-not (Test-Path -LiteralPath $depsFile)) {
    throw "cannot resolve runtime classpath (maven-dependency-plugin unavailable and $depsFile missing)"
}

$deps = (Get-Content -LiteralPath $depsFile -Raw).Split(';') |
    Where-Object { $_ -and (Test-Path -LiteralPath $_) }
Write-Host ("       {0} dependency jars" -f $deps.Count)

$fatJar = Join-Path $OutputDir ("Sigma 5-{0}.jar" -f $Version)
Write-Host "[3/6] merging into $fatJar"
if (Test-Path -LiteralPath $fatJar) { Remove-Item -LiteralPath $fatJar -Force }

$written = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::Ordinal)
$archive = [System.IO.Compression.ZipFile]::Open($fatJar, [System.IO.Compression.ZipArchiveMode]::Create)

function Add-StreamEntry([System.IO.Compression.ZipArchive]$zip, [string]$name, [System.IO.Stream]$source) {
    $entry = $zip.CreateEntry($name, [System.IO.Compression.CompressionLevel]::Fastest)
    $dest = $entry.Open()
    $source.CopyTo($dest)
    $dest.Dispose()
}

$manifest = "Manifest-Version: 1.0`r`nMain-Class: com.mentalfrostbyte.launcher.SigmaVerifier`r`n"
$mfBytes = [System.Text.Encoding]::UTF8.GetBytes($manifest)
Add-StreamEntry $archive 'META-INF/MANIFEST.MF' (New-Object System.IO.MemoryStream (, $mfBytes))
$written.Add('META-INF/MANIFEST.MF') | Out-Null

$sources = @($thinJar) + $deps
$skip = '^META-INF/(MANIFEST\.MF|[^/]*\.(SF|RSA|DSA|EC))$'
$skipped = 0
foreach ($jar in $sources) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($jar)
    try {
        foreach ($entry in $zip.Entries) {
            $name = $entry.FullName
            if ($name.EndsWith('/')) { continue }
            if ($name -match $skip) { $skipped++; continue }
            if ($name -eq 'module-info.class' -or $name -match '/module-info\.class$') { $skipped++; continue }
            if ($name -match '(^|/)\.[^/]*\.swp$' -or $name -match '(^|/)\.netbeans_automatic_build$') { $skipped++; continue }
            if (-not $written.Add($name)) { $skipped++; continue }
            $stream = $entry.Open()
            try { Add-StreamEntry $archive $name $stream } finally { $stream.Dispose() }
        }
    } finally { $zip.Dispose() }
}
$bootstrapDir = Join-Path $repo 'release\bootstrap-classes'
if (Test-Path -LiteralPath $bootstrapDir) {
    Write-Host '       injecting jelloprelauncher bootstrap classes'
    $injected = 0
    Get-ChildItem -LiteralPath $bootstrapDir -Recurse -File | ForEach-Object {
        # Path.GetRelativePath is .NET Core only; Windows PowerShell 5.1 runs on
        # .NET Framework, where it does not exist.
        $name = $_.FullName.Substring($bootstrapDir.Length).TrimStart('\').Replace('\', '/')
        if ($written.Add($name)) {
            $fs = $_.OpenRead()
            try { Add-StreamEntry $archive $name $fs } finally { $fs.Dispose() }
            $injected++
        }
    }
    Write-Host ("       {0} bootstrap entries injected" -f $injected)
}

$archive.Dispose()
Write-Host ("       {0} entries written, {1} duplicates skipped" -f $written.Count, $skipped)

Write-Host '[4/6] sha256'
$hash = (Get-FileHash -LiteralPath $fatJar -Algorithm SHA256).Hash
$shaFile = Join-Path $OutputDir ("Sigma 5-{0}.sha256" -f $Version)
"$hash  $(Split-Path -Leaf $fatJar)" | Set-Content -LiteralPath $shaFile -Encoding ascii

Write-Host '[5/6] packing launcher zip'
$jsonTemplate = Join-Path $repo 'release\Sigma 5.json'
if (-not (Test-Path -LiteralPath $jsonTemplate)) { throw "missing version manifest template: $jsonTemplate" }
$zipPath = Join-Path $OutputDir ("Sigma 5-{0}.zip" -f $Version)
if (Test-Path -LiteralPath $zipPath) { Remove-Item -LiteralPath $zipPath -Force }
$pack = [System.IO.Compression.ZipFile]::Open($zipPath, [System.IO.Compression.ZipArchiveMode]::Create)
foreach ($pair in @(@($fatJar, 'Sigma 5.jar'), @($jsonTemplate, 'Sigma 5.json'))) {
    $fs = [System.IO.File]::OpenRead($pair[0])
    try { Add-StreamEntry $pack $pair[1] $fs } finally { $fs.Dispose() }
}
$pack.Dispose()

# Stable release-asset name: the site links to releases/latest/download/Sigma5.zip,
# so this exact file name must be uploaded with every release.
$stableZip = Join-Path $OutputDir 'Sigma5.zip'
Copy-Item -LiteralPath $zipPath -Destination $stableZip -Force

Write-Host '[6/6] done'
Write-Host ("  jar    {0}  ({1:N1} MB)" -f $fatJar, ((Get-Item -LiteralPath $fatJar).Length / 1MB))
Write-Host ("  zip    {0}  ({1:N1} MB)" -f $zipPath, ((Get-Item -LiteralPath $zipPath).Length / 1MB))
Write-Host ("  stable {0}  (upload this as Sigma5.zip)" -f $stableZip)
Write-Host ("  sha256 {0}" -f $hash)
