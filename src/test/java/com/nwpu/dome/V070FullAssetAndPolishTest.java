package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.ProjectileManager;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.StoryOverlay;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import com.nwpu.dome.system.AppShellNavigator;
import com.nwpu.dome.system.EngineBattleStarter;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.0 终极全套视听素材合体与外部试玩 P0/P1 反馈收口验收测试。
 */
class V070FullAssetAndPolishTest {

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
    void allSixteenEvolutionTarotCardsLoadAt360x540AndMissingIdFallsBackToElementArt() {
        AssetManager assets = new AssetManager();
        for (int cardId : AssetManager.KNOWN_CARD_ART_IDS) {
            Optional<Image> cardOpt = assets.getCardArtImage(cardId, Element.PURIFY_HEAT);
            assertTrue(cardOpt.isPresent(), "缺少进化卡面资源: icons/card_" + cardId + ".png");
            assertEquals(360.0, cardOpt.get().getWidth(), 0.01, "卡面宽度必须为 360px: " + cardId);
            assertEquals(540.0, cardOpt.get().getHeight(), 0.01, "卡面高度必须为 540px: " + cardId);
        }

        // 缺失 ID 必须回落至对应元素默认全幅卡面（cards/card_*.png）
        for (Element el : Element.values()) {
            Optional<Image> fallback = assets.getCardArtImage(9999, el);
            Optional<Image> expected = assets.getCardArtImage(el);
            assertTrue(fallback.isPresent(), "缺卡回落元素卡面失败: " + el);
            assertSame(expected.orElseThrow(), fallback.get(), "缺卡应精确回落到元素卡面实例");
        }
        // 非法 ID 且无元素安全返回 empty
        assertTrue(assets.getCardArtImage(-1, null).isEmpty());
    }

    @Test
    void sixFrameAnimationSheetsJumpSlamAndFourFrameHeatPillarLoadAndPrewarmCleanly() {
        AssetManager assets = new AssetManager();
        int loaded = assets.preloadAllKnownSprites();
        assertEquals(loaded, assets.getLoadedAssetCount(), "preloadAllKnownSprites 返回值必须与唯一缓存数一致");
        assertTrue(loaded >= 55, "v0.7.0 预加载应覆盖 16 卡面 + 动作精灵表 + Boss砸地 + 9 VFX + 背景，actual=" + loaded);

        // 6 套 6 帧平滑动画精灵表
        assertAutoSheet(assets, AssetManager.SHEET_BOSS_TIDE_THROAT_WALK, 6, 640, 640);
        assertAutoSheet(assets, AssetManager.SHEET_CAPTAIN_CAST, 6, 512, 512);
        assertAutoSheet(assets, AssetManager.SHEET_ENEMY_ASH_MITE, 6, 512, 512);
        assertAutoSheet(assets, AssetManager.SHEET_ENEMY_FLASH_MOTH, 6, 512, 512);
        assertAutoSheet(assets, AssetManager.SHEET_ENEMY_SPORE_RAT, 6, 512, 512);
        assertAutoSheet(assets, AssetManager.SHEET_ENEMY_RUST_HOUND, 6, 512, 512);

        // 阿锈跳跃 2 帧精灵表 + Boss 巨剑轰砸终结帧 + 4 帧火山烈焰火柱
        assertAutoSheet(assets, AssetManager.SHEET_VANGUARD_JUMP, 2, 512, 512);
        Image slam = assets.getImage(AssetManager.BOSS_TIDE_THROAT_SLAM).orElseThrow();
        assertEquals(768.0, slam.getWidth(), 0.01);
        assertEquals(768.0, slam.getHeight(), 0.01);
        assertTrue(assets.getHitFlashImage(AssetManager.BOSS_TIDE_THROAT_SLAM).isPresent());
        assertTrue(assets.getBlackSilhouetteImage(AssetManager.BOSS_TIDE_THROAT_SLAM).isPresent());

        assertAutoSheet(assets, VfxFlipbookEngine.VFX_HEAT_PILLAR, 4, 512, 512);

        // SpriteRenderer 参数校准与 Boss 砸地帧切换校验
        SpriteRenderer renderer = new SpriteRenderer(assets);
        assertEquals(122.0, SpriteRenderer.CAPTAIN_CAST_DRAW_SIZE, 0.001);
        assertEquals(8.5, SpriteRenderer.ENEMY_SHEET_FPS, 0.001);
        assertEquals(6.5, SpriteRenderer.BOSS_WALK_SHEET_FPS, 0.001);
        for (int defId = 1; defId <= 5; defId++) {
            assertTrue(renderer.hasEnemyDynamicSheet(defId), "怪物/Boss defId=" + defId + " 应检测到真实 6 帧动态表");
        }

        Image attackMid = renderer.resolveEnemyFrame(5, 1, false, false, 0.0, true, 0.62, 1.0);
        assertSame(slam, attackMid, "Boss 攻击进度 [0.48, 0.84) 应优先显示 boss_tide_throat_slam.png");
        Image attackMidFlash = renderer.resolveEnemyFrame(5, 1, true, false, 0.0, true, 0.62, 1.0);
        assertSame(assets.getHitFlashImage(AssetManager.BOSS_TIDE_THROAT_SLAM).orElseThrow(), attackMidFlash,
                "Boss 砸地帧受击闪白应返回 slam 专属纯白剪影");
        Image attackRaise = renderer.resolveEnemyFrame(5, 1, false, false, 0.0, true, 0.30, 1.0);
        assertNotSame(slam, attackRaise, "Boss 蓄势举剑阶段不应提前切入砸地帧");

        // 4 帧火山火柱自适应 11.0 fps 与 1.15x 尺寸
        assertEquals(11.0, GameJuiceManager.resolveHeatPillarFps(4), 0.001);
        assertEquals(1.15, GameJuiceManager.resolveHeatPillarSizeBoost(4), 0.001);
        assertEquals(18.0, GameJuiceManager.resolveHeatPillarFps(12), 0.001);
        assertEquals(1.0, GameJuiceManager.resolveHeatPillarSizeBoost(12), 0.001);
    }

