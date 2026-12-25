package com.nwpu.dome;

import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.PerformanceHud;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.TacticalHudRenderer;
import com.nwpu.dome.system.LevelSelectPane;
import com.nwpu.dome.system.TacticalCursorFactory;
import com.nwpu.dome.system.UserSession;
import javafx.scene.Cursor;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 指令 1（战斗画布去终端风 + 序列帧底座 + 4 元素特效）与指令 2（M4 废土科幻 UI + 自定义准星）
 * 回归与无头安全验证单元测试。
 */
class VisualAndUiUpgradeTest {

    @Test
    void tacticalHudWrapsCardNamesWithoutEllipsisTruncation() {
        String[] shortName = TacticalHudRenderer.wrapCardNameLines("高热灼烧");
        assertEquals(1, shortName.length);
        assertEquals("高热灼烧", shortName[0]);

        String[] branchName = TacticalHudRenderer.wrapCardNameLines("白垩焚天矩阵(净化爆发)");
        assertEquals(2, branchName.length);
        assertEquals("白垩焚天矩阵", branchName[0]);
        assertEquals("(净化爆发)", branchName[1]);
        assertFalse((branchName[0] + branchName[1]).contains("..."));
        assertFalse((branchName[0] + branchName[1]).contains("…"));

        String[] longName = TacticalHudRenderer.wrapCardNameLines("落灰原高频声纳共振阵列");
        assertEquals(2, longName.length);
        assertEquals("落灰原高频声纳共振阵列", longName[0] + longName[1]);
        assertFalse(longName[0].contains("...") || longName[1].contains("..."));

        String[] blank = TacticalHudRenderer.wrapCardNameLines("   ");
        assertEquals(1, blank.length);
        assertEquals("", blank[0]);
    }

    @Test
    void performanceHudDefaultsToHiddenAndTogglesCleanly() {
        PerformanceHud hud = new PerformanceHud();
        assertFalse(hud.isVisible(), "F3 性能面板默认应关闭，保持游玩界面 100% 干净");
        hud.toggle();
        assertTrue(hud.isVisible());
        hud.toggle();
        assertFalse(hud.isVisible());
    }

    @Test
    void assetManagerSpriteSheetAndIconLookupsDegradeSafely() {
        AssetManager manager = new AssetManager();
        assertTrue(manager.getSpriteSheetFrames("sprites/nonexistent_sheet.png", 3).isEmpty());
        assertTrue(manager.getSpriteSheetFrames("sprites/nonexistent_sheet.png", 0).isEmpty());
        assertTrue(manager.getSpriteSheetFrames("", 3).isEmpty());
        assertTrue(manager.getSpriteSheetHitFlashFrames("sprites/nonexistent_sheet.png", 3).isEmpty());
        assertTrue(manager.getCardElementIcon(null).isEmpty());
        // 合法元素查询不抛异常（有图返回 Image，无图返回 empty 供矢量兜底）
        for (Element el : Element.values()) {
            assertNotNull(manager.getCardElementIcon(el));
        }
        manager.clear();
    }

    @Test
    void gameJuiceElementalSpellVfxUsesObjectPoolAndAutoTriggersOnEventBus() {
        GameJuiceManager juice = new GameJuiceManager(new Random(42L));
        EventBus bus = new SimpleEventBus();
        juice.bindToEventBus(bus);

        // 4 种元素均通过 AreaEffectRequest 自动派生对象池特效
        bus.publish(new GameEvent.AreaEffectRequest(300, 320, 96, 40, Element.PURIFY_HEAT, EcologyFaction.CHALK_PURIFY, 0.5));
        bus.publish(new GameEvent.AreaEffectRequest(420, 320, 110, 18, Element.SPORE_SLOW, EcologyFaction.MOSS_SYMBIOSIS, 2.0));
        bus.publish(new GameEvent.AreaEffectRequest(540, 320, 120, 22, Element.SONIC_STUN, EcologyFaction.NEUTRAL, 1.5));
        bus.publish(new GameEvent.AreaEffectRequest(660, 320, 105, 16, Element.GALE_KNOCKBACK, EcologyFaction.NEUTRAL, 0.6));
        assertEquals(4, juice.getActiveSpellVfxCount());

        // 推进足够时间直至 4 个特效全部回收进对象池
        for (int i = 0; i < 60; i++) {
            juice.update(0.05);
        }
        assertEquals(0, juice.getActiveSpellVfxCount(), "所有元素特效生命周期结束后应全部回收");

        // 再次生成应复用对象池实例
        juice.spawnElementalSpellVfx(500, 360, 100, Element.PURIFY_HEAT);
        assertEquals(1, juice.getActiveSpellVfxCount());
        assertTrue(juice.getTotalPoolReusedCount() > 0, "元素特效应复用预热/回收的对象池节点");

        juice.clear();
        assertEquals(0, juice.getActiveSpellVfxCount());
    }

    @Test
    void tacticalCursorFactoryGeneratesSharp32x32CyanReticleAndDegradesSafely() {
        Image reticle = TacticalCursorFactory.createReticleImage();
        assertNotNull(reticle);
        assertEquals(32.0, reticle.getWidth(), 0.01);
        assertEquals(32.0, reticle.getHeight(), 0.01);

        PixelReader reader = reticle.getPixelReader();
        assertNotNull(reader);
        // 中心热点 (15, 15) 应为不透明亮青核
        Color center = reader.getColor(TacticalCursorFactory.HOTSPOT_X, TacticalCursorFactory.HOTSPOT_Y);
        assertTrue(center.getOpacity() > 0.9, "中心热点像素应为不透明青色核心");
        assertTrue(center.getGreen() > 0.8 && center.getBlue() > 0.75, "中心核心应呈青色");

        // 左上角边缘 (0, 0) 应为透明背景
        Color corner = reader.getColor(0, 0);
        assertEquals(0.0, corner.getOpacity(), 0.01, "四角背景像素应保持全透明");

        // 无头环境下调用不应抛异常
        Cursor cursor = TacticalCursorFactory.createTacticalCursor();
        assertNotNull(cursor);
        assertDoesNotThrow(() -> TacticalCursorFactory.applyToScene(null));
    }

    @Test
    void levelSelectPanePreservesBackwardCompatibleConstructors() throws NoSuchMethodException {
        Constructor<LevelSelectPane> legacy = LevelSelectPane.class.getConstructor(
                ConfigRepository.class, UserSession.class, Consumer.class, Runnable.class);
        Constructor<LevelSelectPane> enhanced = LevelSelectPane.class.getConstructor(
                ConfigRepository.class, UserSession.class, Consumer.class, Runnable.class, Map.class);
        assertNotNull(legacy);
        assertNotNull(enhanced);
    }
}
