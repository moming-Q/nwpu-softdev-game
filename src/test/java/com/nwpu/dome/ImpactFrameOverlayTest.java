package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.ImpactFrameOverlay;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.PerformanceHud;
import com.nwpu.dome.engine.ProceduralSfxSynthesizer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.system.CodexPane;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.6.5「闪黑冲击帧（Impact Frame）与 Boss 斩断解体终结演出」全量单元测试。
 */
class ImpactFrameOverlayTest {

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
    void tier3BossExecutionTraversesFullStateMachineFiresExplosionsAndCompletesOnce() {
        AssetManager assets = new AssetManager();
        ImpactFrameOverlay overlay = new ImpactFrameOverlay(assets, new Random(20260605L));
        List<String> spawnedFlipbooks = new ArrayList<>();
        AtomicInteger boomCount = new AtomicInteger(0);
        AtomicInteger sheatheCount = new AtomicInteger(0);
        AtomicInteger crackCount = new AtomicInteger(0);
        AtomicInteger duckCount = new AtomicInteger(0);
        AtomicInteger restoreCount = new AtomicInteger(0);
        AtomicInteger completeCount = new AtomicInteger(0);
        AtomicReference<Double> maxTrauma = new AtomicReference<>(0.0);
        AtomicReference<Double> maxHitstop = new AtomicReference<>(0.0);

        overlay.setCallbacks(new ImpactFrameOverlay.EffectCallbacks() {
            @Override
            public void onSpawnFlipbook(String vfxKey, double x, double y, double size, double fps, double rotDeg) {
                spawnedFlipbooks.add(vfxKey);
            }

            @Override
            public void onAddTrauma(double trauma) {
                maxTrauma.updateAndGet(cur -> Math.max(cur, trauma));
            }

            @Override
            public void onTriggerHitstop(double seconds) {
                maxHitstop.updateAndGet(cur -> Math.max(cur, seconds));
            }

            @Override
            public void onDuckBgm(double targetVolume, double durationSec) {
                duckCount.incrementAndGet();
            }

            @Override
            public void onRestoreBgm() {
                restoreCount.incrementAndGet();
            }

            @Override
            public void onPlayImpactBoom() {
                boomCount.incrementAndGet();
            }

            @Override
            public void onPlaySwordSheathe() {
                sheatheCount.incrementAndGet();
            }

            @Override
            public void onPlayBreakCrack() {
                crackCount.incrementAndGet();
            }
        });

        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());
        overlay.triggerBossExecution(860.0, 478.0, 3, 540.0, 508.0, completeCount::incrementAndGet);

        assertTrue(overlay.isBossExecutionActive());
        assertTrue(overlay.isHidingBossEntity());
        assertEquals(ImpactFrameOverlay.State.ANTICIPATION, overlay.getState());
        assertEquals(1, duckCount.get());
        assertEquals(1, sheatheCount.get());

        Set<ImpactFrameOverlay.State> visitedStates = EnumSet.noneOf(ImpactFrameOverlay.State.class);
        visitedStates.add(overlay.getState());

        int flashSteps = 0;
        double maxZoom = 1.0;
        double minHudAlpha = 1.0;
        int peakShards = 0;
        int boomDuringFlash = 0;

        // 按 60Hz 推进完整 2.60s（156 帧）
        double dt = 1.0 / 60.0;
        for (int frame = 0; frame < 160; frame++) {
            int boomsBefore = boomCount.get();
            overlay.update(dt);
            visitedStates.add(overlay.getState());
            maxZoom = Math.max(maxZoom, overlay.getCameraZoom());
            minHudAlpha = Math.min(minHudAlpha, overlay.getHudDimAlpha());
            peakShards = Math.max(peakShards, overlay.getActiveShardCount());
            if (overlay.getState() == ImpactFrameOverlay.State.IMPACT_FLASH) {
                flashSteps++;
                if (boomCount.get() > boomsBefore) {
                    boomDuringFlash++;
                }
            }
        }

