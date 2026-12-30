# 地穹之上 (Above the Dome)

> **西北工业大学软件学院《软件开发能力基础实验》4 人课程项目（2025 级大二）**  
> **核心定位**：基于 JavaFX 21 + SQLite 的 **双层非对称动作策略游戏**——上层「拓荒者 07」策略卡牌控场 + 下层「阿锈」横版近战清怪，叠加双 AI（规则打分策略 AI + 下层确定性辅助 AI）、无尽深渊无限挑战模式、确定性录像回放、RBAC 数据管理后台与多维统计看板。  
> **本 README 为「人机双读总控索引」**：组员可直接将本文件连同 [`docs/handoff/`](docs/handoff/) 中属于自己的交接单喂给 AI 助手，AI 即可准确找到全部参考源码、模板、旧稿、v0.7.5 最新统一口径与最终提交位置。

---

## 一、项目当前基线与最新统一口径（`v0.8.1` · 2026-12-30 权威实测）

> **✅ 已完工全绿**：截至 `2026-12-30`，**v0.7.4 / v0.7.5 全部基线 + v0.8 试玩反馈七项升级 + v0.8.1 二次修订（抽牌无 CD、Boss 持续压进防线且仅大招慢动作、Boss 阴影圆心/半径重算、水晶崩解—巨塔崩塌—双角色吐血飞天战败电影、海克斯三选一改为 1/3/5/Boss 波节奏且无尽每波保留）已全部实装并通过全量验收**，所有文档编写请直接以此口径为准（严禁沿用 12/24 旧文档的 `86 类 / 100 单测 / M3 仅 693 行 / Space 跳跃` 等过期数据！）。

### 1.1 硬性统一数据（`v0.7.5` 实测）
- **代码与资源规模**：
  - Java 主源码：**`119` 个文件 / `43,631` 行**（`src/main/java/com/nwpu/dome/`）
  - Java 测试源码：**`70` 个测试类 / `11,925` 行**（`src/test/java/com/nwpu/dome/`）
  - 样式与 SQL：`1,555` 行（CSS + SQL）
  - **代码总规模：`56,799` 行**（人均 **`14,200` 行**，远超课程“人均 8,000 行”要求）
  - 静态资源：**`131` 个文件**（16 张 2:3 哥特塔罗卡面、11 项 Flow UI 贴图、三层视差漫撕风大招 Cut-in、全角色多帧精灵表、透明 RGBA VFX 序列帧、6 首无损原创 BGM WAV、21 条写实/UI/Boss 大招 SFX WAV）
- **自动化测试**：`mvn test` → **`380 / 380` 全部通过**（`0 Failures, 0 Errors, 0 Skipped`；分布：根级集成与版本回归 **31** 类、`combat/` **20** 类、`system/` **10** 类、`strategy/` **9** 类，合计 **70 个测试类**）。
- **静态合规扫描（全零违规）**：
  `API_DIFF_EMPTY=True | BLEND_ADD=0 | BLEND_SCREEN=0 | SET_EFFECT=0 | COLOR_ADJUST=0 | FX_EFFECT_CSS=0 | EMPTY_CATCH=0 | HARDCODED_PWD=0`
- **打包产物**：
  - **v0.8.1 正式完整版免安装 EXE（可直接双击）**：`release/AboveTheDome-v0.8.1-Win64/AboveTheDome.exe`（内置 JDK25 运行时，含登录/管理后台/Charts 看板）
  - **v0.8.1 正式完整版分发 ZIP**：`release/AboveTheDome-v0.8.1-Win64.zip`（约 `219 MB`）
  - 免安装试玩版 EXE：`target/dist-playtest/AboveTheDome-Playtest/AboveTheDome-Playtest.exe`（解压目录 `223.14 MB`）
  - 试玩分发 ZIP：`release/地穹之上-试玩测试版-v0.7.4-Win64.zip`（`206.98 MB`）
  - 答辩正式完整版打包脚本：`scripts/build-app-image.ps1`（产物 `target/dist/AboveTheDome/AboveTheDome.exe`，含登录/管理后台/Charts 看板）
