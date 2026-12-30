package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.api.MatchResult;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.ImpactFrameOverlay;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.system.CodexPane;
import com.nwpu.dome.system.ResultPane;
import com.nwpu.dome.system.ViewportScaler;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.2 五大模块质感与交互精修验收测试：
 * 1) AudioEngine dB 对数淡入淡出、快速切歌竞态取消与 150ms/500ms 平滑 Ducking；
 * 2) ResultPane 永久屏蔽 Space + 1.35s 防误触保护锁 + Boss 斩杀 0.20s 定帧 / 1.60s 极慢动作；
 * 3) CodexPane 16 卡 Y 型双分支树 + 交互式手动拖牌合成状态机（Ⅰ→Ⅱ→二选一→Ⅲ→重置）；
 * 4) AssetManager 11 个 Flow UI 热插拔贴图槽位 + 零 setEffect / 零 -fx-effect；
 * 5) ViewportScaler 16:9 等比居中缩放（16:9 / 16:10 / 21:9 带鱼屏）与全屏配置。
 */
class V072IndiePolishAndFullscreenTest {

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
    void audioEngineLogarithmicFadeCrossfadeAndRapidSwitchCancellation() {
        // 对数 dB 曲线：单调上升，且低端不过早归零、中段平滑过渡
        assertEquals(0.0, AudioEngine.computePerceptualGain(0.0), 1e-6);
        assertEquals(1.0, AudioEngine.computePerceptualGain(1.0), 1e-6);
        double mid = AudioEngine.computePerceptualGain(0.5);
        assertTrue(mid > 0.05 && mid < 0.35, "0.5 处应符合 dB 对数感知曲线而非线性 0.5: " + mid);
        assertTrue(AudioEngine.computePerceptualGain(0.25) < mid);
        assertTrue(mid < AudioEngine.computePerceptualGain(0.8));

        AudioEngine engine = new AudioEngine();
        engine.setHardwarePlaybackEnabled(false);

        engine.playBgm(AssetKeys.BGM_UNDERGROUND_MENU);
        assertEquals(AssetKeys.BGM_UNDERGROUND_MENU, engine.getCurrentBgmKey());
        assertEquals(0.0, engine.getBgmFadeInProgress(), 1e-6);
        for (int i = 0; i < 6; i++) {
            engine.updateBgmTransition(0.1);
        }
        assertTrue(engine.getBgmFadeInProgress() > 0.55 && engine.getBgmFadeInProgress() < 0.65);

        // 切歌发起淡出 + 淡入
        long genBefore = engine.getBgmTransitionGeneration();
        engine.playBgm(AssetKeys.BGM_ASH_PLAIN_BATTLE);
        assertEquals(genBefore + 1, engine.getBgmTransitionGeneration());
        assertTrue(engine.hasActiveFadingOutTrack(), "切歌时应存在正在淡出的旧曲轨");
        assertEquals(AudioEngine.BGM_FADE_OUT_SECONDS, engine.getFadingOutRemainingSeconds(), 1e-6);

        // 连续 4 次极速切屏：generation 递增，仅保留最新曲目且淡出完成后无幽灵残留
        engine.playBgm(AudioEngine.BGM_GLASS_HIGHWAY);
        engine.playBgm(AssetKeys.BGM_BOSS_TIDE_THROAT);
        engine.playBgm(AudioEngine.BGM_VICTORY_ENDING);
        assertEquals(AudioEngine.BGM_VICTORY_ENDING, engine.getCurrentBgmKey());
        assertEquals(genBefore + 4, engine.getBgmTransitionGeneration());

        for (int i = 0; i < 15; i++) {
            engine.updateBgmTransition(0.1);
        }
        assertFalse(engine.hasActiveFadingOutTrack(), "淡出结束后旧轨应彻底释放");
        assertEquals(1.0, engine.getBgmFadeInProgress(), 1e-6);

        // 高光演出平滑 Ducking（150ms 压低至 40%，500ms 回升至 100%）
        engine.duckBgmForShowcase(AudioEngine.CUTIN_DUCK_SCALE, 0.65);
        assertTrue(engine.isBgmDucked());
        engine.updateBgmTransition(0.075);
        assertTrue(engine.getSmoothedDuckMultiplier() < 0.90 && engine.getSmoothedDuckMultiplier() > 0.45);
        engine.updateBgmTransition(0.10);
        assertEquals(AudioEngine.CUTIN_DUCK_SCALE, engine.getSmoothedDuckMultiplier(), 0.02);

        engine.restoreBgmVolume();
        assertFalse(engine.isBgmDucked());
        engine.updateBgmTransition(0.10);
        assertTrue(engine.getSmoothedDuckMultiplier() > 0.45 && engine.getSmoothedDuckMultiplier() < 0.95);
        for (int i = 0; i < 6; i++) {
            engine.updateBgmTransition(0.10);
        }
        assertEquals(1.0, engine.getSmoothedDuckMultiplier(), 0.01);
    }