        // 严格经过全部 6 个状态并回到 IDLE
        assertTrue(visitedStates.contains(ImpactFrameOverlay.State.ANTICIPATION));
        assertTrue(visitedStates.contains(ImpactFrameOverlay.State.SLASH_LINE));
        assertTrue(visitedStates.contains(ImpactFrameOverlay.State.IMPACT_FLASH));
        assertTrue(visitedStates.contains(ImpactFrameOverlay.State.BURST_EXPLODE));
        assertTrue(visitedStates.contains(ImpactFrameOverlay.State.BANNER_FADE));
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());
        assertFalse(overlay.isBossExecutionActive());

        // 闪帧严格控制在 3-4 帧（0.05s - 0.08s），且冲击帧期间绝对静默
        assertTrue(flashSteps >= 3 && flashSteps <= 5, "60fps 下 Boss 冲击闪帧应为 3–4 帧，实际=" + flashSteps);
        double flashDuration = ImpactFrameOverlay.BOSS_FLASH_END - ImpactFrameOverlay.BOSS_SLASH_END;
        assertTrue(flashDuration >= 0.03 && flashDuration <= 0.08,
                "Boss 冲击帧时长必须严格处于 0.03s–0.08s，实际=" + flashDuration);
        assertEquals(0, boomDuringFlash, "冲击帧期间必须绝对静默（0 爆响音效）");

        // 镜头微推、HUD 压暗、三色碎块与总爆裂全部触发
        assertTrue(maxZoom >= 1.06, "镜头必须推至 >=1.06x，实际=" + maxZoom);
        assertTrue(minHudAlpha <= 0.25 && minHudAlpha >= 0.18, "冲击帧 HUD 透明度应压至 0.20~0.25");
        assertEquals(1.0, overlay.getHudDimAlpha(), 1e-9, "结束后 HUD 透明度必须恢复 1.0");
        assertTrue(peakShards >= ImpactFrameOverlay.MEGA_SHARD_COUNT,
                "总爆裂后活跃多边形碎块应 >= 24，实际=" + peakShards);

        assertTrue(spawnedFlipbooks.contains(VfxFlipbookEngine.VFX_HIT_IMPACT));
        assertTrue(spawnedFlipbooks.contains(VfxFlipbookEngine.VFX_BREAK_IMPACT));
        assertTrue(spawnedFlipbooks.contains(VfxFlipbookEngine.VFX_HEAT_PILLAR));
        assertTrue(spawnedFlipbooks.contains(VfxFlipbookEngine.VFX_SONIC_BLAST));
        assertTrue(spawnedFlipbooks.contains(VfxFlipbookEngine.VFX_SPORE_BURST));
        assertEquals(1.0, maxTrauma.get(), 1e-6);
        assertTrue(maxHitstop.get() >= 7.5 / 60.0);
        assertTrue(boomCount.get() >= 3, "色彩回归 + 殉爆 + 总爆裂应多次触发重击轰鸣");
        assertTrue(crackCount.get() >= 2);
        assertTrue(restoreCount.get() >= 1, "处决结束后必须恢复 BGM 音量");
        assertEquals(1, completeCount.get(), "自然结束后结算回调必须严格只触发 1 次");
    }

    @Test
    void disabledKillSwitchSkipsImmediatelyWithoutBlocking() {
        ImpactFrameOverlay overlay = new ImpactFrameOverlay(null, new Random(1L));
        AudioEngine audio = new AudioEngine();
        overlay.setCallbacks(new ImpactFrameOverlay.EffectCallbacks() {
            @Override
            public void onDuckBgm(double targetVolume, double durationSec) {
                audio.duckBgm(targetVolume, durationSec);
            }

            @Override
            public void onRestoreBgm() {
                audio.restoreBgmVolume();
            }
        });

        overlay.setEnabled(false);
        assertFalse(overlay.isEnabled());

        AtomicInteger completeCount = new AtomicInteger(0);
        overlay.triggerBossExecution(860.0, 478.0, 3, 500.0, 508.0, completeCount::incrementAndGet);
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState(), "关闭开关后不得进入演出状态");
        assertFalse(overlay.isBossExecutionActive());
        assertEquals(1, completeCount.get(), "关闭开关时必须立即执行一次结算回调防阻塞");
        assertFalse(audio.isBgmDucked());

        // 档位 2 与档位 1 同样静默跳过
        overlay.triggerDualUltimateResonance(212, 370, 500, 508, 820, 480, List.of());
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());
        overlay.triggerLocalMicroFlash(600, 480);
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());

        // 验证默认配置键 vfx.impact_frame_enabled = true 与 PerformanceHud 热开关
        ConfigRepository cfg = new InMemoryConfigRepository();
        assertEquals("true", cfg.getConfigValue("vfx.impact_frame_enabled", "false"));
        PerformanceHud hud = new PerformanceHud();
        assertTrue(hud.isImpactFrameEnabled());
        assertFalse(hud.toggleImpactFrameEnabled());
        assertTrue(hud.toggleImpactFrameEnabled());
    }

    @Test
    void midExecutionSkipRestoresAudioAndFiresSettlementStrictlyOnce() {
        ImpactFrameOverlay overlay = new ImpactFrameOverlay(null, new Random(99L));
        AudioEngine audio = new AudioEngine();
        audio.setBgmVolume(0.70);
        double originalEffective = audio.getEffectiveBgmVolume();

        overlay.setCallbacks(new ImpactFrameOverlay.EffectCallbacks() {
            @Override
            public void onDuckBgm(double targetVolume, double durationSec) {
                audio.duckBgm(targetVolume, durationSec);
            }

            @Override
            public void onRestoreBgm() {
                audio.restoreBgmVolume();
            }
        });

        AtomicInteger settlementWrites = new AtomicInteger(0);
        overlay.triggerBossExecution(860.0, 478.0, 3, 500.0, 508.0, null);
        // 模拟 MatchEnded 在同 tick 稍晚挂载单事务结算回调
        overlay.setOnBossExecutionComplete(settlementWrites::incrementAndGet);

        // 推进至 0.50s（极性冲击帧期间，BGM 静默中）
        for (int i = 0; i < 30; i++) {
            overlay.update(1.0 / 60.0);
        }
        assertTrue(overlay.isBossExecutionActive());
        assertTrue(audio.isBgmDucked());
        assertEquals(0.0, audio.getEffectiveBgmVolume(), 1e-9);
        assertEquals(0, settlementWrites.get());

        // 玩家狂按 5 次 Space / Enter / 点击跳过：必须立即恢复 BGM 且单事务入库严格只执行 1 次！
        for (int k = 0; k < 5; k++) {
            overlay.skipExecution();
        }
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());
        assertFalse(overlay.isBossExecutionActive());
        assertFalse(audio.isBgmDucked(), "跳过处决后必须立即解除 BGM 静默");
        assertEquals(originalEffective, audio.getEffectiveBgmVolume(), 1e-9);
        assertEquals(1, settlementWrites.get(), "多次跳过处决绝对只能触发 1 次结算入库");

        // 后续再推进帧数也绝不能二次触发
        overlay.update(0.05);
        assertEquals(1, settlementWrites.get());
    }

    @Test
    void tier2DualResonanceSoloBeamBossBreakAndTier1MicroFlashRunWithinStrictBounds() {
        ImpactFrameOverlay overlay = new ImpactFrameOverlay(null, new Random(77L));
        List<String> flipbooks = new ArrayList<>();
        AtomicInteger stampCount = new AtomicInteger(0);
        overlay.setCallbacks(new ImpactFrameOverlay.EffectCallbacks() {
            @Override
            public void onSpawnFlipbook(String vfxKey, double x, double y, double size, double fps, double rotDeg) {
                flipbooks.add(vfxKey);
            }

            @Override
            public void onSpawnBreakStamp(double x, double y, boolean cyanAccent) {
                stampCount.incrementAndGet();
            }
        });

        // 1. 档位 2A：双极共鸣连打（2 帧闪黑 -> 0.12s 间隔 -> 2 帧闪白 -> 爆发回归）
        EnemyView dummy = new EnemyView(1, 4, "锈犬", 820, 490, 26, 200, 200, false, true, 80, false, false, false, 0);
        overlay.triggerDualUltimateResonance(212, 370, 520, 508, 820, 480, List.of(dummy));
        assertEquals(ImpactFrameOverlay.Mode.DUAL_ULTIMATE_RESONANCE, overlay.getMode());
        assertEquals(ImpactFrameOverlay.State.IMPACT_FLASH, overlay.getState());

        // 档位 1 低优先级局部微闪绝不能打断档位 2 全屏演出
        overlay.triggerLocalMicroFlash(400, 460);
        assertEquals(ImpactFrameOverlay.Mode.DUAL_ULTIMATE_RESONANCE, overlay.getMode());

        boolean sawGap = false;
        boolean sawSecondFlash = false;
        boolean sawBurst = false;
        for (int i = 0; i < 60; i++) {
            overlay.update(0.015);
            if (overlay.getState() == ImpactFrameOverlay.State.SLASH_LINE) {
                sawGap = true;
            }
            if (sawGap && overlay.getState() == ImpactFrameOverlay.State.IMPACT_FLASH) {
                sawSecondFlash = true;
            }
            if (overlay.getState() == ImpactFrameOverlay.State.BURST_EXPLODE) {
                sawBurst = true;
            }
        }
        assertTrue(sawGap, "双极连打必须包含 0.12s 间隔");
        assertTrue(sawSecondFlash, "双极连打必须在间隔后进入 07 的 2 帧闪白");
        assertTrue(sawBurst, "双极连打必须进入爆发回归");
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());
        assertTrue(flipbooks.contains(VfxFlipbookEngine.VFX_GALE_SLASH));
        assertTrue(flipbooks.contains(VfxFlipbookEngine.VFX_SONIC_BLAST));
        assertTrue(stampCount.get() >= 1);

        // 2. 档位 2B：07 单人镜像闪白光柱（3 帧极白底 = 0.052s）
        assertTrue(ImpactFrameOverlay.SOLO_WHITE_FLASH_END >= 0.03 && ImpactFrameOverlay.SOLO_WHITE_FLASH_END <= 0.08);
        overlay.triggerSoloCaptainBeam(212, 370, 800, 460, List.of(dummy));
        assertEquals(ImpactFrameOverlay.Mode.SOLO_CAPTAIN_BEAM, overlay.getMode());
        assertEquals(ImpactFrameOverlay.State.IMPACT_FLASH, overlay.getState());
        for (int i = 0; i < 20; i++) {
            overlay.update(0.035);
        }
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());

        // 3. 档位 2C：Boss 破防 2 帧极性小定格（0.036s 闪帧）
        assertTrue(ImpactFrameOverlay.BOSS_BREAK_FLASH_END >= 0.03 && ImpactFrameOverlay.BOSS_BREAK_FLASH_END <= 0.08);
        overlay.triggerBossBreakFlash(860, 478, 2);
        assertEquals(ImpactFrameOverlay.Mode.BOSS_BREAK_FLASH, overlay.getMode());
        for (int i = 0; i < 10; i++) {
            overlay.update(0.02);
        }
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState());

        // 4. 档位 1：破绽重击 / 消弹 2 帧局部微闪（0.034s，半径 170px，不压暗 HUD、不阻塞逻辑）
        assertEquals(170.0, ImpactFrameOverlay.LOCAL_MICRO_FLASH_RADIUS, 0.001);
        assertTrue(ImpactFrameOverlay.LOCAL_MICRO_FLASH_DURATION >= 0.03
                && ImpactFrameOverlay.LOCAL_MICRO_FLASH_DURATION <= 0.045);
        overlay.triggerLocalMicroFlash(620, 490);
        assertEquals(ImpactFrameOverlay.Mode.LOCAL_MICRO_FLASH, overlay.getMode());
        assertEquals(ImpactFrameOverlay.State.IMPACT_FLASH, overlay.getState());
        assertEquals(1.0, overlay.getHudDimAlpha(), 1e-9, "档位 1 局部微闪不得压暗 HUD");
        assertFalse(overlay.isBlockingWorldLogic(), "档位 1 局部微闪不得冻结战斗逻辑");
        overlay.update(0.017);
        assertEquals(ImpactFrameOverlay.State.IMPACT_FLASH, overlay.getState());
        overlay.update(0.020);
        assertEquals(ImpactFrameOverlay.State.IDLE, overlay.getState(), "档位 1 局部微闪 2 帧后必须立刻复位");
    }

    @Test
    void assetManagerGeneratesExactBlackSilhouettePixelsAndCachesSheets() {
        // 1. 像素级精确校验：alpha > 20 -> 0xFF080A0E，alpha <= 20 -> 0x00000000
        WritableImage sample = new WritableImage(4, 2);
        PixelWriter pw = sample.getPixelWriter();
        pw.setArgb(0, 0, 0x00FF5522); // alpha = 0 -> 透明
        pw.setArgb(1, 0, 0x14FFFFFF); // alpha = 20 (不大于 20) -> 透明
        pw.setArgb(2, 0, 0x15FF9933); // alpha = 21 (> 20) -> 0xFF080A0E
        pw.setArgb(3, 0, 0xFF5EEAD4); // alpha = 255 -> 0xFF080A0E
        pw.setArgb(0, 1, 0x80112233); // alpha = 128 -> 0xFF080A0E

        Image black = AssetManager.buildBlackSilhouette(sample);
        PixelReader pr = black.getPixelReader();
        assertEquals(0x00000000, pr.getArgb(0, 0));
        assertEquals(0x00000000, pr.getArgb(1, 0));
        assertEquals(AssetManager.BLACK_SILHOUETTE_ARGB, pr.getArgb(2, 0));
        assertEquals(AssetManager.BLACK_SILHOUETTE_ARGB, pr.getArgb(3, 0));
        assertEquals(AssetManager.BLACK_SILHOUETTE_ARGB, pr.getArgb(0, 1));

        // 2. 真实资产 PNG + 精灵表零离线文件内存自动缓存校验
        AssetManager assets = new AssetManager();
        Image bossBlack = assets.getBlackSilhouetteImage(AssetKeys.BOSS_TIDE_THROAT).orElseThrow();
        assertSame(bossBlack, assets.getBlackSilhouetteImage(AssetKeys.BOSS_TIDE_THROAT).orElseThrow(), "同键必须命中缓存");
        Image[] attackBlackFrames = assets.getSpriteSheetBlackSilhouetteFrames(AssetManager.SHEET_VANGUARD_ATTACK, 3)
                .orElseThrow();
        assertEquals(3, attackBlackFrames.length);
        assertSame(attackBlackFrames,
                assets.getSpriteSheetBlackSilhouetteFrames(AssetManager.SHEET_VANGUARD_ATTACK, 3).orElseThrow());

        // 抽样校验真实 Boss 纯黑剪影内只有透明(0)与 0xFF080A0E 两种像素
        PixelReader bossReader = bossBlack.getPixelReader();
        int nonTransparent = 0;
        int w = (int) bossBlack.getWidth();
        int h = (int) bossBlack.getHeight();
        for (int y = 0; y < h; y += 8) {
            for (int x = 0; x < w; x += 8) {
                int argb = bossReader.getArgb(x, y);
                if (argb != 0) {
                    assertEquals(AssetManager.BLACK_SILHOUETTE_ARGB, argb, "非透明像素必须严格等于 0xFF080A0E");
                    nonTransparent++;
                }
            }
        }
        assertTrue(nonTransparent > 20, "潮喉 Boss 纯黑剪影应包含有效轮廓像素");
        assertTrue(assets.getBlackSilhouetteImage("missing_sprite.png").isEmpty());
        assertTrue(assets.getSpriteSheetBlackSilhouetteFrames("missing_sheet.png", 3).isEmpty());
    }

    @Test
    void audioEngineDuckingAndNewImpactSfxSynthesizeAndRestoreSafely() {
        AudioEngine audio = new AudioEngine();
        audio.setMasterVolume(0.80);
        audio.setBgmVolume(0.75);
        double normalVol = audio.getEffectiveBgmVolume();
        assertTrue(normalVol > 0.40);

        // 1. duckBgm 压至 0.0，原 bgmVolume 保持 0.75 不被污染
        audio.duckBgm(0.0, 0.50);
        assertTrue(audio.isBgmDucked());
        assertEquals(0.75, audio.getBgmVolume(), 1e-9);
        assertEquals(0.0, audio.getEffectiveBgmVolume(), 1e-9);

        // 推进 0.25s 仍处于静默中
        audio.updateAudioDucking(0.25);
        assertTrue(audio.isBgmDucked());
        assertEquals(0.0, audio.getEffectiveBgmVolume(), 1e-9);

        // 推进至超过 0.50s 后自动无损恢复原音量
        audio.updateAudioDucking(0.30);
        assertFalse(audio.isBgmDucked());
        assertEquals(normalVol, audio.getEffectiveBgmVolume(), 1e-9);

        // 2. 中途强制 restoreBgmVolume 立即恢复
        audio.duckBgm(0.10, 2.0);
        assertTrue(audio.isBgmDucked());
        assertEquals(0.10, audio.getEffectiveBgmVolume(), 1e-9);
        audio.restoreBgmVolume();
        assertFalse(audio.isBgmDucked());
        assertEquals(normalVol, audio.getEffectiveBgmVolume(), 1e-9);

        // 3. 新增重击轰鸣与拔刀收刀音效程序化兜底合成校验
        assertTrue(ProceduralSfxSynthesizer.supportsKey(AudioEngine.SFX_IMPACT_BOOM));
        assertTrue(ProceduralSfxSynthesizer.supportsKey(AudioEngine.SFX_SWORD_SHEATHE));
        assertTrue(ProceduralSfxSynthesizer.synthesizeWavBytes(AudioEngine.SFX_IMPACT_BOOM).length > 1000);
        assertTrue(ProceduralSfxSynthesizer.synthesizeWavBytes(AudioEngine.SFX_SWORD_SHEATHE).length > 1000);

        int before = audio.getSfxTriggerCount();
        audio.playImpactBoomSfx();
        assertEquals(AudioEngine.SFX_IMPACT_BOOM, audio.getLastPlayedSfxKey());
        audio.playSwordSheatheSfx();
        assertEquals(AudioEngine.SFX_SWORD_SHEATHE, audio.getLastPlayedSfxKey());
        assertEquals(before + 2, audio.getSfxTriggerCount());

        audio.duckBgm(0.0, 5.0);
        audio.dispose();
        assertFalse(audio.isBgmDucked(), "dispose 必须安全清除静默状态");
    }

    @Test
    void canvasRenderingAndCodexImpactDemosExecuteCleanlyWithoutExceptions() throws Exception {
        if (!ensureFxToolkit()) {
            return;
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                AssetManager assets = new AssetManager();
                assets.preloadAllKnownSprites();
                Canvas canvas = new Canvas(1280, 720);
                GraphicsContext g = canvas.getGraphicsContext2D();

                ImpactFrameOverlay overlay = new ImpactFrameOverlay(assets, new Random(42L));
                overlay.triggerBossExecution(860, 478, 3, 520, 508, () -> {});
                double[] sampleTimes = {0.15, 0.38, 0.49, 0.51, 0.85, 1.26, 2.00};
                double cur = 0.0;
                for (double target : sampleTimes) {
                    while (cur < target) {
                        overlay.update(0.01);
                        cur += 0.01;
                    }
                    overlay.render(g);
                }

                // 验证 CodexPane 博物志新增两个试放按钮对应的演武方法
                CodexPane codex = new CodexPane(new InMemoryConfigRepository(), () -> {});
                codex.selectTab(CodexPane.TAB_SKILLS);
                codex.selectSkill(7); // 灰纹共鸣爆发
                codex.triggerDualResonanceDemo();
                assertEquals(ImpactFrameOverlay.Mode.DUAL_ULTIMATE_RESONANCE, codex.getSandboxImpact().getMode());
                codex.stepSimulation(0.05);
                codex.renderStageFrame();

                codex.triggerBossExecutionDemo();
                assertTrue(codex.getSandboxImpact().isBossExecutionActive());
                codex.stepSimulation(0.50);
                codex.renderStageFrame();
                codex.stopAnimation();
            } catch (Throwable t) {
                err.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(15, TimeUnit.SECONDS), "FX 离屏渲染与 Codex 演武超时");
        if (err.get() != null) {
            fail("Canvas 渲染或 Codex 演武抛出异常", err.get());
        }
    }
}
