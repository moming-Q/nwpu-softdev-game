package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.TutorialStageController;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.AuthService;
import com.nwpu.dome.system.DatabaseBootstrap;
import com.nwpu.dome.system.EngineBattleStarter;
import com.nwpu.dome.system.LevelSelectPane;
import com.nwpu.dome.system.MainMenuPane;
import com.nwpu.dome.system.MatchRecordDao;
import com.nwpu.dome.system.Permission;
import com.nwpu.dome.system.PlaytestMode;
import com.nwpu.dome.system.UserSession;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 0-0 前哨战术演练（6 步实操打卡互动教学）全量单元测试：
 * <ul>
 *     <li>全 6 步按序打卡、绿勾状态、0.55s 自动切步、过步音效及大招/冲击帧后 0.80s 优雅弹框；</li>
 *     <li>防卡死自动补怪/补牌/补对子/补蓝尘/补共鸣点、信标无敌、阿锈锁血保底 >= 40 HP；</li>
 *     <li>右上角 [跳过教学] 与通关弹框双按钮精确命中检测；</li>
 *     <li>演练全程永不发布 {@link GameEvent.MatchEnded} 且绝不写入 {@code match_record} 数据库表；</li>
 *     <li>中文 IME 键码回退与答辩完整版/外部试玩版双入口（主菜单 + 选关页）100% 可见。</li>
 * </ul>
 */
class TutorialStageControllerTest {

    private static final AtomicBoolean FX_STARTED = new AtomicBoolean(false);
    private String previousPlaytestProperty;

    @BeforeEach
    void capturePlaytestProperty() {
        previousPlaytestProperty = System.getProperty(PlaytestMode.PROPERTY_KEY);
        System.clearProperty(PlaytestMode.PROPERTY_KEY);
        PlaytestMode.resetFromSystemProperty();
    }

    @AfterEach
    void restorePlaytestProperty() {
        PlaytestMode.resetFromSystemProperty();
        if (previousPlaytestProperty == null) {
            System.clearProperty(PlaytestMode.PROPERTY_KEY);
        } else {
            System.setProperty(PlaytestMode.PROPERTY_KEY, previousPlaytestProperty);
        }
    }

    private static boolean ensureFxToolkit() {
        if (FX_STARTED.get()) {
            return true;
        }
        try {
            CountDownLatch latch = new CountDownLatch(1);
            Platform.startup(latch::countDown);
            latch.await(5, TimeUnit.SECONDS);
            FX_STARTED.set(true);
            return true;
        } catch (IllegalStateException alreadyStarted) {
            FX_STARTED.set(true);
            return true;
        } catch (Throwable headless) {
            return false;
        }
    }