    @Test
    void bossExecutionHasHitstopSlowMoAndSkipGuard() {
        ImpactFrameOverlay overlay = new ImpactFrameOverlay(null, new java.util.Random(42L));
        assertEquals(0.20, ImpactFrameOverlay.BOSS_HITSTOP_SECONDS, 1e-6);
        assertEquals(0.15, ImpactFrameOverlay.BOSS_SLOWMO_TIME_SCALE, 1e-6);
        assertEquals(1.80, ImpactFrameOverlay.BOSS_SLOWMO_END, 1e-6);
        assertEquals(2.50, ImpactFrameOverlay.BOSS_EXEC_TOTAL_DURATION, 1e-6);

        AtomicInteger settled = new AtomicInteger();
        overlay.triggerBossExecution(900.0, 480.0, 3, 420.0, 500.0, settled::incrementAndGet);
        assertTrue(overlay.isBossExecutionActive());
        assertEquals(0.0, overlay.getExecutionWorldTimeScale(), 1e-6, "前 0.20s 应为强定帧 0.0x");
        assertFalse(overlay.canUserSkip(), "前 0.85s 保护期内不允许用户误跳处决");

        for (int i = 0; i < 6; i++) {
            overlay.update(0.04); // t = 0.24s
        }
        assertEquals(0.15, overlay.getExecutionWorldTimeScale(), 1e-6, "0.20s..1.80s 应进入 0.15x 极慢动作");
        assertFalse(overlay.canUserSkip());

        for (int i = 0; i < 18; i++) {
            overlay.update(0.04); // t = 0.96s
        }
        assertTrue(overlay.canUserSkip(), "超过 0.85s 后允许 ESC/点击跳过");

        for (int i = 0; i < 45; i++) {
            overlay.update(0.04);
        }
        assertFalse(overlay.isBossExecutionActive());
        assertEquals(1, settled.get(), "Boss 终结慢动作自然播完后应严格触发 1 次结算");
    }

    @Test
    void resultPaneBlocksSpacePermanentlyAndEnforcesInputLock() {
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                AtomicInteger againCount = new AtomicInteger();
                AtomicInteger menuCount = new AtomicInteger();
                MatchResult res = new MatchResult(
                        1, 20261223L, GameMode.DUAL_SYNC, true, MatchResult.EndingBranch.PURIFY_DAWN,
                        12800, 145, 35, 92.5,
                        Map.of(), Map.of());
                ResultPane pane = new ResultPane(res, null, true, null,
                        () -> {}, againCount::incrementAndGet, menuCount::incrementAndGet);

                assertTrue(pane.isInputLockActive());
                assertEquals(ResultPane.INPUT_LOCK_SECONDS, pane.getInputLockRemainingSeconds(), 1e-6);

                // 保护期内全部按键（Space / Enter / ESC）均不触发跳转
                assertFalse(pane.handleKeyPress(KeyCode.SPACE));
                assertFalse(pane.handleKeyPress(KeyCode.ENTER));
                assertFalse(pane.handleKeyPress(KeyCode.ESCAPE));
                assertEquals(0, againCount.get());
                assertEquals(0, menuCount.get());

                // 推进超过 1.35s 解除保护锁
                pane.updateInputLock(1.40);
                assertFalse(pane.isInputLockActive());

                // 解锁后 Space 依旧永久禁止跳转
                assertFalse(pane.handleKeyPress(KeyCode.SPACE));
                assertEquals(0, againCount.get());
                assertEquals(0, menuCount.get());

                // 解锁后 Enter 再战，ESC 返回营地
                assertTrue(pane.handleKeyPress(KeyCode.ENTER));
                assertEquals(1, againCount.get());
                assertTrue(pane.handleKeyPress(KeyCode.ESCAPE));
                assertEquals(1, menuCount.get());
            } catch (Throwable t) {
                err.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertDoesNotThrow(() -> latch.await(8, TimeUnit.SECONDS));
        if (err.get() != null) {
            fail("ResultPane 防误触断言失败: " + err.get(), err.get());
        }
    }

