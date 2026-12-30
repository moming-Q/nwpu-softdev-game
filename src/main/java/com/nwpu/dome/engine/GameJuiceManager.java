package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EnemyView;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * 《地穹之上》PC 键鼠端打击感与视觉爆发统一管理器（Game Juice Manager）。
 *
 * <p><b>职责：</b>
 * 统一调度分层顿帧（Hitstop）、Trauma² 衰减相机震屏、受击弹性挤压拉伸与闪白计时、
 * 抛物线弹跳伤害飘字、倾斜 {@code -16°} 的「破！」印章、径向冲击波环、
 * 死亡磁吸二次贝塞尔蓝尘飞球、三段附魔弯月刀光、冲刺残影、弹簧手牌悬停动画、
 * 拖牌脉冲贝塞尔瞄准弧线与范围敌人预瞄高亮框，并通过 {@link #bindToEventBus(EventBus)}
 * 一键订阅战斗事件总线实现零侵入联动。
 * </p>
 *
 * <p><b>设计原因：</b>
 * 所有表现层随机性均收口到独立的 {@code visualRandom}，绝不污染核心战斗与回放的确定性种子；
 * 全部高频短命特效（飘字、印章、冲击波、蓝尘飞球、刀光、残影、挤压状态）均经由 {@link ObjectPool}
 * 预热复用，过期时执行 O(1) 尾部交换删除并归还对象池，确保同屏爆发场景零 GC 尖刺。
 * 渲染热路径严禁调用 {@code GraphicsContext.setEffect(...)}，所有 {@link Color}、{@link Font}、
 * 虚线样式数组均静态预缓存，构造期不触碰任何 JavaFX Toolkit 资源，无头单测可直接运行。
 * </p>
 *
 * <p><b>答辩怎么讲：</b>
 * “打击感看似玄学，其实是一套可量化、零侵入的事件驱动表现管线：
 * 轻击 2 帧 / 大招 4 帧 / 破绽 6 帧分层顿帧配合 Trauma² 平方衰减震屏，
 * 所有飘字与贝塞尔蓝尘飞球全部走对象池复用（支持实时读取复用率），
 * 并且完全独立于模拟随机数，因此不会破坏回放一致性。”
 * </p>
 */
public final class GameJuiceManager {

    /** 轻击近战顿帧时长（2 帧 @ 60Hz）。 */
    public static final double HITSTOP_LIGHT = 2.0 / 60.0;
    /** 范围大招重击顿帧时长（4 帧 @ 60Hz）。 */
    public static final double HITSTOP_HEAVY = 4.0 / 60.0;
    /** 触发「破！」双倍重击顿帧时长（6 帧 @ 60Hz）。 */
    public static final double HITSTOP_BREAK = 6.0 / 60.0;
    /** L3 满级法术爆发顿帧时长（0.06s）。 */
    public static final double HITSTOP_L3_BURST = 0.06;
    /** L3 满级真名宣召微特写横幅时长（0.34s）。 */
    public static final double L3_BANNER_DURATION = 0.34;
    /** 阿锈受击屏幕四周暗红微闪时长（0.24s）。 */
    public static final double PLAYER_HURT_FLASH_DURATION = 0.24;
    /** 阿锈受击纯白闪帧时长（0.10s）。 */
    public static final double PLAYER_HIT_WHITE_DURATION = 0.10;
    /** 3 主题全屏大招专属动态主图演出时长（0.80s）。 */
    public static final double ULTIMATE_THEME_VFX_DURATION = 0.80;
    /** Boss 蓄力大招演出时长（0.72s：猩红剑气由剑脊向两侧层层蔓延）。 */
    public static final double BOSS_ULT_BEAM_DURATION = 0.72;
    /** Boss 大招“剑气蔓延”扇形层数（奇数中心对称，覆盖 Boss 全身高度）。 */
    public static final int BOSS_ULT_SWORD_QI_LAYERS = 7;
    /** COMBO 连击维持窗口（秒）。 */
    public static final double COMBO_WINDOW_SECONDS = 2.5;

    /** 顶部蓝尘 HUD 图标磁吸终点 X 坐标（逻辑分辨率 1280×720，与 Boss 魂系血条左端保持充裕留白）。 */
    public static final double HUD_DUST_TARGET_X = 320.0;
    /** 顶部蓝尘 HUD 图标磁吸终点 Y 坐标（逻辑分辨率 1280×720）。 */
    public static final double HUD_DUST_TARGET_Y = 36.0;

    // 震屏、重力、飞球与手牌交互常量
    private static final double MAX_SHAKE_OFFSET = 18.0;
    private static final double TRAUMA_DECAY_PER_SEC = 1.9;
    private static final double POPUP_GRAVITY = 520.0;
    private static final double POPUP_LIFE_NORMAL = 0.78;
    private static final double POPUP_LIFE_CRIT = 0.96;
    private static final double STAMP_LIFE = 0.62;
    private static final double DUST_SCATTER_DURATION = 0.16;
    private static final double DUST_HOMING_DURATION = 0.42;
    private static final double DUST_TOTAL_DURATION = DUST_SCATTER_DURATION + DUST_HOMING_DURATION;
    private static final double DUST_HUD_POP_SCALE = 1.28;
    private static final double AFTERIMAGE_LIFE = 0.22;
    private static final int HAND_SLOT_COUNT = 6;
    private static final double HAND_HOVER_LIFT = -24.0;
    private static final double HAND_HOVER_SCALE = 1.16;
    private static final double HAND_SHEEN_DURATION = 0.48;
    private static final double SQUASH_INIT_X = 0.80;
    private static final double SQUASH_INIT_Y = 1.22;
    private static final double SQUASH_FLASH_SEC = 0.07;
    private static final double MAX_DT_STEP = 0.10;
    private static final double SCREEN_CENTER_X = 640.0;
    private static final double SCREEN_CENTER_Y = 360.0;

    // 预缓存颜色常量
    private static final Color COLOR_SHADOW = Color.rgb(0, 0, 0, 0.78);
    private static final Color COLOR_PURE_WHITE = Color.rgb(255, 255, 255, 1.0);
    private static final Color COLOR_CRIT_GOLD = Color.web("#FFD166");
    private static final Color COLOR_CYAN_ACCENT = Color.web("#66E0D0");
    private static final Color COLOR_PURIFY_AMBER = Color.web("#F3B05A");
    private static final Color COLOR_SONIC_SKY = Color.web("#7DD3FC");
    private static final Color COLOR_GALE_GOLD = Color.web("#FFD166");
    private static final Color COLOR_DEFAULT_STEEL = Color.web("#E2F1F8");
    private static final Color COLOR_POLARITY_WHITE = Color.web("#E2FAFF");
    private static final Color COLOR_POLARITY_MOSS = Color.web("#4ADE80");
    private static final Color COLOR_TEXT_STROKE = Color.rgb(7, 14, 20, 0.94);
    private static final Color COLOR_DANGER_RED = Color.web("#EF6461");
    private static final Color COLOR_DUST_CORE = Color.rgb(228, 255, 255, 1.0);
    private static final Color COLOR_DUST_HALO = Color.rgb(102, 224, 208, 0.48);
    private static final Color COLOR_DUST_TRAIL = Color.rgb(125, 211, 252, 0.36);
    private static final Color COLOR_STAMP_BG_CYAN = Color.rgb(10, 26, 36, 0.92);
    private static final Color COLOR_STAMP_BG_AMBER = Color.rgb(34, 18, 10, 0.92);
    private static final Color COLOR_AFTERIMAGE_FILL = Color.rgb(94, 234, 212, 0.45);
    private static final Color COLOR_AFTERIMAGE_VISOR = Color.rgb(230, 255, 255, 0.85);
    private static final Color COLOR_AIM_FILL_PURIFY = Color.rgb(243, 176, 90, 0.14);
    private static final Color COLOR_AIM_FILL_SPORE = Color.rgb(102, 224, 208, 0.14);
    private static final Color COLOR_AIM_FILL_SONIC = Color.rgb(125, 211, 252, 0.14);
    private static final Color COLOR_AIM_FILL_GALE = Color.rgb(255, 209, 102, 0.14);
    private static final Color COLOR_LOCK_BRACKET = Color.web("#FFD166");

    // 四元素战术法术几何特效预缓存配色（全量 SRC_OVER 分层发光绘制）
    private static final Color COLOR_HEAT_OUTER = Color.rgb(255, 134, 32, 0.72);
    private static final Color COLOR_HEAT_MID = Color.rgb(255, 198, 76, 0.86);
    private static final Color COLOR_HEAT_CORE = Color.rgb(255, 250, 224, 0.96);
    private static final Color COLOR_SPORE_OUTER = Color.rgb(46, 229, 157, 0.74);
    private static final Color COLOR_SPORE_INNER = Color.rgb(168, 255, 220, 0.90);
    private static final Color COLOR_SPORE_BUBBLE = Color.rgb(112, 248, 196, 0.82);
    private static final Color COLOR_SONIC_OUTER = Color.rgb(56, 189, 248, 0.80);
    private static final Color COLOR_SONIC_WAVE = Color.rgb(190, 242, 255, 0.96);
    private static final Color COLOR_GALE_OUTER = Color.rgb(148, 246, 255, 0.76);
    private static final Color COLOR_GALE_GOLD_ACCENT = Color.rgb(255, 228, 140, 0.82);
    private static final Color COLOR_HEAT_SCORCH_POOL = Color.rgb(22, 10, 6, 0.28);
    private static final Color COLOR_HEAT_GROUND_GLOW = Color.rgb(255, 140, 42, 0.18);
    private static final Color COLOR_SPORE_DEEP_POOL = Color.rgb(12, 54, 34, 0.30);
    private static final Color COLOR_SPORE_MID_POOL = Color.rgb(38, 152, 92, 0.18);

    // 四元素差异化刀光预缓存色板（零每帧 Color.web / Color.color，纯 SRC_OVER）
    private static final Color COLOR_SLASH_INK_SMOKE = Color.rgb(14, 32, 41, 0.86);
    private static final Color COLOR_SLASH_INK_HAZE = Color.rgb(14, 32, 41, 0.46);
    private static final Color COLOR_SLASH_HEAT_OUTER = Color.rgb(242, 166, 90, 0.36);
    private static final Color COLOR_SLASH_HEAT_MAIN = Color.rgb(242, 166, 90, 0.88);
    private static final Color COLOR_SLASH_HEAT_CORE = Color.rgb(255, 245, 214, 0.96);
    private static final Color COLOR_SLASH_SPORE_OUTER = Color.rgb(140, 179, 105, 0.34);
    private static final Color COLOR_SLASH_SPORE_MAIN = Color.rgb(140, 179, 105, 0.86);
    private static final Color COLOR_SLASH_SPORE_DROP = Color.rgb(178, 232, 130, 0.90);
    private static final Color COLOR_SLASH_SONIC_OUTER = Color.rgb(94, 234, 212, 0.38);
    private static final Color COLOR_SLASH_SONIC_MAIN = Color.rgb(94, 234, 212, 0.90);
    private static final Color COLOR_SLASH_SONIC_RING = Color.rgb(200, 255, 246, 0.92);
    private static final Color COLOR_SLASH_GALE_OUTER = Color.rgb(224, 251, 255, 0.44);
    private static final Color COLOR_SLASH_GALE_MAIN = Color.rgb(224, 251, 255, 0.94);
    private static final Color COLOR_SLASH_GALE_STREAK = Color.rgb(166, 236, 255, 0.78);

    // 预缓存字体常量
    private static final Font FONT_POPUP_NORMAL = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 18);
    private static final Font FONT_POPUP_CRIT = Font.font("Microsoft YaHei UI", FontWeight.EXTRA_BOLD, 24);
    private static final Font FONT_BREAK_STAMP = Font.font("Microsoft YaHei UI", FontWeight.EXTRA_BOLD, 34);
    private static final Font FONT_COMBO_LABEL = Font.font("Consolas", FontWeight.BOLD, 11);
    private static final Font FONT_COMBO_NUM = Font.font("Consolas", FontWeight.EXTRA_BOLD, 28);
    private static final Font FONT_L3_BADGE = Font.font("Consolas", FontWeight.BOLD, 12);
    private static final Font FONT_L3_TITLE = Font.font("STSong", FontWeight.EXTRA_BOLD, 38);
    private static final Color COLOR_L3_BAND_BG = Color.rgb(8, 10, 15, 0.94);
    private static final Color COLOR_L3_TINT_HEAT = Color.rgb(243, 155, 68, 0.24);
    private static final Color COLOR_L3_TINT_SPORE = Color.rgb(82, 214, 184, 0.24);
    private static final Color COLOR_L3_TINT_SONIC = Color.rgb(125, 211, 252, 0.24);
    private static final Color COLOR_L3_TINT_GALE = Color.rgb(255, 209, 102, 0.24);
    private static final double[] L3_SPEED_Y = {-42, -31, -20, -9, 2, 13, 24, 35, -15, 19};
    private static final double[] L3_SPEED_LEN = {220, 160, 260, 140, 290, 175, 240, 150, 200, 185};
    private static final LinearGradient HURT_VIG_TOP = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(198, 28, 48, 0.56)),
            new Stop(1.0, Color.rgb(198, 28, 48, 0.0))
    );
    private static final LinearGradient HURT_VIG_BOTTOM = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(198, 28, 48, 0.0)),
            new Stop(1.0, Color.rgb(198, 28, 48, 0.56))
    );
    private static final LinearGradient HURT_VIG_LEFT = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(198, 28, 48, 0.52)),
            new Stop(1.0, Color.rgb(198, 28, 48, 0.0))
    );
    private static final LinearGradient HURT_VIG_RIGHT = new LinearGradient(
            0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
            new Stop(0.0, Color.rgb(198, 28, 48, 0.0)),
            new Stop(1.0, Color.rgb(198, 28, 48, 0.52))
    );
    private static final Color COLOR_COMBO_BG = Color.rgb(10, 22, 32, 0.88);
    private static final Color COLOR_COMBO_TRACK = Color.rgb(255, 255, 255, 0.16);
    private static final Color COLOR_COMBO_HIGH = Color.web("#FF8844");
    private static final double SPARK_GRAVITY = 640.0;
    private static final double COMBO_HUD_X = 1142.0;
    private static final double COMBO_HUD_Y = 108.0;

    // 预缓存瞄准虚线数组
    private static final double[] AIM_ARC_DASH = {12.0, 8.0};
    private static final double[] AIM_RING_DASH = {10.0, 7.0};

    // 复用几何顶点数组（仅 FX 渲染线程访问，零每帧堆分配）
    private static final int SLASH_ARC_SEGMENTS = 18;
    private final double[] hexX = new double[6];
    private final double[] hexY = new double[6];
    private final double[] flameX = new double[4];
    private final double[] flameY = new double[4];
    private final double[] starX = new double[4];
    private final double[] starY = new double[4];
    private final double[] slashPolyX = new double[(SLASH_ARC_SEGMENTS + 1) * 2];
    private final double[] slashPolyY = new double[(SLASH_ARC_SEGMENTS + 1) * 2];

    private final Random visualRandom;
    private AssetManager assetManager;
    private VfxFlipbookEngine vfxFlipbookEngine;
    private ImpactFrameOverlay impactFrameOverlay;

    // 1. 分层顿帧与 Trauma² 震屏状态
    private double hitstopRemaining = 0.0;
    private double trauma = 0.0;
    private double shakeOffsetX = 0.0;
    private double shakeOffsetY = 0.0;

    // 2. 蓝尘 HUD 弹跳缩放与 COMBO 连击状态
    private double blueDustHudScale = 1.0;
    private int comboCount = 0;
    private double comboRemaining = 0.0;
    private int maxComboAchieved = 0;
    private double comboPopScale = 1.0;

    // 3. 弹簧手牌悬停插值状态（6 槽）+ 斜向鎏金扫光进度 + 合成微弹跳
    private final double[] handSlotLift = new double[HAND_SLOT_COUNT];
    private final double[] handSlotScale = new double[HAND_SLOT_COUNT];
    private final double[] handSlotSheenProgress = new double[HAND_SLOT_COUNT];
    private final double[] handSlotMergePop = new double[HAND_SLOT_COUNT];
    private int lastHoveredHandSlot = -1;

    // 3.5 L3 满级真名宣召微特写横幅 + 阿锈受击屏幕暗红边闪与受击白闪帧
    private IntSupplier activeSpellTierSupplier;
    /** 当前破绽触发时的赋能元素解析器（零修改冻结 api 的事件契约：由表现层读取当前附魔/施法元素）。 */
    private Supplier<Element> breakElementSupplier;
    private double level3BannerRemaining = 0.0;
    private double level3BannerElapsed = 0.0;
    private Element level3BannerElement = Element.PURIFY_HEAT;
    private String level3BannerTitle = "";
    private double playerHurtFlashRemaining = 0.0;
    private double playerHitWhiteRemaining = 0.0;
    private boolean ultimateThemeActive = false;
    private double ultimateThemeElapsed = 0.0;
    private P5CutInOverlay.Theme ultimateTheme = P5CutInOverlay.Theme.RESONANCE;
    private boolean bossUltBeamActive = false;
    private double bossUltBeamElapsed = 0.0;
    private double bossUltBeamOriginX = 820.0;
    private double bossUltBeamCenterY = 351.0;

    // 4. 受击挤压拉伸 + 闪白计时表（经对象池复用 SquashState）
    private final Map<Integer, SquashState> enemySquashes = new HashMap<>();
    private final ObjectPool<SquashState> squashPool = new ObjectPool<>(
            SquashState::new, SquashState::reset, 16, 128
    );

    // 5. 六类可复用特效对象池与活跃列表
    private final ObjectPool<DamagePopup> popupPool = new ObjectPool<>(
            DamagePopup::new, DamagePopup::reset, 24, 128
    );
    private final ObjectPool<BreakStamp> stampPool = new ObjectPool<>(
            BreakStamp::new, BreakStamp::reset, 4, 16
    );
    private final ObjectPool<Shockwave> shockwavePool = new ObjectPool<>(
            Shockwave::new, Shockwave::reset, 8, 32
    );
    private final ObjectPool<DustOrb> dustOrbPool = new ObjectPool<>(
            DustOrb::new, DustOrb::reset, 24, 96
    );
    private final ObjectPool<MeleeSlash> slashPool = new ObjectPool<>(
            MeleeSlash::new, MeleeSlash::reset, 8, 32
    );
    private final ObjectPool<DashAfterimage> afterimagePool = new ObjectPool<>(
            DashAfterimage::new, DashAfterimage::reset, 8, 24
    );
    private final ObjectPool<ElementalSpellVfx> spellVfxPool = new ObjectPool<>(
            ElementalSpellVfx::new, ElementalSpellVfx::reset, 12, 48
    );
    private final ObjectPool<HitSpark> sparkPool = new ObjectPool<>(
            HitSpark::new, HitSpark::reset, 32, 192
    );
    private final ObjectPool<HitCrossFlash> crossFlashPool = new ObjectPool<>(
            HitCrossFlash::new, HitCrossFlash::reset, 8, 32
    );
    private final ObjectPool<ResonanceBeam> beamPool = new ObjectPool<>(
            ResonanceBeam::new, ResonanceBeam::reset, 6, 24
    );
    private final ObjectPool<BeaconLaserBeam> turretLaserPool = new ObjectPool<>(
            BeaconLaserBeam::new, BeaconLaserBeam::reset, 8, 32
    );
    private final ObjectPool<HandMergeBurst> mergeBurstPool = new ObjectPool<>(
            HandMergeBurst::new, HandMergeBurst::reset, 4, 16
    );

    private final List<DamagePopup> activePopups = new ArrayList<>(32);
    private final List<BreakStamp> activeStamps = new ArrayList<>(8);
    private final List<Shockwave> activeShockwaves = new ArrayList<>(16);
    private final List<DustOrb> activeDustOrbs = new ArrayList<>(32);
    private final List<MeleeSlash> activeSlashes = new ArrayList<>(16);
    private final List<DashAfterimage> activeAfterimages = new ArrayList<>(16);
    private final List<ElementalSpellVfx> activeSpellVfx = new ArrayList<>(16);
    private final List<HitSpark> activeHitSparks = new ArrayList<>(48);
    private final List<HitCrossFlash> activeCrossFlashes = new ArrayList<>(16);
    private final List<ResonanceBeam> activeBeams = new ArrayList<>(8);
    private final List<BeaconLaserBeam> activeTurretLasers = new ArrayList<>(8);
    private final List<HandMergeBurst> activeMergeBursts = new ArrayList<>(8);

    /**
     * 构造打击感与特效管理器。
     *
     * @param visualRandom 独立于模拟逻辑的表现层随机源；传入 {@code null} 时使用固定种子 {@code 0xC0FFEE2026L}
     */
    public GameJuiceManager(Random visualRandom) {
        this.visualRandom = (visualRandom != null) ? visualRandom : new Random(0xC0FFEE2026L);
        for (int i = 0; i < HAND_SLOT_COUNT; i++) {
            handSlotLift[i] = 0.0;
            handSlotScale[i] = 1.0;
            handSlotSheenProgress[i] = 1.0;
            handSlotMergePop[i] = 1.0;
        }
    }

    /** 注入外部法术等级提供器（如 {@code UpperStrategySystem::getActiveCastCardLevel}），精准识别 L1/L2/L3。 */
    public void setActiveSpellTierSupplier(IntSupplier supplier) {
        this.activeSpellTierSupplier = supplier;
    }

    /** 注入当前赋能元素解析器，用于让「破！」印章按元素变色（不影响冻结事件契约与回放）。 */
    public void setBreakElementSupplier(Supplier<Element> supplier) {
        this.breakElementSupplier = supplier;
    }

    /** 读取当前用于破绽印章的元素；无注入或无附魔时回落到声波天蓝。 */
    public Element resolveBreakElement() {
        Element element = null;
        if (breakElementSupplier != null) {
            try {
                element = breakElementSupplier.get();
            } catch (RuntimeException ignored) {
                element = null;
            }
        }
        return element != null ? element : Element.SONIC_STUN;
    }

    /** 返回四元素满级（L3）真名宣召艺术文案。 */
    public static String resolveLevel3TrueName(Element element) {
        if (element == null) {
            return "天 穹 极 境 · 真 名 解 放";
        }
        return switch (element) {
            case PURIFY_HEAT -> "白 垩 焚 天 · 熔 炉 倾 覆";
            case SPORE_SLOW -> "苔 庭 噬 界 · 剧 毒 深 渊";
            case SONIC_STUN -> "地 穹 震 钟 · 万 籁 俱 寂";
            case GALE_KNOCKBACK -> "天 穹 狂 澜 · 裂 隙 坠 空";
        };
    }

    /** 按元素与有效半径推断本次法术等级（1/2/3），在外部未注入等级提供器或回放时兜底。 */
    public static int inferSpellTierFromRadius(Element element, double radius) {
        if (element == null) {
            return 1;
        }
        double base = switch (element) {
            case PURIFY_HEAT -> 150.0;
            case SPORE_SLOW -> 180.0;
            case SONIC_STUN -> 130.0;
            case GALE_KNOCKBACK -> 230.0;
        };
        if (radius >= base + 75.0) {
            return 3;
        }
        if (radius >= base + 30.0) {
            return 2;
        }
        return 1;
    }

    /** 触发 0.34s L3 满级真名宣召斜切微特写横幅（全量纯 SRC_OVER）。 */
    public void triggerLevel3TrueNameBanner(Element element, String customTitle) {
        this.level3BannerElement = element != null ? element : Element.PURIFY_HEAT;
        this.level3BannerTitle = (customTitle != null && !customTitle.isBlank())
                ? customTitle
                : resolveLevel3TrueName(this.level3BannerElement);
        this.level3BannerRemaining = L3_BANNER_DURATION;
        this.level3BannerElapsed = 0.0;
    }

    public boolean isLevel3BannerActive() {
        return level3BannerRemaining > 0.0;
    }

    public double getLevel3BannerRemaining() {
        return level3BannerRemaining;
    }

    public String getLevel3BannerTitle() {
        return level3BannerRemaining > 0.0 ? level3BannerTitle : "";
    }

    /** 触发阿锈受击屏幕暗红微闪（0.24s）+ 角色受击纯白闪帧（0.10s）+ 轻震屏。 */
    public void triggerPlayerHurtFeedback() {
        this.playerHurtFlashRemaining = PLAYER_HURT_FLASH_DURATION;
        this.playerHitWhiteRemaining = PLAYER_HIT_WHITE_DURATION;
        addTrauma(0.24);
    }

    public boolean isPlayerHurtFlashing() {
        return playerHurtFlashRemaining > 0.0;
    }

    public double getPlayerHurtFlashRemaining() {
        return playerHurtFlashRemaining;
    }

    public boolean isPlayerHitWhiteFlashing() {
        return playerHitWhiteRemaining > 0.0;
    }

    /** 触发指定手牌槽位合成成功时的金色炼金星环爆花 + 卡槽微弹跳。 */
    public void triggerHandMergeBurst(int slotIndex) {
        int clampedSlot = Math.max(0, Math.min(HAND_SLOT_COUNT - 1, slotIndex));
        handSlotMergePop[clampedSlot] = 1.32;
        double cx = TacticalHudRenderer.CARD_START_X
                + clampedSlot * (TacticalHudRenderer.CARD_WIDTH + TacticalHudRenderer.CARD_GAP)
                + TacticalHudRenderer.CARD_WIDTH * 0.5;
        double cy = TacticalHudRenderer.CARD_Y + TacticalHudRenderer.CARD_HEIGHT * 0.5;
        HandMergeBurst burst = mergeBurstPool.acquire();
        burst.x = cx;
        burst.y = cy;
        burst.age = 0.0;
        burst.life = 0.44;
        activeMergeBursts.add(burst);
    }

    public int getActiveHandMergeBurstCount() {
        return activeMergeBursts.size();
    }

    /** 注入资源管理器以启用真实浪客剪影冲刺残影、软光笔触纹理与黑底序列帧 Flipbook 引擎。 */
    public void setAssetManager(AssetManager assetManager) {
        this.assetManager = assetManager;
        this.vfxFlipbookEngine = assetManager != null ? new VfxFlipbookEngine(assetManager) : null;
    }

    /** 返回内部对象池化的纯 SRC_OVER 序列帧 Flipbook 引擎（未注入 AssetManager 时可能为 null）。 */
    public VfxFlipbookEngine getVfxFlipbookEngine() {
        return vfxFlipbookEngine;
    }

    /** 绑定三档闪黑冲击帧与 Boss 处决演出覆盖层引用（供表现层协同查询）。 */
    public void setImpactFrameOverlay(ImpactFrameOverlay overlay) {
        this.impactFrameOverlay = overlay;
    }

    public ImpactFrameOverlay getImpactFrameOverlay() {
        return impactFrameOverlay;
    }

    // ==================== 1. 分层顿帧（Hitstop） ====================

    /**
     * 触发顿帧；仅在请求时长大于当前剩余顿帧时刷新，避免轻击覆盖重击。
     */
    public void triggerHitstop(double seconds) {
        if (seconds > 0.0) {
            hitstopRemaining = Math.max(hitstopRemaining, seconds);
        }
    }

    /** 当前是否处于顿帧定格中。 */
    public boolean isHitstopActive() {
        return hitstopRemaining > 0.0;
    }

    /** 返回当前剩余顿帧秒数。 */
    public double getHitstopRemaining() {
        return hitstopRemaining;
    }

    // ==================== 2. Trauma² 衰减相机震屏 ====================

    /**
     * 叠加震屏创伤值（自动钳制到 {@code 0.0..1.0}）。
     */
    public void addTrauma(double delta) {
        if (delta > 0.0) {
            trauma = Math.min(1.0, trauma + delta);
        }
    }

    /** 返回当前归一化震屏创伤值（0..1）。 */
    public double getTrauma() {
        return trauma;
    }

    /** 返回当前帧水平震屏偏移像素（幅值不超过 {@code 18 * trauma²}）。 */
    public double getShakeOffsetX() {
        return shakeOffsetX;
    }

    /** 返回当前帧垂直震屏偏移像素（幅值不超过 {@code 18 * trauma²}）。 */
    public double getShakeOffsetY() {
        return shakeOffsetY;
    }

    // ==================== 3. 受击弹性挤压拉伸 + 闪白计时 ====================

    /**
     * 触发指定敌人的受击挤压拉伸（{@code scaleX=0.80, scaleY=1.22}）与 {@code 0.07s} 闪白。
     */
    public void triggerEnemySquash(int enemyId) {
        SquashState state = enemySquashes.get(enemyId);
        if (state == null) {
            state = squashPool.acquire();
            enemySquashes.put(enemyId, state);
        }
        state.scaleX = SQUASH_INIT_X;
        state.scaleY = SQUASH_INIT_Y;
        state.flashRemaining = SQUASH_FLASH_SEC;
    }

    /** 获取指定敌人当前横向挤压缩放（无记录返回 {@code 1.0}）。 */
    public double getEnemyScaleX(int enemyId) {
        SquashState state = enemySquashes.get(enemyId);
        return state != null ? state.scaleX : 1.0;
    }

    /** 获取指定敌人当前纵向拉伸缩放（无记录返回 {@code 1.0}）。 */
    public double getEnemyScaleY(int enemyId) {
        SquashState state = enemySquashes.get(enemyId);
        return state != null ? state.scaleY : 1.0;
    }

    /** 判断指定敌人当前是否处于受击闪白帧。 */
    public boolean isEnemyHitFlashing(int enemyId) {
        SquashState state = enemySquashes.get(enemyId);
        return state != null && state.flashRemaining > 0.0;
    }

    // ==================== 4. 飘字 / 「破！」印章 / 冲击波 ====================

    /**
     * 生成一条抛物线弹跳伤害飘字（对象池复用）。
     */
    public void spawnDamagePopup(double x, double y, String text, Color color, boolean crit) {
        DamagePopup popup = popupPool.acquire();
        popup.x = x;
        popup.y = y;
        popup.vx = (visualRandom.nextDouble() * 2.0 - 1.0) * (crit ? 62.0 : 42.0);
        popup.vy = crit ? -(235.0 + visualRandom.nextDouble() * 45.0) : -(165.0 + visualRandom.nextDouble() * 40.0);
        popup.text = (text == null) ? "" : text;
        popup.color = (color != null) ? color : (crit ? COLOR_CRIT_GOLD : COLOR_PURE_WHITE);
        popup.crit = crit;
        popup.age = 0.0;
        popup.life = crit ? POPUP_LIFE_CRIT : POPUP_LIFE_NORMAL;
        activePopups.add(popup);
    }

    /**
     * 生成倾斜 {@code -16°} 的「破！」爆发印章（同屏最多保留 2 个，自动偏移避免糊脸重叠）。
     *
     * @param element 触发破绽的赋能元素；按元素决定无边纯色填充的印章颜色
     */
    public void spawnBreakStamp(double x, double y, Element element) {
        while (activeStamps.size() >= 2) {
            swapRemove(activeStamps, 0, stampPool);
        }
        double sx = x;
        double sy = y;
        if (activeStamps.size() == 1) {
            BreakStamp existing = activeStamps.getFirst();
            if (Math.hypot(existing.x - sx, existing.y - sy) < 62.0) {
                sx += 38.0;
                sy -= 26.0;
            }
        }
        BreakStamp stamp = stampPool.acquire();
        stamp.x = sx;
        stamp.y = sy;
        stamp.element = element;
        stamp.cyanAccent = element == null;
        stamp.age = 0.0;
        stamp.life = STAMP_LIFE;
        activeStamps.add(stamp);
    }

    /** 兼容旧版布尔重载：优先映射到对应元素色。 */
    public void spawnBreakStamp(double x, double y, boolean cyanAccent) {
        spawnBreakStamp(x, y, cyanAccent ? Element.SPORE_SLOW : Element.PURIFY_HEAT);
    }

    /**
     * 生成信标自动炮可见结晶能量射线（0.16s，纯 SRC_OVER 分层软光束 + 发射口菱形闪光 + 命中火花）。
     */
    public void spawnTurretLaser(double x1, double y1, double x2, double y2, Element element) {
        BeaconLaserBeam laser = turretLaserPool.acquire();
        laser.x1 = x1;
        laser.y1 = y1;
        laser.x2 = x2;
        laser.y2 = y2;
        laser.color = (element != null) ? colorForElement(element) : COLOR_CYAN_ACCENT;
        laser.age = 0.0;
        laser.life = 0.16;
        activeTurretLasers.add(laser);
        spawnHitSparks(x2, y2, 0, laser.color, 3);
    }

    /**
     * 生成径向扩散冲击波环（对象池复用）。
     */
    public void spawnShockwave(double x, double y, double maxRadius, Color color) {
        Shockwave wave = shockwavePool.acquire();
        wave.x = x;
        wave.y = y;
        wave.maxRadius = Math.max(16.0, maxRadius);
        wave.color = (color != null) ? color : COLOR_CYAN_ACCENT;
        wave.age = 0.0;
        wave.life = (wave.maxRadius >= 260.0) ? 0.50 : 0.36;
        activeShockwaves.add(wave);
    }

    /**
     * 生成四元素战术法术特效（L1 标准规格；三阶递进演出请调用 {@link #spawnTieredSpellVfx}）。
     */
    public void spawnElementalSpellVfx(double x, double y, double radius, Element element) {
        spawnTieredSpellVfx(x, y, radius, element, 1, null);
    }

    /**
     * 按法术等级（1 / 2 / 3）触发视觉三阶递进演出：
     * <ul>
     *     <li><b>L1</b>：标准尺寸单次 Muse 序列帧；</li>
     *     <li><b>L2</b>：1.35× 放大序列帧 + 地面冲击环 + 8 粒火星 + 轻震屏（trauma +0.22）；</li>
     *     <li><b>L3</b>：0.34s 满级真名宣召斜切微特写横幅 + 0.06s 爆发顿帧 + 3 组错位 1.70× 序列帧连环爆轰 + 强震屏（trauma +0.55）。</li>
     * </ul>
     */
    public void spawnTieredSpellVfx(double x, double y, double radius, Element element, int tier, String customTrueName) {
        if (element == null) {
            return;
        }
        int clampedTier = Math.max(1, Math.min(3, tier));
        Color elemColor = colorForElement(element);
        double clampedR = Math.max(48.0, Math.min(radius, 420.0));

        if (clampedTier == 3) {
            triggerLevel3TrueNameBanner(element, customTrueName);
            triggerHitstop(HITSTOP_L3_BURST);
            addTrauma(0.55);
            double spread = Math.max(54.0, Math.min(110.0, clampedR * 0.36));
            boolean okCenter = trySpawnElementalFlipbook(x, y, clampedR, element, 1.70, 0.0, 1.0);
            if (okCenter) {
                trySpawnElementalFlipbook(x - spread, y - 14.0, clampedR, element, 1.48, -10.0, 0.88);
                trySpawnElementalFlipbook(x + spread, y + 10.0, clampedR, element, 1.48, 10.0, 0.82);
            } else {
                spawnFallbackSpellNode(x, y, clampedR * 1.35, element);
            }
            spawnShockwave(x, y, Math.max(120.0, Math.min(clampedR * 1.12, 390.0)), elemColor);
            spawnShockwave(x, y, Math.max(84.0, Math.min(clampedR * 0.72, 260.0)), COLOR_PURE_WHITE);
            spawnHitSparks(x, y, 0, elemColor, 16);
            return;
        }

        if (clampedTier == 2) {
            addTrauma(0.22);
            boolean ok = trySpawnElementalFlipbook(x, y, clampedR, element, 1.35, 0.0, 1.0);
            if (!ok) {
                spawnFallbackSpellNode(x, y, clampedR * 1.18, element);
            }
            spawnShockwave(x, y, Math.max(76.0, Math.min(clampedR, 330.0)), elemColor);
            spawnHitSparks(x, y, 0, elemColor, 8);
            return;
        }

        if (trySpawnElementalFlipbook(x, y, clampedR, element, 1.0, 0.0, 1.0)) {
            return;
        }
        spawnFallbackSpellNode(x, y, clampedR, element);
    }

    private void spawnFallbackSpellNode(double x, double y, double clampedR, Element element) {
        ElementalSpellVfx vfx = spellVfxPool.acquire();
        vfx.x = x;
        vfx.y = y;
        vfx.radius = clampedR;
        vfx.element = element;
        vfx.flipbookAccentOnly = false;
        vfx.age = 0.0;
        vfx.life = switch (element) {
            case PURIFY_HEAT -> 0.62;
            case SPORE_SLOW -> 0.82;
            case SONIC_STUN -> 0.58;
            case GALE_KNOCKBACK -> 0.52;
        };
        vfx.seed = visualRandom.nextDouble() * Math.PI * 2.0;
        activeSpellVfx.add(vfx);
    }

    private boolean trySpawnElementalFlipbook(double x, double y, double radius, Element element) {
        return trySpawnElementalFlipbook(x, y, radius, element, 1.0, 0.0, 1.0);
    }

    /**
     * 按火柱序列帧真实帧数自适应播放速率（4 帧火山火柱 {@code <= 6} 帧使用 {@code 11.0 fps} 稳稳持续约 0.36s；
     * 12 帧旧版保持 {@code 18.0 fps}）。
     */
    public static double resolveHeatPillarFps(int frameCount) {
        return frameCount <= 6 ? 11.0 : 18.0;
    }

    /** 按火柱序列帧真实帧数自适应缩放倍数（4 帧宽幅火山火柱放大 {@code 1.15×} 增强冲击感）。 */
    public static double resolveHeatPillarSizeBoost(int frameCount) {
        return frameCount <= 6 ? 1.15 : 1.0;
    }

    private boolean trySpawnElementalFlipbook(double x, double y, double radius, Element element,
                                              double sizeMultiplier, double rotationDeg, double fpsScale) {
        if (vfxFlipbookEngine == null || element == null) {
            return false;
        }
        double clampedR = Math.max(48.0, Math.min(radius, 420.0));
        double scale = Math.max(0.5, sizeMultiplier);
        double fScale = Math.max(0.5, fpsScale);
        return switch (element) {
            case PURIFY_HEAT -> {
                int heatFrames = assetManager != null
                        ? assetManager.getAutoFlipbookFrames(VfxFlipbookEngine.VFX_HEAT_PILLAR)
                        .map(frames -> frames.length).orElse(12)
                        : 12;
                double baseFps = resolveHeatPillarFps(heatFrames);
                double sizeBoost = resolveHeatPillarSizeBoost(heatFrames);
                double size = Math.max(210.0, clampedR * 2.1) * scale * sizeBoost;
                boolean ok = vfxFlipbookEngine.spawn(
                        VfxFlipbookEngine.VFX_HEAT_PILLAR, x, y - size * 0.40, size,
                        baseFps * fScale, rotationDeg, BlendMode.SRC_OVER);
                if (ok && Math.abs(rotationDeg) < 0.1) {
                    spawnHitSparks(x, y - 8.0, 0, COLOR_HEAT_MID, 6);
                    spawnFlipbookAccent(x, y, clampedR * scale, element, 0.56);
                }
                yield ok;
            }
            case SPORE_SLOW -> {
                double size = Math.max(195.0, clampedR * 2.0) * scale;
                boolean ok = vfxFlipbookEngine.spawn(
                        VfxFlipbookEngine.VFX_SPORE_BURST, x, y - 10.0, size,
                        12.0 * fScale, rotationDeg, BlendMode.SRC_OVER);
                if (ok && Math.abs(rotationDeg) < 0.1) {
                    spawnFlipbookAccent(x, y, clampedR * scale, element, 0.68);
                }
                yield ok;
            }
            case SONIC_STUN -> {
                double size = Math.max(210.0, clampedR * 2.1) * scale;
                boolean ok = vfxFlipbookEngine.spawn(
                        VfxFlipbookEngine.VFX_SONIC_BLAST, x, y, size,
                        20.0 * fScale, rotationDeg, BlendMode.SRC_OVER);
                if (ok && Math.abs(rotationDeg) < 0.1) {
                    spawnFlipbookAccent(x, y, clampedR * scale, element, 0.22);
                }
                yield ok;
            }
            case GALE_KNOCKBACK -> {
                double size = Math.max(230.0, clampedR * 2.2) * scale;
                boolean ok = vfxFlipbookEngine.spawn(
                        VfxFlipbookEngine.VFX_GALE_SLASH, x, y - 6.0, size,
                        22.0 * fScale, rotationDeg, BlendMode.SRC_OVER);
                if (ok && Math.abs(rotationDeg) < 0.1) {
                    spawnFlipbookAccent(x, y, clampedR * scale, element, 0.48);
                    spawnHitSparks(x, y, 1, COLOR_GALE_OUTER, 4);
                }
                yield ok;
            }
        };
    }

    private void spawnFlipbookAccent(double x, double y, double radius, Element element, double lifeSec) {
        ElementalSpellVfx accent = spellVfxPool.acquire();
        accent.x = x;
        accent.y = y;
        accent.radius = radius;
        accent.element = element;
        accent.flipbookAccentOnly = true;
        accent.age = 0.0;
        accent.life = lifeSec;
        accent.seed = visualRandom.nextDouble() * Math.PI * 2.0;
        activeSpellVfx.add(accent);
    }

    /**
     * 触发近战普通命中斜向斩花序列帧（{@code 110px, 22fps, ±18°, SRC_OVER}）。
     */
    public boolean spawnHitImpactFlipbook(double x, double y) {
        if (vfxFlipbookEngine == null) {
            return false;
        }
        double randomRot = visualRandom.nextDouble() * 36.0 - 18.0;
        return vfxFlipbookEngine.spawn(
                VfxFlipbookEngine.VFX_HIT_IMPACT, x, y, 110.0, 22.0, randomRot, BlendMode.SRC_OVER);
    }

    /**
     * 触发破绽暴击 / 铁壁弹反金色星环爆花序列帧（{@code 156px, 18fps, SRC_OVER}）。
     */
    public boolean spawnBreakImpactFlipbook(double x, double y) {
        if (vfxFlipbookEngine == null) {
            return false;
        }
        return vfxFlipbookEngine.spawn(
                VfxFlipbookEngine.VFX_BREAK_IMPACT, x, y, 156.0, 18.0, 0.0, BlendMode.SRC_OVER);
    }

    /**
     * 触发 Boss《潮喉》砸地起浪或胸口熔炉喷射弹幕时的联动起手视效（全量纯 SRC_OVER）。
     */
    public void spawnBossAttackCue(double x, double y, boolean groundSlam) {
        if (groundSlam) {
            addTrauma(0.18);
            spawnShockwave(x, y, 88.0, COLOR_DANGER_RED);
            spawnHitSparks(x, y - 6.0, -1, COLOR_HEAT_MID, 10);
            spawnHitImpactFlipbook(x, y - 16.0);
        } else {
            spawnHitSparks(x, y, -1, COLOR_CRIT_GOLD, 8);
            if (vfxFlipbookEngine != null) {
                vfxFlipbookEngine.spawn(
                        VfxFlipbookEngine.VFX_HIT_IMPACT, x, y, 124.0, 20.0, -12.0, BlendMode.SRC_OVER);
            } else {
                spawnHitCrossFlash(x, y, 44.0, COLOR_PURIFY_AMBER, false);
            }
        }
    }

    /**
     * 生成高速受击火星粒子（对象池复用；{@code count <= 0} 时随机 8–14 枚顺挥刀方向炸射）。
     */
    public void spawnHitSparks(double x, double y, int slashDir, Color color, int count) {
        int actualCount = count <= 0
                ? (8 + visualRandom.nextInt(7))
                : Math.max(1, Math.min(24, count));
        Color sparkColor = color != null ? color : COLOR_CRIT_GOLD;
        double baseAngle = slashDir > 0 ? 0.0 : (slashDir < 0 ? Math.PI : 0.0);
        double spread = slashDir == 0 ? Math.PI * 2.0 : Math.PI * 0.62;
        for (int i = 0; i < actualCount; i++) {
            HitSpark spark = sparkPool.acquire();
            double angle = baseAngle + (visualRandom.nextDouble() - 0.5) * spread;
            double speed = 260.0 + visualRandom.nextDouble() * 380.0;
            spark.x = x;
            spark.y = y;
            spark.vx = Math.cos(angle) * speed;
            spark.vy = Math.sin(angle) * speed - (slashDir == 0 ? 40.0 : 85.0);
            spark.color = sparkColor;
            spark.age = 0.0;
            spark.life = 0.16 + visualRandom.nextDouble() * 0.16;
            spark.width = 2.0 + visualRandom.nextDouble() * 1.4;
            activeHitSparks.add(spark);
        }
    }

    /**
     * 生成受击爆花：存在手绘序列帧时优先走 {@code vfx_hit_impact} / {@code vfx_break_impact}，
     * 缺图或无头单测环境下安全回退为倾斜交叉十字斩击星芒（对象池复用）。
     */
    public void spawnHitCrossFlash(double x, double y, double size, Color color, boolean crit) {
        if (vfxFlipbookEngine != null) {
            boolean played = crit ? spawnBreakImpactFlipbook(x, y) : spawnHitImpactFlipbook(x, y);
            if (played) {
                return;
            }
        }
        HitCrossFlash flash = crossFlashPool.acquire();
        flash.x = x;
        flash.y = y;
        flash.size = Math.max(18.0, size);
        flash.color = color != null ? color : COLOR_CRIT_GOLD;
        flash.crit = crit;
        flash.angleDeg = crit ? -14.0 : (visualRandom.nextDouble() * 28.0 - 14.0);
        flash.age = 0.0;
        flash.life = crit ? 0.22 : 0.14;
        activeCrossFlashes.add(flash);
    }

    /** 登记一次有效命中，刷新 2.5s COMBO 连击窗口并触发徽标弹跳。 */
    public void registerComboHit() {
        comboCount++;
        comboRemaining = COMBO_WINDOW_SECONDS;
        if (comboCount > maxComboAchieved) {
            maxComboAchieved = comboCount;
        }
        comboPopScale = Math.min(1.48, 1.24 + comboCount * 0.015);
    }

    public int getComboCount() {
        return comboCount;
    }

    public double getComboRemaining() {
        return comboRemaining;
    }

    public int getMaxComboAchieved() {
        return maxComboAchieved;
    }

    public double getComboPopScale() {
        return comboPopScale;
    }

    // ==================== 5. 死亡磁吸贝塞尔蓝尘飞球 ====================

    /**
     * 生成死亡爆出的磁吸贝塞尔蓝尘飞球（前 0.16s 四散弹开，随后 0.42s 飞向 HUD 蓝尘位）。
     */
    public void spawnDustOrbs(double fromX, double fromY, int count) {
        if (count <= 0) {
            return;
        }
        double baseAngle = visualRandom.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < count; i++) {
            DustOrb orb = dustOrbPool.acquire();
            double angle = baseAngle + (Math.PI * 2.0 * i) / count + (visualRandom.nextDouble() - 0.5) * 0.45;
            double speed = 135.0 + visualRandom.nextDouble() * 95.0;
            orb.startX = fromX;
            orb.startY = fromY;
            orb.x = fromX;
            orb.y = fromY;
            orb.prevX = fromX;
            orb.prevY = fromY;
            orb.scatterVx = Math.cos(angle) * speed;
            orb.scatterVy = Math.sin(angle) * speed - 45.0;
            orb.homingStartX = fromX;
            orb.homingStartY = fromY;
            orb.ctrlX = fromX;
            orb.ctrlY = fromY;
            orb.homingInitialized = false;
            orb.age = 0.0;
            orb.life = DUST_TOTAL_DURATION;
            orb.radius = 5.5 + visualRandom.nextDouble() * 2.0;
            activeDustOrbs.add(orb);
        }
    }

    /** 返回蓝尘 HUD 图标当前弹跳缩放倍率（抵达时跳至 {@code 1.28} 后衰减回 {@code 1.0}）。 */
    public double getBlueDustHudScale() {
        return blueDustHudScale;
    }

    /** 返回当前飞行中的蓝尘飞球数量。 */
    public int getActiveDustOrbCount() {
        return activeDustOrbs.size();
    }

    // ==================== 6. 三段附魔弯月刀光 + 冲刺残影 ====================

    /**
     * 生成一条连接上层 07 与下层阿锈（或反弹弹幕）的双层共鸣贝塞尔光弧（0.35s 快速衰减，纯 SRC_OVER）。
     */
    public void spawnResonanceBeam(double x1, double y1, double x2, double y2, Color color) {
        ResonanceBeam beam = beamPool.acquire();
        beam.x1 = x1;
        beam.y1 = y1;
        beam.x2 = x2;
        beam.y2 = y2;
        beam.ctrlX = (x1 + x2) * 0.5;
        beam.ctrlY = Math.min(y1, y2) - 96.0;
        beam.color = color != null ? color : COLOR_CYAN_ACCENT;
        beam.age = 0.0;
        beam.life = 0.35;
        activeBeams.add(beam);
    }

    /**
     * 生成一段弯月附魔刀光（第 3 段范围自动放大 {@code 1.35x}）。
     */
    public void spawnMeleeSlash(double x, double y, int facing, int comboStep, Element enchant) {
        spawnMeleeSlash(x, y, facing, comboStep, enchant, 0);
    }

    /**
     * 生成一段带灰纹双极刀光色相的弯月刀光（无附魔时：-1 冷白结晶 / +1 荧绿菌丝）。
     */
    public void spawnMeleeSlash(double x, double y, int facing, int comboStep, Element enchant, int ashPolarity) {
        MeleeSlash slash = slashPool.acquire();
        slash.x = x;
        slash.y = y;
        slash.facing = (facing < 0) ? -1 : 1;
        int clampedStep = Math.max(1, Math.min(3, comboStep));
        slash.comboStep = clampedStep;
        slash.enchant = enchant;
        if (enchant != null) {
            slash.color = colorForElement(enchant);
        } else if (ashPolarity < 0) {
            slash.color = COLOR_POLARITY_WHITE;
        } else if (ashPolarity > 0) {
            slash.color = COLOR_POLARITY_MOSS;
        } else {
            slash.color = COLOR_DEFAULT_STEEL;
        }
        slash.radius = (clampedStep == 3 ? 92.0 * 1.32 : 86.0);
        slash.age = 0.0;
        slash.life = (clampedStep == 3) ? 0.25 : 0.19;
        activeSlashes.add(slash);
    }

    /**
     * 生成一个逐渐消散的青色冲刺残影。
     */
    public void spawnDashAfterimage(double x, double y, int facing) {
        DashAfterimage ghost = afterimagePool.acquire();
        ghost.x = x;
        ghost.y = y;
        ghost.facing = (facing < 0) ? -1 : 1;
        ghost.age = 0.0;
        ghost.life = AFTERIMAGE_LIFE;
        activeAfterimages.add(ghost);
    }

    // ==================== 7. 弹簧手牌悬停 + 拖牌瞄准弧线 ====================

    /**
     * 平滑推进 6 个手牌槽的悬停抬升（+24px）、放大倍率（1.16×）、斜向鎏金流光扫面与合成微弹跳。
     */
    public void updateHandHover(int hoveredSlot, double dt) {
        if (dt <= 0.0) {
            return;
        }
        double step = Math.min(dt, MAX_DT_STEP);
        if (hoveredSlot != lastHoveredHandSlot) {
            if (hoveredSlot >= 0 && hoveredSlot < HAND_SLOT_COUNT) {
                handSlotSheenProgress[hoveredSlot] = 0.0;
            }
            lastHoveredHandSlot = hoveredSlot;
        }
        double blend = 1.0 - Math.exp(-16.0 * step);
        double popDecay = Math.exp(-14.0 * step);
        for (int i = 0; i < HAND_SLOT_COUNT; i++) {
            double targetLift = (i == hoveredSlot) ? HAND_HOVER_LIFT : 0.0;
            double targetScale = (i == hoveredSlot) ? HAND_HOVER_SCALE : 1.0;
            handSlotLift[i] += (targetLift - handSlotLift[i]) * blend;
            handSlotScale[i] += (targetScale - handSlotScale[i]) * blend;
            if (handSlotSheenProgress[i] < 1.0) {
                handSlotSheenProgress[i] = Math.min(1.0, handSlotSheenProgress[i] + step / HAND_SHEEN_DURATION);
            }
            if (handSlotMergePop[i] > 1.0) {
                handSlotMergePop[i] = 1.0 + (handSlotMergePop[i] - 1.0) * popDecay;
                if (handSlotMergePop[i] < 1.003) {
                    handSlotMergePop[i] = 1.0;
                }
            }
        }
    }

    /** 获取指定手牌槽的垂直抬升像素（越界槽位返回 {@code 0.0}）。 */
    public double getHandSlotLift(int slot) {
        return (slot >= 0 && slot < HAND_SLOT_COUNT) ? handSlotLift[slot] : 0.0;
    }

    /** 获取指定手牌槽的悬停缩放倍率（越界槽位返回 {@code 1.0}）。 */
    public double getHandSlotScale(int slot) {
        return (slot >= 0 && slot < HAND_SLOT_COUNT) ? handSlotScale[slot] : 1.0;
    }

    /** 获取指定手牌槽的斜向鎏金流光扫过进度（{@code 0..1}，{@code < 1.0} 时绘制扫光）。 */
    public double getHandSlotSheenProgress(int slot) {
        return (slot >= 0 && slot < HAND_SLOT_COUNT) ? handSlotSheenProgress[slot] : 1.0;
    }

    /** 获取指定手牌槽合成成功后的微缩放弹跳倍率（{@code 1.0..1.32}）。 */
    public double getHandSlotMergePop(int slot) {
        return (slot >= 0 && slot < HAND_SLOT_COUNT) ? handSlotMergePop[slot] : 1.0;
    }

    /**
     * 绘制拖牌二次贝塞尔脉冲瞄准弧线、落点范围圈及范围内所有存活敌人的四角预瞄锁定框。
     */
    public void renderCardDragAimArc(GraphicsContext g,
                                     double startX,
                                     double startY,
                                     double targetX,
                                     double targetY,
                                     double radius,
                                     Element element,
                                     List<EnemyView> enemies,
                                     double timeSec) {
        if (g == null) {
            return;
        }
        final Color accent = colorForElement(element);
        final Color fill = fillColorForElement(element);
        final double ctrlX = (startX + targetX) * 0.5;
        final double ctrlY = Math.min(startY, targetY) - Math.max(64.0, Math.abs(targetX - startX) * 0.22);

        g.save();

        // 1. 底层柔和实体弧线
        g.setStroke(accent);
        g.setGlobalAlpha(0.28);
        g.setLineWidth(6.0);
        g.beginPath();
        g.moveTo(startX, startY);
        g.quadraticCurveTo(ctrlX, ctrlY, targetX, targetY);
        g.stroke();

        // 2. 脉冲虚线主弧线
        g.setGlobalAlpha(0.95);
        g.setLineWidth(3.0);
        g.setLineDashes(AIM_ARC_DASH);
        g.setLineDashOffset(-timeSec * 96.0);
        g.beginPath();
        g.moveTo(startX, startY);
        g.quadraticCurveTo(ctrlX, ctrlY, targetX, targetY);
        g.stroke();

        // 3. 落点范围圈与准心刻度
        if (radius > 0.0) {
            g.setLineDashes((double[]) null);
            g.setGlobalAlpha(1.0);
            g.setFill(fill);
            g.fillOval(targetX - radius, targetY - radius, radius * 2.0, radius * 2.0);

            g.setStroke(accent);
            g.setLineWidth(2.4);
            g.setLineDashes(AIM_RING_DASH);
            g.setLineDashOffset(timeSec * 42.0);
            g.strokeOval(targetX - radius, targetY - radius, radius * 2.0, radius * 2.0);

            // 十字微刻度
            g.setLineDashes((double[]) null);
            g.setLineWidth(1.6);
            g.strokeLine(targetX - 10.0, targetY, targetX + 10.0, targetY);
            g.strokeLine(targetX, targetY - 10.0, targetX, targetY + 10.0);
        }

        // 起点与终点发光锚点
        g.setLineDashes((double[]) null);
        g.setFill(accent);
        g.fillOval(startX - 5.0, startY - 5.0, 10.0, 10.0);
        g.fillOval(targetX - 4.5, targetY - 4.5, 9.0, 9.0);

        // 4. 为范围内所有存活敌人绘制高对比菱形锁定角标
        if (enemies != null && !enemies.isEmpty() && radius >= 0.0) {
            double pulse = Math.sin(timeSec * 12.0) * 3.0;
            for (int i = 0; i < enemies.size(); i++) {
                EnemyView enemy = enemies.get(i);
                if (enemy == null || enemy.hp() <= 0) {
                    continue;
                }
                double dx = enemy.x() - targetX;
                double dy = enemy.y() - targetY;
                double hitRange = radius + enemy.radius();
                if (dx * dx + dy * dy <= hitRange * hitRange) {
                    drawDiamondLockReticle(g, enemy.x(), enemy.y(), enemy.radius() + 14.0 + pulse, accent);
                }
            }
        }

        g.restore();
    }

    private static void drawDiamondLockReticle(GraphicsContext g, double cx, double cy, double halfSize, Color accent) {
        double arm = Math.max(8.0, Math.min(16.0, halfSize * 0.44));
        // 深墨托底 + 高对比鎏金旋转菱形四角框
        g.save();
        g.translate(cx, cy);
        g.rotate(45.0);
        double left = -halfSize;
        double right = halfSize;
        double top = -halfSize;
        double bottom = halfSize;

        g.setStroke(COLOR_TEXT_STROKE);
        g.setLineWidth(5.2);
        strokeCornerArms(g, left, right, top, bottom, arm);

        g.setStroke(COLOR_LOCK_BRACKET);
        g.setLineWidth(2.6);
        strokeCornerArms(g, left, right, top, bottom, arm);
        g.restore();

        // 顶部中心高亮锁定小菱标
        double tipY = cy - halfSize * 1.32;
        double d = 5.0;
        g.setFill(COLOR_TEXT_STROKE);
        g.beginPath();
        g.moveTo(cx, tipY - d - 1.5);
        g.lineTo(cx + d + 1.5, tipY);
        g.lineTo(cx, tipY + d + 1.5);
        g.lineTo(cx - d - 1.5, tipY);
        g.closePath();
        g.fill();
        g.setFill(accent != null ? accent : COLOR_LOCK_BRACKET);
        g.beginPath();
        g.moveTo(cx, tipY - d);
        g.lineTo(cx + d, tipY);
        g.lineTo(cx, tipY + d);
        g.lineTo(cx - d, tipY);
        g.closePath();
        g.fill();
    }

    private static void strokeCornerArms(GraphicsContext g,
                                         double left, double right, double top, double bottom, double arm) {
        g.strokeLine(left, top, left + arm, top);
        g.strokeLine(left, top, left, top + arm);
        g.strokeLine(right, top, right - arm, top);
        g.strokeLine(right, top, right, top + arm);
        g.strokeLine(left, bottom, left + arm, bottom);
        g.strokeLine(left, bottom, left, bottom - arm);
        g.strokeLine(right, bottom, right - arm, bottom);
        g.strokeLine(right, bottom, right, bottom - arm);
    }

    // ==================== 8. 事件总线一键绑定 ====================

    /**
     * 订阅战斗事件总线，自动将伤害、AOE、破绽、击杀与 Boss 转阶段转化为全套视听打击感反馈。
     */
    public void bindToEventBus(EventBus bus) {
        if (bus == null) {
            return;
        }

        bus.subscribe(GameEvent.DamageRequest.class, e -> {
            // 仅玩家主动伤害（近战、剑气、弹反球）计入 COMBO，排除 UpperAutoTurret 0.8s 被动射线
            if (e.fromMelee()) {
                registerComboHit();
                triggerHitstop(HITSTOP_LIGHT);
                addTrauma(0.14);
            } else {
                addTrauma(0.04);
            }
            triggerEnemySquash(e.targetEnemyId());
        });

        bus.subscribe(GameEvent.AreaEffectRequest.class, e -> {
            Color color = colorForElement(e.element());
            if (e.radius() >= 1500.0) {
                if (e.element() != null) {
                    spawnTieredSpellVfx(e.centerX(), e.centerY(), e.radius(), e.element(), 1, null);
                }
                triggerHitstop(HITSTOP_HEAVY);
                addTrauma(0.55);
                spawnShockwave(e.centerX(), e.centerY(), 460.0, color);
                spawnShockwave(e.centerX(), e.centerY(), 720.0, COLOR_PURE_WHITE);
                return;
            }
            int tier = 0;
            if (activeSpellTierSupplier != null) {
                tier = activeSpellTierSupplier.getAsInt();
            }
            if (tier <= 0) {
                tier = inferSpellTierFromRadius(e.element(), e.radius());
            }
            if (e.element() != null) {
                spawnTieredSpellVfx(e.centerX(), e.centerY(), e.radius(), e.element(), tier, null);
            }
            if (tier == 1) {
                boolean hasFlipbook = vfxFlipbookEngine != null && e.element() != null;
                if (e.baseAmount() > 0 && !hasFlipbook) {
                    spawnHitSparks(e.centerX(), e.centerY(), 0, color, 10);
                    spawnHitCrossFlash(e.centerX(), e.centerY(), 46.0, color, false);
                }
                addTrauma(0.14);
                if (!hasFlipbook) {
                    spawnShockwave(e.centerX(), e.centerY(), Math.max(48.0, Math.min(e.radius(), 420.0)), color);
                }
            }
        });

        bus.subscribe(GameEvent.BreakStrikeTriggered.class, e -> {
            registerComboHit();
            triggerEnemySquash(e.enemyId());
            triggerHitstop(HITSTOP_BREAK);
            addTrauma(0.55);
            spawnDamagePopup(e.x(), e.y() - 18.0, "-" + e.finalDamage(), COLOR_CRIT_GOLD, true);
            spawnBreakStamp(e.x(), e.y() - 28.0, resolveBreakElement());
            spawnShockwave(e.x(), e.y(), 120.0, COLOR_CYAN_ACCENT);
            spawnHitSparks(e.x(), e.y(), 0, COLOR_CRIT_GOLD, 14);
            if (!spawnBreakImpactFlipbook(e.x(), e.y())) {
                spawnHitCrossFlash(e.x(), e.y(), 64.0, COLOR_CRIT_GOLD, true);
            }
        });

        bus.subscribe(GameEvent.EnemyKilled.class, e -> {
            if (e.enemyId() >= 0) {
                spawnDustOrbs(e.x(), e.y(), 3);
                addTrauma(0.16);
            }
        });

        bus.subscribe(GameEvent.WaveOrBossChanged.class, e -> {
            if (e.bossPhaseChanged() && e.bossPhase() > 0) {
                addTrauma(0.45);
                spawnShockwave(SCREEN_CENTER_X, SCREEN_CENTER_Y, 420.0, COLOR_DANGER_RED);
            }
        });
    }

    // ==================== 9. 帧更新与分层渲染 ====================

    /**
     * 推进全部打击感子系统计时器与对象池活跃特效（使用真实帧耗时）。
     */
    public void update(double realDt) {
        if (realDt <= 0.0) {
            return;
        }
        double dt = Math.min(realDt, MAX_DT_STEP);

        // 1. 顿帧递减
        if (hitstopRemaining > 0.0) {
            hitstopRemaining = Math.max(0.0, hitstopRemaining - dt);
        }

        // 2. Trauma² 衰减震屏与偏移重算
        if (trauma > 0.0) {
            trauma = Math.max(0.0, trauma - TRAUMA_DECAY_PER_SEC * dt);
        }
        if (trauma > 0.0) {
            double shake = trauma * trauma;
            double noiseX = visualRandom.nextDouble() * 2.0 - 1.0;
            double noiseY = visualRandom.nextDouble() * 2.0 - 1.0;
            shakeOffsetX = MAX_SHAKE_OFFSET * shake * noiseX;
            shakeOffsetY = MAX_SHAKE_OFFSET * shake * noiseY;
        } else {
            shakeOffsetX = 0.0;
            shakeOffsetY = 0.0;
        }

        // 3. 蓝尘 HUD 弹跳衰减与 COMBO 连击窗口倒计时
        if (blueDustHudScale > 1.0) {
            blueDustHudScale = 1.0 + (blueDustHudScale - 1.0) * Math.exp(-12.0 * dt);
            if (blueDustHudScale < 1.002) {
                blueDustHudScale = 1.0;
            }
        }
        if (comboRemaining > 0.0) {
            comboRemaining = Math.max(0.0, comboRemaining - dt);
            if (comboRemaining <= 0.0) {
                comboCount = 0;
                comboPopScale = 1.0;
            }
        }
        if (comboPopScale > 1.0) {
            comboPopScale = 1.0 + (comboPopScale - 1.0) * Math.exp(-14.0 * dt);
            if (comboPopScale < 1.004) {
                comboPopScale = 1.0;
            }
        }

        // 4. 敌人受击挤压拉伸与闪白计时回弹（稳定后归还对象池避免内存增长）
        if (!enemySquashes.isEmpty()) {
            double recover = 1.0 - Math.exp(-15.0 * dt);
            Iterator<Map.Entry<Integer, SquashState>> it = enemySquashes.entrySet().iterator();
            while (it.hasNext()) {
                SquashState s = it.next().getValue();
                if (s.flashRemaining > 0.0) {
                    s.flashRemaining = Math.max(0.0, s.flashRemaining - dt);
                }
                s.scaleX += (1.0 - s.scaleX) * recover;
                s.scaleY += (1.0 - s.scaleY) * recover;
                if (s.flashRemaining <= 0.0
                        && Math.abs(s.scaleX - 1.0) < 0.005
                        && Math.abs(s.scaleY - 1.0) < 0.005) {
                    it.remove();
                    squashPool.release(s);
                }
            }
        }

        // 5. 更新活跃抛物线伤害飘字（O(1) 交换删除）
        for (int i = activePopups.size() - 1; i >= 0; i--) {
            DamagePopup p = activePopups.get(i);
            p.age += dt;
            if (p.age >= p.life) {
                swapRemove(activePopups, i, popupPool);
                continue;
            }
            p.vy += POPUP_GRAVITY * dt;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
        }

        // 6. 更新活跃「破！」印章
        for (int i = activeStamps.size() - 1; i >= 0; i--) {
            BreakStamp s = activeStamps.get(i);
            s.age += dt;
            if (s.age >= s.life) {
                swapRemove(activeStamps, i, stampPool);
            }
        }

        // 7. 更新活跃冲击波环
        for (int i = activeShockwaves.size() - 1; i >= 0; i--) {
            Shockwave w = activeShockwaves.get(i);
            w.age += dt;
            if (w.age >= w.life) {
                swapRemove(activeShockwaves, i, shockwavePool);
            }
        }

        // 8. 更新活跃磁吸二次贝塞尔蓝尘飞球
        for (int i = activeDustOrbs.size() - 1; i >= 0; i--) {
            DustOrb o = activeDustOrbs.get(i);
            o.prevX = o.x;
            o.prevY = o.y;
            o.age += dt;
            if (o.age >= o.life) {
                swapRemove(activeDustOrbs, i, dustOrbPool);
                blueDustHudScale = DUST_HUD_POP_SCALE;
                continue;
            }
            if (o.age < DUST_SCATTER_DURATION) {
                double drag = Math.exp(-5.0 * dt);
                o.scatterVx *= drag;
                o.scatterVy *= drag;
                o.x += o.scatterVx * dt;
                o.y += o.scatterVy * dt;
            } else {
                if (!o.homingInitialized) {
                    o.homingInitialized = true;
                    o.homingStartX = o.x;
                    o.homingStartY = o.y;
                    o.ctrlX = (o.homingStartX + HUD_DUST_TARGET_X) * 0.5
                            + (o.homingStartX - o.startX) * 0.85;
                    o.ctrlY = Math.min(o.homingStartY, HUD_DUST_TARGET_Y) - 110.0;
                }
                double t = clamp01((o.age - DUST_SCATTER_DURATION) / DUST_HOMING_DURATION);
                double u = t * t;
                double inv = 1.0 - u;
                o.x = inv * inv * o.homingStartX + 2.0 * inv * u * o.ctrlX + u * u * HUD_DUST_TARGET_X;
                o.y = inv * inv * o.homingStartY + 2.0 * inv * u * o.ctrlY + u * u * HUD_DUST_TARGET_Y;
            }
        }

        // 9. 更新活跃弯月刀光
        for (int i = activeSlashes.size() - 1; i >= 0; i--) {
            MeleeSlash s = activeSlashes.get(i);
            s.age += dt;
            if (s.age >= s.life) {
                swapRemove(activeSlashes, i, slashPool);
            }
        }

        // 10. 更新活跃冲刺残影
        for (int i = activeAfterimages.size() - 1; i >= 0; i--) {
            DashAfterimage g = activeAfterimages.get(i);
            g.age += dt;
            if (g.age >= g.life) {
                swapRemove(activeAfterimages, i, afterimagePool);
            }
        }

        // 11. 更新活跃四元素法术几何特效（O(1) 交换删除归还对象池）
        for (int i = activeSpellVfx.size() - 1; i >= 0; i--) {
            ElementalSpellVfx v = activeSpellVfx.get(i);
            v.age += dt;
            if (v.age >= v.life) {
                swapRemove(activeSpellVfx, i, spellVfxPool);
            }
        }

        // 12. 更新高速受击火星粒子
        double sparkDrag = Math.exp(-4.2 * dt);
        for (int i = activeHitSparks.size() - 1; i >= 0; i--) {
            HitSpark s = activeHitSparks.get(i);
            s.age += dt;
            if (s.age >= s.life) {
                swapRemove(activeHitSparks, i, sparkPool);
                continue;
            }
            s.vx *= sparkDrag;
            s.vy = s.vy * sparkDrag + SPARK_GRAVITY * dt;
            s.x += s.vx * dt;
            s.y += s.vy * dt;
        }

        // 13. 更新交叉十字斩击星芒
        for (int i = activeCrossFlashes.size() - 1; i >= 0; i--) {
            HitCrossFlash f = activeCrossFlashes.get(i);
            f.age += dt;
            if (f.age >= f.life) {
                swapRemove(activeCrossFlashes, i, crossFlashPool);
            }
        }

        // 14. 更新双层共鸣贝塞尔光弧（0.35s 快速衰减）
        for (int i = activeBeams.size() - 1; i >= 0; i--) {
            ResonanceBeam b = activeBeams.get(i);
            b.age += dt;
            if (b.age >= b.life) {
                swapRemove(activeBeams, i, beamPool);
            }
        }

        // 15. 更新信标自动炮可见结晶能量射线
        for (int i = activeTurretLasers.size() - 1; i >= 0; i--) {
            BeaconLaserBeam l = activeTurretLasers.get(i);
            l.age += dt;
            if (l.age >= l.life) {
                swapRemove(activeTurretLasers, i, turretLaserPool);
            }
        }

        // 16. 更新手牌合成炼金星环爆花、L3 真名横幅与阿锈受击红闪/白闪计时器
        for (int i = activeMergeBursts.size() - 1; i >= 0; i--) {
            HandMergeBurst b = activeMergeBursts.get(i);
            b.age += dt;
            if (b.age >= b.life) {
                swapRemove(activeMergeBursts, i, mergeBurstPool);
            }
        }
        if (level3BannerRemaining > 0.0) {
            level3BannerElapsed += dt;
            level3BannerRemaining = Math.max(0.0, level3BannerRemaining - dt);
        }
        if (playerHurtFlashRemaining > 0.0) {
            playerHurtFlashRemaining = Math.max(0.0, playerHurtFlashRemaining - dt);
        }
        if (playerHitWhiteRemaining > 0.0) {
            playerHitWhiteRemaining = Math.max(0.0, playerHitWhiteRemaining - dt);
        }
        if (ultimateThemeActive) {
            ultimateThemeElapsed += dt;
            if (ultimateThemeElapsed >= ULTIMATE_THEME_VFX_DURATION) {
                ultimateThemeActive = false;
                ultimateThemeElapsed = 0.0;
            }
        }
        if (bossUltBeamActive) {
            bossUltBeamElapsed += dt;
            if (bossUltBeamElapsed >= BOSS_ULT_BEAM_DURATION) {
                bossUltBeamActive = false;
                bossUltBeamElapsed = 0.0;
            }
        }

        if (vfxFlipbookEngine != null) {
            vfxFlipbookEngine.update(dt);
        }
    }

    /**
     * 渲染世界空间特效层（随相机震屏偏移）：冲刺残影 → 冲击波 → 双层共鸣光弧 → 元素法术 → 弯月刀光 → 十字星芒 → 受击火星 → 抛物线飘字 → 「破！」印章。
     */
    public void renderWorldEffects(GraphicsContext g) {
        if (g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        renderAfterimages(g);
        renderShockwaves(g);
        renderResonanceBeams(g);
        renderTurretLasers(g);
        renderElementalSpellVfx(g);
        renderUltimateThemeVfx(g);
        renderBossUltBeam(g);
        if (vfxFlipbookEngine != null) {
            vfxFlipbookEngine.render(g);
        }
        renderMeleeSlashes(g);
        renderHitCrossFlashes(g);
        renderHitSparks(g);
        renderDamagePopups(g);
        renderBreakStamps(g);
        g.restore();
    }

    private void renderTurretLasers(GraphicsContext g) {
        if (activeTurretLasers.isEmpty()) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        for (int i = 0; i < activeTurretLasers.size(); i++) {
            BeaconLaserBeam l = activeTurretLasers.get(i);
            double t = clamp01(l.age / l.life);
            UiKit.beam(g, l.x1, l.y1, l.x2, l.y2, 1.0 - t);
        }
        g.restore();
    }

    private void renderResonanceBeams(GraphicsContext g) {
        if (activeBeams.isEmpty()) {
            return;
        }
        for (int i = 0; i < activeBeams.size(); i++) {
            ResonanceBeam b = activeBeams.get(i);
            double t = clamp01(b.age / b.life);
            double alpha = 1.0 - t * t;

            g.setGlobalAlpha(alpha * 0.45);
            g.setStroke(b.color);
            g.setLineWidth(11.0 * (1.0 - t * 0.65));
            g.beginPath();
            g.moveTo(b.x1, b.y1);
            g.quadraticCurveTo(b.ctrlX, b.ctrlY, b.x2, b.y2);
            g.stroke();

            g.setGlobalAlpha(alpha * 0.96);
            g.setStroke(COLOR_PURE_WHITE);
            g.setLineWidth(2.8 * (1.0 - t * 0.55));
            g.beginPath();
            g.moveTo(b.x1, b.y1);
            g.quadraticCurveTo(b.ctrlX, b.ctrlY, b.x2, b.y2);
            g.stroke();

            // 沿曲线飞驰的流动光珠
            double inv = 1.0 - t;
            double ox = inv * inv * b.x1 + 2.0 * inv * t * b.ctrlX + t * t * b.x2;
            double oy = inv * inv * b.y1 + 2.0 * inv * t * b.ctrlY + t * t * b.y2;
            g.setFill(b.color);
            g.fillOval(ox - 7.0, oy - 7.0, 14.0, 14.0);
            g.setFill(COLOR_PURE_WHITE);
            g.fillOval(ox - 3.5, oy - 3.5, 7.0, 7.0);
        }
        g.setGlobalAlpha(1.0);
    }

    /**
     * 渲染屏幕空间特效层（不受相机震屏影响）：磁吸贝塞尔蓝尘飞球 + COMBO 连击徽标。
     */
    public void renderScreenEffects(GraphicsContext g) {
        if (g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        for (int i = 0; i < activeDustOrbs.size(); i++) {
            DustOrb o = activeDustOrbs.get(i);
            double progress = o.age / o.life;
            double alpha = (progress < 0.85) ? 1.0 : clamp01((1.0 - progress) / 0.15);

            // 尾迹点
            g.setGlobalAlpha(alpha * 0.65);
            g.setFill(COLOR_DUST_TRAIL);
            double tr = o.radius * 0.9;
            g.fillOval(o.prevX - tr, o.prevY - tr, tr * 2.0, tr * 2.0);

            // 外光晕
            g.setGlobalAlpha(alpha * 0.85);
            g.setFill(COLOR_DUST_HALO);
            double hr = o.radius * 1.95;
            g.fillOval(o.x - hr, o.y - hr, hr * 2.0, hr * 2.0);

            // 高亮核心
            g.setGlobalAlpha(alpha);
            g.setFill(COLOR_DUST_CORE);
            g.fillOval(o.x - o.radius * 0.72, o.y - o.radius * 0.72, o.radius * 1.44, o.radius * 1.44);
        }
        renderComboBadge(g);
        renderHandMergeBursts(g);
        renderPlayerHurtEdgeFlash(g);
        renderLevel3TrueNameBanner(g);
        g.restore();
    }

    private void renderPlayerHurtEdgeFlash(GraphicsContext g) {
        if (playerHurtFlashRemaining <= 0.0) {
            return;
        }
        double ratio = clamp01(playerHurtFlashRemaining / PLAYER_HURT_FLASH_DURATION);
        double alpha = ratio * ratio;
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.setGlobalAlpha(alpha);
        g.setFill(HURT_VIG_TOP);
        g.fillRect(0.0, 0.0, 1280.0, 88.0);
        g.setFill(HURT_VIG_BOTTOM);
        g.fillRect(0.0, 720.0 - 88.0, 1280.0, 88.0);
        g.setFill(HURT_VIG_LEFT);
        g.fillRect(0.0, 0.0, 96.0, 720.0);
        g.setFill(HURT_VIG_RIGHT);
        g.fillRect(1280.0 - 96.0, 0.0, 96.0, 720.0);
        g.setStroke(COLOR_DANGER_RED);
        g.setLineWidth(4.5);
        g.strokeRect(2.0, 2.0, 1276.0, 716.0);
        g.restore();
    }

    private void renderHandMergeBursts(GraphicsContext g) {
        if (activeMergeBursts.isEmpty()) {
            return;
        }
        Optional<Image[]> breakFramesOpt = assetManager != null
                ? assetManager.getAutoFlipbookFrames(VfxFlipbookEngine.VFX_BREAK_IMPACT)
                : Optional.empty();
        Image[] breakFrames = breakFramesOpt.orElse(null);

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        for (int i = 0; i < activeMergeBursts.size(); i++) {
            HandMergeBurst b = activeMergeBursts.get(i);
            double t = clamp01(b.age / b.life);
            double ease = easeOutCubic(t);
            double fade = 1.0 - t * t;

            // 优先叠加手绘金色爆花序列帧（纯 SRC_OVER）
            if (breakFrames != null && breakFrames.length > 0) {
                int idx = Math.min(breakFrames.length - 1, (int) (t * breakFrames.length));
                double sz = 132.0 * (0.85 + 0.35 * ease);
                g.setGlobalAlpha(fade);
                g.drawImage(breakFrames[idx], b.x - sz * 0.5, b.y - sz * 0.5, sz, sz);
            }

            // 炼金双层星环 + 8 枚放射金星
            double r = 24.0 + 52.0 * ease;
            g.setGlobalAlpha(fade * 0.92);
            g.setStroke(COLOR_CRIT_GOLD);
            g.setLineWidth(Math.max(1.5, 4.2 * (1.0 - t)));
            g.strokeOval(b.x - r, b.y - r, r * 2.0, r * 2.0);
            g.setStroke(COLOR_PURE_WHITE);
            g.setLineWidth(1.4);
            double innerR = r * 0.72;
            g.strokeOval(b.x - innerR, b.y - innerR, innerR * 2.0, innerR * 2.0);

            for (int s = 0; s < 8; s++) {
                double ang = s * (Math.PI * 0.25) + t * 0.9;
                double dist = 16.0 + 58.0 * ease;
                double sx = b.x + Math.cos(ang) * dist;
                double sy = b.y + Math.sin(ang) * dist;
                double d = (4.5 - 2.5 * t);
                g.setFill(s % 2 == 0 ? COLOR_CRIT_GOLD : COLOR_PURE_WHITE);
                g.beginPath();
                g.moveTo(sx, sy - d);
                g.lineTo(sx + d, sy);
                g.lineTo(sx, sy + d);
                g.lineTo(sx - d, sy);
                g.closePath();
                g.fill();
            }
        }
        g.restore();
    }

    /**
     * 绘制 L3 满级真名宣召 0.34s 极速斜切微特写横幅（全量纯 {@code SRC_OVER}，零黑框、零 {@code setEffect}）。
     */
    public void renderLevel3TrueNameBanner(GraphicsContext g) {
        if (g == null || level3BannerRemaining <= 0.0 || level3BannerTitle.isBlank()) {
            return;
        }
        double p = clamp01(level3BannerElapsed / L3_BANNER_DURATION);
        double slideIn = p < 0.20 ? easeOutCubic(p / 0.20) : 1.0;
        double fadeOut = p > 0.72 ? clamp01((1.0 - p) / 0.28) : 1.0;
        double slideX = (1.0 - slideIn) * 420.0 - (p > 0.72 ? (1.0 - fadeOut) * 160.0 : 0.0);

        Color accent = colorForElement(level3BannerElement);
        Color tint = switch (level3BannerElement) {
            case PURIFY_HEAT -> COLOR_L3_TINT_HEAT;
            case SPORE_SLOW -> COLOR_L3_TINT_SPORE;
            case SONIC_STUN -> COLOR_L3_TINT_SONIC;
            case GALE_KNOCKBACK -> COLOR_L3_TINT_GALE;
        };

        double halfH = 54.0;
        double halfSpanX = 760.0;

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.setGlobalAlpha(fadeOut);
        g.translate(SCREEN_CENTER_X + slideX, 208.0);
        g.rotate(-7.0);

        // 主黑金底带 + 元素高对比暗衬
        g.setFill(COLOR_L3_BAND_BG);
        g.fillRect(-halfSpanX, -halfH, halfSpanX * 2.0, halfH * 2.0);
        g.setFill(tint);
        g.fillRect(-halfSpanX, -halfH, halfSpanX * 2.0, halfH * 2.0);

        // 10 条高速斜切速度线
        for (int i = 0; i < L3_SPEED_Y.length; i++) {
            double shift = ((level3BannerElapsed * 3600.0 + i * 197.0) % (halfSpanX * 2.2));
            double x2 = halfSpanX + 120.0 - shift;
            double x1 = x2 - L3_SPEED_LEN[i];
            g.setGlobalAlpha(fadeOut * (i % 3 == 0 ? 0.65 : 0.42));
            g.setStroke(i % 3 == 0 ? COLOR_PURE_WHITE : accent);
            g.setLineWidth(i % 2 == 0 ? 2.4 : 1.3);
            g.strokeLine(x1, L3_SPEED_Y[i], x2, L3_SPEED_Y[i]);
        }

        // 上下双层锐利亮边
        g.setGlobalAlpha(fadeOut);
        g.setStroke(accent);
        g.setLineWidth(4.0);
        g.strokeLine(-halfSpanX, -halfH, halfSpanX, -halfH);
        g.strokeLine(-halfSpanX, halfH, halfSpanX, halfH);
        g.setStroke(COLOR_PURE_WHITE);
        g.setLineWidth(1.4);
        g.strokeLine(-halfSpanX, -halfH + 4.5, halfSpanX, -halfH + 4.5);
        g.strokeLine(-halfSpanX, halfH - 4.5, halfSpanX, halfH - 4.5);

        // 左侧 TIER III 铭牌
        g.setFill(accent);
        g.fillRect(-355.0, -34.0, 174.0, 20.0);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_L3_BADGE);
        g.setFill(COLOR_L3_BAND_BG);
        g.fillText("TIER III // 真名解放", -268.0, -19.5);

        // 真名大字双层描边砸屏
        double scale = p < 0.22 ? (1.28 - 0.28 * slideIn) : 1.0;
        g.save();
        g.scale(scale, scale);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_L3_TITLE);
        g.setStroke(COLOR_TEXT_STROKE);
        g.setLineWidth(7.0);
        g.strokeText(level3BannerTitle, 3.0, 20.0);
        g.setFill(accent);
        g.fillText(level3BannerTitle, 2.5, 19.5);
        g.setFill(COLOR_PURE_WHITE);
        g.fillText(level3BannerTitle, 0.0, 17.0);
        g.restore();

        g.restore();
    }

    private void renderComboBadge(GraphicsContext g) {
        if (comboCount < 2 || comboRemaining <= 0.0) {
            return;
        }
        double ratio = clamp01(comboRemaining / COMBO_WINDOW_SECONDS);
        Color accent = comboCount >= 10 ? COLOR_COMBO_HIGH
                : (comboCount >= 5 ? COLOR_CRIT_GOLD : COLOR_CYAN_ACCENT);
        double fadeAlpha = ratio < 0.25 ? (ratio / 0.25) : 1.0;

        g.save();
        g.translate(COMBO_HUD_X, COMBO_HUD_Y);
        g.rotate(-6.0);
        g.scale(comboPopScale, comboPopScale);
        g.setGlobalAlpha(fadeAlpha);

        g.setFill(COLOR_COMBO_BG);
        g.fillRoundRect(-66.0, -32.0, 132.0, 62.0, 8.0, 8.0);
        g.setStroke(accent);
        g.setLineWidth(2.2);
        g.strokeRoundRect(-66.0, -32.0, 132.0, 62.0, 8.0, 8.0);

        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(FONT_COMBO_LABEL);
        g.setFill(COLOR_DEFAULT_STEEL);
        g.fillText("COMBO", -26.0, -14.0);

        g.setFont(FONT_COMBO_NUM);
        g.setStroke(COLOR_TEXT_STROKE);
        g.setLineWidth(4.0);
        g.strokeText("×" + comboCount, 12.0, 10.0);
        g.setFill(accent);
        g.fillText("×" + comboCount, 12.0, 10.0);

        // 2.5s 衰减倒计时槽
        double barW = 108.0;
        g.setFill(COLOR_COMBO_TRACK);
        g.fillRoundRect(-54.0, 19.0, barW, 4.5, 2.2, 2.2);
        g.setFill(accent);
        g.fillRoundRect(-54.0, 19.0, barW * ratio, 4.5, 2.2, 2.2);

        g.restore();
    }

    private void renderHitSparks(GraphicsContext g) {
        if (activeHitSparks.isEmpty()) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        for (int i = 0; i < activeHitSparks.size(); i++) {
            HitSpark s = activeHitSparks.get(i);
            double t = clamp01(s.age / s.life);
            double alpha = 1.0 - t * t;
            double tailX = s.x - s.vx * 0.032;
            double tailY = s.y - s.vy * 0.032;

            g.setGlobalAlpha(alpha * 0.86);
            g.setStroke(s.color);
            g.setLineWidth(s.width * (1.0 - t * 0.45));
            g.strokeLine(tailX, tailY, s.x, s.y);

            g.setGlobalAlpha(alpha);
            g.setStroke(COLOR_PURE_WHITE);
            g.setLineWidth(Math.max(1.0, s.width * 0.48));
            g.strokeLine(s.x - s.vx * 0.015, s.y - s.vy * 0.015, s.x, s.y);
        }
        g.restore();
    }

    private void renderHitCrossFlashes(GraphicsContext g) {
        if (activeCrossFlashes.isEmpty()) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        for (int i = 0; i < activeCrossFlashes.size(); i++) {
            HitCrossFlash f = activeCrossFlashes.get(i);
            double t = clamp01(f.age / f.life);
            double alpha = 1.0 - t * t;
            double arm = f.size * (0.45 + 0.72 * easeOutCubic(t));
            double thick = Math.max(2.0, (f.crit ? 10.5 : 7.0) * (1.0 - t * 0.78));

            g.save();
            g.translate(f.x, f.y);
            g.rotate(f.angleDeg);

            drawDiamondCross(g, arm, thick, f.color, alpha * 0.78);
            drawDiamondCross(g, arm * 0.72, thick * 0.48, COLOR_PURE_WHITE, alpha);
            g.restore();
        }
        g.restore();
    }

    private void drawDiamondCross(GraphicsContext g, double arm, double thick, Color color, double alpha) {
        g.setGlobalAlpha(alpha);
        g.setFill(color);
        // 水平锋芒
        starX[0] = -arm;
        starY[0] = 0.0;
        starX[1] = 0.0;
        starY[1] = -thick;
        starX[2] = arm;
        starY[2] = 0.0;
        starX[3] = 0.0;
        starY[3] = thick;
        g.fillPolygon(starX, starY, 4);

        // 垂直锋芒
        double vArm = arm * 0.86;
        starX[0] = 0.0;
        starY[0] = -vArm;
        starX[1] = thick;
        starY[1] = 0.0;
        starX[2] = 0.0;
        starY[2] = vArm;
        starX[3] = -thick;
        starY[3] = 0.0;
        g.fillPolygon(starX, starY, 4);
    }

    /**
     * 触发 3 主题全屏大招专属 {@code 0.80s} 动态主图演出 + 微震屏 + 已有序列帧叠加增强层次。
     * （纯 {@code BlendMode.SRC_OVER}，零黑框，零 {@code setEffect}。）
     */
    public void triggerUltimateThemeVfx(P5CutInOverlay.Theme theme) {
        this.ultimateTheme = (theme != null) ? theme : P5CutInOverlay.Theme.RESONANCE;
        this.ultimateThemeElapsed = 0.0;
        this.ultimateThemeActive = true;
        addTrauma(0.45);
        switch (this.ultimateTheme) {
            case PURIFY -> {
                if (vfxFlipbookEngine != null) {
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_HEAT_PILLAR, 320.0, 410.0, 300.0, 11.0, 0.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_HEAT_PILLAR, 640.0, 410.0, 360.0, 11.0, 0.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_HEAT_PILLAR, 960.0, 410.0, 300.0, 11.0, 0.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_HIT_IMPACT, 320.0, 460.0, 190.0, 16.0, -12.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_HIT_IMPACT, 640.0, 440.0, 230.0, 16.0, 0.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_HIT_IMPACT, 960.0, 460.0, 190.0, 16.0, 12.0, BlendMode.SRC_OVER);
                }
                spawnHitSparks(640.0, 460.0, 0, COLOR_PURIFY_AMBER, 20);
            }
            case RESONANCE -> {
                if (vfxFlipbookEngine != null) {
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_SONIC_BLAST, 640.0, 340.0, 480.0, 15.0, 0.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_BREAK_IMPACT, 440.0, 340.0, 300.0, 15.0, -10.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_BREAK_IMPACT, 840.0, 340.0, 300.0, 15.0, 10.0, BlendMode.SRC_OVER);
                }
                spawnHitSparks(640.0, 340.0, 0, COLOR_SONIC_SKY, 18);
            }
            case SYMBIOSIS -> {
                if (vfxFlipbookEngine != null) {
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_WIND_VORTEX, 640.0, 355.0, 440.0, 12.0, 0.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_SPORE_BURST, 420.0, 375.0, 320.0, 12.0, -8.0, BlendMode.SRC_OVER);
                    vfxFlipbookEngine.spawn(VfxFlipbookEngine.VFX_SPORE_BURST, 860.0, 375.0, 320.0, 12.0, 8.0, BlendMode.SRC_OVER);
                }
                spawnHitSparks(640.0, 355.0, 0, COLOR_POLARITY_MOSS, 18);
            }
        }
    }

    public boolean isUltimateThemeVfxActive() {
        return ultimateThemeActive;
    }

    public double getUltimateThemeVfxElapsed() {
        return ultimateThemeElapsed;
    }

    public P5CutInOverlay.Theme getUltimateThemeVfx() {
        return ultimateTheme;
    }

    /**
     * 触发 Boss 蓄力大招爆发：核心仍保留横向红利刃光束，主体改为
     * {@value #BOSS_ULT_SWORD_QI_LAYERS} 道猩红剑气从剑脊向左扇形蔓延（0.06s 顿帧 + 强震屏 + 信标命中火花，纯 SRC_OVER）。
     */
    public void triggerBossUltBeam(double bossOriginX, double beamCenterY) {
        this.bossUltBeamOriginX = bossOriginX;
        this.bossUltBeamCenterY = beamCenterY;
        this.bossUltBeamElapsed = 0.0;
        this.bossUltBeamActive = true;
        triggerHitstop(0.06);
        addTrauma(0.95);
        spawnShockwave(bossOriginX, beamCenterY, 210.0, COLOR_DANGER_RED);
        spawnShockwave(bossOriginX, beamCenterY, 150.0, COLOR_CRIT_GOLD);
        spawnHitSparks(178.0, beamCenterY, -1, COLOR_DANGER_RED, 18);
        spawnHitSparks(178.0, beamCenterY, -1, COLOR_CRIT_GOLD, 12);
    }

    public boolean isBossUltBeamActive() {
        return bossUltBeamActive;
    }

    private void renderBossUltBeam(GraphicsContext g) {
        if (!bossUltBeamActive) {
            return;
        }
        double t = clamp01(bossUltBeamElapsed / BOSS_ULT_BEAM_DURATION);
        double fade = t < 0.08 ? (0.85 + 0.15 * (t / 0.08))
                : (t < 0.68 ? 1.0 : clamp01((1.0 - t) / 0.32));
        double leftX = 112.0;
        double rightX = Math.max(760.0, bossUltBeamOriginX + 24.0);
        double drawW = rightX - leftX;
        double drawH = 320.0 * (0.94 + 0.12 * Math.sin(t * Math.PI));

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);

        // 1) 中心仍保留一束可读的猩红剑脊光束，但压暗为背景骨架，让剑气成为画面主角
        Optional<Image[]> sheetOpt = assetManager != null
                ? assetManager.getSpriteSheetFrames(VfxFlipbookEngine.VFX_BOSS_ULT_BEAM, 8)
                : Optional.empty();
        if (sheetOpt.isPresent() && sheetOpt.get().length > 0) {
            Image[] frames = sheetOpt.get();
            int idx = Math.min(frames.length - 1, Math.max(0, (int) Math.floor(t * frames.length)));
            g.setGlobalAlpha(fade * 0.44);
            g.drawImage(frames[idx], leftX, bossUltBeamCenterY - drawH * 0.5, drawW, drawH);
        } else {
            double halfH = 56.0 * (1.0 - t * 0.45);
            g.setGlobalAlpha(fade * 0.34);
            g.setFill(Color.web("#7B1726"));
            g.fillRect(leftX, bossUltBeamCenterY - halfH * 1.15, drawW, halfH * 2.3);
            g.setGlobalAlpha(fade * 0.60);
            g.setFill(COLOR_DANGER_RED);
            g.fillRect(leftX, bossUltBeamCenterY - halfH * 0.55, drawW, halfH * 1.10);
            g.setGlobalAlpha(fade * 0.85);
            g.setFill(COLOR_PURE_WHITE);
            g.fillRect(leftX, bossUltBeamCenterY - halfH * 0.18, drawW, halfH * 0.36);
        }

        // 2) 剑气蔓延：七道猩红月牙从 Boss 剑脊向左呈扇形逐层铺开，越靠外圈越晚报到
        Image swordQi = assetManager != null ? assetManager.getCrimsonSwordQiTex() : null;
        if (swordQi != null) {
            int layers = BOSS_ULT_SWORD_QI_LAYERS;
            double mid = (layers - 1) * 0.5;
            for (int i = 0; i < layers; i++) {
                double lane = i - mid;
                double laneAbs = Math.abs(lane);
                double delay = laneAbs * 0.038;
                double localT = clamp01((t - delay) / Math.max(0.28, 1.0 - delay));
                if (localT <= 0.0) {
                    continue;
                }
                double ease = 1.0 - Math.pow(1.0 - localT, 3.0);
                double angleDeg = lane * 6.2;
                double angleRad = Math.toRadians(angleDeg);
                double travel = (74.0 + laneAbs * 26.0)
                        + ease * (bossUltBeamOriginX - 286.0 - laneAbs * 34.0);
                double px = bossUltBeamOriginX - Math.cos(angleRad) * travel;
                double py = bossUltBeamCenterY + Math.sin(angleRad) * travel * 0.78;
                double size = (190.0 + laneAbs * 36.0) * (0.62 + 0.62 * ease);
                double layerAlpha = fade * (0.86 - 0.34 * localT) * (1.0 - laneAbs * 0.07);

                g.save();
                g.translate(px, py);
                g.rotate(angleDeg * 0.55 + localT * 12.0 * (lane < 0.0 ? -1.0 : 1.0));
                g.scale(-1.0, 1.0);
                g.setGlobalAlpha(Math.max(0.0, layerAlpha));
                g.drawImage(swordQi, -size * 0.5, -size * 0.5, size, size);
                g.restore();
            }
        }

        // 3) 剑脊爆点白闪：短促高亮，保证 Boss 大招释放瞬间的落点明确
        double flashT = clamp01(t / 0.22);
        double flashR = 38.0 + 150.0 * easeOutCubic(flashT);
        double flashAlpha = (1.0 - flashT) * 0.75;
        if (flashAlpha > 0.0) {
            Image orb = assetManager != null ? assetManager.getSoftGlowOrb() : null;
            if (orb != null) {
                g.setGlobalAlpha(flashAlpha);
                g.drawImage(orb, bossUltBeamOriginX - flashR, bossUltBeamCenterY - flashR * 1.05,
                        flashR * 2.0, flashR * 2.1);
            }
        }
        g.restore();
        g.setGlobalAlpha(1.0);
    }

    private void renderUltimateThemeVfx(GraphicsContext g) {
        if (!ultimateThemeActive || assetManager == null) {
            return;
        }
        String sheetKey = switch (ultimateTheme) {
            case PURIFY -> VfxFlipbookEngine.VFX_ULT_PURIFY_SHEET;
            case RESONANCE -> VfxFlipbookEngine.VFX_ULT_BEACON_SHEET;
            case SYMBIOSIS -> VfxFlipbookEngine.VFX_ULT_MOSS_SHEET;
        };
        double t = clamp01(ultimateThemeElapsed / ULTIMATE_THEME_VFX_DURATION);
        Optional<Image[]> sheetOpt = assetManager.getSpriteSheetFrames(sheetKey, 8);
        if (sheetOpt.isPresent() && sheetOpt.get().length > 0) {
            Image[] frames = sheetOpt.get();
            int idx = Math.min(frames.length - 1, Math.max(0, (int) Math.floor(t * frames.length)));
            double fade = (t < 0.08) ? (t / 0.08)
                    : (t < 0.72 ? 1.0 : clamp01((1.0 - t) / 0.28));
            double scale = 0.96 + 0.09 * easeOutCubic(t);
            double drawW = 1280.0 * scale;
            double drawH = 720.0 * scale;
            double cy = ultimateTheme == P5CutInOverlay.Theme.PURIFY ? 360.0 : 340.0;
            g.save();
            g.setGlobalBlendMode(BlendMode.SRC_OVER);
            g.setGlobalAlpha(fade * 0.95);
            g.drawImage(frames[idx], 640.0 - drawW * 0.5, cy - drawH * 0.5, drawW, drawH);
            g.restore();
            g.setGlobalAlpha(1.0);
            return;
        }
        String key = switch (ultimateTheme) {
            case PURIFY -> VfxFlipbookEngine.VFX_ULT_PURIFY;
            case RESONANCE -> VfxFlipbookEngine.VFX_ULT_BEACON;
            case SYMBIOSIS -> VfxFlipbookEngine.VFX_ULT_MOSS;
        };
        Optional<Image> imgOpt = assetManager.getImage(key);
        if (imgOpt.isEmpty()) {
            return;
        }
        Image img = imgOpt.get();
        double baseW = 1280.0;
        double baseH = 720.0;

        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        switch (ultimateTheme) {
            case PURIFY -> {
                // 白垩焚天：底部锚定地面 (640, 560)，拔地升腾 scaleY: 0.15 -> 1.12 + 高频微脉冲抖动
                double rise = easeOutCubic(clamp01(t / 0.28));
                double scaleY = 0.15 + 0.97 * rise;
                double scaleX = 0.90 + 0.16 * rise;
                double alpha = (t < 0.10) ? (0.94 * (t / 0.10))
                        : (t < 0.62 ? 0.94 : 0.94 * clamp01((1.0 - t) / 0.38));
                double jitterX = Math.sin(ultimateThemeElapsed * 85.0) * 3.5 * (1.0 - t * 0.6);
                double jitterY = Math.cos(ultimateThemeElapsed * 98.0) * 2.5 * (1.0 - t * 0.6);
                g.translate(640.0 + jitterX, 560.0 + jitterY);
                g.scale(scaleX, scaleY);
                g.setGlobalAlpha(alpha);
                g.drawImage(img, -baseW * 0.5, -baseH * 0.82, baseW, baseH);
            }
            case RESONANCE -> {
                // 信标脉冲：中心瞬间横拉爆开 scaleX: 0.35 -> 1.15, scaleY: 0.25 -> 1.05 + 爆发渐隐
                double snap = easeOutCubic(clamp01(t / 0.24));
                double scaleX = 0.35 + 0.80 * snap;
                double scaleY = 0.25 + 0.80 * snap;
                double alpha = (t < 0.08) ? (0.98 * (t / 0.08))
                        : (t < 0.32 ? 0.98 : 0.98 * clamp01((1.0 - t) / 0.68));
                g.translate(640.0, 340.0);
                g.scale(scaleX, scaleY);
                g.setGlobalAlpha(alpha);
                g.drawImage(img, -baseW * 0.5, -baseH * 0.5, baseW, baseH);
            }
            case SYMBIOSIS -> {
                // 苔庭共鸣：中心极速扩张 0.35 -> 1.15 + 顺时针旋转 0° -> +28° + 柔和消散
                double exp = easeOutCubic(clamp01(t / 0.32));
                double scale = 0.35 + 0.80 * exp;
                double rotDeg = 28.0 * t;
                double alpha = (t < 0.12) ? (0.94 * (t / 0.12))
                        : (t < 0.55 ? 0.94 : 0.94 * clamp01((1.0 - t) / 0.45));
                g.translate(640.0, 355.0);
                g.rotate(rotDeg);
                g.scale(scale, scale);
                g.setGlobalAlpha(alpha);
                g.drawImage(img, -baseW * 0.5, -baseH * 0.5, baseW, baseH);
            }
        }
        g.restore();
        g.setGlobalAlpha(1.0);
    }

    private void renderAfterimages(GraphicsContext g) {
        Image realGhost = null;
        if (assetManager != null) {
            Optional<Image[]> runCyan = assetManager.getAutoFlipbookCyanSilhouetteFrames(
                    AssetManager.SHEET_VANGUARD_RUN);
            if (runCyan.isPresent() && runCyan.get().length > 0) {
                realGhost = runCyan.get()[0];
            } else {
                realGhost = assetManager.getCyanSilhouetteImage(AssetKeys.CHAR_LOWER_VANGUARD).orElse(null);
            }
        }
        double runSize = SpriteRenderer.resolveLowerVanguardDrawSize(SpriteRenderer.VanguardAnimState.RUN);
        for (int i = 0; i < activeAfterimages.size(); i++) {
            DashAfterimage ghost = activeAfterimages.get(i);
            double t = clamp01(ghost.age / ghost.life);
            double alpha = (1.0 - t) * 0.56;
            g.save();
            g.translate(ghost.x, ghost.y);
            g.scale(ghost.facing, 1.0);
            g.setGlobalAlpha(alpha);

            if (realGhost != null) {
                g.drawImage(realGhost, -runSize * 0.5, 10.0 - runSize * (503.0 / 512.0), runSize, runSize);
                // 2 道高速冲刺风线（深岩青墨衬底 + 冷青锋线）
                g.setStroke(COLOR_SLASH_INK_SMOKE);
                g.setLineWidth(4.0);
                g.strokeLine(-56.0, -24.0, -10.0, -24.0);
                g.strokeLine(-48.0, -6.0, 4.0, -6.0);
                g.setStroke(COLOR_CYAN_ACCENT);
                g.setLineWidth(1.8);
                g.strokeLine(-54.0, -24.0, -12.0, -24.0);
                g.strokeLine(-46.0, -6.0, 2.0, -6.0);
            } else {
                g.setFill(COLOR_AFTERIMAGE_FILL);
                g.fillRoundRect(-16.0, -34.0, 32.0, 54.0, 12.0, 12.0);
                g.fillOval(-12.0, -52.0, 24.0, 24.0);
                g.setFill(COLOR_AFTERIMAGE_VISOR);
                g.fillRect(0.0, -44.0, 11.0, 5.0);
            }

            g.restore();
        }
        g.setGlobalAlpha(1.0);
    }

    private void renderShockwaves(GraphicsContext g) {
        for (int i = 0; i < activeShockwaves.size(); i++) {
            Shockwave w = activeShockwaves.get(i);
            double t = clamp01(w.age / w.life);
            double ease = 1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t);
            double r = w.maxRadius * (0.10 + 0.90 * ease);
            double alpha = 1.0 - t;

            g.setGlobalAlpha(alpha * 0.50);
            g.setStroke(w.color);
            g.setLineWidth(Math.max(2.0, 12.0 * (1.0 - t * 0.78)));
            g.strokeOval(w.x - r, w.y - r, r * 2.0, r * 2.0);

            g.setGlobalAlpha(alpha * 0.95);
            g.setStroke(COLOR_PURE_WHITE);
            g.setLineWidth(Math.max(1.0, 3.2 * (1.0 - t * 0.65)));
            double innerR = r * 0.92;
            g.strokeOval(w.x - innerR, w.y - innerR, innerR * 2.0, innerR * 2.0);
        }
        g.setGlobalAlpha(1.0);
    }

    private void renderElementalSpellVfx(GraphicsContext g) {
        if (activeSpellVfx.isEmpty()) {
            return;
        }
        // 使用分层发光的 SRC_OVER 绘制（规避 JavaFX Windows D3D 下 Canvas BlendMode.ADD 离屏盒发黑瑕疵）
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        for (int i = 0; i < activeSpellVfx.size(); i++) {
            ElementalSpellVfx v = activeSpellVfx.get(i);
            if (v.element == null) {
                continue;
            }
            double t = clamp01(v.age / v.life);
            if (v.flipbookAccentOnly) {
                drawFlipbookCompanionAccent(g, v, t);
                continue;
            }
            switch (v.element) {
                case PURIFY_HEAT -> drawPurifyHeatVfx(g, v, t);
                case SPORE_SLOW -> drawSporeSlowVfx(g, v, t);
                case SONIC_STUN -> drawSonicStunVfx(g, v, t);
                case GALE_KNOCKBACK -> drawGaleKnockbackVfx(g, v, t);
            }
        }
        g.restore();
    }

    /** 序列帧命中播放时的轻量地面衬底与中心闪核点缀（不喧宾夺主，零六边形，零旧块状程序图）。 */
    private void drawFlipbookCompanionAccent(GraphicsContext g, ElementalSpellVfx v, double t) {
        double env = (t < 0.14) ? (t / 0.14) : clamp01((1.0 - t) / 0.86);
        switch (v.element) {
            case PURIFY_HEAT -> {
                double rx = v.radius * (0.48 + 0.24 * easeOutCubic(Math.min(1.0, t * 2.4)));
                double ry = rx * 0.24;
                g.setGlobalAlpha(env * 0.85);
                g.setFill(COLOR_HEAT_SCORCH_POOL);
                g.fillOval(v.x - rx, v.y + 18.0 - ry, rx * 2.0, ry * 2.0);
                g.setGlobalAlpha(env * 0.72);
                g.setFill(COLOR_HEAT_GROUND_GLOW);
                g.fillOval(v.x - rx * 0.60, v.y + 16.0 - ry * 0.60, rx * 1.20, ry * 1.20);
            }
            case SPORE_SLOW -> {
                double expand = easeOutCubic(Math.min(1.0, t * 2.2));
                double rx = Math.max(66.0, v.radius * (0.62 + 0.28 * expand));
                double ry = rx * 0.28;
                g.setGlobalAlpha(env * 0.85);
                g.setFill(COLOR_SPORE_DEEP_POOL);
                g.fillOval(v.x - rx, v.y + 14.0 - ry, rx * 2.0, ry * 2.0);
                g.setGlobalAlpha(env * 0.75);
                g.setFill(COLOR_SPORE_MID_POOL);
                g.fillOval(v.x - rx * 0.68, v.y + 12.0 - ry * 0.68, rx * 1.36, ry * 1.36);
            }
            case SONIC_STUN -> {
                double flash = (1.0 - t) * (1.0 - t);
                Image glow = assetManager != null ? assetManager.getSoftGlowOrb() : null;
                g.save();
                if (glow != null) {
                    double gs = Math.max(72.0, v.radius * 0.82) * (0.55 + 0.60 * easeOutCubic(t));
                    g.setGlobalAlpha(flash * 0.78);
                    g.drawImage(glow, v.x - gs * 0.5, v.y - gs * 0.5, gs, gs);
                }
                double cr = 16.0 * (1.0 - t * 0.65);
                g.setGlobalAlpha(flash * 0.94);
                g.setFill(COLOR_PURE_WHITE);
                g.fillOval(v.x - cr, v.y - cr, cr * 2.0, cr * 2.0);
                g.restore();
            }
            case GALE_KNOCKBACK -> {
                // 叠播 512px 青晶风刃旋涡（快扩缩放 + 高速旋转 + Alpha 淡出），增强气浪爆发层次
                Image vortex = assetManager != null
                        ? assetManager.getImage(VfxFlipbookEngine.VFX_WIND_VORTEX).orElse(null)
                        : null;
                if (vortex != null) {
                    double expand = easeOutCubic(t);
                    double sz = Math.max(150.0, v.radius * 1.45) * (0.62 + 0.56 * expand);
                    g.save();
                    g.translate(v.x, v.y - 6.0);
                    g.rotate(v.seed * 57.3 + t * 210.0);
                    g.setGlobalAlpha(env * 0.82);
                    g.drawImage(vortex, -sz * 0.5, -sz * 0.5, sz, sz);
                    g.restore();
                }
            }
        }
        g.setGlobalAlpha(1.0);
    }

    /** 高热灼烧回退绘制：软光垂直烈焰羽流 + 螺旋火云团 + 爆燃核 + 上升火星（全量纯 SRC_OVER）。 */
    private void drawPurifyHeatVfx(GraphicsContext g, ElementalSpellVfx v, double t) {
        double env = (t < 0.14) ? (t / 0.14) : clamp01((1.0 - t) / 0.86);
        double expand = easeOutCubic(Math.min(1.0, t * 2.6));
        Image glow = assetManager != null ? assetManager.getSoftGlowOrb() : null;
        Image cloud = assetManager != null ? assetManager.getPainterlyCloudPuff() : null;
        Image comet = assetManager != null ? assetManager.getCometStreakTex() : null;

        // 1. 底部高温烟雾托底
        if (cloud != null) {
            for (int i = 0; i < 4; i++) {
                double lift = (t * 145.0) + i * 28.0;
                double sway = Math.sin(v.seed + i * 1.9 + t * 5.0) * v.radius * 0.22;
                double sz = v.radius * (0.92 + 0.34 * expand) * (1.0 - i * 0.12);
                g.setGlobalAlpha(env * (0.38 - i * 0.05));
                g.drawImage(cloud, v.x + sway - sz * 0.5, v.y + 18.0 - lift - sz * 0.5, sz, sz * 0.78);
            }
        }

        g.save();
        // 2. 垂直旋转的彗星烈焰羽流（代替旧矩形火柱）
        if (comet != null) {
            double plumeH = Math.max(220.0, v.radius * 2.3) * (0.45 + 0.65 * expand);
            for (int k = -1; k <= 1; k++) {
                g.save();
                g.translate(v.x + k * v.radius * 0.20, v.y + 18.0 - plumeH * 0.42);
                g.rotate(-90.0 + k * 7.0);
                double w = plumeH * (k == 0 ? 1.05 : 0.76);
                double h = v.radius * (k == 0 ? 0.85 : 0.54) * (1.08 - t * 0.45);
                g.setGlobalAlpha(env * (k == 0 ? 0.84 : 0.52));
                g.drawImage(comet, -w * 0.5, -h * 0.5, w, h);
                g.restore();
            }
        }
        // 3. 地面爆燃柔光核
        if (glow != null) {
            double gRx = v.radius * (0.95 + 0.65 * expand);
            double gRy = gRx * 0.38;
            g.setGlobalAlpha(env * 0.76);
            g.drawImage(glow, v.x - gRx, v.y - gRy, gRx * 2.0, gRy * 2.0);
            double core = v.radius * (0.75 + 0.35 * expand);
            g.setGlobalAlpha(env * 0.66);
            g.drawImage(glow, v.x - core * 0.5, v.y - core * 0.75, core, core * 1.1);
        }
        // 4. 暖金放射火舌火星
        for (int s = 0; s < 12; s++) {
            double frac = (s * 0.11 + t * 1.2) % 1.0;
            double sway = Math.sin(v.seed + s * 2.1 + t * 9.0) * 18.0;
            double ex = v.x + Math.cos(v.seed + s * 1.7) * v.radius * 0.48 + sway;
            double ey = v.y + 10.0 - frac * (v.radius * 1.65);
            double er = Math.max(2.0, 5.2 * (1.0 - frac));
            g.setGlobalAlpha(env * (1.0 - frac) * 0.92);
            g.setFill((s % 2 == 0) ? COLOR_HEAT_MID : COLOR_HEAT_CORE);
            g.fillOval(ex - er, ey - er, er * 2.0, er * 2.0);
        }
        g.restore();
    }

    /** 孢子减速回退绘制：有机扩散毒雾云团 + 飘升萤绿光斑（纯 SRC_OVER，彻底干掉全部六边形）。 */
    private void drawSporeSlowVfx(GraphicsContext g, ElementalSpellVfx v, double t) {
        double env = (t < 0.16) ? (t / 0.16) : clamp01((1.0 - t) / 0.46);
        double expand = easeOutCubic(Math.min(1.0, t * 2.0));
        Image cloud = assetManager != null ? assetManager.getPainterlyCloudPuff() : null;
        Image glow = assetManager != null ? assetManager.getSoftGlowOrb() : null;

        // 暗墨绿地面腐蚀柔影
        double rx = v.radius * (0.62 + 0.42 * expand);
        double ry = rx * 0.34;
        g.setGlobalAlpha(env * 0.34);
        g.setFill(COLOR_SPORE_OUTER);
        g.fillOval(v.x - rx, v.y - ry, rx * 2.0, ry * 2.0);

        g.save();
        if (cloud != null) {
            for (int i = 0; i < 7; i++) {
                double ang = v.seed + i * (Math.PI * 2.0 / 7.0) + t * 0.45;
                double dist = (i == 0 ? 0.0 : v.radius * (0.28 + 0.36 * expand));
                double cx = v.x + Math.cos(ang) * dist;
                double cy = v.y + Math.sin(ang) * dist * 0.38 - t * (16.0 + (i % 3) * 10.0);
                double sz = v.radius * (0.65 + (i % 3) * 0.18 + 0.25 * expand);
                g.save();
                g.translate(cx, cy);
                g.rotate(Math.toDegrees(ang) + t * 24.0);
                g.setGlobalAlpha(env * (i == 0 ? 0.52 : 0.38));
                g.drawImage(cloud, -sz * 0.5, -sz * 0.42, sz, sz * 0.84);
                g.restore();
            }
        }
        for (int b = 0; b < 10; b++) {
            double frac = (b * 0.15 + t * 1.05) % 1.0;
            double ang = v.seed + b * 2.39;
            double dist = v.radius * (0.18 + 0.68 * ((b % 3) * 0.38));
            double bx = v.x + Math.cos(ang) * dist + Math.sin(v.age * 7.0 + b) * 9.0;
            double by = v.y + Math.sin(ang) * dist * 0.40 - frac * 78.0;
            double ba = env * Math.sin(frac * Math.PI);
            if (glow != null) {
                double gs = 18.0 + (b % 3) * 8.0;
                g.setGlobalAlpha(ba * 0.64);
                g.drawImage(glow, bx - gs * 0.5, by - gs * 0.5, gs, gs);
            }
            g.setGlobalAlpha(ba * 0.90);
            g.setFill(COLOR_SPORE_INNER);
            g.fillOval(bx - 2.6, by - 2.6, 5.2, 5.2);
        }
        g.restore();
    }

    /** 声波眩晕回退绘制：纯 SRC_OVER 柔光共振波纹 + 空间扭曲核 + 高频波形震荡弧。 */
    private void drawSonicStunVfx(GraphicsContext g, ElementalSpellVfx v, double t) {
        Image glow = assetManager != null ? assetManager.getSoftGlowOrb() : null;
        g.save();
        if (glow != null) {
            double coreS = v.radius * (0.55 + 0.55 * (1.0 - t));
            g.setGlobalAlpha((1.0 - t) * 0.68);
            g.drawImage(glow, v.x - coreS * 0.5, v.y - coreS * 0.5, coreS, coreS);
        }
        for (int ring = 0; ring < 3; ring++) {
            double lag = ring * 0.16;
            double rt = clamp01((t - lag) / (1.0 - lag));
            if (rt <= 0.0 || rt >= 1.0) {
                continue;
            }
            double r = v.radius * (0.16 + 0.90 * easeOutCubic(rt));
            double alpha = (1.0 - rt);
            g.setGlobalAlpha(alpha * 0.78);
            g.setStroke(COLOR_SONIC_OUTER);
            g.setLineWidth(Math.max(2.0, 8.5 * (1.0 - rt * 0.72)));
            g.strokeOval(v.x - r, v.y - r, r * 2.0, r * 2.0);
            g.setGlobalAlpha(alpha * 0.95);
            g.setStroke(COLOR_SONIC_WAVE);
            g.setLineWidth(Math.max(1.0, 2.2 * (1.0 - rt * 0.6)));
            g.strokeOval(v.x - r * 0.95, v.y - r * 0.95, r * 1.90, r * 1.90);
        }

        double waveEnv = (1.0 - t) * Math.min(1.0, t * 9.0);
        double halfW = v.radius * (0.68 + 0.34 * easeOutCubic(t));
        double maxAmp = Math.max(12.0, v.radius * 0.22) * waveEnv;
        g.beginPath();
        for (int s = 0; s <= 24; s++) {
            double u = s / 24.0;
            double wx = v.x - halfW + u * halfW * 2.0;
            double wy = v.y + Math.sin(u * 28.0 - v.age * 38.0 + v.seed) * maxAmp * Math.sin(u * Math.PI);
            if (s == 0) {
                g.moveTo(wx, wy);
            } else {
                g.lineTo(wx, wy);
            }
        }
        g.setGlobalAlpha(waveEnv * 0.92);
        g.setStroke(COLOR_SONIC_WAVE);
        g.setLineWidth(2.4);
        g.stroke();
        g.restore();
    }

    /** 气浪击退回退绘制：对称旋转羽化风刃贴图 + 多道彗星气流轨迹（全量纯 SRC_OVER）。 */
    private void drawGaleKnockbackVfx(GraphicsContext g, ElementalSpellVfx v, double t) {
        double env = (t < 0.12) ? (t / 0.12) : clamp01((1.0 - t) / 0.88);
        double ease = easeOutCubic(t);
        Image crescent = assetManager != null ? assetManager.getCrescentSlashTex() : null;
        Image comet = assetManager != null ? assetManager.getCometStreakTex() : null;

        g.save();
        for (int dir = -1; dir <= 1; dir += 2) {
            double cx = v.x + dir * v.radius * (0.20 + 0.72 * ease);
            double sz = Math.max(90.0, v.radius * 1.15);
            if (crescent != null) {
                g.save();
                g.translate(cx, v.y);
                g.scale(dir, 1.0);
                g.setGlobalAlpha(env * 0.84);
                g.drawImage(crescent, -sz * 0.5, -sz * 0.5, sz, sz);
                g.restore();
            } else {
                double arcH = Math.max(54.0, v.radius * 0.56);
                g.setGlobalAlpha(env * 0.82);
                g.setStroke(COLOR_GALE_OUTER);
                g.setLineWidth(Math.max(3.0, 12.0 * (1.0 - t * 0.65)));
                g.beginPath();
                g.moveTo(cx - dir * 24.0, v.y - arcH);
                g.quadraticCurveTo(cx + dir * 28.0, v.y, cx - dir * 24.0, v.y + arcH);
                g.stroke();
            }
        }
        if (comet != null) {
            for (int s = 0; s < 5; s++) {
                double dir = (s % 2 == 0) ? 1.0 : -1.0;
                double row = (s - 2) * (v.radius * 0.22);
                double len = v.radius * (0.55 + (s % 2) * 0.25);
                double sx = v.x + dir * v.radius * (0.14 + 0.68 * ease);
                g.save();
                g.translate(sx, v.y + row);
                if (dir < 0.0) {
                    g.scale(-1.0, 1.0);
                }
                g.setGlobalAlpha(env * 0.62);
                g.drawImage(comet, -len * 0.75, -10.0, len, 20.0);
                g.restore();
            }
        }
        g.restore();
    }

    private void buildHexVertices(double cx, double cy, double r, double yFlat) {
        for (int i = 0; i < 6; i++) {
            double ang = (Math.PI / 3.0) * i;
            hexX[i] = cx + Math.cos(ang) * r;
            hexY[i] = cy + Math.sin(ang) * r * yFlat;
        }
    }

    private void fillHexPolygon(GraphicsContext g, double cx, double cy, double r,
                                double yFlat, Color color, double alpha) {
        buildHexVertices(cx, cy, r, yFlat);
        g.setGlobalAlpha(alpha);
        g.setFill(color);
        g.fillPolygon(hexX, hexY, 6);
    }

    private void strokeHexPolygon(GraphicsContext g, double cx, double cy, double r,
                                  double yFlat, Color color, double lineWidth, double alpha) {
        buildHexVertices(cx, cy, r, yFlat);
        g.setGlobalAlpha(alpha);
        g.setStroke(color);
        g.setLineWidth(lineWidth);
        g.strokePolygon(hexX, hexY, 6);
    }

    private int buildSlashCrescent(double r, double yAspect, double headRad,
                                   double sweepRad, double thickRatio, boolean sawtoothOuter) {
        int n = 0;
        for (int i = 0; i <= SLASH_ARC_SEGMENTS; i++) {
            double u = (double) i / SLASH_ARC_SEGMENTS;
            double a = headRad - sweepRad * (1.0 - u);
            double tooth = (sawtoothOuter && i > 0 && i < SLASH_ARC_SEGMENTS && (i & 1) == 0)
                    ? (0.14 * Math.sin(Math.PI * u))
                    : 0.0;
            double rr = r * (1.0 + tooth);
            slashPolyX[n] = Math.cos(a) * rr;
            slashPolyY[n] = Math.sin(a) * rr * yAspect;
            n++;
        }
        for (int i = SLASH_ARC_SEGMENTS; i >= 0; i--) {
            double u = (double) i / SLASH_ARC_SEGMENTS;
            double a = headRad - sweepRad * (1.0 - u);
            double rr = r * (1.0 - thickRatio * Math.sin(Math.PI * u));
            slashPolyX[n] = Math.cos(a) * rr;
            slashPolyY[n] = Math.sin(a) * rr * yAspect;
            n++;
        }
        return n;
    }

    private void renderMeleeSlashes(GraphicsContext g) {
        for (int i = 0; i < activeSlashes.size(); i++) {
            MeleeSlash s = activeSlashes.get(i);
            double t = clamp01(s.age / s.life);
            double alpha = 1.0 - t * t;
            double r = s.radius * (0.90 + 0.22 * t);

            // 优先播放 v0.7.4 三段全动态 6 帧刀光序列帧（纯 SRC_OVER 零黑框）
            if (assetManager != null) {
                String slashKey = switch (s.comboStep) {
                    case 1 -> VfxFlipbookEngine.VFX_SLASH_COMBO1;
                    case 2 -> VfxFlipbookEngine.VFX_SLASH_COMBO2;
                    default -> VfxFlipbookEngine.VFX_SLASH_COMBO3;
                };
                Optional<Image[]> framesOpt = assetManager.getAutoFlipbookFrames(slashKey);
                if (framesOpt.isPresent() && framesOpt.get().length > 0) {
                    Image[] frames = framesOpt.get();
                    int idx = Math.min(frames.length - 1, Math.max(0, (int) Math.floor(t * frames.length)));
                    double drawSz = switch (s.comboStep) {
                        case 1 -> 200.0;
                        case 2 -> 218.0;
                        default -> 288.0; // 第 3 段 1.35x+ 巨幅双色裂空重劈弧
                    };
                    double fade = t < 0.72 ? 1.0 : clamp01((1.0 - t) / 0.28);
                    g.save();
                    g.setGlobalBlendMode(BlendMode.SRC_OVER);
                    g.translate(s.x + s.facing * (s.comboStep == 3 ? 42.0 : 28.0), s.y - 12.0);
                    g.scale(s.facing, 1.0);
                    g.setGlobalAlpha(fade * (s.comboStep == 3 ? 0.98 : 0.92));
                    g.drawImage(frames[idx], -drawSz * 0.5, -drawSz * 0.5, drawSz, drawSz);
                    g.restore();
                    continue;
                }
            }

            g.save();
            g.translate(s.x, s.y);
            g.scale(s.facing, s.comboStep == 2 ? -1.0 : 1.0);
            g.translate(8.0, 0.0);
            double tilt = switch (s.comboStep) {
                case 1 -> -18.0;
                case 2 -> -16.0;
                default -> 0.0;
            };
            g.rotate(tilt);

            double startAngle = -68.0 + t * 18.0;
            double extent = (s.comboStep == 3) ? 168.0 : 136.0;
            double headRad = Math.toRadians(startAngle + extent);
            double sweepRad = Math.toRadians(extent);

            if (s.enchant == null) {
                if (s.comboStep == 3) {
                    renderHeavyDualToneSlashFallback(g, r * 1.15, headRad, sweepRad, alpha);
                } else {
                    renderUnenchantedSlash(g, r, startAngle, extent,
                            s.comboStep == 2 ? COLOR_CRIT_GOLD : s.color, s.comboStep, t, alpha);
                }
            } else {
                switch (s.enchant) {
                    case PURIFY_HEAT -> renderHeatSlash(g, r, headRad, sweepRad, alpha);
                    case SPORE_SLOW -> renderSporeSlash(g, r, headRad, sweepRad, t, alpha);
                    case SONIC_STUN -> renderSonicSlash(g, r, startAngle, extent, headRad, sweepRad, t, alpha);
                    case GALE_KNOCKBACK -> renderGaleSlash(g, r, headRad, sweepRad, t, alpha);
                }
            }

            g.restore();
        }
        g.setGlobalAlpha(1.0);
    }

    private void renderHeavyDualToneSlashFallback(GraphicsContext g, double r, double headRad,
                                                  double sweepRad, double alpha) {
        renderInkCrescentBacking(g, r, 0.80, headRad, sweepRad, 0.42, true, alpha);
        int outerN = buildSlashCrescent(r * 1.06, 0.80, headRad, sweepRad, 0.38, true);
        g.setGlobalAlpha(alpha * 0.90);
        g.setFill(COLOR_DANGER_RED);
        g.fillPolygon(slashPolyX, slashPolyY, outerN);
        int midN = buildSlashCrescent(r * 0.98, 0.78, headRad - 0.03, sweepRad * 0.92, 0.24, false);
        g.setGlobalAlpha(alpha * 0.96);
        g.setFill(COLOR_PURIFY_AMBER);
        g.fillPolygon(slashPolyX, slashPolyY, midN);
        int coreN = buildSlashCrescent(r * 0.93, 0.76, headRad - 0.06, sweepRad * 0.82, 0.11, false);
        g.setGlobalAlpha(alpha);
        g.setFill(COLOR_PURE_WHITE);
        g.fillPolygon(slashPolyX, slashPolyY, coreN);
    }

    private void renderInkCrescentBacking(GraphicsContext g, double r, double yAspect,
                                          double headRad, double sweepRad, double thickRatio,
                                          boolean sawtoothOuter, double alpha) {
        int inkN = buildSlashCrescent(r * 1.07, yAspect, headRad + 0.03, sweepRad * 1.04,
                Math.min(0.58, thickRatio + 0.09), sawtoothOuter);
        g.save();
        g.scale(1.07, 1.07);
        g.setGlobalAlpha(alpha * 0.36);
        g.setFill(COLOR_SLASH_INK_HAZE);
        g.fillPolygon(slashPolyX, slashPolyY, inkN);
        g.restore();

        g.setGlobalAlpha(alpha * 0.84);
        g.setFill(COLOR_SLASH_INK_SMOKE);
        g.fillPolygon(slashPolyX, slashPolyY, inkN);
    }

    private void renderUnenchantedSlash(GraphicsContext g, double r, double startAngle, double extent,
                                        Color color, int comboStep, double t, double alpha) {
        double headRad = Math.toRadians(startAngle + extent);
        double sweepRad = Math.toRadians(extent);
        double thick = (comboStep == 3) ? 0.34 : 0.28;
        // 1. 深岩青墨烟外缘
        renderInkCrescentBacking(g, r, 0.78, headRad, sweepRad, thick, false, alpha);
        // 2. 中层钢青/极性主弧
        int n = buildSlashCrescent(r, 0.78, headRad, sweepRad, thick, false);
        g.setGlobalAlpha(alpha * 0.92);
        g.setFill(color);
        g.fillPolygon(slashPolyX, slashPolyY, n);
        // 3. 内芯纯白锋刃高光
        int coreN = buildSlashCrescent(r * 0.93, 0.76, headRad - 0.06, sweepRad * 0.86, 0.12, false);
        g.setGlobalAlpha(alpha);
        g.setFill(COLOR_PURE_WHITE);
        g.fillPolygon(slashPolyX, slashPolyY, coreN);
    }

    /** 高热刀光：深岩青墨烟边 + 宽锯齿火焰外缘 + 白热窄芯（纯 SRC_OVER）。 */
    private void renderHeatSlash(GraphicsContext g, double r, double headRad, double sweepRad, double alpha) {
        renderInkCrescentBacking(g, r, 0.78, headRad, sweepRad, 0.44, true, alpha);

        int n = buildSlashCrescent(r, 0.78, headRad, sweepRad, 0.44, true);
        g.save();
        g.scale(1.06, 1.06);
        g.setGlobalAlpha(alpha * 0.42);
        g.setFill(COLOR_SLASH_HEAT_OUTER);
        g.fillPolygon(slashPolyX, slashPolyY, n);
        g.restore();

        g.setGlobalAlpha(alpha * 0.94);
        g.setFill(COLOR_SLASH_HEAT_MAIN);
        g.fillPolygon(slashPolyX, slashPolyY, n);

        int coreN = buildSlashCrescent(r * 0.91, 0.76, headRad - 0.08, sweepRad * 0.84, 0.14, false);
        g.setGlobalAlpha(alpha);
        g.setFill(COLOR_SLASH_HEAT_CORE);
        g.fillPolygon(slashPolyX, slashPolyY, coreN);
    }

    /** 孢子刀光：深岩青墨烟边 + 有机厚月牙 + 纯白刃脊 + 后缘垂滴孢子尾迹。 */
    private void renderSporeSlash(GraphicsContext g, double r, double headRad, double sweepRad, double t, double alpha) {
        renderInkCrescentBacking(g, r, 0.78, headRad, sweepRad, 0.35, false, alpha);

        int n = buildSlashCrescent(r, 0.78, headRad, sweepRad, 0.35, false);
        g.save();
        g.scale(1.05, 1.05);
        g.setGlobalAlpha(alpha * 0.42);
        g.setFill(COLOR_SLASH_SPORE_OUTER);
        g.fillPolygon(slashPolyX, slashPolyY, n);
        g.restore();

        g.setGlobalAlpha(alpha * 0.92);
        g.setFill(COLOR_SLASH_SPORE_MAIN);
        g.fillPolygon(slashPolyX, slashPolyY, n);

        int coreN = buildSlashCrescent(r * 0.92, 0.76, headRad - 0.06, sweepRad * 0.82, 0.11, false);
        g.setGlobalAlpha(alpha * 0.96);
        g.setFill(COLOR_PURE_WHITE);
        g.fillPolygon(slashPolyX, slashPolyY, coreN);

        // 4 颗带墨边衬底的后缘垂落孢子水滴
        for (int d = 0; d < 4; d++) {
            double u = 0.18 + d * 0.21;
            double a = headRad - sweepRad * (1.0 - u);
            double dropR = r * (0.94 + (d % 2) * 0.06);
            double dx = Math.cos(a) * dropR - 4.0 * t;
            double dy = Math.sin(a) * dropR * 0.78 + (12.0 + d * 6.0) * t;
            double rx = (5.0 - d * 0.5) * (1.0 - t * 0.35);
            double ry = rx * (1.35 + t * 0.85);
            g.setGlobalAlpha(alpha * 0.72);
            g.setFill(COLOR_SLASH_INK_SMOKE);
            g.fillOval(dx - rx - 1.5, dy - ry * 0.4 - 1.5, (rx + 1.5) * 2.0, (ry + 1.5) * 2.0);
            g.setGlobalAlpha(alpha * (0.90 - d * 0.10));
            g.setFill(COLOR_SLASH_SPORE_DROP);
            g.fillOval(dx - rx, dy - ry * 0.4, rx * 2.0, ry * 2.0);
        }
    }

    /** 声波刀光：深岩青墨烟边 + 锐利月牙 + 纯白刃芯 + 3 道墨边托底同心谐振弧环。 */
    private void renderSonicSlash(GraphicsContext g, double r, double startAngle, double extent,
                                  double headRad, double sweepRad, double t, double alpha) {
        renderInkCrescentBacking(g, r * 0.96, 0.80, headRad, sweepRad, 0.24, false, alpha);

        int n = buildSlashCrescent(r * 0.96, 0.80, headRad, sweepRad, 0.24, false);
        g.save();
        g.scale(1.05, 1.05);
        g.setGlobalAlpha(alpha * 0.40);
        g.setFill(COLOR_SLASH_SONIC_OUTER);
        g.fillPolygon(slashPolyX, slashPolyY, n);
        g.restore();

        g.setGlobalAlpha(alpha * 0.95);
        g.setFill(COLOR_SLASH_SONIC_MAIN);
        g.fillPolygon(slashPolyX, slashPolyY, n);

        int coreN = buildSlashCrescent(r * 0.92, 0.78, headRad - 0.05, sweepRad * 0.85, 0.10, false);
        g.setGlobalAlpha(alpha);
        g.setFill(COLOR_PURE_WHITE);
        g.fillPolygon(slashPolyX, slashPolyY, coreN);

        // 附加 3 道带深墨衬边的同心弧环（线宽递减、向外扩散）
        for (int k = 1; k <= 3; k++) {
            double rr = r * (0.58 + 0.24 * k + 0.12 * t);
            double ringAlpha = Math.max(0.0, alpha * (0.88 - k * 0.20));
            double lw = Math.max(1.2, 3.8 - k * 0.7);
            g.setGlobalAlpha(ringAlpha * 0.70);
            g.setStroke(COLOR_SLASH_INK_SMOKE);
            g.setLineWidth(lw + 2.6);
            g.strokeArc(-rr, -rr * 0.80, rr * 2.0, rr * 1.60, startAngle + k * 4.0, extent - k * 8.0, ArcType.OPEN);
            g.setGlobalAlpha(ringAlpha);
            g.setStroke(k == 1 ? COLOR_SLASH_SONIC_RING : COLOR_SLASH_SONIC_MAIN);
            g.setLineWidth(lw);
            g.strokeArc(-rr, -rr * 0.80, rr * 2.0, rr * 1.60, startAngle + k * 4.0, extent - k * 8.0, ArcType.OPEN);
        }
    }

    /** 气浪刀光：深岩青墨烟边 + 细长高速双弧 + 纯白刃芯 + 水平风刃切线。 */
    private void renderGaleSlash(GraphicsContext g, double r, double headRad, double sweepRad, double t, double alpha) {
        renderInkCrescentBacking(g, r * 1.12, 0.68, headRad, sweepRad * 0.94, 0.21, false, alpha);

        int n1 = buildSlashCrescent(r * 1.12, 0.68, headRad, sweepRad * 0.94, 0.21, false);
        g.save();
        g.scale(1.05, 1.05);
        g.setGlobalAlpha(alpha * 0.40);
        g.setFill(COLOR_SLASH_GALE_OUTER);
        g.fillPolygon(slashPolyX, slashPolyY, n1);
        g.restore();

        g.setGlobalAlpha(alpha * 0.96);
        g.setFill(COLOR_SLASH_GALE_MAIN);
        g.fillPolygon(slashPolyX, slashPolyY, n1);

        int coreN = buildSlashCrescent(r * 1.05, 0.66, headRad - 0.05, sweepRad * 0.82, 0.09, false);
        g.setGlobalAlpha(alpha);
        g.setFill(COLOR_PURE_WHITE);
        g.fillPolygon(slashPolyX, slashPolyY, coreN);

        // 偏移副弧形成高速双弧残像
        int n2 = buildSlashCrescent(r * 0.86, 0.66, headRad - 0.06, sweepRad * 0.86, 0.16, false);
        g.save();
        g.translate(-12.0 - 6.0 * t, 0.0);
        g.setGlobalAlpha(alpha * 0.72);
        g.setFill(COLOR_SLASH_INK_SMOKE);
        g.fillPolygon(slashPolyX, slashPolyY, n2);
        g.translate(1.5, 0.0);
        g.setGlobalAlpha(alpha * 0.80);
        g.setFill(COLOR_SLASH_GALE_STREAK);
        g.fillPolygon(slashPolyX, slashPolyY, n2);
        g.restore();

        // 4 条高速水平风刃切线
        for (int s = 0; s < 4; s++) {
            double yOff = (s - 1.5) * (r * 0.24);
            double xStart = r * (0.25 + 0.35 * t) - s * 8.0;
            double len = r * (0.58 - s * 0.06);
            g.setGlobalAlpha(alpha * 0.65);
            g.setStroke(COLOR_SLASH_INK_SMOKE);
            g.setLineWidth(s == 0 ? 4.4 : 3.4);
            g.strokeLine(xStart, yOff, xStart - len, yOff);
            g.setGlobalAlpha(alpha * (0.86 - s * 0.12));
            g.setStroke(COLOR_SLASH_GALE_STREAK);
            g.setLineWidth(s == 0 ? 2.2 : 1.5);
            g.strokeLine(xStart, yOff, xStart - len, yOff);
        }
    }

    private void renderDamagePopups(GraphicsContext g) {
        g.setTextAlign(TextAlignment.CENTER);
        for (int i = 0; i < activePopups.size(); i++) {
            DamagePopup p = activePopups.get(i);
            double t = clamp01(p.age / p.life);
            double alpha = (t < 0.65) ? 1.0 : clamp01((1.0 - t) / 0.35);

            double scale;
            if (p.crit) {
                scale = (t < 0.16) ? 1.60 - 0.35 * (t / 0.16) : 1.25 - 0.20 * ((t - 0.16) / 0.84);
            } else {
                scale = (t < 0.14) ? 1.18 - 0.18 * (t / 0.14) : 1.0;
            }

            g.save();
            g.translate(p.x, p.y);
            g.scale(scale, scale);
            g.setGlobalAlpha(alpha);
            g.setFont(p.crit ? FONT_POPUP_CRIT : FONT_POPUP_NORMAL);
            g.setStroke(COLOR_TEXT_STROKE);
            g.setLineWidth(p.crit ? 4.2 : 3.2);
            g.strokeText(p.text, 0.0, 0.0);
            g.setFill(p.color);
            g.fillText(p.text, 0.0, 0.0);

            g.restore();
        }
    }

    private void renderBreakStamps(GraphicsContext g) {
        g.setTextAlign(TextAlignment.CENTER);
        for (int i = 0; i < activeStamps.size(); i++) {
            BreakStamp s = activeStamps.get(i);
            double t = clamp01(s.age / s.life);
            double alpha = (t < 0.68) ? 1.0 : clamp01((1.0 - t) / 0.32);
            double slamT = clamp01(t / 0.14);
            double scale = 2.10 - 1.10 * easeOutCubic(slamT);
            double microJitter = (t < 0.28) ? Math.sin(s.age * 160.0) * 2.0 : 0.0;

            Color accent = s.element != null
                    ? colorForElement(s.element)
                    : (s.cyanAccent ? COLOR_CYAN_ACCENT : COLOR_PURIFY_AMBER);

            g.save();
            g.translate(s.x + microJitter, s.y);
            g.rotate(-16.0);
            g.scale(scale, scale);
            g.setGlobalAlpha(alpha);

            // 无边纯色填充印章：不加外框/描边，仅保留深墨投影与元素色字面
            g.setFont(FONT_BREAK_STAMP);
            g.setFill(Color.rgb(0, 0, 0, 0.55));
            g.fillText("破！", 4.0, 15.0);
            g.setFill(accent);
            g.fillText("破！", 1.0, 12.0);

            g.restore();
        }
    }

    // ==================== 10. 诊断 Getter 与工具方法 ====================

    /** 当前活跃伤害飘字数量。 */
    public int getActivePopupCount() {
        return activePopups.size();
    }

    /** 当前活跃「破！」印章数量。 */
    public int getActiveStampCount() {
        return activeStamps.size();
    }

    /** 当前活跃冲击波环数量。 */
    public int getActiveShockwaveCount() {
        return activeShockwaves.size();
    }

    /** 当前活跃弯月刀光数量。 */
    public int getActiveSlashCount() {
        return activeSlashes.size();
    }

    /** 当前活跃冲刺残影数量。 */
    public int getActiveAfterimageCount() {
        return activeAfterimages.size();
    }

    /** 当前活跃四元素法术几何特效数量。 */
    public int getActiveSpellVfxCount() {
        return activeSpellVfx.size();
    }

    /** 当前活跃受击火星粒子数量。 */
    public int getActiveHitSparkCount() {
        return activeHitSparks.size();
    }

    /** 当前活跃十字斩击星芒数量。 */
    public int getActiveHitCrossFlashCount() {
        return activeCrossFlashes.size();
    }

    /** 当前活跃双层共鸣贝塞尔光弧数量。 */
    public int getActiveResonanceBeamCount() {
        return activeBeams.size();
    }

    /** 当前活跃信标自动炮结晶能量射线数量。 */
    public int getActiveTurretLaserCount() {
        return activeTurretLasers.size();
    }

    /** 返回受击火星粒子对象池。 */
    public ObjectPool<HitSpark> getHitSparkPool() {
        return sparkPool;
    }

    /** 返回十字斩击星芒对象池。 */
    public ObjectPool<HitCrossFlash> getHitCrossFlashPool() {
        return crossFlashPool;
    }

    /** 返回四元素法术特效对象池（供 F3 / 单测读取复用率）。 */
    public ObjectPool<ElementalSpellVfx> getSpellVfxPool() {
        return spellVfxPool;
    }

    /** 返回全部打击感对象池的累计复用次数总和。 */
    public long getTotalPoolReusedCount() {
        return squashPool.getReusedCount()
                + popupPool.getReusedCount()
                + stampPool.getReusedCount()
                + shockwavePool.getReusedCount()
                + dustOrbPool.getReusedCount()
                + slashPool.getReusedCount()
                + afterimagePool.getReusedCount()
                + spellVfxPool.getReusedCount()
                + sparkPool.getReusedCount()
                + crossFlashPool.getReusedCount()
                + beamPool.getReusedCount();
    }

    /** 清空全部活跃特效并将实体归还各自对象池，同时复位顿帧、震屏、连击与挤压状态。 */
    public void clear() {
        hitstopRemaining = 0.0;
        trauma = 0.0;
        shakeOffsetX = 0.0;
        shakeOffsetY = 0.0;
        blueDustHudScale = 1.0;
        comboCount = 0;
        comboRemaining = 0.0;
        maxComboAchieved = 0;
        comboPopScale = 1.0;
        level3BannerRemaining = 0.0;
        level3BannerElapsed = 0.0;
        level3BannerTitle = "";
        playerHurtFlashRemaining = 0.0;
        playerHitWhiteRemaining = 0.0;
        ultimateThemeActive = false;
        ultimateThemeElapsed = 0.0;
        lastHoveredHandSlot = -1;
        for (int i = 0; i < HAND_SLOT_COUNT; i++) {
            handSlotLift[i] = 0.0;
            handSlotScale[i] = 1.0;
            handSlotSheenProgress[i] = 1.0;
            handSlotMergePop[i] = 1.0;
        }

        for (SquashState s : enemySquashes.values()) {
            squashPool.release(s);
        }
        enemySquashes.clear();

        releaseAll(activePopups, popupPool);
        releaseAll(activeStamps, stampPool);
        releaseAll(activeShockwaves, shockwavePool);
        releaseAll(activeDustOrbs, dustOrbPool);
        releaseAll(activeSlashes, slashPool);
        releaseAll(activeAfterimages, afterimagePool);
        releaseAll(activeSpellVfx, spellVfxPool);
        releaseAll(activeHitSparks, sparkPool);
        releaseAll(activeCrossFlashes, crossFlashPool);
        releaseAll(activeBeams, beamPool);
        releaseAll(activeTurretLasers, turretLaserPool);
        releaseAll(activeMergeBursts, mergeBurstPool);
        if (vfxFlipbookEngine != null) {
            vfxFlipbookEngine.clear();
        }
    }

    private static <T> void releaseAll(List<T> list, ObjectPool<T> pool) {
        for (int i = list.size() - 1; i >= 0; i--) {
            pool.release(list.remove(i));
        }
    }

    /** 返回蓝尘飞球对象池（供 F3 / 单测读取复用率）。 */
    public ObjectPool<DustOrb> getDustOrbPool() {
        return dustOrbPool;
    }

    /** 返回伤害飘字对象池（供 F3 / 单测读取复用率）。 */
    public ObjectPool<DamagePopup> getPopupPool() {
        return popupPool;
    }

    private static <T> void swapRemove(List<T> list, int index, ObjectPool<T> pool) {
        int last = list.size() - 1;
        T removed = list.get(index);
        if (index != last) {
            list.set(index, list.get(last));
        }
        list.remove(last);
        pool.release(removed);
    }

    private static Color colorForElement(Element element) {
        if (element == null) {
            return COLOR_DEFAULT_STEEL;
        }
        return switch (element) {
            case PURIFY_HEAT -> COLOR_PURIFY_AMBER;
            case SPORE_SLOW -> COLOR_CYAN_ACCENT;
            case SONIC_STUN -> COLOR_SONIC_SKY;
            case GALE_KNOCKBACK -> COLOR_GALE_GOLD;
        };
    }

    private static Color fillColorForElement(Element element) {
        if (element == null) {
            return COLOR_AIM_FILL_SPORE;
        }
        return switch (element) {
            case PURIFY_HEAT -> COLOR_AIM_FILL_PURIFY;
            case SPORE_SLOW -> COLOR_AIM_FILL_SPORE;
            case SONIC_STUN -> COLOR_AIM_FILL_SONIC;
            case GALE_KNOCKBACK -> COLOR_AIM_FILL_GALE;
        };
    }

    private static double easeOutCubic(double t) {
        double inv = 1.0 - clamp01(t);
        return 1.0 - inv * inv * inv;
    }

    private static double clamp01(double value) {
        if (value <= 0.0) {
            return 0.0;
        }
        if (value >= 1.0) {
            return 1.0;
        }
        return value;
    }

    // ==================== 池化特效实体定义 ====================

    private static final class SquashState {
        double scaleX = 1.0;
        double scaleY = 1.0;
        double flashRemaining = 0.0;

        void reset() {
            scaleX = 1.0;
            scaleY = 1.0;
            flashRemaining = 0.0;
        }
    }

    /** 池化抛物线伤害飘字实体。 */
    public static final class DamagePopup {
        double x;
        double y;
        double vx;
        double vy;
        String text = "";
        Color color = COLOR_PURE_WHITE;
        boolean crit;
        double age;
        double life = POPUP_LIFE_NORMAL;

        void reset() {
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            text = "";
            color = COLOR_PURE_WHITE;
            crit = false;
            age = 0.0;
            life = POPUP_LIFE_NORMAL;
        }
    }

    private static final class BreakStamp {
        double x;
        double y;
        boolean cyanAccent = true;
        Element element;
        double age;
        double life = STAMP_LIFE;

        void reset() {
            x = 0.0;
            y = 0.0;
            cyanAccent = true;
            element = null;
            age = 0.0;
            life = STAMP_LIFE;
        }
    }

    private static final class Shockwave {
        double x;
        double y;
        double maxRadius = 64.0;
        Color color = COLOR_CYAN_ACCENT;
        double age;
        double life = 0.36;

        void reset() {
            x = 0.0;
            y = 0.0;
            maxRadius = 64.0;
            color = COLOR_CYAN_ACCENT;
            age = 0.0;
            life = 0.36;
        }
    }

    /** 池化死亡磁吸二次贝塞尔蓝尘飞球实体。 */
    public static final class DustOrb {
        double startX;
        double startY;
        double x;
        double y;
        double prevX;
        double prevY;
        double scatterVx;
        double scatterVy;
        double homingStartX;
        double homingStartY;
        double ctrlX;
        double ctrlY;
        boolean homingInitialized;
        double age;
        double life = DUST_TOTAL_DURATION;
        double radius = 6.0;

        void reset() {
            startX = 0.0;
            startY = 0.0;
            x = 0.0;
            y = 0.0;
            prevX = 0.0;
            prevY = 0.0;
            scatterVx = 0.0;
            scatterVy = 0.0;
            homingStartX = 0.0;
            homingStartY = 0.0;
            ctrlX = 0.0;
            ctrlY = 0.0;
            homingInitialized = false;
            age = 0.0;
            life = DUST_TOTAL_DURATION;
            radius = 6.0;
        }
    }

    private static final class MeleeSlash {
        double x;
        double y;
        int facing = 1;
        int comboStep = 1;
        Element enchant;
        Color color = COLOR_DEFAULT_STEEL;
        double radius = 64.0;
        double age;
        double life = 0.18;

        void reset() {
            x = 0.0;
            y = 0.0;
            facing = 1;
            comboStep = 1;
            enchant = null;
            color = COLOR_DEFAULT_STEEL;
            radius = 64.0;
            age = 0.0;
            life = 0.18;
        }
    }

    private static final class DashAfterimage {
        double x;
        double y;
        int facing = 1;
        double age;
        double life = AFTERIMAGE_LIFE;

        void reset() {
            x = 0.0;
            y = 0.0;
            facing = 1;
            age = 0.0;
            life = AFTERIMAGE_LIFE;
        }
    }

    /** 池化四元素战术法术标志性特效实体（支持纯序列帧伴随点缀模式与无图回退模式）。 */
    public static final class ElementalSpellVfx {
        double x;
        double y;
        double radius = 96.0;
        Element element = Element.PURIFY_HEAT;
        boolean flipbookAccentOnly;
        double age;
        double life = 0.62;
        double seed;

        void reset() {
            x = 0.0;
            y = 0.0;
            radius = 96.0;
            element = Element.PURIFY_HEAT;
            flipbookAccentOnly = false;
            age = 0.0;
            life = 0.62;
            seed = 0.0;
        }
    }

    /** 池化高速受击火星粒子实体。 */
    public static final class HitSpark {
        double x;
        double y;
        double vx;
        double vy;
        Color color = COLOR_CRIT_GOLD;
        double age;
        double life = 0.22;
        double width = 2.4;

        void reset() {
            x = 0.0;
            y = 0.0;
            vx = 0.0;
            vy = 0.0;
            color = COLOR_CRIT_GOLD;
            age = 0.0;
            life = 0.22;
            width = 2.4;
        }
    }

    /** 池化交叉十字斩击星芒实体。 */
    public static final class HitCrossFlash {
        double x;
        double y;
        double size = 48.0;
        Color color = COLOR_CRIT_GOLD;
        boolean crit;
        double angleDeg;
        double age;
        double life = 0.16;

        void reset() {
            x = 0.0;
            y = 0.0;
            size = 48.0;
            color = COLOR_CRIT_GOLD;
            crit = false;
            angleDeg = 0.0;
            age = 0.0;
            life = 0.16;
        }
    }

    /** 池化双层共鸣贝塞尔连接光弧实体（0.35s 快速衰减）。 */
    public static final class ResonanceBeam {
        double x1;
        double y1;
        double ctrlX;
        double ctrlY;
        double x2;
        double y2;
        Color color = COLOR_CYAN_ACCENT;
        double age;
        double life = 0.35;

        void reset() {
            x1 = 0.0;
            y1 = 0.0;
            ctrlX = 0.0;
            ctrlY = 0.0;
            x2 = 0.0;
            y2 = 0.0;
            color = COLOR_CYAN_ACCENT;
            age = 0.0;
            life = 0.35;
        }
    }

    /** 池化信标自动炮可见结晶能量射线实体（0.16s）。 */
    private static final class BeaconLaserBeam {
        double x1;
        double y1;
        double x2;
        double y2;
        Color color = COLOR_CYAN_ACCENT;
        double age;
        double life = 0.16;

        void reset() {
            x1 = 0.0;
            y1 = 0.0;
            x2 = 0.0;
            y2 = 0.0;
            color = COLOR_CYAN_ACCENT;
            age = 0.0;
            life = 0.16;
        }
    }

    /** 池化手牌合成炼金星环爆花实体（0.44s）。 */
    private static final class HandMergeBurst {
        double x;
        double y;
        double age;
        double life = 0.44;

        void reset() {
            x = 0.0;
            y = 0.0;
            age = 0.0;
            life = 0.44;
        }
    }
}