- **双仓地址**：
  - GitHub 主开发仓：`https://github.com/moming-Q/nwpu-softdev-game.git`（分支 `main`）
  - 智云数科计分/质量检查仓：`https://gitlab.omniedu.com/root/Me2NPl3r8La6d.git`（分支 `master`，使用 `scripts/sync-omniedu.ps1` 同步，严禁 Squash merge，严格保留全员 `@gitlab.com` 邮箱）

### 1.2 4 人分工与 `v0.7.5` 实测工作量表
| 模块 | 负责人 | 专属邮箱（智云计分） | 主代码包路径 | 实测主源码规模 | 核心职责与答辩亮点 |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **M1 内核、视听与总控** | **亓晟泽**（组长） | `88557310@gitlab.com` | `com.nwpu.dome`、`api`、`engine`、`replay`、`ui` | **52 类 / 22,601 行** | 15 个冻结契约（0 改动）、60Hz 固定步长循环、空间哈希（2000 实体减载 88.8%）、对象池（复用率 93.52%）、FNV-1a 确定性回放、三档冲击帧与 Boss 处决、三层漫撕风 Cut-in、BGM 对数 Crossfade/Ducking、0-0 教学演练、战败电影（水晶崩解/巨塔坍塌/双角色飞天）、`jpackage` 打包与双仓集成 |
| **M2 上层策略与 AI** | **张博文** | `58157752@gitlab.com` | `com.nwpu.dome.strategy` | **11 类 / 2,504 行**<br>（另含 9 个测试类、10 万抽/千局平衡仿真、纯策略模式补强） | 不放回开局抽牌、7s 定时补牌与 `[Q]` 紧急补给（**无冷却**，仅 20 尘/手牌上限）、10 抽保底、3 级二选一合成树（16 卡）、灰纹 0–100 生态双极与 `[R]` 共鸣大招（封顶 3/清零/12s CD）、规则打分 AI（`RuleBasedAiCommandSource`） |
| **M3 战场实体与动作** | **王雨柔** | `86036361@gitlab.com` | `com.nwpu.dome.combat` | **18 类 / 8,501 行**<br>（另含 20 个测试类） | 落灰原 4 怪 FSM（56/64/92/48 移速）、三阶段 Boss《潮喉》（24 移速 / 持续压进至防线 / 3.0s 可打断蓄力大招 + v0.8.1 七道剑气蔓延 / 仅大招局部慢动作）、376px 巨塔防线、阿锈三段连斩（第 3 段 6 帧重劈）/极限闪避/弹反/破绽 2x、无尽深渊程序波次、波间三选一增幅与圆/尖弹幕攻击令牌 |
| **M4 数据、后台与界面** | **宣思羽** | `03767168@gitlab.com` | `com.nwpu.dome.system` | **38 类 / 10,025 行**<br>（另含 10 个测试类） | SQLite 17 表建库、PBKDF2 认证与 DAO 层 RBAC 越权拦截、四表单事务结算与回滚、`EndlessRecordStore` 无尽纪录独立持久化、配置热更新后台与审计日志、Charts 统计看板、落灰原博物志（16 卡 Y 型树+手动拖牌合成）、全比例无黑边真全屏 `ViewportScaler` |

---

## 二、环境要求、常用命令与演示账号

