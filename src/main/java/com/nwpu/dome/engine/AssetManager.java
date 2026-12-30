package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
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

    /** 四元素塔罗卡面与雕花金框热插拔逻辑键名。 */
    public static final String CARD_ART_HEAT = "cards/card_heat.png";
    public static final String CARD_ART_SPORE = "cards/card_spore.png";
    public static final String CARD_ART_SONIC = "cards/card_sonic.png";
    public static final String CARD_ART_GALE = "cards/card_gale.png";
    public static final String CARD_FRAME_ORNATE = "cards/card_frame_ornate.png";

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
    /** 阿锈跳跃 2 帧动作精灵表热插拔逻辑键名（上升 F0 / 下落 F1，缺图自动回退 IDLE）。 */
    public static final String SHEET_VANGUARD_JUMP = "sprites/pioneer_vanguard_jump_sheet.png";
    /** 阿锈铁壁弹反 3 帧动作精灵表热插拔逻辑键名（起架 F0 / 爆闪招架 F1 / 震返稳持 F2）。 */
    public static final String SHEET_VANGUARD_PARRY = "sprites/pioneer_vanguard_parry_sheet.png";
    /** 高台拓荒者 07 出牌施法 3 帧动作精灵表热插拔逻辑键名（缺图自动回退前倾法阵态）。 */
    public static final String SHEET_CAPTAIN_CAST = "sprites/pioneer_07_cast_sheet.png";
    /** 落灰原 4 种常规怪动态行走精灵表热插拔逻辑键名（自动适配 3 帧或 4 帧，有图即停用旧版旋转摇摆）。 */
    public static final String SHEET_ENEMY_ASH_MITE = "sprites/enemy_ash_mite_sheet.png";
    public static final String SHEET_ENEMY_FLASH_MOTH = "sprites/enemy_flash_moth_sheet.png";
    public static final String SHEET_ENEMY_SPORE_RAT = "sprites/enemy_spore_rat_sheet.png";
    public static final String SHEET_ENEMY_RUST_HOUND = "sprites/enemy_rust_hound_sheet.png";
    public static final String SHEET_BOSS_TIDE_THROAT = "sprites/boss_tide_throat_3frame_sheet.png";
    /** 潮喉 Boss 蓄力抬剑 4 帧精灵表热插拔逻辑键名（缺图回退旧 3 帧表）。 */
    public static final String SHEET_BOSS_TIDE_THROAT_CHARGE = "sprites/boss_tide_throat_charge_sheet.png";
    /** 潮喉 Boss 行走多帧精灵表热插拔逻辑键名（缺图时自动回退至重步踏地律动）。 */
    public static final String SHEET_BOSS_TIDE_THROAT_WALK = "sprites/boss_tide_throat_walk_sheet.png";
    /** 潮喉 Boss 巨剑轰砸插地终结帧（768×768 透明 RGBA，攻击态 0.48..0.84 优先展示）。 */
    public static final String BOSS_TIDE_THROAT_SLAM = "sprites/boss_tide_throat_slam.png";

    /** 11 项 Flow (Nano Banana 3) 高质感 UI 美术组件热插拔逻辑键名（有图自动贴图，无图精致回落）。 */
    public static final String UI_TITLE_LOGO = "ui/title_logo_above_the_dome.png";
    public static final String UI_AUGMENT_MODAL_FRAME = "ui/augment_modal_frame.png";
    public static final String UI_AUGMENT_CARD_FRAME = "ui/augment_card_frame.png";
    public static final String UI_BADGE_AUGMENT_MELEE = "ui/badge_augment_melee.png";
    public static final String UI_BADGE_AUGMENT_MOBILITY = "ui/badge_augment_mobility.png";
    public static final String UI_BADGE_AUGMENT_STRATEGY = "ui/badge_augment_strategy.png";
    public static final String UI_BTN_PRIMARY_PLATE = "ui/btn_primary_plate.png";
    public static final String UI_BTN_SECONDARY_PLATE = "ui/btn_secondary_plate.png";
    public static final String UI_RESULT_BANNER_WIN = "ui/result_banner_win.png";
    public static final String UI_RESULT_BANNER_LOSS = "ui/result_banner_loss.png";
    public static final String UI_ORNATE_DIVIDER = "ui/ornate_divider.png";

    /** 2D 漫撕风三层视差大招 Cut-in 组件（横幅底图 + 三主题刀锋艺术字，纯 SRC_OVER 零黑框）。 */
    public static final String UI_CUTIN_BANNER_BG = "ui/cutin_banner_bg.png";
    public static final String UI_CUTIN_TITLE_PURIFY = "ui/cutin_title_purify.png";
    public static final String UI_CUTIN_TITLE_BEACON = "ui/cutin_title_beacon.png";
    public static final String UI_CUTIN_TITLE_MOSS = "ui/cutin_title_moss.png";

    /** v0.7.4 新增 UI 与动作表热插拔键（不改动 KNOWN_FLOW_UI_KEYS 的 11 项冻结断言）。 */
    public static final String UI_AUGMENT_CARD_FRAME_VERTICAL = "ui/augment_card_frame_vertical.png";
    public static final String UI_AUGMENT_CARD_FRAME_VERTICAL_HOVER = "ui/augment_card_frame_vertical_hover.png";
    public static final String UI_CARD_BACK_DOME = "ui/card_back_dome.png";
    public static final String SHEET_BEACON_TOWER = "sprites/beacon_tower_sheet.png";
    public static final String SHEET_VANGUARD_HEAVY = "sprites/pioneer_vanguard_heavy_sheet.png";

    /** v0.7.5+ 启动加载页底幕与同心双环星盘贴图（不改动 KNOWN_FLOW_UI_KEYS 的 11 项冻结断言）。 */
    public static final String UI_SPLASH_BG_DOME = "ui/splash_bg_dome.jpg";
    public static final String UI_SPLASH_ASTROLABE_OUTER = "ui/splash_astrolabe_outer.png";
    public static final String UI_SPLASH_ASTROLABE_INNER = "ui/splash_astrolabe_inner.png";

    /** 全部 Flow UI 美术热插拔槽位清单。 */
    public static final List<String> KNOWN_FLOW_UI_KEYS = List.of(
            UI_TITLE_LOGO,
            UI_AUGMENT_MODAL_FRAME,
            UI_AUGMENT_CARD_FRAME,
            UI_BADGE_AUGMENT_MELEE,
            UI_BADGE_AUGMENT_MOBILITY,
            UI_BADGE_AUGMENT_STRATEGY,
            UI_BTN_PRIMARY_PLATE,
            UI_BTN_SECONDARY_PLATE,
            UI_RESULT_BANNER_WIN,
            UI_RESULT_BANNER_LOSS,
            UI_ORNATE_DIVIDER
    );

    /** 16 张严格对齐 data.sql card_def.id 的 2:3 哥特塔罗进化卡面 ID 清单（101–308）。 */
    public static final int[] KNOWN_CARD_ART_IDS = {
            101, 102, 103, 104,
            201, 202, 203, 204,
            301, 302, 303, 304,
            305, 306, 307, 308
    };

    /** 需在启动期预热切片、闪白与纯黑剪影的多帧动态动作精灵表（共 11 套）。 */
    private static final List<String> KNOWN_DYNAMIC_SHEET_KEYS = List.of(
            SHEET_VANGUARD_RUN,
            SHEET_VANGUARD_ATTACK,
            SHEET_VANGUARD_JUMP,
            SHEET_VANGUARD_PARRY,
            SHEET_CAPTAIN_CAST,
            SHEET_ENEMY_ASH_MITE,
            SHEET_ENEMY_FLASH_MOTH,
            SHEET_ENEMY_SPORE_RAT,
            SHEET_ENEMY_RUST_HOUND,
            SHEET_BOSS_TIDE_THROAT_WALK,
            SHEET_BOSS_TIDE_THROAT_CHARGE,
            SHEET_BEACON_TOWER,
            SHEET_VANGUARD_HEAVY
    );

    /** 图标、背景、Cut-in 立绘与动作表预加载清单（仅缓存原图，缺图静默跳过）。 */
    private static final List<String> KNOWN_UI_AND_BG_KEYS = List.of(
            ICON_CARD_PURIFY_HEAT,
            ICON_CARD_SPORE_SLOW,
            ICON_CARD_SONIC_STUN,
            ICON_CARD_GALE_KNOCKBACK,
            CARD_ART_HEAT,
            CARD_ART_SPORE,
            CARD_ART_SONIC,
            CARD_ART_GALE,
            BG_MENU_COVER,
            BG_LEVEL_1_ASH_WELL,
            BG_LEVEL_2_GLASS_HIGHWAY,
            BG_LEVEL_3_TIDE_ABYSS,
            BG_ASH_PLAIN_FAR,
            SPRITE_CAPTAIN_CUTIN,
            SHEET_VANGUARD_RUN,
            SHEET_VANGUARD_ATTACK,
            SHEET_VANGUARD_JUMP,
            SHEET_VANGUARD_PARRY,
            SHEET_CAPTAIN_CAST,
            SHEET_ENEMY_ASH_MITE,
            SHEET_ENEMY_FLASH_MOTH,
            SHEET_ENEMY_SPORE_RAT,
            SHEET_ENEMY_RUST_HOUND,
            SHEET_BOSS_TIDE_THROAT,
            SHEET_BOSS_TIDE_THROAT_WALK,
            SHEET_BOSS_TIDE_THROAT_CHARGE,
            UI_TITLE_LOGO,
            UI_AUGMENT_MODAL_FRAME,
            UI_AUGMENT_CARD_FRAME,
            UI_BADGE_AUGMENT_MELEE,
            UI_BADGE_AUGMENT_MOBILITY,
            UI_BADGE_AUGMENT_STRATEGY,
            UI_BTN_PRIMARY_PLATE,
            UI_BTN_SECONDARY_PLATE,
            UI_RESULT_BANNER_WIN,
            UI_RESULT_BANNER_LOSS,
            UI_ORNATE_DIVIDER,
            UI_CUTIN_BANNER_BG,
            UI_CUTIN_TITLE_PURIFY,
            UI_CUTIN_TITLE_BEACON,
            UI_CUTIN_TITLE_MOSS,
            UI_AUGMENT_CARD_FRAME_VERTICAL,
            UI_AUGMENT_CARD_FRAME_VERTICAL_HOVER,
            UI_CARD_BACK_DOME,
            UI_SPLASH_BG_DOME,
            UI_SPLASH_ASTROLABE_OUTER,
            UI_SPLASH_ASTROLABE_INNER,
            SHEET_BEACON_TOWER,
            SHEET_VANGUARD_HEAVY,
            VfxFlipbookEngine.VFX_BOSS_SAND_WAVE
    );

    /** 15 套高精手绘 RGBA VFX 贴图与序列帧预加载清单（启动阶段自动切帧缓存，实战零卡顿）。 */
    private static final List<String> KNOWN_VFX_FLIPBOOK_KEYS = List.of(
            VfxFlipbookEngine.VFX_HEAT_PILLAR,
            VfxFlipbookEngine.VFX_SPORE_BURST,
            VfxFlipbookEngine.VFX_SONIC_BLAST,
            VfxFlipbookEngine.VFX_GALE_SLASH,
            VfxFlipbookEngine.VFX_ARC_WAVE,
            VfxFlipbookEngine.VFX_HIT_IMPACT,
            VfxFlipbookEngine.VFX_BREAK_IMPACT,
            VfxFlipbookEngine.VFX_PROJ_FIRE,
            VfxFlipbookEngine.VFX_PROJ_ACID,
            VfxFlipbookEngine.VFX_ENEMY_SHIELD_LOOP,
            VfxFlipbookEngine.VFX_CHARGE_TELEGRAPH,
            VfxFlipbookEngine.VFX_PARRY_FLASH,
            VfxFlipbookEngine.VFX_BEACON_SHIELD_LOOP,
            VfxFlipbookEngine.VFX_WIND_VORTEX,
            VfxFlipbookEngine.VFX_BLADE_ENCHANT_LOOP,
            VfxFlipbookEngine.VFX_SLASH_COMBO1,
            VfxFlipbookEngine.VFX_SLASH_COMBO2,
            VfxFlipbookEngine.VFX_SLASH_COMBO3,
            VfxFlipbookEngine.VFX_ENEMY_DEATH_DISSOLVE,
            VfxFlipbookEngine.VFX_BOSS_CHARGE_LOOP,
            VfxFlipbookEngine.VFX_BEACON_CRYSTAL_SHATTER
    );

    /** 全部已知场景分层、角色、设施、怪物及 Boss 砸地逻辑贴图键名（共 12 项）。 */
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
            AssetKeys.BOSS_TIDE_THROAT,
            BOSS_TIDE_THROAT_SLAM
    );

    private final Map<String, Image> imageCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image> hitFlashCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image> blackSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image> cyanSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image> redSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image> charcoalSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> spriteSheetCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> spriteSheetHitFlashCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> spriteSheetBlackSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> spriteSheetCyanSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> autoFlipbookCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> autoFlipbookHitFlashCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> autoFlipbookCyanSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> autoFlipbookRedSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Image[]> autoFlipbookCharcoalSilhouetteCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Double> footBaselineRatioCache = new ConcurrentHashMap<>();
    /** 16:9 专属大招宽幅特效（不纳入自动方格切帧列表，避免 1.78 宽高比误切 2 帧）。 */
    private static final List<String> KNOWN_ULTIMATE_VFX_KEYS = List.of(
            VfxFlipbookEngine.VFX_ULT_PURIFY,
            VfxFlipbookEngine.VFX_ULT_BEACON,
            VfxFlipbookEngine.VFX_ULT_MOSS,
            VfxFlipbookEngine.VFX_ULT_PURIFY_SHEET,
            VfxFlipbookEngine.VFX_ULT_BEACON_SHEET,
            VfxFlipbookEngine.VFX_ULT_MOSS_SHEET,
            VfxFlipbookEngine.VFX_BOSS_ULT_BEAM
    );
    private Image softGlowOrb;
    private Image painterlyCloudPuff;
    private Image crescentSlashTex;
    private Image cometStreakTex;
    private boolean proceduralTexturesBuilt;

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
            if (VfxFlipbookEngine.VFX_ENEMY_SHIELD_LOOP.equals(assetKey)) {
                img = applyShieldCenterHollowing(img);
            }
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
     * 计算某贴图或水平自动切片精灵表全部帧的统一脚底基线比例（{@code (lowestFootRow + 1.0) / frameHeight}）。
     * 自下而上扫描每帧首个 {@code alpha >= 64} 像素数 {@code >= 3} 的行，取所有帧中最靠下的行号，
     * 使同物种全部帧共享同一纵向对齐偏移，彻底消除帧间上下跳动。
     */
    public double getUnifiedFootBaselineRatio(String assetKey, boolean autoFlipbook) {
        if (assetKey == null || assetKey.isBlank()) {
            return 1.0;
        }
        String cacheKey = (autoFlipbook ? "sheet:" : "img:") + assetKey;
        Double cached = footBaselineRatioCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        double ratio = 1.0;
        if (autoFlipbook) {
            Optional<Image[]> framesOpt = getAutoFlipbookFrames(assetKey);
            if (framesOpt.isPresent()) {
                ratio = computeUnifiedFootBaselineRatio(framesOpt.get());
            }
        } else {
            Optional<Image> imgOpt = getImage(assetKey);
            if (imgOpt.isPresent()) {
                ratio = computeUnifiedFootBaselineRatio(new Image[]{imgOpt.get()});
            }
        }
        footBaselineRatioCache.put(cacheKey, ratio);
        return ratio;
    }

    /**
     * 纯函数：计算给定帧数组的统一脚底基线比例（取全帧中 {@code alpha >= 64} 且计数 {@code >= 3} 的最底行）。
     * 无有效像素或图像为空时安全返回 {@code 1.0}。
     */
    public static double computeUnifiedFootBaselineRatio(Image[] frames) {
        if (frames == null || frames.length == 0) {
            return 1.0;
        }
        int lowestRow = -1;
        int refHeight = 0;
        for (Image frame : frames) {
            if (frame == null) {
                continue;
            }
            int w = (int) frame.getWidth();
            int h = (int) frame.getHeight();
            if (w <= 0 || h <= 0) {
                continue;
            }
            PixelReader reader = frame.getPixelReader();
            if (reader == null) {
                continue;
            }
            refHeight = h;
            for (int y = h - 1; y >= 0; y--) {
                int opaque = 0;
                for (int x = 0; x < w; x++) {
                    int alpha = (reader.getArgb(x, y) >>> 24) & 0xFF;
                    if (alpha >= 64) {
                        opaque++;
                        if (opaque >= 3) {
                            break;
                        }
                    }
                }
                if (opaque >= 3) {
                    if (y > lowestRow) {
                        lowestRow = y;
                    }
                    break;
                }
            }
        }
        if (lowestRow < 0 || refHeight <= 0) {
            return 1.0;
        }
        return (lowestRow + 1.0) / refHeight;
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
     * 获取某贴图的内存预生成“纯黑剪影帧”（{@code alpha > 20} 像素统一写入 {@code 0xFF080A0E}，
     * 供白底闪黑极性冲击帧零离线文件渲染，且替换原画 PNG 时自动 100% 同步）。
     */
    public Optional<Image> getBlackSilhouetteImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (blackSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(blackSilhouetteCache.get(assetKey));
        }
        Optional<Image> baseOpt = getImage(assetKey);
        if (baseOpt.isEmpty()) {
            blackSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        try {
            Image black = buildBlackSilhouette(baseOpt.get());
            blackSilhouetteCache.put(assetKey, black);
            return Optional.of(black);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预生成纯黑剪影帧失败: " + assetKey, t);
            blackSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
    }

    /**
     * 获取水平精灵表每一帧对应的内存预生成“纯黑剪影帧”数组（{@code alpha > 20} 写入 {@code 0xFF080A0E}）。
     * 缺图、{@code frameCount <= 0} 或无头环境失败时安全返回 {@link Optional#empty()}。
     */
    public Optional<Image[]> getSpriteSheetBlackSilhouetteFrames(String assetKey, int frameCount) {
        if (assetKey == null || assetKey.isBlank() || frameCount <= 0) {
            return Optional.empty();
        }
        String cacheKey = assetKey + "#" + frameCount;
        if (spriteSheetBlackSilhouetteCache.containsKey(cacheKey)) {
            return Optional.ofNullable(spriteSheetBlackSilhouetteCache.get(cacheKey));
        }
        Optional<Image[]> framesOpt = getSpriteSheetFrames(assetKey, frameCount);
        if (framesOpt.isEmpty()) {
            spriteSheetBlackSilhouetteCache.put(cacheKey, null);
            return Optional.empty();
        }
        try {
            Image[] srcFrames = framesOpt.get();
            Image[] blackFrames = new Image[srcFrames.length];
            for (int i = 0; i < srcFrames.length; i++) {
                blackFrames[i] = buildBlackSilhouette(srcFrames[i]);
            }
            spriteSheetBlackSilhouetteCache.put(cacheKey, blackFrames);
            return Optional.of(blackFrames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预生成精灵表纯黑剪影帧失败: " + cacheKey, t);
            spriteSheetBlackSilhouetteCache.put(cacheKey, null);
            return Optional.empty();
        }
    }

    /**
     * 批量预加载 {@link AssetKeys} 中定义的全部 11 张背景与角色/怪物贴图；
     * 若资源存在则顺带调用 {@link #getHitFlashImage(String)} 预生成受击闪白帧。
     * 缺图或无头环境均静默跳过，绝不抛出异常。
     *
     * @return 本次预加载完成后成功载入的非空贴图数量
     */
    /**
     * 解析指定卡牌定义 ID 对应的 2:3 哥特塔罗进化卡面逻辑键名（{@code icons/card_<cardDefId>.png}）。
     */
    public static String resolveCardArtKey(int cardDefId) {
        return "icons/card_" + cardDefId + ".png";
    }

    /**
     * 按 {@code cardDefId} 优先懒加载并缓存专属进化塔罗卡面（{@code icons/card_<cardDefId>.png}）；
     * 找不到时自动回落至元素默认全幅卡面（{@code cards/card_*.png}）；仍缺失时返回 {@link Optional#empty()} 走矢量兜底。
     */
    public Optional<Image> getCardArtImage(int cardDefId, Element fallbackElement) {
        if (cardDefId > 0) {
            Optional<Image> specific = getImage(resolveCardArtKey(cardDefId));
            if (specific.isPresent()) {
                return specific;
            }
        }
        return getCardArtImage(fallbackElement);
    }

    /**
     * 按元素获取极繁塔罗卡面全幅立绘（热插拔槽位 {@code assets/cards/card_*.png}）。
     * 缺图时返回 {@link Optional#empty()}，渲染层自动回退至程序雕花拱框 + 图标。
     */
    public Optional<Image> getCardArtImage(Element element) {
        if (element == null) {
            return Optional.empty();
        }
        String key = switch (element) {
            case PURIFY_HEAT -> CARD_ART_HEAT;
            case SPORE_SLOW -> CARD_ART_SPORE;
            case SONIC_STUN -> CARD_ART_SONIC;
            case GALE_KNOCKBACK -> CARD_ART_GALE;
        };
        return getImage(key);
    }

    /**
     * 自动按正方形横排规则（{@code frameCount = max(1, round(width / height))}）切片并缓存 VFX 序列帧。
     * 缺图或失败时安全返回 {@link Optional#empty()}。
     */
    public Optional<Image[]> getAutoFlipbookFrames(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (autoFlipbookCache.containsKey(assetKey)) {
            return Optional.ofNullable(autoFlipbookCache.get(assetKey));
        }
        Optional<Image> sheetOpt = getImage(assetKey);
        if (sheetOpt.isEmpty()) {
            autoFlipbookCache.put(assetKey, null);
            return Optional.empty();
        }
        try {
            Image sheet = sheetOpt.get();
            int w = (int) sheet.getWidth();
            int h = (int) sheet.getHeight();
            if (w <= 0 || h <= 0) {
                autoFlipbookCache.put(assetKey, null);
                return Optional.empty();
            }
            int frameCount = Math.max(1, (int) Math.round((double) w / h));
            if (frameCount <= 0 || (w / frameCount) <= 0) {
                frameCount = 1;
            }
            Image rgbaSheet = convertOpaqueBlackBgToTransparent(sheet);
            Image[] frames = sliceHorizontalSheet(rgbaSheet, frameCount);
            autoFlipbookCache.put(assetKey, frames);
            return Optional.ofNullable(frames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "自动切分 VFX 序列帧失败: " + assetKey, t);
            autoFlipbookCache.put(assetKey, null);
            return Optional.empty();
        }
    }

    /**
     * 获取自动横排切帧序列对应的预烘焙“受击纯白剪影帧”数组（自动适配 2/3/4 帧精灵表）。
     * 缺图或无头环境失败时安全返回 {@link Optional#empty()}。
     */
    public Optional<Image[]> getAutoFlipbookHitFlashFrames(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (autoFlipbookHitFlashCache.containsKey(assetKey)) {
            return Optional.ofNullable(autoFlipbookHitFlashCache.get(assetKey));
        }
        Optional<Image[]> framesOpt = getAutoFlipbookFrames(assetKey);
        if (framesOpt.isEmpty() || framesOpt.get().length == 0) {
            autoFlipbookHitFlashCache.put(assetKey, null);
            return Optional.empty();
        }
        try {
            Image[] srcFrames = framesOpt.get();
            Image[] flashFrames = new Image[srcFrames.length];
            for (int i = 0; i < srcFrames.length; i++) {
                flashFrames[i] = buildWhiteSilhouette(srcFrames[i]);
            }
            autoFlipbookHitFlashCache.put(assetKey, flashFrames);
            return Optional.of(flashFrames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预生成自动精灵表受击闪白帧失败: " + assetKey, t);
            autoFlipbookHitFlashCache.put(assetKey, null);
            return Optional.empty();
        }
    }

    /**
     * 获取自动横排切帧序列对应的预烘焙“冷青残影剪影帧”数组（自动适配 2/3/4/6 帧精灵表）。
     * 缺图或无头环境失败时安全返回 {@link Optional#empty()}。
     */
    public Optional<Image[]> getAutoFlipbookCyanSilhouetteFrames(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (autoFlipbookCyanSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(autoFlipbookCyanSilhouetteCache.get(assetKey));
        }
        Optional<Image[]> framesOpt = getAutoFlipbookFrames(assetKey);
        if (framesOpt.isEmpty() || framesOpt.get().length == 0) {
            autoFlipbookCyanSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        try {
            Image[] srcFrames = framesOpt.get();
            Image[] cyanFrames = new Image[srcFrames.length];
            for (int i = 0; i < srcFrames.length; i++) {
                cyanFrames[i] = buildTintedSilhouette(srcFrames[i], 0.369, 0.918, 0.831, 0.88);
            }
            autoFlipbookCyanSilhouetteCache.put(assetKey, cyanFrames);
            return Optional.of(cyanFrames);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预生成自动精灵表冷青残影帧失败: " + assetKey, t);
            autoFlipbookCyanSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
    }

    /**
     * 对敌方能量护盾穹顶贴图执行中心柔和径向掏透：
     * 半径 {@code <= 40%} 近乎全透，{@code 40%..65%} 平滑淡入到 {@code 0.18}，
     * {@code 65%..80%} 恢复至 {@code 1.0}，保留外圈六边形晶格与底圈铭文并确保中心怪物本体 100% 清晰可见。
     */
    public static Image applyShieldCenterHollowing(Image source) {
        if (source == null) {
            return null;
        }
        int w = (int) source.getWidth();
        int h = (int) source.getHeight();
        if (w <= 0 || h <= 0) {
            return source;
        }
        PixelReader reader = source.getPixelReader();
        if (reader == null) {
            return source;
        }
        double cx = w * 0.5;
        double cy = h * 0.5;
        double maxR = 0.0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = reader.getArgb(x, y);
                if (((argb >>> 24) & 0xFF) >= 40) {
                    double d = Math.hypot(x - cx, y - cy);
                    if (d > maxR) {
                        maxR = d;
                    }
                }
            }
        }
        double domeR = Math.max(Math.min(w, h) * 0.42, maxR);
        WritableImage out = new WritableImage(w, h);
        PixelWriter writer = out.getPixelWriter();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = reader.getArgb(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a == 0) {
                    writer.setArgb(x, y, 0);
                    continue;
                }
                double normR = Math.hypot(x - cx, y - cy) / domeR;
                double factor;
                if (normR <= 0.40) {
                    factor = 0.02;
                } else if (normR < 0.65) {
                    double t = (normR - 0.40) / 0.25;
                    double smooth = t * t * (3.0 - 2.0 * t);
                    factor = 0.02 + 0.16 * smooth;
                } else if (normR < 0.80) {
                    double t = (normR - 0.65) / 0.15;
                    double smooth = t * t * (3.0 - 2.0 * t);
                    factor = 0.18 + 0.82 * smooth;
                } else {
                    factor = 1.0;
                }
                int na = Math.max(0, Math.min(255, (int) Math.round(a * factor)));
                writer.setArgb(x, y, (na << 24) | (argb & 0x00FFFFFF));
            }
        }
        return out;
    }

    /**
     * 若贴图四角均为不透明纯黑底（{@code opacity >= 0.95} 且 {@code max(R,G,B) <= 0.08}），
     * 在加载期一次性将其亮度映射为 Alpha（{@code a = max(R,G,B)}）并提亮 RGB 转为真实透明 RGBA，
     * 使纯黑底定制特效同样可在纯 {@code BlendMode.SRC_OVER} 下零黑框渲染；
     * 对已自带真实透明通道的 RGBA 素材直接 O(1) 原样返回。
     */
    public static Image convertOpaqueBlackBgToTransparent(Image source) {
        if (source == null) {
            return null;
        }
        int w = (int) source.getWidth();
        int h = (int) source.getHeight();
        if (w <= 0 || h <= 0) {
            return source;
        }
        PixelReader reader = source.getPixelReader();
        if (reader == null) {
            return source;
        }
        if (!isOpaqueBlackCorner(reader.getColor(0, 0))
                || !isOpaqueBlackCorner(reader.getColor(w - 1, 0))
                || !isOpaqueBlackCorner(reader.getColor(0, h - 1))
                || !isOpaqueBlackCorner(reader.getColor(w - 1, h - 1))) {
            return source;
        }
        WritableImage out = new WritableImage(w, h);
        PixelWriter writer = out.getPixelWriter();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Color c = reader.getColor(x, y);
                double r = c.getRed();
                double g = c.getGreen();
                double b = c.getBlue();
                double lum = Math.max(r, Math.max(g, b));
                if (lum <= 0.03) {
                    writer.setColor(x, y, Color.TRANSPARENT);
                } else {
                    double alpha = Math.min(1.0, Math.pow(lum, 0.85));
                    double inv = 1.0 / Math.max(0.18, lum);
                    writer.setColor(x, y, Color.color(
                            Math.min(1.0, r * inv),
                            Math.min(1.0, g * inv),
                            Math.min(1.0, b * inv),
                            alpha
                    ));
                }
            }
        }
        return out;
    }

    private static boolean isOpaqueBlackCorner(Color c) {
        return c.getOpacity() >= 0.95 && Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue())) <= 0.08;
    }

    /** 确保 4 张数学软衰减程序纹理已烘焙（无头安全，仅执行一次）。 */
    public void ensureProceduralVfxTextures() {
        if (proceduralTexturesBuilt) {
            return;
        }
        proceduralTexturesBuilt = true;
        try {
            this.softGlowOrb = bakeSoftGlowOrb(96);
            this.painterlyCloudPuff = bakePainterlyCloudPuff(128);
            this.crescentSlashTex = bakeCrescentSlashTex(128);
            this.cometStreakTex = bakeCometStreakTex(128, 48);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "预烘焙程序化软光 VFX 纹理失败", t);
        }
    }

    /** 96×96 径向高斯软衰减光斑纹理（真实透明 RGBA，供纯 SRC_OVER 软发光辉光核）。 */
    public Image getSoftGlowOrb() {
        ensureProceduralVfxTextures();
        return softGlowOrb;
    }

    /** 128×128 多层偏心低频有机烟雾/毒云笔触纹理。 */
    public Image getPainterlyCloudPuff() {
        ensureProceduralVfxTextures();
        return painterlyCloudPuff;
    }

    /** 128×128 羽化弯月剑气贴图（头部锋锐朝右，尾部自然渐隐）。 */
    public Image getCrescentSlashTex() {
        ensureProceduralVfxTextures();
        return crescentSlashTex;
    }

    /** 128×48 水平彗星拖尾笔触贴图（右端圆润亮核，左端渐隐拉丝尾焰）。 */
    public Image getCometStreakTex() {
        ensureProceduralVfxTextures();
        return cometStreakTex;
    }

    private static Image bakeSoftGlowOrb(int size) {
        WritableImage img = new WritableImage(size, size);
        PixelWriter w = img.getPixelWriter();
        double half = size * 0.5;
        for (int y = 0; y < size; y++) {
            double dy = (y + 0.5 - half) / half;
            for (int x = 0; x < size; x++) {
                double dx = (x + 0.5 - half) / half;
                double r2 = dx * dx + dy * dy;
                if (r2 >= 1.0) {
                    w.setColor(x, y, Color.TRANSPARENT);
                    continue;
                }
                double edge = 1.0 - r2;
                double glow = Math.exp(-r2 * 4.4) * edge * edge;
                double core = Math.exp(-r2 * 18.0);
                double alpha = Math.min(1.0, glow * 0.92 + core * 0.75);
                w.setColor(x, y, Color.color(1.0, 1.0, 1.0, alpha));
            }
        }
        return img;
    }

    private static Image bakePainterlyCloudPuff(int size) {
        WritableImage img = new WritableImage(size, size);
        PixelWriter w = img.getPixelWriter();
        double half = size * 0.5;
        // 6 团偏心高斯云瓣 + 低频三角噪波打造柔和有机云团笔触
        double[] bx = {0.0, -0.26, 0.28, -0.14, 0.16, 0.02};
        double[] by = {0.0, 0.08, 0.04, -0.22, -0.18, 0.24};
        double[] br = {0.52, 0.36, 0.34, 0.32, 0.30, 0.30};
        for (int y = 0; y < size; y++) {
            double ny = (y + 0.5 - half) / half;
            for (int x = 0; x < size; x++) {
                double nx = (x + 0.5 - half) / half;
                double radial2 = nx * nx + ny * ny;
                if (radial2 >= 1.0) {
                    w.setColor(x, y, Color.TRANSPARENT);
                    continue;
                }
                double density = 0.0;
                for (int i = 0; i < bx.length; i++) {
                    double dx = nx - bx[i];
                    double dy = ny - by[i];
                    double d2 = (dx * dx + dy * dy) / (br[i] * br[i]);
                    density += Math.exp(-d2 * 2.1);
                }
                double wave = 0.86 + 0.14 * Math.sin(nx * 9.3 + ny * 6.7) * Math.cos(nx * 5.1 - ny * 8.4);
                double edgeFade = Math.max(0.0, 1.0 - radial2);
                double alpha = Math.min(1.0, density * 0.34 * wave * edgeFade);
                if (alpha < 0.01) {
                    w.setColor(x, y, Color.TRANSPARENT);
                } else {
                    double shade = Math.min(1.0, 0.72 + density * 0.16);
                    w.setColor(x, y, Color.color(shade, shade, shade, alpha));
                }
            }
        }
        return img;
    }

    private static Image bakeCrescentSlashTex(int size) {
        WritableImage img = new WritableImage(size, size);
        PixelWriter w = img.getPixelWriter();
        double half = size * 0.5;
        for (int y = 0; y < size; y++) {
            double ny = (y + 0.5 - half) / half;
            for (int x = 0; x < size; x++) {
                double nx = (x + 0.5 - half) / half;
                // 弧中心略偏左，使月牙尖端锋利朝右 (+X)
                double rOuter = Math.hypot(nx + 0.14, ny * 0.92);
                double rInner = Math.hypot(nx + 0.42, ny * 0.86);
                if (nx < -0.50 || rOuter > 0.98) {
                    w.setColor(x, y, Color.TRANSPARENT);
                    continue;
                }
                double outerMask = smoothstep(0.98, 0.82, rOuter);
                double innerMask = smoothstep(0.56, 0.76, rInner);
                double forwardBias = smoothstep(-0.48, 0.35, nx);
                double alpha = outerMask * innerMask * (0.28 + 0.72 * forwardBias);
                if (alpha < 0.01) {
                    w.setColor(x, y, Color.TRANSPARENT);
                } else {
                    // 刃脊最亮，尾部自然羽化
                    double ridge = smoothstep(0.92, 0.78, rOuter) * smoothstep(0.64, 0.78, rInner);
                    double bright = Math.min(1.0, 0.72 + 0.28 * ridge);
                    w.setColor(x, y, Color.color(bright, bright, bright, Math.min(1.0, alpha * 1.15)));
                }
            }
        }
        return img;
    }

    private static Image bakeCometStreakTex(int width, int height) {
        WritableImage img = new WritableImage(width, height);
        PixelWriter w = img.getPixelWriter();
        double halfH = height * 0.5;
        for (int y = 0; y < height; y++) {
            double ny = (y + 0.5 - halfH) / halfH;
            for (int x = 0; x < width; x++) {
                double u = (x + 0.5) / width; // 0 = 尾端, 1 = 头部 (+X)
                double headX = 0.82;
                double halfThick;
                double longFade;
                if (u >= headX) {
                    double t = (u - headX) / (1.0 - headX);
                    halfThick = Math.sqrt(Math.max(0.0, 1.0 - t * t)) * 0.92;
                    longFade = 1.0 - t * 0.15;
                } else {
                    double t = u / headX;
                    halfThick = (0.14 + 0.78 * Math.pow(t, 0.65));
                    longFade = Math.pow(t, 1.65);
                }
                if (halfThick < 0.01 || Math.abs(ny) >= halfThick) {
                    w.setColor(x, y, Color.TRANSPARENT);
                    continue;
                }
                double nyNorm = ny / halfThick;
                double cross = Math.exp(-nyNorm * nyNorm * 3.1) * (1.0 - nyNorm * nyNorm);
                double headBoost = Math.exp(-((u - 0.80) * (u - 0.80)) * 28.0 - ny * ny * 5.0);
                double alpha = Math.min(1.0, cross * longFade * 0.95 + headBoost * 0.75);
                if (alpha < 0.01) {
                    w.setColor(x, y, Color.TRANSPARENT);
                } else {
                    double v = Math.min(1.0, 0.70 + headBoost * 0.35 + longFade * 0.15);
                    w.setColor(x, y, Color.color(v, v, v, alpha));
                }
            }
        }
        return img;
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    public int preloadAllKnownSprites() {
        return preloadAllKnownSpritesWithProgress(null);
    }

    /**
     * 分阶段线程安全预加载全部贴图与剪影，支持通过 {@code stageProgressCallback} 向启动加载页
     * 回传 {@code 0.0 -> 1.0} 真实进度里程碑（严禁在回调内直接触碰 FX UI 节点）。
     */
    public int preloadAllKnownSpritesWithProgress(BiConsumer<Double, String> stageProgressCallback) {
        ensureProceduralVfxTextures();
        int loaded = 0;
        int spriteTotal = KNOWN_SPRITE_KEYS.size();
        for (int i = 0; i < spriteTotal; i++) {
            String key = KNOWN_SPRITE_KEYS.get(i);
            Optional<Image> imageOpt = getImage(key);
            if (imageOpt.isPresent()) {
                loaded++;
                try {
                    getHitFlashImage(key);
                    getBlackSilhouetteImage(key);
                } catch (Throwable t) {
                    LOGGER.log(Level.FINE, "预生成黑白剪影帧失败，保留主贴图: " + key, t);
                }
            }
            if (stageProgressCallback != null) {
                stageProgressCallback.accept(0.25 * (i + 1) / Math.max(1, spriteTotal), "重构前哨信标与角色图集");
            }
        }
        int uiTotal = KNOWN_UI_AND_BG_KEYS.size();
        for (int i = 0; i < uiTotal; i++) {
            String key = KNOWN_UI_AND_BG_KEYS.get(i);
            if (getImage(key).isPresent()) {
                loaded++;
                if (KNOWN_DYNAMIC_SHEET_KEYS.contains(key)) {
                    try {
                        getAutoFlipbookFrames(key);
                        getAutoFlipbookHitFlashFrames(key);
                        getBlackSilhouetteImage(key);
                    } catch (Throwable t) {
                        LOGGER.log(Level.FINE, "预热动态动作精灵表切帧与剪影失败，保留原图: " + key, t);
                    }
                }
            }
            if (stageProgressCallback != null) {
                stageProgressCallback.accept(0.25 + 0.40 * (i + 1) / Math.max(1, uiTotal), "同步落灰原战区与异兽档案");
            }
        }
        for (int i = 0; i < KNOWN_CARD_ART_IDS.length; i++) {
            int cardDefId = KNOWN_CARD_ART_IDS[i];
            if (getImage(resolveCardArtKey(cardDefId)).isPresent()) {
                loaded++;
            }
            if (stageProgressCallback != null) {
                stageProgressCallback.accept(0.65 + 0.13 * (i + 1) / Math.max(1, KNOWN_CARD_ART_IDS.length), "重构前哨信标与塔罗阵列");
            }
        }
        int vfxTotal = KNOWN_VFX_FLIPBOOK_KEYS.size();
        for (int i = 0; i < vfxTotal; i++) {
            String key = KNOWN_VFX_FLIPBOOK_KEYS.get(i);
            if (getImage(key).isPresent()) {
                loaded++;
                getAutoFlipbookFrames(key);
            }
            if (stageProgressCallback != null) {
                stageProgressCallback.accept(0.78 + 0.16 * (i + 1) / Math.max(1, vfxTotal), "同步落灰原战区与异兽档案");
            }
        }
        int ultTotal = KNOWN_ULTIMATE_VFX_KEYS.size();
        for (int i = 0; i < ultTotal; i++) {
            String key = KNOWN_ULTIMATE_VFX_KEYS.get(i);
            if (getImage(key).isPresent()) {
                loaded++;
                if (key.endsWith("_sheet.png")) {
                    getSpriteSheetFrames(key, 8);
                }
            }
            if (stageProgressCallback != null) {
                stageProgressCallback.accept(0.94 + 0.05 * (i + 1) / Math.max(1, ultTotal), "共鸣灰纹音频频段");
            }
        }
        if (getImage(VfxFlipbookEngine.VFX_CARD_LAND_PULSE_SHEET).isPresent()) {
            loaded++;
            getSpriteSheetFrames(VfxFlipbookEngine.VFX_CARD_LAND_PULSE_SHEET, 6);
        }
        if (stageProgressCallback != null) {
            stageProgressCallback.accept(1.0, "地穹已就绪");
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
     * 获取某贴图的预生成“受击猩红剪影帧”（{@code #EF3848}，供前哨信标受击红闪零 ColorAdjust 绘制）。
     */
    public Optional<Image> getRedSilhouetteImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (redSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(redSilhouetteCache.get(assetKey));
        }
        Optional<Image> baseOpt = getImage(assetKey);
        if (baseOpt.isEmpty()) {
            redSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        Image red = buildTintedSilhouette(baseOpt.get(), 0.94, 0.22, 0.28, 0.92);
        redSilhouetteCache.put(assetKey, red);
        return Optional.of(red);
    }

    /** 获取自动切帧精灵表对应的预烘焙“受击猩红剪影帧”数组（零 ColorAdjust）。 */
    public Optional<Image[]> getAutoFlipbookRedSilhouetteFrames(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (autoFlipbookRedSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(autoFlipbookRedSilhouetteCache.get(assetKey));
        }
        Optional<Image[]> framesOpt = getAutoFlipbookFrames(assetKey);
        if (framesOpt.isEmpty() || framesOpt.get().length == 0) {
            autoFlipbookRedSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        Image[] src = framesOpt.get();
        Image[] out = new Image[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = buildTintedSilhouette(src[i], 0.94, 0.22, 0.28, 0.92);
        }
        autoFlipbookRedSilhouetteCache.put(assetKey, out);
        return Optional.of(out);
    }

    /**
     * 获取某贴图的预生成“深炭黑剪影帧”（{@code #1A242B}，供第 5 项小怪阵亡化烟消散零 ColorAdjust 绘制）。
     */
    public Optional<Image> getDarkCharcoalSilhouetteImage(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (charcoalSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(charcoalSilhouetteCache.get(assetKey));
        }
        Optional<Image> baseOpt = getImage(assetKey);
        if (baseOpt.isEmpty()) {
            charcoalSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        Image charcoal = buildTintedSilhouette(baseOpt.get(), 0.10, 0.14, 0.17, 0.96);
        charcoalSilhouetteCache.put(assetKey, charcoal);
        return Optional.of(charcoal);
    }

    /** 获取自动切帧精灵表对应的预烘焙“深炭黑剪影帧”数组（零 ColorAdjust）。 */
    public Optional<Image[]> getAutoFlipbookDarkCharcoalSilhouetteFrames(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return Optional.empty();
        }
        if (autoFlipbookCharcoalSilhouetteCache.containsKey(assetKey)) {
            return Optional.ofNullable(autoFlipbookCharcoalSilhouetteCache.get(assetKey));
        }
        Optional<Image[]> framesOpt = getAutoFlipbookFrames(assetKey);
        if (framesOpt.isEmpty() || framesOpt.get().length == 0) {
            autoFlipbookCharcoalSilhouetteCache.put(assetKey, null);
            return Optional.empty();
        }
        Image[] src = framesOpt.get();
        Image[] out = new Image[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = buildTintedSilhouette(src[i], 0.10, 0.14, 0.17, 0.96);
        }
        autoFlipbookCharcoalSilhouetteCache.put(assetKey, out);
        return Optional.of(out);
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

    /** 极性冲击帧纯黑剪影 ARGB 色值（{@code alpha > 20} 写入 {@code 0xFF080A0E}）。 */
    public static final int BLACK_SILHOUETTE_ARGB = 0xFF080A0E;
    private static final int BLACK_SILHOUETTE_ALPHA_THRESHOLD = 20;

    /**
     * 将源贴图转换为纯黑剪影：遍历像素，将 {@code alpha > 20} 写入 {@code 0xFF080A0E}，其余透明。
     */
    public static Image buildBlackSilhouette(Image source) {
        if (source == null) {
            return null;
        }
        int w = (int) source.getWidth();
        int h = (int) source.getHeight();
        if (w <= 0 || h <= 0) {
            return source;
        }
        PixelReader reader = source.getPixelReader();
        if (reader == null) {
            return source;
        }
        WritableImage out = new WritableImage(w, h);
        PixelWriter writer = out.getPixelWriter();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = reader.getArgb(x, y);
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha > BLACK_SILHOUETTE_ALPHA_THRESHOLD) {
                    writer.setArgb(x, y, BLACK_SILHOUETTE_ARGB);
                } else {
                    writer.setArgb(x, y, 0x00000000);
                }
            }
        }
        return out;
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
        blackSilhouetteCache.clear();
        cyanSilhouetteCache.clear();
        spriteSheetCache.clear();
        spriteSheetHitFlashCache.clear();
        spriteSheetBlackSilhouetteCache.clear();
        spriteSheetCyanSilhouetteCache.clear();
        autoFlipbookCache.clear();
        autoFlipbookHitFlashCache.clear();
    }
}
