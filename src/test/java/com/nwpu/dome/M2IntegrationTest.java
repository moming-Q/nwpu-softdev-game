package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedSonicSkill;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SandboxTargetBridge;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.StoryOverlay;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.replay.ReplayLog;
import com.nwpu.dome.replay.ReplayRecorder;
import com.nwpu.dome.replay.ReplaySerializer;
import com.nwpu.dome.strategy.UpperStrategySystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1 × M2 联调无头单元测试：覆盖世界视图绑定、完整卡牌生命周期、靶场桥接、
 * 固定 12 秒声波打断、章节静态剧情覆盖层以及真实上层策略的确定性回放零漂移验证。
 */
class M2IntegrationTest {

    private static void bindStrategyWorld(BattleWorld world,
                                          UpperStrategySystem strategy,
                                          SandboxTargetBridge targetBridge) {
        if (targetBridge != null) {
            world.bindEnemies(targetBridge::snapshotEnemies);
            world.bindLowerPlayer(targetBridge::snapshotLowerPlayer);
        } else {
            world.bindEnemies(List::of);
            world.bindLowerPlayer(PlayerView::inactive);
        }
        world.bindHandCards(strategy::snapshotHandCards);
        world.bindBlueDust(strategy::blueDust);
        world.bindNextDrawCost(strategy::nextDrawCost);
        world.bindAshMark(strategy::ashMark);
        world.bindUltimatePoints(strategy::ultimatePoints);
        world.bindSuppressorCount(strategy::suppressorCount);
    }

    private static void ensureBlueDust(SimpleEventBus bus, BattleWorld world, int minDust) {
        int guard = 0;
        while (world.blueDust() < minDust && guard++ < 20) {
            bus.publish(new GameEvent.EnemyKilled(900 + guard, 1, 640.0, 460.0, 120, 0, false));
        }
    }

