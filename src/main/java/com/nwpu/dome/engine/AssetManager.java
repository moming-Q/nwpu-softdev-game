package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 贴图资源缓存与受击闪白帧预生成管理器（M1 视听管线核心基础设施）。
 * <p>
 * <b>职责</b>：统一通过逻辑键名（{@link AssetKeys}）懒加载或批量预加载 PNG 贴图，
 * 并在加载阶段一次性预生成“受击纯白剪影帧”，向渲染层屏蔽缺失素材与底层 IO 异常。
 * </p>
 * <p>
 * <b>设计原因</b>：JavaFX 在每帧渲染热路径调用 {@code GraphicsContext.setEffect(...)}（如发光/调色）
 * 会触发离屏像素缓冲拷贝，导致同屏多怪时帧率骤降。预生成闪白图集后，受击闪烁退化为一次普通
 * {@code drawImage}，兼具高颜值与稳定 60 FPS。在无头单元测试或尚未放入美术 PNG 时，
 * {@code getResourceAsStream} 返回 {@code null} 会直接记录为空结果并返回，绝不初始化 JavaFX {@link Image}。
 * </p>
 * <p>
 * <b>答辩怎么讲</b>：强调“资源键值化 + 闪白预烘焙 + 缺图自动降级”三层设计：
 * 既支持后期零改代码热替换 Nano Banana 3 美术资产，也保证纯代码骨架与 CI 无头单测随时可跑。
 * </p>
 */
public final class AssetManager {

    private static final Logger LOGGER = Logger.getLogger(AssetManager.class.getName());
    private static final String ASSET_PREFIX = "/assets/";

    /** 四元素战术卡牌图标逻辑键名。 */
    public static final String ICON_CARD_PURIFY_HEAT = "icons/card_purify_heat.png";
    public static final String ICON_CARD_SPORE_SLOW = "icons/card_spore_slow.png";
    public static final String ICON_CARD_SONIC_STUN = "icons/card_sonic_stun.png";
    public static final String ICON_CARD_GALE_KNOCKBACK = "icons/card_gale_knockback.png";

    /** 三关独立整图背景与通用远景回退逻辑键名（避免修改冻结的 com.nwpu.dome.api.AssetKeys）。 */
    public static final String BG_MENU_COVER = "bg/menu_cover.jpg";
    public static final String BG_LEVEL_1_ASH_WELL = "bg/level_1_ash_well.png";
    public static final String BG_LEVEL_2_GLASS_HIGHWAY = "bg/level_2_glass_highway.png";
    public static final String BG_LEVEL_3_TIDE_ABYSS = "bg/level_3_tide_abyss.png";
    public static final String BG_ASH_PLAIN_FAR = "bg/ash_plain_far.png";

    /** Cut-in 半身立绘与多帧动作精灵表逻辑键名（避免修改冻结的 com.nwpu.dome.api.AssetKeys）。 */
    public static final String SPRITE_CAPTAIN_CUTIN = "sprites/pioneer_07_cutin.png";
    public static final String SHEET_VANGUARD_RUN = "sprites/pioneer_vanguard_run_sheet.png";
    public static final String SHEET_VANGUARD_ATTACK = "sprites/pioneer_vanguard_attack_sheet.png";
    public static final String SHEET_BOSS_TIDE_THROAT = "sprites/boss_tide_throat_3frame_sheet.png";

    /** 图标、背景、Cut-in 立绘与动作表预加载清单（仅缓存原图，不生成无谓的受击闪白帧）。 */
    private static final List<String> KNOWN_UI_AND_BG_KEYS = List.of(
            ICON_CARD_PURIFY_HEAT,
            ICON_CARD_SPORE_SLOW,
            ICON_CARD_SONIC_STUN,
            ICON_CARD_GALE_KNOCKBACK,
            BG_MENU_COVER,
            BG_LEVEL_1_ASH_WELL,
            BG_LEVEL_2_GLASS_HIGHWAY,
            BG_LEVEL_3_TIDE_ABYSS,
            BG_ASH_PLAIN_FAR,
            SPRITE_CAPTAIN_CUTIN,
            SHEET_VANGUARD_RUN,
            SHEET_VANGUARD_ATTACK,
            SHEET_BOSS_TIDE_THROAT
    );

