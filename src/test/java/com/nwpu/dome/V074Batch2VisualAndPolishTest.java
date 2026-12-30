package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.BattleWorld;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.LocalInputCommandSource;
import com.nwpu.dome.engine.ParallaxBackgroundRenderer;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import com.nwpu.dome.engine.VfxFlipbookEngine;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.7.4 第二批视觉/音效/交互/锚点验收测试。
 */
class V074Batch2VisualAndPolishTest {

    @Test
    void allNewV074UiSpritesAndVfxAssetsLoadWithExpectedDimensionsAndCutouts() {
        AssetManager assets = new AssetManager();

        // 11 项冻结 Flow UI 槽位保持不变
        assertEquals(11, AssetManager.KNOWN_FLOW_UI_KEYS.size(), "KNOWN_FLOW_UI_KEYS 必须保持 11 项不动");

        // 竖版三选一卡框双态 + 塔罗卡背：透明四角 + 不透明中心
        List<String> framed = List.of(
                AssetManager.UI_AUGMENT_CARD_FRAME_VERTICAL,
                AssetManager.UI_AUGMENT_CARD_FRAME_VERTICAL_HOVER,
                AssetManager.UI_CARD_BACK_DOME
        );
        for (String key : framed) {
            Image img = assets.getImage(key).orElseThrow(() -> new AssertionError("缺失贴图: " + key));
            int expectedW = key.equals(AssetManager.UI_CARD_BACK_DOME) ? 360 : 480;
            int expectedH = key.equals(AssetManager.UI_CARD_BACK_DOME) ? 540 : 680;
            assertEquals(expectedW, (int) img.getWidth(), key);
            assertEquals(expectedH, (int) img.getHeight(), key);
            PixelReader pr = img.getPixelReader();
            assertEquals(0.0, pr.getColor(0, 0).getOpacity(), 0.001, key + " 左上角应全透");
            assertEquals(0.0, pr.getColor(expectedW - 1, 0).getOpacity(), 0.001, key + " 右上角应全透");
            assertEquals(0.0, pr.getColor(0, expectedH - 1).getOpacity(), 0.001, key + " 左下角应全透");
            assertEquals(0.0, pr.getColor(expectedW - 1, expectedH - 1).getOpacity(), 0.001, key + " 右下角应全透");
            assertEquals(1.0, pr.getColor(expectedW / 2, expectedH / 2).getOpacity(), 0.01, key + " 中心暗底严禁抠穿");
        }

        // 新版信标巨塔 6 帧 + 阿锈第 3 段重劈 6 帧
        assertSheet(assets, AssetManager.SHEET_BEACON_TOWER, 6, 512, 512);
        assertSheet(assets, AssetManager.SHEET_VANGUARD_HEAVY, 6, 512, 512);

        // 三大招 8 帧宽幅透明序列帧 (960×540)
        assertSheet(assets, VfxFlipbookEngine.VFX_ULT_PURIFY_SHEET, 8, 960, 540);
        assertSheet(assets, VfxFlipbookEngine.VFX_ULT_BEACON_SHEET, 8, 960, 540);
        assertSheet(assets, VfxFlipbookEngine.VFX_ULT_MOSS_SHEET, 8, 960, 540);

        // 三段动态刀光 + 炭黑阵亡灰烟 6 帧 (512×512)
        assertSheet(assets, VfxFlipbookEngine.VFX_SLASH_COMBO1, 6, 512, 512);
        assertSheet(assets, VfxFlipbookEngine.VFX_SLASH_COMBO2, 6, 512, 512);
        assertSheet(assets, VfxFlipbookEngine.VFX_SLASH_COMBO3, 6, 512, 512);
        assertSheet(assets, VfxFlipbookEngine.VFX_ENEMY_DEATH_DISSOLVE, 6, 512, 512);

        // 飞牌落地脉冲 6 帧 (240×360)
        assertSheet(assets, VfxFlipbookEngine.VFX_CARD_LAND_PULSE_SHEET, 6, 240, 360);
    }

    @Test
    void newSfxAreValid44100Hz16BitPcmAndPlayHeadlessly() throws Exception {
        assertValidWav44100Pcm16(AudioEngine.SFX_BEACON_ALERT);
        assertValidWav44100Pcm16(AudioEngine.SFX_HEAVY_SLASH);

        AudioEngine audio = new AudioEngine();
        audio.setHardwarePlaybackEnabled(false);
        audio.playBeaconAlertSfx();
        assertEquals(AudioEngine.SFX_BEACON_ALERT, audio.getLastPlayedSfxKey());
        audio.playHeavySlashSfx();
        assertEquals(AudioEngine.SFX_HEAVY_SLASH, audio.getLastPlayedSfxKey());
        audio.dispose();
    }