    @Test
    void upperStrategyBindsAllWorldViewSuppliersAndRunsFullCardLifecycle() {
        InMemoryConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 20261223L, 1);
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.UPPER_ONLY);
        bindStrategyWorld(world, strategy, null);

        List<GameEvent.AreaEffectRequest> areaRequests = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, areaRequests::add);

        assertEquals(strategy.blueDust(), world.blueDust());
        assertEquals(20, world.nextDrawCost());
        assertEquals(strategy.ashMark(), world.ashMark());
        assertEquals(0, world.ultimatePoints());
        assertEquals(strategy.suppressorCount(), world.suppressorCount());

        // 1. 首次抽牌验证紧急补给固定 20 蓝尘扣减且不进入冷却
        int dustBeforeDraw = world.blueDust();
        strategy.handle(new Command.DrawCard(), world);
        assertEquals(dustBeforeDraw - 20, world.blueDust());
        assertEquals(strategy.blueDust(), world.blueDust());
        assertEquals(20, world.nextDrawCost());
        assertEquals(1, world.handCards().size());
        assertEquals(0.0, strategy.getEmergencySupplyCooldownRemaining(), 1e-9);
        ensureBlueDust(bus, world, 40);
        strategy.handle(new Command.DrawCard(), world);
        assertEquals(2, world.handCards().size(), "抽牌无冷却，可立即再次抽取");

        // 2. 通过 EnemyKilled 补足蓝尘，推进冷却并循环抽牌直至合成 1 -> 2 级并验证大招点数增加
        int ultimateBeforeMerge = world.ultimatePoints();
        boolean mergedToLevel2 = false;
        for (int attempt = 0; attempt < 24 && !mergedToLevel2; attempt++) {
            List<CardView> hand = world.handCards();
            int fromSlot = -1;
            int toSlot = -1;
            for (int i = 0; i < hand.size() && fromSlot < 0; i++) {
                CardView a = hand.get(i);
                if (a.level() != 1 || a.awaitingBranchChoice()) {
                    continue;
                }
                for (int j = i + 1; j < hand.size(); j++) {
                    CardView b = hand.get(j);
                    if (b.level() == 1 && !b.awaitingBranchChoice() && a.cardDefId() == b.cardDefId()) {
                        fromSlot = a.slotIndex();
                        toSlot = b.slotIndex();
                        break;
                    }
                }
            }
            if (fromSlot >= 0) {
                strategy.handle(new Command.MergeCard(fromSlot, toSlot), world);
                mergedToLevel2 = world.handCards().stream().anyMatch(c -> c.level() == 2);
                break;
            }
            if (hand.size() >= 6) {
                strategy.handle(new Command.CastCard(hand.getFirst().slotIndex(), 640.0, 480.0, false), world);
            } else {
                ensureBlueDust(bus, world, world.nextDrawCost() + 20);
                strategy.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
                strategy.handle(new Command.DrawCard(), world);
            }
        }
        assertTrue(mergedToLevel2, "应确定性触发至少一次 1->2 级合成");
        assertTrue(world.ultimatePoints() > ultimateBeforeMerge, "合成后 world.ultimatePoints() 应增加");
        assertEquals(strategy.ultimatePoints(), world.ultimatePoints());

        // 3. 施放一张带灰纹增减的卡牌，验证灰纹同步与 AreaEffectRequest 广播
        CardView cardWithAshDelta = null;
        for (int attempt = 0; attempt < 24 && cardWithAshDelta == null; attempt++) {
            cardWithAshDelta = world.handCards().stream()
                    .filter(c -> !c.awaitingBranchChoice() && c.faction() != EcologyFaction.NEUTRAL)
                    .findFirst()
                    .orElse(null);
            if (cardWithAshDelta != null) {
                break;
            }
            if (world.handCards().size() >= 6) {
                strategy.handle(new Command.CastCard(world.handCards().getFirst().slotIndex(), 640.0, 480.0, false), world);
            } else {
                ensureBlueDust(bus, world, world.nextDrawCost() + 20);
                strategy.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
                strategy.handle(new Command.DrawCard(), world);
            }
        }
        assertNotNull(cardWithAshDelta, "应取得至少一张非中立派系卡牌以验证灰纹变化");

        int ashBeforeCast = world.ashMark();
        int areaCountBeforeCast = areaRequests.size();
        strategy.handle(new Command.CastCard(cardWithAshDelta.slotIndex(), 640.0, 480.0, false), world);
        assertEquals(areaCountBeforeCast + 1, areaRequests.size(), "施放卡牌应发布 AreaEffectRequest");
        assertEquals(strategy.ashMark(), world.ashMark(), "施放后 world.ashMark() 应与策略系统同步");
        assertNotEquals(ashBeforeCast, world.ashMark(), "施放非中立牌应真实改变灰纹值");

        // 4. 确保灰纹 > 0 后使用抑制剂，验证数量减 1 且灰纹下降
        for (int attempt = 0; attempt < 24 && world.ashMark() == 0; attempt++) {
            CardView mossCard = world.handCards().stream()
                    .filter(c -> !c.awaitingBranchChoice() && c.faction() == EcologyFaction.MOSS_SYMBIOSIS)
                    .findFirst()
                    .orElse(null);
            if (mossCard != null) {
                strategy.handle(new Command.CastCard(mossCard.slotIndex(), 640.0, 480.0, false), world);
            } else if (world.handCards().size() >= 6) {
                strategy.handle(new Command.CastCard(world.handCards().getFirst().slotIndex(), 640.0, 480.0, false), world);
            } else {
                ensureBlueDust(bus, world, world.nextDrawCost() + 20);
                strategy.update(UpperStrategySystem.EMERGENCY_SUPPLY_COOLDOWN_SECONDS, world);
                strategy.handle(new Command.DrawCard(), world);
            }
        }
        assertTrue(world.ashMark() > 0, "测试抑制剂前灰纹值应大于 0");

        int suppressorBefore = world.suppressorCount();
        int ashBeforeSuppressor = world.ashMark();
        strategy.handle(new Command.UseSuppressor(), world);
        assertEquals(suppressorBefore - 1, world.suppressorCount(), "使用抑制剂后剩余数量应减 1");
        assertEquals(strategy.suppressorCount(), world.suppressorCount());
        assertTrue(world.ashMark() < ashBeforeSuppressor, "使用抑制剂后灰纹值应下降");
        assertEquals(strategy.ashMark(), world.ashMark());
    }

    @Test
    void sandboxTargetBridgeDamagesControlsAndRewardsBlueDust() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        UpperStrategySystem strategy = new UpperStrategySystem(bus, config, 20261223L, 1);
        SandboxTargetBridge targetBridge = new SandboxTargetBridge(bus, config, 1, GameMode.UPPER_ONLY);
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.UPPER_ONLY);
        bindStrategyWorld(world, strategy, targetBridge);
        BattleSession session = new BattleSession(
                1,
                20261223L,
                GameMode.UPPER_ONLY,
                false,
                config,
                bus,
                world,
                List.of(strategy, targetBridge),
                new LocalInputCommandSource()
        );

        List<EnemyView> initialEnemies = targetBridge.snapshotEnemies();
        assertEquals(1, initialEnemies.size());
        EnemyView firstTarget = initialEnemies.getFirst();
        assertEquals("灰螨(联调靶)", firstTarget.name());
        int initialBlueDust = strategy.blueDust();

        // 1. 孢子减速
        bus.publish(new GameEvent.AreaEffectRequest(
                firstTarget.x(), firstTarget.y(), 200.0, 5,
                Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 3.0
        ));
        assertTrue(targetBridge.snapshotEnemies().getFirst().slowed(), "SPORE_SLOW 后靶怪应进入减速状态");

        // 2. 声波眩晕
        EnemyView slowedTarget = targetBridge.snapshotEnemies().getFirst();
        bus.publish(new GameEvent.AreaEffectRequest(
                slowedTarget.x(), slowedTarget.y(), 200.0, 5,
                Element.SONIC_STUN, EcologyFaction.NEUTRAL, 2.0
        ));
        assertTrue(targetBridge.snapshotEnemies().getFirst().stunned(), "SONIC_STUN 后靶怪应进入眩晕状态");

        // 3. 击杀靶怪并验证蓝尘奖励与 1.0s (60 tick) 后自动重生
        int targetId = targetBridge.snapshotEnemies().getFirst().id();
        bus.publish(new GameEvent.DamageRequest(targetId, 100, Element.PURIFY_HEAT, false));
        assertTrue(targetBridge.getKillCount() >= 1, "击杀靶怪后 killCount 应至少为 1");
        assertTrue(strategy.blueDust() > initialBlueDust, "击杀靶怪后 UpperStrategySystem 蓝尘应增加");
        assertTrue(targetBridge.snapshotEnemies().isEmpty(), "靶怪死亡等待重生期间快照应为空");

        for (int i = 0; i < 60; i++) {
            session.stepOnce();
        }
        List<EnemyView> respawned = targetBridge.snapshotEnemies();
        assertEquals(1, respawned.size(), "推进 60 tick (1.0s) 后新靶怪应自动重生");
        assertEquals("灰螨(联调靶)", respawned.getFirst().name());
        assertNotEquals(firstTarget.id(), respawned.getFirst().id(), "重生后的靶怪应分配新 ID");
    }

    @Test
    void fixedSonicSkillEnforces12SecondCooldownAndFiresSonicStun() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AreaEffectRequest> captured = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, captured::add);

        BattleWorld level1World = new BattleWorld(config, bus, 1, GameMode.UPPER_ONLY);
        BattleWorld level3World = new BattleWorld(config, bus, 3, GameMode.UPPER_ONLY);
        FixedSonicSkill skill = new FixedSonicSkill(config);

        assertFalse(skill.isAvailableForBattle(1, level1World), "1-1 无 Boss 时不应启用固定声波打断");
        assertTrue(skill.isAvailableForBattle(3, level3World), "1-3 关卡应启用固定声波打断");
        assertTrue(skill.isReady());

        assertTrue(skill.trigger(bus, level3World));
        assertEquals(1, captured.size());
        assertEquals(Element.SONIC_STUN, captured.getFirst().element());
        assertEquals(12.0, skill.getCooldownRemaining(), 1e-9);
        assertFalse(skill.isReady());

        assertFalse(skill.trigger(bus, level3World), "冷却期间再次触发应返回 false");
        assertEquals(1, captured.size(), "冷却期间不应再次发布声波事件");

        skill.update(12.0);
        assertTrue(skill.isReady(), "推进 12.0s 后技能应恢复就绪");
        assertEquals(0.0, skill.getCooldownRemaining(), 1e-9);
    }

    @Test
    void storyOverlayProvidesAllChapterOneIntrosAndEndingOutros() {
        Optional<StoryOverlay.StoryEntry> intro1 = StoryOverlay.forLevelIntro(1);
        Optional<StoryOverlay.StoryEntry> intro2 = StoryOverlay.forLevelIntro(2);
        Optional<StoryOverlay.StoryEntry> intro3 = StoryOverlay.forLevelIntro(3);
        assertTrue(intro1.isPresent() && !intro1.get().body().isBlank());
        assertTrue(intro2.isPresent() && !intro2.get().body().isBlank());
        assertTrue(intro3.isPresent() && !intro3.get().body().isBlank());
        assertTrue(intro2.get().body().contains("害怕"));
        assertTrue(intro3.get().body().contains("潮喉"));
        assertTrue(StoryOverlay.forLevelIntro(99).isEmpty());

        Optional<StoryOverlay.StoryEntry> purifyOutro =
                StoryOverlay.forLevelOutro(3, MatchResult.EndingBranch.PURIFY_DAWN);
        Optional<StoryOverlay.StoryEntry> symbiosisOutro =
                StoryOverlay.forLevelOutro(3, MatchResult.EndingBranch.SYMBIOSIS_GATE);
        Optional<StoryOverlay.StoryEntry> balancedOutro =
                StoryOverlay.forLevelOutro(3, MatchResult.EndingBranch.BALANCED_RETURN);

        assertTrue(purifyOutro.isPresent());
        assertTrue(purifyOutro.get().body().contains("地面不是死地"));
        assertTrue(purifyOutro.get().body().contains("白垩黎明"));

        assertTrue(symbiosisOutro.isPresent());
        assertTrue(symbiosisOutro.get().body().contains("地面不是死地"));
        assertTrue(symbiosisOutro.get().body().contains("苔庭开门"));

        assertTrue(balancedOutro.isPresent());
        assertTrue(balancedOutro.get().body().contains("地面不是死地"));
        assertTrue(balancedOutro.get().body().contains("归穹平衡"));

        assertTrue(StoryOverlay.forLevelOutro(3, MatchResult.EndingBranch.DEFEAT).isEmpty());
        assertTrue(StoryOverlay.forLevelOutro(1, MatchResult.EndingBranch.PURIFY_DAWN).isEmpty());

        StoryOverlay overlay = new StoryOverlay();
        assertFalse(overlay.isVisible());
        assertNull(overlay.getCurrentEntry());

        overlay.show(intro1.get());
        assertTrue(overlay.isVisible());
        assertEquals(intro1.get(), overlay.getCurrentEntry());

        overlay.dismiss();
        assertFalse(overlay.isVisible());
        assertNull(overlay.getCurrentEntry());
    }

    @Test
    void realUpperStrategyReplayMatchesDeterministicHash(@TempDir Path tempDir) throws IOException {
        final int levelId = 1;
        final long seed = 123456L;
        final GameMode mode = GameMode.UPPER_ONLY;
        final int totalTicks = 120;

        // === 录制阶段 ===
        ConfigRepository recConfig = new InMemoryConfigRepository();
        SimpleEventBus recBus = new SimpleEventBus();
        UpperStrategySystem recStrategy = new UpperStrategySystem(recBus, recConfig, seed, levelId);
        SandboxTargetBridge recBridge = new SandboxTargetBridge(recBus, recConfig, levelId, mode);
        BattleWorld recWorld = new BattleWorld(recConfig, recBus, levelId, mode);
        bindStrategyWorld(recWorld, recStrategy, recBridge);

        LocalInputCommandSource localInput = new LocalInputCommandSource();
        ReplayRecorder recorder = new ReplayRecorder(localInput, levelId, seed, mode);
        BattleSession recSession = new BattleSession(
                levelId,
                seed,
                mode,
                false,
                recConfig,
                recBus,
                recWorld,
                List.of(recStrategy, recBridge),
                recorder
        );

        for (int t = 0; t < totalTicks; t++) {
            if (t == 5 || t == 15 || t == 25) {
                localInput.enqueue(new Command.DrawCard());
            } else if (t == 45) {
                localInput.enqueue(new Command.CastCard(0, 960.0, 508.0, false));
            } else if (t == 65) {
                localInput.enqueue(new Command.UseSuppressor());
            }
            recSession.stepOnce();
        }

        long recordedTick = recWorld.tick();
        long recordedHash = recWorld.computeDeterministicHash();
        ReplayLog recordedLog = recorder.finish(recordedTick, recordedHash);
        assertEquals(5, recordedLog.getTotalCommandCount());

        Path replayPath = tempDir.resolve("m2_real_replay.dome");
        ReplaySerializer.saveToFile(recordedLog, replayPath);
        ReplayLog loadedLog = ReplaySerializer.loadFromFile(replayPath);

        // === 重放阶段 ===
        ConfigRepository repConfig = new InMemoryConfigRepository();
        SimpleEventBus repBus = new SimpleEventBus();
        UpperStrategySystem repStrategy = new UpperStrategySystem(repBus, repConfig, loadedLog.getRandomSeed(), loadedLog.getLevelId());
        SandboxTargetBridge repBridge = new SandboxTargetBridge(repBus, repConfig, loadedLog.getLevelId(), loadedLog.getMode());
        BattleWorld repWorld = new BattleWorld(repConfig, repBus, loadedLog.getLevelId(), loadedLog.getMode());
        bindStrategyWorld(repWorld, repStrategy, repBridge);

        ReplayCommandSource replaySource = new ReplayCommandSource(loadedLog);
        BattleSession repSession = new BattleSession(
                loadedLog.getLevelId(),
                loadedLog.getRandomSeed(),
                loadedLog.getMode(),
                true,
                repConfig,
                repBus,
                repWorld,
                List.of(repStrategy, repBridge),
                replaySource
        );

        for (int t = 0; t < totalTicks; t++) {
            repSession.stepOnce();
        }

        assertEquals(recordedTick, repWorld.tick(), "回放终局 tick 必须与录制端 100% 相等");
        assertEquals(recordedHash, repWorld.computeDeterministicHash(), "回放终局哈希必须与录制端 100% 相等");
        assertEquals(loadedLog.getExpectedStateHash(), repWorld.computeDeterministicHash(), "回放终局哈希必须与日志期望哈希 100% 相等");
        assertTrue(replaySource.isFinished(repWorld.tick()));
    }
}
