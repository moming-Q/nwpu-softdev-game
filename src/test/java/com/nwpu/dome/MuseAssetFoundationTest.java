package com.nwpu.dome;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.ParallaxBackgroundRenderer;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Muse 调研资产底座回归与合规验证单元测试：
 * 覆盖 4 张 256×256 透明元素图标、三关独立背景槽位与安全回退、
 * 四元素刀光对象池复用、多尺寸 app_icon.ico 文件头、CREDITS 署名及精灵表工具脚本。
 */
class MuseAssetFoundationTest {

    @Test
    void allFourElementCardIconsLoadAsTransparent256Pngs() {
        AssetManager manager = new AssetManager();
        for (Element element : Element.values()) {
            Optional<Image> iconOpt = manager.getCardElementIcon(element);
            assertTrue(iconOpt.isPresent(), "缺少元素图标 PNG: " + element);
            Image img = iconOpt.get();
            assertEquals(256.0, img.getWidth(), 0.01, element + " 图标宽度应为 256");
            assertEquals(256.0, img.getHeight(), 0.01, element + " 图标高度应为 256");

            PixelReader reader = img.getPixelReader();
            assertNotNull(reader, element + " 图标应支持 PixelReader");
            assertEquals(0.0, reader.getColor(0, 0).getOpacity(), 0.01, "四角必须保持全透明");
            assertEquals(0.0, reader.getColor(255, 0).getOpacity(), 0.01, "四角必须保持全透明");
            assertEquals(0.0, reader.getColor(0, 255).getOpacity(), 0.01, "四角必须保持全透明");
            assertEquals(0.0, reader.getColor(255, 255).getOpacity(), 0.01, "四角必须保持全透明");

            boolean hasOpaqueBody = false;
            for (int y = 32; y < 224 && !hasOpaqueBody; y += 8) {
                for (int x = 32; x < 224; x += 8) {
                    Color c = reader.getColor(x, y);
                    if (c.getOpacity() > 0.9) {
                        hasOpaqueBody = true;
                        break;
                    }
                }
            }
            assertTrue(hasOpaqueBody, element + " 图标中心区域应包含不透明主体像素");
        }
    }

    @Test
    void levelBackgroundSlotsResolveCleanlyAndFallbackWhenAbsent() {
        assertEquals(AssetManager.BG_LEVEL_1_ASH_WELL, AssetManager.resolveLevelBackgroundKey(1));
        assertEquals(AssetManager.BG_LEVEL_2_GLASS_HIGHWAY, AssetManager.resolveLevelBackgroundKey(2));
        assertEquals(AssetManager.BG_LEVEL_3_TIDE_ABYSS, AssetManager.resolveLevelBackgroundKey(3));
        assertEquals(AssetManager.BG_ASH_PLAIN_FAR, AssetManager.resolveLevelBackgroundKey(99));

        AssetManager manager = new AssetManager();
        assertNotNull(manager.getLevelBackgroundImage(1));
        assertNotNull(manager.getLevelBackgroundImage(2));
        assertNotNull(manager.getLevelBackgroundImage(3));

        ParallaxBackgroundRenderer bg = new ParallaxBackgroundRenderer(manager, new Random(7L));
        bg.update(0.5, 0.0);
        assertEquals(0.0, bg.getScrollOffset(), 1e-9);
    }

    @Test
    void meleeSlashesForAllElementsAndUnenchantedRecycleThroughPool() {
        GameJuiceManager juice = new GameJuiceManager(new Random(99L));
        juice.spawnMeleeSlash(400.0, 480.0, 1, 1, Element.PURIFY_HEAT);
        juice.spawnMeleeSlash(400.0, 480.0, 1, 2, Element.SPORE_SLOW);
        juice.spawnMeleeSlash(400.0, 480.0, -1, 3, Element.SONIC_STUN);
        juice.spawnMeleeSlash(400.0, 480.0, 1, 2, Element.GALE_KNOCKBACK);
        juice.spawnMeleeSlash(400.0, 480.0, 1, 1, null, -1);
        assertEquals(5, juice.getActiveSlashCount());

        for (int i = 0; i < 20; i++) {
            juice.update(0.05);
        }
        assertEquals(0, juice.getActiveSlashCount(), "所有元素刀光生命周期结束后应归还对象池");

        juice.spawnMeleeSlash(420.0, 480.0, 1, 3, Element.PURIFY_HEAT);
        assertEquals(1, juice.getActiveSlashCount());
        assertTrue(juice.getTotalPoolReusedCount() > 0, "二次生成刀光应复用对象池实例");
        juice.clear();
    }

    @Test
    void appIconExistsWithValidMultiSizeIcoHeader() throws IOException {
        Path icoPath = Path.of("src", "main", "resources", "assets", "ui", "app_icon.ico");
        assertTrue(Files.exists(icoPath), "自定义 app_icon.ico 必须存在");
        byte[] bytes = Files.readAllBytes(icoPath);
        assertTrue(bytes.length > 1024, "app_icon.ico 体积异常偏小");
        assertEquals(0, bytes[0]);
        assertEquals(0, bytes[1]);
        assertEquals(1, bytes[2], "ICO 类型字节必须为 1");
        assertEquals(0, bytes[3]);
        int count = (bytes[4] & 0xFF) | ((bytes[5] & 0xFF) << 8);
        assertTrue(count >= 4, "app_icon.ico 应至少包含 4 档尺寸（16/32/48/256），实际=" + count);
    }

    @Test
    void creditsAndSpriteSheetToolArePresentWithAccurateLicensing() throws IOException {
        Path creditsPath = Path.of("CREDITS.md");
        assertTrue(Files.exists(creditsPath), "仓库根目录必须包含 CREDITS.md");
        String credits = Files.readString(creditsPath, StandardCharsets.UTF_8);
        assertTrue(credits.contains("CC BY 3.0"), "应包含 game-icons.net CC BY 3.0 署名");
        assertTrue(credits.contains("CC BY 4.0"), "应包含 Kevin MacLeod CC BY 4.0 署名");
        assertTrue(credits.contains("DavidKBD"), "应包含 DavidKBD 署名");
        // 确保 DavidKBD 段落没有误标为 CC BY
        int davidIdx = credits.indexOf("DavidKBD");
        int nextSectionIdx = credits.indexOf("## Sound Effects", davidIdx);
        assertTrue(davidIdx >= 0 && nextSectionIdx > davidIdx);
        String davidSection = credits.substring(davidIdx, nextSectionIdx);
        assertFalse(davidSection.contains("CC BY 3.0") || davidSection.contains("CC BY 4.0"),
                "DavidKBD 不得误标为 CC BY 授权");
        assertTrue(davidSection.contains("commercial-use terms with attribution"),
                "DavidKBD 应明确标注按素材包商业使用并署名条款");

        Path toolPath = Path.of("scripts", "sprite_sheet_tool.py");
        assertTrue(Files.exists(toolPath), "scripts/sprite_sheet_tool.py 必须已归位");
        assertTrue(Files.size(toolPath) > 500);
    }
}