- **运行环境**：**JDK 21+**（实测 `Oracle JDK 21.0.11`，兼容 JDK 25 附加 `-Pjdk25`）、**Apache Maven 3.9+**、Windows 10/11 64 位。
- **直接启动（无需安装 JDK）**：直接双击 **`release/AboveTheDome-v0.8.1-Win64/AboveTheDome.exe`**；若 Windows 弹出 SmartScreen，点“更多信息 → 仍要运行”。请保持 `app/` 与 `runtime/` 文件夹与 EXE 同目录，不要只复制 EXE。
- **常用命令（Windows PowerShell）**：
  ```powershell
  # 1. 拉取最新代码
  git pull origin main

  # 2. 编译并运行全量自动化测试（v0.8.1 基线 380/380）
  mvn test

  # 3. 源码直接启动游戏（默认真全屏，F11/Alt+Enter 切 1280×720 居中窗口）
  mvn javafx:run

  # 4. 打包答辩用「正式完整版」免安装 Windows 目录（含登录/后台/看板/战斗/博物志/回放）
  powershell -ExecutionPolicy Bypass -File scripts/build-app-image.ps1
  # 产物位置：target/dist/AboveTheDome/AboveTheDome.exe

  # 5. 打包外部纯游玩「试玩测试版」（隐藏后台与看板，勿用于正式答辩演示！）
  powershell -ExecutionPolicy Bypass -File scripts/build-playtest-package.ps1

  # 6. 同步主干至智云数科 GitLab（保留全员 @gitlab.com 原作者提交）
  powershell -ExecutionPolicy Bypass -File scripts/sync-omniedu.ps1
  ```
- **内置演示账号（首次启动自动建库至 `~/.above-the-dome/dome.db`，源码零明文口令）**：
  - 管理员（数值配置热更新后台、审计日志、全服看板权限）：`admin` / `admin123`
  - 普通玩家（仅限本人战绩与看板，后台入口隐藏且后端强拦截）：`pioneer07` / `123456`
- **四大关卡与作战模式分级（`LevelSelectPane`）**：
  - 关卡：`1-1 灰井出口`（**5 波**/100 HP/36 尘/固定种子 `20261223L`/上升气流 0.55x）、`1-2 玻璃化公路`（**5 波**/120 HP/42 尘/随机新种子/玻璃滑面冲刺 +35%）、`1-3 潮喉沙渊 [BOSS]`（**6 波**/150 HP/50 尘/随机新种子/14s 贴地沙潮波 + Boss 持续压进信标防线 + Boss 位于第 6 波最终波）、**`∞ · 无尽深渊`**（循环三关、血量 `1+0.16(N-1)+0.015(N-1)^2`、伤害 `min(3.0, 1+0.10(N-1))`、每 5 波强化潮喉 Boss、每波必弹三选一无限叠加、每 2 波回 15% 信标血、独立存档 `EndlessRecordStore`）。<br>**标准战役逐波成长（v0.8）**：每推进 1 波，怪物生命 +8%、伤害 +4%；右上角显示“下一波 Xs”倒计时，倒计时归零自动开启下一波；当前波提前清空则 1.5s 喘息后提前开场。<br>**海克斯三选一节奏（v0.8.1）**：标准战役只在第 1、3、5 波与 Boss 波各给一次；无尽模式保留每波一次。
  - 模式：**默认主推大卡 `双层同控`（`DUAL_SYNC`，「核心玩法 · 推荐」）**；**独立挑战副卡 `纯策略模式`（`UPPER_ONLY`，专属隔离补强：回费 ×1.75、开局 +60 尘、自动补牌 7.0s→4.2s、`[Q]` 无 CD/10 尘、牌伤 ×1.45、信标血量 ×1.35）**；**角落次级辅助开关 `AI 托管阿锈（休闲辅助）`**（默认未勾选，`AI_ASSIST_LOWER`）。

---

## 三、仓库精确代码、资产与文档目录地图（AI 检索真源）

