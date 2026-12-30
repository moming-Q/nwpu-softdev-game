# 组员 Git 提交说明书（新手极简版 · 《地穹之上》）

> **适用对象**：零 Git 基础的团队成员，用于**以本人真实账号和 `@gitlab.com` 专属邮箱**提交自己负责的代码、单元测试修复、仿真脚本或交付文档。  
> **核心原则**：**每人只配自己真实姓名和平台邮箱、每人只推自己的分支、由组长 `--no-ff` 保原作者合入**（严禁直接推主干 `main`/`master`、严禁 Squash 合并、严禁使用他人邮箱或改写历史）。

---

## 一、前置准备（只需做一次）

1. **确认已安装 Git**：在 PowerShell 或 Git Bash 输入 `git --version`，有版本号输出即可（若无，下载安装 Git for Windows，一路默认下一步）。
2. **查清自己的智云数科平台专属邮箱**（平台「代码贡献」严格按提交里的 `user.email` 统计个人行数，用 QQ 邮箱会显示为 0）：

| 成员 | 模块 | `user.name` | `user.email` | 推荐分支名 |
| :--- | :---: | :--- | :--- | :--- |
| **亓晟泽**（组长） | M1 | `亓晟泽` | `88557310@gitlab.com` | `main`（合入与发版） |
| **张博文** | M2 | `张博文` | `58157752@gitlab.com` | `feat/m2-strategy` 或 `docs/zbw` |
| **王雨柔** | M3 | `王雨柔` | `86036361@gitlab.com` | `feat/m3-combat` 或 `docs/wyr` |
| **宣思羽** | M4 | `宣思羽` | `03767168@gitlab.com` | `feat/m4-system` 或 `docs/xsy` |
| **第 5 位成员** | — | 填本人真实姓名 | 登录智云平台 → 右上角 **「Git 设置」** 查看本人的 `@gitlab.com` 邮箱 | `docs/本人姓名拼音` |

3. **准备两个仓库地址**：
   - **GitHub 主协作仓（推荐日常开发推送）**：`https://github.com/moming-Q/nwpu-softdev-game.git`（默认分支 `main`）
   - **智云数科 GitLab 仓（计分与代码质量检查）**：`https://gitlab.omniedu.com/root/Me2NPl3r8La6d.git`（默认分支 `master`）

---

## 二、首次拉取仓库 + 配置本人身份（复制 3 条命令）

> 在准备放代码的文件夹（建议全英文或无空格路径，避免部分工具报错）右键打开 **PowerShell** 或 **Git Bash**：

```powershell
# 1. 克隆 GitHub 主仓库（如果本地已有仓库，跳过此步，直接进目录执行 git pull origin main）
git clone https://github.com/moming-Q/nwpu-softdev-game.git
cd nwpu-softdev-game

# 2. 只在当前项目目录配置本人身份（不要加 --global，避免影响你别的项目）
#    把下面引号里的内容换成你自己的真实姓名和平台 @gitlab.com 邮箱！
git config user.name "你的真实姓名"
git config user.email "你的平台专属邮箱@gitlab.com"

# 3. 核对是否配置成功（检查 user.name 和 user.email 完全正确）
git config --list --local
```

---

## 三、标准提交 5 步流（每次改动都照抄这一套）

### 第 1 步：拉最新代码 & 切到自己的分支
```powershell
git checkout main
git pull origin main

# 首次创建并切换到你的个人分支（以后已有分支直接 git checkout 你的分支名）
git checkout -b 你的分支名
```
> 示例：张博文用 `feat/m2-strategy`，王雨柔用 `feat/m3-combat`，宣思羽用 `feat/m4-system`，纯交文档可用 `docs/本人拼音`。

### 第 2 步：放入/修改你自己负责的文件
- **改代码时严格守住项目红线**：
  - 严禁修改冻结契约包 `src/main/java/com/nwpu/dome/api/*`；
  - 严禁出现空 `catch (...) {}`、硬编码明文密码；
  - 严禁在 Java 中使用 `BlendMode.ADD` / `BlendMode.SCREEN` / `.setEffect(...)` / `ColorAdjust` 或在 CSS 中写 `-fx-effect`；
  - 所有 JDBC 与文件流必须使用 `try-with-resources` 自动关闭。
