package com.nwpu.dome;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.ArenaHazardZone;
import com.nwpu.dome.combat.ProjectileManager;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.FixedSonicSkill;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.P5CutInOverlay;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.TacticalGuideOverlay;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.system.CodexPane;
import com.nwpu.dome.system.DarkWindowChrome;
import com.nwpu.dome.system.LevelSelectPane;
import com.nwpu.dome.system.MainMenuPane;
import com.nwpu.dome.ui.UiKit;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.text.Font;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.1 UI 终极精修（UiKit 12 色板、护盾对齐、博物志 16 卡图鉴与演示动画减速）验收测试。
 */
class V071UiPolishAndCodexCardTest {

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

    @Test
    void rustHoundShieldWrapsFullSpriteBodyAndBossShieldAlignsProperly() {
        EnemyView hound = new EnemyView(1, 4, "重甲锈犬·战狼",
                600.0, 502.0, 26.0, 200, 416,
                false, true, 120, false, false, false, 0);
        SpriteRenderer.ShieldBounds hb = SpriteRenderer.computeEnemyShieldBounds(
                hound, hound.y(), SpriteRenderer.DRAW_SIZE_RUST_HOUND, true);
        assertEquals(600.0, hb.cx(), 0.001);
        assertTrue(hb.cy() < hound.y(), "锈犬护盾中心必须位于体心上方（而非陷进腿部 bodyY）");
        assertTrue(hb.rx() >= 65.0, "锈犬护盾水平半径必须覆盖 134px 宽体贴图");
        assertTrue(hb.ry() >= 42.0, "锈犬护盾垂直半径必须完整覆盖躯干与背部装甲");
        assertTrue(hb.cy() + hb.ry() >= SpriteRenderer.GROUND_Y - 12.0,
                "锈犬护盾底部应自然接地覆盖四足");

        EnemyView boss = new EnemyView(2, 5, "沙渊霸主·潮喉",
                900.0, 478.0, 46.0, 2000, 6622,
                false, true, 220, false, false, true, 3);
        SpriteRenderer.ShieldBounds bb = SpriteRenderer.computeEnemyShieldBounds(
                boss, boss.y(), SpriteRenderer.BOSS_DRAW_SIZE, true);
        assertTrue(bb.rx() >= 180.0 && bb.ry() >= 140.0, "416px Boss 护盾必须完整包裹巨像");

        EnemyView moth = new EnemyView(3, 2, "闪蛾",
                700.0, 320.0, 20.0, 120, 155,
                true, true, 60, false, false, false, 0);
        SpriteRenderer.ShieldBounds mb = SpriteRenderer.computeEnemyShieldBounds(
                moth, moth.y(), SpriteRenderer.DRAW_SIZE_FLASH_MOTH, true);
        assertEquals(320.0, mb.cy(), 0.001);
        assertTrue(mb.rx() >= 44.0);
    }

