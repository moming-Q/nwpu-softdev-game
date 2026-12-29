package com.nwpu.dome;

import com.nwpu.dome.api.*;
import com.nwpu.dome.engine.*;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.strategy.RuleBasedAiCommandSource;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 阶段 A：M1 × M2 × M4 统一入口全链路无头集成测试。
 * 验证配置热更新、单事务结算落库与统计看板查询、演示快捷登录 RBAC 以及 AI 托管上层运行。
 */
class UnifiedM1M2M4IntegrationTest {

    private record SharedTestDb(DatabaseBootstrap bootstrap,
                                Connection keeper,
                                AuthService authService,
                                SQLiteConfigRepository configRepository,
                                OperationLogDao operationLogDao,
                                ConfigAdminService configAdminService,
                                MatchRecordDao matchRecordDao,
                                StatsDao statsDao) implements AutoCloseable {

        static SharedTestDb open() throws Exception {
            String name = "unified_" + UUID.randomUUID().toString().replace("-", "");
            DatabaseBootstrap db = new DatabaseBootstrap("jdbc:sqlite:file:" + name + "?mode=memory&cache=shared");
            Connection keeper = db.openConnection();
            db.initializeSchemaAndSeed(keeper);
            AuthService auth = new AuthService(db);
            auth.ensureDefaultAccounts();
            SQLiteConfigRepository cfg = new SQLiteConfigRepository(db);
            OperationLogDao opLog = new OperationLogDao(db);
            ConfigAdminService adminSvc = new ConfigAdminService(db, cfg, opLog);
            MatchRecordDao matchDao = new MatchRecordDao(db);
            StatsDao stats = new StatsDao(db);
            return new SharedTestDb(db, keeper, auth, cfg, opLog, adminSvc, matchDao, stats);
        }

        @Override
        public void close() throws Exception {
            keeper.close();
        }
    }

    @Test
    void adminConfigReloadAppliesToNextUnifiedBattle() throws Exception {
        try (SharedTestDb db = SharedTestDb.open()) {
            UserSession admin = db.authService().loginDemoAccount("admin");
            ConfigAdminService.EnemyRow mite = db.configAdminService().listEnemies(admin).stream()
                    .filter(row -> row.id() == 1)
                    .findFirst()
                    .orElseThrow();

            // 管理员将灰螨血量由 60 改为 185 并自动触发 SQLiteConfigRepository.reload()
            ConfigAdminService.EnemyRow updated = new ConfigAdminService.EnemyRow(
                    mite.id(), mite.name(), 185, mite.speed(), mite.damage(),
                    mite.blueDustReward(), mite.scoreReward(), mite.behavior(),
                    mite.airborne(), mite.shielded(), mite.boss());
            db.configAdminService().saveEnemy(admin, updated);

            SimpleEventBus bus = new SimpleEventBus();
            SandboxTargetBridge nextBattleBridge = new SandboxTargetBridge(
                    bus, db.configRepository(), 1, GameMode.UPPER_ONLY);
            EnemyView spawned = nextBattleBridge.snapshotEnemies().getFirst();
            assertEquals(185, spawned.maxHp(), "新局靶怪应立即读取管理员热更新后的灰螨血量 185");
            assertEquals(185, spawned.hp());
        }
    }

    @Test
    void matchStatsCollectorPersistsValidForeignKeysIntoSqliteInSingleTransaction(@TempDir Path replayDir)
            throws Exception {
        try (SharedTestDb db = SharedTestDb.open()) {
            UserSession player = db.authService().loginDemoAccount("pioneer07");
            SimpleEventBus bus = new SimpleEventBus();
            long seed = 20261224L;

            UpperStrategySystem strategy = new UpperStrategySystem(bus, db.configRepository(), seed, 1);
            SandboxTargetBridge bridge = new SandboxTargetBridge(bus, db.configRepository(), 1, GameMode.UPPER_ONLY);
            MatchStatsCollector collector = new MatchStatsCollector(bus);

            BattleWorld world = new BattleWorld(db.configRepository(), bus, 1, GameMode.UPPER_ONLY);
            world.bindEnemies(bridge::snapshotEnemies);
            world.bindLowerPlayer(bridge::snapshotLowerPlayer);
            world.bindHandCards(strategy::snapshotHandCards);
            world.bindBlueDust(strategy::blueDust);
            world.bindNextDrawCost(strategy::nextDrawCost);
            world.bindAshMark(strategy::ashMark);
            world.bindUltimatePoints(strategy::ultimatePoints);
            world.bindSuppressorCount(strategy::suppressorCount);

            LocalInputCommandSource input = new LocalInputCommandSource();
            ReplayRecorder recorder = new ReplayRecorder(input, 1, seed, GameMode.UPPER_ONLY);
            BattleSession session = new BattleSession(
                    1, seed, GameMode.UPPER_ONLY, false,
                    db.configRepository(), bus, world,
                    List.of(collector, bridge, strategy), recorder);

            // 模拟玩家：抽牌 -> 施放 -> 击杀靶怪 -> 跳过若干帧
            input.enqueue(new Command.DrawCard());
            session.stepOnce();
            session.stepOnce();
            assertFalse(world.handCards().isEmpty());

            CardView firstCard = world.handCards().getFirst();
            EnemyView target = world.enemies().getFirst();
            input.enqueue(new Command.CastCard(firstCard.slotIndex(), target.x(), target.y(), false));
            session.stepOnce();
            bus.publish(new GameEvent.DamageRequest(target.id(), 200, Element.PURIFY_HEAT, false));
            session.stepOnce();
            // 演示 F5 补蓝尘事件（enemyId=-1）不得污染外键或击杀计数
            bus.publish(new GameEvent.EnemyKilled(-1, 0, -100.0, -100.0, 500, 0, false));
            session.stepOnce();

            ReplayLog replayLog = recorder.finish(world.tick(), session.computeDeterministicHash());
            MatchResult result = collector.buildMatchResult(world, db.configRepository(), seed, true);
            assertFalse(result.cardStats().isEmpty(), "应统计到真实卡牌外键明细");
            assertFalse(result.enemyStats().isEmpty(), "应统计到真实敌人击杀明细");
            assertEquals(1, result.enemyStats().get(1).killed());

            long matchId = db.matchRecordDao().saveMatch(player, result, replayLog, replayDir, "0.4.0-test");
            assertTrue(matchId > 0);

            var recent = db.matchRecordDao().findRecent(player, 10);
            assertEquals(1, recent.size());
            assertTrue(recent.getFirst().victory());

            var savedReplayPath = db.matchRecordDao().findReplayPath(player, matchId);
            assertTrue(savedReplayPath.isPresent());
            assertTrue(Files.isRegularFile(savedReplayPath.get()));

            StatsDao.Overview overview = db.statsDao().loadOverview(player, StatsDao.StatsFilter.none());
            assertEquals(1L, overview.totalMatches());
            assertEquals(1L, overview.wins());
        }
    }