    @Test
    void allFiveBgmAndFourteenSfxWavsExistAs44100Hz16BitPcmAndAudioRoutingThrottleWork() throws IOException {
        assertEquals(6, AudioEngine.KNOWN_BGM_KEYS.size(), "应声明全部 6 首无损 BGM（含战败结语曲）");
        assertEquals(22, AudioEngine.KNOWN_SFX_KEYS.size(), "应声明全部 22 条写实、UI、重劈、信标警报、Boss 大招与水晶崩裂 SFX");

        for (String bgmKey : AudioEngine.KNOWN_BGM_KEYS) {
            assertValid44100Pcm16Wav(bgmKey);
        }
        for (String sfxKey : AudioEngine.KNOWN_SFX_KEYS) {
            assertValid44100Pcm16Wav(sfxKey);
        }

        // 关卡切歌与胜利结语曲路由校验
        assertEquals(AssetKeys.BGM_ASH_PLAIN_BATTLE, EngineBattleStarter.resolveLevelBgmKey(1));
        assertEquals(AudioEngine.BGM_GLASS_HIGHWAY, EngineBattleStarter.resolveLevelBgmKey(2));
        assertEquals(AssetKeys.BGM_BOSS_TIDE_THROAT, EngineBattleStarter.resolveLevelBgmKey(3));

        EngineBattleStarter starter = new EngineBattleStarter(new InMemoryConfigRepository());
        try {
            starter.playMenuBgm();
            assertEquals(AssetKeys.BGM_UNDERGROUND_MENU, starter.getAudioEngine().getCurrentBgmKey());
            starter.playVictoryBgm();
            assertEquals(AudioEngine.BGM_VICTORY_ENDING, starter.getAudioEngine().getCurrentBgmKey());
            starter.playDefeatBgm();
            assertEquals(AudioEngine.BGM_DEFEAT_ENDING, starter.getAudioEngine().getCurrentBgmKey());
            starter.playMenuBgm();
            assertEquals(AssetKeys.BGM_UNDERGROUND_MENU, starter.getAudioEngine().getCurrentBgmKey());
        } finally {
            starter.close();
        }

        // AudioEngine 四系元素分发、弹反铿锵音、±4% 速率微随机与 30ms 防爆音限流
        SimpleEventBus bus = new SimpleEventBus();
        AudioEngine audio = new AudioEngine();
        audio.setHardwarePlaybackEnabled(false);
        audio.bindToEventBus(bus);

        bus.publish(new GameEvent.AreaEffectRequest(500, 480, 150, 55,
                Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 3.0));
        assertEquals(AudioEngine.SFX_FIRE_BURST, audio.getLastPlayedSfxKey());
        assertTrue(audio.isBgmDucked(), "火柱爆发应轻压 BGM 0.35s 增强冲击力");
        audio.updateAudioDucking(0.40);
        assertFalse(audio.isBgmDucked(), "0.35s 轻压结束后 BGM 应自动无损恢复");

        bus.publish(new GameEvent.AreaEffectRequest(500, 480, 180, 30,
                Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 4.0));
        assertEquals(AudioEngine.SFX_SPORE_HISS, audio.getLastPlayedSfxKey());

        bus.publish(new GameEvent.AreaEffectRequest(500, 480, 130, 42,
                Element.SONIC_STUN, EcologyFaction.NEUTRAL, 2.0));
        assertEquals(AssetKeys.SFX_SONIC_INTERRUPT, audio.getLastPlayedSfxKey());

        bus.publish(new GameEvent.AreaEffectRequest(500, 480, 230, 38,
                Element.GALE_KNOCKBACK, EcologyFaction.MOSS_SYMBIOSIS, 1.5));
        assertEquals(AudioEngine.SFX_GALE_WHOOSH, audio.getLastPlayedSfxKey());

        // 弹反金属铿锵音 + 30ms 连续同槽限流仍更新计数与状态
        int countBefore = audio.getSfxTriggerCount();
        int throttledBefore = audio.getSfxThrottledCount();
        audio.playParryClangSfx();
        audio.playParryClangSfx();
        assertEquals(countBefore + 2, audio.getSfxTriggerCount(), "限流不得破坏 sfxTriggerCount 状态更新");
        assertEquals(AudioEngine.SFX_PARRY_CLANG, audio.getLastPlayedSfxKey());
        assertTrue(audio.getSfxThrottledCount() >= throttledBefore + 1, "30ms 内连续同槽触发应被防爆音限流统计");
        assertTrue(audio.getLastEffectiveSfxRate() >= AudioEngine.SFX_RATE_MIN - 1e-9
                && audio.getLastEffectiveSfxRate() <= AudioEngine.SFX_RATE_MAX + 1e-9,
                "播放速率微随机应落在 [0.96, 1.04]");
        audio.dispose();
    }

