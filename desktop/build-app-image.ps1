param(
    [Parameter(Mandatory)]
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string] $Version,
    [ValidateNotNullOrEmpty()]
    [string] $Destination = (Join-Path $PSScriptRoot 'build/image')
)

$ErrorActionPreference = 'Stop'
# Compose/Skiko and the media backend also load modules reflectively, beyond
# those visible to jdeps. Keep the full Java SE module graph and platform SPIs.
$runtimeModules = 'java.se,jdk.charsets,jdk.crypto.ec,jdk.httpserver,jdk.localedata,jdk.unsupported,jdk.unsupported.desktop,jdk.zipfs'
$imageArgs = @(
    '--type', 'app-image',
    '--name', 'YonSound',
    '--app-version', $Version,
    '--vendor', 'Karisyono',
    '--description', 'YonSound Desktop Music Player',
    '--copyright', 'Copyright (C) Karisyono',
    '--dest', $Destination,
    '--input', (Join-Path $PSScriptRoot 'build/install/YonSound/lib'),
    '--main-jar', "yonsound-desktop-$Version.jar",
    '--main-class', 'com.yonsound.desktop.DesktopLauncher',
    '--icon', (Join-Path $PSScriptRoot 'src/main/resources/brand/yonsound.ico'),
    '--add-modules', $runtimeModules
)
& "$env:JAVA_HOME/bin/jpackage.exe" @imageArgs
if ($LASTEXITCODE -ne 0) { throw 'Could not create the YonSound app image' }
