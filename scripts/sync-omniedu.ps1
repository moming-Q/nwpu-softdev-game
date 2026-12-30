<#
.SYNOPSIS
    将本地 main 安全同步到智云数科 GitLab (omniedu/master)，
    自动把早期旧邮箱 (2935380622@qq.com) 映射为平台专属邮箱 (88557310@gitlab.com)，
    同时完整保留张博文/王雨柔/宣思羽各自的 @gitlab.com 原作者记录，且绝不改写 GitHub main 历史！
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/sync-omniedu.ps1
#>
$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $ProjectRoot

$origBranch = (git rev-parse --abbrev-ref HEAD).Trim()
if ($origBranch -ne "main") {
    throw "请先切换到 main 分支再执行同步（当前分支：$origBranch）"
}
$dirty = git status --porcelain
if ($dirty) {
    throw "工作区有未提交修改，请先 git commit 后再同步智云数科仓库。"
}

function Invoke-GitWithTlsFallback {
    param([string[]]$GitArgs, [string]$StepName)
    & git @GitArgs
    if ($LASTEXITCODE -ne 0) {
        Write-Host "      默认 TLS 连接失败，切换 Windows 原生 schannel 重试 $StepName ..." -ForegroundColor Yellow
        & git -c http.sslBackend=schannel @GitArgs
        if ($LASTEXITCODE -ne 0) {
            throw "$StepName 失败（退出码 $LASTEXITCODE），请检查网络或平台凭据后重试。"
        }
    }
}

try {
    Write-Host "[1/4] 正在准备独立同步分支 omniedu-sync（不动 main 与 GitHub 历史）..." -ForegroundColor Cyan
    git checkout -B omniedu-sync main
    if ($LASTEXITCODE -ne 0) { throw "切换同步分支失败" }

    Write-Host "[2/4] 正在将历史提交中的旧 QQ 邮箱统一映射为 亓晟泽 <88557310@gitlab.com>..." -ForegroundColor Cyan
    $env:FILTER_BRANCH_SQUELCH_WARNING = "1"
    git filter-branch -f --env-filter '
if [ "$GIT_AUTHOR_EMAIL" = "2935380622@qq.com" ]; then
    export GIT_AUTHOR_NAME="亓晟泽"
    export GIT_AUTHOR_EMAIL="88557310@gitlab.com"
fi
if [ "$GIT_COMMITTER_EMAIL" = "2935380622@qq.com" ]; then
    export GIT_COMMITTER_NAME="亓晟泽"
    export GIT_COMMITTER_EMAIL="88557310@gitlab.com"
fi
' -- HEAD
    if ($LASTEXITCODE -ne 0) { throw "邮箱映射重写失败" }

    Write-Host "[3/4] 正在拉取智云数科 GitLab (omniedu/master) 并安全衔接初始提交..." -ForegroundColor Cyan
    Write-Host "      （如首次弹窗请求登录，请输入账号 88557310 与平台 git设置 中的密码）" -ForegroundColor Yellow
    Invoke-GitWithTlsFallback -GitArgs @("fetch", "omniedu", "master") -StepName "fetch omniedu/master"
    git merge omniedu/master --allow-unrelated-histories -s ours --no-edit -m "chore: 同步衔接智云数科平台初始仓库历史"
    if ($LASTEXITCODE -ne 0) { throw "衔接智云数科初始历史失败" }

    Write-Host "[4/4] 正在推送到智云数科 GitLab (omniedu master)..." -ForegroundColor Cyan
    Invoke-GitWithTlsFallback -GitArgs @("push", "omniedu", "omniedu-sync:master") -StepName "push omniedu/master"

    Write-Host "`n同步成功！现在可以刷新智云平台「代码贡献」查看个人行数，并点击「代码质量 -> 立即检查」。" -ForegroundColor Green
} finally {
    git checkout main | Out-Null
    Pop-Location
}
