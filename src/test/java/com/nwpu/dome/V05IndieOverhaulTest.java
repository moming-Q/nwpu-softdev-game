package com.nwpu.dome;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.PlayerView;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LowerAutoAssistCommandSource;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.5.0 独立游戏化大重构验收单元测试（对应 docs/15 模块 1–4）。
 */
class V05IndieOverhaulTest {

    @Test
    void perLevelPlatformAnchorsAlignAllThreeDecksAndMoveLevel3BeaconOutOfPillar() {
        BattleCanvasView.PlatformAnchor a1 = BattleCanvasView.resolvePlatformAnchor(1);
        assertEquals(132.0, a1.beaconX(), 0.001);
        assertEquals(518.0, a1.beaconY(), 0.001);
        assertEquals(248.0, a1.captainX(), 0.001);
        assertEquals(292.0, a1.captainY(), 0.001);

        BattleCanvasView.PlatformAnchor a2 = BattleCanvasView.resolvePlatformAnchor(2);
        assertEquals(132.0, a2.beaconX(), 0.001);
        assertEquals(518.0, a2.beaconY(), 0.001);
        assertEquals(262.0, a2.captainX(), 0.001);
        assertEquals(280.0, a2.captainY(), 0.001);

        BattleCanvasView.PlatformAnchor a3 = BattleCanvasView.resolvePlatformAnchor(3);
        assertEquals(132.0, a3.beaconX(), 0.001);
        assertEquals(518.0, a3.beaconY(), 0.001);
        assertEquals(276.0, a3.captainX(), 0.001);
        assertEquals(306.0, a3.captainY(), 0.001);
    }

    @Test
    void lowerAutoAssistMeleeHysteresisPreventsIdleRunJitter() {
        ConfigRepository config = new InMemoryConfigRepository();
        EventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.AI_ASSIST_LOWER);
        LowerAutoAssistCommandSource ai = new LowerAutoAssistCommandSource(true);

        // 先贴身停步（dx = 40 <= radius 18 + 36 = 54）
        world.bindLowerPlayer(() -> new PlayerView(true, 400.0, 508.0, 1, 100, 100, false, null, 0.0));
        world.bindEnemies(() -> List.of(new EnemyView(1, 1, "灰螨", 440.0, 508.0, 18.0, 50, 50, false, false, 0, false, false, false, 0)));
        List<Command> first = ai.poll(world, 100);
        assertTrue(first.stream().anyMatch(c -> c instanceof Command.Attack));

        // 敌怪微幅击退至 dx = 64（> 54 但 <= 54 + 16 = 70）：仍在滞回死区内，绝不重新发 Move(1)
        world.bindEnemies(() -> List.of(new EnemyView(1, 1, "灰螨", 464.0, 508.0, 18.0, 50, 50, false, false, 0, false, false, false, 0)));
        List<Command> hysteresis = ai.poll(world, 112);
        assertTrue(hysteresis.stream().noneMatch(c -> c instanceof Command.Move),
                "±16px 滞回死区内不应重新触发 Move(1) 造成 IDLE↔RUN 抽搐");

