package com.nwpu.dome.engine;

import com.nwpu.dome.api.CardView;
import com.nwpu.dome.api.EcologyFaction;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameMode;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import javafx.scene.canvas.GraphicsContext;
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
 * 商业级战术 HUD 渲染器（悬浮顶栏胶囊、金属质感手牌托盘、左右战术操作坞、拖拽幽灵卡与慢放暗角）。
 *
 * <p><b>职责：</b>
 * <ul>
 *     <li>顶部四枚悬浮岩青磨砂胶囊：关卡/波次/模式、蓝尘 + 分层信标完整度条、灰纹四段温度条、得分与微弱 {@code [F3]} 徽标；</li>
 *     <li>底部金属质感手牌托盘（严格对齐 {@code CARD_START_X=344, CARD_Y=584, CARD_WIDTH=88, CARD_HEIGHT=112, CARD_GAP=10} 命中区），
 *         内置等级勋章、贴图优先 / 矢量兜底元素徽记、零截断双行自适应卡名、派系底边光条及可合成金色呼吸光环；</li>
 *     <li>左右磨砂岩青战术操作坞与带完整卡名的拖拽预览幽灵卡；</li>
 *     <li>左键拖牌触发 0.2x 战术慢放时的四角冷青渐变暗角与顶部轻巧指示胶囊。</li>
 * </ul>
 * </p>
 *
 * <p><b>性能铁律：</b>全部 {@link Color}、{@link Font}、{@link LinearGradient} 与虚线数组均静态预缓存；
 * 热路径严禁调用 {@code GraphicsContext.setEffect(...)}，零每帧临时集合分配，构造期不依赖 JavaFX 窗口线程。</p>
 */
public final class TacticalHudRenderer {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    // ===== 严格对齐 BattleCanvasView 鼠标命中区的坐标常量 =====
    public static final int MAX_HAND_SLOTS = 6;
    public static final double TRAY_X = 326.0;
    public static final double TRAY_Y = 556.0;
    public static final double TRAY_W = 628.0;
    public static final double TRAY_H = 152.0;

    public static final double CARD_START_X = 344.0;
    public static final double CARD_Y = 584.0;
    public static final double CARD_WIDTH = 88.0;
    public static final double CARD_HEIGHT = 112.0;
    public static final double CARD_GAP = 10.0;

    /** 顶栏右上可点击 [H] 指南按钮命中区域。 */
    public static final double GUIDE_BTN_X = 1146.0;
    public static final double GUIDE_BTN_Y = 26.0;
    public static final double GUIDE_BTN_W = 62.0;
    public static final double GUIDE_BTN_H = 20.0;

    private static final double DRAW_BTN_X = 18.0;
    private static final double DRAW_BTN_Y = 556.0;
    private static final double DRAW_BTN_W = 140.0;
    private static final double DRAW_BTN_H = 72.0;

    private static final double SUPP_BTN_X = 168.0;
    private static final double SUPP_BTN_Y = 556.0;
    private static final double SUPP_BTN_W = 140.0;
    private static final double SUPP_BTN_H = 72.0;

    private static final double ULT_BTN_X = 18.0;
    private static final double ULT_BTN_Y = 636.0;
    private static final double ULT_BTN_W = 290.0;
    private static final double ULT_BTN_H = 68.0;

    private static final double SONIC_BTN_X = 968.0;
    private static final double SONIC_BTN_Y = 556.0;
    private static final double SONIC_BTN_W = 288.0;
    private static final double SONIC_BTN_H = 72.0;

    private static final double ASH_CARD_X = 968.0;
    private static final double ASH_CARD_Y = 636.0;
    private static final double ASH_CARD_W = 288.0;
    private static final double ASH_CARD_H = 68.0;

    // 蓝尘徽标中心对齐 GameJuiceManager.HUD_DUST_TARGET_X/Y (355, 36)
    private static final double DUST_CENTER_X = 355.0;
    private static final double DUST_CENTER_Y = 36.0;

    // 预缓存图标逻辑键名（零每帧字符串拼接）
    private static final String ICON_PURIFY_HEAT = "icons/card_purify_heat.png";
    private static final String ICON_SPORE_SLOW = "icons/card_spore_slow.png";
    private static final String ICON_SONIC_STUN = "icons/card_sonic_stun.png";
    private static final String ICON_GALE_KNOCKBACK = "icons/card_gale_knockback.png";

    // 预缓存色彩常量
    private static final Color CAPSULE_BG = Color.rgb(14, 32, 41, 0.82);
    private static final Color CAPSULE_BG_HOVER = Color.rgb(22, 48, 60, 0.92);
    private static final Color CAPSULE_BG_DISABLED = Color.rgb(12, 22, 28, 0.72);
    private static final Color CAPSULE_RIM = Color.rgb(102, 224, 208, 0.34);
    private static final Color CAPSULE_RIM_SUBTLE = Color.rgb(155, 176, 193, 0.24);
    private static final Color CAPSULE_SHEEN = Color.rgb(255, 255, 255, 0.08);
    private static final Color DIVIDER_LINE = Color.rgb(155, 176, 193, 0.22);

    private static final Color TEXT_MAIN = Color.web("#EDF2F4");
    private static final Color TEXT_SOFT = Color.web("#C9D6DF");
    private static final Color TEXT_MUTED = Color.web("#93A8B8");
    private static final Color TEXT_DIM = Color.rgb(147, 168, 184, 0.50);

    private static final Color ACCENT_TEAL = Color.web("#66E0D0");
    private static final Color ACCENT_AMBER = Color.web("#F3B05A");
    private static final Color ACCENT_SKY = Color.web("#7DD3FC");
    private static final Color ACCENT_GOLD = Color.web("#FFD166");
    private static final Color ACCENT_HP = Color.web("#2EE59D");
    private static final Color ACCENT_DANGER = Color.web("#EF6461");
    private static final Color ACCENT_CRITICAL = Color.web("#FB923C");

    private static final Color FACTION_CHALK = Color.web("#F3B05A");
    private static final Color FACTION_MOSS = Color.web("#66E0D0");
    private static final Color FACTION_NEUTRAL = Color.web("#7DD3FC");

    private static final Color LEVEL_L1_BG = Color.rgb(108, 72, 42, 0.88);
    private static final Color LEVEL_L1_RIM = Color.web("#C68B59");
    private static final Color LEVEL_L2_BG = Color.rgb(56, 68, 84, 0.90);
    private static final Color LEVEL_L2_RIM = Color.web("#CBD5E1");
    private static final Color LEVEL_L3_BG = Color.rgb(98, 72, 18, 0.94);
    private static final Color LEVEL_L3_RIM = Color.web("#FFD166");

    private static final Color TRACK_BG = Color.rgb(6, 14, 20, 0.72);
    private static final Color SLOT_EMPTY_BG = Color.rgb(10, 22, 29, 0.62);
    private static final Color SLOT_EMPTY_RIM = Color.rgb(125, 160, 178, 0.22);
    private static final Color SLOT_DRAG_RIM = Color.rgb(102, 224, 208, 0.55);
    private static final Color CARD_INNER_RIM = Color.rgb(255, 255, 255, 0.12);
    private static final Color COOLDOWN_OVERLAY = Color.rgb(6, 12, 18, 0.62);
    private static final Color MERGE_TAG_BG = Color.rgb(58, 40, 8, 0.92);
    private static final Color BRANCH_TAG_BG = Color.rgb(64, 34, 8, 0.95);
    private static final Color BADGE_PILL_BG = Color.rgb(8, 20, 27, 0.78);
    private static final Color KEYCAP_BG = Color.rgb(6, 15, 21, 0.85);
    private static final Color GHOST_CARD_BG = Color.rgb(14, 32, 41, 0.92);
    private static final Color EMBER_WHITE = Color.rgb(255, 248, 220, 0.96);
    private static final Color SPORE_CORE = Color.rgb(198, 255, 242, 0.95);
    private static final Color SONIC_CORE = Color.rgb(228, 246, 255, 0.95);
    private static final Color GALE_PALE = Color.rgb(218, 244, 255, 0.90);
    private static final Color SLOW_PILL_BG = Color.rgb(10, 26, 35, 0.84);
    private static final Color MERGE_HALO_STROKE = Color.rgb(255, 209, 102, 0.42);
    private static final Color TRAY_TOP_HIGHLIGHT = Color.rgb(160, 238, 228, 0.45);
    private static final Color TRAY_OUTER_RIM = Color.rgb(102, 224, 208, 0.30);
    private static final Color ASH_TICK_COLOR = Color.rgb(237, 242, 244, 0.88);
    private static final Color PIP_OFF_COLOR = Color.rgb(147, 168, 184, 0.24);
    private static final Color HEAT_WASH = Color.rgb(243, 176, 90, 0.14);
    private static final Color SPORE_WASH = Color.rgb(102, 224, 208, 0.14);
    private static final Color SONIC_WASH = Color.rgb(125, 211, 252, 0.14);
    private static final Color GALE_WASH = Color.rgb(255, 209, 102, 0.14);
    private static final Color PURE_WHITE_SOFT = Color.rgb(255, 255, 255, 0.24);
    private static final Color ASH_RIM_CRITICAL = Color.rgb(251, 146, 60, 0.58);
    private static final Color ASH_RIM_OVERLOAD = Color.rgb(239, 68, 68, 0.92);
    private static final Color SLOT_WATERMARK = Color.rgb(147, 168, 184, 0.18);
    private static final Color SPORE_HEX_FILL = Color.rgb(34, 138, 128, 0.75);
    private static final Color SLOW_FRAME_RIM = Color.rgb(102, 224, 208, 0.52);
    private static final Color TEXT_STROKE_INK = Color.rgb(6, 12, 18, 0.94);
    private static final Color CURSOR_RING_BG = Color.rgb(10, 22, 30, 0.80);
    private static final Color FREEZE_SCRIM = Color.rgb(6, 18, 28, 0.38);
    private static final Color MOSS_CORNER_GREEN = Color.rgb(34, 138, 92, 0.34);
    private static final Color MOSS_CORNER_RIM = Color.rgb(74, 222, 128, 0.55);
    private static final Color BANNER_BG = Color.rgb(16, 26, 36, 0.90);
    private static final Color HOSTILE_RED_ACCENT = Color.web("#E5324B");

