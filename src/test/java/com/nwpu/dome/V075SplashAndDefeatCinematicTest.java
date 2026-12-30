package com.nwpu.dome;

import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.DefeatCinematicOverlay;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.system.EngineBattleStarter;
import com.nwpu.dome.system.SceneCurtainTransition;
import com.nwpu.dome.system.SplashLoadingPane;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.5+ 启动加载页、轻量战斗转场、同心双环星盘与电影级战败崩毁撤离演出回归测试。
 */
final class V075SplashAndDefeatCinematicTest {

    @Test
    void splashAndShatterResourcesArePresentConcentricAndPreserveFlowUiCount() throws Exception {
        assertEquals(11, AssetManager.KNOWN_FLOW_UI_KEYS.size(), "KNOWN_FLOW_UI_KEYS 必须保持 11 项冻结");

        BufferedImage outer = readClasspathImage("/assets/" + AssetManager.UI_SPLASH_ASTROLABE_OUTER);
        assertNotNull(outer, "splash_astrolabe_outer.png 必须存在");
        assertEquals(outer.getWidth(), outer.getHeight(), "外环必须裁切为严格正方形以防旋转偏心");
        // 验证外环正中心完全透明镂空
        int centerAlpha = (outer.getRGB(outer.getWidth() / 2, outer.getHeight() / 2) >>> 24) & 0xFF;
        assertEquals(0, centerAlpha, "外环正中心圆孔必须彻底镂空透明");

        BufferedImage inner = readClasspathImage("/assets/" + AssetManager.UI_SPLASH_ASTROLABE_INNER);
        assertNotNull(inner, "splash_astrolabe_inner.png 必须存在");
        assertEquals(inner.getWidth(), inner.getHeight(), "内环必须裁切为严格正方形以防旋转偏心");

        BufferedImage bgDome = readClasspathImage("/assets/" + AssetManager.UI_SPLASH_BG_DOME);
        assertNotNull(bgDome, "splash_bg_dome.jpg 必须存在");
        assertTrue(bgDome.getWidth() >= 1280 && bgDome.getHeight() >= 720);

        BufferedImage logo = readClasspathImage("/assets/" + AssetManager.UI_TITLE_LOGO);
        assertNotNull(logo, "新版 title_logo_above_the_dome.png 必须存在");
        int leftMargin = logo.getWidth();
        int rightMargin = logo.getWidth();
        for (int x = 0; x < logo.getWidth(); x++) {
            int cnt = 0;
            for (int y = 0; y < logo.getHeight(); y++) {
                if (((logo.getRGB(x, y) >>> 24) & 0xFF) >= 85) cnt++;
            }
            if (cnt >= 4) { leftMargin = x; break; }
        }
        for (int x = logo.getWidth() - 1; x >= 0; x--) {
            int cnt = 0;
            for (int y = 0; y < logo.getHeight(); y++) {
                if (((logo.getRGB(x, y) >>> 24) & 0xFF) >= 85) cnt++;
            }
            if (cnt >= 4) { rightMargin = logo.getWidth() - 1 - x; break; }
        }
        assertTrue(Math.abs(leftMargin - rightMargin) <= 24,
                "标题徽记左右留白必须对称居中: left=" + leftMargin + ", right=" + rightMargin);

        BufferedImage shatter = readClasspathImage("/assets/" + VfxFlipbookEngine.VFX_BEACON_CRYSTAL_SHATTER);
        assertNotNull(shatter, "vfx_beacon_crystal_shatter.png 必须存在");
        assertEquals(6, shatter.getWidth() / shatter.getHeight(), "水晶崩解序列帧必须为标准 6 帧横条");

        try (InputStream sfx = getClass().getResourceAsStream("/assets/" + AudioEngine.SFX_CRYSTAL_SHATTER)) {
            assertNotNull(sfx, "sfx_crystal_shatter.wav 必须存在");
        }
        assertTrue(AudioEngine.KNOWN_SFX_KEYS.contains(AudioEngine.SFX_CRYSTAL_SHATTER));
    }