    /** 全部已知场景分层、角色、设施与落灰原怪物/Boss 逻辑贴图键名（共 11 项）。 */
    private static final List<String> KNOWN_SPRITE_KEYS = List.of(
            AssetKeys.BG_ASH_PLAIN_SKY,
            AssetKeys.BG_ASH_PLAIN_MID,
            AssetKeys.BG_ASH_PLAIN_GROUND,
            AssetKeys.CHAR_UPPER_CAPTAIN,
            AssetKeys.CHAR_LOWER_VANGUARD,
            AssetKeys.PROP_BEACON_TOWER,
            AssetKeys.ENEMY_ASH_MITE,
            AssetKeys.ENEMY_FLASH_MOTH,
            AssetKeys.ENEMY_SPORE_RAT,
            AssetKeys.ENEMY_RUST_HOUND,
            AssetKeys.BOSS_TIDE_THROAT
    );

    private final Map<String, Image> imageCache = new HashMap<>();
    private final Map<String, Image> hitFlashCache = new HashMap<>();
    private final Map<String, Image> cyanSilhouetteCache = new HashMap<>();
    private final Map<String, Image[]> spriteSheetCache = new HashMap<>();
    private final Map<String, Image[]> spriteSheetHitFlashCache = new HashMap<>();
    private final Map<String, Image[]> spriteSheetCyanSilhouetteCache = new HashMap<>();

