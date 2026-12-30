package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedStepLoop;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.LowerAutoAssistCommandSource;
import com.nwpu.dome.engine.ProceduralSfxSynthesizer;
import com.nwpu.dome.engine.SandboxTargetBridge;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 【重构 A + 重构 B】单元测试：覆盖 PC 键鼠人机工学指令、0.15x 战术/分支慢放、
 * 下层自动走砍辅助 AI、定向火星与十字星芒对象池、COMBO 连击标、阿锈三段前冲/穿刺/空中下劈、
 * 敌人受击微击退与独立硬直，以及 44.1kHz 程序化战斗音效合成。
 */
class RefactorABControlsAndJuiceTest {

    private static CardView card(int slot, int defId, String name, int level, boolean awaitingBranch) {
        return new CardView(slot, defId, name, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, level, 1, awaitingBranch);
    }

    private static EnemyView enemy(int id, double x, double y, boolean airborne, boolean stunned, boolean slowed, boolean boss) {
        return new EnemyView(id, boss ? 5 : 1, boss ? "潮喉" : "灰螨", x, y, boss ? 46.0 : 20.0,
                100, 100, airborne, false, 0, stunned, slowed, boss, boss ? 1 : 0);
    }

    @Test
    void smartMergeFindsFirstValidPairSkippingLevel3AndAwaitingBranch() {
        List<CardView> hand = List.of(
                card(0, 10, "焚天矩阵", 3, false),
                card(1, 10, "焚天矩阵", 3, false),
                card(2, 20, "高热灼烧", 1, true),
                card(3, 20, "高热灼烧", 1, false),
                card(4, 30, "孢子泥潭", 1, false),
                card(5, 30, "孢子泥潭", 1, false)
        );
        Optional<Command.MergeCard> found = LocalInputCommandSource.findSmartMergeCommand(hand);
        assertTrue(found.isPresent());
        assertEquals(new Command.MergeCard(4, 5), found.get());

        // 不同等级或无可合对子时应返回空
        List<CardView> noPair = List.of(
                card(0, 20, "高热灼烧", 1, false),
                card(1, 20, "高热灼烧", 2, false),
                card(2, 30, "孢子泥潭", 1, false)
        );
        assertTrue(LocalInputCommandSource.findSmartMergeCommand(noPair).isEmpty());
    }

    @Test
    void aimedLeftClickAttackTurnsAndRestoresMoveStateWithoutSliding() {
        ConfigRepository config = new InMemoryConfigRepository();
        BattleWorld world = new BattleWorld(config, new SimpleEventBus(), 1, GameMode.DUAL_SYNC);
        LocalInputCommandSource input = new LocalInputCommandSource();

        // 静止状态下左键朝左挥砍 -> 本 tick 发 Move(-1) + Attack，下一 tick 补发 Move(0) 停止
        input.enqueueAimedAttack(-1);
        assertTrue(input.hasManualLowerInput());
        assertEquals(List.of(new Command.Move(-1), new Command.Attack()), input.poll(world, 0));
        assertEquals(List.of(new Command.Move(0)), input.poll(world, 1));
        assertEquals(List.of(), input.poll(world, 2));

        // 持续按住 D 右移时左键朝左挥砍 -> 挥砍当 tick 转左，下一 tick 自动恢复右移 Move(1)
        input.setMoveRight(true);
        input.enqueueAimedAttack(-1);
        assertEquals(List.of(new Command.Move(-1), new Command.Attack()), input.poll(world, 3));
        assertEquals(List.of(new Command.Move(1)), input.poll(world, 4));
    }

    @Test
    void rightClickQuickCastTargetsNearestEnemyOrBattlefieldCenter() {
        ConfigRepository config = new InMemoryConfigRepository();
        BattleWorld world = new BattleWorld(config, new SimpleEventBus(), 1, GameMode.DUAL_SYNC);
        LocalInputCommandSource input = new LocalInputCommandSource();

        // 无敌时速发至战场中央 (640, 420)
        world.bindEnemies(List::of);
        world.bindHandCards(() -> List.of(card(2, 20, "高热灼烧", 1, false)));
        assertTrue(input.enqueueQuickCastToNearest(world, 2));
        assertEquals(List.of(new Command.CastCard(2, 640.0, 420.0, false)), input.poll(world, 0));

        // 有多个敌人时锁定距信标最近（X 最小）的存活敌人
        world.bindEnemies(() -> List.of(
                enemy(1, 980.0, 508.0, false, false, false, false),
                enemy(2, 540.0, 490.0, false, false, false, false),
                enemy(3, 760.0, 508.0, false, false, false, false)
        ));
        assertTrue(input.enqueueQuickCastToNearest(world, 2));
        assertEquals(List.of(new Command.CastCard(2, 540.0, 490.0, false)), input.poll(world, 1));

        // 待选分支卡牌或空槽位拒绝速发
        world.bindHandCards(() -> List.of(card(0, 20, "白垩分支", 3, true)));
        assertFalse(input.enqueueQuickCastToNearest(world, 0));
        assertFalse(input.enqueueQuickCastToNearest(world, 4));
    }

