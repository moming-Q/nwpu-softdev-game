package com.nwpu.dome;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleSession;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.StressBenchmarkRunner;
import com.nwpu.dome.engine.TacticalGuideOverlay;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.system.CodexPane;
import com.nwpu.dome.system.LevelSelectPane;
import com.nwpu.dome.system.MainMenuPane;
import com.nwpu.dome.system.Permission;
import com.nwpu.dome.system.PlaytestMode;
import com.nwpu.dome.system.ResultPane;
import com.nwpu.dome.system.UserSession;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 外部试玩测试版（Playtest Mode）专项单元测试：
 * <ul>
 *     <li>默认答辩版模式保持 {@code false} 且 100% 兼容原有菜单、结算与 F3 面板；</li>
 *     <li>试玩模式开启后：{@link MainMenuPane} 仅展示 3 个纯游戏菜单项并隐藏统计/后台/账号名；</li>
 *     <li>{@link ResultPane} 在试玩模式下不暴露 SQLite/数据库文案且隐藏重试按钮；</li>
 *     <li>{@link BattleCanvasView}、{@link TacticalHudRenderer} 与 {@link TacticalGuideOverlay}
 *         完整隐藏 F3 按钮/提示且忽略 {@code togglePerformanceHud()}，并保持引擎与 system 解耦。</li>
 * </ul>
 */
class PlaytestModeTest {

    private static final AtomicBoolean FX_STARTED = new AtomicBoolean(false);
    private String previousPlaytestProperty;

    @BeforeEach
    void captureSystemProperty() {
        previousPlaytestProperty = System.getProperty(PlaytestMode.PROPERTY_KEY);
        System.clearProperty(PlaytestMode.PROPERTY_KEY);
        PlaytestMode.resetFromSystemProperty();
    }