    @Test
    void chineseImeUndefinedKeyCodeFallbackAndStoryHintWorkReliably() {
        String[] letters = {"c", "C", "e", "E", "h", "H", "u", "i", "a", "d", "w", "j", "k", "q", "f", "r", "t", "p", "x", "g", "v"};
        KeyCode[] expected = {
                KeyCode.C, KeyCode.C, KeyCode.E, KeyCode.E, KeyCode.H, KeyCode.H,
                KeyCode.U, KeyCode.I, KeyCode.A, KeyCode.D, KeyCode.W, KeyCode.J,
                KeyCode.K, KeyCode.Q, KeyCode.F, KeyCode.R, KeyCode.T, KeyCode.P,
                KeyCode.X, KeyCode.G, KeyCode.V
        };
        for (int i = 0; i < letters.length; i++) {
            assertEquals(expected[i],
                    EngineBattleStarter.resolveEffectiveKeyCode(KeyCode.UNDEFINED, letters[i]),
                    "中文 IME 下键码 UNDEFINED + 文本 '" + letters[i] + "' 应精准回退映射");
        }
        // 全角字母与数字 1..6、空格均安全回退
        assertEquals(KeyCode.H, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "\uFF28"));
        assertEquals(KeyCode.C, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "\uFF43"));
        assertEquals(KeyCode.DIGIT1, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "1"));
        assertEquals(KeyCode.DIGIT6, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "\uFF16"));
        assertEquals(KeyCode.SPACE, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, " "));
        // 正常英文键码原样直通
        assertEquals(KeyCode.TAB, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.TAB, ""));
        // 空或中文整字安全返回 UNDEFINED
        assertEquals(KeyCode.UNDEFINED, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, "中"));
        assertEquals(KeyCode.UNDEFINED, BattleCanvasView.resolveEffectiveKeyCode(KeyCode.UNDEFINED, ""));

        // 1-1 开场提示与 [H] 指南文案含英文输入法及 W 跳 / Space 连斩提示
        StoryOverlay story = new StoryOverlay();
        story.showLevelIntroBanner(1);
        assertTrue(story.isBannerActive());
        StoryOverlay.StoryEntry intro1 = StoryOverlay.forLevelIntro(1).orElseThrow();
        assertTrue(intro1.hint().contains("英文输入法"));
        assertTrue(intro1.hint().contains("[W/↑]"));
        assertTrue(intro1.hint().contains("[Space]"));
    }

    @Test
    void parryReflectedCueSpawnsGoldPopupAndClangCountAndBranchPopupRenders2To3ArtCleanly() throws Exception {
        ConfigRepository config = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, 1, GameMode.DUAL_SYNC, 2026L);
        arena.enableEnhancedCombatMode();

        // 模拟阿锈开启 115px 铁壁弹反盾反弹敌方圆弹
        assertTrue(arena.triggerParryGuard());
        double px = arena.snapshotLowerPlayer().x();
        double py = arena.snapshotLowerPlayer().y();
        arena.getProjectileManager().spawn(ProjectileManager.Kind.ENEMY_SCORCH,
                px + 75.0, py - 12.0, -120.0, 0.0, 9.0, 18, 1, Element.PURIFY_HEAT, 3.0);
        arena.update(1.0 / 60.0, null);

        GameJuiceManager juice = new GameJuiceManager(new Random(2026L));
        juice.setAssetManager(new AssetManager());
        arena.drainVisualCues(juice, null);
        assertTrue(arena.drainParryClangCueCount() >= 1, "弹反反弹圆弹必须产生铿锵音效线索");
        assertEquals(0, arena.drainParryClangCueCount(), "消费后弹反音效计数应清零");
        assertTrue(juice.getActivePopupCount() >= 1, "弹反成功必须弹出醒目金色「弹反 3x!」飘字");

        // 2→3 分支弹窗卡面缩略图严格保持 2:3 比例（104×156）
        assertEquals(2.0 / 3.0,
                TacticalHudRenderer.BRANCH_ART_W / TacticalHudRenderer.BRANCH_ART_H, 1e-6);

        if (ensureFxToolkit()) {
            AtomicReference<Throwable> err = new AtomicReference<>();
            CountDownLatch latch = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    AssetManager assets = new AssetManager();
                    TacticalHudRenderer hud = new TacticalHudRenderer(assets, 40, 80, 3, 20);
                    Canvas canvas = new Canvas(1280, 720);
                    List<ConfigRepository.CardDef> allCards = config.loadCards();
                    List<ConfigRepository.CardDef> heatBranches = allCards.stream()
                            .filter(c -> c.id() == 301 || c.id() == 302)
                            .toList();
                    assertEquals(2, heatBranches.size());
                    CardView pending = new CardView(0, 201, "白垩热熔弹 II",
                            Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 2, 2, true);
                    hud.renderBranchChoicePopup(canvas.getGraphicsContext2D(),
                            pending, heatBranches, 420.0, 340.0, 1.0);

                    // P1-1: 160ms 纯 Opacity 页面切换淡入过渡安全执行且零 setEffect
                    StackPane dummyPage = new StackPane();
                    FadeTransition fade = AppShellNavigator.applyPageFadeIn(dummyPage);
                    assertNotNull(fade);
                    assertEquals(AppShellNavigator.PAGE_FADE_DURATION_MS, fade.getDuration().toMillis(), 0.01);
                    assertEquals(0.0, fade.getFromValue(), 0.001);
                    assertEquals(1.0, fade.getToValue(), 0.001);
                    assertEquals(Interpolator.EASE_OUT, fade.getInterpolator());
                    assertNull(dummyPage.getEffect(), "页面淡入严禁挂载任何 JavaFX Effect");
                    fade.stop();
                } catch (Throwable t) {
                    err.set(t);
                } finally {
                    latch.countDown();
                }
            });
            assertTrue(latch.await(10, TimeUnit.SECONDS));
            if (err.get() != null) {
                fail("FX 渲染或页面淡入验证异常", err.get());
            }
        }
    }

    @Test
    void creditsDocumentsIncludeAllRequiredV070AudioAttributions() throws IOException {
        String rootCredits = Files.readString(Path.of("CREDITS.md"), StandardCharsets.UTF_8);
        String vfxCredits = Files.readString(Path.of("docs", "VFX-CREDITS.md"), StandardCharsets.UTF_8);

        for (String doc : List.of(rootCredits, vfxCredits)) {
            assertTrue(doc.contains("ViRiX Dreamcore"), "缺少 ViRiX Dreamcore (CC BY 3.0) 音频署名");
            assertTrue(doc.contains("Michel Baradari"), "缺少 Michel Baradari (CC BY 3.0) 音频署名");
            assertTrue(doc.contains("CC BY 3.0"), "缺少 CC BY 3.0 协议声明");
            assertTrue(doc.contains("artisticdude") && doc.contains("bart")
                    && doc.contains("qubodup") && doc.contains("Kenney"),
                    "缺少 CC0 音效作者署名");
        }
    }

    private static void assertAutoSheet(AssetManager assets, String key, int expectedFrames, int expectedW, int expectedH) {
        Image[] frames = assets.getAutoFlipbookFrames(key)
                .orElseThrow(() -> new AssertionError("精灵表切片失败或缺失: " + key));
        assertEquals(expectedFrames, frames.length, key + " 帧数不符");
        for (int i = 0; i < frames.length; i++) {
            assertEquals(expectedW, frames[i].getWidth(), 0.01, key + " frame " + i + " width");
            assertEquals(expectedH, frames[i].getHeight(), 0.01, key + " frame " + i + " height");
        }
    }

    private static void assertValid44100Pcm16Wav(String assetKey) throws IOException {
        try (InputStream in = V070FullAssetAndPolishTest.class.getResourceAsStream("/assets/" + assetKey)) {
            assertNotNull(in, "缺少正式音频资源: /assets/" + assetKey);
            byte[] header = in.readNBytes(44);
            assertEquals(44, header.length, "WAV 文件头长度不足: " + assetKey);
            assertEquals("RIFF", new String(header, 0, 4, StandardCharsets.US_ASCII), assetKey);
            assertEquals("WAVE", new String(header, 8, 4, StandardCharsets.US_ASCII), assetKey);
            ByteBuffer bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            int audioFormat = bb.getShort(20) & 0xFFFF;
            int sampleRate = bb.getInt(24);
            int bitsPerSample = bb.getShort(34) & 0xFFFF;
            assertEquals(1, audioFormat, assetKey + " 必须为 PCM 格式");
            assertEquals(44100, sampleRate, assetKey + " 采样率必须为 44100Hz");
            assertEquals(16, bitsPerSample, assetKey + " 位深必须为 16-bit");
        }
    }
}
