package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.AudioEngine;
import com.nwpu.dome.engine.ParallaxBackgroundRenderer;
import com.nwpu.dome.engine.PerformanceHud;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M1 资源管理与动态音频引擎单元测试：验证缺图/无音频/无头 JVM 环境下的安全降级与事件总线联动。
 */
class AudioAndAssetTest {

    @Test
    void assetManagerPreloadsSafelyAndReportsMissingAssets() {
        AssetManager manager = new AssetManager();
        int loaded = assertDoesNotThrow(manager::preloadAllKnownSprites);
        assertTrue(loaded >= 0);
        assertEquals(loaded, manager.getLoadedAssetCount());
        assertFalse(manager.hasAsset("nonexistent.png"));
        assertFalse(manager.hasAsset(null));
        assertFalse(manager.hasAsset("   "));
        assertTrue(manager.getImage("nonexistent.png").isEmpty());
        assertTrue(manager.getHitFlashImage("nonexistent.png").isEmpty());

        manager.clear();
        assertEquals(0, manager.getLoadedAssetCount());
    }

    @Test
    void audioEngineHandlesMissingMediaVolumeClampingAndMuteSafely() {
        AudioEngine audio = new AudioEngine();

        assertDoesNotThrow(() -> audio.playBgm(AssetKeys.BGM_ASH_PLAIN_BATTLE));
        assertEquals(AssetKeys.BGM_ASH_PLAIN_BATTLE, audio.getCurrentBgmKey());
        assertFalse(audio.isBossIntensity());

        // 同曲重播不清空当前曲目
        assertDoesNotThrow(() -> audio.playBgm(AssetKeys.BGM_ASH_PLAIN_BATTLE));
        assertEquals(AssetKeys.BGM_ASH_PLAIN_BATTLE, audio.getCurrentBgmKey());

        assertDoesNotThrow(() -> audio.playSfx(AssetKeys.SFX_MELEE_SLASH));
        assertEquals(1, audio.getSfxTriggerCount());
        assertEquals(AssetKeys.SFX_MELEE_SLASH, audio.getLastPlayedSfxKey());

        // 静音开关
        audio.setMuted(true);
        assertTrue(audio.isMuted());
        audio.setMuted(false);
        assertFalse(audio.isMuted());

        // 三级音量钳制 [0, 1]（含 NaN 防护）
        audio.setMasterVolume(1.8);
        assertEquals(1.0, audio.getMasterVolume(), 1e-9);
        audio.setMasterVolume(-0.4);
        assertEquals(0.0, audio.getMasterVolume(), 1e-9);
        audio.setMasterVolume(Double.NaN);
        assertEquals(0.0, audio.getMasterVolume(), 1e-9);

        audio.setBgmVolume(2.5);
        assertEquals(1.0, audio.getBgmVolume(), 1e-9);
        audio.setBgmVolume(-1.0);
        assertEquals(0.0, audio.getBgmVolume(), 1e-9);
        audio.setBgmVolume(0.55);
        assertEquals(0.55, audio.getBgmVolume(), 1e-9);

        audio.setSfxVolume(1.2);
        assertEquals(1.0, audio.getSfxVolume(), 1e-9);
        audio.setSfxVolume(-0.2);
        assertEquals(0.0, audio.getSfxVolume(), 1e-9);
        audio.setSfxVolume(Double.NaN);
        assertEquals(0.0, audio.getSfxVolume(), 1e-9);

        assertDoesNotThrow(audio::stopBgm);
        assertNull(audio.getCurrentBgmKey());
        assertDoesNotThrow(audio::dispose);
        assertNull(audio.getCurrentBgmKey());
    }

    @Test
    void audioEngineBindsToEventBusAndRespondsToCombatEvents() {
        SimpleEventBus bus = new SimpleEventBus();
        AudioEngine audio = new AudioEngine();
        audio.bindToEventBus(bus);

        // 普通波次不触发 Boss 战歌
        bus.publish(new GameEvent.WaveOrBossChanged(2, "第 2 波", false, 0));
        assertFalse(audio.isBossIntensity());
        assertNull(audio.getCurrentBgmKey());

        // 进入 Boss 阶段 -> 自动切 Boss 曲与高强度
        bus.publish(new GameEvent.WaveOrBossChanged(3, "潮喉降临", true, 1));
        assertTrue(audio.isBossIntensity());
        assertEquals(AssetKeys.BGM_BOSS_TIDE_THROAT, audio.getCurrentBgmKey());

        // 破绽重击 -> 触发 SFX_BREAK_STRIKE
        bus.publish(new GameEvent.BreakStrikeTriggered(1, 500.0, 320.0, 128));
        assertEquals(1, audio.getSfxTriggerCount());
        assertEquals(AssetKeys.SFX_BREAK_STRIKE, audio.getLastPlayedSfxKey());

        // 武器附魔 -> 触发 SFX_CARD_MERGE
        bus.publish(new GameEvent.WeaponEnchanted(Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 5.0));
        assertEquals(2, audio.getSfxTriggerCount());
        assertEquals(AssetKeys.SFX_CARD_MERGE, audio.getLastPlayedSfxKey());

        assertDoesNotThrow(audio::dispose);
        assertNull(audio.getCurrentBgmKey());
    }

    @Test
    void parallaxBackgroundRemainsStaticAndHudStartsHidden() {
        ParallaxBackgroundRenderer bg = new ParallaxBackgroundRenderer(new AssetManager(), new Random(42L));
        bg.update(1.0, 56.0);
        assertEquals(0.0, bg.getScrollOffset(), 1e-9, "单屏固定阵地模式下背景不得自动水平滚动");

        PerformanceHud hud = new PerformanceHud();
        assertFalse(hud.isVisible(), "F3 性能监控面板默认应折叠隐藏");
        hud.toggle();
        assertTrue(hud.isVisible(), "按 F3 切换后性能监控面板应展开");
    }
}
