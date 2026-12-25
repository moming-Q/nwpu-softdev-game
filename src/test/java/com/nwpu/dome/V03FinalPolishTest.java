package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.CommandSource;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.combat.ArenaHazardZone;
import com.nwpu.dome.combat.BeaconManager;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.EnemyCombatSystem;
import com.nwpu.dome.combat.EnemyEntity;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.ProjectileManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.LowerAutoAssistCommandSource;
import com.nwpu.dome.engine.ProceduralSfxSynthesizer;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.replay.ReplaySerializer;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.AuthService;
import com.nwpu.dome.system.ConfigAdminService;
import com.nwpu.dome.system.DatabaseBootstrap;
import com.nwpu.dome.system.OperationLogDao;
import com.nwpu.dome.system.SQLiteConfigRepository;
import com.nwpu.dome.system.UserSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 《地穹之上》v0.3 封冻前终极施工验收测试（覆盖 A1–A7）。
 */
class V03FinalPolishTest {

    private static CardView card(int slot, int defId, String name, int level, boolean awaitingBranch) {
        return new CardView(slot, defId, name, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, level, 1, awaitingBranch);
    }

    @Test
    void a1LeftRightSplitSpaceHoldScrollDebounceSafeMergeAndStarterCards() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.DUAL_SYNC);
        LocalInputCommandSource input = new LocalInputCommandSource();

        // 1. Space 按住持续三段斩（按下立刻 1 次，按住每 6 tick 补 1 次）
        input.setAttackHeld(true);
        assertTrue(input.hasManualLowerInput());
        List<Command> tick0 = input.poll(world, 0);
        assertTrue(tick0.stream().anyMatch(c -> c instanceof Command.Attack));
        assertTrue(input.poll(world, 2).stream().noneMatch(c -> c instanceof Command.Attack));
        assertTrue(input.poll(world, 6).stream().anyMatch(c -> c instanceof Command.Attack));
        input.setAttackHeld(false);
        assertFalse(input.hasManualLowerInput());

        // 2. 滚轮 120ms 防抖单步切牌
        List<CardView> hand = List.of(
                card(0, 101, "热熔 I", 1, false),
                card(1, 102, "孢子 I", 1, false),
                card(2, 103, "声波 I", 1, false)
        );
        input.setSelectedCardSlot(0);
        long t0 = 1_000_000_000L;
        assertEquals(1, input.scrollSelectedSlot(hand, 1, t0));
        // 50ms 内再次滚动必须被防抖忽略
        assertEquals(1, input.scrollSelectedSlot(hand, 1, t0 + 50_000_000L));
        // 130ms 后允许再步进 1 张
        assertEquals(2, input.scrollSelectedSlot(hand, 1, t0 + 130_000_000L));
        // 260ms 后反向绕回
        assertEquals(1, input.scrollSelectedSlot(hand, -1, t0 + 260_000_000L));

        // 3. 激战优先且仅自动合成 1→2 对子，跳过 2→3 分支对子
        List<CardView> mixed = List.of(
                card(0, 201, "热熔 II", 2, false),
                card(1, 201, "热熔 II", 2, false),
                card(2, 102, "孢子 I", 1, false),
                card(3, 102, "孢子 I", 1, false)
        );
        assertTrue(LocalInputCommandSource.hasSafeLevel1MergePair(mixed));
        assertTrue(LocalInputCommandSource.hasLevel2MergePair(mixed));
        assertEquals(Optional.of(new Command.MergeCard(2, 3)),
                LocalInputCommandSource.findSmartMergeCommand(mixed, false));

        List<CardView> onlyL2 = List.of(
                card(0, 201, "热熔 II", 2, false),
                card(1, 201, "热熔 II", 2, false)
        );
        assertTrue(LocalInputCommandSource.findSmartMergeCommand(onlyL2, false).isEmpty());
        assertEquals(Optional.of(new Command.MergeCard(0, 1)),
                LocalInputCommandSource.findSmartMergeCommand(onlyL2, true));

        // 4. 开局免费发 2 张 1 级起手牌（不扣蓝尘、不涨价）
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 2026L, 1);
        strategy.setAutoSortEnabled(true);
        int dustBefore = strategy.blueDust();
        int costBefore = strategy.nextDrawCost();
        assertEquals(2, strategy.grantStarterCards(2));
        assertEquals(2, strategy.handSize());
        assertEquals(dustBefore, strategy.blueDust());
        assertEquals(costBefore, strategy.nextDrawCost());
        for (CardView cv : strategy.snapshotHandCards()) {
            assertEquals(1, cv.level());
        }
    }

    @Test
    void a1TabTacticalFreezePauseExecutesMergeDeterministicallyWithZeroDrift() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 777L, 1);
        strategy.setAutoSortEnabled(true);
        strategy.grantStarterCards(4);

        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.UPPER_ONLY);
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);

        LocalInputCommandSource input = new LocalInputCommandSource();
        ReplayRecorder recorder = new ReplayRecorder((w, tick) -> {
            return input.pollTacticalPauseCommands();
        }, 1, 777L, GameMode.UPPER_ONLY);
        BattleSession session = new BattleSession(1, 777L, GameMode.UPPER_ONLY, false,
                config, bus, world, List.of(strategy), recorder);

        session.stepOnce();
        long tickBeforeFreeze = world.tick();
        session.setTacticalPaused(true);
        assertTrue(session.isTacticalPaused());
        assertTrue(session.getLoop().isPaused());

        // 冻结期间 advance(0.1) 不推进 tick
        assertEquals(0, session.advance(0.1));
        assertEquals(tickBeforeFreeze, world.tick());

        // 冻结期间抽卡指令即时生效且记录在当前 tick
        input.enqueue(new Command.DrawCard());
        assertEquals(1, session.flushTacticalPauseCommands());
        assertEquals(tickBeforeFreeze, world.tick());
        assertEquals(5, strategy.handSize());

        session.setTacticalPaused(false);
        assertFalse(session.getLoop().isPaused());
    }

    @Test
    void a2BinaryProjectilesNeutralizeDustRewardParryRadiusAttackTokensAndBeaconShield() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository config = new InMemoryConfigRepository();
        EnemyCombatSystem enemies = new EnemyCombatSystem(bus, config);
        BeaconManager beacon = new BeaconManager(bus, 100);
        beacon.enableProjectileShield(true);
        LowerPlayerController player = new LowerPlayerController(bus, config, GameMode.DUAL_SYNC);
        player.setEnhancedMode(true);
        ProjectileManager pm = new ProjectileManager(bus);

        AtomicInteger neutralized = new AtomicInteger(0);
        AtomicInteger dustFromClear = new AtomicInteger(0);
        ProjectileManager.HitCallbacks cb = new ProjectileManager.HitCallbacks() {
            @Override public void onParryReflected(double x, double y) {}
            @Override public void onPerfectDodge(double x, double y) {}
            @Override public boolean onPlayerHit(int damage, double sourceX) { return player.applyDamage(damage, sourceX); }
            @Override public void onMeteorDetonated(double x, double y, double radius, int damage) {}
            @Override public void onProjectileNeutralized(double x, double y, boolean reflected) {
                neutralized.incrementAndGet();
                dustFromClear.addAndGet(CombatArenaSystem.PROJECTILE_NEUTRALIZE_DUST_REWARD);
            }
        };

        // 1. 圆弹在 115px 弹反半径内被 3x 反弹并爆 +3 蓝尘；尖弹不可弹反
        assertTrue(player.tryTriggerParryGuard());
        pm.spawn(ProjectileManager.Kind.ENEMY_SCORCH, player.getX() + 100.0, player.getY() - 12.0,
                -10.0, 0.0, 8.0, 20, 1, Element.PURIFY_HEAT, 3.0);
        pm.update(0.016, player, List.of(), beacon, null, cb);
        assertEquals(1, neutralized.get());
        assertEquals(3, dustFromClear.get());
        assertEquals(ProjectileManager.Kind.REFLECTED_ORB, pm.getActiveProjectilesSnapshot().getFirst().getKind());

        pm.clear();
        assertTrue(pm.spawn(ProjectileManager.Kind.ENEMY_NEEDLE, player.getX() + 40.0, player.getY() - 12.0,
                -100.0, 0.0, 6.0, 10, 1, Element.SPORE_SLOW, 3.0).getCategory() == ProjectileManager.ShapeCategory.SHARP_LINE);
        assertFalse(pm.getActiveProjectilesSnapshot().getFirst().isParryable());

        // 2. 0.55s 预瞄锁定线倒计时后发射高速尖弹
        pm.clear();
        pm.spawnLineAimTelegraph(800.0, 340.0, 400.0, 500.0, 9, ProjectileManager.DEFAULT_MOTH_AIM_SECONDS);
        assertEquals(1, pm.getActiveAimCount());
        pm.update(0.50, player, List.of(), beacon, null, cb);
        assertEquals(1, pm.getActiveAimCount());
        pm.update(0.08, player, List.of(), beacon, null, cb);
        assertEquals(0, pm.getActiveAimCount());
        assertEquals(1, pm.getActiveCount());
        assertEquals(ProjectileManager.Kind.ENEMY_NEEDLE, pm.getActiveProjectilesSnapshot().getFirst().getKind());

        // 3. 气浪反弹圆弹 / 声波消除圆弹，每颗爆 +3 蓝尘
        pm.clear();
        neutralized.set(0);
        dustFromClear.set(0);
        EnemyEntity dummy = enemies.spawnEnemy(1, 700.0, 508.0, 18.0);
        pm.spawnArcAcid(600.0, 460.0, 520.0, 508.0, 8, 0.0);
        pm.spawnArcShell(640.0, 440.0, 540.0, 508.0, 10, 0.0);
        assertEquals(2, pm.reflectRoundInRadius(620.0, 450.0, 180.0, List.of(dummy), cb));
        assertEquals(6, dustFromClear.get());

        pm.spawnArcAcid(600.0, 460.0, 520.0, 508.0, 8, 0.0);
        assertEquals(1, pm.clearRoundInRadius(600.0, 460.0, 120.0, cb));
        assertEquals(9, dustFromClear.get());

        // 4. 信标 1 层 10s 自动恢复被动防流弹护盾
        assertTrue(beacon.hasProjectileShield());
        assertTrue(beacon.tryAbsorbProjectile());
        assertFalse(beacon.hasProjectileShield());
        assertEquals(BeaconManager.PROJECTILE_SHIELD_REGEN_SECONDS, beacon.getProjectileShieldCooldown(), 0.01);
        beacon.updateSiege(10.05, List.of(), null);
        assertTrue(beacon.hasProjectileShield());

        // 5. 攻击令牌上限：指挥官/单人=2，双层同控=3
        CombatArenaSystem commanderArena = new CombatArenaSystem(new SimpleEventBus(), config, 1, GameMode.AI_ASSIST_LOWER, 1L);
        CombatArenaSystem dualArena = new CombatArenaSystem(new SimpleEventBus(), config, 1, GameMode.DUAL_SYNC, 1L);
        assertEquals(2, commanderArena.getMaxAttackTokens());
        assertEquals(3, dualArena.getMaxAttackTokens());
    }

    @Test
    void a4AshMarkBipolarEffectsAndA3ResonanceBeamAndLowWarnSfx() {
        SimpleEventBus bus = new SimpleEventBus();
        ConfigRepository config = new InMemoryConfigRepository();
        LowerPlayerController player = new LowerPlayerController(bus, config, GameMode.DUAL_SYNC);
        player.setEnhancedMode(true);

        // 白垩净化（0-35）：移速 +8%、冲刺 CD -15%
        assertEquals(LowerPlayerController.MOVE_SPEED * 1.08, player.getEffectiveMoveSpeed(20), 1e-6);
        assertEquals(LowerPlayerController.DASH_COOLDOWN * 0.85, player.getEffectiveDashCooldown(20), 1e-6);
        // 平衡态（36-69）：基础值
        assertEquals(LowerPlayerController.MOVE_SPEED, player.getEffectiveMoveSpeed(50), 1e-6);
        assertEquals(LowerPlayerController.DASH_COOLDOWN, player.getEffectiveDashCooldown(50), 1e-6);
        // 苔庭共生（70-100）：受击无敌帧 +0.10s，敌方预警提前 +0.35s
        assertEquals(LowerPlayerController.HURT_INVULN_SECONDS + 0.10, player.getEffectiveHurtInvulnSeconds(80), 1e-6);

        CombatArenaSystem arena = new CombatArenaSystem(bus, config, 1, GameMode.DUAL_SYNC, 42L);
        arena.enableEnhancedCombatMode();
        BattleWorld lowWorld = new BattleWorld(config, bus, 1, GameMode.DUAL_SYNC);
        lowWorld.bindAshMark(() -> 25);
        BattleWorld highWorld = new BattleWorld(config, bus, 1, GameMode.DUAL_SYNC);
        highWorld.bindAshMark(() -> 82);
        assertEquals(CombatArenaSystem.ENEMY_WINDUP_SECONDS, arena.getEffectiveWindupSeconds(lowWorld), 1e-6);
        assertEquals(CombatArenaSystem.ENEMY_WINDUP_SECONDS + 0.35, arena.getEffectiveWindupSeconds(highWorld), 1e-6);
        assertEquals(ProjectileManager.DEFAULT_MOTH_AIM_SECONDS + 0.35, arena.getEffectiveMothAimSeconds(highWorld), 1e-6);

        // 双层共鸣光弧对象池回收
        GameJuiceManager juice = new GameJuiceManager(new Random(99L));
        juice.spawnResonanceBeam(212, 384, 520, 498, null);
        assertEquals(1, juice.getActiveResonanceBeamCount());
        for (int i = 0; i < 8; i++) {
            juice.update(0.06);
        }
        assertEquals(0, juice.getActiveResonanceBeamCount());

        // 低附魔警告音合成验证
        assertTrue(ProceduralSfxSynthesizer.supportsKey(AudioEngine.SFX_ENCHANT_LOW_WARN));
        assertTrue(ProceduralSfxSynthesizer.synthesizeSamples(AudioEngine.SFX_ENCHANT_LOW_WARN).length > 1000);
    }

    @Test
    void a5ArenaHazardZoneReadsSqliteHotReloadedConfigAcrossThreeLevels() throws Exception {
        String name = "v03_hazard_" + UUID.randomUUID().toString().replace("-", "");
        DatabaseBootstrap db = new DatabaseBootstrap("jdbc:sqlite:file:" + name + "?mode=memory&cache=shared");
        try (Connection keeper = db.openConnection()) {
            db.initializeSchemaAndSeed(keeper);
            AuthService auth = new AuthService(db);
            auth.ensureDefaultAccounts();
            UserSession admin = auth.loginDemoAccount("admin");
            SQLiteConfigRepository repo = new SQLiteConfigRepository(db);
            ConfigAdminService adminService = new ConfigAdminService(db, repo, new OperationLogDao(db));

            // 验证 data.sql 种子默认已落库
            ArenaHazardZone z1 = new ArenaHazardZone(1, repo);
            ArenaHazardZone z2 = new ArenaHazardZone(2, repo);
            ArenaHazardZone z3 = new ArenaHazardZone(3, repo);
            assertEquals(0.55, z1.gravityScaleAt(640.0), 1e-6);
            assertEquals(1.0, z1.gravityScaleAt(300.0), 1e-6);
            assertEquals(1.35, z2.dashSpeedScaleAt(800.0), 1e-6);
            assertEquals(1.0, z2.dashSpeedScaleAt(300.0), 1e-6);
            assertEquals(14.0, z3.getSandtideInterval(), 1e-6);

            // 1-3 沙潮预警提前 +0.35s（灰纹 >= 70）
            assertFalse(z3.update(12.5, 80));
            assertTrue(z3.isSandtideWarningActive(), "灰纹 >= 70 时应在 12.45s 就提前亮起沙潮预警");
            assertTrue(z3.update(1.6, 80));
            assertEquals(1, z3.getSandtideTriggeredCount());

            // 模拟 M4 管理后台热更新 -> 下一局立即生效
            adminService.saveGlobalConfig(admin, new ConfigAdminService.GlobalConfigRow(
                    ArenaHazardZone.KEY_L1_UPDRAFT_GRAVITY, "0.40", "热更新测试"));
            ArenaHazardZone updatedZ1 = new ArenaHazardZone(1, repo);
            assertEquals(0.40, updatedZ1.gravityScaleAt(640.0), 1e-6);
        }
    }

    @Test
    void a6CommanderMode600TickReplayWithAutoParryMatchesDeterministically(@TempDir Path tempDir) throws Exception {
        long seed = 2026122577L;
        InMemoryConfigRepository config = new InMemoryConfigRepository();

        ReplayLog savedLog;
        long recordedHash;
        {
            SimpleEventBus bus = new SimpleEventBus();
            UpperStrategySystem strategy = new UpperStrategySystem(bus, config, seed, 1);
            strategy.setAutoSortEnabled(true);
            strategy.setEnhancedPacingEnabled(true);
            strategy.grantStarterCards(2);
            CombatArenaSystem arena = new CombatArenaSystem(bus, config, 1, GameMode.AI_ASSIST_LOWER, seed);
            arena.setAutoAssistEnabled(false);
            arena.enableEnhancedCombatMode();
            arena.setBlueDustGrantHandler(strategy::grantBonusBlueDust);
            arena.setUltimatePointGrantHandler(strategy::grantUltimatePoints);

            BattleWorld world = new BattleWorld(config, bus, 1, GameMode.AI_ASSIST_LOWER);
            world.bindEnemies(arena::snapshotEnemies);
            world.bindLowerPlayer(arena::snapshotLowerPlayer);
            world.bindBeaconHp(arena::getBeaconHp);
            world.bindCurrentWave(arena::getCurrentWave);
            world.bindHandCards(strategy::snapshotHandCards);
            world.bindBlueDust(strategy::blueDust);
            world.bindNextDrawCost(strategy::nextDrawCost);
            world.bindAshMark(strategy::ashMark);
            world.bindUltimatePoints(strategy::ultimatePoints);
            world.bindSuppressorCount(strategy::suppressorCount);

            LowerAutoAssistCommandSource ai = new LowerAutoAssistCommandSource(true);
            ai.setProjectileThreatSupplier(() -> arena.snapshotHostileProjectileThreats().stream()
                    .map(t -> new LowerAutoAssistCommandSource.ProjectileThreat(t.x(), t.y(), t.parryable(), t.groundWave()))
                    .toList());
            LocalInputCommandSource user = new LocalInputCommandSource();
            CommandSource combined = (w, tick) -> {
                List<Command> p = user.poll(w, tick);
                List<Command> a = ai.poll(w, tick);
                if (p.isEmpty()) return a;
                if (a.isEmpty()) return p;
                List<Command> merged = new ArrayList<>(p.size() + a.size());
                merged.addAll(p);
                merged.addAll(a);
                return List.copyOf(merged);
            };
            ReplayRecorder recorder = new ReplayRecorder(combined, 1, seed, GameMode.AI_ASSIST_LOWER);
            BattleSession session = new BattleSession(1, seed, GameMode.AI_ASSIST_LOWER, false,
                    config, bus, world, List.of(arena, strategy), recorder);

            for (int tick = 0; tick < 600; tick++) {
                if (tick == 120) {
                    user.enqueue(new Command.CastCard(0, world.lower().x(), world.lower().y(), true));
                } else if (tick == 240) {
                    user.enqueue(new Command.DrawCard());
                } else if (tick == 360) {
                    user.enqueueSmartMerge(world, false);
                }
                session.stepOnce();
            }
            recordedHash = session.computeDeterministicHash();
            savedLog = recorder.finish(world.tick(), recordedHash);
        }

        Path file = tempDir.resolve("commander-600.dome");
        ReplaySerializer.saveToFile(savedLog, file);
        ReplayLog loaded = ReplaySerializer.loadFromFile(file);

        // 独立重建指挥官模式会话并完整重放 600 tick
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, seed, 1);
        strategy.setAutoSortEnabled(true);
        strategy.setEnhancedPacingEnabled(true);
        strategy.grantStarterCards(2);
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, 1, GameMode.AI_ASSIST_LOWER, seed);
        arena.setAutoAssistEnabled(false);
        arena.enableEnhancedCombatMode();
        arena.setBlueDustGrantHandler(strategy::grantBonusBlueDust);
        arena.setUltimatePointGrantHandler(strategy::grantUltimatePoints);

        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.AI_ASSIST_LOWER);
        world.bindEnemies(arena::snapshotEnemies);
        world.bindLowerPlayer(arena::snapshotLowerPlayer);
        world.bindBeaconHp(arena::getBeaconHp);
        world.bindCurrentWave(arena::getCurrentWave);
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);
        world.bindNextDrawCost(strategy::nextDrawCost);
        world.bindAshMark(strategy::ashMark);
        world.bindUltimatePoints(strategy::ultimatePoints);
        world.bindSuppressorCount(strategy::suppressorCount);

        BattleSession replaySession = new BattleSession(1, seed, GameMode.AI_ASSIST_LOWER, true,
                config, bus, world, List.of(arena, strategy), new ReplayCommandSource(loaded));
        for (int tick = 0; tick < 600; tick++) {
            replaySession.stepOnce();
        }
        assertEquals(recordedHash, replaySession.computeDeterministicHash(),
                "指挥官模式 600 tick 确定性回放哈希必须 100% 一致");
    }

    @Test
    void v031ModalChoiceFreezePausesWorldAtZeroSpeedAndFlushesSelectBranch() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 808L, 1);
        strategy.setAutoSortEnabled(true);
        strategy.setEnhancedPacingEnabled(true);

        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.UPPER_ONLY);
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);

        LocalInputCommandSource input = new LocalInputCommandSource();
        ReplayRecorder recorder = new ReplayRecorder((w, tick) -> input.pollTacticalPauseCommands(),
                1, 808L, GameMode.UPPER_ONLY);
        BattleSession session = new BattleSession(1, 808L, GameMode.UPPER_ONLY, false,
                config, bus, world, List.of(strategy), recorder);

        session.stepOnce();
        long tickBeforeModal = world.tick();
        session.setModalChoicePaused(true);
        assertTrue(session.isModalChoicePaused());
        assertTrue(session.isAnyTacticalFreezeActive());
        assertTrue(session.getLoop().isPaused());

        // 弹窗 0.0x 冻结期间，无论经过多少帧，逻辑 tick 与世界时间都不再前进
        assertEquals(0, session.advance(0.25));
        assertEquals(tickBeforeModal, world.tick());

        // 冻结期间允许即时执行上层抽卡/合成/选分支策略指令，且不推进物理 tick
        input.enqueue(new Command.DrawCard());
        assertEquals(1, session.flushTacticalPauseCommands());
        assertEquals(tickBeforeModal, world.tick());
        assertEquals(1, strategy.handSize());

        // 弹窗关闭后恢复运行
        session.setModalChoicePaused(false);
        assertFalse(session.isAnyTacticalFreezeActive());
        assertFalse(session.getLoop().isPaused());
        assertTrue(session.advance(FixedStepLoop.FIXED_DT) >= 1);
    }
}