    @Test
    void defeatCinematicMatchesCollaboratorApiAndDispatchesSingleShotCues() throws Exception {
        // 严格验证与协作者 v0.8.1 DefeatCinematicOverlay 一致的公开方法签名
        Class<?> cls = DefeatCinematicOverlay.class;
        Method trigger = cls.getMethod("trigger", double.class, double.class, double.class,
                double.class, double.class, double.class);
        assertNotNull(trigger);
        assertNotNull(cls.getMethod("update", double.class));
        assertNotNull(cls.getMethod("skip"));
        assertNotNull(cls.getMethod("isActive"));
        assertNotNull(cls.getMethod("getElapsed"));
        assertNotNull(cls.getMethod("setOnComplete", Runnable.class));

        DefeatCinematicOverlay overlay = new DefeatCinematicOverlay(new AssetManager());
        AtomicInteger completeCount = new AtomicInteger();
        AtomicInteger bgmCount = new AtomicInteger();
        AtomicInteger boomCount = new AtomicInteger();
        overlay.setOnComplete(completeCount::incrementAndGet);
        overlay.setOnBgmCrossfadeCue(bgmCount::incrementAndGet);
        overlay.setOnTowerCollapseSfxCue(boomCount::incrementAndGet);

        overlay.trigger(132.0, 518.0, 248.0, 292.0, 520.0, 518.0);
        assertTrue(overlay.isActive());
        assertFalse(overlay.isHidingIntactBeacon());
        assertFalse(overlay.isTakingOverCharacters());
        assertFalse(overlay.canUserSkip());

        // 推进到 0.52s：原塔隐藏 + 塔塌音效唯一一次触发 + 仍不可跳过
        for (int i = 0; i < 13; i++) {
            overlay.update(0.04);
        }
        assertTrue(overlay.isHidingIntactBeacon());
        assertEquals(1, boomCount.get(), "塔塌轰鸣必须恰好触发一次");
        assertFalse(overlay.canUserSkip());

        // 推进到 0.96s：允许跳过 + 双角色撤离接管
        for (int i = 0; i < 11; i++) {
            overlay.update(0.04);
        }
        assertTrue(overlay.canUserSkip());
        assertTrue(overlay.isTakingOverCharacters());

        // 推进到 1.24s：提前平滑 Crossfade 至战败钢琴曲
        for (int i = 0; i < 7; i++) {
            overlay.update(0.04);
        }
        assertEquals(1, bgmCount.get(), "战败 BGM 切歌必须恰好触发一次");

        // 推进完剩余时长：onComplete 严格只触发一次
        for (int i = 0; i < 30; i++) {
            overlay.update(0.04);
        }
        assertFalse(overlay.isActive());
        assertEquals(1, completeCount.get());
        assertEquals(1, bgmCount.get());
        assertEquals(1, boomCount.get());

        // 再次触发并用 skip() 跳过，同样严格单次回调
        AtomicInteger skipComplete = new AtomicInteger();
        overlay.setOnComplete(skipComplete::incrementAndGet);
        overlay.trigger(132.0, 518.0, 248.0, 292.0, -1.0, 518.0);
        overlay.skip();
        overlay.skip();
        assertFalse(overlay.isActive());
        assertEquals(1, skipComplete.get());
    }

    @Test
    void splashLoadingPaneEnforcesMinDisplayDurationAndStageLabels() {
        assertTrue(SplashLoadingPane.resolveStageLabel(0.05).contains("坐标"));
        assertTrue(SplashLoadingPane.resolveStageLabel(0.35).contains("信标"));
        assertTrue(SplashLoadingPane.resolveStageLabel(0.65).contains("落灰原"));
        assertTrue(SplashLoadingPane.resolveStageLabel(0.90).contains("音频"));
        assertTrue(SplashLoadingPane.resolveStageLabel(1.0).contains("就绪"));

        SplashLoadingPane splash = new SplashLoadingPane(false);
        AtomicInteger doneCount = new AtomicInteger();
        splash.markBootReady(doneCount::incrementAndGet);

        // 1.0s 时未满最短展示时长 2.0s，不应提前跳转
        for (int i = 0; i < 20; i++) {
            splash.stepForTest(0.05);
        }
        assertEquals(0, doneCount.get(), "未满最短优雅展示时长不得提前完成");

        // 继续推进超过 2.0s + 0.24s 收环阶段：回调严格触发一次
        for (int i = 0; i < 40; i++) {
            splash.stepForTest(0.05);
        }
        assertTrue(splash.isCompleted());
        assertEquals(1, doneCount.get());
    }

    @Test
    void sceneCurtainRunsMidpointOnceInHeadlessModeAndStarterSupportsDeferredPreload() {
        AtomicInteger swapped = new AtomicInteger();
        SceneCurtainTransition.play(null, "1-3 · 潮喉沙渊", swapped::incrementAndGet);
        assertEquals(1, swapped.get(), "无头模式下转场帷幕必须立即且仅执行一次中点回调");

        EngineBattleStarter deferred = new EngineBattleStarter(new InMemoryConfigRepository(), true);
        assertEquals(0, deferred.getAssetManager().getLoadedAssetCount(),
                "deferPreload=true 时构造期不应阻塞主线程预加载重贴图");
        deferred.stopActiveBattle();
    }

    @Test
    void bossTouchingCrystalRespectsInvincibilityAndKillsWhenVulnerable() {
        var bus = new com.nwpu.dome.engine.SimpleEventBus();
        var cfg = new InMemoryConfigRepository();
        var combat = new com.nwpu.dome.combat.EnemyCombatSystem(bus, cfg);
        var beacon = new com.nwpu.dome.combat.BeaconManager(bus, cfg, 3);
        beacon.setInvincible(true);
        var ctrl = new com.nwpu.dome.combat.TideThroatBossController(bus);
        var boss = combat.spawnEnemy(5, com.nwpu.dome.combat.TideThroatBossController.BOSS_CONTACT_X + 2.0, 474.0, 46.0);
        ctrl.bindBoss(boss, 3);

        ctrl.update(0.1, 3, beacon, null, req -> { });
        assertFalse(beacon.isDefeated(), "无敌保护态下 Boss 触塔不得摧毁水晶");

        beacon.setInvincible(false);
        ctrl.update(0.1, 3, beacon, null, req -> { });
        assertTrue(beacon.isDefeated(), "正常实战下 Boss 触塔应立即将水晶血量清零");
        assertEquals(0, beacon.getHp());
    }

    private BufferedImage readClasspathImage(String path) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(path)) {
            assertNotNull(in, "缺少资源: " + path);
            return ImageIO.read(in);
        }
    }
}
