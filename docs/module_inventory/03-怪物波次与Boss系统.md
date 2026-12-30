# 03-怪物波次与Boss系统 模块清单

> 盘点基线：Git `HEAD`（`fd6d54a`）已追踪文件 `git ls-files` 全量 **381** 个文件（纯只读实测，无源码改动）。  
> 归属范围：敌人 AI、波次与无尽模式配置、信标防线、1-3 Boss 控制器、对应测试与经济平衡仿真数据。

## 一、文件数与真实代码行数统计

| 分类 | 文件数 | 物理总行数 | 非空行数 | 备注 |
| :--- | :---: | :---: | :---: | :--- |
| 主源码（Java） | 11 | 3687 | 3138 | `src/main/java/` |
| 配置 / 样式 / SQL / 脚本 | 0 | 0 | 0 | 无 |
| 测试源码（Java） | 15 | 2670 | 2199 | `src/test/java/` |
| 静态视听资源 | 0 | 0 | 0 | 无 |
| 文档 / 仿真数据 / 交付物 | 2 | 86 | 74 | 文本 2 个（MD/CSV/TXT） |
| **纯代码小计（主+配置脚本+测试）** | **26** | **6357** | **5337** | 不含静态资源与文档 |
| **本子系统总计** | **28** | **6443** | **5411** | 含全部追踪文件 |

## 二、编译依赖顺序说明

> **构建形态说明**：当前仓库为单一 Maven 工程（根目录 `pom.xml`），`mvn compile` 一次编译全部主类；以下给出本子系统在逻辑架构中的**真实编译依赖顺序**。

- **所处编译层级**：**第 2 层（最纯净领域层，与 02 并行）**
- **前置必须先编译的子系统**：
  - **严格仅单向依赖 `01-核心基座`**（全部 11 个主类共 24 处类引用）：
    - `BeaconManager → api.ConfigRepository, api.EventBus, api.GameEvent, api.WorldView, engine.BattleWorld`
    - `EnemyCombatSystem → api.ConfigRepository, api.Element, api.EnemyView, api.EventBus, api.GameEvent, api.GameSystem, api.WorldView, engine.SpatialHashGrid`
    - `EnemyEntity → api.ConfigRepository`
    - `RustHoundArmorBehavior → api.Element, api.EventBus, api.GameEvent`
    - `TideThroatBossController → api.Element, api.EventBus, api.GameEvent, api.WorldView`
    - `WaveSpawner → api.ConfigRepository, api.EventBus, api.GameEvent`
    - `EnemyState`、`EnemyStateMachine`、`FlashMothFlightBehavior`、`RushExplodeBehavior`、`SwarmMovementBehavior`：对外部子系统**零引用**。
  - 对 **`02`、`04`、`05` 全部零编译依赖**。
- **依赖本子系统的后续模块**：
  - `05 角色攻击与战斗行为`（22 处类引用）：`CombatArenaSystem`、`CombatArenaStub`、`LowerPlayerController`、`ProjectileManager` 依赖本子系统 10 个核心类（除 `EnemyStateMachine` 由 `EnemyCombatSystem` 内部调用外）。
  - `01 前端界面与核心基座（顶层壳层）`（1 处类引用）：`TutorialStageController → WaveSpawner`。
- **测试编译前置依赖**：
  - `combat/` 包内 13 个纯单元/行为测试仅依赖 `01-核心基座` + `03`（`V074HotfixRegressionTest` 额外依赖 `04` `SpriteRenderer`、`05` `CombatArenaSystem` 与 `02` `TacticalAugmentSystem`）。
  - `V075UpgradeRegressionTest` 覆盖无尽深渊公式、Boss 蓄力与 AI/视觉回归，编译时依赖 `01`、`02`、`03`、`04`、`05`。
- **推荐编译顺序**：`01-核心基座 → 03（全部 11 主类，可与 02-核心并行） → 05 / 01-前端装配壳层 → 03 测试`。