    @Test
    void tacticalAndBranchSlowMotionUse015xAndCombineCleanlyWithDragSlowMotion() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.DUAL_SYNC);
        BattleSession session = new BattleSession(
                1, 100L, GameMode.DUAL_SYNC, false, config, bus, world, List.of(), new LocalInputCommandSource());

        assertFalse(session.isSlowMotionActive());
        assertEquals(1.0, session.getLoop().getTimeScale(), 1e-9);

        // Tab 主动战术慢放 -> 0.15x
        session.setTacticalSlowMotion(true);
        assertTrue(session.isTacticalSlowMotion());
        assertTrue(session.isSlowMotionActive());
        assertEquals(0.15, session.getLoop().getTimeScale(), 1e-9);

        // 叠加拖牌 0.2x 仍保持更慢的 0.15x；松开 Tab 后回落到拖牌 0.2x
        session.setDragSlowMotion(true);
        assertEquals(0.15, session.getLoop().getTimeScale(), 1e-9);
        session.setTacticalSlowMotion(false);
        assertEquals(0.2, session.getLoop().getTimeScale(), 1e-9);
        session.setDragSlowMotion(false);
        assertEquals(1.0, session.getLoop().getTimeScale(), 1e-9);

        // L3 二选一分支弹窗自动进入 0.15x 慢放，选完自动恢复 1.0x
        world.bindHandCards(() -> List.of(card(1, 20, "白垩分支", 3, true)));
        session.syncBranchChoiceSlowMotion();
        assertTrue(session.isBranchChoiceSlowMotion());
        assertEquals(0.15, session.getLoop().getTimeScale(), 1e-9);

        world.bindHandCards(() -> List.of(card(1, 20, "白垩分支", 3, false)));
        session.syncBranchChoiceSlowMotion();
        assertFalse(session.isBranchChoiceSlowMotion());
        assertEquals(1.0, session.getLoop().getTimeScale(), 1e-9);
    }

    @Test
    void lowerAutoAssistPrioritizesBrokenTargetsJumpsForAirEvadesLowHpAndStopsOnDisable() {
        ConfigRepository config = new InMemoryConfigRepository();
        BattleWorld world = new BattleWorld(config, new SimpleEventBus(), 1, GameMode.DUAL_SYNC);
        LowerAutoAssistCommandSource ai = new LowerAutoAssistCommandSource(false);

        world.bindLowerPlayer(() -> new PlayerView(true, 400.0, 510.0, 1, 100, 100, false, null, 0.0));
        world.bindEnemies(() -> List.of(enemy(1, 560.0, 510.0, false, false, false, false)));
        assertEquals(List.of(), ai.poll(world, 0));

        // 开启后追怪并可切关停步
        ai.setEnabled(true);
        List<Command> chaseCmds = ai.poll(world, 1);
        assertTrue(chaseCmds.stream().anyMatch(c -> c instanceof Command.Move m && m.dir() == 1));
        ai.setEnabled(false);
        assertEquals(List.of(new Command.Move(0)), ai.poll(world, 2));
        assertEquals(List.of(), ai.poll(world, 3));

        // 优先锁定受控/破绽目标
        ai.reset();
        ai.setEnabled(true);
        world.bindLowerPlayer(() -> new PlayerView(true, 500.0, 510.0, 1, 100, 100, false, null, 0.0));
        world.bindEnemies(() -> List.of(
                enemy(1, 580.0, 510.0, false, false, false, false),
                enemy(2, 320.0, 510.0, false, true, false, false)
        ));
        List<Command> breakSeek = ai.poll(world, 10);
        assertTrue(breakSeek.stream().anyMatch(c -> c instanceof Command.Move m && m.dir() == -1));

        // 对空怪触发跳劈
        ai.reset();
        world.bindEnemies(() -> List.of(enemy(3, 560.0, 420.0, true, false, false, false)));
        List<Command> antiAir = ai.poll(world, 60);
        assertTrue(antiAir.stream().anyMatch(c -> c instanceof Command.Jump));
        assertTrue(antiAir.stream().anyMatch(c -> c instanceof Command.Attack));

        // 残血贴脸反向冲刺躲避
        ai.reset();
        world.bindLowerPlayer(() -> new PlayerView(true, 500.0, 510.0, 1, 30, 100, false, null, 0.0));
        world.bindEnemies(() -> List.of(enemy(4, 520.0, 510.0, false, false, false, false)));
        List<Command> evade = ai.poll(world, 120);
        assertTrue(evade.stream().anyMatch(c -> c instanceof Command.Move m && m.dir() == -1));
        assertTrue(evade.stream().anyMatch(c -> c instanceof Command.Dash));
    }

    @Test
    void gameJuiceSparksCrossFlashAndComboWindowPoolAndResetCorrectly() {
        GameJuiceManager juice = new GameJuiceManager(new Random(20261225L));

        juice.spawnHitSparks(500.0, 400.0, 1, null, 0);
        int spawned = juice.getActiveHitSparkCount();
        assertTrue(spawned >= 8 && spawned <= 14, "随机火星数量应在 8..14，actual=" + spawned);

        juice.spawnHitCrossFlash(500.0, 400.0, 56.0, null, true);
        assertEquals(1, juice.getActiveHitCrossFlashCount());

        for (int i = 0; i < 6; i++) {
            juice.update(0.10);
        }
        assertEquals(0, juice.getActiveHitSparkCount());
        assertEquals(0, juice.getActiveHitCrossFlashCount());

        long reusedBefore = juice.getTotalPoolReusedCount();
        juice.spawnHitSparks(520.0, 400.0, -1, null, 10);
        juice.spawnHitCrossFlash(520.0, 400.0, 42.0, null, false);
        assertTrue(juice.getTotalPoolReusedCount() > reusedBefore, "火星与十字星芒应复用对象池");

        // COMBO 连击 2.5s 累加、保持与超时清零
        juice.registerComboHit();
        juice.registerComboHit();
        juice.registerComboHit();
        assertEquals(3, juice.getComboCount());
        assertEquals(3, juice.getMaxComboAchieved());
        assertTrue(juice.getComboPopScale() > 1.0);

        for (int i = 0; i < 20; i++) {
            juice.update(0.10); // 2.0s < 2.5s
        }
        assertEquals(3, juice.getComboCount());
        for (int i = 0; i < 6; i++) {
            juice.update(0.10); // 2.6s > 2.5s
        }
        assertEquals(0, juice.getComboCount());
        assertEquals(3, juice.getMaxComboAchieved());
    }

    @Test
    void sandboxBridgeSupportsComboLungesDashPierceAirCleaveAndIndependentStagger() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.DUAL_SYNC);
        SandboxTargetBridge bridge = new SandboxTargetBridge(bus, config, 1, GameMode.DUAL_SYNC);
        world.bindEnemies(bridge::snapshotEnemies);
        world.bindLowerPlayer(bridge::snapshotLowerPlayer);

        // 1. 地面三段斩前冲步位移严格为 +18 / +24 / +42 px
        double x0 = bridge.snapshotLowerPlayer().x();
        bridge.handle(new Command.Attack(), world);
        bridge.update(FixedStepLoop.FIXED_DT, world);
        double x1 = bridge.snapshotLowerPlayer().x();
        assertEquals(18.0, x1 - x0, 0.01);
        assertEquals(SandboxTargetBridge.AttackStyle.GROUND_COMBO_1, bridge.getLastAttackStyle());

        for (int i = 0; i < 15; i++) {
            bridge.update(FixedStepLoop.FIXED_DT, world);
        }
        bridge.handle(new Command.Attack(), world);
        bridge.update(FixedStepLoop.FIXED_DT, world);
        double x2 = bridge.snapshotLowerPlayer().x();
        assertEquals(24.0, x2 - x1, 0.01);
        assertEquals(SandboxTargetBridge.AttackStyle.GROUND_COMBO_2, bridge.getLastAttackStyle());

        for (int i = 0; i < 15; i++) {
            bridge.update(FixedStepLoop.FIXED_DT, world);
        }
        bridge.handle(new Command.Attack(), world);
        bridge.update(FixedStepLoop.FIXED_DT, world);
        double x3 = bridge.snapshotLowerPlayer().x();
        assertEquals(42.0, x3 - x2, 0.01);
        assertEquals(SandboxTargetBridge.AttackStyle.GROUND_COMBO_3, bridge.getLastAttackStyle());

        // 2. 冲刺中攻击 -> 冲刺穿刺斩（触发独立受击硬直且不误置眩晕）
        for (int i = 0; i < 40; i++) {
            bridge.update(FixedStepLoop.FIXED_DT, world);
        }
        // 拉近至敌我可命中范围
        bridge.handle(new Command.Move(1), world);
        for (int i = 0; i < 150; i++) {
            bridge.update(FixedStepLoop.FIXED_DT, world);
            if (!bridge.snapshotEnemies().isEmpty()
                    && bridge.snapshotEnemies().getFirst().x() - bridge.snapshotLowerPlayer().x() <= 130.0) {
                bridge.handle(new Command.Move(0), world);
                break;
            }
        }
        double enemyBefore = bridge.snapshotEnemies().getFirst().x();
        bridge.handle(new Command.Dash(), world);
        bridge.update(FixedStepLoop.FIXED_DT, world);
        bridge.handle(new Command.Attack(), world);
        bridge.update(FixedStepLoop.FIXED_DT, world);
        assertEquals(SandboxTargetBridge.AttackStyle.DASH_PIERCE, bridge.getLastAttackStyle());
        assertTrue(bridge.getEnemyHitStaggerRemaining() > 0.0, "受击应触发独立硬直计时");
        assertFalse(bridge.snapshotEnemies().getFirst().stunned(), "普通受击硬直不得污染 stunned 状态");
        assertTrue(bridge.snapshotEnemies().getFirst().x() > enemyBefore, "冲刺穿刺斩命中应击退敌人");

        // 3. 空中挥砍触发短暂滞空下劈
        for (int i = 0; i < 30; i++) {
            bridge.update(FixedStepLoop.FIXED_DT, world);
        }
        bridge.handle(new Command.Jump(), world);
        for (int i = 0; i < 8; i++) {
            bridge.update(FixedStepLoop.FIXED_DT, world);
        }
        assertTrue(bridge.snapshotLowerPlayer().y() < 490.0);
        bridge.handle(new Command.Attack(), world);
        bridge.update(FixedStepLoop.FIXED_DT, world);
        assertEquals(SandboxTargetBridge.AttackStyle.AIR_CLEAVE, bridge.getLastAttackStyle());

        // 表现 cues 派发至 GameJuiceManager
        GameJuiceManager juice = new GameJuiceManager(new Random(5L));
        bridge.drainVisualCues(juice, new AudioEngine());
        assertTrue(juice.getActiveSlashCount() >= 1);
    }

    @Test
    void proceduralSfxSynthesizerProducesValidWavAndAudioEngineFallsBackSafely() throws Exception {
        String[] keys = {
                AssetKeys.SFX_MELEE_SLASH,
                AudioEngine.SFX_HIT_IMPACT,
                AssetKeys.SFX_BREAK_STRIKE,
                AssetKeys.SFX_CARD_DRAW,
                AssetKeys.SFX_CARD_MERGE,
                AssetKeys.SFX_SONIC_INTERRUPT,
                AudioEngine.ULTIMATE_CUTIN_SFX_KEY
        };
        for (String key : keys) {
            assertTrue(ProceduralSfxSynthesizer.supportsKey(key), "应支持合成音效: " + key);
            double[] samples = ProceduralSfxSynthesizer.synthesizeSamples(key);
            assertTrue(samples.length > 2000, key + " 采样长度过短");
            double maxAbs = 0.0;
            for (double s : samples) {
                assertTrue(Double.isFinite(s) && s >= -1.0 && s <= 1.0, key + " 存在越界或 NaN 采样");
                maxAbs = Math.max(maxAbs, Math.abs(s));
            }
            assertTrue(maxAbs > 0.12, key + " 合成波形振幅过弱");

            byte[] wav = ProceduralSfxSynthesizer.synthesizeWavBytes(key);
            assertTrue(wav.length > 44);
            assertEquals("RIFF", new String(wav, 0, 4, StandardCharsets.US_ASCII));
            assertEquals("WAVE", new String(wav, 8, 4, StandardCharsets.US_ASCII));
        }

        AudioEngine audio = new AudioEngine();
        audio.setHardwarePlaybackEnabled(false);
        SimpleEventBus bus = new SimpleEventBus();
        audio.bindToEventBus(bus);

        bus.publish(new GameEvent.DamageRequest(1, 24, Element.PURIFY_HEAT, true));
        assertEquals(AudioEngine.SFX_HIT_IMPACT, audio.getLastPlayedSfxKey());
        boolean hasExternalHitWav = AudioEngine.class.getResource("/assets/" + AudioEngine.SFX_HIT_IMPACT) != null;
        assertEquals(!hasExternalHitWav, audio.isUsingProceduralFallback(AudioEngine.SFX_HIT_IMPACT),
                "存在正式 WAV 时应直接选用外部音效，缺失时自动回落程序合成音");

        Path cached = audio.getOrSynthesizeFallbackWav(AssetKeys.SFX_MELEE_SLASH);
        assertNotNull(cached);
        assertTrue(Files.exists(cached) && Files.size(cached) > 44);
    }
}
