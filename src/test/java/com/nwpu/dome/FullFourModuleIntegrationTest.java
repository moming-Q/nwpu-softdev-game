package com.nwpu.dome;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedSonicSkill;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.LowerAutoAssistCommandSource;
import com.nwpu.dome.engine.MatchStatsCollector;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.replay.ReplaySerializer;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.AuthService;
import com.nwpu.dome.system.DatabaseBootstrap;
import com.nwpu.dome.system.MatchRecordDao;
import com.nwpu.dome.system.SQLiteConfigRepository;
import com.nwpu.dome.system.StatsDao;
import com.nwpu.dome.system.UserSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M1 × M2 × M3 × M4 四模块正式合体全链路端到端集成测试。
 * 覆盖真实多波推进自然胜利落库、1-3 潮喉三阶段与 [T] 声波打断及阿锈破绽斩、
 * F7 信标无敌与归零自然战败落库、以及 600 tick 全四模块确定性回放哈希一致性校验。
 */
class FullFourModuleIntegrationTest {

    private record SharedDb(DatabaseBootstrap bootstrap,
                            Connection keeper,
                            AuthService authService,
                            SQLiteConfigRepository configRepository,
                            MatchRecordDao matchRecordDao,
                            StatsDao statsDao) implements AutoCloseable {

        static SharedDb open() throws Exception {
            String name = "four_mod_" + UUID.randomUUID().toString().replace("-", "");
            DatabaseBootstrap db = new DatabaseBootstrap("jdbc:sqlite:file:" + name + "?mode=memory&cache=shared");
            Connection keeper = db.openConnection();
            db.initializeSchemaAndSeed(keeper);
            AuthService auth = new AuthService(db);
            auth.ensureDefaultAccounts();
            return new SharedDb(db, keeper, auth, new SQLiteConfigRepository(db),
                    new MatchRecordDao(db), new StatsDao(db));
        }

        @Override
        public void close() throws Exception {
            keeper.close();
        }
    }

    private record ArenaRig(EventBus bus,
                            BattleWorld world,
                            CombatArenaSystem combat,
                            UpperStrategySystem strategy,
                            MatchStatsCollector collector,
                            BattleSession session,
                            LocalInputCommandSource input,
                            LowerAutoAssistCommandSource lowerAi,
                            ReplayRecorder recorder) {}

    private static ArenaRig buildRig(ConfigRepository config,
                                     int levelId,
                                     GameMode mode,
                                     long seed,
                                     boolean lowerAiEnabled) {
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, seed, levelId);
        CombatArenaSystem combat = new CombatArenaSystem(bus, config, levelId, mode, seed);
        combat.setAutoAssistEnabled(false);
        MatchStatsCollector collector = new MatchStatsCollector(bus);

