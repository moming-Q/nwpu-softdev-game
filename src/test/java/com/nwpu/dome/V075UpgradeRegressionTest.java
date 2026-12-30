package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.api.WorldView;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.strategy.RuleBasedAiCommandSource;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.EndlessRecordStore;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.5 终极视觉精修、Boss 蓄力大招、无尽深渊模式、纯策略补强与 AI 微调回归测试。
 */
class V075UpgradeRegressionTest {

    @Test
    void newV075AssetsExistWithTransparentCornersAndCorrectDimensions() {
        AssetManager assets = new AssetManager();

        Image sand = assets.getImage(VfxFlipbookEngine.VFX_BOSS_SAND_WAVE).orElseThrow();
        assertEquals(512.0, sand.getWidth(), 0.01);
        assertTransparentCorners(sand, "vfx_boss_sand_wave.png");

        Image[] chargeFrames = assets.getAutoFlipbookFrames(VfxFlipbookEngine.VFX_BOSS_CHARGE_LOOP).orElseThrow();
        assertEquals(6, chargeFrames.length, "Boss 蓄力涡流应为 6 帧");
        assertEquals(512.0, chargeFrames[0].getWidth(), 0.01);
        assertEquals(512.0, chargeFrames[0].getHeight(), 0.01);
        assertTransparentCorners(chargeFrames[0], "vfx_boss_charge_loop[0]");

        Image[] beamFrames = assets.getSpriteSheetFrames(VfxFlipbookEngine.VFX_BOSS_ULT_BEAM, 8).orElseThrow();
        assertEquals(8, beamFrames.length, "Boss 横扫光束应为 8 帧宽幅");
        assertEquals(960.0, beamFrames[0].getWidth(), 0.01);
        assertEquals(360.0, beamFrames[0].getHeight(), 0.01);
        assertTransparentCorners(beamFrames[3], "vfx_boss_ult_beam[3]");

        assertNotNull(getClass().getResource("/assets/" + AudioEngine.SFX_BOSS_ULT), "sfx_boss_ult.wav 必须已入库");
        assertTrue(AudioEngine.KNOWN_SFX_KEYS.contains(AudioEngine.SFX_BOSS_ULT));
    }