    // 预缓存渐变（零每帧创建）
    private static final LinearGradient TRAY_BASE_GRADIENT = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(24, 42, 52, 0.92)),
            new Stop(0.28, Color.rgb(14, 28, 37, 0.94)),
            new Stop(1.0, Color.rgb(8, 18, 25, 0.96))
    );
    private static final LinearGradient CARD_FACE_GRADIENT = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(29, 52, 64, 0.96)),
            new Stop(0.55, Color.rgb(16, 33, 43, 0.96)),
            new Stop(1.0, Color.rgb(11, 23, 31, 0.98))
    );
    private static final LinearGradient VIGNETTE_TOP = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(20, 118, 140, 0.30)),
            new Stop(1.0, Color.rgb(20, 118, 140, 0.0))
    );
    private static final LinearGradient VIGNETTE_BOTTOM = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(20, 118, 140, 0.0)),
            new Stop(1.0, Color.rgb(20, 118, 140, 0.30))
    );
    private static final LinearGradient VIGNETTE_LEFT = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(20, 118, 140, 0.32)),
            new Stop(1.0, Color.rgb(20, 118, 140, 0.0))
    );
    private static final LinearGradient VIGNETTE_RIGHT = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(20, 118, 140, 0.0)),
            new Stop(1.0, Color.rgb(20, 118, 140, 0.32))
    );

    // 预缓存虚线数组
    private static final double[] DRAG_SLOT_DASH = {5.0, 4.0};
    private static final double[] MERGE_RING_DASH = {6.0, 4.0};
    private static final LinearGradient BATTLE_VIG_TOP = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(5, 10, 16, 0.36)),
            new Stop(1.0, Color.rgb(5, 10, 16, 0.0))
    );
    private static final LinearGradient BATTLE_VIG_BOTTOM = new LinearGradient(
            0.0, 0.0, 0.0, 1.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(5, 10, 16, 0.0)),
            new Stop(1.0, Color.rgb(5, 10, 16, 0.44))
    );
    private static final LinearGradient BATTLE_VIG_LEFT = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(5, 10, 16, 0.30)),
            new Stop(1.0, Color.rgb(5, 10, 16, 0.0))
    );
    private static final LinearGradient BATTLE_VIG_RIGHT = new LinearGradient(
            0.0, 0.0, 1.0, 0.0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(5, 10, 16, 0.0)),
            new Stop(1.0, Color.rgb(5, 10, 16, 0.30))
    );

    // 预缓存字体常量
    private static final Font FONT_CAPSULE_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13.5);
    private static final Font FONT_CAPSULE_BODY = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 12.5);
    private static final Font FONT_CAPSULE_SMALL = Font.font("Microsoft YaHei UI", 10.5);
    private static final Font FONT_SCORE_LABEL = Font.font("Consolas", FontWeight.BOLD, 10.0);
    private static final Font FONT_SCORE_VALUE = Font.font("Consolas", FontWeight.BOLD, 20.0);
    private static final Font FONT_DUST_VALUE = Font.font("Consolas", FontWeight.BOLD, 18.0);
    private static final Font FONT_MICRO = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 9.5);
    private static final Font FONT_MICRO_BADGE = Font.font("Consolas", FontWeight.BOLD, 10.0);
    private static final Font FONT_LEVEL_BADGE = Font.font("Consolas", FontWeight.BOLD, 10.5);
    private static final Font FONT_CARD_NAME_11 = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11.0);
    private static final Font FONT_CARD_NAME_10 = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 10.0);
    private static final Font FONT_CARD_NAME_95 = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 9.5);
    private static final Font FONT_BTN_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13.5);
    private static final Font FONT_KEYCAP = Font.font("Consolas", FontWeight.BOLD, 11.0);
    private static final Font FONT_SLOW_PILL = Font.font("Consolas", FontWeight.BOLD, 12.0);
    private static final Font FONT_SLOT_WATERMARK = Font.font("Consolas", FontWeight.BOLD, 20.0);

    // 复用的单帧多边形顶点缓冲（零每帧数组分配）
    private final double[] hexX = new double[6];
    private final double[] hexY = new double[6];
    private final double[] flameX = new double[6];
    private final double[] flameY = new double[6];
    private final double[] armorX = new double[8];
    private final double[] armorY = new double[8];

    private final AssetManager assetManager;
    private final int ashResonanceThreshold;
    private final int ashCriticalThreshold;
    private int ultimatePointsRequired;
    private int ultimateDustCost;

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

    /** 运行期动态同步共鸣大招所需点数与蓝尘。 */
    public void setUltimateRequirements(int pointsRequired, int dustCost) {
        this.ultimatePointsRequired = Math.max(1, pointsRequired);
        this.ultimateDustCost = Math.max(0, dustCost);
    }

    // ==================== 1. 顶部四枚悬浮岩青胶囊 ====================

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

        // 胶囊 1：关卡名 + 波次徽标 + 模式胶囊
        drawCapsule(g, 16.0, 12.0, 266.0, 48.0, CAPSULE_BG, CAPSULE_RIM, 1.1);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_CAPSULE_TITLE);
        g.setFill(TEXT_MAIN);
        g.fillText(world.getLevelName(), 28.0, 32.0);

        String modeText = resolveModeLabel(world.mode(), isReplaying);
        Color modeColor = isReplaying ? ACCENT_AMBER : (world.mode() == GameMode.UPPER_ONLY ? ACCENT_SKY : ACCENT_TEAL);
        drawPillTag(g, 212.0, 18.0, 58.0, 18.0, BADGE_PILL_BG, modeColor, modeText, FONT_MICRO);

        // 波次徽标
        String waveText = "波次 " + world.currentWave() + "/" + world.totalWaves();
        drawPillTag(g, 28.0, 39.0, 68.0, 16.0, BADGE_PILL_BG, ACCENT_SKY, waveText, FONT_MICRO);

        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText(compactChapterName(world.getChapterName()), 104.0, 51.0);

        // 胶囊 2：蓝尘数值（中心对齐 355,36 承接磁吸飞球） + 分层信标完整度条
        drawCapsule(g, 294.0, 12.0, 296.0, 48.0, CAPSULE_BG, CAPSULE_RIM, 1.1);

        // 蓝尘区域
        g.save();
        g.translate(DUST_CENTER_X, DUST_CENTER_Y);
        g.scale(dustScale, dustScale);
        g.translate(-DUST_CENTER_X, -DUST_CENTER_Y);
        Color dustColor = dustScale > 1.04 ? ACCENT_GOLD : ACCENT_SKY;
        drawDiamondIcon(g, 318.0, DUST_CENTER_Y, 7.5, dustColor, EMBER_WHITE);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_SCORE_LABEL);
        g.setFill(TEXT_MUTED);
        g.fillText("蓝尘", 332.0, 28.0);
        g.setFont(FONT_DUST_VALUE);
        drawOutlinedText(g, String.valueOf(world.blueDust()), 332.0, 49.0, dustColor, 3.0);
        g.restore();

        // 垂直分隔线
        g.setStroke(DIVIDER_LINE);
        g.setLineWidth(1.0);
        g.strokeLine(414.0, 21.0, 414.0, 51.0);

        // 信标完整度条
        int hp = Math.max(0, world.beaconHp());
        int maxHp = Math.max(1, world.beaconMaxHp());
        double hpRatio = clamp01((double) hp / maxHp);
        boolean inv = world.isBeaconInvincible();
        Color hpColor = inv ? ACCENT_GOLD
                : (hpRatio > 0.55 ? ACCENT_HP : (hpRatio > 0.28 ? ACCENT_AMBER : ACCENT_DANGER));

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(inv ? ACCENT_GOLD : TEXT_SOFT);
        g.fillText(inv ? "信标 [无敌]" : "信标完整度", 424.0, 29.0);
        g.setTextAlign(TextAlignment.RIGHT);
        g.setFont(FONT_CAPSULE_BODY);
        drawOutlinedText(g, hp + "/" + maxHp, 576.0, 29.0, hpColor, 2.4);

        // 信标 10s 自动恢复防流弹蓝盾微标（左移 6px 避免紧贴血量数字）
        if (beaconShieldReady) {
            drawPillTag(g, 482.0, 15.0, 36.0, 15.0, BADGE_PILL_BG, ACCENT_TEAL, "盾✓", FONT_MICRO, ACCENT_TEAL);
        } else if (beaconShieldCooldown > 0.05) {
            drawPillTag(g, 482.0, 15.0, 38.0, 15.0, BADGE_PILL_BG, TEXT_MUTED,
                    formatOneDecimal(beaconShieldCooldown, "", "s"), FONT_MICRO, CAPSULE_RIM_SUBTLE);
        }

        double hpBarX = 424.0;
        double hpBarY = 37.0;
        double hpBarW = 152.0;
        double hpBarH = 12.0;
        g.setFill(TRACK_BG);
        g.fillRoundRect(hpBarX, hpBarY, hpBarW, hpBarH, 6.0, 6.0);
        double fillW = Math.max(hpRatio > 0.0 ? 8.0 : 0.0, hpBarW * hpRatio);
        if (fillW > 0.0) {
            g.setFill(hpColor);
            g.fillRoundRect(hpBarX, hpBarY, fillW, hpBarH, 6.0, 6.0);
            g.setFill(PURE_WHITE_SOFT);
            g.fillRoundRect(hpBarX + 2.0, hpBarY + 2.0, Math.max(0.0, fillW - 4.0), 3.5, 2.0, 2.0);
        }
        g.setStroke(inv ? ACCENT_GOLD : CAPSULE_RIM_SUBTLE);
        g.setLineWidth(inv ? 1.3 : 0.9);
        g.strokeRoundRect(hpBarX, hpBarY, hpBarW, hpBarH, 6.0, 6.0);

        // 胶囊 3：灰纹四段温度条（0-39 稳定 / 40-79 共鸣 / 80-99 临界 / 100 暴走）
        int ash = Math.max(0, Math.min(100, world.ashMark()));
        Color ashColor = ash >= 100 ? ACCENT_DANGER
                : (ash >= ashCriticalThreshold ? ACCENT_CRITICAL
                : (ash >= ashResonanceThreshold ? ACCENT_TEAL : ACCENT_AMBER));
        String ashState = ash >= 100 ? "暴走"
                : (ash >= ashCriticalThreshold ? "临界"
                : (ash >= ashResonanceThreshold ? "共鸣" : "稳定"));
        double ashRimAlpha = ash >= 100 ? (0.65 + 0.35 * Math.sin(elapsedSeconds * 8.0)) : 1.0;
        Color ashRim = ash >= 100 ? ASH_RIM_OVERLOAD
                : (ash >= ashCriticalThreshold ? ASH_RIM_CRITICAL : CAPSULE_RIM);

        drawCapsule(g, 602.0, 12.0, 398.0, 48.0, CAPSULE_BG, ashRim, ash >= ashCriticalThreshold ? 1.5 : 1.1, ashRimAlpha);

        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(TEXT_SOFT);
        g.fillText("灰纹温度", 616.0, 29.0);
        g.setFont(FONT_CAPSULE_BODY);
        drawOutlinedText(g, ash + "/100", 670.0, 29.0, ashColor, 2.4);

        drawPillTag(g, 932.0, 17.0, 54.0, 17.0, BADGE_PILL_BG, ashColor, ashState, FONT_MICRO);

        renderAshTemperatureBar(g, 616.0, 38.0, 370.0, 11.0, ash, ashColor);

        // 胶囊 4：得分 + 微弱 [F3] 提示徽标
        drawCapsule(g, 1012.0, 12.0, 252.0, 48.0, CAPSULE_BG, CAPSULE_RIM, 1.1);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_SCORE_LABEL);
        g.setFill(TEXT_MUTED);
        g.fillText("SCORE", 1028.0, 27.0);
        g.setFont(FONT_SCORE_VALUE);
        drawOutlinedText(g, formatScore(world.getScore()), 1028.0, 49.0, TEXT_MAIN, 3.0);

        drawPillTag(g, GUIDE_BTN_X, GUIDE_BTN_Y, GUIDE_BTN_W, GUIDE_BTN_H,
                BADGE_PILL_BG, ACCENT_TEAL, "[H]指南", FONT_MICRO, CAPSULE_RIM);

        Color f3Color = hudVisible ? ACCENT_TEAL : TEXT_DIM;
        Color f3Border = hudVisible ? ACCENT_TEAL : CAPSULE_RIM_SUBTLE;
        drawPillTag(g, 1216.0, 26.0, 34.0, 20.0, BADGE_PILL_BG, f3Color, "F3", FONT_MICRO_BADGE, f3Border);

        g.restore();
    }

    private void renderAshTemperatureBar(GraphicsContext g,
                                         double x, double y, double w, double h,
                                         int ash, Color activeColor) {
        g.setFill(TRACK_BG);
        g.fillRoundRect(x, y, w, h, 5.5, 5.5);

        // 四段底色微槽：0-40, 40-80, 80-99, 100
        double seg1X = x + w * (ashResonanceThreshold / 100.0);
        double seg2X = x + w * (ashCriticalThreshold / 100.0);
        double seg3X = x + w * 0.96;

        // 填充当前读数
        double fillW = w * (ash / 100.0);
        if (fillW > 0.0) {
            g.setFill(activeColor);
            g.fillRoundRect(x, y, Math.max(6.0, fillW), h, 5.5, 5.5);
            g.setFill(PURE_WHITE_SOFT);
            g.fillRoundRect(x + 2.0, y + 1.5, Math.max(0.0, fillW - 4.0), 3.0, 1.5, 1.5);
        }

        // 40 / 80 / 暴走段刻度线
        g.setStroke(ASH_TICK_COLOR);
        g.setLineWidth(1.4);
        g.strokeLine(seg1X, y - 2.0, seg1X, y + h + 2.0);
        g.strokeLine(seg2X, y - 2.0, seg2X, y + h + 2.0);
        g.setLineWidth(1.0);
        g.setStroke(CAPSULE_RIM_SUBTLE);
        g.strokeLine(seg3X, y + 1.0, seg3X, y + h - 1.0);

        // 指针头高亮
        double markerX = x + fillW;
        g.setFill(TEXT_MAIN);
        g.fillRoundRect(markerX - 2.0, y - 2.5, 4.0, h + 5.0, 2.0, 2.0);

        g.setStroke(CAPSULE_RIM_SUBTLE);
        g.setLineWidth(0.9);
        g.strokeRoundRect(x, y, w, h, 5.5, 5.5);

        // 微型刻度数字 40 / 80
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SCORE_LABEL);
        g.setFill(TEXT_DIM);
        g.fillText(String.valueOf(ashResonanceThreshold), seg1X, y - 7.0);
        g.fillText(String.valueOf(ashCriticalThreshold), seg2X, y - 7.0);
    }

    // ==================== 2. 底部金属质感手牌托盘 ====================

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

        // 托盘主体金属深青渐变斜切装甲底板
        buildArmorPolygon(TRAY_X, TRAY_Y, TRAY_W, TRAY_H, 12.0);
        g.setFill(TRAY_BASE_GRADIENT);
        g.fillPolygon(armorX, armorY, 8);
        g.setStroke(TRAY_OUTER_RIM);
        g.setLineWidth(1.3);
        g.strokePolygon(armorX, armorY, 8);

        // 顶部金属高光分界细线
        g.setStroke(TRAY_TOP_HIGHLIGHT);
        g.setLineWidth(1.4);
        g.strokeLine(TRAY_X + 18.0, TRAY_Y + 1.0, TRAY_X + TRAY_W - 18.0, TRAY_Y + 1.0);
        g.setStroke(DIVIDER_LINE);
        g.setLineWidth(1.0);
        g.strokeLine(TRAY_X + 16.0, TRAY_Y + 24.0, TRAY_X + TRAY_W - 16.0, TRAY_Y + 24.0);

        // 托盘顶部状态条：手牌计数 + 共鸣点数晶点 + 蓝尘/下一抽
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(TEXT_SOFT);
        g.fillText("手牌 " + hand.size() + "/" + MAX_HAND_SLOTS + "·自动归类", TRAY_X + 14.0, TRAY_Y + 16.0);

        // 共鸣点数菱形晶点
        int pts = Math.max(0, world.ultimatePoints());
        g.setFill(TEXT_MUTED);
        g.fillText("共鸣", TRAY_X + 126.0, TRAY_Y + 16.0);
        double pipStartX = TRAY_X + 158.0;
        int pipTotal = Math.min(8, ultimatePointsRequired);
        for (int i = 0; i < pipTotal; i++) {
            double px = pipStartX + i * 13.0;
            boolean lit = i < pts;
            drawTinyDiamond(g, px, TRAY_Y + 12.0, 4.2, lit ? ACCENT_GOLD : PIP_OFF_COLOR);
        }
        if (pts >= ultimatePointsRequired) {
            g.setFill(ACCENT_GOLD);
            g.setFont(FONT_MICRO);
            g.fillText("就绪", pipStartX + pipTotal * 13.0 + 4.0, TRAY_Y + 16.0);
        }

        // 右侧蓝尘 / 下一抽提示
        g.setTextAlign(TextAlignment.RIGHT);
        g.setFont(FONT_CAPSULE_SMALL);
        int dust = world.blueDust();
        int nextCost = world.nextDrawCost();
        boolean affordDraw = dust >= nextCost && hand.size() < MAX_HAND_SLOTS;
        g.setFill(affordDraw ? ACCENT_SKY : TEXT_MUTED);
        g.fillText("蓝尘 " + dust + "  ·  下一抽 " + nextCost, TRAY_X + TRAY_W - 18.0, TRAY_Y + 16.0);

        // 第一遍：绘制空槽位与被拖出槽位的虚线占位框
        for (int slot = 0; slot < MAX_HAND_SLOTS; slot++) {
            double x = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
            CardView card = findCardBySlot(hand, slot);
            if (card == null) {
                g.setFill(SLOT_EMPTY_BG);
                g.fillRoundRect(x, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
                g.setStroke(SLOT_EMPTY_RIM);
                g.setLineWidth(1.0);
                g.strokeRoundRect(x, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
                drawSlotCornerTicks(g, x, CARD_Y, CARD_WIDTH, CARD_HEIGHT, SLOT_EMPTY_RIM);
                g.setTextAlign(TextAlignment.CENTER);
                g.setFont(FONT_SLOT_WATERMARK);
                g.setFill(SLOT_WATERMARK);
                g.fillText(String.valueOf(slot + 1), x + CARD_WIDTH * 0.5, CARD_Y + CARD_HEIGHT * 0.57);
            } else if (slot == draggingSlotIndex) {
                g.setFill(SLOT_EMPTY_BG);
                g.fillRoundRect(x, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
                g.setStroke(SLOT_DRAG_RIM);
                g.setLineWidth(1.4);
                g.setLineDashes(DRAG_SLOT_DASH);
                g.strokeRoundRect(x + 1.0, CARD_Y + 1.0, CARD_WIDTH - 2.0, CARD_HEIGHT - 2.0, 10.0, 10.0);
                g.setLineDashes((double[]) null);
            }
        }

        // 第二遍：绘制未悬停卡牌，最后绘制悬停抬升卡牌确保层级压在最上
        int topSlot = -1;
        double topLift = 0.0;
        for (int i = 0; i < hand.size(); i++) {
            CardView card = hand.get(i);
            int slot = card.slotIndex();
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
                lift = Math.min(lift, -6.0);
            }
            double scale = (!isReplaying && juiceManager != null) ? juiceManager.getHandSlotScale(slot) : 1.0;
            renderCard(g, card, slot, lift, scale, mergeable, mergePulse, elapsedSeconds, selected);
        }
        if (topSlot >= 0) {
            CardView topCard = findCardBySlot(hand, topSlot);
            if (topCard != null) {
                boolean mergeable = isCardMergeable(hand, topCard);
                double lift = juiceManager != null ? juiceManager.getHandSlotLift(topSlot) : 0.0;
                double scale = juiceManager != null ? juiceManager.getHandSlotScale(topSlot) : 1.0;
                renderCard(g, topCard, topSlot, lift, scale, mergeable, mergePulse, elapsedSeconds, true);
            }
        }

        g.restore();
    }

    private void renderCard(GraphicsContext g,
                            CardView card,
                            int slot,
                            double lift,
                            double scale,
                            boolean mergeable,
                            double mergePulse,
                            double elapsedSeconds,
                            boolean hovered) {
        double baseX = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
        double cx = baseX + CARD_WIDTH * 0.5;
        double cy = CARD_Y + CARD_HEIGHT * 0.5 + lift;

        Color elemColor = elementColor(card.element());
        Color elemWash = elementWash(card.element());
        Color factionColor = factionColor(card.faction());

        g.save();
        g.translate(cx, cy);
        g.scale(scale, scale);

        double left = -CARD_WIDTH * 0.5;
        double top = -CARD_HEIGHT * 0.5;

        // 可合成金色呼吸外圈
        if (mergeable) {
            g.setStroke(MERGE_HALO_STROKE);
            g.setLineWidth(3.2 + mergePulse * 2.4);
            g.strokeRoundRect(left - 2.0, top - 2.0, CARD_WIDTH + 4.0, CARD_HEIGHT + 4.0, 11.5, 11.5);
        }

        // 卡面主体渐变
        g.setFill(CARD_FACE_GRADIENT);
        g.fillRoundRect(left, top, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);

        // 顶部元素色洗光
        g.setFill(elemWash);
        g.fillRoundRect(left + 1.0, top + 1.0, CARD_WIDTH - 2.0, 66.0, 9.0, 9.0);

        // 内层细微高光边框
        g.setStroke(CARD_INNER_RIM);
        g.setLineWidth(0.9);
        g.strokeRoundRect(left + 2.5, top + 2.5, CARD_WIDTH - 5.0, CARD_HEIGHT - 5.0, 8.0, 8.0);

        // 主边框：分支待选 / 可合成金脉 / 悬停亮青 / 默认派系元素色
        if (card.awaitingBranchChoice()) {
            g.setStroke(ACCENT_GOLD);
            g.setLineWidth(2.2);
            g.strokeRoundRect(left, top, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
        } else if (mergeable) {
            g.setStroke(ACCENT_GOLD);
            g.setGlobalAlpha(0.58 + 0.40 * mergePulse);
            g.setLineWidth(2.1 + 0.6 * mergePulse);
            g.strokeRoundRect(left, top, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
            g.setGlobalAlpha(1.0);
        } else if (hovered) {
            g.setStroke(ACCENT_TEAL);
            g.setLineWidth(2.2);
            g.strokeRoundRect(left, top, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
        } else {
            g.setStroke(elemColor);
            g.setLineWidth(card.level() >= 3 ? 1.9 : 1.3);
            g.strokeRoundRect(left, top, CARD_WIDTH, CARD_HEIGHT, 10.0, 10.0);
        }

        // 左上等级徽章（L1 铜 / L2 银 / L3 金）
        Color lvlBg = card.level() >= 3 ? LEVEL_L3_BG : (card.level() == 2 ? LEVEL_L2_BG : LEVEL_L1_BG);
        Color lvlRim = card.level() >= 3 ? LEVEL_L3_RIM : (card.level() == 2 ? LEVEL_L2_RIM : LEVEL_L1_RIM);
        drawPillTag(g, left + 5.0, top + 5.0, 24.0, 15.0, lvlBg, lvlRim, "L" + card.level(), FONT_LEVEL_BADGE, lvlRim);

        // 右上角微标：分支 / 可合 / 槽位数字
        if (card.awaitingBranchChoice()) {
            drawPillTag(g, left + CARD_WIDTH - 33.0, top + 5.0, 28.0, 15.0,
                    BRANCH_TAG_BG, ACCENT_GOLD, "分支", FONT_MICRO, ACCENT_GOLD);
        } else if (mergeable) {
            drawPillTag(g, left + CARD_WIDTH - 33.0, top + 5.0, 28.0, 15.0,
                    MERGE_TAG_BG, ACCENT_GOLD, "可合", FONT_MICRO, ACCENT_GOLD);
        } else {
            g.setTextAlign(TextAlignment.RIGHT);
            g.setFont(FONT_MICRO_BADGE);
            g.setFill(TEXT_DIM);
            g.fillText(String.valueOf(slot + 1), left + CARD_WIDTH - 7.0, top + 16.0);
        }

        // 中央元素徽记（优先使用贴图，缺图自动绘制定制几何矢量徽记）
        renderElementEmblem(g, card.element(), 0.0, -9.0, 18.0, elapsedSeconds);

        // 底部完整卡名（零 '...' 截断，智能双行居中排版）
        String[] lines = wrapCardNameLines(card.name());
        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(TEXT_MAIN);
        if (lines.length == 1) {
            Font chosen = chooseLineFont(lines[0], 78.0);
            g.setFont(chosen);
            g.fillText(lines[0], 0.0, 32.0);
        } else {
            g.setFont(chooseLineFont(lines[0], 80.0));
            g.fillText(lines[0], 0.0, 25.0);
            g.setFont(FONT_CARD_NAME_95);
            g.setFill(TEXT_SOFT);
            g.fillText(lines[1], 0.0, 38.0);
        }

        // 底部生态派系发光条
        g.setFill(factionColor);
        g.fillRoundRect(left + 10.0, top + CARD_HEIGHT - 8.5, CARD_WIDTH - 20.0, 4.0, 2.0, 2.0);
        g.setFill(PURE_WHITE_SOFT);
        g.fillRoundRect(left + 18.0, top + CARD_HEIGHT - 8.0, CARD_WIDTH - 36.0, 1.5, 1.0, 1.0);

        g.restore();
    }

    private void renderElementEmblem(GraphicsContext g,
                                     Element element,
                                     double cx,
                                     double cy,
                                     double radius,
                                     double elapsedSeconds) {
        if (assetManager != null) {
            Optional<Image> iconOpt = assetManager.getImage(iconKeyForElement(element));
            if (iconOpt.isPresent()) {
                double size = radius * 2.15;
                g.drawImage(iconOpt.get(), cx - size * 0.5, cy - size * 0.5, size, size);
                return;
            }
        }
        switch (element) {
            case PURIFY_HEAT -> drawFlamePrism(g, cx, cy, radius);
            case SPORE_SLOW -> drawSporeCore(g, cx, cy, radius, elapsedSeconds);
            case SONIC_STUN -> drawSonarEmblem(g, cx, cy, radius, elapsedSeconds);
            case GALE_KNOCKBACK -> drawGaleBlades(g, cx, cy, radius);
        }
    }

    private void drawFlamePrism(GraphicsContext g, double cx, double cy, double r) {
        // 外层棱面火焰
        flameX[0] = cx;
        flameY[0] = cy - r * 1.08;
        flameX[1] = cx + r * 0.72;
        flameY[1] = cy - r * 0.10;
        flameX[2] = cx + r * 0.54;
        flameY[2] = cy + r * 0.76;
        flameX[3] = cx;
        flameY[3] = cy + r * 0.98;
        flameX[4] = cx - r * 0.54;
        flameY[4] = cy + r * 0.76;
        flameX[5] = cx - r * 0.72;
        flameY[5] = cy - r * 0.10;
        g.setFill(ACCENT_AMBER);
        g.fillPolygon(flameX, flameY, 6);

        // 中层暖金棱晶
        flameX[0] = cx;
        flameY[0] = cy - r * 0.62;
        flameX[1] = cx + r * 0.44;
        flameY[1] = cy + r * 0.05;
        flameX[2] = cx + r * 0.28;
        flameY[2] = cy + r * 0.60;
        flameX[3] = cx;
        flameY[3] = cy + r * 0.72;
        flameX[4] = cx - r * 0.28;
        flameY[4] = cy + r * 0.60;
        flameX[5] = cx - r * 0.44;
        flameY[5] = cy + r * 0.05;
        g.setFill(ACCENT_GOLD);
        g.fillPolygon(flameX, flameY, 6);

        // 炽白核心菱晶
        drawTinyDiamond(g, cx, cy + r * 0.22, r * 0.26, EMBER_WHITE);
    }

    private void drawSporeCore(GraphicsContext g, double cx, double cy, double r, double elapsedSeconds) {
        double coreR = r * 0.62;
        for (int i = 0; i < 6; i++) {
            double ang = i * (Math.PI / 3.0) - Math.PI / 6.0;
            hexX[i] = cx + Math.cos(ang) * coreR;
            hexY[i] = cy + Math.sin(ang) * coreR;
        }
        g.setFill(SPORE_HEX_FILL);
        g.fillPolygon(hexX, hexY, 6);
        g.setStroke(ACCENT_TEAL);
        g.setLineWidth(1.8);
        g.strokePolygon(hexX, hexY, 6);

        g.setFill(SPORE_CORE);
        g.fillOval(cx - r * 0.20, cy - r * 0.20, r * 0.40, r * 0.40);

        // 3 颗环绕荧光孢子点
        double orbitR = r * 0.96;
        double baseAng = elapsedSeconds * 0.9;
        for (int i = 0; i < 3; i++) {
            double a = baseAng + i * (Math.PI * 2.0 / 3.0);
            double sx = cx + Math.cos(a) * orbitR;
            double sy = cy + Math.sin(a) * orbitR;
            g.setFill(i == 0 ? SPORE_CORE : ACCENT_TEAL);
            g.fillOval(sx - 3.0, sy - 3.0, 6.0, 6.0);
        }
    }

    private void drawSonarEmblem(GraphicsContext g, double cx, double cy, double r, double elapsedSeconds) {
        double shift = (elapsedSeconds * 1.4) % 1.0;
        g.setStroke(ACCENT_SKY);
        g.setLineWidth(1.9);
        for (int i = 0; i < 3; i++) {
            double ar = r * (0.42 + i * 0.29);
            g.setGlobalAlpha(0.95 - i * 0.24 - shift * 0.12);
            g.strokeArc(cx - ar, cy - ar, ar * 2.0, ar * 2.0, -58.0, 116.0, ArcType.OPEN);
            g.strokeArc(cx - ar, cy - ar, ar * 2.0, ar * 2.0, 122.0, 116.0, ArcType.OPEN);
        }
        g.setGlobalAlpha(1.0);
        // 中心脉冲波核
        g.setFill(SONIC_CORE);
        g.fillOval(cx - 4.0, cy - 4.0, 8.0, 8.0);
        g.setStroke(SONIC_CORE);
        g.setLineWidth(1.4);
        g.strokeLine(cx, cy - r * 0.56, cx, cy + r * 0.56);
    }

    private void drawGaleBlades(GraphicsContext g, double cx, double cy, double r) {
        g.setStroke(GALE_PALE);
        g.setLineWidth(3.2);
        g.strokeArc(cx - r * 0.92, cy - r * 0.72, r * 1.56, r * 1.24, 30.0, 155.0, ArcType.OPEN);
        g.setStroke(ACCENT_GOLD);
        g.setLineWidth(2.6);
        g.strokeArc(cx - r * 0.64, cy - r * 0.50, r * 1.56, r * 1.24, 210.0, 155.0, ArcType.OPEN);
        // 中心气旋尖点
        g.setFill(EMBER_WHITE);
        g.fillOval(cx - 3.0, cy - 3.0, 6.0, 6.0);
    }

    // ==================== 3. 左右磨砂岩青战术操作坞 ====================

    public void renderLeftActionDock(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     double mouseX,
                                     double mouseY,
                                     double elapsedSeconds) {
        renderLeftActionDock(g, world, isReplaying, false, mouseX, mouseY, elapsedSeconds);
    }

    public void renderLeftActionDock(GraphicsContext g,
                                     BattleWorld world,
                                     boolean isReplaying,
                                     boolean lowerAutoAssistEnabled,
                                     double mouseX,
                                     double mouseY,
                                     double elapsedSeconds) {
        renderLeftActionDock(g, world, isReplaying, lowerAutoAssistEnabled, true, mouseX, mouseY, elapsedSeconds);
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

        int dust = world.blueDust();
        int drawCost = world.nextDrawCost();
        boolean handFull = world.handCards().size() >= MAX_HAND_SLOTS;
        boolean canDraw = !handFull && dust >= drawCost && !isReplaying;

        // 抽卡按钮（空手且蓝尘足够时呼吸亮边提醒新手按 Q 抽牌）
        boolean drawHover = hitRect(mouseX, mouseY, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H);
        boolean emptyPrompt = canDraw && world.handCards().isEmpty();
        double drawPulse = 0.62 + 0.38 * Math.sin(elapsedSeconds * 5.2);
        drawCapsule(g, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H,
                canDraw ? (drawHover ? CAPSULE_BG_HOVER : CAPSULE_BG) : CAPSULE_BG_DISABLED,
                canDraw ? (emptyPrompt ? ACCENT_TEAL : ACCENT_SKY) : CAPSULE_RIM_SUBTLE,
                (canDraw && drawHover) || emptyPrompt ? 2.0 : 1.2,
                emptyPrompt ? drawPulse : 1.0);
        drawKeycap(g, DRAW_BTN_X + 12.0, DRAW_BTN_Y + 13.0, "Q", canDraw ? ACCENT_SKY : TEXT_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canDraw ? TEXT_MAIN : TEXT_DIM);
        g.fillText("抽卡", DRAW_BTN_X + 42.0, DRAW_BTN_Y + 29.0);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(canDraw ? ACCENT_SKY : ACCENT_DANGER);
        g.fillText(handFull ? "手牌已满" : ("消耗 " + drawCost + " 蓝尘"), DRAW_BTN_X + 14.0, DRAW_BTN_Y + 55.0);

        // 抑制剂按钮
        int suppCount = world.suppressorCount();
        boolean canSupp = suppCount > 0 && !isReplaying;
        boolean suppHover = hitRect(mouseX, mouseY, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H);
        drawCapsule(g, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H,
                canSupp ? (suppHover ? CAPSULE_BG_HOVER : CAPSULE_BG) : CAPSULE_BG_DISABLED,
                canSupp ? ACCENT_TEAL : CAPSULE_RIM_SUBTLE,
                canSupp && suppHover ? 2.0 : 1.2);
        drawKeycap(g, SUPP_BTN_X + 12.0, SUPP_BTN_Y + 13.0, "X", canSupp ? ACCENT_TEAL : TEXT_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canSupp ? TEXT_MAIN : TEXT_DIM);
        g.fillText("抑制剂", SUPP_BTN_X + 42.0, SUPP_BTN_Y + 29.0);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(canSupp ? ACCENT_TEAL : TEXT_DIM);
        g.fillText("剩余 " + suppCount + " · 降温", SUPP_BTN_X + 14.0, SUPP_BTN_Y + 55.0);

        // 共鸣大招按钮
        int pts = world.ultimatePoints();
        boolean canUlt = pts >= ultimatePointsRequired && dust >= ultimateDustCost && !isReplaying;
        boolean ultHover = hitRect(mouseX, mouseY, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H);
        double ultPulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 5.0);
        drawCapsule(g, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H,
                canUlt ? (ultHover ? CAPSULE_BG_HOVER : CAPSULE_BG) : CAPSULE_BG_DISABLED,
                canUlt ? ACCENT_GOLD : CAPSULE_RIM_SUBTLE, canUlt ? 2.2 : 1.2,
                canUlt ? (0.72 + 0.28 * ultPulse) : 1.0);
        drawKeycap(g, ULT_BTN_X + 12.0, ULT_BTN_Y + 12.0, "R", canUlt ? ACCENT_GOLD : TEXT_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(canUlt ? ACCENT_GOLD : TEXT_DIM);
        g.fillText("灰纹共鸣爆发", ULT_BTN_X + 42.0, ULT_BTN_Y + 28.0);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(canUlt ? TEXT_MAIN : TEXT_MUTED);
        g.fillText("共鸣 " + pts + "/" + ultimatePointsRequired + " · 需 " + ultimateDustCost + " 蓝尘",
                ULT_BTN_X + 14.0, ULT_BTN_Y + 52.0);

        // 地面左侧上方轻量 PC 键鼠提示条（使用下层技能冷却坞时隐藏旧提示条避免双层叠边）
        if (!isReplaying && showHintStrip) {
            if (world.lower() != null && world.lower().active()) {
                drawCapsule(g, 18.0, 524.0, 696.0, 24.0, CAPSULE_BG, CAPSULE_RIM_SUBTLE, 0.95);
                g.setTextAlign(TextAlignment.LEFT);
                g.setFont(FONT_CAPSULE_SMALL);
                g.setFill(TEXT_SOFT);
                g.fillText("[A/D]移  [Space/W]跳  [Shift]冲  [左键/J]斩  [Q]抽  [F]合  [右键牌]速发  [Tab]慢放  [P]暂停",
                        28.0, 540.0);

                Color vColor = lowerAutoAssistEnabled ? ACCENT_HP : TEXT_MUTED;
                Color vBorder = lowerAutoAssistEnabled ? ACCENT_TEAL : CAPSULE_RIM_SUBTLE;
                String vLabel = lowerAutoAssistEnabled ? "[V]阿锈自动:开" : "[V]阿锈自动:关";
                drawPillTag(g, 606.0, 527.0, 100.0, 18.0, BADGE_PILL_BG, vColor, vLabel, FONT_MICRO, vBorder);
            } else {
                drawCapsule(g, 18.0, 524.0, 442.0, 24.0, CAPSULE_BG, CAPSULE_RIM_SUBTLE, 0.95);
                g.setTextAlign(TextAlignment.LEFT);
                g.setFont(FONT_CAPSULE_SMALL);
                g.setFill(TEXT_SOFT);
                g.fillText("[Q]抽  [F]合  [右键牌]速发  [E]抑制  [R]大招  [Tab]慢放  [P]暂停",
                        28.0, 540.0);
            }
        }

        // 右侧微型充能晶点
        int totalPips = Math.min(6, ultimatePointsRequired);
        for (int i = 0; i < totalPips; i++) {
            double px = ULT_BTN_X + ULT_BTN_W - 18.0 - (totalPips - 1 - i) * 14.0;
            drawTinyDiamond(g, px, ULT_BTN_Y + 24.0, 4.4, i < pts ? ACCENT_GOLD : PIP_OFF_COLOR);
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

        // Boss 固定 12s 冷却声波打断按钮
        boolean available = fixedSonicSkill != null && fixedSonicSkill.isAvailableForBattle(levelId, world);
        boolean ready = available && fixedSonicSkill.isReady() && !isReplaying;
        boolean hover = hitRect(mouseX, mouseY, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H);
        Color sonicRim = ready ? ACCENT_SKY : (available ? ACCENT_AMBER : CAPSULE_RIM_SUBTLE);

        drawCapsule(g, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H,
                ready ? (hover ? CAPSULE_BG_HOVER : CAPSULE_BG) : CAPSULE_BG_DISABLED,
                sonicRim, ready ? 2.0 : 1.2);
        if (available && !fixedSonicSkill.isReady()) {
            double ratio = clamp01(fixedSonicSkill.getCooldownRatio());
            g.setFill(COOLDOWN_OVERLAY);
            g.fillRoundRect(SONIC_BTN_X + 1.0, SONIC_BTN_Y + 1.0, (SONIC_BTN_W - 2.0) * ratio, SONIC_BTN_H - 2.0, 11.0, 11.0);
        }

        drawKeycap(g, SONIC_BTN_X + 12.0, SONIC_BTN_Y + 13.0, "T", ready ? ACCENT_SKY : TEXT_DIM);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(ready ? ACCENT_SKY : (available ? TEXT_MAIN : TEXT_DIM));
        g.fillText("声波打断 · 12s", SONIC_BTN_X + 42.0, SONIC_BTN_Y + 29.0);
        g.setFont(FONT_CAPSULE_SMALL);
        if (!available) {
            g.setFill(TEXT_DIM);
            g.fillText("1-3 Boss 关解锁强打断", SONIC_BTN_X + 14.0, SONIC_BTN_Y + 54.0);
        } else if (ready) {
            g.setFill(ACCENT_HP);
            g.fillText("已就绪 · 强打断蓄力", SONIC_BTN_X + 14.0, SONIC_BTN_Y + 54.0);
        } else {
            g.setFill(ACCENT_AMBER);
            g.fillText(formatOneDecimal(fixedSonicSkill.getCooldownRemaining(), "冷却中 · 剩余 ", " 秒"),
                    SONIC_BTN_X + 14.0, SONIC_BTN_Y + 54.0);
        }

        // 灰纹四段态势卡
        int ash = Math.max(0, Math.min(100, world.ashMark()));
        Color ashColor = ash >= 100 ? ACCENT_DANGER
                : (ash >= ashCriticalThreshold ? ACCENT_CRITICAL
                : (ash >= ashResonanceThreshold ? ACCENT_TEAL : ACCENT_HP));
        String ashLabel;
        String ashDesc;
        if (ash >= 100) {
            ashLabel = "灰纹 100 · 暴走过载";
            ashDesc = "快用抑制剂 [X] 或白垩牌降温";
        } else if (ash >= ashCriticalThreshold) {
            ashLabel = "灰纹 " + ash + " · 临界态";
            ashDesc = "高收益高风险 · 警惕暴走";
        } else if (ash >= ashResonanceThreshold) {
            ashLabel = "灰纹 " + ash + " · 共鸣态";
            ashDesc = "苔庭牌增幅 · 听兽预警激活";
        } else {
            ashLabel = "灰纹 " + ash + " · 稳定态";
            ashDesc = "左键放牌 · 右键附魔 · [F]合成";
        }

        double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 5.0);
        drawCapsule(g, ASH_CARD_X, ASH_CARD_Y, ASH_CARD_W, ASH_CARD_H, CAPSULE_BG,
                ash >= 100 ? ASH_RIM_OVERLOAD : ashColor, ash >= 100 ? 2.0 : 1.2,
                ash >= 100 ? (0.68 + 0.32 * pulse) : 1.0);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_BTN_TITLE);
        g.setFill(ashColor);
        g.fillText(ashLabel, ASH_CARD_X + 14.0, ASH_CARD_Y + 26.0);
        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(TEXT_MUTED);
        g.fillText(ashDesc, ASH_CARD_X + 14.0, ASH_CARD_Y + 46.0);

        // 迷你四段进度条
        double barX = ASH_CARD_X + 14.0;
        double barY = ASH_CARD_Y + 54.0;
        double barW = ASH_CARD_W - 28.0;
        g.setFill(TRACK_BG);
        g.fillRoundRect(barX, barY, barW, 6.0, 3.0, 3.0);
        if (ash > 0) {
            g.setFill(ashColor);
            g.fillRoundRect(barX, barY, barW * (ash / 100.0), 6.0, 3.0, 3.0);
        }
        g.setStroke(ASH_TICK_COLOR);
        g.setLineWidth(1.0);
        g.strokeLine(barX + barW * (ashResonanceThreshold / 100.0), barY - 1.0,
                barX + barW * (ashResonanceThreshold / 100.0), barY + 7.0);
        g.strokeLine(barX + barW * (ashCriticalThreshold / 100.0), barY - 1.0,
                barX + barW * (ashCriticalThreshold / 100.0), barY + 7.0);

        g.restore();
    }

    // ==================== 4. 拖拽幽灵卡（完整卡名，零截断） ====================

    /** 绘制已获得的波间战地词条徽标行（位于顶栏下方 y=66）。 */
    public void renderAcquiredAugmentsBar(GraphicsContext g,
                                            List<TacticalAugmentSystem.Augment> augments) {
        if (g == null || augments == null || augments.isEmpty()) {
            return;
        }
        g.save();
        double x = 16.0;
        double y = 66.0;
        int limit = Math.min(8, augments.size());
        for (int i = 0; i < limit; i++) {
            TacticalAugmentSystem.Augment aug = augments.get(i);
            String label = aug.title;
            double w = Math.max(66.0, estimateVisualUnits(label) * 10.5 + 18.0);
            drawPillTag(g, x, y, w, 19.0, BADGE_PILL_BG, ACCENT_GOLD, label, FONT_MICRO, ACCENT_AMBER);
            x += w + 6.0;
            if (x > 1100.0) {
                break;
            }
        }
        g.restore();
    }

    /** 绘制鼠标悬停手牌正上方的直白中文详情气泡（效果 / 灰纹 / 附魔武器形态 / 操作）。 */
    public void renderCardHoverTooltip(GraphicsContext g, CardView card, int slotIndex) {
        if (g == null || card == null || slotIndex < 0 || slotIndex >= MAX_HAND_SLOTS) {
            return;
        }
        double w = 266.0;
        double h = 104.0;
        double cardCenterX = CARD_START_X + slotIndex * (CARD_WIDTH + CARD_GAP) + CARD_WIDTH * 0.5;
        double x = Math.max(16.0, Math.min(LOGICAL_WIDTH - w - 16.0, cardCenterX - w * 0.5));
        double y = CARD_Y - h - 18.0;
        Color accent = elementColor(card.element());

        String effectDesc = switch (card.element()) {
            case PURIFY_HEAT -> "范围高热灼烧 · 融化锈犬/潮喉护盾";
            case SPORE_SLOW -> "范围持续减速 · 创造「破！」暴击窗口";
            case SONIC_STUN -> "范围眩晕打断 · 强断前摇与Boss蓄力";
            case GALE_KNOCKBACK -> "范围击退怪群 · 击落高空闪蛾";
        };
        String enchantDesc = switch (card.element()) {
            case PURIFY_HEAT -> "拖给阿锈 → 烈焰宽刃 (+32射程/+18融甲)";
            case SPORE_SLOW -> "拖给阿锈 → 菌丝吸血刃 (命中+6HP)";
            case SONIC_STUN -> "拖给阿锈 → 音波共振刃 (挥砍射声波)";
            case GALE_KNOCKBACK -> "拖给阿锈 → 旋风突刺枪 (+48射程强击退)";
        };
        String factionTag = switch (card.faction()) {
            case CHALK_PURIFY -> "白垩净化（灰纹降温）";
            case MOSS_SYMBIOSIS -> "苔庭共生（灰纹升温）";
            case NEUTRAL -> "中立通用（灰纹稳态）";
        };

        g.save();
        drawCapsule(g, x, y, w, h, GHOST_CARD_BG, accent, 1.6);
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(FONT_CAPSULE_BODY);
        g.setFill(TEXT_MAIN);
        g.fillText(card.name() + "  L" + card.level(), x + 12.0, y + 21.0);

        g.setFont(FONT_CAPSULE_SMALL);
        g.setFill(factionColor(card.faction()));
        g.fillText(factionTag, x + 12.0, y + 40.0);

        g.setFill(TEXT_SOFT);
        g.fillText(effectDesc, x + 12.0, y + 58.0);
        g.setFill(ACCENT_GOLD);
        g.fillText(enchantDesc, x + 12.0, y + 76.0);
        g.setFill(TEXT_MUTED);
        g.fillText("左拖施放/附魔 · 右键免拖速发 · [F]合成", x + 12.0, y + 94.0);
        g.restore();
    }

    /** 绘制下层先锋技能冷却、极闪破绽、有限复苏与附魔武器形态实时状态坞（y=518..548）。 */
    public void renderLowerSkillBar(GraphicsContext g,
                                    LowerPlayerController.LowerHudStatus status,
                                    boolean lowerAutoAssistEnabled,
                                    int blueDust) {
        if (g == null || status == null) {
            return;
        }
        g.save();
        drawCapsule(g, 18.0, 518.0, 940.0, 30.0, CAPSULE_BG, CAPSULE_RIM_SUBTLE, 1.0);

        double x = 28.0;
        double py = 523.0;
        double ph = 20.0;

        // 1. 普攻 + 剑气 + 弹反 + 极闪（黄金分权键位）
        drawPillTag(g, x, py, 96.0, ph, BADGE_PILL_BG, TEXT_SOFT, "[Space]连斩", FONT_MICRO, CAPSULE_RIM_SUBTLE);
        x += 102.0;

        boolean arcReady = status.arcWaveCd() <= 0.01 && !status.downed();
        String arcLabel = arcReady ? "[E/U]剑气✓" : formatOneDecimal(status.arcWaveCd(), "[E]剑气 ", "s");
        drawPillTag(g, x, py, 108.0, ph, BADGE_PILL_BG, arcReady ? ACCENT_TEAL : TEXT_MUTED, arcLabel, FONT_MICRO,
                arcReady ? ACCENT_TEAL : CAPSULE_RIM_SUBTLE);
        x += 114.0;

        boolean parryReady = status.parryCd() <= 0.01 && !status.downed();
        String parryLabel = status.parrying() ? "[C]弹反中!"
                : (parryReady ? "[C]铁壁弹反✓" : formatOneDecimal(status.parryCd(), "[C]弹反 ", "s"));
        Color parryCol = status.parrying() ? ACCENT_GOLD : (parryReady ? ACCENT_SKY : TEXT_MUTED);
        drawPillTag(g, x, py, 104.0, ph, BADGE_PILL_BG, parryCol, parryLabel, FONT_MICRO, parryCol);
        x += 110.0;

        String dashLabel = status.guaranteedBreakReady() ? "[Shift]破绽就绪!"
                : (status.dashCd() <= 0.01 ? "[Shift]极闪✓" : formatOneDecimal(status.dashCd(), "[Shift] ", "s"));
        Color dashCol = status.guaranteedBreakReady() ? ACCENT_GOLD : (status.dashCd() <= 0.01 ? ACCENT_HP : TEXT_MUTED);
        drawPillTag(g, x, py, 106.0, ph, BADGE_PILL_BG, dashCol, dashLabel, FONT_MICRO, dashCol);
        x += 112.0;

        // 2. 复苏状态 / 耗尽时高亮 [G]35蓝尘拉起
        if (status.downed() && status.revivesExhausted()) {
            boolean canPull = blueDust >= LowerPlayerController.EMERGENCY_REVIVE_DUST_COST;
            drawPillTag(g, x, py, 138.0, ph, BADGE_PILL_BG, canPull ? ACCENT_GOLD : ACCENT_DANGER,
                    canPull ? "[G]35蓝尘紧急拉起!" : "复苏耗尽(需35尘)", FONT_MICRO,
                    canPull ? ACCENT_GOLD : ACCENT_DANGER);
        } else if (status.downed()) {
            drawPillTag(g, x, py, 138.0, ph, BADGE_PILL_BG, ACCENT_AMBER,
                    formatOneDecimal(status.reviveCountdown(), "复苏中 ", "s"), FONT_MICRO, ACCENT_AMBER);
        } else {
            Color revCol = status.revivesRemaining() > 0 ? ACCENT_HP : ACCENT_DANGER;
            drawPillTag(g, x, py, 138.0, ph, BADGE_PILL_BG, revCol,
                    "信标复苏 " + status.revivesRemaining() + "/" + status.maxRevives(), FONT_MICRO, revCol);
        }
        x += 144.0;

        // 3. 附魔武器形态徽标
        String form = status.enchantFormName();
        if (form != null && !form.isBlank()) {
            drawPillTag(g, x, py, 146.0, ph, BADGE_PILL_BG, ACCENT_GOLD,
                    form + " " + formatOneDecimal(status.enchantRemaining(), "", "s"), FONT_MICRO, ACCENT_GOLD);
        } else {
            drawPillTag(g, x, py, 146.0, ph, BADGE_PILL_BG, TEXT_DIM, "右键附魔变形武器", FONT_MICRO, CAPSULE_RIM_SUBTLE);
        }
        x += 152.0;

        // 4. [V] 自动走砍 + [H] 指南
        Color vColor = lowerAutoAssistEnabled ? ACCENT_HP : TEXT_MUTED;
        drawPillTag(g, x, py, 102.0, ph, BADGE_PILL_BG, vColor,
                lowerAutoAssistEnabled ? "[V]阿锈自动:开" : "[V]阿锈自动:关", FONT_MICRO,
                lowerAutoAssistEnabled ? ACCENT_TEAL : CAPSULE_RIM_SUBTLE);
        x += 108.0;

        drawPillTag(g, x, py, 82.0, ph, BADGE_PILL_BG, TEXT_SOFT, "[Tab]冻结 [P]", FONT_MICRO, CAPSULE_RIM_SUBTLE);
        g.restore();
    }

    public void renderDragGhostCard(GraphicsContext g, CardView card, double mouseX, double mouseY) {
        if (g == null || card == null) {
            return;
        }
        String[] lines = wrapCardNameLines(card.name());
        double w = lines.length == 1 ? Math.max(108.0, estimateVisualUnits(lines[0]) * 11.5 + 34.0) : 122.0;
        double h = lines.length == 1 ? 42.0 : 54.0;
        double x = mouseX - w * 0.5;
        double y = mouseY - h * 0.5;
        Color elemColor = elementColor(card.element());

        g.save();
        drawCapsule(g, x, y, w, h, GHOST_CARD_BG, elemColor, 1.8);
        drawPillTag(g, x + 7.0, y + 7.0, 22.0, 14.0,
                card.level() >= 3 ? LEVEL_L3_BG : (card.level() == 2 ? LEVEL_L2_BG : LEVEL_L1_BG),
                card.level() >= 3 ? LEVEL_L3_RIM : (card.level() == 2 ? LEVEL_L2_RIM : LEVEL_L1_RIM),
                "L" + card.level(), FONT_MICRO);

        g.setTextAlign(TextAlignment.LEFT);
        g.setFill(TEXT_MAIN);
        if (lines.length == 1) {
            g.setFont(FONT_CARD_NAME_11);
            g.fillText(lines[0], x + 34.0, y + 24.0);
        } else {
            g.setFont(FONT_CARD_NAME_10);
            g.fillText(lines[0], x + 34.0, y + 20.0);
            g.setFont(FONT_CARD_NAME_95);
            g.setFill(TEXT_SOFT);
            g.fillText(lines[1], x + 34.0, y + 36.0);
        }

        // 底部派系光条
        g.setFill(factionColor(card.faction()));
        g.fillRoundRect(x + 12.0, y + h - 6.0, w - 24.0, 3.0, 1.5, 1.5);
        g.restore();
    }

    // ==================== 5. 战术慢放冷青暗角与顶部胶囊 ====================

    public void renderSlowMotionVignette(GraphicsContext g, double timeScale, double elapsedSeconds) {
        if (g == null) {
            return;
        }
        double pulse = 0.85 + 0.15 * Math.sin(elapsedSeconds * 4.5);
        g.save();

        g.setGlobalAlpha(pulse);
        g.setFill(VIGNETTE_TOP);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, 76.0);
        g.setFill(VIGNETTE_BOTTOM);
        g.fillRect(0.0, LOGICAL_HEIGHT - 76.0, LOGICAL_WIDTH, 76.0);
        g.setFill(VIGNETTE_LEFT);
        g.fillRect(0.0, 0.0, 82.0, LOGICAL_HEIGHT);
        g.setFill(VIGNETTE_RIGHT);
        g.fillRect(LOGICAL_WIDTH - 82.0, 0.0, 82.0, LOGICAL_HEIGHT);
        g.setGlobalAlpha(1.0);

        // 精致细青外框
        g.setGlobalAlpha(pulse);
        g.setStroke(SLOW_FRAME_RIM);
        g.setLineWidth(2.4);
        g.strokeRect(1.2, 1.2, LOGICAL_WIDTH - 2.4, LOGICAL_HEIGHT - 2.4);
        g.setGlobalAlpha(1.0);

        // 顶部居中慢放指示胶囊（位于顶栏下方 y=70）
        double pw = 212.0;
        double ph = 26.0;
        double px = (LOGICAL_WIDTH - pw) * 0.5;
        double py = 70.0;
        drawCapsule(g, px, py, pw, ph, SLOW_PILL_BG, ACCENT_TEAL, 1.2);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_SLOW_PILL);
        g.setFill(ACCENT_TEAL);
        g.fillText(formatTimeScale(timeScale, "TACTICAL SLOW · ", "x"), LOGICAL_WIDTH * 0.5, py + 17.5);

        g.restore();
    }

    // ==================== 辅助方法（零截断换行、合批检查、胶囊绘制） ====================

    /**
     * 将任意中文卡牌名智能拆分为 1 或 2 行，绝不追加 {@code "..."} 或 {@code "…"}。
     */
    public static String[] wrapCardNameLines(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return new String[]{""};
        }
        String name = rawName.trim();

        // 含括号副标题（如：白垩焚天矩阵(净化爆发)）优先按括号分行，保留完整信息
        int openParen = name.indexOf('(');
        if (openParen < 0) {
            openParen = name.indexOf('（');
        }
        if (openParen > 0 && openParen < name.length() - 1) {
            String main = name.substring(0, openParen).trim();
            String sub = name.substring(openParen).trim();
            return new String[]{main, sub};
        }

        // 单行放得下则居中显示
        if (estimateVisualUnits(name) <= 7.6) {
            return new String[]{name};
        }

        // 否则尝试按空格拆分
        int spaceIdx = name.lastIndexOf(' ');
        if (spaceIdx > 0 && spaceIdx < name.length() - 1) {
            String left = name.substring(0, spaceIdx).trim();
            String right = name.substring(spaceIdx + 1).trim();
            if (estimateVisualUnits(left) <= 8.0 && estimateVisualUnits(right) <= 8.0) {
                return new String[]{left, right};
            }
        }

        // 最终兜底：按视觉长度均衡拆成两行
        int mid = (name.length() + 1) / 2;
        return new String[]{name.substring(0, mid), name.substring(mid)};
    }

    private static Font chooseLineFont(String line, double maxWidthPx) {
        double units = estimateVisualUnits(line);
        if (units * 11.2 <= maxWidthPx) {
            return FONT_CARD_NAME_11;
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
        int id = candidate.cardDefId();
        int slot = candidate.slotIndex();
        int lvl = candidate.level();
        for (int i = 0; i < hand.size(); i++) {
            CardView other = hand.get(i);
            if (other != null
                    && other.slotIndex() != slot
                    && !other.awaitingBranchChoice()
                    && other.cardDefId() == id
                    && other.level() == lvl) {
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

    private static void drawCapsule(GraphicsContext g,
                                    double x, double y, double w, double h,
                                    Color fill, Color rim, double lineWidth) {
        drawCapsule(g, x, y, w, h, fill, rim, lineWidth, 1.0);
    }

    private static void drawCapsule(GraphicsContext g,
                                    double x, double y, double w, double h,
                                    Color fill, Color rim, double lineWidth, double rimAlpha) {
        double cut = Math.min(9.0, Math.min(w, h) * 0.24);
        double[] ax = new double[8];
        double[] ay = new double[8];
        fillArmorCoords(ax, ay, x, y, w, h, cut);
        g.setFill(fill);
        g.fillPolygon(ax, ay, 8);
        // 顶部柔和磨砂高光带
        g.setFill(CAPSULE_SHEEN);
        g.fillRect(x + cut, y + 1.5, Math.max(0.0, w - cut * 2.0), Math.min(9.0, h * 0.24));
        g.setGlobalAlpha(rimAlpha);
        g.setStroke(rim);
        g.setLineWidth(lineWidth);
        g.strokePolygon(ax, ay, 8);
        g.setGlobalAlpha(1.0);
    }

    private void buildArmorPolygon(double x, double y, double w, double h, double cut) {
        fillArmorCoords(armorX, armorY, x, y, w, h, cut);
    }

    private static void fillArmorCoords(double[] ax, double[] ay,
                                        double x, double y, double w, double h, double cut) {
        ax[0] = x + cut;
        ay[0] = y;
        ax[1] = x + w - cut;
        ay[1] = y;
        ax[2] = x + w;
        ay[2] = y + cut;
        ax[3] = x + w;
        ay[3] = y + h - cut;
        ax[4] = x + w - cut;
        ay[4] = y + h;
        ax[5] = x + cut;
        ay[5] = y + h;
        ax[6] = x;
        ay[6] = y + h - cut;
        ax[7] = x;
        ay[7] = y + cut;
    }

    private static void drawOutlinedText(GraphicsContext g, String text, double x, double y,
                                         Color fill, double strokeWidth) {
        g.setStroke(TEXT_STROKE_INK);
        g.setLineWidth(strokeWidth);
        g.strokeText(text, x, y);
        g.setFill(fill);
        g.fillText(text, x, y);
    }

    /** A7: 战场与 HUD 之间的轻量径向暗角压边（纯 SRC_OVER）。 */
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

    /** A4: 灰纹 >= 70（苔庭共生）屏幕四角柔和暗绿菌丝暗角。 */
    public void renderMossSymbiosisCorners(GraphicsContext g, int ashMark, double elapsedSeconds) {
        if (g == null || ashMark < 70) {
            return;
        }
        double pulse = 0.65 + 0.35 * Math.sin(elapsedSeconds * 3.4);
        g.save();
        g.setGlobalAlpha(pulse);
        g.setStroke(MOSS_CORNER_GREEN);
        g.setLineWidth(14.0);
        g.strokeLine(0.0, 0.0, 120.0, 0.0);
        g.strokeLine(0.0, 0.0, 0.0, 120.0);
        g.strokeLine(LOGICAL_WIDTH, 0.0, LOGICAL_WIDTH - 120.0, 0.0);
        g.strokeLine(LOGICAL_WIDTH, 0.0, LOGICAL_WIDTH, 120.0);
        g.strokeLine(0.0, LOGICAL_HEIGHT, 120.0, LOGICAL_HEIGHT);
        g.strokeLine(0.0, LOGICAL_HEIGHT, 0.0, LOGICAL_HEIGHT - 120.0);
        g.strokeLine(LOGICAL_WIDTH, LOGICAL_HEIGHT, LOGICAL_WIDTH - 120.0, LOGICAL_HEIGHT);
        g.strokeLine(LOGICAL_WIDTH, LOGICAL_HEIGHT, LOGICAL_WIDTH, LOGICAL_HEIGHT - 120.0);
        g.setStroke(MOSS_CORNER_RIM);
        g.setLineWidth(2.0);
        g.strokeLine(4.0, 4.0, 52.0, 4.0);
        g.strokeLine(4.0, 4.0, 4.0, 52.0);
        g.strokeLine(LOGICAL_WIDTH - 4.0, 4.0, LOGICAL_WIDTH - 52.0, 4.0);
        g.strokeLine(LOGICAL_WIDTH - 4.0, 4.0, LOGICAL_WIDTH - 4.0, 52.0);
        g.restore();
    }

    /** A3: 紧贴光标旁的微信息环（当前选中牌/就绪青或灰/有 1→2 可合对子时闪烁琥珀虚线 [F]）。 */
    public void renderCursorMicroRing(GraphicsContext g,
                                      double mx, double my,
                                      CardView selectedCard,
                                      boolean hasSafeMergePair,
                                      double elapsedSeconds) {
        if (g == null || my >= 548.0) {
            return;
        }
        double cx = Math.min(LOGICAL_WIDTH - 64.0, Math.max(54.0, mx + 26.0));
        double cy = Math.min(520.0, Math.max(76.0, my - 22.0));
        double r = 18.0;
        Color ringCol = selectedCard != null ? elementColor(selectedCard.element()) : TEXT_DIM;

        g.save();
        if (hasSafeMergePair) {
            double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 10.0);
            g.setGlobalAlpha(pulse);
            g.setStroke(ACCENT_GOLD);
            g.setLineWidth(2.0);
            g.setLineDashes(MERGE_RING_DASH);
            g.strokeOval(cx - r - 4.0, cy - r - 4.0, (r + 4.0) * 2.0, (r + 4.0) * 2.0);
            g.setLineDashes((double[]) null);
            g.setGlobalAlpha(1.0);
            g.setTextAlign(TextAlignment.CENTER);
            g.setFont(FONT_MICRO);
            drawOutlinedText(g, "F合", cx, cy - r - 7.0, ACCENT_GOLD, 2.4);
        }
        g.setFill(CURSOR_RING_BG);
        g.fillOval(cx - r, cy - r, r * 2.0, r * 2.0);
        g.setStroke(ringCol);
        g.setLineWidth(2.0);
        g.strokeOval(cx - r, cy - r, r * 2.0, r * 2.0);
        g.setTextAlign(TextAlignment.CENTER);
        if (selectedCard != null) {
            g.setFont(FONT_MICRO);
            String shortTag = switch (selectedCard.element()) {
                case PURIFY_HEAT -> "热";
                case SPORE_SLOW -> "孢";
                case SONIC_STUN -> "声";
                case GALE_KNOCKBACK -> "风";
            };
            drawOutlinedText(g, shortTag + "L" + selectedCard.level(), cx, cy + 3.5, ringCol, 2.0);
        } else {
            g.setFont(FONT_MICRO);
            g.setFill(TEXT_DIM);
            g.fillText("空", cx, cy + 3.5);
        }
        g.restore();
    }

    /** A3: Tab 0.0x 战术冻结暂停期间展开全部手牌完整说明。 */
    public void renderTacticalPauseOverlay(GraphicsContext g,
                                           BattleWorld world,
                                           int selectedSlot,
                                           boolean hasLevel2Pair,
                                           double elapsedSeconds) {
        if (g == null || world == null) {
            return;
        }
        g.save();
        g.setFill(FREEZE_SCRIM);
        g.fillRect(0.0, 0.0, LOGICAL_WIDTH, LOGICAL_HEIGHT);

        double pulse = 0.72 + 0.28 * Math.sin(elapsedSeconds * 5.0);
        g.setStroke(ACCENT_TEAL);
        g.setGlobalAlpha(pulse);
        g.setLineWidth(3.0);
        g.strokeRect(2.0, 2.0, LOGICAL_WIDTH - 4.0, LOGICAL_HEIGHT - 4.0);
        g.setGlobalAlpha(1.0);

        String banner = hasLevel2Pair
                ? "战术冻结部署 (0.0x)  ·  检测到 2→3 级分支合成，按 [F] 或拖牌触发  ·  [Tab] 恢复"
                : "战术冻结部署 (0.0x)  ·  左键战场直接施法并恢复 / 右键附魔阿锈 / [F] 合成  ·  [Tab] 恢复";
        double bw = hasLevel2Pair ? 690.0 : 660.0;
        double bx = (LOGICAL_WIDTH - bw) * 0.5;
        drawCapsule(g, bx, 108.0, bw, 36.0, SLOW_PILL_BG, ACCENT_TEAL, 1.8, 1.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_CAPSULE_BODY);
        drawOutlinedText(g, banner, LOGICAL_WIDTH * 0.5, 131.0, ACCENT_TEAL, 2.4);

        List<CardView> hand = world.handCards();
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            int slot = c.slotIndex();
            if (slot < 0 || slot >= MAX_HAND_SLOTS) {
                continue;
            }
            double cx = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP) - 4.0;
            double cw = CARD_WIDTH + 8.0;
            double ch = 116.0;
            double cy = 394.0;
            Color accent = elementColor(c.element());
            drawCapsule(g, cx, cy, cw, ch, GHOST_CARD_BG, slot == selectedSlot ? ACCENT_GOLD : accent,
                    slot == selectedSlot ? 2.2 : 1.3, 1.0);
            g.setTextAlign(TextAlignment.LEFT);
            g.setFont(FONT_MICRO);
            g.setFill(accent);
            g.fillText("L" + c.level() + " #" + (slot + 1), cx + 8.0, cy + 15.0);
            g.setFill(TEXT_MAIN);
            String[] lines = wrapCardNameLines(c.name());
            g.fillText(lines[0], cx + 8.0, cy + 31.0);
            if (lines.length > 1) {
                g.fillText(lines[1], cx + 8.0, cy + 44.0);
            }
            g.setFill(TEXT_SOFT);
            String eff = switch (c.element()) {
                case PURIFY_HEAT -> "灼烧破甲";
                case SPORE_SLOW -> "减速破绽";
                case SONIC_STUN -> "眩晕消弹";
                case GALE_KNOCKBACK -> "击退反圆弹";
            };
            g.fillText("效果:" + eff, cx + 8.0, cy + 61.0);
            String morph = switch (c.element()) {
                case PURIFY_HEAT -> "烈焰宽刃";
                case SPORE_SLOW -> "菌丝吸血";
                case SONIC_STUN -> "音波共振";
                case GALE_KNOCKBACK -> "旋风突刺";
            };
            g.setFill(ACCENT_GOLD);
            g.fillText("附魔:" + morph, cx + 8.0, cy + 78.0);
            g.setFill(TEXT_MUTED);
            g.fillText(c.awaitingBranchChoice() ? "待选分支!" : "右键直接附魔", cx + 8.0, cy + 100.0);
        }
        g.restore();
    }

    /** A3: 换波 / 精英入场 / Boss 转阶段 0.9s 紧凑战术横幅（不挡落点预警）。 */
    public void renderWaveAlertBanner(GraphicsContext g, String title, double progress01) {
        if (g == null || title == null || title.isBlank()) {
            return;
        }
        double alpha = progress01 < 0.15 ? (progress01 / 0.15)
                : (progress01 > 0.80 ? Math.max(0.0, (1.0 - progress01) / 0.20) : 1.0);
        double slideY = (1.0 - Math.min(1.0, progress01 / 0.18)) * -20.0;
        double bw = Math.max(260.0, Math.min(540.0, estimateVisualUnits(title) * 14.0 + 64.0));
        double bx = (LOGICAL_WIDTH - bw) * 0.5;
        double by = 74.0 + slideY;
        boolean urgent = title.contains("精英") || title.contains("潮喉") || title.contains("沙潮");
        Color accent = urgent ? HOSTILE_RED_ACCENT : ACCENT_GOLD;

        g.save();
        g.setGlobalAlpha(alpha);
        drawCapsule(g, bx, by, bw, 34.0, BANNER_BG, accent, 1.8, 1.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_BTN_TITLE);
        drawOutlinedText(g, title, LOGICAL_WIDTH * 0.5, by + 22.0, accent, 2.8);
        g.restore();
    }

    private static void drawPillTag(GraphicsContext g,
                                    double x, double y, double w, double h,
                                    Color bg, Color textColor, String text, Font font) {
        drawPillTag(g, x, y, w, h, bg, textColor, text, font, textColor);
    }

    private static void drawPillTag(GraphicsContext g,
                                    double x, double y, double w, double h,
                                    Color bg, Color textColor, String text, Font font, Color borderColor) {
        g.save();
        g.setFill(bg);
        g.fillRoundRect(x, y, w, h, h * 0.5, h * 0.5);
        g.setStroke(borderColor);
        g.setLineWidth(0.9);
        g.strokeRoundRect(x, y, w, h, h * 0.5, h * 0.5);
        g.setFont(font);
        g.setFill(textColor);
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(text, x + w * 0.5, y + h * 0.72);
        g.restore();
    }

    private static void drawKeycap(GraphicsContext g, double x, double y, String key, Color accent) {
        g.save();
        g.setFill(KEYCAP_BG);
        g.fillRoundRect(x, y, 22.0, 22.0, 5.0, 5.0);
        g.setStroke(accent);
        g.setLineWidth(1.1);
        g.strokeRoundRect(x, y, 22.0, 22.0, 5.0, 5.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_KEYCAP);
        g.setFill(accent);
        g.fillText(key, x + 11.0, y + 15.0);
        g.restore();
    }

    private static void drawSlotCornerTicks(GraphicsContext g, double x, double y, double w, double h, Color color) {
        double arm = 8.0;
        g.setStroke(color);
        g.setLineWidth(1.2);
        g.strokeLine(x + 4.0, y + 4.0, x + 4.0 + arm, y + 4.0);
        g.strokeLine(x + 4.0, y + 4.0, x + 4.0, y + 4.0 + arm);
        g.strokeLine(x + w - 4.0, y + h - 4.0, x + w - 4.0 - arm, y + h - 4.0);
        g.strokeLine(x + w - 4.0, y + h - 4.0, x + w - 4.0, y + h - 4.0 - arm);
    }

    private static void drawDiamondIcon(GraphicsContext g,
                                        double cx, double cy, double r,
                                        Color outer, Color inner) {
        drawTinyDiamond(g, cx, cy, r, outer);
        drawTinyDiamond(g, cx, cy, r * 0.48, inner);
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

    private static String iconKeyForElement(Element element) {
        return switch (element) {
            case PURIFY_HEAT -> ICON_PURIFY_HEAT;
            case SPORE_SLOW -> ICON_SPORE_SLOW;
            case SONIC_STUN -> ICON_SONIC_STUN;
            case GALE_KNOCKBACK -> ICON_GALE_KNOCKBACK;
        };
    }

    private static Color elementColor(Element element) {
        return switch (element) {
            case PURIFY_HEAT -> ACCENT_AMBER;
            case SPORE_SLOW -> ACCENT_TEAL;
            case SONIC_STUN -> ACCENT_SKY;
            case GALE_KNOCKBACK -> ACCENT_GOLD;
        };
    }

    private static Color elementWash(Element element) {
        return switch (element) {
            case PURIFY_HEAT -> HEAT_WASH;
            case SPORE_SLOW -> SPORE_WASH;
            case SONIC_STUN -> SONIC_WASH;
            case GALE_KNOCKBACK -> GALE_WASH;
        };
    }

    private static Color factionColor(EcologyFaction faction) {
        return switch (faction) {
            case CHALK_PURIFY -> FACTION_CHALK;
            case MOSS_SYMBIOSIS -> FACTION_MOSS;
            case NEUTRAL -> FACTION_NEUTRAL;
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

    private static String compactChapterName(String chapter) {
        if (chapter == null || chapter.isBlank()) {
            return "";
        }
        int colon = chapter.indexOf('：');
        if (colon < 0) {
            colon = chapter.indexOf(':');
        }
        return colon >= 0 && colon < chapter.length() - 1 ? chapter.substring(colon + 1).trim() : chapter;
    }

    private static String formatScore(int score) {
        return String.valueOf(Math.max(0, score));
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