    @AfterEach
    void restorePlaytestMode() {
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

    private static List<Button> collectVisibleButtons(Parent root) {
        List<Button> out = new ArrayList<>();
        collectNodes(root, Button.class, out);
        return out.stream().filter(Node::isVisible).toList();
    }

    private static List<Label> collectVisibleLabels(Parent root) {
        List<Label> out = new ArrayList<>();
        collectNodes(root, Label.class, out);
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

    private static UserSession createAdminSession() {
        return new UserSession(
                1,
                "admin",
                "ADMIN",
                "系统管理员",
                Set.of(
                        Permission.GAME_PLAY.name(),
                        Permission.STATS_SELF.name(),
                        Permission.STATS_ALL.name(),
                        Permission.CONFIG_MANAGE.name()
                )
        );
    }

    private static UserSession createPlayerSession() {
        return new UserSession(
                2,
                "pioneer07",
                "PLAYER",
                "拓荒者玩家",
                Set.of(Permission.GAME_PLAY.name(), Permission.STATS_SELF.name())
        );
    }

    private static MatchResult sampleMatchResult(boolean victory) {
        return new MatchResult(
                1,
                20261223L,
                GameMode.AI_ASSIST_LOWER,
                victory,
                victory ? MatchResult.EndingBranch.BALANCED_RETURN : MatchResult.EndingBranch.DEFEAT,
                2680,
                84,
                50,
                92.5,
                Map.of(),
                Map.of()
        );
    }

    @Test
    void defaultModeIsDisabledAndLauncherFlagActivatesPlaytestMode() {
        assertFalse(PlaytestMode.isEnabled(), "未传参时必须默认关闭试玩模式以保护完整答辩版");
        assertFalse(Launcher.applyLaunchArgs(new String[]{"--other"}));
        assertFalse(PlaytestMode.isEnabled());

        assertTrue(Launcher.applyLaunchArgs(new String[]{"--playtest"}));
        assertTrue(PlaytestMode.isEnabled(), "传入 --playtest 后应激活试玩模式");

        PlaytestMode.setEnabledForTest(false);
        assertFalse(PlaytestMode.isEnabled(), "setEnabledForTest 应允许单测安全覆写");

        PlaytestMode.resetFromSystemProperty();
        assertTrue(PlaytestMode.isEnabled(), "resetFromSystemProperty 应恢复读取系统属性");
    }

    @Test
    void enginePackageNeverImportsSystemPackage() throws IOException {
        try (Stream<Path> walk = Files.walk(Path.of("src", "main", "java", "com", "nwpu", "dome", "engine"))) {
            List<Path> engineFiles = walk.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(engineFiles.isEmpty());
            for (Path file : engineFiles) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                assertFalse(source.contains("com.nwpu.dome.system."),
                        "engine 模块严禁反向依赖 system 包: " + file);
            }
        }
    }

    @Test
    void mainMenuShowsOnlyThreePureGameButtonsInPlaytestAndKeepsFullMenuByDefault() throws Exception {
        runOnFxThread(() -> {
            // 1. 默认模式：完整答辩菜单不受任何影响
            PlaytestMode.setEnabledForTest(false);
            MainMenuPane defaultMenu = new MainMenuPane(
                    createAdminSession(), () -> {}, () -> {}, () -> {}, () -> {}, () -> {});
            List<String> defaultBtnTexts = collectVisibleButtons(defaultMenu).stream().map(Button::getText).toList();
            assertTrue(defaultBtnTexts.contains("▸  踏 入 落 灰 原"));
            assertTrue(defaultBtnTexts.contains("落 灰 原 博 物 志"));
            assertTrue(defaultBtnTexts.contains("战 绩 编 年 史"));
            assertTrue(defaultBtnTexts.contains("档 案 调 校 台"));
            assertTrue(defaultBtnTexts.contains("退出登录"));
            assertFalse(defaultBtnTexts.contains("退 出 游 戏"));

            // 2. 试玩模式：仅显示 3 个纯游戏菜单项，隐藏统计/后台/退出登录与账号名
            PlaytestMode.setEnabledForTest(true);
            AtomicBoolean exitCalled = new AtomicBoolean(false);
            MainMenuPane playtestMenu = new MainMenuPane(
                    createPlayerSession(), () -> {}, () -> {}, () -> {}, () -> {}, () -> exitCalled.set(true));
            List<Button> playtestButtons = collectVisibleButtons(playtestMenu);
            List<String> playtestBtnTexts = playtestButtons.stream().map(Button::getText).toList();
            assertEquals(List.of("▸  踏 入 落 灰 原", "落 灰 原 博 物 志", "退 出 游 戏"), playtestBtnTexts,
                    "试玩模式主菜单应仅展示 3 个纯游戏菜单项");

            List<String> labelTexts = collectVisibleLabels(playtestMenu).stream().map(Label::getText).toList();
            assertEquals(1, labelTexts.stream().filter(t -> t.contains("v0.7.0")).count(),
                    "主菜单仅应在右下角保留唯一一处 v0.7.0 版本号");
            assertTrue(labelTexts.stream().anyMatch(t -> t.contains("战斗内按 [H] 随时呼出键位与机制指南")));
            assertTrue(labelTexts.stream().noneMatch(t -> t.contains("pioneer07") || t.contains("拓荒者玩家")),
                    "试玩模式主菜单不得暴露课程测试账号");

            playtestButtons.get(2).fire();
            assertTrue(exitCalled.get(), "点击退出游戏应触发退出回调");
        });
    }

    @Test
    void levelSelectAndCodexReplaceAccountIdentityWithPlaytestBadge() throws Exception {
        runOnFxThread(() -> {
            ConfigRepository config = new InMemoryConfigRepository();
            PlaytestMode.setEnabledForTest(true);

            LevelSelectPane levelSelect = new LevelSelectPane(config, createPlayerSession(), req -> {}, () -> {});
            List<String> lsLabels = collectVisibleLabels(levelSelect).stream().map(Label::getText).toList();
            assertTrue(lsLabels.contains(PlaytestMode.BADGE_TEXT));
            assertTrue(lsLabels.stream().noneMatch(t -> t.contains("pioneer07") || t.contains("拓荒者玩家")));

            CodexPane codex = new CodexPane(createPlayerSession(), config, null, () -> {});
            List<String> codexLabels = collectVisibleLabels(codex).stream().map(Label::getText).toList();
            assertTrue(codexLabels.contains(PlaytestMode.BADGE_TEXT));
            assertTrue(codexLabels.stream().noneMatch(t -> t.contains("pioneer07") || t.contains("拓荒者玩家")));
            codex.stopAnimation();
        });
    }

    @Test
    void resultPaneHidesSqliteCopyAndRetryButtonInPlaytestMode() throws Exception {
        runOnFxThread(() -> {
            // 试玩模式即使传入 saved=false 与写入异常，也绝不显示 SQLite/数据库文案、红字报错或重试按钮
            PlaytestMode.setEnabledForTest(true);
            ResultPane playtestResult = new ResultPane(
                    sampleMatchResult(true),
                    createPlayerSession(),
                    false,
                    "Access is denied",
                    () -> {},
                    () -> {},
                    () -> {}
            );
            List<String> labels = collectVisibleLabels(playtestResult).stream().map(Label::getText).toList();
            assertTrue(labels.contains("本局最高分已保存在本地 · 欢迎把游玩手感与建议发给作者！"));
            assertTrue(labels.stream().noneMatch(t ->
                    t.contains("SQLite") || t.contains("数据库") || t.contains("单事务") || t.contains("Access is denied")));

            List<String> buttons = collectVisibleButtons(playtestResult).stream().map(Button::getText).toList();
            assertEquals(List.of("再 战 一 局  ▸", "返 回 营 地"), buttons, "试玩模式结算页应隐藏数据库重试按钮");

            // 默认模式保持原样（失败时显示数据库提示和重试按钮）
            PlaytestMode.setEnabledForTest(false);
            ResultPane defaultFailed = new ResultPane(
                    sampleMatchResult(false),
                    createPlayerSession(),
                    false,
                    "disk full",
                    () -> {},
                    () -> {},
                    () -> {}
            );
            List<String> defaultLabels = collectVisibleLabels(defaultFailed).stream().map(Label::getText).toList();
            assertTrue(defaultLabels.stream().anyMatch(t -> t.contains("数据库")));
            List<String> defaultButtons = collectVisibleButtons(defaultFailed).stream().map(Button::getText).toList();
            assertTrue(defaultButtons.contains("重试保存本局"));
        });
    }

    @Test
    void battleViewHudAndGuideHideF3AndIgnoreTogglePerformanceHudInPlaytestMode() throws Exception {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.AI_ASSIST_LOWER);
        BattleSession session = new BattleSession(
                1, 20261223L, GameMode.AI_ASSIST_LOWER, false,
                config, bus, world, List.of(), (w, tick) -> List.of()
        );

        // 纯无头校验 HUD 与指南浮层状态
        TacticalHudRenderer hudRenderer = new TacticalHudRenderer(new AssetManager(), 40, 80, 3, 20);
        assertFalse(hudRenderer.isPlaytestMode());
        assertTrue(hudRenderer.isF3BadgeVisible());
        assertEquals(TacticalHudRenderer.GUIDE_BTN_X, hudRenderer.resolveGuideButtonX(), 0.001);

        hudRenderer.setPlaytestMode(true);
        assertTrue(hudRenderer.isPlaytestMode());
        assertFalse(hudRenderer.isF3BadgeVisible());
        assertEquals(TacticalHudRenderer.GUIDE_BTN_PLAYTEST_X, hudRenderer.resolveGuideButtonX(), 0.001);
        assertEquals(1252.0, hudRenderer.resolveGuideButtonX() + TacticalHudRenderer.GUIDE_BTN_W, 0.001,
                "隐藏 F3 后 [H]指南 应整齐右对齐至 1252px");

        TacticalGuideOverlay guide = new TacticalGuideOverlay();
        assertTrue(guide.getGlobalControlLines().stream().anyMatch(l -> l.contains("[F3]")));
        guide.setPlaytestMode(true);
        assertTrue(guide.getGlobalControlLines().stream().noneMatch(l ->
                l.contains("[F3]") || l.contains("[F2]") || l.contains("[F12]")),
                "试玩模式指南浮层应隐藏 F3 与作弊热键提示");
        assertTrue(guide.getGlobalControlLines().stream().anyMatch(l -> l.contains("[F1]")));

        runOnFxThread(() -> {
            BattleCanvasView view = new BattleCanvasView(
                    session, null, new AssetManager(), new StressBenchmarkRunner());
            // 默认模式下 F3 可正常切换
            assertFalse(view.isPlaytestMode());
            assertFalse(view.getPerformanceHud().isVisible());
            view.togglePerformanceHud();
            assertTrue(view.getPerformanceHud().isVisible());

            // 切入试玩模式：立刻收起已打开的 F3 面板，后续 togglePerformanceHud() 直接 no-op
            view.setPlaytestMode(true);
            assertTrue(view.isPlaytestMode());
            assertFalse(view.getPerformanceHud().isVisible(), "开启试玩模式应确保 F3 面板隐藏");
            assertFalse(view.getTacticalHudRenderer().isF3BadgeVisible());
            assertTrue(view.getGuideOverlay().isPlaytestMode());

            view.togglePerformanceHud();
            assertFalse(view.getPerformanceHud().isVisible(), "试玩模式下 togglePerformanceHud() 必须为 no-op");

            // 验证 Canvas 渲染在试玩模式下零异常
            Canvas canvas = new Canvas(1280, 720);
            view.getTacticalHudRenderer().renderTopFloatingHud(
                    canvas.getGraphicsContext2D(), world, false, false, 1.0, 0.5);
            view.getGuideOverlay().show();
            view.getGuideOverlay().setActiveTab(1);
            view.getGuideOverlay().render(canvas.getGraphicsContext2D());
            view.stop();
        });
    }

