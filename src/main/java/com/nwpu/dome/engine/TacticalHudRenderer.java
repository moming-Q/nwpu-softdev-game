package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import com.nwpu.dome.ui.UiKit;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.List;
import java.util.Optional;

/**
 * 《地穹之上》v0.5 独立游戏化战术 HUD 渲染器：
 * <ul>
 *     <li>暗黑曜石 {@code #0A0E12} + 暗铜金线 {@code #C8A96E} + 旧羊皮骨白 {@code #ECE6D8} + 衬线典籍排版；</li>
 *     <li>顶部去 4 盒对称青框化：左上器物化信标血槽 + 6px 炼金灰纹管 + 蓝尘菱晶（对齐 355,36）；右上无框衬线波次与积分；</li>
 *     <li>顶中魂系巨幅 Boss 血条（「沙渊霸主 · 潮 喉」+ 70%/35% 刻痕 + 护盾细条 + 蓄力警告条）；</li>
 *     <li>彻底移除切脚全宽调试横条，改为左下紧凑暗金菱形技能徽章；</li>
 *     <li>底部 90×128 极繁塔罗竖卡（支持自动热插拔 {@code assets/cards/card_*.png} 与 {@code card_frame_ornate.png}，
 *         轻微扇形起伏、悬停抬升微倾、罗马数字阶徽与雕花金拱框）。</li>
 * </ul>
 */
public final class TacticalHudRenderer {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    // ===== 严格对齐 BattleCanvasView 鼠标命中区的公共坐标常量（压紧托盘露出清晰战斗路面） =====
    public static final int MAX_HAND_SLOTS = 6;
    public static final double CARD_START_X = 345.0;
    public static final double CARD_Y = 588.0;
    public static final double CARD_WIDTH = 90.0;
    public static final double CARD_HEIGHT = 122.0;
    public static final double CARD_GAP = 10.0;

    public static final double DRAW_BTN_X = 18.0;
    public static final double DRAW_BTN_Y = 594.0;
    public static final double DRAW_BTN_W = 146.0;
    public static final double DRAW_BTN_H = 52.0;

    public static final double SUPP_BTN_X = 172.0;
    public static final double SUPP_BTN_Y = 594.0;
    public static final double SUPP_BTN_W = 146.0;
    public static final double SUPP_BTN_H = 52.0;

    public static final double ULT_BTN_X = 18.0;
    public static final double ULT_BTN_Y = 652.0;
    public static final double ULT_BTN_W = 300.0;
    public static final double ULT_BTN_H = 54.0;

    public static final double SONIC_BTN_X = 962.0;
    public static final double SONIC_BTN_Y = 594.0;
    public static final double SONIC_BTN_W = 300.0;
    public static final double SONIC_BTN_H = 52.0;

    public static final double ASH_CARD_X = 962.0;
    public static final double ASH_CARD_Y = 652.0;
    public static final double ASH_CARD_W = 300.0;
    public static final double ASH_CARD_H = 54.0;

    /** 右上可点击 [H] 指南徽标命中区域（试玩模式下隐藏 F3 后自动右对齐至 1190..1252）。 */
    public static final double GUIDE_BTN_X = 1146.0;
    public static final double GUIDE_BTN_PLAYTEST_X = 1190.0;
    public static final double GUIDE_BTN_Y = 38.0;
    public static final double GUIDE_BTN_W = 62.0;
    public static final double GUIDE_BTN_H = 20.0;

    /** 2→3 级二选一分支进化弹窗共享几何坐标（含 strict 2:3 专属 3 级塔罗卡面缩略图）。 */
    public static final double BRANCH_MODAL_W = 684.0;
    public static final double BRANCH_MODAL_H = 312.0;
    public static final double BRANCH_MODAL_X = (LOGICAL_WIDTH - BRANCH_MODAL_W) * 0.5;
    public static final double BRANCH_MODAL_Y = 192.0;
    public static final double BRANCH_OPT_W = 310.0;
    public static final double BRANCH_OPT_H = 216.0;
    public static final double BRANCH_OPT_GAP = 24.0;
    public static final double BRANCH_OPT0_X = BRANCH_MODAL_X + 20.0;
    public static final double BRANCH_OPT1_X = BRANCH_OPT0_X + BRANCH_OPT_W + BRANCH_OPT_GAP;
    public static final double BRANCH_OPT_Y = BRANCH_MODAL_Y + 76.0;
    /** 分支弹窗内 3 级专属卡面缩略图尺寸（104×156，严格 2:3 零拉伸）。 */
    public static final double BRANCH_ART_W = 104.0;
    public static final double BRANCH_ART_H = 156.0;

    // 蓝尘徽标中心严格对齐 GameJuiceManager.HUD_DUST_TARGET_X/Y (320, 36)，与 Boss 魂系血条留出充裕间距
    private static final double DUST_CENTER_X = GameJuiceManager.HUD_DUST_TARGET_X;
    private static final double DUST_CENTER_Y = GameJuiceManager.HUD_DUST_TARGET_Y;

    // ===== 暗黑曜石典籍色板（零每帧分配） =====
    private static final Color OBSIDIAN_BG = Color.rgb(10, 14, 18, 0.88);
    private static final Color OBSIDIAN_DEEP = Color.rgb(7, 10, 14, 0.94);
    private static final Color OBSIDIAN_HOVER = Color.rgb(24, 28, 32, 0.94);
    private static final Color OBSIDIAN_DISABLED = Color.rgb(10, 13, 17, 0.68);
    private static final Color GOLD_BRASS = Color.web("#C8A96E");
    private static final Color GOLD_BRIGHT = Color.web("#E2C285");
    private static final Color GOLD_DIM = Color.rgb(200, 169, 110, 0.32);
    private static final Color GOLD_FAINT = Color.rgb(200, 169, 110, 0.16);
    private static final Color BONE_TEXT = Color.web("#ECE6D8");
    private static final Color STONE_MUTED = Color.web("#929BA3");
    private static final Color STONE_DIM = Color.rgb(146, 155, 163, 0.48);

    private static final Color ACCENT_TEAL = Color.web("#52D6B8");
    private static final Color ACCENT_AMBER = Color.web("#E89B4C");
    private static final Color ACCENT_SKY = Color.web("#86CBE8");
    private static final Color ACCENT_HP = Color.web("#3DD69C");
    private static final Color ACCENT_CRIMSON = Color.web("#E5324B");
    private static final Color ACCENT_CRIMSON_DARK = Color.web("#7B1726");
    private static final Color ACCENT_CRITICAL = Color.web("#F08A4B");

    private static final Color TEXT_STROKE_INK = Color.rgb(6, 9, 12, 0.96);
    private static final Color TRACK_BG = Color.rgb(6, 9, 13, 0.82);
    private static final Color BADGE_BG = Color.rgb(10, 14, 18, 0.82);
    private static final Color KEYCAP_BG = Color.rgb(8, 11, 15, 0.90);
    private static final Color COOLDOWN_OVERLAY = Color.rgb(6, 8, 12, 0.66);
    private static final Color FREEZE_SCRIM = Color.rgb(6, 12, 18, 0.42);
    private static final Color CURSOR_RING_BG = Color.rgb(10, 14, 18, 0.78);
    private static final Color PURE_WHITE_SOFT = Color.rgb(255, 250, 240, 0.22);
    private static final Color EMBER_WHITE = Color.rgb(255, 248, 224, 0.96);
    private static final Color SHEEN_GOLD_OUTER = Color.rgb(236, 202, 132, 0.26);
    private static final Color SHEEN_GOLD_CORE = Color.rgb(255, 246, 214, 0.56);
    private static final Color DRAG_SHADOW_COLOR = Color.rgb(4, 7, 11, 0.52);
    private static final Color ENCHANT_HALO_GOLD = Color.rgb(248, 214, 130, 0.52);
    private static final Color TAROT_RIBBON_FALLBACK_BG = Color.rgb(8, 11, 15, 0.90);
    private static final Color TAROT_ART_RIBBON_BG = Color.rgb(6, 9, 13, 0.80);
    private static final Color ROMAN_SEAL_L3_BG = Color.rgb(120, 82, 16, 0.96);
    private static final Color ROMAN_SEAL_STD_BG = Color.rgb(14, 18, 22, 0.92);

    // 卡牌三档品质：普通 / 精英 / 传说（由配置 rarity 1..3 映射，三档独立入场/常驻特效）
    private static final Color QUALITY_NORMAL = Color.web("#B8C0CC");
    private static final Color QUALITY_ELITE = Color.web("#72D7FF");
    private static final Color QUALITY_LEGENDARY = Color.web("#FFCB62");
    private static final Color QUALITY_LEGENDARY_CORE = Color.web("#FF7A59");

    private static final Color WASH_HEAT = Color.rgb(232, 155, 76, 0.22);
    private static final Color WASH_SPORE = Color.rgb(82, 214, 184, 0.20);
    private static final Color WASH_SONIC = Color.rgb(134, 203, 232, 0.20);
    private static final Color WASH_GALE = Color.rgb(226, 194, 133, 0.22);
    private static final Color MOSS_CORNER_GREEN = Color.rgb(34, 128, 86, 0.30);
    private static final Color MOSS_CORNER_RIM = Color.rgb(82, 214, 148, 0.50);

