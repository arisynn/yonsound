param(
    [Parameter(Mandatory)]
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string] $Version,
    [Parameter(Mandatory)]
    [ValidatePattern('^[a-zA-Z0-9.-]{3,50}$')]
    [string] $PackageName,
    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string] $Publisher,
    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string] $PublisherDisplayName
)

$ErrorActionPreference = 'Stop'
$null = [System.Security.Cryptography.X509Certificates.X500DistinguishedName]::new($Publisher)

$windowsKits = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
$makeAppx = Get-ChildItem -LiteralPath $windowsKits -Directory |
    Where-Object { $_.Name -match '^10\.\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending |
    ForEach-Object { Join-Path $_.FullName 'x64\makeappx.exe' } |
    Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } |
    Select-Object -First 1
if (-not $makeAppx) { throw 'Windows SDK MakeAppx.exe is required' }

$root = Split-Path -Parent $PSScriptRoot
$outputFolder = Join-Path $root 'dist-store'
$null = New-Item -ItemType Directory -Path $outputFolder -Force
$destination = Join-Path $outputFolder "Yonsound-v$Version-Windows-x64-Store.msix"
$staging = [System.IO.Directory]::CreateTempSubdirectory('yonsound-msix-').FullName

try {
    $appImage = Join-Path $PSScriptRoot 'build/image/YonSound'
    Copy-Item -Path (Join-Path $appImage '*') -Destination $staging -Recurse -Force
    Copy-Item -LiteralPath (Join-Path $root 'LICENSE') -Destination $staging
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'store/assets') -Destination (Join-Path $staging 'Assets') -Recurse

    [xml]$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'store/AppxManifest.xml') -Raw
    $identity = $manifest.Package.Identity
    $identity.SetAttribute('Name', $PackageName)
    $identity.SetAttribute('Publisher', $Publisher)
    $identity.SetAttribute('Version', "$Version.0")
    $manifest.Package.Properties.PublisherDisplayName = $PublisherDisplayName
    $manifest.Save((Join-Path $staging 'AppxManifest.xml'))

    & $makeAppx pack /d $staging /p $destination /o
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the Microsoft Store MSIX' }
    Get-FileHash -LiteralPath $destination -Algorithm SHA256
} finally {
    Remove-Item -LiteralPath $staging -Recurse -Force
}