    @Test
    void allFourGothicTarotCardsLoadAt360x540AndRenderFullBleedCleanly() throws Exception {
        AssetManager assets = new AssetManager();
        for (Element el : Element.values()) {
            var imgOpt = assets.getCardArtImage(el);
            assertTrue(imgOpt.isPresent(), "终版塔罗卡面资源缺失: " + el);
            assertEquals(360.0, imgOpt.get().getWidth(), 0.01, "塔罗卡面宽度应为 360px: " + el);
            assertEquals(540.0, imgOpt.get().getHeight(), 0.01, "塔罗卡面高度应为 540px: " + el);
        }

        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, GameMode.AI_ASSIST_LOWER);
        world.bindHandCards(() -> List.of(
                new CardView(0, 101, "白垩热熔弹", Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 1, 1, false),
                new CardView(1, 102, "苔庭孢子网", Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 2, 1, false),
                new CardView(2, 103, "地穹声波雷", Element.SONIC_STUN, EcologyFaction.NEUTRAL, 3, 2, false),
                new CardView(3, 104, "裂隙气浪脉冲", Element.GALE_KNOCKBACK, EcologyFaction.NEUTRAL, 1, 1, false)
        ));
        TacticalHudRenderer renderer = new TacticalHudRenderer(assets, 40, 80, 3, 20);
        renderer.setPlaytestMode(true);

        runOnFxThread(() -> {
            Canvas canvas = new Canvas(1280, 720);
            renderer.renderHandTray(canvas.getGraphicsContext2D(), world, null, -1, 0, false, 0.5);
            renderer.renderDragTarotCard(canvas.getGraphicsContext2D(), world.handCards().getFirst(),
                    640.0, 360.0, 6.0, true, 0.5);
        });
    }
}