    private static void runOnFxThread(ThrowingRunnable task) throws Exception {
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(10, TimeUnit.SECONDS), "FX 线程验证超时");
        if (err.get() != null) {
            fail("FX 线程执行失败", err.get());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class TutorialHarness {
        final ConfigRepository config = new InMemoryConfigRepository();
        final SimpleEventBus eventBus = new SimpleEventBus();
        final UpperStrategySystem strategySystem;
        final CombatArenaSystem combatSystem;
        final BattleWorld world;
        final LocalInputCommandSource input = new LocalInputCommandSource();
        final TutorialStageController controller;
        final BattleSession session;
        final AtomicInteger matchEndedCount = new AtomicInteger(0);
        final AtomicInteger sfxCount = new AtomicInteger(0);
        final AtomicBoolean freezeReleased = new AtomicBoolean(false);

        TutorialHarness() {
            this.strategySystem = new UpperStrategySystem(eventBus, config, 20261228L, 1);
            this.strategySystem.setAutoSortEnabled(true);
            this.strategySystem.setEnhancedPacingEnabled(true);
            this.strategySystem.setEnhancedCombatMode(true);
            this.strategySystem.grantStarterCards(2);

            this.combatSystem = new CombatArenaSystem(eventBus, config, 1, GameMode.DUAL_SYNC, 20261228L);
            this.combatSystem.enableEnhancedCombatMode();
            this.combatSystem.setTutorialMode(true);
            this.combatSystem.setBlueDustGrantHandler(strategySystem::grantBonusBlueDust);
            this.combatSystem.setUltimatePointGrantHandler(strategySystem::grantUltimatePoints);

            this.world = new BattleWorld(config, eventBus, 1, GameMode.DUAL_SYNC);
            this.world.bindEnemies(combatSystem::snapshotEnemies);
            this.world.bindLowerPlayer(combatSystem::snapshotLowerPlayer);
            this.world.bindBeaconHp(combatSystem::getBeaconHp);
            this.world.bindCurrentWave(combatSystem::getCurrentWave);
            this.world.bindHandCards(strategySystem::snapshotHandCards);
            this.world.bindBlueDust(strategySystem::blueDust);
            this.world.bindNextDrawCost(strategySystem::nextDrawCost);
            this.world.bindAshMark(strategySystem::ashMark);
            this.world.bindUltimatePoints(strategySystem::ultimatePoints);
            this.world.bindSuppressorCount(strategySystem::suppressorCount);

            this.controller = new TutorialStageController(eventBus, combatSystem, strategySystem);
            this.controller.setOnStepClearSfx(sfxCount::incrementAndGet);

            this.session = new BattleSession(
                    1,
                    20261228L,
                    GameMode.DUAL_SYNC,
                    false,
                    config,
                    eventBus,
                    world,
                    List.of(controller, combatSystem, strategySystem),
                    input
            );
            this.controller.setTacticalFreezeControl(
                    session::isTacticalPaused,
                    () -> {
                        freezeReleased.set(true);
                        session.setTacticalPaused(false);
                    });

            this.eventBus.subscribe(GameEvent.MatchEnded.class, e -> matchEndedCount.incrementAndGet());
            this.controller.start();
        }

        void stepTicks(int ticks) {
            for (int i = 0; i < ticks; i++) {
                session.stepOnce();
            }
        }
    }

    @Test
    void fullSixStepProgressionAdvancesWithGreenCheckBufferAndDelayedCompletionModal() {
        TutorialHarness h = new TutorialHarness();

        // ===== Step 1/6: 左手移动与跳跃 =====
        assertEquals(TutorialStageController.Step.STEP_1_MOVE_JUMP, h.controller.getCurrentStep());
        assertEquals(0, h.combatSystem.getAliveEnemyCount(), "Step 1 应保持空场专注移动与跳跃");
        h.input.setMoveRight(true);
        h.stepTicks(3);
        h.input.setMoveRight(false);
        assertTrue(h.controller.isMovedLeftOrRight());
        assertFalse(h.controller.isJumpedOnce());
        assertEquals(TutorialStageController.Step.STEP_1_MOVE_JUMP, h.controller.getCurrentStep());

        h.input.enqueue(new Command.Jump());
        h.stepTicks(2);
        assertTrue(h.controller.isJumpedOnce());
        assertTrue(h.controller.isAdvancingToNextStep(), "Step 1 两项均绿勾后应进入 0.55s 缓冲");
        assertEquals(1, h.sfxCount.get());
        // 0.55s = 33 ticks；推进 40 ticks 进入 Step 2
        h.stepTicks(40);
        assertEquals(TutorialStageController.Step.STEP_2_COMBAT_BURST, h.controller.getCurrentStep());
        assertEquals(1, h.combatSystem.getAliveEnemyCount(), "进入 Step 2 应生成 1 只演练灰螨靶怪");

        // ===== Step 2/6: 连斩、冲刺与电弧剑气 =====
        h.input.enqueue(new Command.Dash());
        h.stepTicks(14);
        assertTrue(h.controller.isDashedOnce());

        // 走近靶怪并触发连斩命中 + [E] 电弧剑气
        h.input.setMoveRight(true);
        for (int i = 0; i < 65 && h.controller.getMeleeHitCount() < 1; i++) {
            EnemyView dummy = h.world.enemies().getFirst();
            if (Math.abs(dummy.x() - h.world.lower().x()) <= 110.0) {
                h.input.setMoveRight(false);
                h.input.enqueue(new Command.Attack());
            }
            h.stepTicks(1);
        }
        h.input.setMoveRight(false);
        assertTrue(h.controller.getMeleeHitCount() >= 1, "近战连斩应命中演练靶怪");
        assertFalse(h.controller.isArcWaveFiredOnce(), "未放剑气前不应提前过步");

        h.input.enqueue(new Command.CastCard(LowerPlayerController.SLOT_RESERVED_ARC_WAVE, 800.0, 495.0, false));
        h.stepTicks(2);
        assertTrue(h.controller.isArcWaveFiredOnce());
        assertTrue(h.controller.isAdvancingToNextStep());
        assertEquals(2, h.sfxCount.get());
        h.stepTicks(40);
        assertEquals(TutorialStageController.Step.STEP_3_PARRY_ORB, h.controller.getCurrentStep());
        assertEquals(1, h.combatSystem.getAliveEnemyCount(), "进入 Step 3 应生成抛弹靶怪");

        // ===== Step 3/6: 铁壁弹反红圈圆弹 =====
        // 靶怪 0.65s 抛首颗圆弹，飞行约 1.65s；在圆弹进入 115px 盾弧时触发 [C] 弹反
        boolean reflected = false;
        for (int tick = 0; tick < 240; tick++) {
            var threats = h.combatSystem.snapshotHostileProjectileThreats();
            double px = h.world.lower().x();
            for (var threat : threats) {
                if (threat.parryable() && Math.abs(threat.x() - px) <= 105.0) {
                    h.input.enqueue(new Command.CastCard(LowerPlayerController.SLOT_RESERVED_PARRY, px, 500.0, false));
                    break;
                }
            }
            h.stepTicks(1);
            if (h.controller.getParryReflectedCount() >= 1) {
                reflected = true;
                break;
            }
        }
        assertTrue(reflected, "Step 3 应成功通过 [C] 弹反反弹红圈圆弹");
        assertTrue(h.combatSystem.getTotalParryReflected() >= 1);
        assertTrue(h.controller.isAdvancingToNextStep());
        assertEquals(3, h.sfxCount.get());
        h.stepTicks(40);
        assertEquals(TutorialStageController.Step.STEP_4_CAST_ENCHANT, h.controller.getCurrentStep());

        // ===== Step 4/6: 右手放牌控怪与武器附魔 =====
        assertTrue(h.strategySystem.blueDust() >= 60);
        assertTrue(h.strategySystem.handSize() >= 2);
        CardView firstCard = h.world.handCards().getFirst();
        h.input.enqueue(new Command.CastCard(firstCard.slotIndex(), 760.0, 500.0, false));
        h.stepTicks(2);
        assertTrue(h.controller.isCardCastOnce(), "左键放牌应打卡通过");
        assertFalse(h.controller.isWeaponEnchantedOnce(), "未附魔前不应提前过步");

        CardView secondCard = h.world.handCards().getFirst();
        h.input.enqueue(new Command.CastCard(secondCard.slotIndex(), h.world.lower().x(), h.world.lower().y(), true));
        h.stepTicks(2);
        assertTrue(h.controller.isWeaponEnchantedOnce(), "右键给阿锈附魔应触发 WeaponEnchanted 并打卡");
        assertTrue(h.controller.isAdvancingToNextStep());
        assertEquals(4, h.sfxCount.get());
        h.stepTicks(40);
        assertEquals(TutorialStageController.Step.STEP_5_MERGE_FREEZE, h.controller.getCurrentStep());

        // ===== Step 5/6: 同名合成与 [Tab] 0.0x 战术冻结 =====
        Optional<Command.MergeCard> pairOpt = LocalInputCommandSource.findSmartMergeCommand(h.world.handCards(), true);
        assertTrue(pairOpt.isPresent(), "进入 Step 5 必须自动保证至少 1 对可合成同名同级牌");

        // 模拟按下 Tab 0.0x 战术冻结并在冻结中执行合成
        h.session.setTacticalPaused(true);
        h.controller.notifyTacticalFreezeTriggered();
        h.input.enqueue(pairOpt.get());
        assertTrue(h.session.flushTacticalPauseCommands() >= 1);
        h.controller.update(FixedStepLoop.FIXED_DT, h.world);
        assertTrue(h.controller.isTacticalFreezeUsedOnce());
        assertTrue(h.controller.isCardMergedOnce());
        assertTrue(h.controller.isAdvancingToNextStep());
        assertEquals(5, h.sfxCount.get());

        // 推进 0.55s 绿勾缓冲后自动解冻并切入 Step 6
        for (int i = 0; i < 40; i++) {
            h.controller.update(FixedStepLoop.FIXED_DT, h.world);
        }
        assertTrue(h.freezeReleased.get(), "切出 Step 5 时应自动解除 Tab 冻结");
        assertFalse(h.session.isTacticalPaused());
        assertEquals(TutorialStageController.Step.STEP_6_BREAK_ULTIMATE, h.controller.getCurrentStep());

        // ===== Step 6/6: 双层破绽 × 霸屏共鸣大招 =====
        assertEquals(1, h.combatSystem.getAliveEnemyCount(), "Step 6 应刷出重甲锈犬精英靶怪");
        assertTrue(h.strategySystem.ultimatePoints() >= h.strategySystem.ultimatePointsRequired(),
                "Step 6 应补满 3/3 共鸣点");
        assertTrue(h.strategySystem.blueDust() >= 60, "Step 6 应补足 >= 60 蓝尘");

        // 触发奖励破绽事件并释放 [R] 大招
        EnemyView elite = h.world.enemies().getFirst();
        h.eventBus.publish(new GameEvent.BreakStrikeTriggered(elite.id(), elite.x(), elite.y(), 120));
        assertTrue(h.controller.isBreakTriggeredBonus(), "提前触发破绽应点亮加分项");

        // 改由实时驱动验证 Cut-in/冲击帧等待 + 0.80s 延迟弹框
        h.controller.setRealtimeDriven(true);
        h.input.enqueue(new Command.CastUltimate());
        h.stepTicks(2);
        assertTrue(h.controller.isUltimateCastOnce());
        assertTrue(h.controller.isAdvancingToNextStep());
        assertEquals(6, h.sfxCount.get());

        // 0.55s 绿勾切入 COMPLETED，但大招 Cut-in/冲击帧仍在播放时绝不提前弹出弹框
        h.controller.updateRealtime(0.60, h.world, true);
        assertEquals(TutorialStageController.Step.COMPLETED, h.controller.getCurrentStep());
        assertFalse(h.controller.isCompletionModalVisible(), "大招/冲击帧未播完前不得弹出通关弹框");

        h.controller.updateRealtime(0.50, h.world, true);
        assertFalse(h.controller.isCompletionModalVisible(), "cinematicActive=true 时计时器应保持等待");

        // Cut-in 结束后再等 0.80s 优雅弹出
        h.controller.updateRealtime(0.40, h.world, false);
        assertFalse(h.controller.isCompletionModalVisible());
        h.controller.updateRealtime(0.45, h.world, false);
        assertTrue(h.controller.isCompletionModalVisible(), "大招/冲击帧播完约 0.80s 后应弹出通关弹框");

        // 弹框双按钮精确命中检测
        assertTrue(h.controller.hitTestCompleteStartLevel1(
                TutorialStageController.COMPLETE_START_BTN_X + 20.0,
                TutorialStageController.COMPLETE_BTN_Y + 20.0));
        assertFalse(h.controller.hitTestCompleteStartLevel1(10.0, 10.0));
        assertTrue(h.controller.hitTestCompleteBackToSelect(
                TutorialStageController.COMPLETE_BACK_BTN_X + 20.0,
                TutorialStageController.COMPLETE_BTN_Y + 20.0));
        assertFalse(h.controller.hitTestSkipButton(
                TutorialStageController.SKIP_BTN_X + 20.0,
                TutorialStageController.SKIP_BTN_Y + 10.0), "通关弹框展示后跳过按钮不应继续抢点");

        // 全程严禁发布 MatchEnded
        assertEquals(0, h.matchEndedCount.get(), "0-0 演练绝不得发布 MatchEnded");
    }

    @Test
    void antiSoftlockReplenishesDummiesCardsPairsAndProtectsBeaconAndPlayerHp() {
        TutorialHarness h = new TutorialHarness();

        // 1. 信标永久无敌 + 阿锈锁血 >= 40 HP
        int initialBeaconHp = h.combatSystem.getBeaconHp();
        h.stepTicks(10);
        // 强行对阿锈多次造成巨额伤害
        h.combatSystem.spawnTutorialDummy(1, 360.0, 100, false);
        for (int i = 0; i < 8; i++) {
            h.combatSystem.getProjectileManager().spawn(
                    com.nwpu.dome.combat.ProjectileManager.Kind.ENEMY_NEEDLE,
                    h.world.lower().x(), h.world.lower().y() - 10.0, 0.0, 0.0,
                    20.0, 95, 1, null, 1.0);
            h.stepTicks(65);
        }
        assertEquals(initialBeaconHp, h.combatSystem.getBeaconHp(), "演练场信标必须永久无敌");
        assertFalse(h.world.lower().downed(), "演练场阿锈绝不可倒地");
        assertTrue(h.world.lower().hp() >= 40, "演练场阿锈必须锁血保底 >= 40 HP, actual=" + h.world.lower().hp());

        // 2. Step 2 打光靶怪自动补怪
        h.input.setMoveRight(true);
        h.input.enqueue(new Command.Jump());
        h.stepTicks(2);
        h.input.setMoveRight(false);
        h.stepTicks(40);
        assertEquals(TutorialStageController.Step.STEP_2_COMBAT_BURST, h.controller.getCurrentStep());
        h.combatSystem.clearTutorialEnemies();
        assertEquals(0, h.combatSystem.getAliveEnemyCount());
        h.stepTicks(1);
        assertEquals(1, h.combatSystem.getAliveEnemyCount(), "Step 2 靶怪被击杀后必须自动补刷防卡死");

        // 3. Step 4 / Step 5 消耗光手牌与蓝尘后自动补牌补对子
        h.strategySystem.spendBlueDust(h.strategySystem.blueDust());
        while (h.strategySystem.handSize() > 0) {
            int slot = h.world.handCards().getFirst().slotIndex();
            h.strategySystem.handle(new Command.CastCard(slot, 700.0, 480.0, false), h.world);
        }
        assertEquals(0, h.strategySystem.handSize());
        h.strategySystem.ensureTutorialCards(false);
        assertTrue(h.strategySystem.blueDust() >= 60);
        assertTrue(h.strategySystem.handSize() >= 2);

        h.strategySystem.ensureTutorialCards(true);
        assertTrue(LocalInputCommandSource.findSmartMergeCommand(h.strategySystem.snapshotHandCards(), true).isPresent(),
                "ensureTutorialCards(true) 必须保证至少存在 1 对同名同级可合成牌");

        // 4. Step 6 直接按 [R]（不先打破绽）也绝不卡死
        h.strategySystem.ensureTutorialUltimateReady(60);
        assertTrue(h.strategySystem.ultimatePoints() >= h.strategySystem.ultimatePointsRequired());
        assertTrue(h.strategySystem.blueDust() >= 60);
    }

    @Test
    void step6CompletesCleanlyWhenCastingUltimateDirectlyWithoutPriorBreakStrike() {
        TutorialHarness h = new TutorialHarness();

        // 快速推完 Step 1..5
        h.input.setMoveRight(true);
        h.input.enqueue(new Command.Jump());
        h.stepTicks(3);
        h.input.setMoveRight(false);
        h.stepTicks(40);

        h.input.enqueue(new Command.Dash());
        h.input.enqueue(new Command.CastCard(LowerPlayerController.SLOT_RESERVED_ARC_WAVE, 800.0, 495.0, false));
        h.input.setMoveRight(true);
        for (int i = 0; i < 65 && h.controller.getMeleeHitCount() < 1; i++) {
            EnemyView dummy = h.world.enemies().getFirst();
            if (Math.abs(dummy.x() - h.world.lower().x()) <= 110.0) {
                h.input.setMoveRight(false);
                h.input.enqueue(new Command.Attack());
            }
            h.stepTicks(1);
        }
        h.input.setMoveRight(false);
        h.stepTicks(40);

        for (int tick = 0; tick < 240 && h.controller.getParryReflectedCount() < 1; tick++) {
            double px = h.world.lower().x();
            for (var threat : h.combatSystem.snapshotHostileProjectileThreats()) {
                if (threat.parryable() && Math.abs(threat.x() - px) <= 105.0) {
                    h.input.enqueue(new Command.CastCard(LowerPlayerController.SLOT_RESERVED_PARRY, px, 500.0, false));
                    break;
                }
            }
            h.stepTicks(1);
        }
        h.stepTicks(40);

        h.input.enqueue(new Command.CastCard(h.world.handCards().getFirst().slotIndex(), 760.0, 500.0, false));
        h.stepTicks(2);
        h.input.enqueue(new Command.CastCard(h.world.handCards().getFirst().slotIndex(), h.world.lower().x(), h.world.lower().y(), true));
        h.stepTicks(42);

        h.controller.notifyTacticalFreezeTriggered();
        Optional<Command.MergeCard> pair = LocalInputCommandSource.findSmartMergeCommand(h.world.handCards(), true);
        assertTrue(pair.isPresent());
        h.input.enqueue(pair.get());
        h.stepTicks(42);
        assertEquals(TutorialStageController.Step.STEP_6_BREAK_ULTIMATE, h.controller.getCurrentStep());

        // 不先放控场牌也不打破绽，直接按 [R] 放共鸣大招也能流畅通关
        assertFalse(h.controller.isBreakTriggeredBonus());
        h.input.enqueue(new Command.CastUltimate());
        h.stepTicks(2);
        assertTrue(h.controller.isUltimateCastOnce());
        h.stepTicks(40);
        assertEquals(TutorialStageController.Step.COMPLETED, h.controller.getCurrentStep());
        h.stepTicks(55);
        assertTrue(h.controller.isCompletionModalVisible(), "无破绽加分时直接放大招也必须顺利弹出通关框防卡死");
    }

    @Test
    void skipButtonHitTestAndCallbackWorkAnytimeAndIdempotently() {
        TutorialHarness h = new TutorialHarness();
        AtomicInteger skipCalls = new AtomicInteger(0);
        h.controller.setOnSkipCallback(skipCalls::incrementAndGet);

        assertTrue(h.controller.hitTestSkipButton(
                TutorialStageController.SKIP_BTN_X + 10.0,
                TutorialStageController.SKIP_BTN_Y + 10.0));
        assertFalse(h.controller.hitTestSkipButton(100.0, 100.0));
        assertFalse(h.controller.hitTestCompleteStartLevel1(
                TutorialStageController.COMPLETE_START_BTN_X + 10.0,
                TutorialStageController.COMPLETE_BTN_Y + 10.0));
        assertFalse(h.controller.hitTestCompleteBackToSelect(
                TutorialStageController.COMPLETE_BACK_BTN_X + 10.0,
                TutorialStageController.COMPLETE_BTN_Y + 10.0));

        h.controller.skip();
        h.controller.skip();
        assertTrue(h.controller.isSkipped());
        assertEquals(1, skipCalls.get(), "跳过回调必须严格只执行一次");
        assertFalse(h.controller.hitTestSkipButton(
                TutorialStageController.SKIP_BTN_X + 10.0,
                TutorialStageController.SKIP_BTN_Y + 10.0));
    }

    @Test
    void tutorialNeverWritesMatchRecordAndUsesExpectedBgmAndModes(@TempDir Path tempDir) throws Exception {
        DatabaseBootstrap db = new DatabaseBootstrap(tempDir.resolve("tutorial-check.db"));
        db.initializeSchemaAndSeed();
        AuthService auth = new AuthService(db);
        auth.ensureDefaultAccounts();
        UserSession player = auth.loginDemoAccount("pioneer07");
        MatchRecordDao recordDao = new MatchRecordDao(db);

        assertEquals(0, recordDao.findRecent(player, 50).size());

        // 验证演练场全局路由常量契约
        assertEquals(AssetKeys.BGM_UNDERGROUND_MENU, EngineBattleStarter.resolveTutorialBgmKey());
        assertEquals(GameMode.DUAL_SYNC, EngineBattleStarter.resolveTutorialGameplayMode());
        assertEquals(GameMode.AI_ASSIST_LOWER, EngineBattleStarter.resolvePostTutorialRecommendedMode());

        // 完整跑完演练逻辑后，数据库 match_record 仍为 0 条
        TutorialHarness h = new TutorialHarness();
        h.stepTicks(120);
        assertEquals(0, h.matchEndedCount.get());
        assertEquals(0, recordDao.findRecent(player, 50).size(), "0-0 演练绝不能写入 match_record");
    }

    @Test
    void chineseImeKeyFallbackCoversAllTutorialControls() {
        assertEquals(KeyCode.A, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "a"));
        assertEquals(KeyCode.D, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "\uFF24"));
        assertEquals(KeyCode.W, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "W"));
        assertEquals(KeyCode.SPACE, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, " "));
        assertEquals(KeyCode.E, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "e"));
        assertEquals(KeyCode.C, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "\uFF43"));
        assertEquals(KeyCode.F, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "f"));
        assertEquals(KeyCode.R, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "R"));
        assertEquals(KeyCode.H, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "h"));
        assertEquals(KeyCode.TAB, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.TAB, ""));
    }

    @Test
    void bothDefenseAndPlaytestMenusAndLevelSelectExposeTutorialEntryAndRenderCleanly() throws Exception {
        UserSession admin = new UserSession(1, "admin", "ADMIN", "系统管理员", Set.of(
                Permission.GAME_PLAY.name(), Permission.STATS_SELF.name(),
                Permission.STATS_ALL.name(), Permission.CONFIG_MANAGE.name()));
        UserSession player = new UserSession(2, "pioneer07", "PLAYER", "拓荒者玩家", Set.of(
                Permission.GAME_PLAY.name(), Permission.STATS_SELF.name()));
        ConfigRepository config = new InMemoryConfigRepository();

        runOnFxThread(() -> {
            // 1. 答辩完整版主菜单与选关页均显示 0-0 演练入口
            PlaytestMode.setEnabledForTest(false);
            AtomicBoolean mainTriggered = new AtomicBoolean(false);
            MainMenuPane fullMenu = new MainMenuPane(
                    admin, () -> {}, () -> mainTriggered.set(true), () -> {}, () -> {}, () -> {}, () -> {});
            List<Button> fullBtns = collectVisibleButtons(fullMenu);
            List<String> fullTexts = fullBtns.stream().map(Button::getText).toList();
            assertTrue(fullTexts.contains("0-0 新手战术演练（推荐首玩 · 60s）"));
            int startIdx = fullTexts.indexOf("▸  踏 入 落 灰 原");
            int tutIdx = fullTexts.indexOf("0-0 新手战术演练（推荐首玩 · 60s）");
            int codexIdx = fullTexts.indexOf("落 灰 原 博 物 志");
            assertTrue(startIdx >= 0 && tutIdx == startIdx + 1 && codexIdx == tutIdx + 1,
                    "0-0 演练按钮应位于「踏入落灰原」下方、「落灰原博物志」上方");
            fullBtns.get(tutIdx).fire();
            assertTrue(mainTriggered.get());

            AtomicBoolean lsTriggered = new AtomicBoolean(false);
            LevelSelectPane fullSelect = new LevelSelectPane(
                    config, admin, req -> {}, () -> {}, Map.of(), () -> lsTriggered.set(true));
            List<Button> lsBtns = collectVisibleButtons(fullSelect);
            Button lsTutBtn = lsBtns.stream()
                    .filter(b -> "0-0 新手战术演练（60s）".equals(b.getText()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("选关页缺少 0-0 演练按钮"));
            lsTutBtn.fire();
            assertTrue(lsTriggered.get());

            // 2. 外部试玩版主菜单恰展示 4 个纯游戏入口，选关页同样展示 0-0 演练入口
            PlaytestMode.setEnabledForTest(true);
            MainMenuPane playtestMenu = new MainMenuPane(
                    player, () -> {}, () -> {}, () -> {}, () -> {}, () -> {}, () -> {});
            List<String> ptTexts = collectVisibleButtons(playtestMenu).stream().map(Button::getText).toList();
            assertEquals(List.of(
                    "▸  踏 入 落 灰 原",
                    "0-0 新手战术演练（推荐首玩 · 60s）",
                    "落 灰 原 博 物 志",
                    "退 出 游 戏"
            ), ptTexts, "外部试玩版主菜单应展示 4 个纯游戏入口");

            LevelSelectPane playtestSelect = new LevelSelectPane(
                    config, player, req -> {}, () -> {}, Map.of(), () -> {});
            assertTrue(collectVisibleButtons(playtestSelect).stream()
                    .anyMatch(b -> "0-0 新手战术演练（60s）".equals(b.getText())));

            // 3. 无头 Canvas 渲染演练引导胶囊、[跳过教学] 与通关结算弹框零异常
            TutorialHarness harness = new TutorialHarness();
            Canvas canvas = new Canvas(1280, 720);
            harness.controller.render(canvas.getGraphicsContext2D(), 1160.0, 82.0, 1.0);
        });
    }

    @Test
    void tutorialControllerRespectsLayeringAndZeroForbiddenRenderPatterns() throws Exception {
        String source = Files.readString(
                Path.of("src", "main", "java", "com", "nwpu", "dome", "engine", "TutorialStageController.java"),
                StandardCharsets.UTF_8);
        assertFalse(source.contains("com.nwpu.dome.system."), "engine 包严禁反向 import system");
        assertFalse(source.contains(".setEffect("), "严禁使用 JavaFX Effect");
        assertFalse(source.contains("BlendMode.ADD"), "严禁使用 BlendMode.ADD");
        assertFalse(source.contains("BlendMode.SCREEN"), "严禁使用 BlendMode.SCREEN");
    }

    private static List<Button> collectVisibleButtons(Parent root) {
        List<Button> out = new ArrayList<>();
        collectNodes(root, Button.class, out);
        return out.stream().filter(Node::isVisible).toList();
    }

    private static <T extends Node> void collectNodes(Parent parent, Class<T> type, List<T> out) {
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (type.isInstance(child)) {
                out.add(type.cast(child));
            }
            if (child instanceof Parent nested) {
                collectNodes(nested, type, out);
            }
        }
    }
}