## 三、全部文件相对路径列表（共 28 个）

### 3.1 主源码（Java，11 个 / 3687 行）

- `src/main/java/com/nwpu/dome/combat/BeaconManager.java`（291 行 / 非空 254 行）
- `src/main/java/com/nwpu/dome/combat/EnemyCombatSystem.java`（911 行 / 非空 753 行）
- `src/main/java/com/nwpu/dome/combat/EnemyEntity.java`（285 行 / 非空 225 行）
- `src/main/java/com/nwpu/dome/combat/EnemyState.java`（41 行 / 非空 29 行）
- `src/main/java/com/nwpu/dome/combat/EnemyStateMachine.java`（167 行 / 非空 139 行）
- `src/main/java/com/nwpu/dome/combat/FlashMothFlightBehavior.java`（121 行 / 非空 101 行）
- `src/main/java/com/nwpu/dome/combat/RushExplodeBehavior.java`（110 行 / 非空 92 行）
- `src/main/java/com/nwpu/dome/combat/RustHoundArmorBehavior.java`（498 行 / 非空 440 行）
- `src/main/java/com/nwpu/dome/combat/SwarmMovementBehavior.java`（181 行 / 非空 151 行）
- `src/main/java/com/nwpu/dome/combat/TideThroatBossController.java`（537 行 / 非空 476 行）
- `src/main/java/com/nwpu/dome/combat/WaveSpawner.java`（545 行 / 非空 478 行）

### 3.3 测试源码（Java，15 个 / 2670 行）

- `src/test/java/com/nwpu/dome/combat/BeaconManagerTest.java`（143 行 / 非空 116 行）
- `src/test/java/com/nwpu/dome/combat/EnemyCombatSystemRushExplodeTest.java`（49 行 / 非空 41 行）
- `src/test/java/com/nwpu/dome/combat/EnemyCombatSystemTest.java`（553 行 / 非空 435 行）
- `src/test/java/com/nwpu/dome/combat/EnemyEntityTest.java`（143 行 / 非空 110 行）
- `src/test/java/com/nwpu/dome/combat/EnemyStateMachineTest.java`（107 行 / 非空 80 行）
- `src/test/java/com/nwpu/dome/combat/FlashMothFlightBehaviorTest.java`（100 行 / 非空 73 行）
- `src/test/java/com/nwpu/dome/combat/FlashMothGaleKnockdownTest.java`（88 行 / 非空 70 行）
- `src/test/java/com/nwpu/dome/combat/FlashMothUpperHitTest.java`（89 行 / 非空 72 行）
- `src/test/java/com/nwpu/dome/combat/RushExplodeBehaviorTest.java`（99 行 / 非空 81 行）
- `src/test/java/com/nwpu/dome/combat/RustHoundArmorBehaviorTest.java`（230 行 / 非空 195 行）
- `src/test/java/com/nwpu/dome/combat/SwarmMovementBehaviorTest.java`（362 行 / 非空 314 行）
- `src/test/java/com/nwpu/dome/combat/TideThroatBossControllerTest.java`（162 行 / 非空 134 行）
- `src/test/java/com/nwpu/dome/combat/V074HotfixRegressionTest.java`（160 行 / 非空 142 行）
- `src/test/java/com/nwpu/dome/combat/WaveSpawnerTest.java`（183 行 / 非空 158 行）
- `src/test/java/com/nwpu/dome/V075UpgradeRegressionTest.java`（202 行 / 非空 178 行）

### 3.5 文档 / 仿真数据 / 交付物（2 个 / 86 文本行）

- `deliverables/平台阶段附件/05-模拟数据-落灰原3关与Boss潮喉经济平衡模拟.csv`（10 行 / 非空 10 行）
- `docs/handoff/分工2-王雨柔-测试报告V3与缺陷跟踪表及PPT模块稿.md`（76 行 / 非空 64 行）

