param(
    [string]$InputDir = (Join-Path (Split-Path $PSScriptRoot -Parent) "assets_raw\v074_flow_in"),
    [string]$OutputDir = (Join-Path (Split-Path $PSScriptRoot -Parent) "assets_raw\v074_flow_out")
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

if (-not (Test-Path -LiteralPath $InputDir)) {
    New-Item -ItemType Directory -Path $InputDir -Force | Out-Null
}
if (-not (Test-Path -LiteralPath $OutputDir)) {
    New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
}

$files = Get-ChildItem -LiteralPath $InputDir -File | Where-Object {
    $_.Extension -match '^\.(png|jpg|jpeg)$'
} | Sort-Object Name

if ($files.Count -eq 0) {
    Write-Output "READY: Input directory is empty -> $InputDir"
    Write-Output "OUTPUT: $OutputDir"
    exit 0
}

$pureBlack = [System.Drawing.Color]::FromArgb(255, 0, 0, 0)
$processed = 0

foreach ($file in $files) {
    $src = $null
    $canvas = $null
    $g = $null
    $attrs = $null
    try {
        $src = [System.Drawing.Image]::FromFile($file.FullName)
        $srcW = [double]$src.Width
        $srcH = [double]$src.Height

        if ($srcH -gt $srcW) {
            # Portrait (e.g. 2:3 card landing pulse) -> 9:16 (1080x1920), centered at 58% canvas width
            $canvasW = 1080
            $canvasH = 1920
            $targetW = $canvasW * 0.58
            $targetH = $targetW * ($srcH / $srcW)
            $maxH = $canvasH * 0.90
            if ($targetH -gt $maxH) {
                $targetH = $maxH
                $targetW = $targetH * ($srcW / $srcH)
            }
            $outName = "$($file.BaseName)_9x16.png"
        } else {
            # Square or landscape (e.g. 1:1 slashes, ash dissolve, 16:9 ult keyframes) -> 16:9 (1920x1080), centered at 52% canvas height
            $canvasW = 1920
            $canvasH = 1080
            $targetH = $canvasH * 0.52
            $targetW = $targetH * ($srcW / $srcH)
            $maxW = $canvasW * 0.88
            if ($targetW -gt $maxW) {
                $targetW = $maxW
                $targetH = $targetW * ($srcH / $srcW)
            }
            $outName = "$($file.BaseName)_16x9.png"
        }

        $drawW = [int][Math]::Round($targetW)
        $drawH = [int][Math]::Round($targetH)
        $drawX = [int][Math]::Round(($canvasW - $drawW) * 0.5)
        $drawY = [int][Math]::Round(($canvasH - $drawH) * 0.5)

        $canvas = New-Object System.Drawing.Bitmap($canvasW, $canvasH, [System.Drawing.Imaging.PixelFormat]::Format24bppRgb)
        $g = [System.Drawing.Graphics]::FromImage($canvas)
        $g.Clear($pureBlack)
        $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
        $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
        $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality

        $attrs = New-Object System.Drawing.Imaging.ImageAttributes
        $attrs.SetWrapMode([System.Drawing.Drawing2D.WrapMode]::TileFlipXY)

        $destRect = New-Object System.Drawing.Rectangle($drawX, $drawY, $drawW, $drawH)
        $g.DrawImage($src, $destRect, 0, 0, $src.Width, $src.Height, [System.Drawing.GraphicsUnit]::Pixel, $attrs)

        $outPath = Join-Path $OutputDir $outName
        $canvas.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
        Write-Output "OK: $($file.Name) ($($src.Width)x$($src.Height)) -> $outName (${canvasW}x${canvasH}, placed ${drawW}x${drawH} at ${drawX},${drawY})"
        $processed++
    } finally {
        if ($null -ne $attrs) { $attrs.Dispose() }
        if ($null -ne $g) { $g.Dispose() }
        if ($null -ne $canvas) { $canvas.Dispose() }
        if ($null -ne $src) { $src.Dispose() }
    }
}

Write-Output "DONE: Processed $processed image(s) -> $OutputDir"