    @Test
    void codexCompendiumHasAll16TieredCardsAndCalmAnimationSpeed() throws Exception {
        assertTrue(CodexPane.CREATURE_ANIM_TIME_SCALE < 0.60, "图鉴生物演示动画应放缓至稳重展示节奏");
        assertTrue(CodexPane.SANDBOX_ENEMY_ANIM_TIME_SCALE < 0.70, "图鉴沙盒标靶动画应适度放缓");

        ConfigRepository config = new InMemoryConfigRepository();
        List<CodexPane.CardTierEntry> cards = CodexPane.buildCardCompendiumEntries(config);
        assertEquals(16, cards.size(), "卡牌图鉴应完整收录 4 系 × 4 档位共 16 张进化卡牌");

        for (Element el : Element.values()) {
            long count = cards.stream().filter(c -> c.element() == el).count();
            assertEquals(4, count, el + " 系应包含 L1/L2/L3A/L3B 共 4 张");
        }
        assertTrue(cards.stream().anyMatch(c -> c.cardDefId() == 101 && c.level() == 1));
        assertTrue(cards.stream().anyMatch(c -> c.cardDefId() == 201 && c.level() == 2));
        assertTrue(cards.stream().anyMatch(c -> c.cardDefId() == 301 && c.level() == 3 && "分支 A".equals(c.branchTag())));
        assertTrue(cards.stream().anyMatch(c -> c.cardDefId() == 308 && c.level() == 3 && "分支 B".equals(c.branchTag())));

        if (ensureFxToolkit()) {
            AtomicReference<Throwable> err = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    CodexPane pane = new CodexPane(config, () -> {});
                    assertEquals(16, pane.getCardCompendiumEntries().size());
                    pane.selectTab(CodexPane.TAB_CARDS);
                    assertEquals(CodexPane.TAB_CARDS, pane.getActiveTabIndex());
                    for (int i = 0; i < 4; i++) {
                        pane.selectCardLineage(i);
                        assertNotNull(pane.getSelectedCardEntry());
                    }
                    pane.selectCardById(305);
                    assertEquals(305, pane.getSelectedCardEntry().cardDefId());

                    // 生物舞台受击预览应安全驱动且无异常
                    pane.selectTab(CodexPane.TAB_CREATURES);
                    pane.selectCreature(3); // 重甲锈犬
                    pane.triggerCreatureHitDemo();
                    pane.stepSimulation(0.05);
                    pane.renderStageFrame();

                    pane.selectTab(CodexPane.TAB_CONTROLS);
                    pane.stopAnimation();
                } catch (Throwable t) {
                    err.set(t);
                } finally {
                    done.countDown();
                }
            });
            assertTrue(done.await(10, TimeUnit.SECONDS));
            if (err.get() != null) {
                fail("CodexPane 16 卡图鉴与演示验证异常", err.get());
            }
        }
    }

    @Test
    void copyCleanupRemovesDevJargonAndOverclockDrillTitleIsShortened() throws Exception {
        assertEquals("过载刃", TacticalAugmentSystem.Augment.OVERCLOCK_DRILL.title);
        assertEquals(30.0, DarkWindowChrome.TITLE_BAR_HEIGHT, 0.001);

        TacticalGuideOverlay guide = new TacticalGuideOverlay();
        guide.setPlaytestMode(true);
        assertTrue(guide.getGlobalControlLines().stream().noneMatch(s -> s.contains("[V]")),
                "试玩版百科指南不应保留 [V] AI 调试开关说明");

        // 源码层面核查关键文案无旧黑话
        String codexSrc = Files.readString(Path.of("src/main/java/com/nwpu/dome/system/CodexPane.java"), StandardCharsets.UTF_8);
        assertFalse(codexSrc.contains("120ms 防抖"));
        assertFalse(codexSrc.contains("60FPS 实时引擎渲染"));

        String guideSrc = Files.readString(Path.of("src/main/java/com/nwpu/dome/engine/TacticalGuideOverlay.java"), StandardCharsets.UTF_8);
        assertFalse(guideSrc.contains("120ms 防抖"));
        assertFalse(guideSrc.contains("115px"));

        if (ensureFxToolkit()) {
            AtomicReference<Throwable> err = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    ConfigRepository config = new InMemoryConfigRepository();
                    LevelSelectPane ls = new LevelSelectPane(config, null, req -> {}, () -> {});
                    List<String> allTexts = collectTexts(ls);
                    assertTrue(allTexts.stream().noneMatch(s -> s.contains("令牌=")), "选关文案不应含开发黑话'令牌='");
                    assertTrue(allTexts.stream().noneMatch(s -> s.contains("纯上层保底")), "选关文案不应含'纯上层保底'");
                    assertTrue(allTexts.stream().anyMatch(s -> s.contains("双层同控")));
                    assertTrue(allTexts.stream().anyMatch(s -> s.contains("核心玩法 · 推荐")));
                    assertTrue(allTexts.stream().anyMatch(s -> s.contains("纯策略模式")));
                    assertTrue(allTexts.stream().anyMatch(s -> s.contains("AI 托管阿锈（休闲辅助）")));
                    assertTrue(allTexts.stream().anyMatch(s -> s.contains("∞ · 无尽深渊")));

                    com.nwpu.dome.system.UserSession session = new com.nwpu.dome.system.UserSession(
                            1, "pioneer07", "PLAYER", "拓荒者", java.util.Set.of(com.nwpu.dome.system.Permission.GAME_PLAY.code()));
                    MainMenuPane menu = new MainMenuPane(session, () -> {}, () -> {}, () -> {}, () -> {}, () -> {});
                    List<String> menuTexts = collectTexts(menu);
                    assertTrue(menuTexts.contains("v0.7.0"), "主菜单右下角应显示统一版本号 v0.7.0");
                    assertTrue(menuTexts.stream().noneMatch(s -> s.contains("v0.6.5")));
                } catch (Throwable t) {
                    err.set(t);
                } finally {
                    done.countDown();
                }
            });
            assertTrue(done.await(10, TimeUnit.SECONDS));
            if (err.get() != null) {
                fail("选关/主菜单文案验证异常", err.get());
            }
        }
    }

    @Test
    void uiKitAllPrimitivesAndSplitProjectileLayersRenderCleanly() throws Exception {
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                Canvas canvas = new Canvas(1280, 720);
                GraphicsContext g = canvas.getGraphicsContext2D();
                Font body = Font.font("Microsoft YaHei UI", 12);
                Font big = Font.font("STSong", 14);
                Font key = Font.font("Consolas", 11);

                UiKit.scrims(g, 1280, 720, 1.0);
                UiKit.scrims(g, 1280, 720, 0.7);
                UiKit.panel(g, 20, 20, 200, 60, UiKit.GOLD, true);
                assertTrue(UiKit.keycap(g, "Shift", 30, 30, key, true) >= 24.0);
                UiKit.emptySlot(g, 345, 580, 90, 124, 1, body);
                UiKit.ashGauge(g, 976, 682, 272, 79);
                UiKit.enemyHp(g, 600, 400, 60, 1.0); // 满血隐藏
                UiKit.enemyHp(g, 600, 400, 60, 0.5);
                UiKit.elementOrb(g, 500, 300, UiKit.AMBER, 1.2);
                UiKit.enemyShot(g, 540, 320, 9.0, UiKit.MOSS);
                UiKit.landingMark(g, 620, 520, 38.0, 0.65);
                UiKit.beam(g, 78, 282, 620, 480, 0.8);
                UiKit.interruptPrompt(g, 900, Math.max(108, 266 - 72), 0.7, big, key);
                UiKit.slashBand(g, 1280, 360, 162);

                // 分层弹幕与 HUD 高共鸣值渲染验证
                ConfigRepository cfg = new InMemoryConfigRepository();
                SimpleEventBus bus = new SimpleEventBus();
                BattleWorld world = new BattleWorld(cfg, bus, 1, GameMode.AI_ASSIST_LOWER);
                world.bindUltimatePoints(() -> 13);
                world.bindAshMark(() -> 79);
                TacticalHudRenderer hud = new TacticalHudRenderer(new AssetManager(), 40, 80, 3, 20);
                FixedSonicSkill sonic = new FixedSonicSkill(cfg);
                hud.renderTopFloatingHud(g, world, false, false, 1.0, true, 0.0, 1.0);
                hud.renderHandTray(g, world, null, -1, 0, false, 1.0);
                hud.renderLeftActionDock(g, world, false, false, false, 0, 0, 1.0);
                hud.renderRightStatusDock(g, world, sonic, 1, false, false, 0, 0, 1.0);
                hud.renderRightStatusDock(g, world, sonic, 3, false, true, 0, 0, 1.0);

                ProjectileManager pm = new ProjectileManager(bus);
                pm.spawnArcShell(900, 440, 520, 520, 14, 0.0);
                pm.renderLandingMarks(g);
                pm.renderProjectiles(g);

                ArenaHazardZone hazard = new ArenaHazardZone(1, cfg);
                hazard.render(g, world.lower(), 1.0);
                hazard.render(g, world.lower(), 5.0); // 淡出后安全绘制

                P5CutInOverlay cutIn = new P5CutInOverlay(new AssetManager());
                cutIn.trigger(80, () -> {});
                cutIn.update(0.22);
                cutIn.render(g);
                cutIn.update(0.30);
                cutIn.render(g);
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        if (err.get() != null) {
            fail("UiKit 或分层渲染验证抛出异常", err.get());
        }
    }

    private static List<String> collectTexts(Parent root) {
        List<String> out = new ArrayList<>();
        collectTextsRecursive(root, out);
        return out;
    }

    private static void collectTextsRecursive(Node node, List<String> out) {
        if (node == null) {
            return;
        }
        if (node instanceof Label lbl && lbl.getText() != null && !lbl.getText().isBlank()) {
            out.add(lbl.getText());
        } else if (node instanceof javafx.scene.control.CheckBox cb && cb.getText() != null && !cb.getText().isBlank()) {
            out.add(cb.getText());
        } else if (node instanceof ToggleButton tb) {
            if (tb.getText() != null && !tb.getText().isBlank()) {
                out.add(tb.getText());
            }
            if (tb.getGraphic() != null) {
                collectTextsRecursive(tb.getGraphic(), out);
            }
        }
        if (node instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                collectTextsRecursive(child, out);
            }
        }
    }
}