        // 敌怪拉远到 dx = 82（> 70）：恢复追击 Move(1)
        world.bindEnemies(() -> List.of(new EnemyView(1, 1, "灰螨", 482.0, 508.0, 18.0, 50, 50, false, false, 0, false, false, false, 0)));
        List<Command> chase = ai.poll(world, 124);
        assertTrue(chase.stream().anyMatch(c -> c instanceof Command.Move m && m.dir() == 1));
    }

    @Test
    void turretDamageExcludedFromComboAndBreakStampsCappedAtTwoAndLaserPoolsCleanly() {
        EventBus bus = new SimpleEventBus();
        GameJuiceManager juice = new GameJuiceManager(new Random(7L));
        juice.setAssetManager(new AssetManager());
        juice.bindToEventBus(bus);

        // 非近战（UpperAutoTurret 自动炮）绝不计入 COMBO
        bus.publish(new GameEvent.DamageRequest(1, 18, Element.SONIC_STUN, false));
        bus.publish(new GameEvent.DamageRequest(1, 18, Element.SONIC_STUN, false));
        assertEquals(0, juice.getComboCount(), "信标自动炮不得虚增 COMBO");

        // 玩家近战与破绽计入 COMBO
        bus.publish(new GameEvent.DamageRequest(1, 28, Element.PURIFY_HEAT, true));
        assertEquals(1, juice.getComboCount());
        bus.publish(new GameEvent.BreakStrikeTriggered(1, 520.0, 480.0, 60));
        assertEquals(2, juice.getComboCount());

        // 同屏「破！」印章上限 2 个
        juice.spawnBreakStamp(500, 480, true);
        juice.spawnBreakStamp(505, 482, false);
        juice.spawnBreakStamp(510, 484, true);
        assertEquals(2, juice.getActiveStampCount(), "同屏「破！」印章必须限制最多 2 个防糊脸");

        // 信标自动炮能量射线对象池回收
        juice.spawnTurretLaser(78, 282, 600, 490, Element.SONIC_STUN);
        assertEquals(1, juice.getActiveTurretLaserCount());
        for (int i = 0; i < 10; i++) {
            juice.update(0.03);
        }
        assertEquals(0, juice.getActiveTurretLaserCount());
        juice.clear();
    }

    @Test
    void enhancedBossHpScaledUpAndF7InvincibleSkipsAutoRevivePenalty() {
        ConfigRepository config = new InMemoryConfigRepository();
        EventBus bus = new SimpleEventBus();
        CombatArenaSystem bossArena = new CombatArenaSystem(bus, config, 3, GameMode.AI_ASSIST_LOWER, 999L);
        bossArena.enableEnhancedCombatMode();

        BattleWorld world = new BattleWorld(config, bus, 3, GameMode.AI_ASSIST_LOWER);
        world.bindEnemies(bossArena::snapshotEnemies);
        world.bindLowerPlayer(bossArena::snapshotLowerPlayer);
        world.bindBeaconHp(bossArena::getBeaconHp);
        world.bindCurrentWave(bossArena::getCurrentWave);

        // 验证 1-3 增强模式 Boss 血量 = 1400 * 2.15 * 2.2 ≈ 6622
        world.toggleBeaconInvincible();
        assertTrue(world.isBeaconInvincible());
        bus.publish(new GameEvent.WaveOrBossChanged(3, "jump", true, 1));
        for (int i = 0; i < 240; i++) {
            bossArena.update(1.0 / 60.0, world);
        }
        EnemyView boss = bossArena.snapshotEnemies().stream()
                .filter(EnemyView::boss)
                .findFirst()
                .orElse(null);
        assertNotNull(boss, "跳波后 4 秒内应刷出潮喉 Boss");
        assertTrue(boss.maxHp() >= 6000, "v0.5 增强模式潮喉血量应大幅提升至 ~6622，实际=" + boss.maxHp());

        // 1-1 普通怪血量放大至 1.55 * 1.25 ≈ 1.9375x（基础灰螨 60 -> 116，比 v0.4 的 93 提升 +25%）
        CombatArenaSystem l1Arena = new CombatArenaSystem(new SimpleEventBus(), config, 1, GameMode.AI_ASSIST_LOWER, 100L);
        l1Arena.enableEnhancedCombatMode();
        for (int i = 0; i < 180; i++) {
            l1Arena.update(1.0 / 60.0, null);
            if (!l1Arena.snapshotEnemies().isEmpty()) {
                break;
            }
        }
        EnemyView mite = l1Arena.snapshotEnemies().stream().findFirst().orElseThrow();
        assertEquals(116, mite.maxHp(), "1-1 灰螨血量应比 v0.4 (93) 提升 +25% 至 116");

        // 塔罗手牌尺寸契约（90×122 压紧托盘露出战斗路面，6 张居中 345..935）
        assertEquals(90.0, TacticalHudRenderer.CARD_WIDTH, 0.001);
        assertEquals(122.0, TacticalHudRenderer.CARD_HEIGHT, 0.001);
        assertEquals(345.0, TacticalHudRenderer.CARD_START_X, 0.001);
    }

    @Test
    void proceduralSoftVfxTexturesAndFlipbookEngineWorkHeadlessly() {
        AssetManager assets = new AssetManager();
        Image glow = assets.getSoftGlowOrb();
        Image cloud = assets.getPainterlyCloudPuff();
        Image slash = assets.getCrescentSlashTex();
        Image comet = assets.getCometStreakTex();

        assertNotNull(glow);
        assertEquals(96.0, glow.getWidth(), 0.01);
        assertEquals(96.0, glow.getHeight(), 0.01);
        assertNotNull(cloud);
        assertEquals(128.0, cloud.getWidth(), 0.01);
        assertEquals(128.0, cloud.getHeight(), 0.01);
        assertNotNull(slash);
        assertEquals(128.0, slash.getWidth(), 0.01);
        assertEquals(128.0, slash.getHeight(), 0.01);
        assertNotNull(comet);
        assertEquals(128.0, comet.getWidth(), 0.01);
        assertEquals(48.0, comet.getHeight(), 0.01);

        // VfxFlipbookEngine 缺图时安全返回 false 供回退，绝不抛异常
        VfxFlipbookEngine engine = new VfxFlipbookEngine(assets);
        assertFalse(engine.spawn("vfx/nonexistent_vfx_sheet.png", 400, 400, 180, 20, 0, BlendMode.SRC_OVER));
        assertEquals(0, engine.getActiveCount());
        engine.update(0.05);
        engine.clear();

        // 验证自动正方形横排切帧在现有 6 帧 / 6 帧 / 3 帧精灵表上正常工作
        assertEquals(6, assets.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_RUN).orElseThrow().length);
        assertEquals(6, assets.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_ATTACK).orElseThrow().length);
        assertEquals(3, assets.getAutoFlipbookFrames(AssetManager.SHEET_BOSS_TIDE_THROAT).orElseThrow().length);
    }

    @Test
    void allNineVfxFlipbookSheetsSliceWithExpectedFrameCountsAndDriveCombatJuice() {
        AssetManager assets = new AssetManager();
        assertFlipbook(assets, VfxFlipbookEngine.VFX_HEAT_PILLAR, 4, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_SPORE_BURST, 1, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_SONIC_BLAST, 1, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_GALE_SLASH, 12, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_ARC_WAVE, 1, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_HIT_IMPACT, 1, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_BREAK_IMPACT, 1, 512);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_PROJ_FIRE, 8, 256);
        assertFlipbook(assets, VfxFlipbookEngine.VFX_PROJ_ACID, 8, 256);

        // 验证 GameJuiceManager 全面打通 4 元素法术、普通命中与破绽/弹反序列帧并安全池化回收
        GameJuiceManager juice = new GameJuiceManager(new Random(20261227L));
        juice.setAssetManager(assets);
        VfxFlipbookEngine engine = juice.getVfxFlipbookEngine();
        assertNotNull(engine);

        juice.spawnElementalSpellVfx(520.0, 480.0, 110.0, Element.PURIFY_HEAT);
        juice.spawnElementalSpellVfx(560.0, 480.0, 110.0, Element.SPORE_SLOW);
        juice.spawnElementalSpellVfx(600.0, 480.0, 110.0, Element.SONIC_STUN);
        juice.spawnElementalSpellVfx(640.0, 480.0, 110.0, Element.GALE_KNOCKBACK);
        assertTrue(juice.spawnHitImpactFlipbook(500.0, 470.0));
        assertTrue(juice.spawnBreakImpactFlipbook(540.0, 470.0));
        assertEquals(6, engine.getActiveCount(), "4 元素法术 + 普通命中 + 破绽爆花均应成功激活 Flipbook 实例");

        for (int i = 0; i < 25; i++) {
            juice.update(0.05);
        }
        assertEquals(0, engine.getActiveCount(), "所有 Flipbook 实例播完后应自动归还对象池");
        assertTrue(juice.spawnBreakImpactFlipbook(540.0, 470.0));
        assertTrue(engine.getPoolReusedCount() > 0, "Flipbook 对象池应复用已归还实例");
        juice.clear();

        // 顶部蓝尘落点坐标与 Boss 魂系血条留白对齐校验
        assertEquals(320.0, GameJuiceManager.HUD_DUST_TARGET_X, 0.001);
        assertEquals(36.0, GameJuiceManager.HUD_DUST_TARGET_Y, 0.001);
    }

    @Test
    void canvasRenderersStrictlyForbidAddAndScreenBlendModesAndSupportBlackBgPreconversion() throws IOException {
        // 1. 静态门禁护栏：严禁任何生产代码在 JavaFX Canvas 上调用 BlendMode.ADD 或 BlendMode.SCREEN（杜绝 Windows D3D 黑方块）
        try (Stream<Path> walk = Files.walk(Path.of("src", "main", "java"))) {
            List<Path> javaFiles = walk.filter(p -> p.toString().endsWith(".java")).toList();
            for (Path file : javaFiles) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String trimmed = lines.get(i).trim();
                    if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                        continue;
                    }
                    assertFalse(trimmed.contains("BlendMode.ADD") || trimmed.contains("BlendMode.SCREEN"),
                            "禁止在 JavaFX Canvas 生产代码中调用 BlendMode.ADD/SCREEN: " + file + ":" + (i + 1) + " -> " + trimmed);
                }
            }
        }

        // 2. 纯黑底无透明通道贴图加载期自动转为真实透明 RGBA；已带透明通道贴图原样 O(1) 返回
        WritableImage opaqueBlack = new WritableImage(16, 16);
        PixelWriter pw = opaqueBlack.getPixelWriter();
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                pw.setColor(x, y, (x == 8 && y == 8) ? Color.color(1.0, 0.6, 0.2, 1.0) : Color.color(0.0, 0.0, 0.0, 1.0));
            }
        }
        Image converted = AssetManager.convertOpaqueBlackBgToTransparent(opaqueBlack);
        assertNotSame(opaqueBlack, converted);
        assertEquals(0.0, converted.getPixelReader().getColor(0, 0).getOpacity(), 0.001, "纯黑底角像素必须转为全透明");
        assertTrue(converted.getPixelReader().getColor(8, 8).getOpacity() > 0.9, "中心高亮像素必须保留高不透明度");

        WritableImage alreadyRgba = new WritableImage(8, 8);
        alreadyRgba.getPixelWriter().setColor(0, 0, Color.TRANSPARENT);
        assertSame(alreadyRgba, AssetManager.convertOpaqueBlackBgToTransparent(alreadyRgba));
    }

    @Test
    void vanguardScaleConsistencyAirTiltSmoothnessAndBossAttackAnimLinkageWork() {
        // P1: 阿锈三态绘制框精确校准（脚底对齐 y+22，攻击态不缩水）
        assertEquals(138.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.RUN), 0.001);
        assertEquals(138.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.IDLE), 0.001);
        assertEquals(226.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.ATTACK), 0.001);

        // P2: 滞空倾角在 vy=-10 附近完全连续（彻底消除 -4° <-> +5° 跳变抽搐）且钳制在 [-5°, +5°]
        double below = BattleCanvasView.computeTargetAirTiltDeg(-11.0);
        double above = BattleCanvasView.computeTargetAirTiltDeg(-9.0);
        assertTrue(Math.abs(above - below) < 0.05, "滞空倾角在 vy=-10 附近必须平滑连续");
        assertEquals(-5.0, BattleCanvasView.computeTargetAirTiltDeg(-900.0), 0.001);
        assertEquals(5.0, BattleCanvasView.computeTargetAirTiltDeg(900.0), 0.001);

        // P3: Boss 发射弹幕/贴地波时联动触发挥剑动画计时器与起手视觉提示
        ConfigRepository config = new InMemoryConfigRepository();
        EventBus bus = new SimpleEventBus();
        CombatArenaSystem bossArena = new CombatArenaSystem(bus, config, 3, GameMode.AI_ASSIST_LOWER, 20261227L);
        bossArena.enableEnhancedCombatMode();
        BattleWorld world = new BattleWorld(config, bus, 3, GameMode.AI_ASSIST_LOWER);
        world.bindEnemies(bossArena::snapshotEnemies);
        world.bindLowerPlayer(bossArena::snapshotLowerPlayer);
        world.bindBeaconHp(bossArena::getBeaconHp);
        world.bindCurrentWave(bossArena::getCurrentWave);
        world.toggleBeaconInvincible();

        bus.publish(new GameEvent.WaveOrBossChanged(3, "jump", true, 1));
        boolean sawAttackAnim = false;
        GameJuiceManager juice = new GameJuiceManager(new Random(5L));
        juice.setAssetManager(new AssetManager());
        for (int i = 0; i < 420; i++) {
            bossArena.update(1.0 / 60.0, world);
            bossArena.drainVisualCues(juice);
            if (bossArena.isBossAttackAnimating()) {
                sawAttackAnim = true;
                assertTrue(bossArena.getBossAttackAnimProgress() >= 0.0 && bossArena.getBossAttackAnimProgress() <= 1.0);
            }
        }
        assertTrue(sawAttackAnim, "Boss 发射巨石/贴地波时必须联动触发挥剑起手动画计时器");
    }

    private static void assertFlipbook(AssetManager assets, String key, int expectedFrames, int expectedSidePx) {
        Image[] frames = assets.getAutoFlipbookFrames(key).orElseThrow(
                () -> new AssertionError("缺少或无法切帧 VFX 资源: " + key));
        assertEquals(expectedFrames, frames.length, key + " 切帧数量不符");
        for (int i = 0; i < frames.length; i++) {
            assertEquals(expectedSidePx, frames[i].getWidth(), 0.01, key + " frame " + i + " width");
            assertEquals(expectedSidePx, frames[i].getHeight(), 0.01, key + " frame " + i + " height");
        }
    }

    @Test
    void cssFixesPrimaryButtonFocusBugAndDefinesIndieTypographyClasses() throws IOException {
        String css = Files.readString(
                Path.of("src", "main", "resources", "com", "nwpu", "dome", "system", "system.css"),
                StandardCharsets.UTF_8);
        assertTrue(css.contains(".m4-primary:focused"), "必须显式修复 .m4-primary:focused 黑底黑字 Bug");
        assertTrue(css.contains(".m4-primary:focused:hover"));
        assertTrue(css.contains(".m4-menu-link"));
        assertTrue(css.contains(".m4-archive-card"));
        assertTrue(css.contains(".m4-route-node"));
        assertTrue(css.contains(".m4-dossier-panel"));
        assertTrue(css.contains(".m4-scroll-chronicle"));
        assertTrue(css.contains("STSong"));
    }

    @Test
    void vanguardRunSheetIsPresentAndSixFrames() {
        AssetManager manager = new AssetManager();
        Image[] frames = manager.getSpriteSheetFrames(AssetManager.SHEET_VANGUARD_RUN, 6).orElseThrow();
        assertEquals(6, frames.length);
        for (Image frame : frames) {
            assertEquals(512.0, frame.getWidth(), 0.01);
            assertEquals(512.0, frame.getHeight(), 0.01);
        }
    }
}