### 3.1 Java 主源码（119 类 / 43,631 行）
- **启动入口**（`src/main/java/com/nwpu/dome/`）：`Launcher.java`、`DomeApplication.java`
- **冻结契约层**（`src/main/java/com/nwpu/dome/api/`，**15 个 `.java` 文件**，全程 0 改动）：`AssetKeys`, `CardView`, `Command`, `CommandSource`, `ConfigRepository`, `EcologyFaction`, `Element`, `EnemyView`, `EventBus`, `GameEvent`, `GameMode`, `GameSystem`, `MatchResult`, `PlayerView`, `WorldView`
- **M1 核心引擎**（`src/main/java/com/nwpu/dome/engine/`，29 类）：`AssetManager`, `AudioEngine`, `BattleCanvasView`, `BattleSession`, `BattleWorld`, `DefeatCinematicOverlay`, `FixedSonicSkill`, `FixedStepLoop`, `GameJuiceManager`, `ImpactFrameOverlay`, `InMemoryConfigRepository`, `LocalInputCommandSource`, `LowerAutoAssistCommandSource`, `MatchStatsCollector`, `ObjectPool`, `P5CutInOverlay`, `ParallaxBackgroundRenderer`, `PerformanceHud`, `ProceduralSfxSynthesizer`, `SandboxTargetBridge`, `SimpleEventBus`, `SpatialHashGrid`, `SpriteRenderer`, `StoryOverlay`, `StressBenchmarkRunner`, `TacticalGuideOverlay`, `TacticalHudRenderer`, `TutorialStageController`, `VfxFlipbookEngine`
- **M1 确定性回放**（`src/main/java/com/nwpu/dome/replay/`，5 类）：`ReplayCommandSource`, `ReplayFrame`, `ReplayLog`, `ReplayRecorder`, `ReplaySerializer`
- **M1 UI 设计系统**（`src/main/java/com/nwpu/dome/ui/`，1 类）：`UiKit`
- **M2 上层策略与 AI**（`src/main/java/com/nwpu/dome/strategy/`，11 类）：`AshMarkAndUltimateSystem`, `CardDeckManager`, `CardEffectDispatcher`, `CardMergeEngine`, `M2DemoApplication`, `M2DemoLauncher`, `RuleBasedAiCommandSource`, `StrategyConfig`, `UpperAutoTurret`, `UpperStrategyStub`, `UpperStrategySystem`
- **M3 战场实体与动作**（`src/main/java/com/nwpu/dome/combat/`，18 类）：`ArenaHazardZone`, `BeaconManager`, `CombatArenaStub`, `CombatArenaSystem`, `DustExplosionEffect`, `EnemyCombatSystem`, `EnemyEntity`, `EnemyState`, `EnemyStateMachine`, `FlashMothFlightBehavior`, `LowerPlayerController`, `ProjectileManager`, `RushExplodeBehavior`, `RustHoundArmorBehavior`, `SwarmMovementBehavior`, `TacticalAugmentSystem`, `TideThroatBossController`, `WaveSpawner`
- **M4 数据、后台与界面**（`src/main/java/com/nwpu/dome/system/`，38 类）：`AccessDeniedException`, `AdminConfigPane`, `AppShellNavigator`, `AuthException`, `AuthService`, `BattleOutcome`, `BattleRequest`, `BattleStarter`, `CodexPane`, `ConfigAdminService`, `ConfigValidationException`, `CoverBackdropCanvas`, `DarkWindowChrome`, `DatabaseBootstrap`, `EndlessRecordStore` *(v0.7.5 新增)*, `EngineBattleStarter`, `JsonUtil`, `LevelSelectPane`, `LoginPane`, `MainMenuPane`, `MatchRecordDao`, `OperationLogDao`, `PasswordHasher`, `Permission`, `PermissionService`, `PlaytestMode`, `RegisterPane`, `ResultPane`, `SQLiteConfigRepository`, `StatsDao`, `StatsDashboardPane`, `SystemApplication`, `SystemStyles`, `TacticalCursorFactory`, `UiSupport`, `UserDao`, `UserSession`, `ViewportScaler`

