param(
    [Parameter(Mandatory)]
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string] $Version
)

$ErrorActionPreference = 'Stop'
$destination = Join-Path $PSScriptRoot 'build/image'
$imageArgs = @(
    '--type', 'app-image',
    '--name', 'YonSound',
    '--app-version', $Version,
    '--vendor', 'Karisyono',
    '--description', 'YonSound Desktop Music Player',
    '--copyright', 'Copyright (C) Karisyono',
    '--dest', $destination,
    '--input', (Join-Path $PSScriptRoot 'build/install/YonSound/lib'),
    '--main-jar', "yonsound-desktop-$Version.jar",
    '--main-class', 'com.yonsound.desktop.DesktopLauncher',
    '--icon', (Join-Path $PSScriptRoot 'src/main/resources/brand/yonsound.ico'),
    '--add-modules', 'java.desktop,java.logging,java.net.http,java.prefs,java.scripting,java.xml,jdk.crypto.ec,jdk.httpserver,jdk.unsupported'
)
& "$env:JAVA_HOME/bin/jpackage.exe" @imageArgs
if ($LASTEXITCODE -ne 0) { throw 'Could not create the YonSound app image' }