- **改的是文档/表格/PPT**：直接把你写好的终稿放到对应目录（如 `deliverables/平台阶段附件/` 或 `docs/`）。

### 第 3 步：本地验证 + 检查没混进垃圾文件
```powershell
# 如果改了 Java / SQL / CSS 代码，必须先跑一遍单元测试确认全绿（纯改文档可跳过）
mvn test

# 查看即将变动的文件列表（确认没有 target/、*.zip、~$*.docx 等临时文件！）
git status
```

### 第 4 步：精准添加文件 & 提交（不要盲目 `git add .`）
```powershell
# 只添加你这次真正改动的文件或目录（下面路径按实际情况替换）
git add src/main/java/com/nwpu/dome/你的包/ src/test/java/com/nwpu/dome/你的包/

# 写清提交说明：feat(新增) / fix(修复) / test(测试) / docs(文档)
git commit -m "feat(模块名): 用一句话说明本次实际做了什么"
```
> 提交信息示例：
> - `test(m2): 补充抽卡保底边界与纯策略模式单元测试`
> - `docs(m4): 更新用户操作手册V2.0并嵌入8张终版实机截图`
> - `fix(m3): 修复高波次精英怪波间结算边界判断`

### 第 5 步：推送你的个人分支 & 通知组长合入
```powershell
# 推送到 GitHub 自己的分支（首次带 -u，以后直接 git push）
git push -u origin 你的分支名
```
推完后在群里发一句：**“我的分支 `<分支名>` 已推送，最新改动是 `<一句话说明>`，请组长 `--no-ff` 保原作者合入。”**  
（组长合入时会保留你的真实 `user.name` 和 `@gitlab.com` 邮箱，并同步至智云数科 `omniedu/master`。）

---

## 四、进阶可选：直接向智云数科 GitLab 推送个人分支

如果某位同学需要**自己直接把个人分支推到智云数科 GitLab**（请先确保已从 GitHub `main` 同步最新代码，**绝不要强推 `master`**）：

```powershell
# 1. 添加智云远端（只需执行一次）
git remote add omniedu https://gitlab.omniedu.com/root/Me2NPl3r8La6d.git

# 2. 推送本人个人分支到智云平台
#    弹窗请求认证时：用户名填你的智云数字账号（邮箱 @ 前面的数字），密码见平台右上角「Git 设置」
git push -u omniedu 你的分支名
```

> **提醒**：不要从 `omniedu/master` 新建分支开发，以免与 GitHub `origin/main` 历史分叉；统一以 GitHub `origin/main` 为基线创建个人分支。

---

## 五、新手最常见 5 个报错一键排查

| 报错现象 | 原因 | 解决方法 |
| :--- | :--- | :--- |
| `git push` 弹认证框失败 / 提示密码错误 | GitHub 已不支持账号密码；智云要用平台专属 Git 密码 | **GitHub** 需使用个人 Access Token (PAT) 或 Git Credential Manager 网页登录；**智云数科** 账号填邮箱前缀数字、密码去平台右上角「Git 设置」查看/复制。 |
| `SSL/TLS connection failed` 或 `408 timeout` | 本地代理或 TLS 后端冲突 / 单次推送文件太大 | 切换 TLS 后端或加大缓冲重试：<br>`git -c http.postBuffer=524288000 push -u origin 你的分支名`<br>或换用：`git -c http.sslBackend=schannel push -u origin 你的分支名` |
| `git pull` 提示 `Your local changes would be overwritten` | 本地有未提交修改和远端冲突 | 先保存自己的修改再拉取：<br>`git stash` → `git pull origin main` → `git stash pop` |
| `git status` 里冒出一堆 `target/`、`~$xxx.docx` 或大 `.zip` | 误放临时文件或 Office 锁文件 | 切勿 `git add .`！先关闭 Word/Excel，再用 `git add <具体文件>` 只添加你要提交的文件。 |
| 智云平台「代码贡献」显示提交为 `0` | 本地 `user.email` 写成了 QQ/GitHub 邮箱 | 立即在本仓库执行 `git config user.email "你的数字@gitlab.com"` 并用 `git config --list --local` 确认；后续新提交即正常计入（已推历史勿强改）。 |