    @Test
    void prebakedRedAndCharcoalSilhouettesWorkWithoutColorAdjust() {
        AssetManager assets = new AssetManager();
        assertTrue(assets.getRedSilhouetteImage(AssetKeys.PROP_BEACON_TOWER).isPresent());
        Image[] beaconRed = assets.getAutoFlipbookRedSilhouetteFrames(AssetManager.SHEET_BEACON_TOWER).orElseThrow();
        assertEquals(6, beaconRed.length);

        assertTrue(assets.getDarkCharcoalSilhouetteImage(AssetKeys.ENEMY_ASH_MITE).isPresent());
        Image[] miteCharcoal = assets.getAutoFlipbookDarkCharcoalSilhouetteFrames(AssetManager.SHEET_ENEMY_ASH_MITE).orElseThrow();
        assertTrue(miteCharcoal.length >= 3);
    }

    @Test
    void vfxFlipbookSpawnsRestrainedDarkAshSmokeWithDriftAndBackgroundMistUpdates() {
        AssetManager assets = new AssetManager();
        VfxFlipbookEngine vfx = new VfxFlipbookEngine(assets);
        assertTrue(vfx.spawn(VfxFlipbookEngine.VFX_ENEMY_DEATH_DISSOLVE,
                640.0, 500.0, 150.0, 17.0, 0.0, 0.74, 82.0, 0.0));
        vfx.update(0.10);
        vfx.update(0.50);

        ParallaxBackgroundRenderer bg = new ParallaxBackgroundRenderer(assets, new Random(7L));
        assertDoesNotThrow(() -> {
            bg.update(0.016, 0.0);
            bg.update(0.50, 0.0);
        });
    }

    @Test
    void groundedBeaconAnchorsVerticalAugmentConstantsAndReplayCommandRouting() {
        for (int level = 1; level <= 3; level++) {
            BattleCanvasView.PlatformAnchor a = BattleCanvasView.resolvePlatformAnchor(level);
            assertEquals(518.0, a.beaconY(), 0.001, "L" + level + " 信标底座必须踩死 GROUND_Y=518");
            assertEquals(132.0, a.beaconX(), 0.001);
        }
        assertEquals(240.0, BattleCanvasView.AUG_CARD_W, 0.001);
        assertEquals(340.0, BattleCanvasView.AUG_CARD_H, 0.001);
        assertEquals(40.0, BattleCanvasView.AUG_CARD_GAP, 0.001);
        assertEquals(270.0, SpriteRenderer.HEAVY_VANGUARD_DRAW_SIZE, 0.001);

        // Tactical pause whitelist keeps SLOT_RESERVED_SELECT_AUGMENT = -50
        LocalInputCommandSource input = new LocalInputCommandSource();
        input.enqueue(new Command.CastCard(CombatArenaSystem.SLOT_RESERVED_SELECT_AUGMENT, 1.0, 0.0, false));
        input.enqueue(new Command.Attack());
        List<Command> immediate = input.pollTacticalPauseCommands();
        assertEquals(1, immediate.size());
        assertInstanceOf(Command.CastCard.class, immediate.getFirst());
        assertEquals(CombatArenaSystem.SLOT_RESERVED_SELECT_AUGMENT,
                ((Command.CastCard) immediate.getFirst()).slotIndex());

        // CombatArenaSystem.handle routes -50 cleanly to selectAugment(index)
        ConfigRepository cfg = new InMemoryConfigRepository();
        SimpleEventBus bus = new SimpleEventBus();
        CombatArenaSystem arena = new CombatArenaSystem(bus, cfg, 1, GameMode.AI_ASSIST_LOWER, 20261229L);
        BattleWorld world = new BattleWorld(cfg, bus, 1, GameMode.AI_ASSIST_LOWER);
        assertTrue(arena.getAugmentSystem().offerChoices("测试增幅"));
        assertTrue(arena.hasPendingAugmentChoice());
        arena.handle(new Command.CastCard(CombatArenaSystem.SLOT_RESERVED_SELECT_AUGMENT, 1.0, 0.0, false), world);
        assertFalse(arena.hasPendingAugmentChoice(), "-50 回放指令应成功完成增幅选取");
    }

    private static void assertSheet(AssetManager assets, String key, int frames, int fw, int fh) {
        Image[] arr = assets.getSpriteSheetFrames(key, frames)
                .orElseThrow(() -> new AssertionError("缺失或切片失败: " + key));
        assertEquals(frames, arr.length, key);
        assertEquals(fw, (int) arr[0].getWidth(), key + " frame width");
        assertEquals(fh, (int) arr[0].getHeight(), key + " frame height");
    }

    private static void assertValidWav44100Pcm16(String key) throws Exception {
        String path = "/assets/" + key;
        try (InputStream raw = V074Batch2VisualAndPolishTest.class.getResourceAsStream(path)) {
            assertNotNull(raw, "缺少音频资源: " + path);
            try (AudioInputStream ais = AudioSystem.getAudioInputStream(new BufferedInputStream(raw))) {
                AudioFormat fmt = ais.getFormat();
                assertEquals(AudioFormat.Encoding.PCM_SIGNED, fmt.getEncoding(), key);
                assertEquals(44100.0f, fmt.getSampleRate(), 1.0f, key);
                assertEquals(16, fmt.getSampleSizeInBits(), key);
                assertTrue(ais.getFrameLength() > 0, key + " 帧数必须大于 0");
            }
        }
    }
}
