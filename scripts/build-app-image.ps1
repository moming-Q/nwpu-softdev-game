<#
.SYNOPSIS
    一键使用 jpackage --type app-image 构建《地穹之上》免安装 Windows 运行目录（无需 WiX）
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/build-app-image.ps1
#>
param(
    [string]$AppName = "AboveTheDome",
    [string]$Version = "0.7.0",
    [string]$JdkBin = ""
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $ProjectRoot

try {
    Write-Host "[1/3] 正在编译并打包 Fat JAR..." -ForegroundColor Cyan
    mvn -DskipTests clean package
    if ($LASTEXITCODE -ne 0) { throw "Maven 打包失败" }

    $jpackageExe = $null
    if ($JdkBin -and (Test-Path (Join-Path $JdkBin "jpackage.exe"))) {
        $jpackageExe = Join-Path $JdkBin "jpackage.exe"
    } elseif ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\jpackage.exe"))) {
        $jpackageExe = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
    } elseif (Get-Command jpackage -ErrorAction SilentlyContinue) {
        $jpackageExe = (Get-Command jpackage).Source
    } elseif (Test-Path "D:\Java\jdk-21.0.11\bin\jpackage.exe") {
        $jpackageExe = "D:\Java\jdk-21.0.11\bin\jpackage.exe"
    } else {
        throw "未找到 jpackage.exe，请设置 JAVA_HOME 或通过 -JdkBin 指定 JDK bin 目录。"
    }

    $stageDir = Join-Path $ProjectRoot "target\jpackage-input"
    $outDir   = Join-Path $ProjectRoot "target\dist"
    if (Test-Path $stageDir) { Remove-Item -Recurse -Force $stageDir }
    if (Test-Path $outDir)   { Remove-Item -Recurse -Force $outDir }
    New-Item -ItemType Directory -Force -Path $stageDir, $outDir | Out-Null

    $fatJar = Join-Path $ProjectRoot "target\above-the-dome-all.jar"
    if (-not (Test-Path $fatJar)) { throw "未找到打包产物：$fatJar" }
    Copy-Item $fatJar $stageDir

    Write-Host "[2/3] 正在调用 $jpackageExe 生成免安装 app-image..." -ForegroundColor Cyan
    $jpackageArgs = @(
        "--type", "app-image",
        "--name", $AppName,
        "--app-version", $Version,
        "--input", $stageDir,
        "--main-jar", "above-the-dome-all.jar",
        "--main-class", "com.nwpu.dome.Launcher",
        "--dest", $outDir,
        "--java-options", "-Dfile.encoding=UTF-8"
    )
    $iconPath = Join-Path $ProjectRoot "src\main\resources\assets\ui\app_icon.ico"
    if (Test-Path $iconPath) {
        Write-Host "      已检测到自定义图标：$iconPath" -ForegroundColor Gray
        $jpackageArgs += @("--icon", $iconPath)
    }
    & $jpackageExe @jpackageArgs

    if ($LASTEXITCODE -ne 0) { throw "jpackage 执行失败" }

    Write-Host "[3/3] 打包完成！免安装目录位于：$(Join-Path $outDir $AppName)" -ForegroundColor Green
    Write-Host "请将整个目录拷到无 JDK 的电脑上双击 $AppName.exe 验证运行。" -ForegroundColor Yellow
} finally {
    Pop-Location
}
