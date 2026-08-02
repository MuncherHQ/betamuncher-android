# Copies a source PNG into launcher icon resources (adaptive + legacy mipmaps).
# Usage: .\scripts\set-app-icon.ps1 -Source "C:\path\to\betamuncher.png"
# Optional: .\scripts\set-app-icon.ps1 -Source ".\icon.png" -Scale 0.68

param(
    [Parameter(Mandatory = $true)]
    [string]$Source,
    # Fraction of canvas used for artwork (centered). ~0.66 matches Android adaptive safe zone.
    [double]$Scale = 0.68
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$resDir = Join-Path $repoRoot "app\src\main\res"

if (-not (Test-Path -LiteralPath $Source)) {
    Write-Error "Source image not found: $Source. Pass -Source with a path to your PNG."
}

Add-Type -AssemblyName System.Drawing

function Save-PaddedIcon {
    param(
        [string]$InputPath,
        [string]$OutputPath,
        [int]$Size,
        [double]$ArtScale
    )
    $parent = Split-Path -Parent $OutputPath
    if (-not (Test-Path $parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }
    $img = [System.Drawing.Image]::FromFile($InputPath)
    $bmp = New-Object System.Drawing.Bitmap $Size, $Size
    $graphics = [System.Drawing.Graphics]::FromImage($bmp)
    $graphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $graphics.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $graphics.Clear([System.Drawing.Color]::Black)

    $drawSize = [int][Math]::Round($Size * $ArtScale)
    $offset = [int][Math]::Round(($Size - $drawSize) / 2)
    $graphics.DrawImage($img, $offset, $offset, $drawSize, $drawSize)

    $bmp.Save($OutputPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $graphics.Dispose()
    $bmp.Dispose()
    $img.Dispose()
}

New-Item -ItemType Directory -Force -Path (Join-Path $resDir "drawable") | Out-Null

# Adaptive foreground layer: 432px = 108dp @ xxxhdpi
$foreground = Join-Path $resDir "drawable\ic_launcher_foreground.png"
Save-PaddedIcon -InputPath $Source -OutputPath $foreground -Size 432 -ArtScale $Scale

$sizes = @{
    "mipmap-mdpi"    = 48
    "mipmap-hdpi"    = 72
    "mipmap-xhdpi"   = 96
    "mipmap-xxhdpi"  = 144
    "mipmap-xxxhdpi" = 192
}

foreach ($folder in $sizes.Keys) {
    $size = $sizes[$folder]
    $dir = Join-Path $resDir $folder
    Save-PaddedIcon -InputPath $Source -OutputPath (Join-Path $dir "ic_launcher.png") -Size $size -ArtScale $Scale
    Save-PaddedIcon -InputPath $Source -OutputPath (Join-Path $dir "ic_launcher_round.png") -Size $size -ArtScale $Scale
}

Write-Host "App icon installed from:"
Write-Host "  $Source"
Write-Host "Art scale: $Scale (increase if too small, decrease if still cropped)"
Write-Host "Rebuild and reinstall the app to refresh the launcher icon cache."