    @Test
    void beaconTipIsAboveCommander07AndAxIuBodyScalesAreUnified() {
        double tipY = SpriteRenderer.resolveBeaconTipY(518.0);
        // 塔高 376，塔尖水晶 = 518 - 376 + 376*0.14 ≈ 194.64，高于所有三关 07 胸口且塔顶尖端 142 高于 07 头顶
        assertEquals(142.0 + 376.0 * 0.14, tipY, 0.01);
        for (int lv = 1; lv <= 3; lv++) {
            BattleCanvasView.PlatformAnchor a = BattleCanvasView.resolvePlatformAnchor(lv);
            assertEquals(518.0, a.beaconY(), 0.001);
            assertTrue(a.beaconY() - SpriteRenderer.BEACON_TOWER_DRAW_HEIGHT < a.captainY() - 96.0,
                    "关卡 " + lv + " 防御塔塔顶必须高于上层指挥官 07 头顶");
        }
        assertEquals(138.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.IDLE), 0.001);
        assertEquals(138.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.RUN), 0.001);
        assertEquals(138.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.PARRY), 0.001);
        assertEquals(226.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.ATTACK), 0.001);
        assertEquals(270.0, SpriteRenderer.HEAVY_VANGUARD_DRAW_SIZE, 0.001);
        assertEquals(1, BattleCanvasView.resolveVisualLevelId(3, true, 1));
        assertEquals(2, BattleCanvasView.resolveVisualLevelId(3, true, 2));
        assertEquals(3, BattleCanvasView.resolveVisualLevelId(3, true, 3));
        assertEquals(1, BattleCanvasView.resolveVisualLevelId(3, true, 4));
    }

    @Test
    void endlessFormulasAndRecordStorePersistBestWaveAndScore(@TempDir Path tempDir) {
        assertEquals(1.0, WaveSpawner.endlessHpMultiplier(1), 1e-6);
        assertEquals(1.0 + 0.16 * 4 + 0.015 * 16, WaveSpawner.endlessHpMultiplier(5), 1e-6);
        assertEquals(1.0, WaveSpawner.endlessDamageMultiplier(1), 1e-6);
        assertEquals(3.0, WaveSpawner.endlessDamageMultiplier(30), 1e-6);

        Path recPath = tempDir.resolve("endless-record.properties");
        assertEquals(EndlessRecordStore.EndlessRecord.EMPTY, EndlessRecordStore.load(recPath));
        EndlessRecordStore.RecordUpdate u1 = EndlessRecordStore.recordRun(recPath, 4, 1200);
        assertTrue(u1.isNewRecord());
        assertEquals(4, u1.record().bestWave());
        assertEquals(1200, u1.record().bestScore());

        EndlessRecordStore.RecordUpdate u2 = EndlessRecordStore.recordRun(recPath, 2, 1800);
        assertFalse(u2.newBestWave());
        assertTrue(u2.newBestScore());
        assertEquals(4, EndlessRecordStore.load(recPath).bestWave());
        assertEquals(1800, EndlessRecordStore.load(recPath).bestScore());
    }

    @Test
    void pureStrategyBuffIsStrictlyIsolatedFromDualSync() {
        ConfigRepository cfg = new InMemoryConfigRepository();

        // DUAL_SYNC 基准不受影响
        SimpleEventBus dualBus = new SimpleEventBus();
        UpperStrategySystem dualStrat = new UpperStrategySystem(dualBus, cfg, 42L, 1);
        dualStrat.setEnhancedPacingEnabled(true);
        dualStrat.setEnhancedCombatMode(true);
        int dualStartDust = dualStrat.blueDust();
        CombatArenaSystem dualArena = new CombatArenaSystem(dualBus, cfg, 1, GameMode.DUAL_SYNC, 42L);
        assertEquals(100, dualArena.getBeaconMaxHp());
        assertEquals(7.0, dualStrat.getAutoSupplyInterval(), 1e-6);
        assertEquals(0.0, dualStrat.getEmergencySupplyCooldownSeconds(), 1e-6,
                "抽牌已取消冷却，纯策略不再以缩短抽牌 CD 作为补强");
        assertEquals(20, dualStrat.nextDrawCost());

        // UPPER_ONLY 纯策略补强生效
        SimpleEventBus pureBus = new SimpleEventBus();
        UpperStrategySystem pureStrat = new UpperStrategySystem(pureBus, cfg, 42L, 1);
        pureStrat.setEnhancedPacingEnabled(true);
        pureStrat.setEnhancedCombatMode(true);
        pureStrat.setPureStrategyBuffEnabled(true);
        CombatArenaSystem pureArena = new CombatArenaSystem(pureBus, cfg, 1, GameMode.UPPER_ONLY, 42L);
        pureArena.applyPureStrategyBeaconBuff();

        assertEquals(dualStartDust + 60, pureStrat.blueDust());
        assertEquals(135, pureArena.getBeaconMaxHp());
        assertEquals(4.2, pureStrat.getAutoSupplyInterval(), 1e-6);
        assertEquals(0.0, pureStrat.getEmergencySupplyCooldownSeconds(), 1e-6);
        assertEquals(10, pureStrat.nextDrawCost());

        int beforeKill = pureStrat.blueDust();
        pureBus.publish(new GameEvent.EnemyKilled(1, 1, 500, 500, 20, 100, false));
        assertEquals(beforeKill + 35, pureStrat.blueDust(), "纯策略蓝尘收益应为 1.75x (20->35)");
    }

    @Test
    void tunedAiInterruptsChargingBossFirstAndNeverCastsWithEmptyField() {
        ConfigRepository cfg = new InMemoryConfigRepository();
        RuleBasedAiCommandSource ai = new RuleBasedAiCommandSource(cfg, true, false);
        boolean[] charging = {true};
        ai.setBossChargingSupplier(() -> charging[0]);

        CardView sonic = new CardView(0, 103, "地穹声波雷 I", Element.SONIC_STUN, EcologyFaction.NEUTRAL, 1, 2, false);
        CardView heatA = new CardView(1, 101, "白垩热熔弹 I", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 1, 1, false);
        CardView heatB = new CardView(2, 101, "白垩热熔弹 I", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 1, 1, false);
        EnemyView boss = new EnemyView(9, 5, "潮喉", 840.0, 474.0, 46.0, 1400, 1400, false, false, 0, false, false, true, 1);

        // 1. Boss 蓄力期：优先出 SONIC_STUN 打断，高于合成热熔弹
        WorldView bossWorld = stubWorld(List.of(boss), List.of(sonic, heatA, heatB), 3, 50);
        List<Command> c1 = ai.poll(bossWorld, 0L);
        assertEquals(1, c1.size());
        assertInstanceOf(Command.CastCard.class, c1.getFirst());
        assertEquals(0, ((Command.CastCard) c1.getFirst()).slotIndex());

        // 2. 无怪空场：绝不空放大招或出牌，只合成同级牌
        charging[0] = false;
        WorldView emptyWorld = stubWorld(List.of(), List.of(sonic, heatA, heatB), 3, 50);
        List<Command> c2 = ai.poll(emptyWorld, 10L);
        assertEquals(List.of(new Command.MergeCard(1, 2)), c2);
        // 无可合成且空场：不放单牌也不放大招
        WorldView noMergeEmpty = stubWorld(List.of(), List.of(sonic), 3, 50);
        assertTrue(ai.poll(noMergeEmpty, 20L).stream().noneMatch(cmd -> cmd instanceof Command.CastCard || cmd instanceof Command.CastUltimate));
    }

    private static WorldView stubWorld(List<EnemyView> enemies, List<CardView> hand, int ultPts, int dust) {
        return new WorldView() {
            @Override public List<EnemyView> enemies() { return enemies; }
            @Override public PlayerView lower() { return PlayerView.inactive(); }
            @Override public List<CardView> handCards() { return hand; }
            @Override public GameMode mode() { return GameMode.AI_ASSIST_UPPER; }
            @Override public int blueDust() { return dust; }
            @Override public int nextDrawCost() { return 20; }
            @Override public int beaconHp() { return 120; }
            @Override public int beaconMaxHp() { return 120; }
            @Override public int ashMark() { return 35; }
            @Override public int ultimatePoints() { return ultPts; }
            @Override public int suppressorCount() { return 2; }
            @Override public int currentWave() { return 1; }
            @Override public int totalWaves() { return 3; }
            @Override public long tick() { return 0L; }
        };
    }

    private static void assertTransparentCorners(Image img, String label) {
        PixelReader pr = img.getPixelReader();
        assertNotNull(pr);
        int w = (int) img.getWidth();
        int h = (int) img.getHeight();
        assertEquals(0.0, pr.getColor(0, 0).getOpacity(), 0.02, label + " 左上角必须透明");
        assertEquals(0.0, pr.getColor(w - 1, 0).getOpacity(), 0.02, label + " 右上角必须透明");
        assertEquals(0.0, pr.getColor(0, h - 1).getOpacity(), 0.02, label + " 左下角必须透明");
        assertEquals(0.0, pr.getColor(w - 1, h - 1).getOpacity(), 0.02, label + " 右下角必须透明");
    }
}
