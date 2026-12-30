package com.nwpu.dome;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.ConfigRepository.CardDef;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.P5CutInOverlay;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.StoryOverlay;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.strategy.CardEffectDispatcher;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.system.CodexPane;
import com.nwpu.dome.system.MainMenuPane;
import com.nwpu.dome.system.UserSession;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.6.0 玩法深度与演出大升级全量验收单元测试：
 * <ul>
 *     <li>《落灰原博物志》CodexPane 构造、5 生物与 8 技能/卡牌数据及实时沙盒演示无异常；</li>
 *     <li>L1 / L2 / L3 实战伤害与半径真实质变台阶（L2 > 2×L1、L3 > 4×L1）及 L3 真名微特写触发；</li>
 *     <li>锈犬（战狼）视觉绘制框 134px > 灰螨 78px，严守零碰撞半径改动；</li>
 *     <li>VanguardAnimState.JUMP、07 施法态、Boss 行走表与 4 小怪 autoFlipbook 加载切换与回退；</li>
 *     <li>霸屏 P5 Cut-in 几何常数、阿锈受击红闪/白闪、魂系无框进关横幅与静态红线门禁。</li>
 * </ul>
 */
class V06CodexTieredVfxAndAnimTest {

    private static final AtomicBoolean FX_STARTED = new AtomicBoolean(false);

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

