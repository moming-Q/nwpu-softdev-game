package com.nwpu.dome;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.ProjectileManager;
import com.nwpu.dome.combat.WaveSpawner;
import com.nwpu.dome.engine.AssetManager;
import com.nwpu.dome.engine.BattleCanvasView;
import com.nwpu.dome.engine.GameJuiceManager;
import com.nwpu.dome.engine.InMemoryConfigRepository;
import com.nwpu.dome.engine.SimpleEventBus;
import com.nwpu.dome.engine.SpriteRenderer;
import javafx.scene.image.Image;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * v0.4 终版 2×超清美术资产合体与暗黑水墨特效回归测试。
 */
class V04RetinaArtAndVfxTest {

    @Test
    void allSixteenRetinaAssetsLoadWithExpectedDimensionsAndSlices() {
        AssetManager manager = new AssetManager();

        // 4 张背景
        assertImageSize(manager, AssetManager.BG_MENU_COVER, -1, -1);
        assertImageSize(manager, AssetManager.BG_LEVEL_1_ASH_WELL, 1280, 720);
        assertImageSize(manager, AssetManager.BG_LEVEL_2_GLASS_HIGHWAY, 1280, 720);
        assertImageSize(manager, AssetManager.BG_LEVEL_3_TIDE_ABYSS, 1280, 720);

        // 12 张精灵图（含单图、Cut-in 与动作表）
        assertImageSize(manager, AssetKeys.CHAR_LOWER_VANGUARD, 512, 512);
        assertImageSize(manager, AssetKeys.CHAR_UPPER_CAPTAIN, 416, 528);
        assertImageSize(manager, AssetManager.SPRITE_CAPTAIN_CUTIN, 1200, 800);
        assertImageSize(manager, AssetKeys.PROP_BEACON_TOWER, 512, 512);
        assertImageSize(manager, AssetKeys.ENEMY_ASH_MITE, 512, 512);
        assertImageSize(manager, AssetKeys.ENEMY_FLASH_MOTH, 512, 512);
        assertImageSize(manager, AssetKeys.ENEMY_SPORE_RAT, 512, 512);
        assertImageSize(manager, AssetKeys.ENEMY_RUST_HOUND, 512, 512);
        assertImageSize(manager, AssetKeys.BOSS_TIDE_THROAT, 768, 768);

        // 3 张多帧精灵表精确切片 + 受击闪白帧 + 冷青残影剪影帧（v0.7.3 升级 6/6/3）
        assertSheetFrames(manager, AssetManager.SHEET_VANGUARD_RUN, 6, 512, 512);
        assertSheetFrames(manager, AssetManager.SHEET_VANGUARD_ATTACK, 6, 512, 512);
        assertSheetFrames(manager, AssetManager.SHEET_BOSS_TIDE_THROAT, 3, 768, 768);

        assertTrue(manager.getHitFlashImage(AssetKeys.BOSS_TIDE_THROAT).isPresent());
        assertTrue(manager.getSpriteSheetHitFlashFrames(AssetManager.SHEET_BOSS_TIDE_THROAT, 3).isPresent());
        assertTrue(manager.getCyanSilhouetteImage(AssetKeys.CHAR_LOWER_VANGUARD).isPresent());
        assertTrue(manager.getSpriteSheetCyanSilhouetteFrames(AssetManager.SHEET_VANGUARD_RUN, 6).isPresent());
    }

    @Test
    void preloadCountsAllKnownAssetsWithoutDuplicates() {
        AssetManager manager = new AssetManager();
        int loaded = manager.preloadAllKnownSprites();
        assertEquals(loaded, manager.getLoadedAssetCount());
        assertTrue(loaded >= 20, "应包含 11 项精灵/角色 + 4 项图标 + 4 项背景 + 4 项立绘/动作表");
    }