    @Test
    void authServiceDemoAccountLoginLoadsRealRbacPermissions() throws Exception {
        try (SharedTestDb db = SharedTestDb.open()) {
            UserSession player = db.authService().loginDemoAccount("pioneer07");
            assertEquals("PLAYER", player.roleCode());
            assertTrue(player.hasPermission(Permission.GAME_PLAY));
            assertTrue(player.hasPermission(Permission.STATS_SELF));
            assertFalse(player.hasPermission(Permission.CONFIG_MANAGE));

            UserSession admin = db.authService().loginDemoAccount("admin");
            assertEquals("ADMIN", admin.roleCode());
            assertTrue(admin.hasPermission(Permission.CONFIG_MANAGE));
            assertTrue(admin.hasPermission(Permission.STATS_ALL));

            assertThrows(AuthException.class, () -> db.authService().loginDemoAccount("unknown_user"));
        }
    }

    @Test
    void aiAssistUpperModeAutonomouslyDrawsAndCastsCards() throws Exception {
        try (SharedTestDb db = SharedTestDb.open()) {
            SimpleEventBus bus = new SimpleEventBus();
            UpperStrategySystem strategy = new UpperStrategySystem(bus, db.configRepository(), 4242L, 1);
            SandboxTargetBridge bridge = new SandboxTargetBridge(bus, db.configRepository(), 1, GameMode.AI_ASSIST_UPPER);
            BattleWorld world = new BattleWorld(db.configRepository(), bus, 1, GameMode.AI_ASSIST_UPPER);
            world.bindEnemies(bridge::snapshotEnemies);
            world.bindLowerPlayer(bridge::snapshotLowerPlayer);
            world.bindHandCards(strategy::snapshotHandCards);
            world.bindBlueDust(strategy::blueDust);
            world.bindNextDrawCost(strategy::nextDrawCost);
            world.bindAshMark(strategy::ashMark);
            world.bindUltimatePoints(strategy::ultimatePoints);
            world.bindSuppressorCount(strategy::suppressorCount);

            LocalInputCommandSource playerInput = new LocalInputCommandSource();
            RuleBasedAiCommandSource upperAi = new RuleBasedAiCommandSource(db.configRepository(), true, false);
            CommandSource combined = (w, tick) -> {
                List<Command> p = playerInput.poll(w, tick);
                List<Command> a = upperAi.poll(w, tick);
                if (p.isEmpty()) {
                    return a;
                }
                if (a.isEmpty()) {
                    return p;
                }
                List<Command> all = new ArrayList<>(p.size() + a.size());
                all.addAll(p);
                all.addAll(a);
                return all;
            };

            BattleSession session = new BattleSession(
                    1, 4242L, GameMode.AI_ASSIST_UPPER, false,
                    db.configRepository(), bus, world,
                    List.of(bridge, strategy), combined);

            for (int i = 0; i < 60; i++) {
                session.stepOnce();
            }
            assertTrue(session.getDispatchedCommandCount() > 0, "AI_ASSIST_UPPER 模式下规则 AI 应自主产出指令");
            assertEquals(20, strategy.nextDrawCost(), "紧急补给费用应固定为 20 蓝尘");
            assertTrue(strategy.getEmergencySupplyCooldownRemaining() > 0.0
                    || strategy.handSize() > 0
                    || strategy.getTotalCardsCast() > 0, "规则 AI 应至少完成一次自主抽卡");
        }
    }
}