    private static final LinearGradient TAROT_BG_GRADIENT = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(26, 28, 32, 0.98)),
            new Stop(0.55, Color.rgb(14, 17, 22, 0.98)),
            new Stop(1.0, Color.rgb(9, 12, 16, 0.99))
    );
    private static final LinearGradient BOSS_BAR_GRADIENT = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, ACCENT_CRIMSON_DARK),
            new Stop(0.55, ACCENT_CRIMSON),
            new Stop(1.0, Color.web("#FF6B6B"))
    );
    private static final LinearGradient HAND_SCRIM_GRADIENT = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(10, 14, 18, 0.0)),
            new Stop(0.45, Color.rgb(10, 14, 18, 0.56)),
            new Stop(1.0, Color.rgb(7, 10, 14, 0.88))
    );
    private static final LinearGradient BATTLE_VIG_TOP = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(6, 9, 13, 0.42)),
            new Stop(1.0, Color.rgb(6, 9, 13, 0.0))
    );
    private static final LinearGradient BATTLE_VIG_BOTTOM = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(6, 9, 13, 0.0)),
            new Stop(1.0, Color.rgb(6, 9, 13, 0.50))
    );
    private static final LinearGradient BATTLE_VIG_LEFT = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(6, 9, 13, 0.34)),
            new Stop(1.0, Color.rgb(6, 9, 13, 0.0))
    );
    private static final LinearGradient BATTLE_VIG_RIGHT = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(6, 9, 13, 0.0)),
            new Stop(1.0, Color.rgb(6, 9, 13, 0.34))
    );
    private static final LinearGradient VIGNETTE_SLOW = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(20, 96, 118, 0.28)),
            new Stop(1.0, Color.rgb(20, 96, 118, 0.0))
    );
    private static final LinearGradient VIGNETTE_SLOW_BOT = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(20, 96, 118, 0.0)),
            new Stop(1.0, Color.rgb(20, 96, 118, 0.28))
    );

    private static final double[] DRAG_SLOT_DASH = {5.0, 4.0};
    private static final double[] MERGE_RING_DASH = {5.0, 4.0};

    // 预缓存衬线典籍与紧凑数据字体
    private static final Font FONT_SERIF_BOSS = Font.font("STSong", FontWeight.BOLD, 16.0);
    private static final Font FONT_SERIF_HUD = Font.font("STSong", FontWeight.BOLD, 14.0);
    private static final Font FONT_SERIF_CARD = Font.font("STSong", FontWeight.BOLD, 11.5);
    private static final Font FONT_SERIF_ROMAN = Font.font("Georgia", FontWeight.BOLD, 12.0);
    private static final Font FONT_BODY = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.0);
    private static final Font FONT_SMALL = Font.font("Microsoft YaHei UI", 10.5);
    private static final Font FONT_MICRO = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 9.5);
    private static final Font FONT_NUMERIC_LG = Font.font("Georgia", FontWeight.BOLD, 21.0);
    private static final Font FONT_NUMERIC_MD = Font.font("Georgia", FontWeight.BOLD, 16.0);
    private static final Font FONT_KEYCAP = Font.font("Consolas", FontWeight.BOLD, 10.5);
    private static final Font FONT_CARD_NAME_10 = Font.font("STSong", FontWeight.BOLD, 10.5);
    private static final Font FONT_CARD_NAME_95 = Font.font("STSong", FontWeight.BOLD, 9.5);
    private static final Font FONT_BTN_TITLE = Font.font("STSong", FontWeight.BOLD, 13.5);
    private static final Font FONT_WATERMARK = Font.font("Georgia", FontWeight.BOLD, 18.0);
    private static final Font FONT_SLOW_PILL = Font.font("Georgia", FontWeight.BOLD, 12.0);
    private static final Font FONT_CARD_QUALITY = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 8.0);

    private static final String[] ROMAN_TIERS = {"I", "II", "III", "IV"};

    private final AssetManager assetManager;
    private final int ashResonanceThreshold;
    private final int ashCriticalThreshold;
    private int ultimatePointsRequired;
    private int ultimateDustCost;
    private double hudAlphaScale = 1.0;
    private boolean playtestMode = false;
    private boolean tutorialMode = false;
    private double emergencySupplyCooldownRemaining = 0.0;
    private double emergencySupplyMaxCooldown = 18.0;
    private double ultimateCooldownRemaining = 0.0;
    private double autoSupplyProgress01 = 0.0;
    private boolean autoSupplyPaused = false;
    private java.util.Map<Integer, Long> slotInstanceIds = java.util.Map.of();
    private java.util.Set<Long> hiddenInFlightInstanceIds = java.util.Set.of();

    public void syncStrategyHudState(double emergencySupplyCd, double ultimateCd,
                                     double autoSupplyProgress01, boolean autoSupplyPaused,
                                     java.util.Map<Integer, Long> slotInstanceIds,
                                     java.util.Set<Long> hiddenInFlightInstanceIds) {
        syncStrategyHudState(emergencySupplyCd, 18.0, ultimateCd, autoSupplyProgress01,
                autoSupplyPaused, slotInstanceIds, hiddenInFlightInstanceIds);
    }

    public void syncStrategyHudState(double emergencySupplyCd, double emergencySupplyMaxCd,
                                     double ultimateCd, double autoSupplyProgress01,
                                     boolean autoSupplyPaused,
                                     java.util.Map<Integer, Long> slotInstanceIds,
                                     java.util.Set<Long> hiddenInFlightInstanceIds) {
        this.emergencySupplyCooldownRemaining = Math.max(0.0, emergencySupplyCd);
        this.emergencySupplyMaxCooldown = Math.max(1.0, emergencySupplyMaxCd);
        this.ultimateCooldownRemaining = Math.max(0.0, ultimateCd);
        this.autoSupplyProgress01 = clamp01(autoSupplyProgress01);
        this.autoSupplyPaused = autoSupplyPaused;
        this.slotInstanceIds = slotInstanceIds == null ? java.util.Map.of() : slotInstanceIds;
        this.hiddenInFlightInstanceIds = hiddenInFlightInstanceIds == null ? java.util.Set.of() : hiddenInFlightInstanceIds;
    }

    /** 绘制飞行中卡牌的背面或翻转后的正面塔罗卡（纯 SRC_OVER）。 */
    public void renderFlyingCardVisual(GraphicsContext g, CardView card, boolean showBack,
                                       double cx, double cy, double scaleX, double scaleY, double rotDeg) {
        if (g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(cx, cy);
        if (Math.abs(rotDeg) > 0.01) {
            g.rotate(rotDeg);
        }
        g.scale(Math.max(0.05, Math.abs(scaleX)), Math.max(0.05, Math.abs(scaleY)));
        double halfW = CARD_WIDTH * 0.5;
        double halfH = CARD_HEIGHT * 0.5;
        if (showBack) {
            Optional<Image> backOpt = assetManager != null
                    ? assetManager.getImage(AssetManager.UI_CARD_BACK_DOME)
                    : Optional.empty();
            if (backOpt.isPresent()) {
                g.drawImage(backOpt.get(), -halfW, -halfH, CARD_WIDTH, CARD_HEIGHT);
            } else {
                g.setFill(TAROT_BG_GRADIENT);
                g.fillRoundRect(-halfW, -halfH, CARD_WIDTH, CARD_HEIGHT, 6.0, 6.0);
                g.setStroke(GOLD_BRASS);
                g.setLineWidth(1.6);
                g.strokeRoundRect(-halfW, -halfH, CARD_WIDTH, CARD_HEIGHT, 6.0, 6.0);
                g.strokeOval(-16.0, -16.0, 32.0, 32.0);
            }
        } else if (card != null) {
            drawTarotCardBody(g, card, -1, false, 0.0, true, false, false, 1.0, 0.0);
        }
        g.restore();
    }

    public TacticalHudRenderer(AssetManager assetManager,
                               int ashResonanceThreshold,
                               int ashCriticalThreshold,
                               int ultimatePointsRequired,
                               int ultimateDustCost) {
        this.assetManager = assetManager;
        this.ashResonanceThreshold = ashResonanceThreshold;
        this.ashCriticalThreshold = ashCriticalThreshold;
        this.ultimatePointsRequired = Math.max(1, ultimatePointsRequired);
        this.ultimateDustCost = Math.max(0, ultimateDustCost);
    }

    public void setUltimateRequirements(int pointsRequired, int dustCost) {
        this.ultimatePointsRequired = Math.max(1, pointsRequired);
        this.ultimateDustCost = Math.max(0, dustCost);
    }

    /** 设置整套战斗 HUD 压暗缩放系数（冲击帧/Boss 处决时压至 0.20~0.25，平时为 1.0）。 */
    public void setHudAlphaScale(double scale) {
        this.hudAlphaScale = Double.isFinite(scale) ? clamp01(scale) : 1.0;
    }

    public double getHudAlphaScale() {
        return hudAlphaScale;
    }

    /** 切换外部试玩模式：隐藏右上角 [F3] 徽标并将 [H]指南 整齐靠右对齐。 */
    public void setPlaytestMode(boolean playtestMode) {
        this.playtestMode = playtestMode;
    }

    public boolean isPlaytestMode() {
        return playtestMode;
    }

    /** 切换 0-0 演练模式顶栏标题展示（避免右上角误显示 1-1 波次）。 */
    public void setTutorialMode(boolean tutorialMode) {
        this.tutorialMode = tutorialMode;
    }

    public boolean isTutorialMode() {
        return tutorialMode;
    }

    public boolean isF3BadgeVisible() {
        return !playtestMode;
    }

    public double resolveGuideButtonX() {
        return playtestMode ? GUIDE_BTN_PLAYTEST_X : GUIDE_BTN_X;
    }

    // ==================== 1. 去 4 盒化顶部器物 HUD ====================

    public void renderTopFloatingHud(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     boolean hudVisible,
                                     double dustScale,
                                     double elapsedSeconds) {
        renderTopFloatingHud(g, world, isReplaying, hudVisible, dustScale, false, 0.0, elapsedSeconds);
    }

    public void renderTopFloatingHud(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     boolean hudVisible,
                                     double dustScale,
                                     boolean beaconShieldReady,
                                     double beaconShieldCooldown,
                                     double elapsedSeconds) {
        renderTopFloatingHud(g, world, isReplaying, hudVisible, dustScale,
                beaconShieldReady, beaconShieldCooldown, elapsedSeconds, -1.0);
    }

    /**
     * 带波次倒计时的顶部 HUD：非无尽战役在右上波次后追加“下一波 Xs”，倒计时归零由 {@code WaveSpawner} 自动开启下一波。
     */
    public void renderTopFloatingHud(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     boolean hudVisible,
                                     double dustScale,
                                     boolean beaconShieldReady,
                                     double beaconShieldCooldown,
                                     double elapsedSeconds,
                                     double nextWaveCountdownSeconds) {
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);

        // ---- 左上紧凑器物组：前哨信标 + 生命条 + 蓝尘读数（灰纹已迁至右下归位） ----
        int hp = Math.max(0, world.beaconHp());
        int maxHp = Math.max(1, world.beaconMaxHp());
        double hpRatio = clamp01((double) hp / maxHp);
        boolean inv = world.isBeaconInvincible();
        Color hpCol = inv ? UiKit.GOLD
                : (hpRatio > 0.55 ? UiKit.HP : (hpRatio > 0.28 ? UiKit.AMBER : UiKit.RED));

        UiKit.panel(g, 16.0, 14.0, 256.0, 44.0, inv ? UiKit.GOLD : UiKit.LINE, inv);

        // 第一行：信标标签 + 盾微标 + 数值（统一 1px 轻投影，彻底去除粗黑描边）
        g.setTextAlign(TextAlignment.LEFT);
        UiKit.text(g, inv ? "信标 · 无敌" : "前哨信标", 26.0, 31.0, FONT_SERIF_HUD, inv ? UiKit.GOLD : UiKit.BONE);

        if (beaconShieldReady) {
            drawCompactTag(g, 96.0, 18.0, 34.0, 15.0, BADGE_BG, UiKit.CYAN, "盾✓", UiKit.CYAN);
        } else if (beaconShieldCooldown > 0.05) {
            drawCompactTag(g, 96.0, 18.0, 36.0, 15.0, BADGE_BG, UiKit.MUTED,
                    formatOneDecimal(beaconShieldCooldown, "", "s"), UiKit.LINE);
        }

        g.setTextAlign(TextAlignment.RIGHT);
        UiKit.text(g, hp + " / " + maxHp, 262.0, 31.0, FONT_SMALL, hpCol);

        // 信标血槽（纯 UiKit.HP 风格，已移除旧灰纹第二条）
        double barX = 26.0;
        double barW = 236.0;
        g.setFill(TRACK_BG);
        g.fillRect(barX, 38.0, barW, 9.0);
        if (hpRatio > 0.0) {
            g.setFill(hpCol);
            g.fillRect(barX, 38.0, Math.max(4.0, barW * hpRatio), 9.0);
            g.setFill(PURE_WHITE_SOFT);
            g.fillRect(barX, 38.5, Math.max(0.0, barW * hpRatio - 1.0), 2.4);
        }
        g.setStroke(UiKit.LINE);
        g.setLineWidth(0.9);
        g.strokeRect(barX, 38.0, barW, 9.0);

        // 蓝尘菱晶数值（精确中心 320,36 承接飞球）
        g.save();
        g.translate(DUST_CENTER_X, DUST_CENTER_Y);
        g.scale(dustScale, dustScale);
        g.translate(-DUST_CENTER_X, -DUST_CENTER_Y);
        Color dustCol = dustScale > 1.04 ? UiKit.GOLD : UiKit.CYAN;
        drawTinyDiamond(g, 294.0, DUST_CENTER_Y, 7.5, dustCol);
        drawTinyDiamond(g, 294.0, DUST_CENTER_Y, 3.5, UiKit.CREAM);
        g.setTextAlign(TextAlignment.LEFT);
        UiKit.text(g, "蓝尘", 308.0, 27.0, FONT_MICRO, UiKit.MUTED);
        UiKit.text(g, String.valueOf(world.blueDust()), 308.0, 47.0, FONT_NUMERIC_MD, dustCol);
        g.restore();

        // ---- 右上统一基线：关卡 + 波次 + SCORE + [H]指南（主字 BONE，次字 MUTED） ----
        g.setTextAlign(TextAlignment.RIGHT);
        String topRightTitle = tutorialMode
                ? "0-0 前哨战术演练  ·  教学模式"
                : (world.isEndlessMode()
                ? ("无尽深渊  ·  第 " + world.currentWave() + " 波")
                : (world.getLevelName() + "  ·  第 " + world.currentWave() + "/" + world.totalWaves() + " 波"));
        if (!tutorialMode && !world.isEndlessMode() && nextWaveCountdownSeconds >= 0.0) {
            int ceiled = Math.max(0, (int) Math.ceil(nextWaveCountdownSeconds - 1e-6));
            topRightTitle += "  ·  下一波 " + ceiled + "s";
        }
        UiKit.text(g, topRightTitle, 1252.0, 29.0, FONT_SERIF_HUD, UiKit.BONE);

        double guideBtnX = resolveGuideButtonX();
        double scoreRightX = playtestMode ? 1178.0 : 1134.0;
        double modeRightX = playtestMode ? 1116.0 : 1072.0;
        UiKit.text(g, String.valueOf(Math.max(0, world.getScore())), scoreRightX, 53.0, FONT_NUMERIC_LG, UiKit.GOLD);
        UiKit.text(g, resolveModeLabel(world.mode(), isReplaying) + "  ·  SCORE", modeRightX, 50.0, FONT_MICRO, UiKit.MUTED);

        drawCompactTag(g, guideBtnX, GUIDE_BTN_Y, GUIDE_BTN_W, GUIDE_BTN_H,
                BADGE_BG, UiKit.GOLD, "[H]指南", GOLD_DIM);
        if (!playtestMode) {
            drawCompactTag(g, 1216.0, GUIDE_BTN_Y, 36.0, GUIDE_BTN_H,
                    BADGE_BG, hudVisible ? UiKit.CYAN : STONE_DIM, "F3",
                    hudVisible ? UiKit.CYAN : GOLD_FAINT);
        }

        g.restore();
    }

    // ==================== 1.5 魂系顶部巨幅 Boss 血条 ====================

    public void renderBossSoulBar(GraphicsContext g,
                                  EnemyView boss,
                                  boolean bossCharging,
                                  double chargeProgress,
                                  double elapsedSeconds) {
        if (g == null || boss == null || boss.hp() <= 0) {
            return;
        }
        double bw = 480.0;
        double bh = 14.0;
        double bx = (LOGICAL_WIDTH - bw) * 0.5;
        double by = 34.0;
        double ratio = clamp01((double) boss.hp() / Math.max(1, boss.maxHp()));

        g.save();
        g.setGlobalAlpha(hudAlphaScale);
        // 衬线霸主尊号
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SERIF_BOSS);
        drawOutlinedText(g, "沙 渊 霸 主  ·  潮  喉", LOGICAL_WIDTH * 0.5, by - 9.0, BONE_TEXT, 3.0);

        // 双层暗铜金细框 + 深黑底槽
        g.setFill(OBSIDIAN_DEEP);
        g.fillRect(bx - 3.0, by - 3.0, bw + 6.0, bh + 6.0);
        if (ratio > 0.0) {
            g.setFill(BOSS_BAR_GRADIENT);
            g.fillRect(bx, by, bw * ratio, bh);
            g.setFill(PURE_WHITE_SOFT);
            g.fillRect(bx, by + 1.0, bw * ratio, 3.0);
        }
        // 70% 与 35% 阶段刻痕
        g.setStroke(GOLD_BRIGHT);
        g.setLineWidth(1.5);
        double p2x = bx + bw * 0.70;
        double p3x = bx + bw * 0.35;
        g.strokeLine(p2x, by - 2.0, p2x, by + bh + 2.0);
        g.strokeLine(p3x, by - 2.0, p3x, by + bh + 2.0);

        g.setStroke(GOLD_BRASS);
        g.setLineWidth(1.4);
        g.strokeRect(bx - 1.0, by - 1.0, bw + 2.0, bh + 2.0);
        g.setStroke(GOLD_DIM);
        g.setLineWidth(0.9);
        g.strokeRect(bx - 4.0, by - 4.0, bw + 8.0, bh + 8.0);
        drawTinyDiamond(g, bx - 9.0, by + bh * 0.5, 4.5, GOLD_BRIGHT);
        drawTinyDiamond(g, bx + bw + 9.0, by + bh * 0.5, 4.5, GOLD_BRIGHT);

        // 三阶段冷青护盾细条
        double nextY = by + bh + 6.0;
        if (boss.shielded() && boss.shieldHp() > 0) {
            double sr = clamp01((double) boss.shieldHp() / 260.0);
            g.setFill(TRACK_BG);
            g.fillRect(bx, nextY, bw, 5.0);
            g.setFill(ACCENT_TEAL);
            g.fillRect(bx, nextY, bw * sr, 5.0);
            g.setStroke(GOLD_DIM);
            g.setLineWidth(0.7);
            g.strokeRect(bx, nextY, bw, 5.0);
            nextY += 9.0;
        }

        // 蓄力打断提示挂在 Boss 头顶（带 Y 轴防撞顶钳位 y >= 108，不撞顶部血条）
        if (bossCharging) {
            double bossTopY = SpriteRenderer.BOSS_FOOT_Y - SpriteRenderer.BOSS_DRAW_SIZE * 0.62;
            double promptY = Math.max(108.0, bossTopY - 72.0);
            double promptCx = Math.max(120.0, Math.min(LOGICAL_WIDTH - 120.0, boss.x()));
            UiKit.interruptPrompt(g, promptCx, promptY, clamp01(chargeProgress), FONT_SERIF_HUD, FONT_KEYCAP);
        }
        g.restore();
    }

    // ==================== 2. 极繁 90×128 塔罗竖卡（支持自动热插拔） ====================

    public void renderHandTray(GraphicsContext g,
                               BattleWorld world,
                               GameJuiceManager juiceManager,
                               int draggingSlotIndex,
                               boolean isReplaying,
                               double elapsedSeconds) {
        renderHandTray(g, world, juiceManager, draggingSlotIndex, -1, isReplaying, elapsedSeconds);
    }

    public void renderHandTray(GraphicsContext g,
                               BattleWorld world,
                               GameJuiceManager juiceManager,
                               int draggingSlotIndex,
                               int selectedSlotIndex,
                               boolean isReplaying,
                               double elapsedSeconds) {
        if (g == null || world == null) {
            return;
        }
        List<CardView> hand = world.handCards();
        g.save();
        g.setGlobalAlpha(hudAlphaScale);

        // 独立 20px 信息条（y=562..582），选中/悬停微抬绝不遮挡牌序、费用与上方路面
        g.setFill(UiKit.alpha(UiKit.INK, 0.78));
        g.fillRect(345.0, 562.0, 590.0, 20.0);
        g.setStroke(GOLD_DIM);
        g.setLineWidth(1.0);
        g.strokeLine(345.0, 583.0, 935.0, 583.0);
        g.setTextAlign(TextAlignment.LEFT);
        UiKit.text(g, "牌序 " + hand.size() + "/" + MAX_HAND_SLOTS, 349.0, 576.0, FONT_SMALL, UiKit.MUTED);

        // 共鸣晶点（显示层严格封顶 ultimatePointsRequired）
        int pts = Math.max(0, world.ultimatePoints());
        int displayPts = Math.min(pts, ultimatePointsRequired);
        int pipTotal = Math.min(8, ultimatePointsRequired);
        double pipStartX = 432.0;
        for (int i = 0; i < pipTotal; i++) {
            drawTinyDiamond(g, pipStartX + i * 12.0, 572.0, 3.8,
                    i < displayPts ? UiKit.GOLD : STONE_DIM);
        }
        if (pts >= ultimatePointsRequired) {
            UiKit.text(g, "共鸣就绪", pipStartX + pipTotal * 12.0 + 4.0, 576.0, FONT_MICRO, UiKit.CYAN);
        }

        // 7s 自动补给纤细进度条（紧贴牌序条底缘）
        double supplyBarX = 345.0;
        double supplyBarY = 582.0;
        double supplyBarW = 590.0;
        g.setFill(TRACK_BG);
        g.fillRect(supplyBarX, supplyBarY, supplyBarW, 2.5);
        g.setFill(autoSupplyPaused ? STONE_DIM : ACCENT_TEAL);
        g.fillRect(supplyBarX, supplyBarY, supplyBarW * autoSupplyProgress01, 2.5);

        g.setTextAlign(TextAlignment.RIGHT);
        int dust = world.blueDust();
        int nextCost = world.nextDrawCost();
        UiKit.text(g, (autoSupplyPaused ? "补给暂停" : "自动补给中") + "  ·  [Q] " + nextCost + " 尘  ·  [F] 合成",
                931.0, 576.0, FONT_SMALL,
                dust >= nextCost && hand.size() < MAX_HAND_SLOTS ? UiKit.GOLD : UiKit.MUTED);

        // 第一遍：空槽统一阿拉伯数字 1–6（UiKit.emptySlot，彻底避免与卡牌等级 I/II 混淆）
        for (int slot = 0; slot < MAX_HAND_SLOTS; slot++) {
            double x = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
            CardView card = findCardBySlot(hand, slot);
            Long instId = slotInstanceIds.get(slot);
            boolean hiddenInFlight = instId != null && hiddenInFlightInstanceIds.contains(instId);
            if (card == null || hiddenInFlight) {
                g.setFill(UiKit.alpha(UiKit.INK, 0.56));
                g.fillRect(x, CARD_Y + 4.0, CARD_WIDTH, CARD_HEIGHT - 4.0);
                UiKit.emptySlot(g, x, CARD_Y + 4.0, CARD_WIDTH, CARD_HEIGHT - 4.0, slot + 1, FONT_SMALL);
            } else if (slot == draggingSlotIndex) {
                g.setStroke(UiKit.GOLD);
                g.setLineWidth(1.3);
                g.setLineDashes(DRAG_SLOT_DASH);
                g.strokeRoundRect(x + 2.0, CARD_Y + 2.0, CARD_WIDTH - 4.0, CARD_HEIGHT - 4.0, 6.0, 6.0);
                g.setLineDashes((double[]) null);
            }
        }

        // 第二遍：找出最上层悬停卡
        int topSlot = -1;
        double topLift = 0.0;
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            int slot = c.slotIndex();
            if (slot < 0 || slot >= MAX_HAND_SLOTS || slot == draggingSlotIndex) {
                continue;
            }
            double lift = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotLift(slot) : 0.0;
            if (lift < topLift - 0.5) {
                topLift = lift;
                topSlot = slot;
            }
        }

        double mergePulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 5.2);
        for (int i = 0; i < hand.size(); i++) {
            CardView card = hand.get(i);
            int slot = card.slotIndex();
            Long instId = slotInstanceIds.get(slot);
            if (slot < 0 || slot >= MAX_HAND_SLOTS || slot == draggingSlotIndex || slot == topSlot
                    || (instId != null && hiddenInFlightInstanceIds.contains(instId))) {
                continue;
            }
            boolean mergeable = isCardMergeable(hand, card);
            boolean selected = !isReplaying && slot == selectedSlotIndex;
            double lift = (!isReplaying && juiceManager != null) ? Math.max(-7.0, juiceManager.getHandSlotLift(slot)) : 0.0;
            if (selected) {
                lift = Math.min(lift, -7.0);
            }
            double baseScale = (!isReplaying && juiceManager != null) ? Math.min(1.04, juiceManager.getHandSlotScale(slot)) : 1.0;
            double mergePop = (!isReplaying && juiceManager != null) ? Math.min(1.04, juiceManager.getHandSlotMergePop(slot)) : 1.0;
            double sheen = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotSheenProgress(slot) : 1.0;
            renderTarotCard(g, card, slot, lift, baseScale * mergePop, sheen,
                    mergeable, mergePulse, elapsedSeconds, selected, false);
        }
        if (topSlot >= 0) {
            CardView topCard = findCardBySlot(hand, topSlot);
            if (topCard != null) {
                // 悬停抬升受限于 563px 牌序分隔线以下且宽度 <= 94.5px 不遮挡邻牌
                double lift = -9.0;
                double baseScale = 1.05;
                double mergePop = juiceManager != null ? Math.min(1.02, juiceManager.getHandSlotMergePop(topSlot)) : 1.0;
                double sheen = juiceManager != null ? juiceManager.getHandSlotSheenProgress(topSlot) : 1.0;
                renderTarotCard(g, topCard, topSlot, lift, baseScale * mergePop, sheen,
                        isCardMergeable(hand, topCard), mergePulse, elapsedSeconds, true, true);
            }
        }

        g.restore();
    }

    private void renderTarotCard(GraphicsContext g,
                                 CardView card,
                                 int slot,
                                 double lift,
                                 double scale,
                                 double sheenProgress,
                                 boolean mergeable,
                                 double mergePulse,
                                 double elapsedSeconds,
                                 boolean selected,
                                 boolean hovered) {
        double baseX = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
        double offsetFromCenter = slot - 2.5;
        // 轻微扇形弧度：选中或悬停时摆正微抬（严禁遮挡上方牌序条或邻牌）
        double fanY = (selected || hovered) ? 0.0 : (offsetFromCenter * offsetFromCenter * 0.9 + 1.0);
        double fanAngle = (selected || hovered) ? 0.0 : (offsetFromCenter * 0.7);

        double cx = baseX + CARD_WIDTH * 0.5;
        double cy = CARD_Y + CARD_HEIGHT * 0.5 + fanY + lift;

        g.save();
        g.translate(cx, cy);
        if (Math.abs(fanAngle) > 0.01) {
            g.rotate(fanAngle);
        }
        g.scale(scale, scale);

        drawTarotCardBody(g, card, slot, mergeable, mergePulse, selected, hovered, false, sheenProgress,
                elapsedSeconds);

        g.restore();
    }

    /** 卡牌品质档位：1 普通 / 2 精英 / 3 传说（直接映射配置 rarity）。 */
    public static int resolveCardQualityTier(CardView card) {
        if (card == null) {
            return 1;
        }
        return Math.max(1, Math.min(3, card.rarity()));
    }

    /** 卡牌品质中文标签，供手牌徽标与图鉴统一展示。 */
    public static String resolveCardQualityLabel(CardView card) {
        return switch (resolveCardQualityTier(card)) {
            case 2 -> "精英";
            case 3 -> "传说";
            default -> "普通";
        };
    }

    private static Color qualityColor(int tier) {
        return switch (tier) {
            case 2 -> QUALITY_ELITE;
            case 3 -> QUALITY_LEGENDARY;
            default -> QUALITY_NORMAL;
        };
    }

    /**
     * 三档品质的底层常驻特效：普通银线静默、精英青蓝双轨呼吸、传说鎏金光轮与旋转剑气。
     */
    private void drawCardQualityAura(GraphicsContext g, CardView card, double elapsedSeconds) {
        int tier = resolveCardQualityTier(card);
        double halfW = CARD_WIDTH * 0.5;
        double halfH = CARD_HEIGHT * 0.5;
        double pulse = 0.5 + 0.5 * Math.sin(elapsedSeconds * 3.8 + card.slotIndex() * 0.7);
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        if (tier == 2) {
            // 精英：青蓝双轨框 + 四角菱形晶标，节奏较普通档更快
            double p = 0.5 + 0.5 * Math.sin(elapsedSeconds * 6.4 + card.slotIndex());
            g.setGlobalAlpha(0.10 + 0.10 * p);
            g.setFill(QUALITY_ELITE);
            g.fillRoundRect(-halfW - 4.5, -halfH - 4.5, CARD_WIDTH + 9.0, CARD_HEIGHT + 9.0, 8.0, 8.0);
            g.setGlobalAlpha(0.42 + 0.36 * p);
            g.setStroke(QUALITY_ELITE);
            g.setLineWidth(1.4);
            g.strokeRoundRect(-halfW - 2.0, -halfH - 2.0, CARD_WIDTH + 4.0, CARD_HEIGHT + 4.0, 7.0, 7.0);
            g.setGlobalAlpha(0.48 + 0.32 * p);
            double orbit = 2.0 + p * 2.5;
            drawTinyDiamond(g, -halfW - orbit, -halfH - orbit + 2.0, 3.0, QUALITY_ELITE);
            drawTinyDiamond(g, halfW + orbit, -halfH - orbit + 2.0, 3.0, QUALITY_ELITE);
            drawTinyDiamond(g, -halfW - orbit, halfH + orbit - 2.0, 3.0, QUALITY_ELITE);
            drawTinyDiamond(g, halfW + orbit, halfH + orbit - 2.0, 3.0, QUALITY_ELITE);
        } else if (tier == 3) {
            // 传说：鎏金/余烬双色旋转光轮 + 外圈脉冲 + 四枚悬浮烬晶
            g.save();
            g.translate(0.0, 0.0);
            double spinDeg = (elapsedSeconds * 32.0) % 360.0;
            g.setGlobalAlpha(0.25 + 0.16 * pulse);
            g.setStroke(QUALITY_LEGENDARY);
            g.setLineWidth(1.35);
            for (int i = 0; i < 8; i++) {
                double ang = Math.toRadians(spinDeg + i * 45.0);
                double r0x = Math.cos(ang) * 62.0;
                double r0y = Math.sin(ang) * 82.0;
                double r1x = Math.cos(ang) * 84.0;
                double r1y = Math.sin(ang) * 101.0;
                g.strokeLine(r0x, r0y, r1x, r1y);
            }
            g.restore();
            g.setGlobalAlpha(0.16 + 0.12 * pulse);
            g.setFill(QUALITY_LEGENDARY_CORE);
            g.fillRoundRect(-halfW - 6.0, -halfH - 6.0, CARD_WIDTH + 12.0, CARD_HEIGHT + 12.0, 11.0, 11.0);
            g.setGlobalAlpha(0.72 + 0.24 * pulse);
            g.setStroke(QUALITY_LEGENDARY);
            g.setLineWidth(2.0);
            g.strokeRoundRect(-halfW - 3.0, -halfH - 3.0, CARD_WIDTH + 6.0, CARD_HEIGHT + 6.0, 9.0, 9.0);
            g.setGlobalAlpha(0.35 + 0.25 * pulse);
            g.setStroke(QUALITY_LEGENDARY_CORE);
            g.setLineWidth(0.9);
            g.strokeRoundRect(-halfW - 7.0, -halfH - 7.0, CARD_WIDTH + 14.0, CARD_HEIGHT + 14.0, 11.0, 11.0);
            double bob = Math.sin(elapsedSeconds * 4.2 + card.slotIndex()) * 3.0;
            drawTinyDiamond(g, -halfW - 8.0, -halfH - 8.0 + bob, 4.2, QUALITY_LEGENDARY);
            drawTinyDiamond(g, halfW + 8.0, -halfH - 8.0 - bob, 4.2, QUALITY_LEGENDARY);
            drawTinyDiamond(g, -halfW - 8.0, halfH + 8.0 + bob, 4.2, QUALITY_LEGENDARY_CORE);
            drawTinyDiamond(g, halfW + 8.0, halfH + 8.0 - bob, 4.2, QUALITY_LEGENDARY_CORE);
        } else {
            // 普通：克制的银白内框，不使用旋转/闪烁特效，保证与精英/传说一眼可分
            g.setGlobalAlpha(0.30 + 0.10 * pulse);
            g.setStroke(QUALITY_NORMAL);
            g.setLineWidth(1.0);
            g.strokeRoundRect(-halfW - 1.5, -halfH - 1.5, CARD_WIDTH + 3.0, CARD_HEIGHT + 3.0, 6.0, 6.0);
        }
        g.restore();
    }

    private void drawCardQualityBadge(GraphicsContext g, CardView card, double halfH) {
        int tier = resolveCardQualityTier(card);
        String label = resolveCardQualityLabel(card);
        Color col = qualityColor(tier);
        double w = tier == 1 ? 30.0 : 34.0;
        double h = 13.0;
        double x = -w * 0.5;
        double y = -halfH + 5.0;
        g.save();
        g.setGlobalAlpha(0.94);
        g.setFill(Color.rgb(7, 10, 14, 0.94));
        g.fillRoundRect(x, y, w, h, 4.0, 4.0);
        g.setGlobalAlpha(tier == 3 ? 0.92 : 0.72);
        g.setStroke(col);
        g.setLineWidth(tier == 3 ? 1.25 : 0.95);
        g.strokeRoundRect(x, y, w, h, 4.0, 4.0);
        if (tier == 3) {
            drawTinyDiamond(g, -w * 0.5 - 4.0, y + h * 0.5, 2.2, QUALITY_LEGENDARY_CORE);
            drawTinyDiamond(g, w * 0.5 + 4.0, y + h * 0.5, 2.2, QUALITY_LEGENDARY_CORE);
        }
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_CARD_QUALITY);
        g.setGlobalAlpha(1.0);
        g.setFill(col);
        g.fillText(label, 0.0, y + 9.8);
        g.restore();
    }

    /**
     * 绘制完整塔罗卡面本体（手牌槽与物理拖拽卡面共用，100% 纯 {@code SRC_OVER}、零 {@code setEffect}）。
     */
    private void drawTarotCardBody(GraphicsContext g,
                                   CardView card,
                                   int slot,
                                   boolean mergeable,
                                   double mergePulse,
                                   boolean selected,
                                   boolean hovered,
                                   boolean enchantHighlight,
                                   double sheenProgress,
                                   double elapsedSeconds) {
        double halfW = CARD_WIDTH * 0.5;
        double halfH = CARD_HEIGHT * 0.5;
        Color elemCol = elementColor(card.element());
        Color wash = elementWash(card.element());

        // 三档体系独立特效：普通=静默银边，精英=青蓝双轨，传说=鎏金轮转光轮
        drawCardQualityAura(g, card, elapsedSeconds);

        // 可合成呼吸金光或附魔吸附鎏金外晕（纯 SRC_OVER，严禁 BlendMode.ADD 防黑框）
        if (enchantHighlight) {
            g.save();
            g.setGlobalBlendMode(BlendMode.SRC_OVER);
            g.setGlobalAlpha((0.55 + 0.35 * mergePulse) * hudAlphaScale);
            g.setStroke(ENCHANT_HALO_GOLD);
            g.setLineWidth(7.5);
            g.strokeRoundRect(-halfW - 2.5, -halfH - 2.5, CARD_WIDTH + 5.0, CARD_HEIGHT + 5.0, 7.0, 7.0);
            g.restore();
        } else if (mergeable || card.awaitingBranchChoice()) {
            g.save();
            g.setGlobalBlendMode(BlendMode.SRC_OVER);
            g.setGlobalAlpha((0.28 + 0.34 * mergePulse) * hudAlphaScale);
            g.setStroke(GOLD_BRIGHT);
            g.setLineWidth(5.5);
            g.strokeRoundRect(-halfW - 1.5, -halfH - 1.5, CARD_WIDTH + 3.0, CARD_HEIGHT + 3.0, 6.0, 6.0);
            g.restore();
        }

        // 卡底
        g.setFill(TAROT_BG_GRADIENT);
        g.fillRoundRect(-halfW, -halfH, CARD_WIDTH, CARD_HEIGHT, 5.0, 5.0);

        // 优先按 cardDefId 精准加载 16 张进化哥特塔罗卡面（icons/card_<id>.png），缺图回退至元素默认全幅卡面
        Optional<Image> cardArt = assetManager != null
                ? assetManager.getCardArtImage(card.cardDefId(), card.element())
                : Optional.empty();
        boolean hasCardArt = cardArt.isPresent();
        if (hasCardArt) {
            // 2:3 终版哥特塔罗原画满幅贴合（87×125，几乎零畸变，完整保留原画金丝边框与星盘角标）
            g.drawImage(cardArt.get(), -halfW + 1.5, -halfH + 1.5, CARD_WIDTH - 3.0, CARD_HEIGHT - 3.0);
        } else {
            // 元素柔光洗底 + 居中雕花拱门 + 图标
            g.setFill(wash);
            g.fillRoundRect(-halfW + 4.0, -halfH + 4.0, CARD_WIDTH - 8.0, CARD_HEIGHT - 30.0, 4.0, 4.0);
            g.setStroke(GOLD_DIM);
            g.setLineWidth(0.9);
            g.strokeArc(-halfW + 10.0, -halfH + 8.0, CARD_WIDTH - 20.0, 46.0, 0.0, 180.0, ArcType.OPEN);
            g.strokeLine(-halfW + 10.0, -halfH + 31.0, -halfW + 10.0, halfH - 32.0);
            g.strokeLine(halfW - 10.0, -halfH + 31.0, halfW - 10.0, halfH - 32.0);
            renderElementEmblem(g, card.element(), 0.0, -14.0, 21.0);
        }

        // 底部暗色典籍卡名丝带（满幅原画时采用轻量 24px 半透暗墨底带，透出下方华丽纹饰）
        if (hasCardArt) {
            g.setFill(TAROT_ART_RIBBON_BG);
            g.fillRect(-halfW + 1.5, halfH - 26.0, CARD_WIDTH - 3.0, 24.0);
            g.setStroke(GOLD_DIM);
            g.setLineWidth(0.8);
            g.strokeLine(-halfW + 5.0, halfH - 26.0, halfW - 5.0, halfH - 26.0);
        } else {
            g.setFill(TAROT_RIBBON_FALLBACK_BG);
            g.fillRect(-halfW + 2.0, halfH - 30.0, CARD_WIDTH - 4.0, 28.0);
            g.setStroke(GOLD_DIM);
            g.setLineWidth(0.8);
            g.strokeLine(-halfW + 6.0, halfH - 30.0, halfW - 6.0, halfH - 30.0);
        }

        // 30° 斜向鎏金高光扫过动画（严格裁剪在卡框内，纯 SRC_OVER 塔罗高级质感）
        if (sheenProgress >= 0.0 && sheenProgress < 0.995) {
            g.save();
            g.beginPath();
            g.rect(-halfW + 1.0, -halfH + 1.0, CARD_WIDTH - 2.0, CARD_HEIGHT - 2.0);
            g.clip();
            double sweepX = -CARD_WIDTH * 1.15 + sheenProgress * (CARD_WIDTH * 2.30);
            g.translate(sweepX, 0.0);
            g.rotate(30.0);
            g.setGlobalBlendMode(BlendMode.SRC_OVER);
            g.setFill(SHEEN_GOLD_OUTER);
            g.fillRect(-16.0, -CARD_HEIGHT, 32.0, CARD_HEIGHT * 2.0);
            g.setFill(SHEEN_GOLD_CORE);
            g.fillRect(-4.5, -CARD_HEIGHT, 9.0, CARD_HEIGHT * 2.0);
            g.restore();
        }

        // 雕花金框（优先热插拔 assets/cards/card_frame_ornate.png；已有满幅塔罗原画时跳过内框与铆钉避免双框打架）
        Optional<Image> frameOpt = assetManager != null
                ? assetManager.getImage(AssetManager.CARD_FRAME_ORNATE)
                : Optional.empty();
        if (frameOpt.isPresent()) {
            g.drawImage(frameOpt.get(), -halfW, -halfH, CARD_WIDTH, CARD_HEIGHT);
        } else {
            boolean highlighted = enchantHighlight || card.awaitingBranchChoice() || mergeable || selected || hovered;
            Color rim = highlighted ? GOLD_BRIGHT : GOLD_BRASS;
            g.setStroke(rim);
            g.setLineWidth(highlighted ? 2.2 : (hasCardArt ? 1.2 : 1.3));
            g.strokeRoundRect(-halfW, -halfH, CARD_WIDTH, CARD_HEIGHT, 5.0, 5.0);
            if (!hasCardArt) {
                g.setStroke(GOLD_DIM);
                g.setLineWidth(0.8);
                g.strokeRect(-halfW + 4.0, -halfH + 4.0, CARD_WIDTH - 8.0, CARD_HEIGHT - 8.0);
                drawCornerRivets(g, -halfW + 2.0, -halfH + 2.0, CARD_WIDTH - 4.0, CARD_HEIGHT - 4.0, rim);
            }
        }

        // 左上罗马数字阶徽（火漆/宝石感）
        String roman = ROMAN_TIERS[Math.max(0, Math.min(ROMAN_TIERS.length - 1, card.level() - 1))];
        g.setFill(card.level() >= 3 ? ROMAN_SEAL_L3_BG : ROMAN_SEAL_STD_BG);
        g.fillOval(-halfW + 5.0, -halfH + 5.0, 20.0, 20.0);
        g.setStroke(card.level() >= 3 ? GOLD_BRIGHT : elemCol);
        g.setLineWidth(1.2);
        g.strokeOval(-halfW + 5.0, -halfH + 5.0, 20.0, 20.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SERIF_ROMAN);
        g.setFill(card.level() >= 3 ? EMBER_WHITE : GOLD_BRIGHT);
        g.fillText(roman, -halfW + 15.0, -halfH + 19.0);

        // 顶部中央三档品质徽标（普通 / 精英 / 传说）
        drawCardQualityBadge(g, card, halfH);

        // 右上角微标（分支 / 可合 / 槽位）
        if (card.awaitingBranchChoice()) {
            drawCompactTag(g, halfW - 32.0, -halfH + 6.0, 27.0, 14.0, OBSIDIAN_DEEP, GOLD_BRIGHT, "分支", GOLD_BRIGHT);
        } else if (mergeable) {
            drawCompactTag(g, halfW - 32.0, -halfH + 6.0, 27.0, 14.0, OBSIDIAN_DEEP, GOLD_BRIGHT, "可合", GOLD_BRIGHT);
        } else if (slot >= 0) {
            g.setTextAlign(TextAlignment.RIGHT);
            g.setFont(FONT_MICRO);
            g.setFill(STONE_MUTED);
            g.fillText(String.valueOf(slot + 1), halfW - 8.0, -halfH + 16.0);
        }

        // 零截断双行衬线卡名
        String[] lines = wrapCardNameLines(card.name());
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(BONE_TEXT);
        if (lines.length == 1) {
            g.setFont(chooseLineFont(lines[0], 80.0));
            g.fillText(lines[0], 0.0, hasCardArt ? (halfH - 10.5) : (halfH - 12.0));
        } else {
            g.setFont(FONT_CARD_NAME_95);
            g.fillText(lines[0], 0.0, hasCardArt ? (halfH - 16.0) : (halfH - 18.0));
            g.setFill(GOLD_BRIGHT);
            g.fillText(lines[1], 0.0, hasCardArt ? (halfH - 6.0) : (halfH - 7.0));
        }

        // 底部派系色细线
        g.setFill(factionColor(card.faction()));
        g.fillRect(-halfW + 14.0, halfH - 3.5, CARD_WIDTH - 28.0, 2.0);
    }

    private void renderElementEmblem(GraphicsContext g, Element element, double cx, double cy, double radius) {
        if (assetManager != null) {
            Optional<Image> iconOpt = assetManager.getCardElementIcon(element);
            if (iconOpt.isPresent()) {
                double size = radius * 2.15;
                g.drawImage(iconOpt.get(), cx - size * 0.5, cy - size * 0.5, size, size);
                return;
            }
        }
        Color col = elementColor(element);
        g.setFill(col);
        g.fillOval(cx - radius * 0.65, cy - radius * 0.65, radius * 1.3, radius * 1.3);
        g.setStroke(GOLD_BRIGHT);
        g.setLineWidth(1.4);
        g.strokeOval(cx - radius * 0.8, cy - radius * 0.8, radius * 1.6, radius * 1.6);
    }

    // ==================== 3. 左下紧凑暗金菱形技能徽章 + 战术按钮 ====================

    /** 统一 UiKit.keycap 左下技能栏（Shift 极闪，移除 V AI 调试开关）。 */
    public void renderLowerSkillBar(GraphicsContext g,
                                    LowerPlayerController.LowerHudStatus status,
                                    boolean lowerAutoAssistEnabled,
                                    int blueDust) {
        if (g == null || status == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);
        double capY = 564.0;
        double textY = 580.0;
        boolean arcReady = status.arcWaveCd() <= 0.01 && !status.downed();
        boolean parryReady = status.parryCd() <= 0.01 && !status.downed();
        boolean dashReady = status.dashCd() <= 0.01 && !status.downed();

        double x = 18.0;
        double wE = UiKit.keycap(g, "E", x, capY, FONT_KEYCAP, arcReady);
        UiKit.text(g, arcReady ? "剑气" : formatOneDecimal(status.arcWaveCd(), "", "s"),
                x + wE + 5.0, textY, FONT_MICRO, arcReady ? UiKit.BONE : UiKit.MUTED);
        x += wE + 38.0;

        double wC = UiKit.keycap(g, "C", x, capY, FONT_KEYCAP, parryReady || status.parrying());
        UiKit.text(g, status.parrying() ? "弹反!" : (parryReady ? "弹反" : formatOneDecimal(status.parryCd(), "", "s")),
                x + wC + 5.0, textY, FONT_MICRO, status.parrying() ? UiKit.GOLD : (parryReady ? UiKit.BONE : UiKit.MUTED));
        x += wC + 38.0;

        double wShift = UiKit.keycap(g, "Shift", x, capY, FONT_KEYCAP, dashReady || status.guaranteedBreakReady());
        UiKit.text(g, status.guaranteedBreakReady() ? "破!" : (dashReady ? "极闪" : formatOneDecimal(status.dashCd(), "", "s")),
                x + wShift + 5.0, textY, FONT_MICRO, status.guaranteedBreakReady() ? UiKit.GOLD : (dashReady ? UiKit.BONE : UiKit.MUTED));

        // 复苏/附魔状态微标（稳稳收在 x <= 318 内，不碰中区手牌）
        double badgeX = 240.0;
        if (status.downed() && status.revivesExhausted()) {
            boolean canPull = blueDust >= LowerPlayerController.EMERGENCY_REVIVE_DUST_COST;
            drawCompactTag(g, badgeX, capY + 2.0, 78.0, 20.0, OBSIDIAN_DEEP,
                    canPull ? UiKit.GOLD : UiKit.RED,
                    canPull ? "[G]35尘复苏" : "复苏耗尽", canPull ? UiKit.GOLD : UiKit.RED);
        } else if (status.enchantFormName() != null && !status.enchantFormName().isBlank()) {
            drawCompactTag(g, badgeX, capY + 2.0, 78.0, 20.0, OBSIDIAN_DEEP, UiKit.GOLD,
                    status.enchantFormName(), UiKit.GOLD);
        } else {
            drawCompactTag(g, badgeX, capY + 2.0, 78.0, 20.0, OBSIDIAN_BG, UiKit.MUTED,
                    "复苏 " + status.revivesRemaining() + "/" + status.maxRevives(), UiKit.LINE);
        }
        g.restore();
    }

    private void drawDiamondSkillBadge(GraphicsContext g, double cx, double cy,
                                       String key, String label, Color accent, boolean ready) {
        double r = 12.0;
        g.setFill(ready ? OBSIDIAN_DEEP : OBSIDIAN_DISABLED);
        g.beginPath();
        g.moveTo(cx, cy - r);
        g.lineTo(cx + r, cy);
        g.lineTo(cx, cy + r);
        g.lineTo(cx - r, cy);
        g.closePath();
        g.fill();
        g.setStroke(ready ? accent : GOLD_FAINT);
        g.setLineWidth(ready ? 1.5 : 0.9);
        g.stroke();

        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_KEYCAP);
        g.setFill(ready ? accent : STONE_DIM);
        g.fillText(key, cx, cy + 4.0);

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_MICRO);
        drawOutlinedText(g, label, cx + 14.0, cy + 3.5, ready ? BONE_TEXT : STONE_DIM, 2.0);
    }

    public void renderLeftActionDock(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     double mouseX,
                                     double mouseY,
                                     double elapsedSeconds) {
        renderLeftActionDock(g, world, isReplaying, false, false, mouseX, mouseY, elapsedSeconds);
    }

    public void renderLeftActionDock(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     boolean lowerAutoAssistEnabled,
                                     double mouseX,
                                     double mouseY,
                                     double elapsedSeconds) {
        renderLeftActionDock(g, world, isReplaying, lowerAutoAssistEnabled, false, mouseX, mouseY, elapsedSeconds);
    }

    public void renderLeftActionDock(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     boolean lowerAutoAssistEnabled,
                                     boolean showHintStrip,
                                     double mouseX,
                                     double mouseY,
                                     double elapsedSeconds) {
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);

        int dust = world.blueDust();
        int drawCost = world.nextDrawCost();
        boolean handFull = world.handCards().size() >= MAX_HAND_SLOTS;
        boolean canDraw = !handFull && dust >= drawCost && !isReplaying;
        boolean drawHover = hitRect(mouseX, mouseY, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H);
        boolean emptyPrompt = canDraw && world.handCards().isEmpty();

        drawOrnateButton(g, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H,
                canDraw ? (drawHover ? OBSIDIAN_HOVER : OBSIDIAN_BG) : OBSIDIAN_DISABLED,
                canDraw ? (emptyPrompt ? GOLD_BRIGHT : GOLD_BRASS) : GOLD_FAINT,
                emptyPrompt ? (0.65 + 0.35 * Math.sin(elapsedSeconds * 5.2)) : 1.0);
        drawKeycap(g, DRAW_BTN_X + 10.0, DRAW_BTN_Y + 17.0, "Q", canDraw ? GOLD_BRIGHT : STONE_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canDraw ? BONE_TEXT : STONE_DIM);
        g.fillText("紧 急 补 给", DRAW_BTN_X + 38.0, DRAW_BTN_Y + 25.0);
        g.setFont(FONT_SMALL);
        g.setFill(canDraw ? ACCENT_SKY : ACCENT_CRIMSON);
        g.fillText(handFull ? "手牌已满" : ("耗 " + drawCost + " 尘 · 无CD"),
                DRAW_BTN_X + 38.0, DRAW_BTN_Y + 43.0);

        int suppCount = world.suppressorCount();
        boolean canSupp = suppCount > 0 && !isReplaying;
        boolean suppHover = hitRect(mouseX, mouseY, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H);
        drawOrnateButton(g, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H,
                canSupp ? (suppHover ? OBSIDIAN_HOVER : OBSIDIAN_BG) : OBSIDIAN_DISABLED,
                canSupp ? ACCENT_TEAL : GOLD_FAINT, 1.0);
        drawKeycap(g, SUPP_BTN_X + 10.0, SUPP_BTN_Y + 17.0, "X", canSupp ? ACCENT_TEAL : STONE_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canSupp ? BONE_TEXT : STONE_DIM);
        g.fillText("灰纹抑制剂", SUPP_BTN_X + 38.0, SUPP_BTN_Y + 25.0);
        g.setFont(FONT_SMALL);
        g.setFill(canSupp ? ACCENT_TEAL : STONE_DIM);
        g.fillText("余 " + suppCount + " · 降温", SUPP_BTN_X + 38.0, SUPP_BTN_Y + 43.0);

        int pts = Math.max(0, world.ultimatePoints());
        int displayPts = Math.min(pts, ultimatePointsRequired);
        boolean ultOnCd = ultimateCooldownRemaining > 0.05;
        boolean canUlt = !ultOnCd && pts >= ultimatePointsRequired && dust >= ultimateDustCost && !isReplaying;
        boolean ultHover = hitRect(mouseX, mouseY, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H);
        drawOrnateButton(g, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H,
                canUlt ? (ultHover ? OBSIDIAN_HOVER : OBSIDIAN_BG) : OBSIDIAN_DISABLED,
                canUlt ? UiKit.CYAN : GOLD_FAINT,
                canUlt ? (0.70 + 0.30 * Math.sin(elapsedSeconds * 5.0)) : 1.0);
        if (ultOnCd) {
            double uRatio = clamp01(ultimateCooldownRemaining / 12.0);
            g.setFill(COOLDOWN_OVERLAY);
            g.fillRect(ULT_BTN_X + 2.0, ULT_BTN_Y + 2.0, (ULT_BTN_W - 4.0) * uRatio, ULT_BTN_H - 4.0);
        }
        UiKit.keycap(g, "R", ULT_BTN_X + 10.0, ULT_BTN_Y + 16.0, FONT_KEYCAP, canUlt);
        g.setTextAlign(TextAlignment.LEFT);
        UiKit.text(g, "灰 纹 共 鸣 爆 发", ULT_BTN_X + 44.0, ULT_BTN_Y + 25.0, FONT_BTN_TITLE,
                canUlt ? UiKit.CYAN : STONE_DIM);
        String ultSub = ultOnCd
                ? formatOneDecimal(ultimateCooldownRemaining, "冷却中 · 剩余 ", "s")
                : (pts >= ultimatePointsRequired
                ? ("共鸣就绪  ·  需 " + ultimateDustCost + " 尘")
                : ("共鸣 " + displayPts + "/" + ultimatePointsRequired + "  ·  需 " + ultimateDustCost + " 尘"));
        UiKit.text(g, ultSub, ULT_BTN_X + 44.0, ULT_BTN_Y + 43.0, FONT_SMALL,
                ultOnCd ? UiKit.AMBER : (canUlt ? UiKit.BONE : UiKit.MUTED));

        int totalPips = Math.min(6, ultimatePointsRequired);
        for (int i = 0; i < totalPips; i++) {
            double px = ULT_BTN_X + ULT_BTN_W - 18.0 - (totalPips - 1 - i) * 13.0;
            drawTinyDiamond(g, px, ULT_BTN_Y + 21.0, 4.0, i < displayPts ? UiKit.GOLD : STONE_DIM);
        }

        g.restore();
    }

    public void renderRightStatusDock(GraphicsContext g,
                                      BattleWorld world,
                                      FixedSonicSkill fixedSonicSkill,
                                      int levelId,
                                      boolean isReplaying,
                                      double mouseX,
                                      double mouseY,
                                      double elapsedSeconds) {
        renderRightStatusDock(g, world, fixedSonicSkill, levelId, isReplaying, false, mouseX, mouseY, elapsedSeconds);
    }

    public void renderRightStatusDock(GraphicsContext g,
                                      BattleWorld world,
                                      FixedSonicSkill fixedSonicSkill,
                                      int levelId,
                                      boolean isReplaying,
                                      boolean bossCharging,
                                      double mouseX,
                                      double mouseY,
                                      double elapsedSeconds) {
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);

        boolean available = fixedSonicSkill != null && fixedSonicSkill.isAvailableForBattle(levelId, world);
        // 1-1 与 1-2 未解锁时直接隐藏 [T] 声波打断，仅在 1-3 或 Boss 现身后显示
        if (available) {
            boolean ready = fixedSonicSkill.isReady() && !isReplaying;
            boolean hover = hitRect(mouseX, mouseY, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H);
            boolean urgentHighlight = bossCharging && ready;
            Color sonicRim = urgentHighlight ? UiKit.CYAN : (ready ? UiKit.GOLD : UiKit.LINE);

            UiKit.panel(g, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H, sonicRim, urgentHighlight || (ready && hover));
            if (!fixedSonicSkill.isReady()) {
                double ratio = clamp01(fixedSonicSkill.getCooldownRatio());
                g.setFill(COOLDOWN_OVERLAY);
                g.fillRect(SONIC_BTN_X + 2.0, SONIC_BTN_Y + 2.0, (SONIC_BTN_W - 4.0) * ratio, SONIC_BTN_H - 4.0);
            }
            UiKit.keycap(g, "T", SONIC_BTN_X + 12.0, SONIC_BTN_Y + 16.0, FONT_KEYCAP, ready);
            g.setTextAlign(TextAlignment.LEFT);
            UiKit.text(g, urgentHighlight ? "立 即 打 断 蓄 力 !" : "声 波 打 断  ·  12s",
                    SONIC_BTN_X + 46.0, SONIC_BTN_Y + 25.0, FONT_BTN_TITLE,
                    urgentHighlight ? UiKit.CYAN : (ready ? UiKit.BONE : UiKit.MUTED));
            if (ready) {
                UiKit.text(g, "已就绪 · 强断蓄力并震碎圆弹", SONIC_BTN_X + 46.0, SONIC_BTN_Y + 43.0, FONT_SMALL, UiKit.HP);
            } else {
                UiKit.text(g, formatOneDecimal(fixedSonicSkill.getCooldownRemaining(), "冷却中 · 剩余 ", "s"),
                        SONIC_BTN_X + 46.0, SONIC_BTN_Y + 43.0, FONT_SMALL, UiKit.AMBER);
            }
        }

        // 右下灰纹典籍态势栏（归位灰纹条，刻度严格对齐博物志 36 / 70）
        int ash = Math.max(0, Math.min(100, world.ashMark()));
        Color ashColor = ash >= 100 ? UiKit.RED
                : (ash >= 70 ? UiKit.MOSS
                : (ash >= 36 ? UiKit.AMBER : UiKit.BONE));
        String ashLabel = ash >= 100 ? "灰纹 100 · 暴走过载"
                : (ash >= 70 ? ("灰纹 " + ash + " · 苔庭共鸣")
                : (ash >= 36 ? ("灰纹 " + ash + " · 灰纹平衡")
                : ("灰纹 " + ash + " · 白垩净化")));
        UiKit.panel(g, ASH_CARD_X, ASH_CARD_Y, ASH_CARD_W, ASH_CARD_H,
                ash >= 100 ? UiKit.RED : UiKit.LINE, ash >= 100);
        g.setTextAlign(TextAlignment.LEFT);
        UiKit.text(g, ashLabel, ASH_CARD_X + 14.0, ASH_CARD_Y + 22.0, FONT_BTN_TITLE, ashColor);
        UiKit.ashGauge(g, ASH_CARD_X + 14.0, ASH_CARD_Y + 34.0, ASH_CARD_W - 28.0, ash);

        g.restore();
    }

    // ==================== 4. 辅助浮层（词条、微信息环、战术暂停、换波横幅） ====================

    public void renderAcquiredAugmentsBar(GraphicsContext g, List<TacticalAugmentSystem.Augment> augments) {
        if (g == null || augments == null || augments.isEmpty()) {
            return;
        }
        java.util.EnumMap<TacticalAugmentSystem.Augment, Integer> counts =
                new java.util.EnumMap<>(TacticalAugmentSystem.Augment.class);
        for (TacticalAugmentSystem.Augment aug : augments) {
            if (aug != null) {
                counts.merge(aug, 1, Integer::sum);
            }
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);
        double x = 16.0;
        double y = 66.0;
        int rendered = 0;
        for (java.util.Map.Entry<TacticalAugmentSystem.Augment, Integer> entry : counts.entrySet()) {
            if (rendered >= 8) {
                break;
            }
            String label = entry.getValue() > 1
                    ? (entry.getKey().title + "×" + entry.getValue())
                    : entry.getKey().title;
            double w = Math.max(66.0, estimateVisualUnits(label) * 10.5 + 18.0);
            drawCompactTag(g, x, y, w, 18.0, BADGE_BG, GOLD_BRIGHT, label, GOLD_DIM);
            x += w + 6.0;
            rendered++;
        }
        g.restore();
    }

    /** 返回元素对应的下层阿锈右键附魔变形武器名。 */
    public static String resolveEnchantWeaponName(Element element) {
        if (element == null) {
            return "高频钻刃";
        }
        return switch (element) {
            case PURIFY_HEAT -> "烈焰宽刃";
            case SPORE_SLOW -> "菌丝吸血刃";
            case SONIC_STUN -> "音波共振刃";
            case GALE_KNOCKBACK -> "旋风突刺枪";
        };
    }

    /** 兼容旧版 4 参拖拽卡面绘制调用（直接升级为真实塔罗卡面本体）。 */
    public void renderDragGhostCard(GraphicsContext g, CardView card, double mouseX, double mouseY) {
        renderDragTarotCard(g, card, mouseX, mouseY, 0.0, false, 0.0);
    }

    /**
     * 拖拽拎起真实塔罗卡面本体（0.92× 缩放 + ±12° 物理惯性偏转 + 靠近阿锈亮起鎏金边并弹出附魔变形提示）。
     */
    public void renderDragTarotCard(GraphicsContext g,
                                    CardView card,
                                    double mouseX,
                                    double mouseY,
                                    double tiltDeg,
                                    boolean enchantHighlight,
                                    double elapsedSeconds) {
        if (g == null || card == null) {
            return;
        }
        double clampedTilt = Math.max(-12.0, Math.min(12.0, tiltDeg));
        double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 9.0);
        double drawScale = enchantHighlight ? 0.96 : 0.92;
        double halfW = CARD_WIDTH * 0.5;
        double halfH = CARD_HEIGHT * 0.5;

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.translate(mouseX, mouseY);
        g.rotate(clampedTilt);
        g.scale(drawScale, drawScale);

        // 轻量离地阴影（纯 SRC_OVER 半透圆角底，零 DropShadow Effect）
        g.setFill(DRAG_SHADOW_COLOR);
        g.fillRoundRect(-halfW + 7.0, -halfH + 10.0, CARD_WIDTH, CARD_HEIGHT, 6.0, 6.0);

        double sheen = (elapsedSeconds * 0.85) % 1.8;
        drawTarotCardBody(g, card, card.slotIndex(), false, pulse, true, true,
                enchantHighlight, sheen < 1.0 ? sheen : 1.0, elapsedSeconds);
        g.restore();

        if (enchantHighlight) {
            String tip = "松手附魔 → " + resolveEnchantWeaponName(card.element());
            double bw = Math.max(156.0, estimateVisualUnits(tip) * 11.2 + 28.0);
            double bx = mouseX - bw * 0.5;
            double by = mouseY - CARD_HEIGHT * 0.52 - 34.0;
            g.save();
            drawOrnateButton(g, bx, by, bw, 24.0, OBSIDIAN_DEEP, GOLD_BRIGHT, 0.80 + 0.20 * pulse);
            g.setTextAlign(TextAlignment.CENTER);
            g.setFont(FONT_SERIF_CARD);
            drawOutlinedText(g, tip, mouseX, by + 16.0, GOLD_BRIGHT, 2.2);
            g.restore();
        }
    }

    public void renderSlowMotionVignette(GraphicsContext g, double timeScale, double elapsedSeconds) {
        if (g == null) {
            return;
        }
        double pulse = 0.85 + 0.15 * Math.sin(elapsedSeconds * 4.5);
        g.save();
        g.setGlobalAlpha(pulse);
        g.setFill(VIGNETTE_SLOW);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, 72.0);
        g.setFill(VIGNETTE_SLOW_BOT);
        g.fillRect(0.0, LOGICAL_HEIGHT - 72.0, LOGICAL_WIDTH, 72.0);
        g.setGlobalAlpha(1.0);
        double pw = 212.0;
        double px = (LOGICAL_WIDTH - pw) * 0.5;
        drawOrnateButton(g, px, 72.0, pw, 26.0, OBSIDIAN_DEEP, ACCENT_TEAL, 1.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SLOW_PILL);
        g.setFill(ACCENT_TEAL);
        g.fillText(formatTimeScale(timeScale, "TACTICAL SLOW · ", "x"), LOGICAL_WIDTH * 0.5, 89.5);
        g.restore();
    }

    public void renderBattlefieldVignette(GraphicsContext g) {
        if (g == null) {
            return;
        }
        g.save();
        g.setFill(BATTLE_VIG_TOP);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, 86.0);
        g.setFill(BATTLE_VIG_BOTTOM);
        g.fillRect(0.0, LOGICAL_HEIGHT - 120.0, LOGICAL_WIDTH, 120.0);
        g.setFill(BATTLE_VIG_LEFT);
        g.fillRect(0.0, 0.0, 96.0, LOGICAL_HEIGHT);
        g.setFill(BATTLE_VIG_RIGHT);
        g.fillRect(LOGICAL_WIDTH - 96.0, 0.0, 96.0, LOGICAL_HEIGHT);
        g.restore();
    }

    public void renderMossSymbiosisCorners(GraphicsContext g, int ashMark, double elapsedSeconds) {
        if (g == null || ashMark < 70) {
            return;
        }
        double pulse = 0.65 + 0.35 * Math.sin(elapsedSeconds * 3.4);
        g.save();
        g.setGlobalAlpha(pulse);
        g.setStroke(MOSS_CORNER_GREEN);
        g.setLineWidth(14.0);
        g.strokeLine(0, 0, 120, 0);
        g.strokeLine(0, 0, 0, 120);
        g.strokeLine(LOGICAL_WIDTH, 0, LOGICAL_WIDTH - 120, 0);
        g.strokeLine(LOGICAL_WIDTH, 0, LOGICAL_WIDTH, 120);
        g.setStroke(MOSS_CORNER_RIM);
        g.setLineWidth(2.0);
        g.strokeLine(4, 4, 52, 4);
        g.strokeLine(4, 4, 4, 52);
        g.strokeLine(LOGICAL_WIDTH - 4, 4, LOGICAL_WIDTH - 52, 4);
        g.strokeLine(LOGICAL_WIDTH - 4, 4, LOGICAL_WIDTH - 4, 52);
        g.restore();
    }

    /** 修复：手牌为空或光标移出有效战场区（84..530）时彻底隐藏微环，告别丑陋黑球“空”。 */
    public void renderCursorMicroRing(GraphicsContext g,
                                      double mx, double my,
                                      CardView selectedCard,
                                      boolean hasSafeMergePair,
                                      double elapsedSeconds) {
        if (g == null || selectedCard == null || my < 84.0 || my > 552.0) {
            return;
        }
        double cx = Math.min(LOGICAL_WIDTH - 64.0, Math.max(54.0, mx + 26.0));
        double cy = Math.min(510.0, Math.max(104.0, my - 24.0));
        double r = 17.0;
        Color ringCol = elementColor(selectedCard.element());

        g.save();
        if (hasSafeMergePair) {
            double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 10.0);
            g.setGlobalAlpha(pulse);
            g.setStroke(UiKit.GOLD);
            g.setLineWidth(1.8);
            g.setLineDashes(MERGE_RING_DASH);
            g.strokeOval(cx - r - 6.0, cy - r - 6.0, (r + 6.0) * 2.0, (r + 6.0) * 2.0);
            g.setLineDashes((double[]) null);
            g.setGlobalAlpha(1.0);
            g.setTextAlign(TextAlignment.CENTER);
            UiKit.text(g, "F合", cx, cy - r - 9.0, FONT_MICRO, UiKit.GOLD);
        }
        UiKit.elementOrb(g, cx, cy, ringCol, elapsedSeconds);
        g.setTextAlign(TextAlignment.CENTER);
        String shortTag = switch (selectedCard.element()) {
            case PURIFY_HEAT -> "热";
            case SPORE_SLOW -> "孢";
            case SONIC_STUN -> "声";
            case GALE_KNOCKBACK -> "风";
        };
        UiKit.text(g, shortTag + "·" + ROMAN_TIERS[Math.max(0, Math.min(3, selectedCard.level() - 1))],
                cx, cy + r + 15.0, FONT_MICRO, UiKit.CREAM);
        g.restore();
    }

    public void renderTacticalPauseOverlay(GraphicsContext g,
                                           BattleWorld world,
                                           int selectedSlot,
                                           boolean hasLevel2Pair,
                                           double elapsedSeconds) {
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);
        g.setFill(FREEZE_SCRIM);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        double pulse = 0.72 + 0.28 * Math.sin(elapsedSeconds * 5.0);
        g.setStroke(GOLD_BRASS);
        g.setGlobalAlpha(pulse);
        g.setLineWidth(2.6);
        g.strokeRect(3.0, 3.0, LOGICAL_WIDTH - 6.0, LOGICAL_HEIGHT - 6.0);
        g.setGlobalAlpha(1.0);

        String banner = hasLevel2Pair
                ? "战术冻结部署 (0.0x)  ·  检测到 2→3 级分支合成，按 [F] 或拖牌触发  ·  [Tab] 恢复"
                : "战术冻结部署 (0.0x)  ·  左键战场直接施法 / 右键附魔阿锈 / [F] 合成  ·  [Tab] 恢复";
        double bw = 660.0;
        double bx = (LOGICAL_WIDTH - bw) * 0.5;
        drawOrnateButton(g, bx, 108.0, bw, 36.0, OBSIDIAN_DEEP, GOLD_BRIGHT, 1.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SERIF_HUD);
        drawOutlinedText(g, banner, LOGICAL_WIDTH * 0.5, 131.0, GOLD_BRIGHT, 2.2);

        List<CardView> hand = world.handCards();
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            int slot = c.slotIndex();
            if (slot < 0 || slot >= MAX_HAND_SLOTS) {
                continue;
            }
            double cx = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP) - 3.0;
            double cw = CARD_WIDTH + 6.0;
            double ch = 114.0;
            double cy = 432.0;
            drawOrnateButton(g, cx, cy, cw, ch, OBSIDIAN_DEEP,
                    slot == selectedSlot ? GOLD_BRIGHT : GOLD_DIM, 1.0);
            g.setTextAlign(TextAlignment.LEFT);
            g.setFont(FONT_MICRO);
            g.setFill(elementColor(c.element()));
            g.fillText("L" + c.level() + " #" + (slot + 1), cx + 8.0, cy + 16.0);
            g.setFill(BONE_TEXT);
            String[] lines = wrapCardNameLines(c.name());
            g.fillText(lines[0], cx + 8.0, cy + 32.0);
            if (lines.length > 1) {
                g.fillText(lines[1], cx + 8.0, cy + 45.0);
            }
            g.setFill(STONE_MUTED);
            String eff = switch (c.element()) {
                case PURIFY_HEAT -> "灼烧破甲";
                case SPORE_SLOW -> "减速破绽";
                case SONIC_STUN -> "眩晕消弹";
                case GALE_KNOCKBACK -> "击退反弹";
            };
            g.fillText("效果: " + eff, cx + 8.0, cy + 63.0);
            g.setFill(GOLD_BRIGHT);
            String morph = switch (c.element()) {
                case PURIFY_HEAT -> "烈焰宽刃";
                case SPORE_SLOW -> "菌丝吸血";
                case SONIC_STUN -> "音波共振";
                case GALE_KNOCKBACK -> "旋风突刺";
            };
            g.fillText("附魔: " + morph, cx + 8.0, cy + 80.0);
            g.setFill(STONE_MUTED);
            g.fillText(c.awaitingBranchChoice() ? "待选分支!" : "右键直接附魔", cx + 8.0, cy + 99.0);
        }
        g.restore();
    }

    /**
     * 渲染 2→3 级二选一进化分支弹窗：在左右两条候选分支面板中清晰绘制对应 3 级专属塔罗卡面
     * （{@code 301/302, 303/304, 305/306, 307/308}，严格 {@code 104×156} 2:3 居中无拉伸），
     * 全量纯 {@code BlendMode.SRC_OVER}、零 {@code setEffect}。
     */
    public void renderBranchChoicePopup(GraphicsContext g,
                                        CardView pending,
                                        List<ConfigRepository.CardDef> options,
                                        double mouseX,
                                        double mouseY,
                                        double elapsedSeconds) {
        if (g == null || pending == null) {
            return;
        }
        double pulse = 0.65 + 0.35 * Math.sin(elapsedSeconds * 5.2);

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        // 轻盈暗色幕布聚焦弹窗
        g.setFill(FREEZE_SCRIM);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        // 主框体（曜石典籍底板 + 双层暗铜金框 + 四角铆钉）
        drawOrnateButton(g, BRANCH_MODAL_X, BRANCH_MODAL_Y, BRANCH_MODAL_W, BRANCH_MODAL_H,
                OBSIDIAN_DEEP, GOLD_BRIGHT, 0.96);
        drawCornerRivets(g, BRANCH_MODAL_X, BRANCH_MODAL_Y, BRANCH_MODAL_W, BRANCH_MODAL_H, GOLD_BRIGHT);

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_SERIF_BOSS);
        drawOutlinedText(g, "三 级 真 名 进 化  ·  二 选 一 分 支",
                BRANCH_MODAL_X + 22.0, BRANCH_MODAL_Y + 34.0, GOLD_BRIGHT, 2.4);

        g.setFont(FONT_SMALL);
        g.setFill(STONE_MUTED);
        g.fillText("槽位 #" + (pending.slotIndex() + 1) + " · 战术时停 · 点击分支卡片或按 [1] / [2] 确认最终形态",
                BRANCH_MODAL_X + 22.0, BRANCH_MODAL_Y + 56.0);

        int count = options != null ? Math.min(2, options.size()) : 0;
        for (int i = 0; i < count; i++) {
            ConfigRepository.CardDef opt = options.get(i);
            double ox = (i == 0) ? BRANCH_OPT0_X : BRANCH_OPT1_X;
            double oy = BRANCH_OPT_Y;
            boolean hovered = hitRect(mouseX, mouseY, ox, oy, BRANCH_OPT_W, BRANCH_OPT_H);
            Color accent = (i == 0) ? ACCENT_AMBER : ACCENT_TEAL;

            drawOrnateButton(g, ox, oy, BRANCH_OPT_W, BRANCH_OPT_H,
                    hovered ? OBSIDIAN_HOVER : OBSIDIAN_BG,
                    hovered ? GOLD_BRIGHT : accent,
                    hovered ? 1.0 : (0.78 + 0.22 * pulse));
            drawCornerRivets(g, ox, oy, BRANCH_OPT_W, BRANCH_OPT_H, hovered ? GOLD_BRIGHT : accent);

            // 左侧严格 2:3 比例（104×156）的 3 级专属塔罗卡面缩略图
            double artX = ox + 14.0;
            double artY = oy + 30.0;
            Optional<Image> branchArt = assetManager != null
                    ? assetManager.getCardArtImage(opt.id(), opt.element())
                    : Optional.empty();
            g.setFill(TAROT_BG_GRADIENT);
            g.fillRoundRect(artX - 1.5, artY - 1.5, BRANCH_ART_W + 3.0, BRANCH_ART_H + 3.0, 5.0, 5.0);
            if (branchArt.isPresent()) {
                g.drawImage(branchArt.get(), artX, artY, BRANCH_ART_W, BRANCH_ART_H);
            } else {
                g.setFill(elementWash(opt.element()));
                g.fillRoundRect(artX + 2.0, artY + 2.0, BRANCH_ART_W - 4.0, BRANCH_ART_H - 4.0, 4.0, 4.0);
                renderElementEmblem(g, opt.element(),
                        artX + BRANCH_ART_W * 0.5, artY + BRANCH_ART_H * 0.45, 22.0);
            }
            g.setStroke(hovered ? GOLD_BRIGHT : GOLD_BRASS);
            g.setLineWidth(hovered ? 1.8 : 1.2);
            g.strokeRoundRect(artX - 1.5, artY - 1.5, BRANCH_ART_W + 3.0, BRANCH_ART_H + 3.0, 5.0, 5.0);

            // 左上罗马数字 III 阶徽
            g.setFill(ROMAN_SEAL_L3_BG);
            g.fillOval(artX + 4.0, artY + 4.0, 20.0, 20.0);
            g.setStroke(GOLD_BRIGHT);
            g.setLineWidth(1.1);
            g.strokeOval(artX + 4.0, artY + 4.0, 20.0, 20.0);
            g.setTextAlign(TextAlignment.CENTER);
            g.setFont(FONT_SERIF_ROMAN);
            g.setFill(EMBER_WHITE);
            g.fillText("III", artX + 14.0, artY + 18.0);

            // 右侧文字信息栏（零遮挡、清晰对比机制与灰纹倾向）
            double textX = artX + BRANCH_ART_W + 14.0;
            drawKeycap(g, textX, oy + 18.0, String.valueOf(i + 1), hovered ? GOLD_BRIGHT : accent);

            String factionLabel = opt.faction() == EcologyFaction.CHALK_PURIFY
                    ? "白垩净化" : (opt.faction() == EcologyFaction.MOSS_SYMBIOSIS ? "苔庭共生" : "通用中立");
            Color factionCol = factionColor(opt.faction());
            drawCompactTag(g, textX + 30.0, oy + 20.0, 62.0, 18.0,
                    OBSIDIAN_DEEP, factionCol, factionLabel, factionCol);

            String[] nameLines = wrapCardNameLines(opt.name());
            g.setTextAlign(TextAlignment.LEFT);
            g.setFont(FONT_SERIF_HUD);
            g.setFill(BONE_TEXT);
            g.fillText(nameLines[0], textX, oy + 66.0);
            if (nameLines.length > 1) {
                g.setFont(FONT_BODY);
                g.setFill(GOLD_BRIGHT);
                g.fillText(nameLines[1], textX, oy + 86.0);
            }

            // 机制差异标签
            g.setFont(FONT_SMALL);
            g.setFill(accent);
            g.fillText(describeBranchEffect(opt.effectType()), textX, oy + 114.0);

            // 威力与灰纹变化
            String ashText = opt.ashMarkDelta() > 0 ? ("+" + opt.ashMarkDelta()) : String.valueOf(opt.ashMarkDelta());
            g.setFont(FONT_SMALL);
            g.setFill(BONE_TEXT);
            g.fillText("基准威力 " + Math.round(opt.powerValue()) + "  ·  灰纹 " + ashText, textX, oy + 138.0);
            g.setFill(STONE_MUTED);
            g.fillText("持续 " + formatOneDecimal(opt.durationSeconds(), "", "s") + "  ·  ID #" + opt.id(),
                    textX, oy + 158.0);

            // 底部行动提示
            g.setFont(FONT_MICRO);
            g.setFill(hovered ? GOLD_BRIGHT : STONE_MUTED);
            g.fillText(hovered ? "▸ 点击立即进化为真名满级" : ("点击或按 [" + (i + 1) + "] 选择"), textX, oy + 194.0);
        }
        g.restore();
    }

    private static String describeBranchEffect(String effectType) {
        if (effectType == null || effectType.isBlank()) {
            return "满级真名强化";
        }
        return switch (effectType) {
            case "AOE_NUKE" -> "净化爆发 · 超大范围爆燃";
            case "SHIELD_BREAKER" -> "破甲专精 · 熔解重盾护甲";
            case "SOOTHE_ROOT" -> "安抚定身 · 强控滞留花潮";
            case "DEEP_SLOW_DOT" -> "极寒滞留 · 持久腐孢减速";
            case "BOSS_INTERRUPT" -> "BOSS强打断 · 巨钟共鸣";
            case "GLOBAL_BREAK" -> "全员易伤 · 破绽标记增伤";
            case "GROUND_AIR" -> "全屏击落 · 天穹风暴清场";
            case "BEACON_SHIELD" -> "信标修复 · 回响护盾风障";
            default -> "满级真名强化 · " + effectType;
        };
    }

    public void renderWaveAlertBanner(GraphicsContext g, String title, double progress01) {
        renderWaveAlertBanner(g, title, progress01, 76.0);
    }

    public void renderWaveAlertBanner(GraphicsContext g, String title, double progress01, double baseY) {
        if (g == null || title == null || title.isBlank()) {
            return;
        }
        double alpha = progress01 < 0.15 ? (progress01 / 0.15)
                : (progress01 > 0.80 ? Math.max(0.0, (1.0 - progress01) / 0.20) : 1.0);
        double slideY = (1.0 - Math.min(1.0, progress01 / 0.18)) * -18.0;
        double bw = Math.max(260.0, Math.min(540.0, estimateVisualUnits(title) * 14.0 + 64.0));
        double bx = (LOGICAL_WIDTH - bw) * 0.5;
        double by = baseY + slideY;
        boolean urgent = title.contains("精英") || title.contains("潮喉") || title.contains("沙潮");
        Color accent = urgent ? ACCENT_CRIMSON : GOLD_BRIGHT;

        g.save();
        g.setGlobalAlpha(alpha);
        drawOrnateButton(g, bx, by, bw, 32.0, OBSIDIAN_DEEP, accent, 1.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SERIF_HUD);
        drawOutlinedText(g, title, LOGICAL_WIDTH * 0.5, by + 21.0, accent, 2.4);
        g.restore();
    }

    // ==================== 底层绘图工具 ====================

    private static void drawOrnateButton(GraphicsContext g,
                                         double x, double y, double w, double h,
                                         Color fill, Color rim, double rimAlpha) {
        double baseAlpha = g.getGlobalAlpha();
        g.setFill(fill);
        g.fillRect(x, y, w, h);
        g.setGlobalAlpha(rimAlpha * baseAlpha);
        g.setStroke(rim);
        g.setLineWidth(1.2);
        g.strokeRect(x, y, w, h);
        g.setStroke(GOLD_FAINT);
        g.setLineWidth(0.7);
        g.strokeRect(x + 3.0, y + 3.0, Math.max(0.0, w - 6.0), Math.max(0.0, h - 6.0));
        g.setGlobalAlpha(baseAlpha);
    }

    private static void drawCornerRivets(GraphicsContext g, double x, double y, double w, double h, Color color) {
        g.setFill(color);
        double s = 3.0;
        g.fillRect(x - 0.5, y - 0.5, s, s);
        g.fillRect(x + w - s + 0.5, y - 0.5, s, s);
        g.fillRect(x - 0.5, y + h - s + 0.5, s, s);
        g.fillRect(x + w - s + 0.5, y + h - s + 0.5, s, s);
    }

    private static void drawCompactTag(GraphicsContext g, double x, double y, double w, double h,
                                       Color bg, Color textCol, String text, Color rim) {
        g.save();
        g.setFill(bg);
        g.fillRect(x, y, w, h);
        g.setStroke(rim);
        g.setLineWidth(0.9);
        g.strokeRect(x, y, w, h);
        g.setFont(FONT_MICRO);
        g.setFill(textCol);
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(text, x + w * 0.5, y + h * 0.72);
        g.restore();
    }

    private static void drawKeycap(GraphicsContext g, double x, double y, String key, Color accent) {
        g.save();
        g.setFill(KEYCAP_BG);
        g.fillRect(x, y, 22.0, 22.0);
        g.setStroke(accent);
        g.setLineWidth(1.1);
        g.strokeRect(x, y, 22.0, 22.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_KEYCAP);
        g.setFill(accent);
        g.fillText(key, x + 11.0, y + 15.0);
        g.restore();
    }

    private static void drawOutlinedText(GraphicsContext g, String text, double x, double y,
                                         Color fill, double strokeWidth) {
        g.setStroke(TEXT_STROKE_INK);
        g.setLineWidth(strokeWidth);
        g.strokeText(text, x, y);
        g.setFill(fill);
        g.fillText(text, x, y);
    }

    private static void drawTinyDiamond(GraphicsContext g, double cx, double cy, double r, Color color) {
        g.setFill(color);
        g.beginPath();
        g.moveTo(cx, cy - r);
        g.lineTo(cx + r, cy);
        g.lineTo(cx, cy + r);
        g.lineTo(cx - r, cy);
        g.closePath();
        g.fill();
    }

    /** 将任意中文卡牌名智能拆分为 1 或 2 行，绝不追加 {@code "..."} 或 {@code "…"}。 */
    public static String[] wrapCardNameLines(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return new String[]{""};
        }
        String name = rawName.trim();
        int openParen = name.indexOf('(');
        if (openParen < 0) {
            openParen = name.indexOf('（');
        }
        if (openParen > 0 && openParen < name.length() - 1) {
            return new String[]{name.substring(0, openParen).trim(), name.substring(openParen).trim()};
        }
        if (estimateVisualUnits(name) <= 7.2) {
            return new String[]{name};
        }
        int spaceIdx = name.lastIndexOf(' ');
        if (spaceIdx > 0 && spaceIdx < name.length() - 1) {
            String left = name.substring(0, spaceIdx).trim();
            String right = name.substring(spaceIdx + 1).trim();
            if (estimateVisualUnits(left) <= 8.0 && estimateVisualUnits(right) <= 8.0) {
                return new String[]{left, right};
            }
        }
        int mid = (name.length() + 1) / 2;
        return new String[]{name.substring(0, mid), name.substring(mid)};
    }

    private static Font chooseLineFont(String line, double maxWidthPx) {
        double units = estimateVisualUnits(line);
        if (units * 11.4 <= maxWidthPx) {
            return FONT_SERIF_CARD;
        }
        if (units * 10.2 <= maxWidthPx) {
            return FONT_CARD_NAME_10;
        }
        return FONT_CARD_NAME_95;
    }

    private static double estimateVisualUnits(String text) {
        double units = 0.0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ' ') {
                units += 0.32;
            } else if (ch < 128) {
                units += 0.54;
            } else {
                units += 1.0;
            }
        }
        return units;
    }

    private static boolean isCardMergeable(List<CardView> hand, CardView candidate) {
        if (candidate.awaitingBranchChoice() || candidate.level() >= 3) {
            return false;
        }
        for (int i = 0; i < hand.size(); i++) {
            CardView other = hand.get(i);
            if (other != null && other.slotIndex() != candidate.slotIndex()
                    && !other.awaitingBranchChoice()
                    && other.cardDefId() == candidate.cardDefId()
                    && other.level() == candidate.level()) {
                return true;
            }
        }
        return false;
    }

    private static CardView findCardBySlot(List<CardView> hand, int slot) {
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            if (c != null && c.slotIndex() == slot) {
                return c;
            }
        }
        return null;
    }

    private static Color elementColor(Element element) {
        return switch (element) {
            case PURIFY_HEAT -> ACCENT_AMBER;
            case SPORE_SLOW -> ACCENT_TEAL;
            case SONIC_STUN -> ACCENT_SKY;
            case GALE_KNOCKBACK -> GOLD_BRIGHT;
        };
    }

    private static Color elementWash(Element element) {
        return switch (element) {
            case PURIFY_HEAT -> WASH_HEAT;
            case SPORE_SLOW -> WASH_SPORE;
            case SONIC_STUN -> WASH_SONIC;
            case GALE_KNOCKBACK -> WASH_GALE;
        };
    }

    private static Color factionColor(EcologyFaction faction) {
        return switch (faction) {
            case CHALK_PURIFY -> ACCENT_AMBER;
            case MOSS_SYMBIOSIS -> ACCENT_TEAL;
            case NEUTRAL -> GOLD_BRASS;
        };
    }

    private static String resolveModeLabel(GameMode mode, boolean isReplaying) {
        if (isReplaying) {
            return "回放";
        }
        return switch (mode) {
            case UPPER_ONLY -> "单上层";
            case DUAL_SYNC -> "双层同控";
            case AI_ASSIST_UPPER -> "AI上层";
            case AI_ASSIST_LOWER -> "指挥官";
            case REPLAY -> "回放";
            case LAN_COOP_RESERVED -> "联机预留";
        };
    }

    private static String formatOneDecimal(double value, String prefix, String suffix) {
        long tenths = Math.round(Math.max(0.0, value) * 10.0);
        return prefix + (tenths / 10L) + "." + (tenths % 10L) + suffix;
    }

    private static String formatTimeScale(double value, String prefix, String suffix) {
        long hundredths = Math.round(Math.max(0.0, value) * 100.0);
        if (hundredths % 10L == 0L) {
            return formatOneDecimal(value, prefix, suffix);
        }
        long frac = hundredths % 100L;
        return prefix + (hundredths / 100L) + "." + (frac < 10L ? "0" : "") + frac + suffix;
    }

    private static boolean hitRect(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static double clamp01(double v) {
        return v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v);
    }
}