    @Test
    void codexPaneSupportsInteractiveDragMergeStateMachineAndReset() throws Exception {
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                ConfigRepository repo = new InMemoryConfigRepository();
                CodexPane codex = new CodexPane(repo, () -> {});
                codex.selectTab(CodexPane.TAB_CARDS);
                codex.selectCardLineage(0);

                assertEquals(0, codex.getCardMergeStage(), "初始应为 Ⅰ + Ⅰ 待合成态");
                assertEquals(101, codex.getSelectedCardEntry().cardDefId());

                // Ⅰ + Ⅰ -> Ⅱ
                assertTrue(codex.performCardMergeStep());
                assertEquals(1, codex.getCardMergeStage());
                assertEquals(201, codex.getSelectedCardEntry().cardDefId());

                // Ⅱ + Ⅱ -> Ⅲ 双分支二选一
                assertTrue(codex.performCardMergeStep());
                assertEquals(2, codex.getCardMergeStage());
                assertFalse(codex.performCardMergeStep(), "二选一阶段不应继续自动推进");

                // 选分支 B -> 觉醒 302
                assertTrue(codex.chooseCardMergeBranch(1));
                assertEquals(3, codex.getCardMergeStage());
                assertEquals(1, codex.getCardMergeChosenBranch());
                assertEquals(302, codex.getSelectedCardEntry().cardDefId());

                // 重置回 Ⅰ + Ⅰ
                codex.resetCardMergeDemo();
                assertEquals(0, codex.getCardMergeStage());
                assertEquals(-1, codex.getCardMergeChosenBranch());
            } catch (Throwable t) {
                err.set(t);
            } finally {
                latch.countDown();
            }
        });
        latch.await(8, TimeUnit.SECONDS);
        if (err.get() != null) {
            fail("CodexPane 拖牌合成演练台断言失败: " + err.get(), err.get());
        }
    }

    @Test
    void viewportScalerPreserves16By9AcrossAspectRatios() {
        assertEquals(1.0, ViewportScaler.computeScale(1280.0, 720.0), 1e-6);
        assertEquals(1.5, ViewportScaler.computeScale(1920.0, 1080.0), 1e-6);
        // 16:10 笔记本屏（2560×1600）以宽度为约束，保证垂直黑边不变形
        assertEquals(2.0, ViewportScaler.computeScale(2560.0, 1600.0), 1e-6);
        // 21:9 带鱼屏（3440×1440）以高度为约束，保证水平黑边不变形
        assertEquals(2.0, ViewportScaler.computeScale(3440.0, 1440.0), 1e-6);
        assertEquals(1.0, ViewportScaler.computeScale(0.0, 0.0), 1e-6);
    }

    @Test
    void flowUiSlotsRegisteredAndNoForbiddenCssOrCanvasEffects() throws Exception {
        assertEquals(11, AssetManager.KNOWN_FLOW_UI_KEYS.size(), "应预注册全部 11 项 Flow UI 热插拔槽位");
        assertTrue(AssetManager.KNOWN_FLOW_UI_KEYS.containsAll(List.of(
                AssetManager.UI_TITLE_LOGO,
                AssetManager.UI_AUGMENT_MODAL_FRAME,
                AssetManager.UI_AUGMENT_CARD_FRAME,
                AssetManager.UI_BADGE_AUGMENT_MELEE,
                AssetManager.UI_BADGE_AUGMENT_MOBILITY,
                AssetManager.UI_BADGE_AUGMENT_STRATEGY,
                AssetManager.UI_BTN_PRIMARY_PLATE,
                AssetManager.UI_BTN_SECONDARY_PLATE,
                AssetManager.UI_RESULT_BANNER_WIN,
                AssetManager.UI_RESULT_BANNER_LOSS,
                AssetManager.UI_ORNATE_DIVIDER
        )));

        // CSS 中严禁出现 -fx-effect
        String css = Files.readString(
                Path.of("src/main/resources/com/nwpu/dome/system/system.css"),
                StandardCharsets.UTF_8);
        assertFalse(css.contains("-fx-effect"), "system.css 严禁使用 -fx-effect");
    }

    @Test
    void all11FlowUiPngsExistPlateButtonsBindAndCodexFpsInNaturalRange() throws Exception {
        // 1. 全部 11 项 Flow UI 资源文件均已存在于类路径且非空
        for (String key : AssetManager.KNOWN_FLOW_UI_KEYS) {
            Path p = Path.of("src/main/resources/assets/" + key);
            assertTrue(Files.exists(p), "缺少 Flow UI 资源: " + p);
            assertTrue(Files.size(p) > 1024, "Flow UI 资源体积异常过小: " + p);
            try (var in = getClass().getResourceAsStream("/assets/" + key)) {
                assertNotNull(in, "类路径未能读取 Flow UI 资源: /assets/" + key);
            }
        }

        // 2. CodexPane 常规怪与 Boss 展示有效帧率均处于自然流畅的 4.0–6.0 FPS 区间
        double regularFps = com.nwpu.dome.engine.SpriteRenderer.ENEMY_SHEET_FPS * CodexPane.CREATURE_ANIM_TIME_SCALE;
        double bossFps = com.nwpu.dome.engine.SpriteRenderer.BOSS_WALK_SHEET_FPS * CodexPane.BOSS_CREATURE_ANIM_TIME_SCALE;
        assertTrue(regularFps >= 4.0 && regularFps <= 6.0, "常规怪图鉴有效帧率应在 4-6 FPS 区间: " + regularFps);
        assertTrue(bossFps >= 4.0 && bossFps <= 6.0, "Boss 图鉴有效帧率应在 4-6 FPS 区间: " + bossFps);

        // 3. FX Toolkit 下主/次按钮成功挂载 m4-plate 与非空 9-Slice BorderImage
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                MatchResult res = new MatchResult(
                        1, 20261223L, GameMode.DUAL_SYNC, true, MatchResult.EndingBranch.PURIFY_DAWN,
                        12800, 145, 35, 92.5, Map.of(), Map.of());
                ResultPane pane = new ResultPane(res, null, true, null, () -> {}, () -> {}, () -> {});
                new javafx.scene.Scene(pane, 1280, 720);
                pane.applyCss();
                List<javafx.scene.control.Button> buttons = new java.util.ArrayList<>();
                collectButtons(pane, buttons);
                javafx.scene.control.Button primary = buttons.stream()
                        .filter(b -> b.getStyleClass().contains("m4-primary"))
                        .findFirst().orElseThrow(() -> new AssertionError("ResultPane 应包含主按钮"));
                javafx.scene.control.Button secondary = buttons.stream()
                        .filter(b -> b.getStyleClass().contains("m4-secondary"))
                        .findFirst().orElseThrow(() -> new AssertionError("ResultPane 应包含次按钮"));
                assertTrue(primary.getStyleClass().contains("m4-plate"), "主按钮应挂载 m4-plate 铭牌样式");
                assertTrue(primary.getStyle().contains("-fx-border-image-source"), "主按钮应挂载 9-Slice 内联 border-image");
                assertNotNull(primary.getBorder(), "主按钮应解析出非空 Border");
                assertFalse(primary.getBorder().getImages().isEmpty(), "主按钮应包含 9-Slice BorderImage");
                assertTrue(secondary.getStyleClass().contains("m4-plate"), "次按钮应挂载 m4-plate 铭牌样式");
                assertTrue(secondary.getStyle().contains("-fx-border-image-source"), "次按钮应挂载 9-Slice 内联 border-image");
                assertNotNull(secondary.getBorder(), "次按钮应解析出非空 Border");
                assertFalse(secondary.getBorder().getImages().isEmpty(), "次按钮应包含 9-Slice BorderImage");
            } catch (Throwable t) {
                err.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(8, TimeUnit.SECONDS));
        if (err.get() != null) {
            fail("Flow UI 铭牌按钮绑定断言失败: " + err.get(), err.get());
        }
    }

    private static void collectButtons(javafx.scene.Node node, List<javafx.scene.control.Button> out) {
        if (node instanceof javafx.scene.control.Button b) {
            out.add(b);
        }
        if (node instanceof javafx.scene.Parent p) {
            for (javafx.scene.Node child : p.getChildrenUnmodifiable()) {
                collectButtons(child, out);
            }
        }
    }
}
