#requires -Version 7.4
[CmdletBinding()]
param(
    [switch] $ValidateOnly,
    [string] $InnoCompiler,
    [scriptblock] $SignFile
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$desktop = Split-Path -Parent $PSScriptRoot
$repo = Split-Path -Parent $desktop
$brand = 'src/main/resources/brand/yonsound.ico'

function Assert-File([string] $Path) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { throw "Missing file: $Path" }
}
function Assert-PE([string] $Path, [switch] $X64) {
    $reader = [IO.BinaryReader]::new([IO.File]::OpenRead($Path))
    try {
        if ($reader.ReadUInt16() -ne 0x5A4D) { throw "Not an MZ executable: $Path" }
        $reader.BaseStream.Position = 0x3c
        $reader.BaseStream.Position = $reader.ReadUInt32()
        if ($reader.ReadUInt32() -ne 0x4550) { throw "Missing PE signature: $Path" }
        if ($X64 -and $reader.ReadUInt16() -ne 0x8664) { throw "Expected AMD64: $Path" }
    } finally { $reader.Dispose() }
}
function Invoke-Signer([string] $Path) {
    if (!$SignFile) { return }
    & $SignFile $Path | Out-Host
    $sig = Get-AuthenticodeSignature -LiteralPath $Path
    if ($sig.Status -ne 'Valid' -or !$sig.TimeStamperCertificate) {
        throw "Expected a valid, timestamped Authenticode signature on $Path."
    }
}
function SHA([string] $Path) { (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant() }

foreach ($file in @('LICENSE','app/build.gradle.kts','desktop/build.gradle.kts','desktop/setup.iss',
                    'desktop/build-app-image.ps1',"desktop/$brand")) { Assert-File "$repo/$file" }
$names = [regex]::Matches((Get-Content -Raw -LiteralPath "$repo/app/build.gradle.kts"),
    '(?m)^\s*versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"\s*$')
if ($names.Count -ne 1) { throw 'Expected exactly one numeric versionName in app/build.gradle.kts' }
$version = $names[0].Groups[1].Value
foreach ($part in $version.Split('.')) {
    if ([int]$part -gt 65535) { throw 'Version components must fit the Windows version resource.' }
}
$stem = "Yonsound-v$version-Windows-x64"
if ($ValidateOnly) {
    Write-Host "Input files found. Target: $stem. No build, execution or signing requested."
    return
}
if (!$IsWindows -or [Runtime.InteropServices.RuntimeInformation]::ProcessArchitecture -ne 'X64') {
    throw 'Run the build on Windows x64 with an x64 PowerShell 7.4+ process.'
}
if (!$env:JAVA_HOME) { throw 'Set JAVA_HOME to your x64 JDK 21.' }
Assert-PE "$env:JAVA_HOME/bin/jpackage.exe" -X64
$jdk = (& "$env:JAVA_HOME/bin/jpackage.exe" --version) -join ' '
if ($LASTEXITCODE -ne 0 -or $jdk -notmatch '^21(\.|$)') { throw "Require JDK 21; got $jdk." }
if (!$InnoCompiler) {
    $InnoCompiler = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Inno Setup 6/ISCC.exe'
    if (!(Test-Path -LiteralPath $InnoCompiler)) { $InnoCompiler = (Get-Command ISCC.exe).Source }
}
Assert-File $InnoCompiler
$gradle = (Get-Command gradle.bat -CommandType Application).Source
$gradleInfo = (& $gradle --version) -join "\n"
if ($LASTEXITCODE -ne 0 -or $gradleInfo -notmatch 'Gradle 8\.11\.1\b') { throw 'Use Gradle 8.11.1.' }
$commit = $null
$dirty = $null
if ((Test-Path -LiteralPath "$repo/.git") -and (Get-Command git -ErrorAction SilentlyContinue)) {
    $commit = & git -C $repo rev-parse HEAD
    if ($LASTEXITCODE) { throw 'Cannot determine source commit.' }
    $state = & git --no-optional-locks -C $repo status --porcelain
    if ($LASTEXITCODE) { throw 'Cannot determine checkout status.' }
    $dirty = [bool]$state
}

& $gradle --no-daemon --project-dir $desktop '-Pyonsound.targetPlatform=win' test installDist | Out-Host
if ($LASTEXITCODE) { throw 'Desktop tests or installDist failed.' }
$lib = "$desktop/build/install/YonSound/lib"
$main = "yonsound-desktop-$version.jar"
$jar = [IO.Compression.ZipFile]::OpenRead("$lib/$main")
try {
    foreach ($entry in @('com/yonsound/desktop/DesktopLauncher.class','yonsound.properties')) {
        if (!$jar.GetEntry($entry)) { throw "$main missing $entry" }
    }
    $reader = [IO.StreamReader]::new($jar.GetEntry('yonsound.properties').Open())
    try {
        $versions = @($reader.ReadToEnd() -split '\r?\n' | Where-Object { $_ -match '^version=' })
        if ($versions.Count -ne 1 -or $versions[0] -ne "version=$version") { throw "Embedded version mismatch." }
    } finally { $reader.Dispose() }
} finally { $jar.Dispose() }
$media = @(Get-ChildItem -LiteralPath $lib -File -Filter 'javafx-media-*.jar')
if ($media.Count -ne 1 -or $media[0].Name -notlike 'javafx-media-*-win.jar') {
    throw 'Expected the Windows x64 JavaFX media runtime.'
}
$skiko = @(Get-ChildItem -LiteralPath $lib -File -Filter 'skiko-awt-runtime-*.jar')
if ($skiko.Count -ne 1 -or $skiko[0].Name -notlike 'skiko-awt-runtime-windows-x64-*.jar') {
    throw 'Expected just the Windows x64 Skiko runtime. Do not package a Linux installDist.'
}

# Compile the existing, unmodified setup.iss under a unique temporary root.
# Do not clean or reuse previous images, installers, user profiles or Store output.
$stage = [IO.Directory]::CreateTempSubdirectory('ys-win-').FullName
$destination = "$stage/desktop/build/image"
$image = "$destination/YonSound"
$artifacts = "$stage/dist-windows"
try {
    [void][IO.Directory]::CreateDirectory("$stage/desktop/src/main/resources/brand")
    [void][IO.Directory]::CreateDirectory($destination)
    [void][IO.Directory]::CreateDirectory($artifacts)
    Copy-Item -LiteralPath "$repo/LICENSE" -Destination $stage
    Copy-Item -LiteralPath "$desktop/setup.iss" -Destination "$stage/desktop"
    Copy-Item -LiteralPath "$desktop/$brand" -Destination "$stage/desktop/$brand"
    & "$desktop/build-app-image.ps1" -Version $version -Destination $destination | Out-Host
    Assert-PE "$image/YonSound.exe" -X64
    Assert-PE "$image/runtime/bin/server/jvm.dll" -X64
    Assert-File "$image/runtime/lib/modules"
    Assert-File "$image/app/$main"
    Assert-File "$image/app/$($skiko[0].Name)"
    Assert-File "$image/app/$($media[0].Name)"
    Invoke-Signer "$image/YonSound.exe"

    & $InnoCompiler '/Qp' "/DAppVersion=$version" "$stage/desktop/setup.iss" | Out-Host
    if ($LASTEXITCODE) { throw 'Inno Setup compilation failed.' }
    $installer = "$artifacts/$stem-Setup.exe"
    Assert-PE $installer # Inno's bootstrapper can be 32-bit even with a 64-bit payload.
    Invoke-Signer $installer

    # Inno already copies LICENSE. Add it to the portable version only now.
    Copy-Item -LiteralPath "$repo/LICENSE" -Destination $image
    $portable = "$artifacts/$stem-Portable.zip"
    [IO.Compression.ZipFile]::CreateFromDirectory($image, $portable, [IO.Compression.CompressionLevel]::Fastest, $true)
    $metadata = "$artifacts/build-info.json"
    [ordered]@{
        channel = 'preview'; version = $version; versionSource = 'app/build.gradle.kts:versionName'
        commit = $commit; dirty = $dirty; builtUtc = [DateTime]::UtcNow.ToString('o')
        platform = 'windows-x64'; jpackage = $jdk; gradle = '8.11.1'
        inno = (Get-Item -LiteralPath $InnoCompiler).VersionInfo.FileVersion
        mainJarSha256 = SHA "$image/app/$main"; skiko = $skiko[0].Name
        launcherAndInstallerSigned = [bool]$SignFile
    } | ConvertTo-Json | Set-Content -LiteralPath $metadata -Encoding utf8NoBOM
    @($installer,$portable,$metadata) | ForEach-Object {
        "$(SHA $_)  $([IO.Path]::GetFileName($_))"
    } | Set-Content -LiteralPath "$artifacts/sha256sums.txt" -Encoding ascii
    $out = Join-Path "$desktop/build/windows-preview" ([IO.Path]::GetFileName($stage))
    [void][IO.Directory]::CreateDirectory($out)
    Get-ChildItem -LiteralPath $artifacts -File | Copy-Item -Destination $out
    Write-Host "Preview only: $out"
    Write-Output $out
} finally {
    [IO.Directory]::Delete($stage, $true)
}