### 3.2 单元测试（70 类 / 11,925 行）与配置资源（131 文件）
- `src/test/java/com/nwpu/dome/`（28 类，新增 `V074Batch1LogicTest`, `V074Batch2VisualAndPolishTest`, `V075UpgradeRegressionTest`, `V08PlaytestFeedbackTest`）
- `src/test/java/com/nwpu/dome/strategy/`（9 类）
- `src/test/java/com/nwpu/dome/combat/`（20 类，新增 `V074HotfixRegressionTest`）
- `src/test/java/com/nwpu/dome/system/`（10 类）
- 数据库与样式：`src/main/resources/db/schema.sql`（17 表）、`data.sql`、`src/main/resources/css/theme.css`、`src/main/resources/com/nwpu/dome/system/system.css`
- 视听资源：`src/main/resources/assets/`（`bg/`, `sprites/`, `cards/`, `icons/`, `ui/`, `vfx/`, `audio/`，署名见 `CREDITS.md` 与 `docs/VFX-CREDITS.md`）

### 3.3 实测 CSV、交付文档、会议照片与官方模板
- **实测 CSV（PPT 与测试报告权威数据）**：
  - `deliverables/平台阶段附件/03-附件-stress-benchmark.csv`（12 组 F3 压测数据）
  - `deliverables/平台阶段附件/04-模拟数据-10万次抽卡保底概率验证.csv`
  - `deliverables/平台阶段附件/05-模拟数据-落灰原3关与Boss潮喉经济平衡模拟.csv`
  - `deliverables/平台阶段附件/06-地穹之上-局外养成与局内掉落需求规格说明书-V1.0.docx`（新增：局外养成、局内掉落结算与海克斯技能抽取需求基线，待评审）
  - `deliverables/平台阶段附件/07-地穹之上-项目答辩与个人工作说明-V1.0.docx`
  - `deliverables/平台阶段附件/08-地穹之上-答辩必问问题与回答要点-V1.0.docx`
  - `deliverables/平台阶段附件/09-地穹之上-个人代码逐类解析与架构算法说明-V1.0.docx`
- **交付稿与最新组长终版详设**：
  - `deliverables/平台阶段附件/00-地穹之上-立项会议纪要-2026年12月22日.docx`
  - `deliverables/平台阶段附件/00-地穹之上-阶段评审与联调会议纪要-2026年12月24日.docx`
  - `deliverables/平台阶段附件/01-地穹之上-需求规格说明书-V2.0.docx`（待张博文升 V3.0）
  - **`deliverables/平台阶段附件/02-地穹之上-总体架构与M1核心引擎详细设计说明书-V3.0终版.docx`**（**✅ 组长已按 v0.7.5 更新定稿**）
  - `deliverables/平台阶段附件/02-地穹之上-总体架构与详细设计说明书-V2.0.docx`（旧合稿，供张博文合入 M2/M3/M4 升 V3.0）
  - `deliverables/平台阶段附件/03-地穹之上-项目测试与算法验证报告-V2.0.docx`（待王雨柔升 V3.0）
  - `deliverables/平台阶段附件/04-地穹之上-用户操作手册-V1.0.docx`（待宣思羽升 V2.0）
  - `小组会议照片/`（已有 **5 张**研讨照片）
- **课程官方模板目录**：`项目名称-组长名/`（含 `提交要求.txt`、`项目评审基本要求.docx`、空白 `测试问题跟踪表.xls`、官方 18 页 `.pptx` 参考模板）

---

## 四、黄金键位与《10 项终版改造》实装状态（全部 ✅ 已落地）