    private static CardDef findCard(ConfigRepository config, int cardId) {
        return config.loadCards().stream()
                .filter(c -> c.id() == cardId)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void codexDataAndLivePaneConstructAndRunAllDemosCleanly() throws Exception {
        ConfigRepository config = new InMemoryConfigRepository();

        // 1. 纯数据校验（100% 无头可跑）：全部 5 种生物与 8 项技能/卡牌完整无缺
        List<CodexPane.CreatureEntry> creatures = CodexPane.buildCreatureEntries(config);
        assertEquals(5, creatures.size(), "博物志应收录落灰原全部 5 种生物");
        assertEquals("灰螨", creatures.get(0).name());
        assertEquals("闪蛾", creatures.get(1).name());
        assertEquals("孢鼠", creatures.get(2).name());
        assertTrue(creatures.get(3).name().contains("锈犬"));
        assertTrue(creatures.get(4).name().contains("潮喉"));
        assertEquals(134.0, creatures.get(3).visualSizePx(), 0.001);
        assertEquals(78.0, creatures.get(0).visualSizePx(), 0.001);

        List<CodexPane.SkillEntry> skills = CodexPane.buildSkillEntries(config);
        assertEquals(8, skills.size(), "博物志应收录 4 元素卡 + 阿锈 3 主动技 + 1 共鸣大招");
        long cardCount = skills.stream().filter(s -> s.kind() == CodexPane.SkillKind.ELEMENTAL_CARD).count();
        long activeCount = skills.stream().filter(s -> s.kind() == CodexPane.SkillKind.VANGUARD_ACTIVE).count();
        long ultCount = skills.stream().filter(s -> s.kind() == CodexPane.SkillKind.ULTIMATE).count();
        assertEquals(4, cardCount);
        assertEquals(3, activeCount);
        assertEquals(1, ultCount);

        // 2. MainMenuPane 保持旧 5 参构造器向后兼容，并新增 6 参构造器接入博物志
        Constructor<MainMenuPane> legacyCtor = MainMenuPane.class.getConstructor(
                UserSession.class, Runnable.class, Runnable.class, Runnable.class, Runnable.class);
        Constructor<MainMenuPane> codexCtor = MainMenuPane.class.getConstructor(
                UserSession.class, Runnable.class, Runnable.class, Runnable.class, Runnable.class, Runnable.class);
        assertNotNull(legacyCtor);
        assertNotNull(codexCtor);

        // 3. FX 线程实测构建 CodexPane 并遍历全部 3 页签与 L1/L2/L3/大招沙盒演示
        if (ensureFxToolkit()) {
            AtomicReference<Throwable> err = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    CodexPane pane = new CodexPane(config, () -> {});
                    assertEquals(5, pane.getCreatureEntries().size());
                    assertEquals(8, pane.getSkillEntries().size());

                    // Tab 1: 遍历 5 生物 + 受击与蓄力演示
                    pane.selectTab(CodexPane.TAB_CREATURES);
                    for (int i = 0; i < 5; i++) {
                        pane.selectCreature(i);
                        pane.triggerCreatureHitDemo();
                        pane.toggleCreatureChargeDemo();
                        pane.stepSimulation(0.05);
                        pane.renderStageFrame();
                        pane.toggleCreatureChargeDemo();
                    }

                    // Tab 2: 试放 L1 / L2 / L3 满级演出 + 阿锈 3 主动技 + 大招 Cut-in
                    pane.selectTab(CodexPane.TAB_SKILLS);
                    pane.selectSkill(0); // 白垩热熔弹
                    pane.triggerSkillDemo(1);
                    pane.stepSimulation(0.05);
                    pane.triggerSkillDemo(2);
                    pane.stepSimulation(0.05);
                    pane.triggerSkillDemo(3);
                    assertTrue(pane.getSandboxJuice().isLevel3BannerActive(), "沙盒试放 L3 必须触发满级真名横幅");
                    pane.stepSimulation(0.08);
                    pane.renderStageFrame();

                    pane.selectSkill(4); // 电弧剑气
                    pane.triggerSkillDemo(1);
                    pane.selectSkill(5); // 铁壁弹反
                    pane.triggerSkillDemo(1);
                    pane.selectSkill(6); // 极限闪避
                    pane.triggerSkillDemo(1);
                    pane.selectSkill(7); // 共鸣大招
                    pane.triggerSkillDemo(1);
                    assertTrue(pane.getSandboxCutIn().isActive(), "沙盒演示大招必须激活 P5CutInOverlay");
                    pane.stepSimulation(0.18);
                    pane.renderStageFrame();

                    // Tab 3: 键位与机制速查
                    pane.selectTab(CodexPane.TAB_CONTROLS);
                    assertEquals(CodexPane.TAB_CONTROLS, pane.getActiveTabIndex());
                    pane.stopAnimation();
                } catch (Throwable t) {
                    err.set(t);
                } finally {
                    done.countDown();
                }
            });
            assertTrue(done.await(10, TimeUnit.SECONDS), "CodexPane FX 验证超时");
            if (err.get() != null) {
                fail("CodexPane 构造或交互演武抛出异常", err.get());
            }
        }
    }

    @Test
    void enhancedCardTierScalingCreatesRealL1L2L3JumpsAndTriggersLevel3TrueNameCutIn() {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        List<GameEvent.AreaEffectRequest> events = new ArrayList<>();
        bus.subscribe(GameEvent.AreaEffectRequest.class, events::add);

        CardEffectDispatcher dispatcher = new CardEffectDispatcher(bus, config);
        // 默认 false 严格保持旧单测兼容
        assertFalse(dispatcher.isEnhancedCombatMode());
        dispatcher.dispatchCard(findCard(config, 101), 500, 480, false, false);
        dispatcher.dispatchCard(findCard(config, 201), 500, 480, false, false);
        assertEquals(55, events.get(0).baseAmount());
        assertEquals(92, events.get(1).baseAmount());
        assertEquals(165.0, events.get(1).radius(), 0.001);

        // 开启实战质变倍率：L2 > 2×L1 (+45px, 1.35x 控场)，L3 > 4×L1 (+95px, 1.65x 控场)
        events.clear();
        dispatcher.setEnhancedCombatMode(true);
        assertTrue(dispatcher.isEnhancedCombatMode());

        int[][] cardTriples = {
                {101, 201, 301}, // 白垩热熔
                {102, 202, 303}, // 苔庭孢子
                {103, 203, 305}, // 地穹声波
                {104, 204, 307}  // 裂隙气浪
        };
        for (int[] triple : cardTriples) {
            events.clear();
            CardDef c1 = findCard(config, triple[0]);
            CardDef c2 = findCard(config, triple[1]);
            CardDef c3 = findCard(config, triple[2]);
            dispatcher.dispatchCard(c1, 600, 480, false, false);
            dispatcher.dispatchCard(c2, 600, 480, false, false);
            dispatcher.dispatchCard(c3, 600, 480, false, false);

            GameEvent.AreaEffectRequest r1 = events.get(0);
            GameEvent.AreaEffectRequest r2 = events.get(1);
            GameEvent.AreaEffectRequest r3 = events.get(2);

            assertTrue(r2.baseAmount() > r1.baseAmount() * 2,
                    c2.name() + " L2 伤害必须大于 2×L1，actual=" + r2.baseAmount() + ", L1=" + r1.baseAmount());
            assertTrue(r3.baseAmount() > r1.baseAmount() * 4,
                    c3.name() + " L3 伤害必须大于 4×L1，actual=" + r3.baseAmount() + ", L1=" + r1.baseAmount());
            assertEquals(r1.radius() + 45.0, r2.radius(), 0.001);
            assertEquals(r1.radius() + 95.0, r3.radius(), 0.001);
            assertTrue(r2.statusSeconds() >= r1.statusSeconds() * 1.35 - 1e-6);
            assertTrue(r3.statusSeconds() >= r1.statusSeconds() * 1.65 - 1e-6);
        }

        // 热熔 L3 核爆伤害应处于 255~280 爽感区间
        int heatL3 = dispatcher.effectiveDamageFor(findCard(config, 301));
        assertTrue(heatL3 >= 255 && heatL3 <= 280, "热熔 L3 核爆伤应在 255~280，实际=" + heatL3);

        // UpperStrategySystem 开关透传
        UpperStrategySystem strategy = new UpperStrategySystem(new SimpleEventBus(), config, 42L, 1);
        assertFalse(strategy.isEnhancedCombatMode());
        strategy.setEnhancedCombatMode(true);
        assertTrue(strategy.isEnhancedCombatMode());

        // L3 真名微特写横幅 + 0.06s 顿帧 + 三连放大序列帧触发与自动结束
        AssetManager assets = new AssetManager();
        GameJuiceManager juice = new GameJuiceManager(new Random(2026L));
        juice.setAssetManager(assets);
        juice.spawnTieredSpellVfx(640, 480, 245.0, Element.PURIFY_HEAT, 3, null);
        assertTrue(juice.isLevel3BannerActive());
        assertEquals("白 垩 焚 天 · 熔 炉 倾 覆", juice.getLevel3BannerTitle());
        assertEquals(GameJuiceManager.HITSTOP_L3_BURST, juice.getHitstopRemaining(), 1e-9);
        assertTrue(juice.getTrauma() >= 0.55 - 1e-9);
        assertTrue(juice.getVfxFlipbookEngine().getActiveCount() >= 3, "L3 应触发 3 组错位连环序列帧");

        // 推进 0.36s 后 L3 微特写横幅自动收束
        for (int i = 0; i < 6; i++) {
            juice.update(0.06);
        }
        assertFalse(juice.isLevel3BannerActive());
    }

    @Test
    void rustHoundDrawBoxIs134pxGreaterThanAshMite78pxWhileCollisionRadiiStayFrozen() {
        assertEquals(78.0, SpriteRenderer.resolveEnemyDrawSize(1), 0.001);
        assertEquals(96.0, SpriteRenderer.resolveEnemyDrawSize(2), 0.001);
        assertEquals(96.0, SpriteRenderer.resolveEnemyDrawSize(3), 0.001);
        assertEquals(134.0, SpriteRenderer.resolveEnemyDrawSize(4), 0.001);
        assertEquals(416.0, SpriteRenderer.resolveEnemyDrawSize(5), 0.001);
        assertTrue(SpriteRenderer.resolveEnemyDrawSize(4) > SpriteRenderer.resolveEnemyDrawSize(1));

        // 碰撞半径严禁改动
        assertEquals(18.0, WaveSpawner.RADIUS_MITE, 0.001);
        assertEquals(20.0, WaveSpawner.RADIUS_MOTH, 0.001);
        assertEquals(20.0, WaveSpawner.RADIUS_RAT, 0.001);
        assertEquals(26.0, WaveSpawner.RADIUS_HOUND, 0.001);
        assertEquals(46.0, WaveSpawner.RADIUS_BOSS, 0.001);
    }

    @Test
    void vanguardJumpCaptainCastBossWalkAndAutoFlipbookFallbackWorkSafely() {
        AssetManager assets = new AssetManager();
        SpriteRenderer renderer = new SpriteRenderer(assets);

        // 1. VanguardAnimState.JUMP 注册且绘制框一致
        assertEquals(SpriteRenderer.VanguardAnimState.JUMP, SpriteRenderer.VanguardAnimState.valueOf("JUMP"));
        assertEquals(152.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.JUMP), 0.001);

        // 2. 新动作表热插拔键名完整可查，缺图时优雅回退不抛异常
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_JUMP));
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_CAPTAIN_CAST));
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_BOSS_TIDE_THROAT_WALK));
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_ENEMY_ASH_MITE));
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_ENEMY_FLASH_MOTH));
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_ENEMY_SPORE_RAT));
        assertNotNull(assets.getAutoFlipbookFrames(AssetManager.SHEET_ENEMY_RUST_HOUND));
        assertNotNull(assets.getAutoFlipbookHitFlashFrames(AssetManager.SHEET_VANGUARD_RUN));
        assertEquals(6, assets.getAutoFlipbookHitFlashFrames(AssetManager.SHEET_VANGUARD_RUN).orElseThrow().length);

        // 3. 动态表检测器可安全查询（无图返回 false，不抛异常）
        for (int defId = 1; defId <= 5; defId++) {
            final int id = defId;
            assertDoesNotThrow(() -> renderer.hasEnemyDynamicSheet(id));
        }

        // 4. P5 霸屏 Cut-in 几何常数 + 原有时序零破坏
        assertEquals(162.0, P5CutInOverlay.BANNER_HALF_HEIGHT, 0.001);
        assertEquals(480.0, P5CutInOverlay.PORTRAIT_DRAW_SIZE, 0.001);
        assertEquals(0.65, P5CutInOverlay.TOTAL_DURATION, 1e-9);
        assertEquals(0.48, P5CutInOverlay.IMPACT_TIME, 1e-9);

        // 5. 拖拽物理惯性倾斜、合成星环爆花、阿锈受击红闪/白闪与魂系无框进关横幅
        assertEquals(-12.0, BattleCanvasView.computeDragTiltDeg(-2000.0), 0.001);
        assertEquals(12.0, BattleCanvasView.computeDragTiltDeg(2000.0), 0.001);
        assertEquals("烈焰宽刃", TacticalHudRenderer.resolveEnchantWeaponName(Element.PURIFY_HEAT));

        GameJuiceManager juice = new GameJuiceManager(new Random(77L));
        juice.setAssetManager(assets);
        juice.triggerPlayerHurtFeedback();
        assertTrue(juice.isPlayerHurtFlashing());
        assertTrue(juice.isPlayerHitWhiteFlashing());
        juice.update(0.06);
        juice.update(0.06);
        assertFalse(juice.isPlayerHitWhiteFlashing(), "0.10s 白闪应在 0.12s 后熄灭");
        assertTrue(juice.isPlayerHurtFlashing(), "0.24s 屏幕暗红边闪在 0.12s 时应仍可见");
        juice.update(0.08);
        juice.update(0.08);
        assertFalse(juice.isPlayerHurtFlashing());

        juice.triggerHandMergeBurst(2);
        assertEquals(1, juice.getActiveHandMergeBurstCount());
        assertTrue(juice.getHandSlotMergePop(2) > 1.2);
        for (int i = 0; i < 6; i++) {
            juice.update(0.10);
        }
        assertEquals(0, juice.getActiveHandMergeBurstCount());

        StoryOverlay story = new StoryOverlay();
        story.showLevelIntroBanner(1);
        assertFalse(story.isVisible(), "魂系进关横幅绝不得阻塞操作");
        assertTrue(story.isBannerActive());
        assertTrue(story.getBannerTitle().contains("灰 井 出 口"));
        for (int i = 0; i < 20; i++) {
            story.update(0.10);
        }
        assertFalse(story.isBannerActive(), "1.8s 后魂系横幅应自动淡出结束");

        // 6. 07 施法渲染与阿锈 JUMP 渲染在 Canvas 上零异常
        if (ensureFxToolkit()) {
            Canvas c = new Canvas(400, 300);
            GraphicsContext gc = c.getGraphicsContext2D();
            assertDoesNotThrow(() -> renderer.renderUpperCaptain(gc, 180, 220, 0.5, Element.PURIFY_HEAT, 1.0));
            assertDoesNotThrow(() -> renderer.renderLowerVanguard(gc,
                    new com.nwpu.dome.api.PlayerView(true, 180, 420, 1, 80, 100, false, Element.SONIC_STUN, 4.0),
                    SpriteRenderer.VanguardAnimState.JUMP, 0.0, 0.0, -120.0, true, -3.0, 1.0, 1.0, 1.0));
        }
    }

    @Test
    void staticGuardrailsEnforceZeroAddScreenBlendAndZeroSetEffect() throws IOException {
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
                            "禁止 BlendMode.ADD/SCREEN: " + file + ":" + (i + 1) + " -> " + trimmed);
                    assertFalse(trimmed.contains(".setEffect("),
                            "禁止 setEffect: " + file + ":" + (i + 1) + " -> " + trimmed);
                }
            }
        }
    }
}