    public Optional<Image> getImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (imageCache.containsKey(assetKey)) {
            return Optional.ofNullable(imageCache.get(assetKey));
        }
        try (InputStream in = getClass().getResourceAsStream(ASSET_PREFIX + assetKey)) {
            if (in == null) {
                imageCache.put(assetKey, null);
                return Optional.empty();
            }
            Image img = new Image(in);
            imageCache.put(assetKey, img);
            return Optional.of(img);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "加载贴图失败，回退至矢量剪影: " + assetKey, t);
            imageCache.put(assetKey, null);
            return Optional.empty();
        }
    }

    /**
     * 按元素获取对应的战术卡牌图标贴图。
     * 缺图或无头环境下安全返回 {@link Optional#empty()}。
     */
    public Optional<Image> getCardElementIcon(Element element) {
        if (element == null) {
            return Optional.empty();
        }
        String key = switch (element) {
            case PURIFY_HEAT -> ICON_CARD_PURIFY_HEAT;
            case SPORE_SLOW -> ICON_CARD_SPORE_SLOW;
            case SONIC_STUN -> ICON_CARD_SONIC_STUN;
            case GALE_KNOCKBACK -> ICON_CARD_GALE_KNOCKBACK;
        };
        return getImage(key);
    }

    /**
     * 解析关卡对应的独立背景图逻辑键名（未匹配关卡回退至通用远景 {@link #BG_ASH_PLAIN_FAR}）。
     */
    public static String resolveLevelBackgroundKey(int levelId) {
        return switch (levelId) {
            case 1 -> BG_LEVEL_1_ASH_WELL;
            case 2 -> BG_LEVEL_2_GLASS_HIGHWAY;
            case 3 -> BG_LEVEL_3_TIDE_ABYSS;
            default -> BG_ASH_PLAIN_FAR;
        };
    }

    /**
     * 获取指定关卡的独立背景图，缺失时自动回退至 {@link #BG_ASH_PLAIN_FAR}。
     */
    public Optional<Image> getLevelBackgroundImage(int levelId) {
        Optional<Image> levelBg = getImage(resolveLevelBackgroundKey(levelId));
        if (levelBg.isPresent()) {
            return levelBg;
        }
        return getImage(BG_ASH_PLAIN_FAR);
    }

    /**
     * 切片并缓存水平排列的精灵表动画帧（每帧宽度为 {@code sheetWidth / frameCount}）。
     * 缺图、{@code frameCount <= 0} 或无头环境失败时安全返回 {@link Optional#empty()}。
     */
    public Optional<Image[]> getSpriteSheetFrames(String assetKey, int frameCount) {
        if (assetKey == null || assetKey.isBlank() || frameCount <= 0) {
            return Optional.empty();
        }
        String cacheKey = assetKey + "#" + frameCount;
        if (spriteSheetCache.containsKey(cacheKey)) {
            return Optional.ofNullable(spriteSheetCache.get(cacheKey));
        }
        Optional<Image> sheetOpt = getImage(assetKey);
        if (sheetOpt.isEmpty()) {
            spriteSheetCache.put(cacheKey, null);
            return Optional.empty();
        }
        try {
            Image[] frames = sliceHorizontalSheet(sheetOpt.get(), frameCount);
            if (frames == null) {
                spriteSheetCache.put(cacheKey, null);
                return Optional.empty();
            }
            spriteSheetCache.put(cacheKey, frames);
            return Optional.of(frames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "精灵表切帧失败，回退至单图/矢量剪影: " + cacheKey, t);
            spriteSheetCache.put(cacheKey, null);
            return Optional.empty();
        }
    }

    /**
     * 获取水平精灵表每一帧对应的预烘焙“受击纯白剪影帧”数组。
     * 缺图、{@code frameCount <= 0} 或无头环境失败时安全返回 {@link Optional#empty()}。
     */
    public Optional<Image[]> getSpriteSheetHitFlashFrames(String assetKey, int frameCount) {
        if (assetKey == null || assetKey.isBlank() || frameCount <= 0) {
            return Optional.empty();
        }
        String cacheKey = assetKey + "#" + frameCount;
        if (spriteSheetHitFlashCache.containsKey(cacheKey)) {
            return Optional.ofNullable(spriteSheetHitFlashCache.get(cacheKey));
        }
        Optional<Image[]> framesOpt = getSpriteSheetFrames(assetKey, frameCount);
        if (framesOpt.isEmpty()) {
            spriteSheetHitFlashCache.put(cacheKey, null);
            return Optional.empty();
        }
        try {
            Image[] srcFrames = framesOpt.get();
            Image[] flashFrames = new Image[srcFrames.length];
            for (int i = 0; i < srcFrames.length; i++) {
                flashFrames[i] = buildWhiteSilhouette(srcFrames[i]);
            }
            spriteSheetHitFlashCache.put(cacheKey, flashFrames);
            return Optional.of(flashFrames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预生成精灵表受击闪白帧失败: " + cacheKey, t);
            spriteSheetHitFlashCache.put(cacheKey, null);
            return Optional.empty();
        }
    }

    /**
     * 获取某贴图的预生成“受击纯白剪影帧”。
     */
    public Optional<Image> getHitFlashImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (hitFlashCache.containsKey(assetKey)) {
            return Optional.ofNullable(hitFlashCache.get(assetKey));
        }
        Optional<Image> baseOpt = getImage(assetKey);
        if (baseOpt.isEmpty()) {
            return Optional.empty();
        }
        Image flash = buildWhiteSilhouette(baseOpt.get());
        hitFlashCache.put(assetKey, flash);
        return Optional.of(flash);
    }

    /**
     * 批量预加载 {@link AssetKeys} 中定义的全部 11 张背景与角色/怪物贴图；
     * 若资源存在则顺带调用 {@link #getHitFlashImage(String)} 预生成受击闪白帧。
     * 缺图或无头环境均静默跳过，绝不抛出异常。
     *
     * @return 本次预加载完成后成功载入的非空贴图数量
     */
    public int preloadAllKnownSprites() {
        int loaded = 0;
        for (String key : KNOWN_SPRITE_KEYS) {
            Optional<Image> imageOpt = getImage(key);
            if (imageOpt.isPresent()) {
                loaded++;
                try {
                    getHitFlashImage(key);
                } catch (Throwable t) {
                    LOGGER.log(Level.FINE, "预生成受击闪白帧失败，保留主贴图: " + key, t);
                }
            }
        }
        for (String key : KNOWN_UI_AND_BG_KEYS) {
            if (getImage(key).isPresent()) {
                loaded++;
            }
        }
        return loaded;
    }

    /**
     * 判断指定逻辑资源键是否已成功加载到可用贴图。
     * 无头环境下资源缺失时直接安全返回 {@code false}。
     */
    public boolean hasAsset(String assetKey) {
        return getImage(assetKey).isPresent();
    }

    /**
     * 统计当前缓存中已成功加载的非空贴图数量。
     */
    public int getLoadedAssetCount() {
        int count = 0;
        for (Image img : imageCache.values()) {
            if (img != null) {
                count++;
            }
        }
        return count;
    }

    private static Image[] sliceHorizontalSheet(Image sheet, int frameCount) {
        int sheetW = (int) sheet.getWidth();
        int sheetH = (int) sheet.getHeight();
        int frameW = sheetW / frameCount;
        if (frameW <= 0 || sheetH <= 0) {
            return null;
        }
        PixelReader reader = sheet.getPixelReader();
        if (reader == null) {
            return null;
        }
        Image[] frames = new Image[frameCount];
        for (int i = 0; i < frameCount; i++) {
            WritableImage frame = new WritableImage(frameW, sheetH);
            PixelWriter writer = frame.getPixelWriter();
            writer.setPixels(0, 0, frameW, sheetH, reader, i * frameW, 0);
            frames[i] = frame;
        }
        return frames;
    }

    /**
     * 获取某贴图的预生成“冷青残影剪影帧”（{@code #5EEAD4}，供冲刺残影零 setEffect 绘制）。
     */
    public Optional<Image> getCyanSilhouetteImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (cyanSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(cyanSilhouetteCache.get(assetKey));
        }
        Optional<Image> baseOpt = getImage(assetKey);
        if (baseOpt.isEmpty()) {
            cyanSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        Image cyan = buildTintedSilhouette(baseOpt.get(), 0.369, 0.918, 0.831, 0.88);
        cyanSilhouetteCache.put(assetKey, cyan);
        return Optional.of(cyan);
    }

    /**
     * 获取水平精灵表每一帧对应的预烘焙“冷青残影剪影帧”数组（供冲刺/攻击残影零 setEffect 绘制）。
     */
    public Optional<Image[]> getSpriteSheetCyanSilhouetteFrames(String assetKey, int frameCount) {
        if (assetKey == null || assetKey.isBlank() || frameCount <= 0) {
            return Optional.empty();
        }
        String cacheKey = assetKey + "#" + frameCount;
        if (spriteSheetCyanSilhouetteCache.containsKey(cacheKey)) {
            return Optional.ofNullable(spriteSheetCyanSilhouetteCache.get(cacheKey));
        }
        Optional<Image[]> framesOpt = getSpriteSheetFrames(assetKey, frameCount);
        if (framesOpt.isEmpty()) {
            spriteSheetCyanSilhouetteCache.put(cacheKey, null);
            return Optional.empty();
        }
        try {
            Image[] srcFrames = framesOpt.get();
            Image[] cyanFrames = new Image[srcFrames.length];
            for (int i = 0; i < srcFrames.length; i++) {
                cyanFrames[i] = buildTintedSilhouette(srcFrames[i], 0.369, 0.918, 0.831, 0.88);
            }
            spriteSheetCyanSilhouetteCache.put(cacheKey, cyanFrames);
            return Optional.of(cyanFrames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预生成精灵表冷青残影帧失败: " + cacheKey, t);
            spriteSheetCyanSilhouetteCache.put(cacheKey, null);
            return Optional.empty();
        }
    }

    private static Image buildWhiteSilhouette(Image source) {
        return buildTintedSilhouette(source, 1.0, 1.0, 1.0, 1.0);
    }

    private static Image buildTintedSilhouette(Image source, double r, double g, double b, double alphaScale) {
        int w = (int) source.getWidth();
        int h = (int) source.getHeight();
        if (w <= 0 || h <= 0) {
            return source;
        }
        WritableImage out = new WritableImage(w, h);
        PixelReader reader = source.getPixelReader();
        PixelWriter writer = out.getPixelWriter();
        if (reader == null) {
            return source;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Color c = reader.getColor(x, y);
                if (c.getOpacity() > 0.05) {
                    writer.setColor(x, y, Color.color(r, g, b, c.getOpacity() * alphaScale));
                } else {
                    writer.setColor(x, y, Color.TRANSPARENT);
                }
            }
        }
        return out;
    }

    public void clear() {
        imageCache.clear();
        hitFlashCache.clear();
        cyanSilhouetteCache.clear();
        spriteSheetCache.clear();
        spriteSheetHitFlashCache.clear();
        spriteSheetCyanSilhouetteCache.clear();
    }
}