### 4.1 现行黄金键位（严禁再写 12/24 旧版 `Space 跳跃 / E 抑制剂`！）
- **左手（下层先锋「阿锈」）**：`A/D`（或 `←/→`）移动、`W`（或 `↑`）二段跳、**`Space` 按住三段连斩**（第 3 段重劈 6 帧动作 `1.60x`，保留 `J` 兼容）、`Shift`（或 `K`）极限闪避、`E`（或 `U`）电弧剑气、`C`（或 `I`）铁壁弹反（可取消普攻后摇）。
- **右手（上层「拓荒者 07」）**：滚轮 / `1–6` / 点击选卡、**左键战场按住预览松开放牌**、**右键战场任意位置一键附魔阿锈武器**、`F` / 中键智能合成、**`Q` 紧急补给（无冷却；默认 20 尘，纯策略 10 尘）**、`X` 灰纹抑制剂降温、`R` 共鸣爆发大招（`3` 共鸣 + `40` 尘 + `12s` CD）、`T` 1-3 Boss 固定 12s 声波打断、`G` 耗 35 尘紧急空投复苏、`V` 开关下层 AI 托管。
- **系统与演示**：`Tab` `0.0x` 战术冻结暂停、`P` 常规暂停、`H` 三页百科、`F11` / `Alt+Enter` 真全屏切换；波间三选一弹窗内 `[1][2][3]` 选牌、**`[4]` 或点击底部按钮“换一批战地增幅”**（每次弹窗仅 1 次）；演示热键 `F2` 回放、`F3` 压测面板、`F4` 切压测档位、`F5` 满蓝尘、`F6` 跳 Boss、`F7` 信标无敌、`F12` 快速结算；结算页永久禁 `Space` 且 `1.35s` 锁键盘防误触。

### 4.2 《10 项终版改造》v0.7.4 & v0.7.5 实装核验总表（全部 ✅ 已完工）
| 编号 | 改造项 | `v0.7.5` 最终实装值（已单测验收） | 状态 |
| :-: | :--- | :--- | :---: |
| 1 | 开局发牌 | `101–104` 不放回抽 2 张不同牌；`1-1` 固定种子 `20261223L` 保障教学，`1-2 / 1-3` 每局随机新种子写回放 | ✅ |
| 2 | 发牌节奏 | 默认每 **7.0s**（纯策略 `4.2s`）自动补 1 张 L1 牌（手满/弹窗暂停）；`[Q]` **无 CD / 20 尘**（纯策略 `无 CD / 10 尘`）；仅金圈精英怪掉牌（每波最多 1 张，满手折 `+20` 蓝尘） | ✅ |
| 3 | 三选一弹窗 | `240×340` 竖卡 + `#0E2029` 暗层 + 弹出 **0.5s** 防误触忽略 `[1][2][3]` + 标注受益角色（阿锈/07） | ✅ |
| 4 | 大招 `[R]` | **40 蓝尘 + 3 共鸣（封顶 3、放完清零、大招不自充）+ 12s CD**；三层视差漫撕 Cut-in + 8 帧全屏动画 | ✅ |
| 5 | 阵亡动画 | 独立渲染层消散（含普通/精英触塔炭黑灰烟 `vfx_enemy_death_dissolve.png`）+ 预烘焙白闪剪影 | ✅ |
| 6 | 信标防线 | **376px 前哨巨塔**（逻辑防线 `DEFENSE_LINE_X=192.0`）+ 塔身短血条 + 红闪 + 左缘 60px 猩红警报与 `sfx_beacon_alert.wav` | ✅ |
| 7 | 飞牌动画 | 07 掌心飞出 `card_back_dome.png` 翻转露正 + 落槽 6 帧脉冲 `vfx_card_land_pulse_sheet.png` + `sfx_card_draw.wav`（跟卡牌对象不记下标） | ✅ |
| 8 | Boss 站位 | 《潮喉》不再停驻 66%，改为持续压进至信标防线前最终拦截位（`x=246`）+ 0.60s 登场霸体 + 25% 单击伤害上限 + 3.0s 蓄力；仅大招期间局部慢动作 | ✅ |
| 9 | 小怪贴地 | 同种小怪跨帧统一最低脚底偏移（`alpha ≥ 64` 且 `≥ 3` 像素），全状态身高归一化（阿锈 `138/152/226/270`） | ✅ |
| 10 | 三关浅雾 | 背景后角色前浅雾（`#E4EEEA / #F5F9F8 / #F3D9B8`），显著拉开角色与背景对比度（`1.59 → 2.69`） | ✅ |

