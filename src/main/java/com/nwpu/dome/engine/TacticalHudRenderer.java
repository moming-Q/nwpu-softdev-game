package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.ConfigRepository;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.TacticalAugmentSystem;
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

    // ===== 严格对齐 BattleCanvasView 鼠标命中区的公共坐标常量 =====
    public static final int MAX_HAND_SLOTS = 6;
    public static final double CARD_START_X = 345.0;
    public static final double CARD_Y = 576.0;
    public static final double CARD_WIDTH = 90.0;
    public static final double CARD_HEIGHT = 128.0;
    public static final double CARD_GAP = 10.0;

    public static final double DRAW_BTN_X = 18.0;
    public static final double DRAW_BTN_Y = 584.0;
    public static final double DRAW_BTN_W = 146.0;
    public static final double DRAW_BTN_H = 56.0;

    public static final double SUPP_BTN_X = 172.0;
    public static final double SUPP_BTN_Y = 584.0;
    public static final double SUPP_BTN_W = 146.0;
    public static final double SUPP_BTN_H = 56.0;

    public static final double ULT_BTN_X = 18.0;
    public static final double ULT_BTN_Y = 648.0;
    public static final double ULT_BTN_W = 300.0;
    public static final double ULT_BTN_H = 56.0;

    public static final double SONIC_BTN_X = 962.0;
    public static final double SONIC_BTN_Y = 584.0;
    public static final double SONIC_BTN_W = 300.0;
    public static final double SONIC_BTN_H = 56.0;

    public static final double ASH_CARD_X = 962.0;
    public static final double ASH_CARD_Y = 648.0;
    public static final double ASH_CARD_W = 300.0;
    public static final double ASH_CARD_H = 56.0;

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

    private static final String[] ROMAN_TIERS = {"I", "II", "III", "IV"};

    private final AssetManager assetManager;
    private final int ashResonanceThreshold;
    private final int ashCriticalThreshold;
    private int ultimatePointsRequired;
    private int ultimateDustCost;
    private double hudAlphaScale = 1.0;
    private boolean playtestMode = false;
    private boolean tutorialMode = false;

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
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);

        // ---- 左上紧凑器物组：信标血槽 + 6px 炼金灰纹管 + 右侧蓝尘菱晶(355,36) ----
        int hp = Math.max(0, world.beaconHp());
        int maxHp = Math.max(1, world.beaconMaxHp());
        double hpRatio = clamp01((double) hp / maxHp);
        boolean inv = world.isBeaconInvincible();
        Color hpCol = inv ? GOLD_BRIGHT
                : (hpRatio > 0.55 ? ACCENT_HP : (hpRatio > 0.28 ? ACCENT_AMBER : ACCENT_CRIMSON));

        // 蚀刻暗金金属底板（极简无SaaS圆角块，收窄至 256px 为蓝尘读数与 Boss 血条留足呼吸感）
        g.setFill(OBSIDIAN_BG);
        g.fillRect(16.0, 12.0, 256.0, 48.0);
        g.setStroke(inv ? GOLD_BRIGHT : GOLD_DIM);
        g.setLineWidth(inv ? 1.4 : 1.0);
        g.strokeRect(16.0, 12.0, 256.0, 48.0);
        drawCornerRivets(g, 16.0, 12.0, 256.0, 48.0, GOLD_BRASS);

        // 第一行：信标标签 + 盾微标 + 数值
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_SERIF_HUD);
        g.setFill(inv ? GOLD_BRIGHT : BONE_TEXT);
        g.fillText(inv ? "信标 · 无敌" : "前哨信标", 26.0, 28.0);

        if (beaconShieldReady) {
            drawCompactTag(g, 102.0, 16.0, 34.0, 14.0, BADGE_BG, ACCENT_TEAL, "盾✓", ACCENT_TEAL);
        } else if (beaconShieldCooldown > 0.05) {
            drawCompactTag(g, 102.0, 16.0, 36.0, 14.0, BADGE_BG, STONE_MUTED,
                    formatOneDecimal(beaconShieldCooldown, "", "s"), GOLD_FAINT);
        }

        g.setTextAlign(TextAlignment.RIGHT);
        g.setFont(FONT_SMALL);
        drawOutlinedText(g, hp + " / " + maxHp, 262.0, 28.0, hpCol, 2.2);

        // 信标血槽
        double barX = 26.0;
        double barW = 236.0;
        g.setFill(TRACK_BG);
        g.fillRect(barX, 34.0, barW, 8.0);
        if (hpRatio > 0.0) {
            g.setFill(hpCol);
            g.fillRect(barX, 34.0, Math.max(4.0, barW * hpRatio), 8.0);
            g.setFill(PURE_WHITE_SOFT);
            g.fillRect(barX, 34.5, Math.max(0.0, barW * hpRatio - 1.0), 2.2);
        }
        g.setStroke(GOLD_DIM);
        g.setLineWidth(0.8);
        g.strokeRect(barX, 34.0, barW, 8.0);

        // 紧贴其下：6px 炼金灰纹温度管（含 40/80 暗金刻痕）
        int ash = Math.max(0, Math.min(100, world.ashMark()));
        Color ashCol = ash >= 100 ? ACCENT_CRIMSON
                : (ash >= ashCriticalThreshold ? ACCENT_CRITICAL
                : (ash >= ashResonanceThreshold ? ACCENT_TEAL : GOLD_BRASS));
        g.setFill(TRACK_BG);
        g.fillRect(barX, 46.0, barW, 6.0);
        if (ash > 0) {
            g.setFill(ashCol);
            g.fillRect(barX, 46.0, Math.max(3.0, barW * (ash / 100.0)), 6.0);
        }
        g.setStroke(GOLD_BRIGHT);
        g.setLineWidth(1.2);
        double t1 = barX + barW * (ashResonanceThreshold / 100.0);
        double t2 = barX + barW * (ashCriticalThreshold / 100.0);
        g.strokeLine(t1, 44.5, t1, 53.5);
        g.strokeLine(t2, 44.5, t2, 53.5);
        if (ash >= 100) {
            double p = 0.55 + 0.45 * Math.sin(elapsedSeconds * 9.0);
            g.setGlobalAlpha(p * hudAlphaScale);
            g.setStroke(ACCENT_CRIMSON);
            g.setLineWidth(1.6);
            g.strokeRect(barX - 1.0, 45.0, barW + 2.0, 8.0);
            g.setGlobalAlpha(hudAlphaScale);
        }

        // 蓝尘菱晶数值（精确中心 320,36 承接飞球，4~5 位数与 Boss 血条左菱角留足 >=35px 间距）
        g.save();
        g.translate(DUST_CENTER_X, DUST_CENTER_Y);
        g.scale(dustScale, dustScale);
        g.translate(-DUST_CENTER_X, -DUST_CENTER_Y);
        Color dustCol = dustScale > 1.04 ? GOLD_BRIGHT : ACCENT_SKY;
        drawTinyDiamond(g, 294.0, DUST_CENTER_Y, 8.0, dustCol);
        drawTinyDiamond(g, 294.0, DUST_CENTER_Y, 4.0, EMBER_WHITE);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_MICRO);
        drawOutlinedText(g, "蓝尘", 308.0, 27.0, BONE_TEXT, 2.2);
        g.setFont(FONT_NUMERIC_MD);
        drawOutlinedText(g, String.valueOf(world.blueDust()), 308.0, 46.0, dustCol, 2.8);
        g.restore();

        // ---- 右上无框衬线波次 + 积分 + 低调 [H] / [F3] ----
        g.setTextAlign(TextAlignment.RIGHT);
        g.setFont(FONT_SERIF_HUD);
        String topRightTitle = tutorialMode
                ? "0-0 前哨战术演练  ·  教学模式"
                : (world.getLevelName() + "  ·  第 " + world.currentWave() + "/" + world.totalWaves() + " 波");
        drawOutlinedText(g, topRightTitle, 1252.0, 26.0, BONE_TEXT, 2.8);

        double guideBtnX = resolveGuideButtonX();
        double scoreRightX = playtestMode ? 1178.0 : 1134.0;
        double modeRightX = playtestMode ? 1116.0 : 1072.0;
        g.setFont(FONT_NUMERIC_LG);
        drawOutlinedText(g, String.valueOf(Math.max(0, world.getScore())), scoreRightX, 53.0, GOLD_BRIGHT, 3.0);
        g.setFont(FONT_MICRO);
        drawOutlinedText(g, resolveModeLabel(world.mode(), isReplaying) + "  ·  SCORE", modeRightX, 50.0, BONE_TEXT, 2.4);

        drawCompactTag(g, guideBtnX, GUIDE_BTN_Y, GUIDE_BTN_W, GUIDE_BTN_H,
                BADGE_BG, GOLD_BRIGHT, "[H]指南", GOLD_DIM);
        if (!playtestMode) {
            drawCompactTag(g, 1216.0, GUIDE_BTN_Y, 36.0, GUIDE_BTN_H,
                    BADGE_BG, hudVisible ? ACCENT_TEAL : STONE_DIM, "F3",
                    hudVisible ? ACCENT_TEAL : GOLD_FAINT);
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

        // 蓄力重砸闪烁警告条
        if (bossCharging) {
            double pulse = 0.65 + 0.35 * Math.sin(elapsedSeconds * 16.0);
            double cp = clamp01(chargeProgress);
            g.setFill(OBSIDIAN_DEEP);
            g.fillRect(bx + 70.0, nextY, bw - 140.0, 18.0);
            g.setFill(ACCENT_CRIMSON);
            g.setGlobalAlpha((0.78 + 0.22 * pulse) * hudAlphaScale);
            g.fillRect(bx + 71.0, nextY + 1.0, (bw - 142.0) * cp, 16.0);
            g.setGlobalAlpha(hudAlphaScale);
            g.setStroke(GOLD_BRIGHT);
            g.setLineWidth(1.2);
            g.strokeRect(bx + 70.0, nextY, bw - 140.0, 18.0);
            g.setFont(FONT_MICRO);
            drawOutlinedText(g, "⚠ 蓄力重砸 · 按 [T] 声波打断", LOGICAL_WIDTH * 0.5, nextY + 12.5, GOLD_BRIGHT, 2.2);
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

        // 轻盈底部暗影渐变托底（彻底取消厚重金属方盒子）
        g.setFill(HAND_SCRIM_GRADIENT);
        g.fillRect(0.0, 560.0, LOGICAL_WIDTH, 160.0);

        // 顶部细暗铜金饰线 + 轻量状态字
        g.setStroke(GOLD_DIM);
        g.setLineWidth(1.0);
        g.strokeLine(345.0, 566.0, 935.0, 566.0);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_SMALL);
        g.setFill(STONE_MUTED);
        g.fillText("牌序 " + hand.size() + "/" + MAX_HAND_SLOTS, 345.0, 561.0);

        // 共鸣晶点
        int pts = Math.max(0, world.ultimatePoints());
        int pipTotal = Math.min(8, ultimatePointsRequired);
        double pipStartX = 432.0;
        for (int i = 0; i < pipTotal; i++) {
            drawTinyDiamond(g, pipStartX + i * 12.0, 557.0, 3.8,
                    i < pts ? GOLD_BRIGHT : STONE_DIM);
        }
        if (pts >= ultimatePointsRequired) {
            g.setFill(GOLD_BRIGHT);
            g.setFont(FONT_MICRO);
            g.fillText("共鸣就绪", pipStartX + pipTotal * 12.0 + 4.0, 561.0);
        }

        g.setTextAlign(TextAlignment.RIGHT);
        g.setFont(FONT_SMALL);
        int dust = world.blueDust();
        int nextCost = world.nextDrawCost();
        g.setFill(dust >= nextCost && hand.size() < MAX_HAND_SLOTS ? GOLD_BRIGHT : STONE_MUTED);
        g.fillText("下抽 " + nextCost + " 尘  ·  [F] 合成", 935.0, 561.0);

        // 第一遍：空槽虚线位与拖出占位
        for (int slot = 0; slot < MAX_HAND_SLOTS; slot++) {
            double x = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
            CardView card = findCardBySlot(hand, slot);
            if (card == null) {
                g.setFill(Color.rgb(10, 14, 18, 0.42));
                g.fillRoundRect(x, CARD_Y + 6.0, CARD_WIDTH, CARD_HEIGHT - 6.0, 6.0, 6.0);
                g.setStroke(GOLD_FAINT);
                g.setLineWidth(1.0);
                g.strokeRoundRect(x, CARD_Y + 6.0, CARD_WIDTH, CARD_HEIGHT - 6.0, 6.0, 6.0);
                g.setTextAlign(TextAlignment.CENTER);
                g.setFont(FONT_WATERMARK);
                g.setFill(Color.rgb(200, 169, 110, 0.16));
                g.fillText(slot < ROMAN_TIERS.length ? ROMAN_TIERS[slot] : String.valueOf(slot + 1),
                        x + CARD_WIDTH * 0.5, CARD_Y + CARD_HEIGHT * 0.56);
            } else if (slot == draggingSlotIndex) {
                g.setStroke(GOLD_BRASS);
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
            if (slot < 0 || slot >= MAX_HAND_SLOTS || slot == draggingSlotIndex || slot == topSlot) {
                continue;
            }
            boolean mergeable = isCardMergeable(hand, card);
            boolean selected = !isReplaying && slot == selectedSlotIndex;
            double lift = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotLift(slot) : 0.0;
            if (selected) {
                lift = Math.min(lift, -10.0);
            }
            double baseScale = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotScale(slot) : 1.0;
            double mergePop = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotMergePop(slot) : 1.0;
            double sheen = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotSheenProgress(slot) : 1.0;
            renderTarotCard(g, card, slot, lift, baseScale * mergePop, sheen,
                    mergeable, mergePulse, elapsedSeconds, selected, false);
        }
        if (topSlot >= 0) {
            CardView topCard = findCardBySlot(hand, topSlot);
            if (topCard != null) {
                double lift = juiceManager != null ? Math.min(-24.0, juiceManager.getHandSlotLift(topSlot)) : -24.0;
                double baseScale = juiceManager != null ? Math.max(1.16, juiceManager.getHandSlotScale(topSlot)) : 1.16;
                double mergePop = juiceManager != null ? juiceManager.getHandSlotMergePop(topSlot) : 1.0;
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
        // 轻微扇形弧度：悬停或选中时自动摆正抬升（+24px，放大 1.16×）
        double fanY = (selected || hovered) ? 0.0 : (offsetFromCenter * offsetFromCenter * 1.4 - 3.0);
        double fanAngle = (selected || hovered) ? 0.0 : (offsetFromCenter * 1.15);

        double cx = baseX + CARD_WIDTH * 0.5;
        double cy = CARD_Y + CARD_HEIGHT * 0.5 + fanY + lift;

        g.save();
        g.translate(cx, cy);
        if (Math.abs(fanAngle) > 0.01) {
            g.rotate(fanAngle);
        }
        g.scale(scale, scale);

        drawTarotCardBody(g, card, slot, mergeable, mergePulse, selected, hovered, false, sheenProgress);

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
                                   double sheenProgress) {
        double halfW = CARD_WIDTH * 0.5;
        double halfH = CARD_HEIGHT * 0.5;
        Color elemCol = elementColor(card.element());
        Color wash = elementWash(card.element());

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

    /** 彻底替代切脚全宽调试横条，以左下紧凑暗金菱形徽章呈现技能冷却/复苏/附魔/AI 状态。 */
    public void renderLowerSkillBar(GraphicsContext g,
                                    LowerPlayerController.LowerHudStatus status,
                                    boolean lowerAutoAssistEnabled,
                                    int blueDust) {
        if (g == null || status == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);
        double y = 558.0;
        boolean arcReady = status.arcWaveCd() <= 0.01 && !status.downed();
        boolean parryReady = status.parryCd() <= 0.01 && !status.downed();
        boolean dashReady = status.dashCd() <= 0.01 && !status.downed();

        drawDiamondSkillBadge(g, 30.0, y, "E", arcReady ? "剑气" : formatOneDecimal(status.arcWaveCd(), "", "s"),
                arcReady ? ACCENT_TEAL : STONE_DIM, arcReady);
        drawDiamondSkillBadge(g, 84.0, y, "C", status.parrying() ? "弹反!" : (parryReady ? "弹反" : formatOneDecimal(status.parryCd(), "", "s")),
                status.parrying() ? GOLD_BRIGHT : (parryReady ? ACCENT_SKY : STONE_DIM), parryReady || status.parrying());
        drawDiamondSkillBadge(g, 140.0, y, "S", status.guaranteedBreakReady() ? "破!" : (dashReady ? "极闪" : formatOneDecimal(status.dashCd(), "", "s")),
                status.guaranteedBreakReady() ? GOLD_BRIGHT : (dashReady ? ACCENT_HP : STONE_DIM), dashReady || status.guaranteedBreakReady());
        drawDiamondSkillBadge(g, 194.0, y, "V", lowerAutoAssistEnabled ? "AI开" : "AI关",
                lowerAutoAssistEnabled ? ACCENT_HP : STONE_MUTED, lowerAutoAssistEnabled);

        // 右侧附魔/复苏微标（左缘 x=244，与 [V] AI开 右缘留出 14px 清晰间隔）
        if (status.downed() && status.revivesExhausted()) {
            boolean canPull = blueDust >= LowerPlayerController.EMERGENCY_REVIVE_DUST_COST;
            drawCompactTag(g, 244.0, y - 9.0, 80.0, 18.0, OBSIDIAN_DEEP,
                    canPull ? GOLD_BRIGHT : ACCENT_CRIMSON,
                    canPull ? "[G]35尘复苏" : "复苏耗尽", canPull ? GOLD_BRIGHT : ACCENT_CRIMSON);
        } else if (status.enchantFormName() != null && !status.enchantFormName().isBlank()) {
            drawCompactTag(g, 244.0, y - 9.0, 82.0, 18.0, OBSIDIAN_DEEP, GOLD_BRIGHT,
                    status.enchantFormName(), GOLD_BRASS);
        } else {
            drawCompactTag(g, 244.0, y - 9.0, 76.0, 18.0, OBSIDIAN_BG, STONE_MUTED,
                    "复苏 " + status.revivesRemaining() + "/" + status.maxRevives(), GOLD_DIM);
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
        g.fillText("抽 取 战 牌", DRAW_BTN_X + 38.0, DRAW_BTN_Y + 25.0);
        g.setFont(FONT_SMALL);
        g.setFill(canDraw ? ACCENT_SKY : ACCENT_CRIMSON);
        g.fillText(handFull ? "手牌已满" : ("耗 " + drawCost + " 蓝尘"), DRAW_BTN_X + 38.0, DRAW_BTN_Y + 43.0);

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

        int pts = world.ultimatePoints();
        boolean canUlt = pts >= ultimatePointsRequired && dust >= ultimateDustCost && !isReplaying;
        boolean ultHover = hitRect(mouseX, mouseY, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H);
        drawOrnateButton(g, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H,
                canUlt ? (ultHover ? OBSIDIAN_HOVER : OBSIDIAN_BG) : OBSIDIAN_DISABLED,
                canUlt ? GOLD_BRIGHT : GOLD_FAINT,
                canUlt ? (0.70 + 0.30 * Math.sin(elapsedSeconds * 5.0)) : 1.0);
        drawKeycap(g, ULT_BTN_X + 10.0, ULT_BTN_Y + 17.0, "R", canUlt ? GOLD_BRIGHT : STONE_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canUlt ? GOLD_BRIGHT : STONE_DIM);
        g.fillText("灰 纹 共 鸣 爆 发", ULT_BTN_X + 40.0, ULT_BTN_Y + 25.0);
        g.setFont(FONT_SMALL);
        g.setFill(canUlt ? BONE_TEXT : STONE_MUTED);
        g.fillText("共鸣 " + pts + "/" + ultimatePointsRequired + "  ·  需 " + ultimateDustCost + " 尘",
                ULT_BTN_X + 40.0, ULT_BTN_Y + 43.0);

        int totalPips = Math.min(6, ultimatePointsRequired);
        for (int i = 0; i < totalPips; i++) {
            double px = ULT_BTN_X + ULT_BTN_W - 18.0 - (totalPips - 1 - i) * 13.0;
            drawTinyDiamond(g, px, ULT_BTN_Y + 21.0, 4.0, i < pts ? GOLD_BRIGHT : STONE_DIM);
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
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);

        boolean available = fixedSonicSkill != null && fixedSonicSkill.isAvailableForBattle(levelId, world);
        boolean ready = available && fixedSonicSkill.isReady() && !isReplaying;
        boolean hover = hitRect(mouseX, mouseY, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H);
        Color sonicRim = ready ? ACCENT_SKY : (available ? GOLD_BRASS : GOLD_FAINT);

        drawOrnateButton(g, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H,
                ready ? (hover ? OBSIDIAN_HOVER : OBSIDIAN_BG) : OBSIDIAN_DISABLED, sonicRim, 1.0);
        if (available && !fixedSonicSkill.isReady()) {
            double ratio = clamp01(fixedSonicSkill.getCooldownRatio());
            g.setFill(COOLDOWN_OVERLAY);
            g.fillRect(SONIC_BTN_X + 1.0, SONIC_BTN_Y + 1.0, (SONIC_BTN_W - 2.0) * ratio, SONIC_BTN_H - 2.0);
        }
        drawKeycap(g, SONIC_BTN_X + 10.0, SONIC_BTN_Y + 17.0, "T", ready ? ACCENT_SKY : STONE_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(ready ? ACCENT_SKY : (available ? BONE_TEXT : STONE_DIM));
        g.fillText("声 波 打 断  ·  12s", SONIC_BTN_X + 40.0, SONIC_BTN_Y + 25.0);
        g.setFont(FONT_SMALL);
        if (!available) {
            g.setFill(STONE_DIM);
            g.fillText("1-3 潮喉现身后解锁", SONIC_BTN_X + 40.0, SONIC_BTN_Y + 43.0);
        } else if (ready) {
            g.setFill(ACCENT_HP);
            g.fillText("已就绪 · 强断蓄力并震碎圆弹", SONIC_BTN_X + 40.0, SONIC_BTN_Y + 43.0);
        } else {
            g.setFill(ACCENT_AMBER);
            g.fillText(formatOneDecimal(fixedSonicSkill.getCooldownRemaining(), "冷却中 · 剩余 ", "s"),
                    SONIC_BTN_X + 40.0, SONIC_BTN_Y + 43.0);
        }

        // 右下灰纹典籍态势栏
        int ash = Math.max(0, Math.min(100, world.ashMark()));
        Color ashColor = ash >= 100 ? ACCENT_CRIMSON
                : (ash >= ashCriticalThreshold ? ACCENT_CRITICAL
                : (ash >= ashResonanceThreshold ? ACCENT_TEAL : GOLD_BRIGHT));
        String ashLabel = ash >= 100 ? "灰纹 100 · 暴走过载"
                : (ash >= ashCriticalThreshold ? ("灰纹 " + ash + " · 临界")
                : (ash >= ashResonanceThreshold ? ("灰纹 " + ash + " · 苔庭共鸣")
                : ("灰纹 " + ash + " · 白垩稳定")));
        drawOrnateButton(g, ASH_CARD_X, ASH_CARD_Y, ASH_CARD_W, ASH_CARD_H, OBSIDIAN_BG,
                ash >= 100 ? ACCENT_CRIMSON : GOLD_DIM, 1.0);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(ashColor);
        g.fillText(ashLabel, ASH_CARD_X + 14.0, ASH_CARD_Y + 25.0);
        g.setFont(FONT_SMALL);
        g.setFill(STONE_MUTED);
        g.fillText("左键放牌 · 右键附魔 · [Tab] 冻结", ASH_CARD_X + 14.0, ASH_CARD_Y + 43.0);

        g.restore();
    }

    // ==================== 4. 辅助浮层（词条、微信息环、战术暂停、换波横幅） ====================

    public void renderAcquiredAugmentsBar(GraphicsContext g, List<TacticalAugmentSystem.Augment> augments) {
        if (g == null || augments == null || augments.isEmpty()) {
            return;
        }
        g.save();
        g.setGlobalAlpha(hudAlphaScale);
        double x = 16.0;
        double y = 66.0;
        int limit = Math.min(6, augments.size());
        for (int i = 0; i < limit; i++) {
            String label = augments.get(i).title;
            double w = Math.max(66.0, estimateVisualUnits(label) * 10.5 + 18.0);
            drawCompactTag(g, x, y, w, 18.0, BADGE_BG, GOLD_BRIGHT, label, GOLD_DIM);
            x += w + 6.0;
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
                enchantHighlight, sheen < 1.0 ? sheen : 1.0);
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
        if (g == null || selectedCard == null || my < 84.0 || my > 530.0) {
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
            g.setStroke(GOLD_BRIGHT);
            g.setLineWidth(1.8);
            g.setLineDashes(MERGE_RING_DASH);
            g.strokeOval(cx - r - 4.0, cy - r - 4.0, (r + 4.0) * 2.0, (r + 4.0) * 2.0);
            g.setLineDashes((double[]) null);
            g.setGlobalAlpha(1.0);
            g.setTextAlign(TextAlignment.CENTER);
            g.setFont(FONT_MICRO);
            drawOutlinedText(g, "F合", cx, cy - r - 7.0, GOLD_BRIGHT, 2.2);
        }
        g.setFill(CURSOR_RING_BG);
        g.fillOval(cx - r, cy - r, r * 2.0, r * 2.0);
        g.setStroke(ringCol);
        g.setLineWidth(1.8);
        g.strokeOval(cx - r, cy - r, r * 2.0, r * 2.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_MICRO);
        String shortTag = switch (selectedCard.element()) {
            case PURIFY_HEAT -> "热";
            case SPORE_SLOW -> "孢";
            case SONIC_STUN -> "声";
            case GALE_KNOCKBACK -> "风";
        };
        drawOutlinedText(g, shortTag + "·" + ROMAN_TIERS[Math.max(0, Math.min(3, selectedCard.level() - 1))],
                cx, cy + 3.5, ringCol, 2.0);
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
        g.fillText("槽位 #" + (pending.slotIndex() + 1) + " · 点击任意分支卡片或按 [1] / [2] 确认最终形态（时间已 0.0x 暂停）",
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