    @Test
    void repoGuardsExcludeBackupAndAssetsRaw() throws IOException {
        assertFalse(Files.exists(Path.of("src", "main", "resources", "assets", "optional_backup")),
                "optional_backup 不得进入 src/main/resources/assets/");
        String gitignore = Files.readString(Path.of(".gitignore"), StandardCharsets.UTF_8);
        assertTrue(gitignore.contains("assets_raw/"), ".gitignore 必须忽略 assets_raw/");
    }

    @Test
    void platformFootOffsetsMatchThreeLevelDecksAndRadiiRemainFrozen() {
        assertEquals(292.0, BattleCanvasView.resolvePlatformFootY(1), 0.001);
        assertEquals(280.0, BattleCanvasView.resolvePlatformFootY(2), 0.001);
        assertEquals(306.0, BattleCanvasView.resolvePlatformFootY(3), 0.001);
        assertEquals(292.0, BattleCanvasView.resolvePlatformFootY(99), 0.001);

        // 严守零碰撞半径改动红线
        assertEquals(18.0, WaveSpawner.RADIUS_MITE, 0.001);
        assertEquals(20.0, WaveSpawner.RADIUS_MOTH, 0.001);
        assertEquals(20.0, WaveSpawner.RADIUS_RAT, 0.001);
        assertEquals(26.0, WaveSpawner.RADIUS_HOUND, 0.001);
        assertEquals(46.0, WaveSpawner.RADIUS_BOSS, 0.001);
    }

    @Test
    void bossChargeReadOnlyQueriesVanguardStatesAndVfxPoolsWorkSafely() {
        ConfigRepository config = new InMemoryConfigRepository();
        EventBus bus = new SimpleEventBus();
        CombatArenaSystem arena = new CombatArenaSystem(bus, config, 3, GameMode.AI_ASSIST_LOWER, 20261227L);
        assertFalse(arena.isBossCharging());
        assertEquals(0.0, arena.getBossChargeProgress(), 1e-9);

        assertEquals(5, SpriteRenderer.VanguardAnimState.values().length);

        GameJuiceManager juice = new GameJuiceManager(new Random(123L));
        juice.setAssetManager(new AssetManager());
        juice.spawnDashAfterimage(360.0, 510.0, 1);
        juice.spawnMeleeSlash(380.0, 510.0, 1, 3, Element.PURIFY_HEAT);
        assertEquals(1, juice.getActiveAfterimageCount());
        assertEquals(1, juice.getActiveSlashCount());
        for (int i = 0; i < 20; i++) {
            juice.update(0.05);
        }
        assertEquals(0, juice.getActiveAfterimageCount());
        assertEquals(0, juice.getActiveSlashCount());

        ProjectileManager pm = new ProjectileManager(bus);
        pm.spawnArcAcid(900.0, 500.0, 500.0, 510.0, 10, 0.0);
        assertEquals(1, pm.getActiveCount());
        pm.clear();
    }

    private static void assertImageSize(AssetManager manager, String key, int expectedW, int expectedH) {
        Optional<Image> opt = manager.getImage(key);
        assertTrue(opt.isPresent(), "缺少资产: " + key);
        Image img = opt.get();
        assertTrue(img.getWidth() > 0 && img.getHeight() > 0, "图片尺寸异常: " + key);
        if (expectedW > 0) {
            assertEquals(expectedW, img.getWidth(), 0.01, key + " 宽度不符");
        }
        if (expectedH > 0) {
            assertEquals(expectedH, img.getHeight(), 0.01, key + " 高度不符");
        }
    }

    private static void assertSheetFrames(AssetManager manager, String key, int count, int frameW, int frameH) {
        Optional<Image[]> opt = manager.getSpriteSheetFrames(key, count);
        assertTrue(opt.isPresent(), "精灵表切帧失败: " + key);
        Image[] frames = opt.get();
        assertEquals(count, frames.length);
        for (int i = 0; i < count; i++) {
            assertEquals(frameW, frames[i].getWidth(), 0.01, key + " frame " + i + " width");
            assertEquals(frameH, frames[i].getHeight(), 0.01, key + " frame " + i + " height");
        }
    }
}
