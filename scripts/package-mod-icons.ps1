param(
    [Parameter(Mandatory = $true)][string]$ShieldSource,
    [Parameter(Mandatory = $true)][string]$LiteSource
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$projectDirectory = Split-Path -Parent $PSScriptRoot

function Export-ModIcon([string]$Source, [string]$RelativeDestination) {
    $sourcePath = (Resolve-Path -LiteralPath $Source).Path
    $destination = Join-Path $projectDirectory $RelativeDestination
    if (Test-Path -LiteralPath $destination) {
        throw "Icon already exists: $destination. Use an explicitly versioned destination for new artwork."
    }
    $sourceImage = [System.Drawing.Image]::FromFile($sourcePath)
    $icon = $null
    $graphics = $null
    try {
        if ($sourceImage.Width -ne $sourceImage.Height) {
            throw "Expected a square generated icon: $sourcePath"
        }
        # Only package the supplied artwork at UI resolution; no composition,
        # palette, background, or semantic changes. Preserve transparent alpha.
        $icon = [System.Drawing.Bitmap]::new(128, 128,
            [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $graphics = [System.Drawing.Graphics]::FromImage($icon)
        $graphics.CompositingMode = [System.Drawing.Drawing2D.CompositingMode]::SourceCopy
        $graphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
        $graphics.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
        $graphics.DrawImage($sourceImage, [System.Drawing.Rectangle]::new(0, 0, 128, 128),
            0, 0, $sourceImage.Width, $sourceImage.Height, [System.Drawing.GraphicsUnit]::Pixel)
        New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
        $icon.Save($destination, [System.Drawing.Imaging.ImageFormat]::Png)
        Get-Item -LiteralPath $destination | Select-Object FullName, Length
    } finally {
        if ($null -ne $graphics) { $graphics.Dispose() }
        if ($null -ne $icon) { $icon.Dispose() }
        $sourceImage.Dispose()
    }
}

Export-ModIcon $ShieldSource 'src/main/resources/assets/shield-helper/icon.png'
Export-ModIcon $LiteSource 'stun-lite/src/main/resources/assets/stun-lite/icon.png'
