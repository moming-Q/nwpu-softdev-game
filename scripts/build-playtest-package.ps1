<#
.SYNOPSIS
    一键构建《地穹之上》Windows 64 位外部纯游玩试玩测试版（免装 Java + jlink 精简运行时瘦身 + 自动生成中文说明与 ZIP 压缩包）
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/build-playtest-package.ps1
#>
param(
    [string]$AppName = "AboveTheDome-Playtest",
    [string]$Version = "0.7.0",
    [string]$JdkBin = "",
    [switch]$SkipMaven
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $ProjectRoot

try {
    if (-not $SkipMaven) {
        $buildStartTime = Get-Date
        Write-Host "[1/6] 正在彻底清理旧 JAR 与暂存目录..." -ForegroundColor Cyan
        $targetDir = Join-Path $ProjectRoot "target"
        if (Test-Path $targetDir) {
            Get-ChildItem -Path $targetDir -Filter "*.jar" -ErrorAction SilentlyContinue | Remove-Item -Force
        }
        foreach ($staleRel in @(
            "target\jpackage-playtest-input",
            "target\jpackage-playtest-runtime",
            "target\dist-playtest",
            "target\release-stage"
        )) {
            $stalePath = Join-Path $ProjectRoot $staleRel
            if (Test-Path $stalePath) {
                Remove-Item -Recurse -Force $stalePath
            }
        }

        Write-Host "      正在编译并打包全新 Fat JAR (mvn -DskipTests clean package)..." -ForegroundColor Cyan
        mvn -DskipTests clean package
        if ($LASTEXITCODE -ne 0) { throw "Maven 打包失败" }
        $depReduced = Join-Path $ProjectRoot "dependency-reduced-pom.xml"
        if (Test-Path $depReduced) {
            Remove-Item -Force $depReduced
        }

        $fatJarCheck = Join-Path $ProjectRoot "target\above-the-dome-all.jar"
        if (-not (Test-Path $fatJarCheck)) { throw "Maven 构建后未生成 Fat JAR：$fatJarCheck" }
        if ((Get-Item $fatJarCheck).LastWriteTime -lt $buildStartTime.AddSeconds(-2)) {
            throw "检测到陈旧 Fat JAR（时间戳早于本次构建）：$fatJarCheck"
        }
    } else {
        Write-Host "[1/6] 已跳过 Maven 编译，复用现有 target\above-the-dome-all.jar..." -ForegroundColor Yellow
    }

    $fatJar = Join-Path $ProjectRoot "target\above-the-dome-all.jar"
    if (-not (Test-Path $fatJar)) { throw "未找到 Fat JAR：$fatJar" }

    # 抽检 Fat JAR 内必须包含全部 11 张 Flow UI 资源贴图
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $requiredUiEntries = @(
        "assets/ui/title_logo_above_the_dome.png",
        "assets/ui/augment_modal_frame.png",
        "assets/ui/augment_card_frame.png",
        "assets/ui/badge_augment_melee.png",
        "assets/ui/badge_augment_mobility.png",
        "assets/ui/badge_augment_strategy.png",
        "assets/ui/btn_primary_plate.png",
        "assets/ui/btn_secondary_plate.png",
        "assets/ui/result_banner_win.png",
        "assets/ui/result_banner_loss.png",
        "assets/ui/ornate_divider.png"
    )
    $jarZip = [System.IO.Compression.ZipFile]::OpenRead($fatJar)
    try {
        $entryNames = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
        foreach ($entry in $jarZip.Entries) {
            [void]$entryNames.Add($entry.FullName)
        }
        $missingUi = @($requiredUiEntries | Where-Object { -not $entryNames.Contains($_) })
        if ($missingUi.Count -gt 0) {
            throw ("Fat JAR 缺少 Flow UI 资源: " + ($missingUi -join ", "))
        }
        Write-Host "      已核验 Fat JAR 内含全部 11 项 Flow UI 资源贴图。" -ForegroundColor Gray
    } finally {
        $jarZip.Dispose()
    }

    # 定位 JDK bin 目录（含 jdeps / jlink / jpackage）
    $resolvedJdkBin = $null
    if ($JdkBin -and (Test-Path (Join-Path $JdkBin "jpackage.exe"))) {
        $resolvedJdkBin = $JdkBin
    } elseif ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\jpackage.exe"))) {
        $resolvedJdkBin = Join-Path $env:JAVA_HOME "bin"
    } elseif (Get-Command jpackage -ErrorAction SilentlyContinue) {
        $resolvedJdkBin = Split-Path -Parent (Get-Command jpackage).Source
    } elseif (Test-Path "D:\Java\jdk-21.0.11\bin\jpackage.exe") {
        $resolvedJdkBin = "D:\Java\jdk-21.0.11\bin"
    } else {
        throw "未找到 jpackage.exe，请设置 JAVA_HOME 或通过 -JdkBin 指定 JDK 21+ bin 目录。"
    }

    $jdepsExe    = Join-Path $resolvedJdkBin "jdeps.exe"
    $jlinkExe    = Join-Path $resolvedJdkBin "jlink.exe"
    $jpackageExe = Join-Path $resolvedJdkBin "jpackage.exe"

    # [2/6] 使用 jdeps 探测依赖并与安全模块集合并，构造 jlink 精简运行时
    Write-Host "[2/6] 正在通过 jdeps + jlink 构建精简运行时（瘦身压缩便于微信/QQ 传输）..." -ForegroundColor Cyan
    $safeModules = @(
        "java.base",
        "java.desktop",
        "java.logging",
        "java.management",
        "java.naming",
        "java.prefs",
        "java.scripting",
        "java.sql",
        "java.xml",
        "jdk.charsets",
        "jdk.crypto.ec",
        "jdk.jfr",
        "jdk.unsupported",
        "jdk.zipfs"
    )

    $moduleSet = New-Object 'System.Collections.Generic.SortedSet[string]'
    foreach ($m in $safeModules) { [void]$moduleSet.Add($m) }

    if (Test-Path $jdepsExe) {
        $jdepsOut = & $jdepsExe --ignore-missing-deps --print-module-deps --multi-release 21 $fatJar 2>$null
        if ($LASTEXITCODE -eq 0 -and $jdepsOut) {
            foreach ($line in $jdepsOut) {
                foreach ($token in ($line -split ",")) {
                    $mod = $token.Trim()
                    if ($mod -and ($mod -match "^(java|jdk)\.[a-z0-9_.]+$")) {
                        [void]$moduleSet.Add($mod)
                    }
                }
            }
        }
    }
    $modulesCsv = ($moduleSet -join ",")
    Write-Host "      精简运行时模块集: $modulesCsv" -ForegroundColor Gray

    $runtimeDir = Join-Path $ProjectRoot "target\jpackage-playtest-runtime"
    if (Test-Path $runtimeDir) { Remove-Item -Recurse -Force $runtimeDir }

    & $jlinkExe `
        --add-modules $modulesCsv `
        --strip-debug `
        --no-header-files `
        --no-man-pages `
        --compress=zip-6 `
        --output $runtimeDir
    if ($LASTEXITCODE -ne 0) { throw "jlink 构建精简运行时失败" }

    # [3/6] 准备 jpackage 输入目录并构建免安装 app-image
    $stageDir = Join-Path $ProjectRoot "target\jpackage-playtest-input"
    $outDir   = Join-Path $ProjectRoot "target\dist-playtest"
    if (Test-Path $stageDir) { Remove-Item -Recurse -Force $stageDir }
    if (Test-Path $outDir)   { Remove-Item -Recurse -Force $outDir }
    New-Item -ItemType Directory -Force -Path $stageDir, $outDir | Out-Null
    Copy-Item $fatJar $stageDir
    $stagedJars = @(Get-ChildItem -Path $stageDir -Filter "*.jar" -File)
    if ($stagedJars.Count -ne 1 -or $stagedJars[0].Name -ne "above-the-dome-all.jar") {
        throw "jpackage 输入目录 JAR 异常（应仅含 1 个 above-the-dome-all.jar，实际为 $($stagedJars.Count) 个）"
    }

    Write-Host "[3/6] 正在调用 jpackage 构建免安装试玩版 app-image..." -ForegroundColor Cyan
    $jpackageArgs = @(
        "--type", "app-image",
        "--name", $AppName,
        "--app-version", $Version,
        "--input", $stageDir,
        "--main-jar", "above-the-dome-all.jar",
        "--main-class", "com.nwpu.dome.Launcher",
        "--dest", $outDir,
        "--runtime-image", $runtimeDir,
        "--java-options", "-Dfile.encoding=UTF-8",
        "--java-options", "-Ddome.playtest=true"
    )
    $iconPath = Join-Path $ProjectRoot "src\main\resources\assets\ui\app_icon.ico"
    if (Test-Path $iconPath) {
        Write-Host "      已加载应用图标: $iconPath" -ForegroundColor Gray
        $jpackageArgs += @("--icon", $iconPath)
    }
    & $jpackageExe @jpackageArgs
    if ($LASTEXITCODE -ne 0) { throw "jpackage 构建试玩版失败" }

    $appDir = Join-Path $outDir $AppName
    $exePath = Join-Path $appDir "$AppName.exe"
    if (-not (Test-Path $exePath)) { throw "未生成预期可执行文件: $exePath" }

    # [4/6] 写入 UTF-8 with BOM 的中文试玩说明与反馈指南（Windows 记事本打开零乱码）
    Write-Host "[4/6] 正在写入《先读我-试玩说明与反馈指南.txt》(UTF-8 with BOM)..." -ForegroundColor Cyan
    $readmeLines = @(
        "================================================================",
        "        《地穹之上 Above the Dome》外部试玩测试版 v$Version",
        "================================================================",
        "",
        "感谢帮忙试玩这款双层非对称动作策略独立游戏！",
        "【首次试玩强烈推荐】进入主菜单后，先花 60 秒打一遍「0-0 新手战术演练（推荐首玩 · 60s）」！",
        "演练场共 6 步实操打卡（移动/跳跃 -> 连斩/冲刺/剑气 -> 弹反 3x -> 放牌/附魔 -> 合成/Tab冻结 -> 破绽/共鸣大招），",
        "打完直接一键进 1-1 指挥官模式，上手丝滑不迷路（右上角随时可点「跳过教学」）。",
        "",
        "v0.7.0 终极视听合体版已实装：0-0 互动新手教学关、16 张进化哥特塔罗卡面、6 帧丝滑人物/怪物动画、",
        "Boss 巨剑砸地帧、4 帧火山烈焰火柱、5 首 Lyria 4 原创配乐与 14 条写实音效，",
        "并修复了中文输入法吞键、弹反视觉提示与界面柔和淡入过渡！",
        "本测试版已内置完整精简 Java 运行时，开箱即用，无需额外安装任何环境。",
        "",
        "----------------------------------------------------------------",
        "一、如何启动（Windows 10 / 11 64 位，免装 Java）",
        "----------------------------------------------------------------",
        "1. 请先将压缩包完整解压到任意本地文件夹（不要在压缩软件预览窗口内直接双击）。",
        "2. 进入解压后的文件夹，直接双击  AboveTheDome-Playtest.exe  即可开玩！",
        "3. 【重要】如果 Windows 弹出蓝色 SmartScreen 提示「Windows 已保护你的电脑」：",
        "   这只是因为独立测试版未购买商业代码签名证书。点击弹窗中的",
        "   「更多信息」 -> 「仍要运行」 即可安全启动游戏。",
        "4. 【输入法建议】游玩时建议切换为英文输入法（v0.7.0 已针对 Windows 中文输入法",
        "   加入防吞键回退与焦点加固，若曾遇到按 [C]/[E]/[H] 无反应，本版已全面解决！）。",
        "5. 首次打开主菜单后，建议先花 60 秒通关「0-0 新手战术演练（推荐首玩 · 60s）」，",
        "   也可以去「落灰原博物志」试玩技能特效与 Boss 处决演出，再点击「踏入落灰原」体验全部 3 关！",
        "",
        "----------------------------------------------------------------",
        "二、1 分钟上手键位速查",
        "----------------------------------------------------------------",
        "【推荐入门模式】",
        "  - 指挥官模式（选关页默认推荐）：",
        "    右手鼠标全权指挥高台「拓荒者 07」打牌/合成/附魔，地面先锋「阿锈」由智能 AI",
        "    自动走砍、躲弹与弹反，上手极快、爽感十足（战局内随时按 [V] 开关 AI 接管）。",
        "  - 双层同控 / 同机双人模式：",
        "    左手键盘操作地面「阿锈」近战格斗 + 右手鼠标操作高台「07」施放与合成战术牌。",
        "",
        "【右手鼠标 · 上层指挥 07】",
        "  - 滚轮 / [1–6]      : 切换当前选中的战术手牌",
        "  - 左键按住战场 / 拖牌 : 瞄准范围圈并松手放牌（拖到同名同级牌上可直接合成升级！）",
        "  - 右键单击战场      : 零拖拽直接把当前手牌「附魔」给阿锈，武器变身（烈焰/吸血/音波/长枪）",
        "  - [Q] 抽牌          : 消耗蓝尘抽新牌",
        "  - [F] / 鼠标中键    : 一键智能合成同名同级牌（L1 -> L2 -> L3 二选一真名进化！）",
        "  - [X] 抑制剂        : 紧急降低灰纹温度，防止灰纹满 100 暴走锁牌",
        "  - [R] 共鸣大招      : 满 3 点共鸣 + 20 蓝尘，释放全屏清弹 + P5 半身特写大招！",
        "  - [T] 声波打断      : 1-3 Boss 潮喉蓄力重砸时按下强行打断并震碎圆弹（12s 冷却）",
        "",
        "【左手键盘 · 地面先锋 阿锈】",
        "  - [A / D] 或 [←/→]  : 左右走位",
        "  - [W / ↑]           : 跳跃 / 二段跳（躲避闪蛾尖弹与潮喉贴地冲击波！）",
        "  - [Space] 按住 / [J]: 三段高频连斩（Space 为连斩键，跳跃请按 W 或 ↑）",
        "  - [Shift / K]       : 冲刺 / 极限闪避（极闪返还 +10 蓝尘 + 下击必破绽！）",
        "  - [E / U]           : 电弧剑气（穿透切碎圆弹，每切 1 颗爆 +3 蓝尘）",
        "  - [C / I]           : 铁壁弹反（开启金色 115px 弹反盾，弹出「弹反 3x!」反弹圆弹并震晕近战）",
        "  - [G]               : 阿锈倒地复苏耗尽时，消耗 35 蓝尘紧急拉起",
        "",
        "【随时可用的体验热键】",
        "  - [Tab] : 0.0x 战术冻结暂停（从容看牌、合成 2->3 满级分支、规划附魔）",
        "  - [H]   : 随时呼出/关闭 3 页图文《战术百科与操作指南》（自动冻结时间）",
        "  - [P]   : 常规暂停 / 继续",
        "  - [F1]  : 一键开启/关闭【闪黑冲击帧与 Boss 处决高反差演出】（光敏玩家可随时关闭）",
        "  - [Esc] : 取消暂停 / 返回主菜单",
        "",
        "----------------------------------------------------------------",
        "三、欢迎发给作者的 6 个试玩反馈维度（直接复制回复即可！）",
        "----------------------------------------------------------------",
        "1. 上手难度：第一次进 1-1 是否一眼看懂该做什么？引导够不够清晰？",
        "2. 键鼠手感：左键放牌、右键附魔、Tab 冻结、Space 连斩与 W 跳跃顺不顺手？中英文输入法下 C/E/H 是否全部灵敏？",
        "3. 视听体验：16 张进化卡面、2→3 分支弹窗卡面、6 帧动作、5 首配乐切歌与 14 条写实音效体验如何？",
        "4. 三关难度与 Boss 压迫感：1-1 / 1-2 / 1-3 的节奏太简单还是太难？潮喉 Boss 砸地与斩断处决爽不爽？",
        "5. UI 与清晰度：血条、蓝尘、灰纹温度、手牌文字、界面淡入过渡与博物志排版是否清晰无遮挡？",
        "6. 性能与 Bug：有没有遇到掉帧卡顿、音频杂音、画面异常、卡死或闪退？（如有请顺手截个图发我！）",
        "",
        "再次感谢你花时间试玩与提意见！祝在落灰原玩得开心！"
    )
    $readmeText = ($readmeLines -join "`r`n") + "`r`n"
    $readmePath = Join-Path $appDir "先读我-试玩说明与反馈指南.txt"
    $utf8Bom = New-Object System.Text.UTF8Encoding($true)
    [System.IO.File]::WriteAllText($readmePath, $readmeText, $utf8Bom)

    # [5/6] 组装干净顶层文件夹并输出 release\地穹之上-试玩测试版-v0.6.5-Win64.zip
    $releaseRootName = "地穹之上-试玩测试版-v$Version"
    $zipName         = "地穹之上-试玩测试版-v$Version-Win64.zip"
    $zipStageParent  = Join-Path $ProjectRoot "target\release-stage"
    $zipStageFolder  = Join-Path $zipStageParent $releaseRootName
    $releaseDir      = Join-Path $ProjectRoot "release"
    $zipOutputPath   = Join-Path $releaseDir $zipName

    Write-Host "[5/6] 正在整理发布目录并压缩为 $zipName..." -ForegroundColor Cyan
    if (Test-Path $zipStageParent) { Remove-Item -Recurse -Force $zipStageParent }
    New-Item -ItemType Directory -Force -Path $zipStageFolder, $releaseDir | Out-Null
    Copy-Item -Path (Join-Path $appDir "*") -Destination $zipStageFolder -Recurse -Force

    if (Test-Path $zipOutputPath) { Remove-Item -Force $zipOutputPath }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::CreateFromDirectory(
        $zipStageFolder,
        $zipOutputPath,
        [System.IO.Compression.CompressionLevel]::Optimal,
        $true,
        [System.Text.Encoding]::UTF8
    )

    # [6/6] 输出精确体积与目录摘要
    $uncompressedBytes = (Get-ChildItem -Path $zipStageFolder -Recurse -File | Measure-Object -Property Length -Sum).Sum
    $zipBytes          = (Get-Item $zipOutputPath).Length
    $uncompressedMB    = [math]::Round($uncompressedBytes / 1MB, 2)
    $zipMB             = [math]::Round($zipBytes / 1MB, 2)

    Write-Host "[6/6] 试玩版打包完成！" -ForegroundColor Green
    Write-Host "      免安装目录: $appDir" -ForegroundColor Gray
    Write-Host "      分发压缩包: $zipOutputPath" -ForegroundColor Green
    Write-Host "      解压后体积: $uncompressedMB MB  |  ZIP 体积: $zipMB MB" -ForegroundColor Yellow
} finally {
    Pop-Location
}
