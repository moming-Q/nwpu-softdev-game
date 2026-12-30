# M4 数据、后台与界面实现说明

## 1. 交付范围

新增代码全部位于 `src/main/java/com/nwpu/dome/system/`，测试全部位于
`src/test/java/com/nwpu/dome/system/`，新增界面样式位于
`src/main/resources/com/nwpu/dome/system/system.css`。

没有修改 `pom.xml`、`com.nwpu.dome.api` 或任何已有源文件；把新增文件复制到原仓库即可编译。

## 2. 运行与测试

```powershell
# 全量测试（当前 87 条，其中本次 M4 22 条）
mvn clean test

# 单独启动 M4 独立界面（不替换组长主入口，便于先验收 M4）
mvn javafx:run "-Dmain.class=com.nwpu.dome.system.SystemApplication"
```

默认数据文件由原有 `DatabaseBootstrap` 创建在用户目录：

```text
~/.above-the-dome/dome.db
```

默认演示账号：

```text
管理员：  admin / admin123
普通玩家：pioneer07 / 123456
```

账号由 `AuthService.ensureDefaultAccounts()` 幂等初始化，口令以预计算 PBKDF2 哈希与盐保存，
源码中没有明文口令常量，也不会覆盖已经存在的账号。

## 3. M4 模块清单

| 模块 | 主要类 |
| --- | --- |
| 账户与 RBAC | `PasswordHasher`、`AuthService`、`UserDao`、`UserSession`、`PermissionService`、`Permission` |
| SQLite 配置仓库 | `SQLiteConfigRepository` |
| 结算与审计 | `MatchRecordDao`、`OperationLogDao`、`JsonUtil` |
| 管理后台 | `ConfigAdminService`、`AdminConfigPane` |
| 统计看板 | `StatsDao`、`StatsDashboardPane` |
| 非战斗界面 | `AppShellNavigator`、`LoginPane`、`RegisterPane`、`MainMenuPane`、`LevelSelectPane`、`ResultPane`、`EngineBattleStarter`、`SystemApplication` |
| 支撑 | `UiSupport`、`SystemStyles`、`DatabaseBootstrap`（原有）、`BattleStarter`、`BattleRequest`、`BattleOutcome` |

## 4. 关键答辩逻辑

### 4.1 权限与隔离

- 登录后从 `sys_user → sys_role_permission → sys_permission` 加载权限码，写入不可变 `UserSession`。
- 权限码决定“能不能看/改”，数据范围决定“能看谁的数据”。
- 玩家查询对局、看板和回放时，DAO 强制追加 `user_id = 当前用户`；管理员凭 `STATS_ALL` 看全服。
- 界面隐藏入口只是体验优化；即使绕过界面直接调用服务，也会被权限检查或 DAO 范围拦截。

### 4.2 单事务结算

`MatchRecordDao.saveMatch()` 依次写：

```text
match_record → match_card_stat → match_enemy_stat → replay
```

四步在一个 JDBC 事务中；任意一步失败都整体回滚。回放文件先写入磁盘，数据库回滚时会清理该文件。
玩家身份只来自当前 `UserSession`，接口不接受客户端传入的 `user_id`。

### 4.3 配置热更新

`ConfigAdminService` 每次新增/修改/删除配置时：

1. 校验角色（`CONFIG_MANAGE`）；
2. 校验字段（血量 > 0、权重 ≥ 0、灰纹范围、波次数量 > 0 等）；
3. 在一个事务中改配置并写 `operation_log`（含操作人、表、主键、修改前后 JSON）；
4. 提交后调用 `SQLiteConfigRepository.reload()`；
5. 下一局读取新快照，当前局仍持有旧快照。

### 4.4 统计看板

`StatsDao` 负责所有聚合 SQL，`StatsDashboardPane` 只负责查询、图表和展示：

- `PieChart`：胜负分布、结局分布；
- `BarChart`：常用战术牌；
- `LineChart`：近 7 日胜率趋势；
- KPI：对局数、胜率、平均通关时长（仅胜局）、平均得分；
- 玩家视图与管理员全服视图的数据范围由会话和 DAO 决定，不靠前端遮罩。

### 4.5 界面

纯 JavaFX 组件，无 FXML。新增的 `system.css` 只引用 `theme.css` 的 `-dome-*` 变量。
登录、注册、主菜单、选关、结算、管理后台、统计看板全部由 `AppShellNavigator` 统一导航。

## 5. 集成说明

组长主程序当前仍使用原有 `DomeApplication` 和 `InMemoryConfigRepository`。正式合并时可选：

- 在 `DomeApplication` 中使用 `new AppShellNavigator(stage).start()` 接管非战斗界面；
- 或只复用 `SQLiteConfigRepository`，把 `new InMemoryConfigRepository()` 替换成它；
- 或保留当前独立 `SystemApplication` 做 M4 验收，不改 M1 主入口。

`BattleStarter` 接口是 M1 战斗装配与 M4 结果页的桥。当前 `EngineBattleStarter` 用现有
`CombatArenaStub`/`UpperStrategyStub` 装配；待 M2/M3 替换真实系统并发出 `MatchEnded` 后，
结算页、单事务写库和统计看板会自动接通。当前占位 Stub 不会主动结束对局，这是预期行为。

## 6. 测试覆盖

- 17 张业务表与 `PRAGMA foreign_keys=ON`；
- 默认账号登录、注册、重复用户名、错误口令、RBAC 拒绝；
- 玩家 A 不能查玩家 B 的对局/看板/回放；
- 结算四表成功、异常整体回滚、回放文件清理；
- 配置修改、操作日志、快照刷新、字段校验、引用删除保护；
- 看板个人/全服范围、KPI、卡牌排行、结局分布、日期筛选。