### 4.3 v0.8 试玩反馈七项升级（2026-12-30 实装）
| 编号 | 反馈项 | v0.8 实现口径 | 状态 |
| :-: | :--- | :--- | :---: |
| 1 | Boss 大招特效 | 8 帧横扫光束降为背景骨架，主体改为 7 道程序烘焙猩红剑气月牙从剑脊向左扇形蔓延（`BOSS_ULT_SWORD_QI_LAYERS=7`，0.72s，纯 `SRC_OVER`） | ✅ |
| 2 | Boss 蓄力慢动作 | Boss 蓄力全程使用 `0.42x` 局部视觉时钟 + 1.35 次幂动作缓入 + 双层剑势残影；不冻结玩家输入、弹幕与波次倒计时 | ✅ |
| 3 | 「破！」元素化 | 「破！」印章与大号破绽印章按当前附魔/施法元素取色（高热琥珀/孢子青/声波天蓝/气浪金），取消方框与描边，改为无边纯色填充 | ✅ |
| 4 | 三选一翻牌与换牌 | 三张增幅卡 0.34s 翻牌（0.065s 错峰）+ 每次弹窗唯一 1 次“换一批”，`[4]`/`B`/按钮均可触发并写入回放 | ✅ |
| 5 | 卡牌三档品质 | 按配置 `rarity` 映射普通/精英/传说；普通银线、精英青蓝双轨、传说鎏金光轮 + 悬浮烬晶，手牌与图鉴同步标签 | ✅ |
| 6 | 5–6 波难度曲线 | 1-1/1-2 扩至 5 波、1-3 扩至 6 波（Boss 顺延最终波）；每波怪物生命 +8%、伤害 +4% | ✅ |
| 7 | 波次倒计时 | 右上角波次标题显示“下一波 Xs”；倒计时归零自动开启下一波，清场则 1.5s 后提前开场 | ✅ |

### 4.4 v0.8.1 二次修订（2026-12-30 实装）
| 编号 | 修订项 | v0.8.1 实现口径 | 状态 |
| :-: | :--- | :--- | :---: |
| 1 | 抽牌无 CD | `[Q]` 紧急补给移除 18s/10s 冷却，仅受手牌上限与蓝尘费用约束；HUD 按钮显示“耗 X 尘 · 无CD” | ✅ |
| 2 | Boss 持续前进 | 删除 66% 停驻线，Boss 一路推进至信标防线前最终拦截位 `x=246`；蓄力/释放期间仅 Boss 自身局部慢动作，不扩散为全场慢放 | ✅ |
| 3 | Boss 阴影重算 | 以建模中心下沿在地面基准线（`BOSS_FOOT_Y=516`）的投影为圆心，水平半径取建模最大边缘 `BOSS_SHADOW_RADIUS=208`，透视压扁系数 `0.20` | ✅ |
| 4 | 战败电影与三选一节奏 | 新增 3.0s 战败电影（水晶崩解 → 巨塔整体崩塌 → 07/阿锈吐血飞天）；标准战役仅在 1/3/5/Boss 波给海克斯三选一，无尽模式每波保留 | ✅ |

---

## 五、12/31 答辩与 1/8 平台成果物归档提交位置总表

> **汇报**：**2026-12-31（周四）** ｜ **启真楼 204** ｜ 全员到场 ｜ **15 分钟**（PPT 8–9 分钟 + 现场演示 5 分钟 + 过渡）。  
> **最终归档压缩包（2027-01-08 前上传智云平台「成果物」）**：命名严格为 **`地穹之上_亓晟泽.zip`**（下划线 `_`，严禁含 `.git/`、`target/`、`assets_raw/`、`release/`）。

