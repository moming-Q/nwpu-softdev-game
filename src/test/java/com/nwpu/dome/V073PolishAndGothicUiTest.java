package com.nwpu.dome;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.ImpactFrameOverlay;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.P5CutInOverlay;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.system.LevelSelectPane;
import com.nwpu.dome.system.MainMenuPane;
import com.nwpu.dome.system.Permission;
import com.nwpu.dome.system.PlaytestMode;
import com.nwpu.dome.system.UserSession;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.3 终极动效精灵表、11 套 512px 透明 RGBA VFX、战败 BGM / 4 UI 音效与主菜单/选关哥特铭牌验收测试。
 */
class V073PolishAndGothicUiTest {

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
    void v073SpriteSheetsAndElevenTransparent512VfxAssetsAreValid() {
        AssetManager assets = new AssetManager();
        assertEquals(6, assets.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_RUN).orElseThrow().length);
        assertEquals(6, assets.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_ATTACK).orElseThrow().length);
        assertEquals(3, assets.getAutoFlipbookFrames(AssetManager.SHEET_VANGUARD_PARRY).orElseThrow().length);
        assertEquals(4, assets.getAutoFlipbookFrames(AssetManager.SHEET_BOSS_TIDE_THROAT_CHARGE).orElseThrow().length);

        assertEquals(138.0, SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.PARRY), 0.001);

        List<String> vfx512 = List.of(
                VfxFlipbookEngine.VFX_ENEMY_SHIELD_LOOP,
                VfxFlipbookEngine.VFX_CHARGE_TELEGRAPH,
                VfxFlipbookEngine.VFX_PARRY_FLASH,
                VfxFlipbookEngine.VFX_BEACON_SHIELD_LOOP,
                VfxFlipbookEngine.VFX_WIND_VORTEX,
                VfxFlipbookEngine.VFX_BLADE_ENCHANT_LOOP,
                VfxFlipbookEngine.VFX_SPORE_BURST,
                VfxFlipbookEngine.VFX_SONIC_BLAST,
                VfxFlipbookEngine.VFX_ARC_WAVE,
                VfxFlipbookEngine.VFX_BREAK_IMPACT,
                VfxFlipbookEngine.VFX_HIT_IMPACT
        );
        for (String key : vfx512) {
            Image img = assets.getImage(key).orElseThrow(() -> new AssertionError("缺失 512px VFX: " + key));
            assertEquals(512.0, img.getWidth(), 0.01, key);
            assertEquals(512.0, img.getHeight(), 0.01, key);
            PixelReader pr = img.getPixelReader();
            assertEquals(0.0, pr.getColor(0, 0).getOpacity(), 0.001, key + " 左上角必须全透明");
            assertEquals(0.0, pr.getColor(511, 0).getOpacity(), 0.001, key + " 右上角必须全透明");
            assertEquals(0.0, pr.getColor(0, 511).getOpacity(), 0.001, key + " 左下角必须全透明");
            assertEquals(0.0, pr.getColor(511, 511).getOpacity(), 0.001, key + " 右下角必须全透明");
        }
    }

    @Test
    void defeatBgmAndFourUiSfxPlayCleanlyHeadlessly() {
        AudioEngine audio = new AudioEngine();
        audio.setHardwarePlaybackEnabled(false);
        audio.playUiHoverSfx();
        assertEquals(AudioEngine.SFX_UI_HOVER, audio.getLastPlayedSfxKey());
        audio.playUiClickSfx();
        assertEquals(AudioEngine.SFX_UI_CLICK, audio.getLastPlayedSfxKey());
        audio.playUiAugmentOpenSfx();
        assertEquals(AudioEngine.SFX_AUGMENT_OPEN, audio.getLastPlayedSfxKey());
        audio.playUiAugmentPickSfx();
        assertEquals(AudioEngine.SFX_AUGMENT_PICK, audio.getLastPlayedSfxKey());
        audio.dispose();
    }

    @Test
    void mainMenuAndLevelSelectUseGothicPlatesAndBossCornerBadge() throws Exception {
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            boolean prev = PlaytestMode.isEnabled();
            try {
                PlaytestMode.setEnabledForTest(true);
                UserSession session = new UserSession(1, "pioneer07", "PLAYER", "拓荒者",
                        Set.of(Permission.GAME_PLAY.code()));
                MainMenuPane menu = new MainMenuPane(session, () -> {}, () -> {}, () -> {}, () -> {}, () -> {}, () -> {});
                new Scene(menu, 1280, 720);
                menu.applyCss();

                List<Button> menuBtns = new ArrayList<>();
                collect(menu, Button.class, menuBtns);
                assertEquals(4, menuBtns.size(), "试玩态主菜单应含 4 个铭牌按钮（踏入/演练/博物志/退出）");
                for (Button b : menuBtns) {
                    assertTrue(b.getStyleClass().contains("m4-plate"), "主菜单按钮应挂载 m4-plate: " + b.getText());
                    assertEquals(320.0, b.getPrefWidth(), 0.01, "主菜单铭牌按钮应等宽 320px");
                }
                List<Label> menuLabels = new ArrayList<>();
                collect(menu, Label.class, menuLabels);
                assertEquals(1, menuLabels.stream().filter(l -> "v0.7.0".equals(l.getText())).count(),
                        "主菜单仅保留右下角一处 v0.7.0");

                ConfigRepository repo = new InMemoryConfigRepository();
                LevelSelectPane ls = new LevelSelectPane(repo, session, r -> {}, () -> {}, java.util.Map.of(), () -> {});
                new Scene(ls, 1280, 720);
                ls.applyCss();

                List<Button> lsBtns = new ArrayList<>();
                collect(ls, Button.class, lsBtns);
                assertTrue(lsBtns.stream().anyMatch(b -> b.getText().contains("返回主菜单") && b.getStyleClass().contains("m4-plate")));
                assertTrue(lsBtns.stream().anyMatch(b -> b.getText().contains("0-0 新手战术演练") && b.getStyleClass().contains("m4-plate")));

                List<ToggleButton> toggles = new ArrayList<>();
                collect(ls, ToggleButton.class, toggles);
                long routePlates = toggles.stream()
                        .filter(t -> t.getStyleClass().contains("m4-route-node") && t.getStyleClass().contains("m4-plate"))
                        .count();
                assertEquals(4, routePlates, "底部 4 个关卡节点（1-1/1-2/1-3/无尽深渊）应全部绑定 m4-plate 铭牌");

                List<Label> lsLabels = new ArrayList<>();
                collect(ls, Label.class, lsLabels);
                assertTrue(lsLabels.stream().anyMatch(l -> "BOSS".equals(l.getText())
                        && l.getStyleClass().contains("m4-boss-corner-badge")),
                        "Boss 关应叠加 #E5324B 危险角标");
            } catch (Throwable t) {
                err.set(t);
            } finally {
                PlaytestMode.setEnabledForTest(prev);
                latch.countDown();
            }
        });
        assertTrue(latch.await(10, TimeUnit.SECONDS));
        if (err.get() != null) {
            fail("v0.7.3 UI 验收断言失败", err.get());
        }
    }

    @Test
    void v073FinalPolishShieldHollowCutinUltimateVfxAndBossExecutionAreValid() {
        AssetManager assets = new AssetManager();

        // 1. 蓝盾贴图中心掏透验证（半径 < 40% 近乎全透，外圈 65%..85% 清晰可见）
        Image shield = assets.getImage(VfxFlipbookEngine.VFX_ENEMY_SHIELD_LOOP).orElseThrow();
        PixelReader spr = shield.getPixelReader();
        double cx = shield.getWidth() * 0.5;
        double cy = shield.getHeight() * 0.5;
        double sumInner = 0.0;
        int cntInner = 0;
        double sumRim = 0.0;
        int cntRim = 0;
        for (int y = 0; y < (int) shield.getHeight(); y += 4) {
            for (int x = 0; x < (int) shield.getWidth(); x += 4) {
                double norm = Math.hypot(x - cx, y - cy) / 235.0;
                double a = spr.getColor(x, y).getOpacity() * 255.0;
                if (norm <= 0.40) {
                    sumInner += a;
                    cntInner++;
                } else if (norm >= 0.72 && norm <= 0.88) {
                    sumRim += a;
                    cntRim++;
                }
            }
        }
        double avgInner = sumInner / Math.max(1, cntInner);
        double avgRim = sumRim / Math.max(1, cntRim);
        assertTrue(avgInner < 18.0, "蓝盾中心平均 Alpha 应 < 18 确保本体清晰，实测=" + avgInner);
        assertTrue(avgRim > avgInner * 2.5, "蓝盾外圈应明显高于掏透中心，inner=" + avgInner + " rim=" + avgRim);

        // 2. 新版 07 二次元半身立绘 1200x800 四角透明且发丝/风衣不透明
        Image cutin = assets.getImage(AssetManager.SPRITE_CAPTAIN_CUTIN).orElseThrow();
        assertEquals(1200.0, cutin.getWidth(), 0.01);
        assertEquals(800.0, cutin.getHeight(), 0.01);
        PixelReader cpr = cutin.getPixelReader();
        assertEquals(0.0, cpr.getColor(0, 0).getOpacity(), 0.001);
        assertEquals(0.0, cpr.getColor(1199, 0).getOpacity(), 0.001);
        assertTrue(cpr.getColor(460, 200).getOpacity() > 0.95, "银白长发主体必须不透明");
        assertTrue(cpr.getColor(480, 560).getOpacity() > 0.95, "象牙白风衣主体必须不透明");

        // 3. 3 主题全屏大招宽幅 1280x720 透明 RGBA 四边零黑框
        for (String key : List.of(VfxFlipbookEngine.VFX_ULT_PURIFY,
                VfxFlipbookEngine.VFX_ULT_BEACON, VfxFlipbookEngine.VFX_ULT_MOSS)) {
            Image ult = assets.getImage(key).orElseThrow();
            assertEquals(1280.0, ult.getWidth(), 0.01, key);
            assertEquals(720.0, ult.getHeight(), 0.01, key);
            PixelReader upr = ult.getPixelReader();
            assertEquals(0.0, upr.getColor(0, 0).getOpacity(), 0.001, key + " 左上角全透明");
            assertEquals(0.0, upr.getColor(1279, 0).getOpacity(), 0.001, key + " 右上角全透明");
            assertEquals(0.0, upr.getColor(0, 719).getOpacity(), 0.001, key + " 左下角全透明");
            assertEquals(0.0, upr.getColor(1279, 719).getOpacity(), 0.001, key + " 右下角全透明");
        }

        // 4. GameJuiceManager 3 主题大招 0.80s 生命周期（update 单步上限 0.10s，按 0.05s 步进）
        GameJuiceManager juice = new GameJuiceManager(new java.util.Random(7L));
        juice.setAssetManager(assets);
        for (P5CutInOverlay.Theme theme : P5CutInOverlay.Theme.values()) {
            juice.triggerUltimateThemeVfx(theme);
            assertTrue(juice.isUltimateThemeVfxActive());
            assertEquals(theme, juice.getUltimateThemeVfx());
            for (int step = 0; step < 8; step++) {
                juice.update(0.05);
            }
            assertTrue(juice.isUltimateThemeVfxActive(), "0.40s 时大招主图仍应激活: " + theme);
            for (int step = 0; step < 10; step++) {
                juice.update(0.05);
            }
            assertFalse(juice.isUltimateThemeVfxActive(), "0.80s 大招动画应在 0.90s 后结束: " + theme);
        }

        // 5. ImpactFrameOverlay 完整走完 Boss 斩断处决全部 5 态（含正常比例单帧阿锈）
        ImpactFrameOverlay overlay = new ImpactFrameOverlay(assets, new java.util.Random(2026L));
        overlay.triggerBossExecution(820.0, 478.0, 3, 520.0, 508.0, null);
        for (int i = 0; i < 320; i++) {
            overlay.update(1.0 / 60.0);
        }
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());
    }

    @Test
    void comicTearCutin2dComponentsAreCleanAndAllThreeThemesFireAtImpact() {
        AssetManager assets = new AssetManager();

        // 1. 漫撕风斜切横幅：四角透明且正中心 #0E2029 实体严防抠穿
        Image banner = assets.getImage(AssetManager.UI_CUTIN_BANNER_BG).orElseThrow();
        PixelReader bpr = banner.getPixelReader();
        int bw = (int) banner.getWidth();
        int bh = (int) banner.getHeight();
        assertEquals(0.0, bpr.getColor(0, 0).getOpacity(), 0.001, "横幅左上角必须全透明");
        assertEquals(0.0, bpr.getColor(bw - 1, bh - 1).getOpacity(), 0.001, "横幅右下角必须全透明");
        assertTrue(bpr.getColor(bw / 2, bh / 2).getOpacity() > 0.95, "横幅正中心深暗青实体不得抠穿");

        // 2. 三主题刀锋艺术字：四角全透明零黑框
        for (String key : List.of(
                AssetManager.UI_CUTIN_TITLE_PURIFY,
                AssetManager.UI_CUTIN_TITLE_BEACON,
                AssetManager.UI_CUTIN_TITLE_MOSS)) {
            Image title = assets.getImage(key).orElseThrow();
            PixelReader tpr = title.getPixelReader();
            int tw = (int) title.getWidth();
            int th = (int) title.getHeight();
            assertEquals(0.0, tpr.getColor(0, 0).getOpacity(), 0.001, key + " 左上角全透明");
            assertEquals(0.0, tpr.getColor(tw - 1, 0).getOpacity(), 0.001, key + " 右上角全透明");
            assertEquals(0.0, tpr.getColor(0, th - 1).getOpacity(), 0.001, key + " 左下角全透明");
            assertEquals(0.0, tpr.getColor(tw - 1, th - 1).getOpacity(), 0.001, key + " 右下角全透明");
        }

        // 3. 三主题主题映射与 0.48s onImpact / 0.65s 完结契约
        assertEquals(AssetManager.UI_CUTIN_TITLE_PURIFY, P5CutInOverlay.resolveTitleAssetKey(P5CutInOverlay.Theme.PURIFY));
        assertEquals(AssetManager.UI_CUTIN_TITLE_BEACON, P5CutInOverlay.resolveTitleAssetKey(P5CutInOverlay.Theme.RESONANCE));
        assertEquals(AssetManager.UI_CUTIN_TITLE_MOSS, P5CutInOverlay.resolveTitleAssetKey(P5CutInOverlay.Theme.SYMBIOSIS));

        P5CutInOverlay cutIn = new P5CutInOverlay(assets);
        for (int ash : new int[]{20, 50, 85}) {
            java.util.concurrent.atomic.AtomicInteger fired = new java.util.concurrent.atomic.AtomicInteger();
            cutIn.trigger(ash, fired::incrementAndGet);
            for (int step = 0; step < 20; step++) {
                cutIn.update(0.05);
            }
            assertEquals(1, fired.get(), "0.48s onImpact 应精确触发一次: ash=" + ash);
            assertFalse(cutIn.isActive(), "0.65s Cut-in 完成后应复位: ash=" + ash);
        }
    }

    private static <T extends Node> void collect(Parent root, Class<T> type, List<T> out) {
        for (Node child : root.getChildrenUnmodifiable()) {
            if (type.isInstance(child)) {
                out.add(type.cast(child));
            }
            if (child instanceof Parent p) {
                collect(p, type, out);
            }
        }
    }
}