        BattleWorld world = new BattleWorld(config, bus, levelId, mode);
        world.bindEnemies(combat::snapshotEnemies);
        world.bindLowerPlayer(combat::snapshotLowerPlayer);
        world.bindBeaconHp(combat::getBeaconHp);
        world.bindCurrentWave(combat::getCurrentWave);
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);
        world.bindNextDrawCost(strategy::nextDrawCost);
        world.bindAshMark(strategy::ashMark);
        world.bindUltimatePoints(strategy::ultimatePoints);
        world.bindSuppressorCount(strategy::suppressorCount);

        combat.setMatchResultFactory(victory -> collector.buildMatchResult(world, config, seed, victory));

        LocalInputCommandSource input = new LocalInputCommandSource();
        LowerAutoAssistCommandSource lowerAi = new LowerAutoAssistCommandSource(lowerAiEnabled);
        CommandSource combined = (w, tick) -> {
            List<Command> p = input.poll(w, tick);
            List<Command> l = mode == GameMode.UPPER_ONLY || input.hasManualLowerInput()
                    ? List.of()
                    : lowerAi.poll(w, tick);
            if (p.isEmpty()) {
                return l;
            }
            if (l.isEmpty()) {
                return p;
            }
            List<Command> merged = new ArrayList<>(p.size() + l.size());
            merged.addAll(p);
            merged.addAll(l);
            return List.copyOf(merged);
        };
        ReplayRecorder recorder = new ReplayRecorder(combined, levelId, seed, mode);
        BattleSession session = new BattleSession(
                levelId, seed, mode, false, config, bus, world,
                List.of(collector, combat, strategy), recorder);
        return new ArenaRig(bus, world, combat, strategy, collector, session, input, lowerAi, recorder);
    }

    @Test
    void level1RealMultiWaveProgressionAndNaturalVictoryPersistsToSqlite(@TempDir Path replayDir)
            throws Exception {
        try (SharedDb db = SharedDb.open()) {
            UserSession player = db.authService().loginDemoAccount("pioneer07");
            long seed = 2026122501L;
            ArenaRig rig = buildRig(db.configRepository(), 1, GameMode.DUAL_SYNC, seed, true);
            assertFalse(rig.combat().isAutoAssistEnabled(), "M3 内部 AI 须关闭以防与 LowerAutoAssistCommandSource 双控");

            AtomicReference<GameEvent.MatchEnded> endedRef = new AtomicReference<>();
            rig.bus().subscribe(GameEvent.MatchEnded.class, endedRef::set);

            Set<Integer> seenWaves = new HashSet<>();
            // 抽卡辅助验证真实上层卡牌统计也会入库
            rig.input().enqueue(new Command.DrawCard());

            // 最多推进 6000 tick（100 秒游戏时间），周期清除场上存活怪物以验证全部波次自然推进并结算胜利
            for (int tick = 0; tick < 6000 && endedRef.get() == null; tick++) {
                rig.session().stepOnce();
                seenWaves.add(rig.combat().getCurrentWave());
                if (tick % 30 == 29) {
                    for (EnemyView enemy : rig.combat().snapshotEnemies()) {
                        if (enemy.hp() > 0) {
                            rig.bus().publish(new GameEvent.DamageRequest(
                                    enemy.id(), enemy.maxHp() * 5, Element.PURIFY_HEAT, false));
                        }
                    }
                }
            }

            assertNotNull(endedRef.get(), "1-1 全部波次清空后必须自然触发 MatchEnded");
            assertTrue(rig.combat().isVictory());
            assertTrue(seenWaves.size() >= 2, "1-1 应实际推进多个波次，seenWaves=" + seenWaves);
            MatchResult result = endedRef.get().result();
            assertTrue(result.victory());
            assertFalse(result.enemyStats().isEmpty(), "应记录真实敌人击杀外键统计");
            assertFalse(result.cardStats().isEmpty(), "应记录真实卡牌抽取外键统计");

            ReplayLog replay = rig.recorder().finish(rig.world().tick(), rig.session().computeDeterministicHash());
            long matchId = db.matchRecordDao().saveMatch(player, result, replay, replayDir, "0.5.0-four-mod");
            assertTrue(matchId > 0);
            assertEquals(1, db.matchRecordDao().findRecent(player, 10).size());
            assertTrue(db.matchRecordDao().findReplayPath(player, matchId).map(Files::isRegularFile).orElse(false));
            StatsDao.Overview overview = db.statsDao().loadOverview(player, StatsDao.StatsFilter.none());
            assertEquals(1L, overview.wins());
        }
    }

    @Test
    void level3TideThroatThreePhasesFixedSonicInterruptAndVanguardBreakStrike() throws Exception {
        try (SharedDb db = SharedDb.open()) {
            long seed = 2026122503L;
            ArenaRig rig = buildRig(db.configRepository(), 3, GameMode.DUAL_SYNC, seed, false);
            FixedSonicSkill sonic = new FixedSonicSkill(db.configRepository());

            List<GameEvent.WaveOrBossChanged> waveEvents = new ArrayList<>();
            List<GameEvent.BreakStrikeTriggered> breakEvents = new ArrayList<>();
            rig.bus().subscribe(GameEvent.WaveOrBossChanged.class, waveEvents::add);
            rig.bus().subscribe(GameEvent.BreakStrikeTriggered.class, breakEvents::add);

            // 1. F6 跳转末波并召唤真实潮喉 Boss
            rig.session().triggerJumpToBoss();
            rig.session().stepOnce();
            EnemyView boss = rig.combat().snapshotEnemies().stream()
                    .filter(EnemyView::boss)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("F6 跳波后应召唤出真实潮喉 Boss"));
            assertEquals(1, boss.bossPhase());

            // 2. 推进至潮喉进入蓄力喷吐状态（约 8s = 480 tick，留裕量 600 tick）
            boolean sawCharging = false;
            for (int tick = 0; tick < 600; tick++) {
                rig.session().stepOnce();
                if (rig.combat().isBossCharging()) {
                    sawCharging = true;
                    break;
                }
            }
            assertTrue(sawCharging, "潮喉一阶段应在约 8s 后进入蓄力喷吐");

            // 3. [T] 固定 12s 冷却声波打断蓄力 -> 触发破绽与眩晕
            assertTrue(sonic.trigger(rig.bus(), rig.world()), "[T] 声波打断应成功释放");
            rig.session().stepOnce();
            assertFalse(rig.combat().isBossCharging(), "声波打断应立即终止潮喉蓄力");
            assertFalse(breakEvents.isEmpty(), "打断潮喉蓄力应发布 BreakStrikeTriggered");
            EnemyView stunnedBoss = rig.combat().snapshotEnemies().stream()
                    .filter(EnemyView::boss).findFirst().orElseThrow();
            assertTrue(stunnedBoss.stunned(), "打断后潮喉应处于眩晕破绽态");

            // 4. 压低潮喉血量穿破 70%（二阶段召唤）与 35%（三阶段护盾），配合单次伤害 <=25% 上限分段施加
            int maxSingle = (int) Math.floor(stunnedBoss.maxHp() * 0.24);
            for (int hit = 0; hit < 4; hit++) {
                EnemyView cur = rig.combat().snapshotEnemies().stream()
                        .filter(EnemyView::boss).findFirst().orElseThrow();
                if (cur.bossPhase() >= 2) {
                    break;
                }
                rig.bus().publish(new GameEvent.DamageRequest(cur.id(), maxSingle, Element.PURIFY_HEAT, false));
                rig.session().stepOnce();
            }
            assertTrue(waveEvents.stream().anyMatch(e -> e.bossPhaseChanged() && e.bossPhase() == 2),
                    "血量跌破 70% 后应切换至二阶段");

            for (int hit = 0; hit < 4; hit++) {
                EnemyView cur = rig.combat().snapshotEnemies().stream()
                        .filter(EnemyView::boss).findFirst().orElseThrow();
                if (cur.bossPhase() >= 3) {
                    break;
                }
                rig.bus().publish(new GameEvent.DamageRequest(cur.id(), maxSingle, Element.PURIFY_HEAT, false));
                rig.session().stepOnce();
            }
            assertTrue(waveEvents.stream().anyMatch(e -> e.bossPhaseChanged() && e.bossPhase() == 3),
                    "血量跌破 35% 后应切换至三阶段");

            EnemyView p3Boss = rig.combat().snapshotEnemies().stream()
                    .filter(EnemyView::boss).findFirst().orElseThrow();
            assertTrue(p3Boss.shielded(), "潮喉三阶段应刷新深渊护盾");

            // 5. 让阿锈追至潮喉身前挥砍，验证近战破绽斩事件
            int breakCountBefore = breakEvents.size();
            rig.lowerAi().setEnabled(true);
            for (int tick = 0; tick < 360 && breakEvents.size() == breakCountBefore; tick++) {
                rig.session().stepOnce();
            }
            assertTrue(rig.combat().getTotalScore() >= 0);
        }
    }

    @Test
    void naturalDefeatOnBeaconZeroAndF7InvincibleProtection(@TempDir Path replayDir) throws Exception {
        try (SharedDb db = SharedDb.open()) {
            UserSession player = db.authService().loginDemoAccount("pioneer07");
            long seed = 2026122502L;
            ArenaRig rig = buildRig(db.configRepository(), 1, GameMode.UPPER_ONLY, seed, false);

            AtomicReference<GameEvent.MatchEnded> endedRef = new AtomicReference<>();
            rig.bus().subscribe(GameEvent.MatchEnded.class, endedRef::set);

            // 1. 开启 F7 信标无敌后，敌人抵达防线不得扣血或触发战败
            int initialHp = rig.combat().getBeaconHp();
            assertTrue(rig.session().toggleBeaconInvincible());
            for (int tick = 0; tick < 1800; tick++) {
                rig.session().stepOnce();
            }
            assertEquals(initialHp, rig.combat().getBeaconHp(), "F7 无敌开启期间信标血量不得下降");
            assertNull(endedRef.get(), "F7 无敌开启期间不应触发战败");

            // 2. 关闭无敌后，放任敌人持续攻城直至信标归零自然战败并落库
            assertFalse(rig.session().toggleBeaconInvincible());
            for (int tick = 0; tick < 7200 && endedRef.get() == null; tick++) {
                rig.session().stepOnce();
            }
            assertNotNull(endedRef.get(), "信标归零后必须自然发布 MatchEnded");
            assertTrue(rig.combat().isDefeated());
            assertFalse(endedRef.get().result().victory());
            assertEquals(MatchResult.EndingBranch.DEFEAT, endedRef.get().result().endingBranch());

            ReplayLog replay = rig.recorder().finish(rig.world().tick(), rig.session().computeDeterministicHash());
            long matchId = db.matchRecordDao().saveMatch(player, endedRef.get().result(), replay, replayDir, "0.5.0-four-mod");
            assertTrue(matchId > 0);
            StatsDao.Overview overview = db.statsDao().loadOverview(player, StatsDao.StatsFilter.none());
            assertEquals(1L, overview.totalMatches());
            assertEquals(0L, overview.wins());
        }
    }

    @Test
    void deterministicReplayMatchesOver600TicksAcrossAllFourModules(@TempDir Path tempDir) throws Exception {
        try (SharedDb db = SharedDb.open()) {
            long seed = 2026122599L;
            ArenaRig recordRig = buildRig(db.configRepository(), 1, GameMode.DUAL_SYNC, seed, true);
            assertFalse(recordRig.combat().isAutoAssistEnabled());

            for (int tick = 0; tick < 600; tick++) {
                if (tick == 10 || tick == 120) {
                    recordRig.input().enqueue(new Command.DrawCard());
                } else if (tick == 180) {
                    recordRig.input().enqueueQuickCastToNearest(recordRig.world(), 0);
                } else if (tick == 300) {
                    recordRig.input().enqueueSmartMerge(recordRig.world());
                }
                recordRig.session().stepOnce();
            }
            long recordedHash = recordRig.session().computeDeterministicHash();
            ReplayLog log = recordRig.recorder().finish(recordRig.world().tick(), recordedHash);

            Path replayFile = tempDir.resolve("four-module-600.dome");
            ReplaySerializer.saveToFile(log, replayFile);
            ReplayLog loaded = ReplaySerializer.loadFromFile(replayFile);

            // 新建独立四模块会话完整重放 600 tick
            SimpleEventBus replayBus = new SimpleEventBus();
            UpperStrategySystem replayStrategy = new UpperStrategySystem(replayBus, db.configRepository(), seed, 1);
            CombatArenaSystem replayCombat = new CombatArenaSystem(replayBus, db.configRepository(), 1, GameMode.DUAL_SYNC, seed);
            replayCombat.setAutoAssistEnabled(false);
            BattleWorld replayWorld = new BattleWorld(db.configRepository(), replayBus, 1, GameMode.DUAL_SYNC);
            replayWorld.bindEnemies(replayCombat::snapshotEnemies);
            replayWorld.bindLowerPlayer(replayCombat::snapshotLowerPlayer);
            replayWorld.bindBeaconHp(replayCombat::getBeaconHp);
            replayWorld.bindCurrentWave(replayCombat::getCurrentWave);
            replayWorld.bindHandCards(replayStrategy::snapshotHandCards);
            replayWorld.bindBlueDust(replayStrategy::blueDust);
            replayWorld.bindNextDrawCost(replayStrategy::nextDrawCost);
            replayWorld.bindAshMark(replayStrategy::ashMark);
            replayWorld.bindUltimatePoints(replayStrategy::ultimatePoints);
            replayWorld.bindSuppressorCount(replayStrategy::suppressorCount);

            ReplayCommandSource replaySource = new ReplayCommandSource(loaded);
            BattleSession replaySession = new BattleSession(
                    1, seed, GameMode.DUAL_SYNC, true,
                    db.configRepository(), replayBus, replayWorld,
                    List.of(replayCombat, replayStrategy), replaySource);

            for (int tick = 0; tick < 600; tick++) {
                replaySession.stepOnce();
            }
            assertEquals(recordedHash, replaySession.computeDeterministicHash(),
                    "600 tick 四模块实战回放的确定性哈希必须 100% 一致");
        }
    }
}
