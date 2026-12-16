#requires -Version 7.4
# For an empty, disposable Windows x64 test profile ONLY. Never run on a user's existing install.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Artifacts,
    [switch] $DisposableProfile,
    [string] $BaselineInstaller,
    [string] $BaselineSHA256
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (!$DisposableProfile -or !$IsWindows -or [Runtime.InteropServices.RuntimeInformation]::ProcessArchitecture -ne 'X64') {
    throw 'Use a disposable Windows x64 VM/profile and explicitly pass -DisposableProfile.'
}
$base = [Environment]::GetFolderPath('LocalApplicationData')
$app = Join-Path $base 'Programs/YonSound'
$data = Join-Path $base 'YonSound'
$reg = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{4EDBA742-329C-4F2C-A9E6-D9DC482BC08D}_is1'
if (!$base -or [IO.Path]::GetFullPath($base) -ne [IO.Path]::GetFullPath($env:LOCALAPPDATA) -or
    (Test-Path -LiteralPath $reg) -or (Test-Path -LiteralPath $data) -or (Test-Path -LiteralPath $app) -or
    (Get-Process -Name YonSound -ErrorAction SilentlyContinue)) {
    throw 'Not a fresh profile. No setup, downgrade, or uninstallation attempted.'
}
$Artifacts = (Resolve-Path -LiteralPath $Artifacts).Path
$info = Get-Content -LiteralPath "$Artifacts/build-info.json" -Raw | ConvertFrom-Json
if ($info.platform -ne 'windows-x64' -or $info.version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') {
    throw 'Unsupported preview format.'
}
$stem = "Yonsound-v$($info.version)-Windows-x64"
$sums = Get-Content -LiteralPath "$Artifacts/sha256sums.txt"
foreach ($file in @('build-info.json',"$stem-Setup.exe","$stem-Portable.zip")) {
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath "$Artifacts/$file").Hash
    if ($sums -notcontains "$hash  $file") { throw "Checksum mismatch: $file" }
}
$setup = "$Artifacts/$stem-Setup.exe"
$first = $setup
if ($BaselineInstaller -or $BaselineSHA256) {
    if (!$BaselineInstaller -or $BaselineSHA256 -notmatch '^[a-fA-F0-9]{64}$') { throw 'Supply both baseline arguments.' }
    $first = (Resolve-Path -LiteralPath $BaselineInstaller).Path
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $first).Hash -ne $BaselineSHA256) {
        throw 'Prior trusted installer SHA-256 mismatch.'
    }
}
function Invoke-Setup([string] $File) {
    $p = Start-Process -FilePath $File -ArgumentList '/VERYSILENT','/SUPPRESSMSGBOXES','/NORESTART','/SP-' -PassThru
    if (!$p.WaitForExit(120000) -or $p.ExitCode -ne 0) { throw "Setup/uninstall failed or timed out: $File" }
}
function Test-Launch([string] $Root) {
    if (!(Test-Path -LiteralPath "$Root/LICENSE") -or !(Test-Path -LiteralPath "$Root/runtime/bin/server/jvm.dll")) {
        throw 'Missing bundled runtime or license.'
    }
    $start = [Diagnostics.ProcessStartInfo]::new("$Root/YonSound.exe")
    $start.WorkingDirectory = $Root
    $start.UseShellExecute = $false
    [void]$start.Environment.Remove('JAVA_HOME')
    $start.Environment['PATH'] = "$env:SystemRoot\System32;$env:SystemRoot"
    $p = [Diagnostics.Process]::Start($start)
    try {
        for ($i=0; $i -lt 90; $i++) {
            Start-Sleep -Milliseconds 500
            $p.Refresh()
            if ($p.HasExited) { throw "Startup exited early ($($p.ExitCode))." }
            if ($p.MainWindowHandle -and $p.MainWindowTitle -match 'YonSound' -and $p.Responding) { break }
        }
        Start-Sleep -Seconds 3
        $p.Refresh()
        if ($p.HasExited -or !$p.MainWindowHandle -or $p.MainWindowTitle -notmatch 'YonSound' -or !$p.Responding) {
            throw 'No responsive YonSound window.'
        }
        if (!$p.CloseMainWindow() -or !$p.WaitForExit(15000) -or $p.ExitCode -ne 0) { throw 'Unclean shutdown.' }
    } finally {
        if (!$p.HasExited) { $p.Kill($true); [void]$p.WaitForExit(5000) }
        $p.Dispose()
    }
}
function Assert-Data {
    $library = Get-Content -LiteralPath "$data/library.json" -Raw | ConvertFrom-Json
    $history = Get-Content -LiteralPath "$data/rewind_history.json" -Raw | ConvertFrom-Json
    if ($library.playlists.id -notcontains 'pl_previewtest' -or $history.events.trackId -notcontains 'ys-fixture') {
        throw 'Playlist or history marker missing.'
    }
}
Invoke-Setup $first
$oldVersion = (Get-ItemProperty -LiteralPath $reg).DisplayVersion
if ($BaselineInstaller -and [version]$oldVersion -ge [version]$info.version) { throw 'Not an older installer.' }
Test-Launch $app
Write-Host "Fresh install and launch passed: $oldVersion"
[void][IO.Directory]::CreateDirectory($data)
'{"version":1,"playlists":[{"id":"pl_previewtest","title":"QA","source":"LOCAL","updatedAtEpochMs":1700000000000,"tracks":[]}]}' |
    Set-Content -LiteralPath "$data/library.json" -Encoding utf8NoBOM
'{"version":1,"events":[{"trackId":"ys-fixture","title":"QA","artist":"QA","listenedMs":31000,"timestampMs":1700000000000}]}' |
    Set-Content -LiteralPath "$data/rewind_history.json" -Encoding utf8NoBOM
Invoke-Setup $setup
if ((Get-ItemProperty -LiteralPath $reg).DisplayVersion -ne $info.version) { throw 'Wrong installed version.' }
Assert-Data
Test-Launch $app
Assert-Data
if ($BaselineInstaller) { Write-Host "Upgrade $oldVersion -> $($info.version) passed." }
else { Write-Host 'Same-version reinstall passed. Older-version upgrade NOT tested.' }

$portable = [IO.Directory]::CreateTempSubdirectory('ys-zip-').FullName
try {
    [IO.Compression.ZipFile]::ExtractToDirectory("$Artifacts/$stem-Portable.zip", $portable)
    Test-Launch "$portable/YonSound"
    Assert-Data
} finally { [IO.Directory]::Delete($portable, $true) }
$uninstaller = @(Get-ChildItem -LiteralPath $app -Filter 'unins*.exe' -File)
if ($uninstaller.Count -ne 1) { throw 'Expected one Inno uninstaller.' }
Invoke-Setup $uninstaller[0].FullName
if ((Test-Path -LiteralPath "$app/YonSound.exe") -or (Test-Path -LiteralPath $reg)) { throw 'Uninstall incomplete.' }
Assert-Data
Write-Host 'Portable launch and uninstall passed. Synthetic library and history retained.'