| `地穹之上_亓晟泽.zip` 内路径 | 应放文件 | 责任人 | 对应交接单 |
| :--- | :--- | :---: | :--- |
| `01-项目源代码与环境安装说明/` | • `above-the-dome-source-<终版sha>.zip`（组长导出）<br>• `环境安装与运行说明.docx` | 宣思羽 / 亓晟泽 | [`分工3-宣思羽`](docs/handoff/分工3-宣思羽-用户操作手册V2与环境说明及PPT统稿.md) |
| `02-小组文档资料/` | • `00-地穹之上-立项会议纪要-2026年12月22日.docx`（已有）<br>• `00-地穹之上-阶段评审与联调会议纪要-2026年12月24日.docx`（已有）<br>• `00-地穹之上-终版封冻与答辩预演会议纪要-2026年12月29日.docx` | 张博文 | [`分工1-张博文`](docs/handoff/分工1-张博文-需求V3与详设V3与会议纪要及PPT模块稿.md) |
| `02-小组文档资料/01 需求/` | • `01-地穹之上-需求规格说明书-V3.0.docx` | 张博文 | [`分工1-张博文`](docs/handoff/分工1-张博文-需求V3与详设V3与会议纪要及PPT模块稿.md) |
| `02-小组文档资料/02 详细设计/` | • `02-地穹之上-总体架构与M1核心引擎详细设计说明书-V3.0终版.docx`（✅ 已落盘）<br>• `02-地穹之上-总体架构与详细设计说明书-V3.0.docx`（四模块合稿） | 亓晟泽（M1）<br>张博文（合稿） | [`分工0-亓晟泽`](docs/handoff/分工0-亓晟泽-PPT组长6页终稿与M1及AI融入答辩稿.md)<br>[`分工1-张博文`](docs/handoff/分工1-张博文-需求V3与详设V3与会议纪要及PPT模块稿.md) |
| `02-小组文档资料/03 测试/` | • `03-地穹之上-项目测试与算法验证报告-V3.0.docx`<br>• `测试问题跟踪表.xlsx`<br>• 3 份实测仿真 CSV（已有） | 王雨柔 | [`分工2-王雨柔`](docs/handoff/分工2-王雨柔-测试报告V3与缺陷跟踪表及PPT模块稿.md) |
| `03-小组评审PPT/` | • `地穹之上-课程答辩汇报PPT.pptx`（18 页，4 人共写，宣思羽统稿） | **全员共写** | [`00-总控说明`](docs/handoff/00-全员答辩与归档分工总控说明.md) |
| `04-用户手册/` | • `04-地穹之上-用户操作手册-V2.0.docx`（含 8 张终版实机图） | 宣思羽 | [`分工3-宣思羽`](docs/handoff/分工3-宣思羽-用户操作手册V2与环境说明及PPT统稿.md) |
| `05-会议研讨相片/` | • 研讨照片 5 张（已有 `小组会议照片/`） | 亓晟泽 | — |

---

## 六、AI 交接分工文件导航

- [docs/handoff/分工0-亓晟泽-PPT组长6页终稿与M1及AI融入答辩稿.md](docs/handoff/分工0-亓晟泽-PPT组长6页终稿与M1及AI融入答辩稿.md) —— 组长 P1/P2/P6/P8/P11(AI 融入)/P16 终稿 + 5 分钟演示脚本 + 8 道高频 Q&A
- [docs/handoff/00-全员答辩与归档分工总控说明.md](docs/handoff/00-全员答辩与归档分工总控说明.md) —— 时间轴、18 页 PPT 4 人逐页认领表、统一写作铁律
- [docs/handoff/分工1-张博文-需求V3与详设V3与会议纪要及PPT模块稿.md](docs/handoff/分工1-张博文-需求V3与详设V3与会议纪要及PPT模块稿.md) —— 需求 V3.0 + 详设 V3.0 合稿 + 12/29 纪要 + PPT P3/P4/P9
- [docs/handoff/分工2-王雨柔-测试报告V3与缺陷跟踪表及PPT模块稿.md](docs/handoff/分工2-王雨柔-测试报告V3与缺陷跟踪表及PPT模块稿.md) —— 测试报告 V3.0 + 缺陷跟踪表 + PPT P10/P14
- [docs/handoff/分工3-宣思羽-用户操作手册V2与环境说明及PPT统稿.md](docs/handoff/分工3-宣思羽-用户操作手册V2与环境说明及PPT统稿.md) —— 操作手册 V2.0 + 8 张终版图 + 环境说明 + PPT 合稿统稿
