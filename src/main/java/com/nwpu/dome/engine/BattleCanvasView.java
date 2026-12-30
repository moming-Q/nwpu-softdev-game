package com.nwpu.dome.engine;

import com.nwpu.dome.api.*;
import com.nwpu.dome.combat.CombatArenaSystem;
import com.nwpu.dome.combat.LowerPlayerController;
import com.nwpu.dome.combat.TacticalAugmentSystem;
import com.nwpu.dome.replay.ReplayCommandSource;
import com.nwpu.dome.strategy.CardEffectDispatcher;
import com.nwpu.dome.strategy.UpperStrategySystem;
import com.nwpu.dome.ui.UiKit;
import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * 逻辑分辨率固定 1280×720、整体等比缩放适配高分屏与教室投影仪的战斗主画布（M1 核心视图）。
 *
 * <p><b>职责：</b>
 * <ul>
 *     <li>通过 JavaFX {@link AnimationTimer} 驱动 {@link BattleSession} 固定 60Hz 主循环与压测器 {@link StressBenchmarkRunner}；</li>
 *     <li>严格按 8 层顺序合批绘制：静态阵地背景 → 贴图/剪影实体 → 子系统叠加层 → 左右战术操作栏/拖牌预览/3级分支弹窗 → 压测实体 → 灰纹40/80/100边缘警示/慢放边框/顶栏/回放条/Toast → F3 监控面板 → 静态剧情框；</li>
 *     <li>全面接通鼠标交互：点击抽卡、抑制剂、共鸣大招、Boss 固定 12s 冷却声波打断、左键拖牌放牌/同名合成（自动触发 0.2x 慢放）、点击 3 级二选一分支卡片与点击关闭静态剧情框。</li>
 * </ul>
 * </p>
 *
 * <p><b>性能铁律：</b>严禁在每帧调用 {@code GraphicsContext.setEffect(...)}；所有 {@link Color}、{@link Font} 均预缓存为静态常量。
 * 同时拆解记录 {@code logicMs} 与 {@code renderMs}，便于在 F3 面板与答辩演示中定位瓶颈。</p>
 */
public final class BattleCanvasView extends Pane {

    public static final double LOGICAL_WIDTH = 1280.0;
    public static final double LOGICAL_HEIGHT = 720.0;

    /** 三关前哨平台逐关像素锚点（信标底座 X/Y 与 07 靴底 X/Y，纯视觉零碰撞改动）。 */
    public record PlatformAnchor(double beaconX, double beaconY, double captainX, double captainY) {
    }

    /** 逐关对齐：376px 巨塔统一左移至 x=132、塔基踩死 GROUND_Y=518（塔尖高于全部三关 07 头顶）；
     *  07 严格站在各关背景上移后的开阔高台踏板平面上（再上移 14px，鞋底绝不陷板）。 */
    public static PlatformAnchor resolvePlatformAnchor(int levelId) {
        return switch (levelId) {
            case 1 -> new PlatformAnchor(132.0, 518.0, 248.0, 292.0);
            case 2 -> new PlatformAnchor(132.0, 518.0, 262.0, 280.0);
            case 3 -> new PlatformAnchor(132.0, 518.0, 276.0, 306.0);
            default -> new PlatformAnchor(132.0, 518.0, 248.0, 292.0);
        };
    }

    /** 无尽模式下随波次循环轮换三关背景（1→2→3→1…），剧情关固定使用自身关卡号。 */
    public static int resolveVisualLevelId(int baseLevelId, boolean endlessMode, int currentWave) {
        if (!endlessMode) {
            return baseLevelId;
        }
        return ((Math.max(1, currentWave) - 1) % 3) + 1;
    }

    /** 兼容旧版调用：返回该关 07 靴底基准 Y（等于 {@link #resolvePlatformAnchor(int)} 的 {@code captainY}）。 */
    public static double resolvePlatformFootY(int levelId) {
        return resolvePlatformAnchor(levelId).captainY();
    }

    // ===== 严格复用 TacticalHudRenderer 公共命中区常量（零双端漂移） =====
    private static final int MAX_HAND_SLOTS = TacticalHudRenderer.MAX_HAND_SLOTS;
    private static final double CARD_START_X = TacticalHudRenderer.CARD_START_X;
    private static final double CARD_Y = TacticalHudRenderer.CARD_Y;
    private static final double CARD_WIDTH = TacticalHudRenderer.CARD_WIDTH;
    private static final double CARD_HEIGHT = TacticalHudRenderer.CARD_HEIGHT;
    private static final double CARD_GAP = TacticalHudRenderer.CARD_GAP;
    private static final double BATTLEFIELD_DROP_MAX_Y = 552.0;

    // 3 级二选一分支可点击弹窗坐标（与 TacticalHudRenderer 100% 同步）
    private static final double BRANCH_OPT0_X = TacticalHudRenderer.BRANCH_OPT0_X;
    private static final double BRANCH_OPT1_X = TacticalHudRenderer.BRANCH_OPT1_X;
    private static final double BRANCH_OPT_Y = TacticalHudRenderer.BRANCH_OPT_Y;
    private static final double BRANCH_OPT_W = TacticalHudRenderer.BRANCH_OPT_W;
    private static final double BRANCH_OPT_H = TacticalHudRenderer.BRANCH_OPT_H;

    // 左下战术操作栏按钮坐标（与 TacticalHudRenderer 100% 同步）
    private static final double DRAW_BTN_X = TacticalHudRenderer.DRAW_BTN_X;
    private static final double DRAW_BTN_Y = TacticalHudRenderer.DRAW_BTN_Y;
    private static final double DRAW_BTN_W = TacticalHudRenderer.DRAW_BTN_W;
    private static final double DRAW_BTN_H = TacticalHudRenderer.DRAW_BTN_H;

    private static final double SUPP_BTN_X = TacticalHudRenderer.SUPP_BTN_X;
    private static final double SUPP_BTN_Y = TacticalHudRenderer.SUPP_BTN_Y;
    private static final double SUPP_BTN_W = TacticalHudRenderer.SUPP_BTN_W;
    private static final double SUPP_BTN_H = TacticalHudRenderer.SUPP_BTN_H;

    private static final double ULT_BTN_X = TacticalHudRenderer.ULT_BTN_X;
    private static final double ULT_BTN_Y = TacticalHudRenderer.ULT_BTN_Y;
    private static final double ULT_BTN_W = TacticalHudRenderer.ULT_BTN_W;
    private static final double ULT_BTN_H = TacticalHudRenderer.ULT_BTN_H;

    // 右下 Boss 固定声波按钮坐标
    private static final double SONIC_BTN_X = TacticalHudRenderer.SONIC_BTN_X;
    private static final double SONIC_BTN_Y = TacticalHudRenderer.SONIC_BTN_Y;
    private static final double SONIC_BTN_W = TacticalHudRenderer.SONIC_BTN_W;
    private static final double SONIC_BTN_H = TacticalHudRenderer.SONIC_BTN_H;

    // 预缓存全部颜色与字体常量（零每帧分配）
    private static final Color PANEL_BG = Color.rgb(12, 20, 28, 0.90);
    private static final Color PANEL_BG_HOVER = Color.rgb(24, 38, 52, 0.95);
    private static final Color MODAL_BG = Color.rgb(9, 16, 22, 0.97);
    private static final Color TEXT_MAIN = Color.web("#EDF2F4");
    private static final Color TEXT_MUTED = Color.web("#9BB0C1");
    private static final Color ACCENT_PURIFY = Color.web("#f2a65a");
    private static final Color ACCENT_SYMBIOSIS = Color.web("#5eead4");
    private static final Color ACCENT_HP = Color.web("#2ee59d");
    private static final Color ACCENT_DANGER = Color.web("#ef6461");
    private static final Color ACCENT_GOLD = Color.web("#ffd166");
    private static final Color ACCENT_SONIC = Color.web("#7DD3FC");
    private static final Color AIM_RING_FILL = Color.rgb(94, 234, 212, 0.16);
    private static final Color AIM_RING_STROKE = Color.rgb(94, 234, 212, 0.85);
    private static final Color MERGE_OK_FILL = Color.rgb(255, 209, 102, 0.24);
    private static final Color MERGE_BAD_FILL = Color.rgb(239, 100, 97, 0.22);
    private static final Color TOAST_BG = Color.rgb(12, 20, 28, 0.88);
    private static final Color REPLAY_BAR_BG = Color.rgb(12, 20, 28, 0.82);
    private static final Color WARN_TEAL_BORDER = Color.rgb(94, 234, 212, 0.42);
    private static final Color WARN_AMBER_BORDER = Color.rgb(245, 158, 11, 0.72);
    private static final Color WARN_RED_BORDER = Color.rgb(239, 68, 68, 0.88);
    private static final Color WARN_RED_FILL = Color.rgb(127, 29, 29, 0.26);

    private static final Font FONT_HUD_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);
    private static final Font FONT_HUD_BODY = Font.font("Microsoft YaHei UI", 13);
    private static final Font FONT_HUD_SMALL = Font.font("Microsoft YaHei UI", 11);
    private static final Font FONT_BTN_TITLE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 14);

    private final Canvas canvas = new Canvas(LOGICAL_WIDTH, LOGICAL_HEIGHT);
    private final PerformanceHud hud = new PerformanceHud();
    private final BattleSession session;
    private final LocalInputCommandSource localInput;
    private final AssetManager assetManager;
    private final StressBenchmarkRunner stressRunner;
    private final ParallaxBackgroundRenderer parallaxRenderer;
    private final SpriteRenderer spriteRenderer;
    private final UpperStrategySystem strategySystem;
    private final FixedSonicSkill fixedSonicSkill;
    private final StoryOverlay storyOverlay;
    private final TacticalGuideOverlay guideOverlay = new TacticalGuideOverlay();
    private final SandboxTargetBridge targetBridge;
    private final CombatArenaSystem combatSystem;
    private final AudioEngine audioEngine;
    private int lastBreakEnemyId = -1;
    private long lastBreakTick = -1L;

    // 波间战地增幅三选一居中竖版弹窗几何常量（3 张 240×340，间距 40px，暗幕 #0E2029 alpha 0.72）
    public static final double AUG_CARD_W = 240.0;
    public static final double AUG_CARD_H = 340.0;
    public static final double AUG_CARD_GAP = 40.0;
    public static final double AUG_START_X = (LOGICAL_WIDTH - (AUG_CARD_W * 3 + AUG_CARD_GAP * 2)) * 0.5;
    public static final double AUG_CARD_Y = 216.0;
    private static final double AUG_HOTKEY_GUARD_SECONDS = 0.50;
    /** 三选一翻牌动画：单卡 0.34s、相邻错峰 0.065s（0.50s 防误触锁内完成翻正）。 */
    private static final double AUG_CARD_FLIP_SECONDS = 0.34;
    private static final double AUG_CARD_FLIP_STAGGER = 0.065;
    /** 底部“换一批”按钮几何（居中，与卡牌底缘留 18px 间距）。 */
    public static final double AUG_REROLL_BTN_W = 196.0;
    public static final double AUG_REROLL_BTN_H = 40.0;
    public static final double AUG_REROLL_BTN_X = (LOGICAL_WIDTH - AUG_REROLL_BTN_W) * 0.5;
    public static final double AUG_REROLL_BTN_Y = 592.0;
    private static final Color AUG_BACKDROP = Color.rgb(14, 32, 41, 0.72);
    private static final Color AUG_CARD_FILL = Color.web("#0E1D25");
    private static final Color AUG_CARD_IDLE_BORDER = Color.web("#75664B");
    private static final Color AUG_INNER_HIGHLIGHT = Color.rgb(232, 227, 213, 0.11);
    private static final Color AUG_VALUE_BG = Color.rgb(94, 234, 212, 0.12);
    private static final javafx.scene.paint.LinearGradient BEACON_LEFT_ALERT_GRAD =
            new javafx.scene.paint.LinearGradient(0, 0, 60.0, 0, false,
                    javafx.scene.paint.CycleMethod.NO_CYCLE,
                    new javafx.scene.paint.Stop(0.0, Color.rgb(229, 50, 75, 0.68)),
                    new javafx.scene.paint.Stop(0.45, Color.rgb(229, 50, 75, 0.28)),
                    new javafx.scene.paint.Stop(1.0, Color.rgb(229, 50, 75, 0.0)));
    private static final Font FONT_AUG_HEADER = Font.font("STSong", FontWeight.BOLD, 24.0);
    private static final Font FONT_AUG_TITLE = Font.font("STSong", FontWeight.BOLD, 19.0);
    private static final Font FONT_AUG_VALUE = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 13.5);
    private static final Font FONT_AUG_DESC = Font.font("Microsoft YaHei UI", 12.0);
    private static final Font FONT_AUG_BENEFIT = Font.font("Microsoft YaHei UI", FontWeight.BOLD, 11.5);
    private static final Font FONT_AUG_KEY = Font.font("Consolas", FontWeight.BOLD, 11.0);

    private static final class DeathCorpseAnim {
        final EnemyView snapshot;
        double age;
        final double duration = 0.34;
        DeathCorpseAnim(EnemyView snapshot) { this.snapshot = snapshot; }
    }

    private static final class FlyingCardAnim {
        final long instanceId;
        final int cardDefId;
        final UpperStrategySystem.CardOrigin origin;
        final double startX;
        final double startY;
        double age;
        final double pauseDuration;
        final double flightDuration;
        final double totalDuration;
        FlyingCardAnim(long instanceId, int cardDefId, UpperStrategySystem.CardOrigin origin,
                       double startX, double startY, double pauseDuration, double flightDuration) {
            this.instanceId = instanceId;
            this.cardDefId = cardDefId;
            this.origin = origin;
            this.startX = startX;
            this.startY = startY;
            this.pauseDuration = pauseDuration;
            this.flightDuration = flightDuration;
            this.totalDuration = pauseDuration + flightDuration;
        }
    }

    private static final class SlotLandPulse {
        final int slotIndex;
        double age;
        final double duration = 0.32;
        SlotLandPulse(int slotIndex) { this.slotIndex = slotIndex; }
    }
    private final P5CutInOverlay cutInOverlay;
    private final ImpactFrameOverlay impactFrameOverlay;
    private final DefeatCinematicOverlay defeatCinematicOverlay;
    private final GameJuiceManager juiceManager;
    private final TacticalHudRenderer tacticalHudRenderer;
    private int lastBossEnemyId = -1;
    private double lastBossX = 880.0;
    private double lastBossY = 478.0;
    private int lastBossPhase = 1;
    /** Boss 蓄力全程局部视觉时间：0.42x 连续慢动作（仅影响 Boss 自身动画，不冻结玩家与弹幕）。 */
    public static final double BOSS_CHARGE_VISUAL_TIME_SCALE = 0.42;
    private double bossChargeVisualTime = 0.0;
    private boolean bossChargeVisualActive = false;

    private final int ashResonanceThreshold;
    private final int ashCriticalThreshold;
    private final double ashOverloadLockSeconds;
    private final int ultimatePointsRequired;
    private final int ultimateDustCost;

    private final boolean recordingMode;
    private boolean playtestMode = false;
    private TutorialStageController tutorialController;
    private Runnable onTutorialSkip;
    private Runnable onTutorialStartLevel1;
    private Runnable onTutorialBackToSelect;
    private BooleanSupplier lowerAutoAssistSupplier = () -> false;
    private AnimationTimer timer;
    private long lastNs = 0L;
    private double elapsedSeconds = 0.0;
    private double lastLogicMs = 0.0;
    private double lastRenderMs = 0.0;
    private double overloadVisualRemaining = 0.0;

    private double lastMouseX = 640.0;
    private double lastMouseY = 480.0;
    private double prevFrameMouseX = 640.0;
    private double smoothedMouseVx = 0.0;
    private boolean leftDraggingCard = false;
    private int draggingSlotIndex = -1;
    private CardView draggingCardView = null;
    private boolean aimCastingCard = false;
    private int aimCastingSlotIndex = -1;
    private CardView aimCastingCardView = null;
    private boolean rightDragging = false;
    private double cachedScale = 1.0;
    private double viewW = LOGICAL_WIDTH;
    private double viewH = LOGICAL_HEIGHT;
    private double worldOffsetX = 0.0;
    private double worldOffsetY = 0.0;
    private double bottomHudOffsetY = 0.0;

    // 高台拓荒者 07 施法动作联动 + 阿锈受击检测 + 手牌合成爆花追踪
    private static final double CAPTAIN_CAST_DURATION = 0.45;
    private double captainCastAnimRemaining = 0.0;
    private Element captainCastElement = Element.SONIC_STUN;
    private int lastLowerHp = -1;
    private int lastKnownUltimatePoints = 0;
    private final int[] prevSlotCardLevels = new int[MAX_HAND_SLOTS];

    // 附魔 < 2.0s 低余量蜂鸣提醒、纯视觉阿锈动作状态切帧与 0.9s 紧凑换波/精英/Boss 横幅状态
    private boolean enchantLowWarnPlayed = false;
    private boolean prevWaveAugmentOpen = false;
    private double augmentInputGuardRemaining = 0.0;
    private double augmentRevealElapsed = 0.0;
    private int lastAugmentHoverIndex = -1;
    private int lastBeaconHp = -1;
    private double beaconRedFlashRemaining = 0.0;
    private double beaconEdgeAlertRemaining = 0.0;
    private double beaconAlertCooldown = 0.0;
    private final java.util.Map<Integer, EnemyView> prevFrameEnemies = new java.util.HashMap<>();
    private final List<DeathCorpseAnim> activeDeathCorpses = new java.util.ArrayList<>();
    private final List<FlyingCardAnim> activeFlyingCards = new java.util.ArrayList<>();
    private final java.util.Set<Long> hiddenInFlightIds = new java.util.HashSet<>();
    private final List<SlotLandPulse> activeLandPulses = new java.util.ArrayList<>();
    private double prevLowerVisualX = Double.NaN;
    private double prevLowerVisualY = Double.NaN;
    private double lowerRunAnimHold = 0.0;
    private double lowerRunPhase = 0.0;
    private int lastBossBlastCount = 0;
    private double bossUltScrimAlpha = 0.0;
    private static final Color BOSS_ULT_SCRIM_COLOR = Color.web("#180408");
    private double lowerAttackAnimRemaining = 0.0;
    private double lowerAttackAnimElapsed = 0.0;
    private double lowerLandingSquashRemaining = 0.0;
    private double lowerAttackPopRemaining = 0.0;
    private double lowerVisualVy = 0.0;
    private boolean lowerJumpRising = true;
    private double smoothedAirTiltDeg = 0.0;
    private double lastRenderDt = 1.0 / 60.0;
    private String activeBannerTitle = "";
    private double activeBannerElapsed = 0.0;
    private static final double BANNER_DURATION_SECONDS = 0.9;

    /**
     * 兼容旧版 2 参构造方法。
     */
    public BattleCanvasView(List<GameSystem> systems, WorldView worldView) {
        this(buildDefaultSession(systems, worldView),
                null,
                new AssetManager(),
                new StressBenchmarkRunner(),
                null,
                null,
                null,
                null);
    }

    /**
     * 兼容既有 4 参构造方法。
     */
    public BattleCanvasView(BattleSession session,
                            LocalInputCommandSource localInput,
                            AssetManager assetManager,
                            StressBenchmarkRunner stressRunner) {
        this(session, localInput, assetManager, stressRunner, null, null, null, null);
    }

    /**
     * 完整 M1 × M2 联调构造方法：注入真实上层策略系统、Boss 固定冷却声波技能、静态剧情框与音频引擎。
     */
    public BattleCanvasView(BattleSession session,
                            LocalInputCommandSource localInput,
                            AssetManager assetManager,
                            StressBenchmarkRunner stressRunner,
                            UpperStrategySystem strategySystem,
                            FixedSonicSkill fixedSonicSkill,
                            StoryOverlay storyOverlay,
                            AudioEngine audioEngine) {
        this.session = session;
        this.localInput = localInput;
        this.assetManager = assetManager != null ? assetManager : new AssetManager();
        this.stressRunner = stressRunner != null ? stressRunner : new StressBenchmarkRunner();
        this.parallaxRenderer = new ParallaxBackgroundRenderer(this.assetManager, session.getVisualRandom());
        this.spriteRenderer = new SpriteRenderer(this.assetManager);
        this.strategySystem = strategySystem;
        this.fixedSonicSkill = fixedSonicSkill;
        this.storyOverlay = storyOverlay;
        this.audioEngine = audioEngine;
        this.targetBridge = findTargetBridge(session.getSystems());
        this.combatSystem = findCombatSystem(session.getSystems());
        if (this.combatSystem != null) {
            this.combatSystem.setAssetManager(this.assetManager);
        }
        this.cutInOverlay = new P5CutInOverlay(this.assetManager);
        this.impactFrameOverlay = new ImpactFrameOverlay(this.assetManager, session.getVisualRandom());
        this.defeatCinematicOverlay = new DefeatCinematicOverlay(this.assetManager);
        ConfigRepository initCfg = session.getConfig();
        boolean impactEnabled = initCfg == null
                || !"false".equalsIgnoreCase(initCfg.getConfigValue("vfx.impact_frame_enabled", "true").trim());
        this.impactFrameOverlay.setEnabled(impactEnabled);
        this.hud.setImpactFrameEnabled(impactEnabled);
        this.juiceManager = new GameJuiceManager(session.getVisualRandom());
        this.juiceManager.setAssetManager(this.assetManager);
        this.juiceManager.setImpactFrameOverlay(this.impactFrameOverlay);
        this.juiceManager.setBreakElementSupplier(this::resolveCurrentBreakElement);
        this.impactFrameOverlay.setCallbacks(buildImpactCallbacks());
        if (this.strategySystem != null) {
            this.juiceManager.setActiveSpellTierSupplier(this.strategySystem::getActiveCastCardLevel);
        }
        if (session.getEventBus() != null) {
            this.juiceManager.bindToEventBus(session.getEventBus());
            if (this.combatSystem != null) {
                bindCombatSystemJuice(session.getEventBus());
            }
            session.getEventBus().subscribe(GameEvent.EnemyKilled.class, e -> {
                if (e != null && e.enemyDefId() == 5 && !session.isReplaying() && impactFrameOverlay.isEnabled()) {
                    PlayerView lv = session.getWorld().lower();
                    double vx = (lv != null && lv.active()) ? lv.x() : Math.max(240.0, e.x() - 220.0);
                    double vy = (lv != null && lv.active()) ? lv.y() : 508.0;
                    impactFrameOverlay.triggerBossExecution(e.x(), e.y(), Math.max(1, lastBossPhase), vx, vy, null);
                }
            });
            session.getEventBus().subscribe(GameEvent.BreakStrikeTriggered.class, e -> {
                if (e == null) {
                    return;
                }
                impactFrameOverlay.setBreakSealElement(resolveCurrentBreakElement());
                if (session.isReplaying() || !impactFrameOverlay.isEnabled()) {
                    return;
                }
                if (lastBossEnemyId > 0 && e.enemyId() == lastBossEnemyId) {
                    impactFrameOverlay.triggerBossBreakFlash(e.x(), e.y(), Math.max(1, lastBossPhase));
                } else {
                    impactFrameOverlay.triggerLocalMicroFlash(e.x(), e.y());
                }
            });
            session.getEventBus().subscribe(GameEvent.AreaEffectRequest.class, e -> {
                BattleWorld w = session.getWorld();
                int visualLevel = resolveVisualLevelId(session.getLevelId(), w.isEndlessMode(), w.currentWave());
                PlatformAnchor anchor = resolvePlatformAnchor(visualLevel);
                boolean fromBeaconCannon = (combatSystem != null && combatSystem.isDispatchingTwinBeaconSplash())
                        || (e.radius() <= 80.0 && e.baseAmount() == 14 && e.statusSeconds() == 0.0
                        && e.faction() == EcologyFaction.NEUTRAL);
                if (fromBeaconCannon) {
                    double tipX = SpriteRenderer.resolveBeaconTipX(anchor.beaconX());
                    double tipY = SpriteRenderer.resolveBeaconTipY(anchor.beaconY());
                    juiceManager.spawnResonanceBeam(tipX, tipY, e.centerX(), e.centerY(),
                            colorForJuiceElement(e.element()));
                    return;
                }
                double palmX = anchor.captainX() + 18.0;
                double palmY = anchor.captainY() - 58.0;
                if (e.radius() >= 1500.0 && Math.abs(e.centerY() - 360.0) < 1.0) {
                    captainCastAnimRemaining = CAPTAIN_CAST_DURATION;
                    captainCastElement = e.element() != null ? e.element() : Element.SONIC_STUN;
                    if (this.audioEngine != null && impactFrameOverlay.isEnabled()) {
                        this.audioEngine.duckBgmForShowcase(AudioEngine.CUTIN_DUCK_SCALE, P5CutInOverlay.TOTAL_DURATION);
                    }
                    int ultAshMark = session.getWorld().ashMark();
                    cutInOverlay.trigger(ultAshMark, () -> {
                        juiceManager.addTrauma(0.85);
                        juiceManager.triggerUltimateThemeVfx(P5CutInOverlay.resolveTheme(ultAshMark));
                        juiceManager.spawnShockwave(LOGICAL_WIDTH * 0.5, LOGICAL_HEIGHT * 0.5, 920.0, ACCENT_SYMBIOSIS);
                        juiceManager.spawnShockwave(LOGICAL_WIDTH * 0.5, LOGICAL_HEIGHT * 0.5, 680.0, ACCENT_GOLD);
                        if (!session.isReplaying() && impactFrameOverlay.isEnabled()) {
                            triggerUltimateImpactFrame(anchor);
                        }
                    });
                    if (this.audioEngine != null) {
                        this.audioEngine.playUltimateCutInSfx();
                    }
                } else {
                    // 高台拓荒者 07 施法动作联动 + 从 07 掌心飞向目标点的元素流光弧
                    captainCastAnimRemaining = CAPTAIN_CAST_DURATION;
                    captainCastElement = e.element() != null ? e.element() : Element.SONIC_STUN;
                    juiceManager.spawnResonanceBeam(palmX, palmY, e.centerX(), e.centerY(),
                            colorForJuiceElement(e.element()));
                }
            });
            session.getEventBus().subscribe(GameEvent.WaveOrBossChanged.class, e -> {
                if (e.title() != null && !e.title().isBlank()) {
                    showCompactBanner(e.title());
                }
                if (e.bossPhaseChanged() && e.bossPhase() >= 2 && !session.isReplaying() && impactFrameOverlay.isEnabled()) {
                    lastBossPhase = e.bossPhase();
                    impactFrameOverlay.triggerBossBreakFlash(lastBossX, lastBossY, e.bossPhase());
                }
            });
            session.getEventBus().subscribe(GameEvent.WeaponEnchanted.class, e -> {
                enchantLowWarnPlayed = false;
                captainCastAnimRemaining = CAPTAIN_CAST_DURATION;
                captainCastElement = e.element() != null ? e.element() : Element.PURIFY_HEAT;
                PlayerView lower = session.getWorld().lower();
                if (lower != null && lower.active()) {
                    PlatformAnchor anchor = resolvePlatformAnchor(session.getLevelId());
                    juiceManager.spawnResonanceBeam(anchor.captainX() + 18.0, anchor.captainY() - 58.0,
                            lower.x(), lower.y() - 12.0, ACCENT_GOLD);
                }
            });
        }

        ConfigRepository cfg = session.getConfig();
        this.ashResonanceThreshold = parseIntCfg(cfg, "ash_mark.resonance_threshold", 40);
        this.ashCriticalThreshold = parseIntCfg(cfg, "ash_mark.critical_threshold", 80);
        this.ashOverloadLockSeconds = parseDoubleCfg(cfg, "ash_mark.overload_lock_seconds", 5.0);
        this.ultimatePointsRequired = Math.max(1, parseIntCfg(cfg, "ultimate.points_required", 5));
        this.ultimateDustCost = Math.max(0, parseIntCfg(cfg, "ultimate.dust_cost", 30));
        this.tacticalHudRenderer = new TacticalHudRenderer(
                this.assetManager,
                this.ashResonanceThreshold,
                this.ashCriticalThreshold,
                this.ultimatePointsRequired,
                this.ultimateDustCost
        );

        this.recordingMode = !session.isReplaying()
                && session.getCommandSource() instanceof com.nwpu.dome.replay.ReplayRecorder;

        // 监听结算事件，自动展示 1-3 通关剧情结语（Boss 处决期间不弹窗遮挡演出）
        if (this.storyOverlay != null && session.getEventBus() != null) {
            session.getEventBus().subscribe(GameEvent.MatchEnded.class, e -> {
                if (e.result() != null && e.result().victory() && !impactFrameOverlay.isBossExecutionActive()) {
                    StoryOverlay.forLevelOutro(session.getLevelId(), e.result().endingBranch())
                            .ifPresent(this.storyOverlay::show);
                }
            });
        }

        canvas.setFocusTraversable(true);
        getChildren().add(canvas);
        setStyle("-fx-background-color: #0e161d;");

        widthProperty().addListener((obs, o, n) -> layoutCanvas());
        heightProperty().addListener((obs, o, n) -> layoutCanvas());
        installMouseHandlers();
    }

    /** 主动抢回主画布键盘焦点，避免焦点漂移至按钮。 */
    public void requestCanvasFocus() {
        canvas.requestFocus();
    }

    /**
     * Windows 中文输入法（微软拼音/搜狗 IME）防吞键统一键码解析：
     * 当 {@code KeyEvent.getCode() == KeyCode.UNDEFINED} 时，从 {@code getText()} 单字符无视大小写
     * （兼容全角字母/数字）安全回退映射到 {@code A..Z}、{@code DIGIT1..DIGIT6} 与 {@code SPACE}。
     */
    public static KeyCode resolveEffectiveKeyCode(KeyEvent event) {
        if (event == null) {
            return KeyCode.UNDEFINED;
        }
        return resolveEffectiveKeyCode(event.getCode(), event.getText());
    }

    /** 纯值版键码回退解析器（无头可单测）：覆盖全部战斗与指南字母键、数字键 1–6 及空格。 */
    public static KeyCode resolveEffectiveKeyCode(KeyCode rawCode, String text) {
        if (rawCode != null && rawCode != KeyCode.UNDEFINED) {
            return rawCode;
        }
        if (text == null || text.isEmpty()) {
            return KeyCode.UNDEFINED;
        }
        if (text.length() == 1 && (text.charAt(0) == ' ' || text.charAt(0) == '\u3000')) {
            return KeyCode.SPACE;
        }
        String trimmed = text.trim();
        if (trimmed.length() != 1) {
            return KeyCode.UNDEFINED;
        }
        char ch = trimmed.charAt(0);
        if (ch >= '\uFF21' && ch <= '\uFF3A') {
            ch = (char) (ch - '\uFF21' + 'A');
        } else if (ch >= '\uFF41' && ch <= '\uFF5A') {
            ch = (char) (ch - '\uFF41' + 'a');
        } else if (ch >= '\uFF10' && ch <= '\uFF19') {
            ch = (char) (ch - '\uFF10' + '0');
        }
        char upper = Character.toUpperCase(ch);
        return switch (upper) {
            case 'A' -> KeyCode.A;
            case 'B' -> KeyCode.B;
            case 'C' -> KeyCode.C;
            case 'D' -> KeyCode.D;
            case 'E' -> KeyCode.E;
            case 'F' -> KeyCode.F;
            case 'G' -> KeyCode.G;
            case 'H' -> KeyCode.H;
            case 'I' -> KeyCode.I;
            case 'J' -> KeyCode.J;
            case 'K' -> KeyCode.K;
            case 'L' -> KeyCode.L;
            case 'M' -> KeyCode.M;
            case 'N' -> KeyCode.N;
            case 'O' -> KeyCode.O;
            case 'P' -> KeyCode.P;
            case 'Q' -> KeyCode.Q;
            case 'R' -> KeyCode.R;
            case 'S' -> KeyCode.S;
            case 'T' -> KeyCode.T;
            case 'U' -> KeyCode.U;
            case 'V' -> KeyCode.V;
            case 'W' -> KeyCode.W;
            case 'X' -> KeyCode.X;
            case 'Y' -> KeyCode.Y;
            case 'Z' -> KeyCode.Z;
            case '1' -> KeyCode.DIGIT1;
            case '2' -> KeyCode.DIGIT2;
            case '3' -> KeyCode.DIGIT3;
            case '4' -> KeyCode.DIGIT4;
            case '5' -> KeyCode.DIGIT5;
            case '6' -> KeyCode.DIGIT6;
            default -> KeyCode.UNDEFINED;
        };
    }

    private void showCompactBanner(String title) {
        if (title == null || title.isBlank()) {
            return;
        }
        this.activeBannerTitle = title;
        this.activeBannerElapsed = 0.0;
    }

    private static SandboxTargetBridge findTargetBridge(List<GameSystem> systems) {
        if (systems == null) {
            return null;
        }
        for (GameSystem system : systems) {
            if (system instanceof SandboxTargetBridge bridge) {
                return bridge;
            }
        }
        return null;
    }

    private static CombatArenaSystem findCombatSystem(List<GameSystem> systems) {
        if (systems == null) {
            return null;
        }
        for (GameSystem system : systems) {
            if (system instanceof CombatArenaSystem arena) {
                return arena;
            }
        }
        return null;
    }

    private void bindCombatSystemJuice(EventBus bus) {
        bus.subscribe(GameEvent.BreakStrikeTriggered.class, e -> {
            lastBreakEnemyId = e.enemyId();
            lastBreakTick = session.getWorld().tick();
        });
        bus.subscribe(GameEvent.DamageRequest.class, e -> {
            EnemyView enemy = findEnemyView(session.getWorld().enemies(), e.targetEnemyId());
            if (enemy == null) {
                return;
            }
            boolean dupBreak = e.targetEnemyId() == lastBreakEnemyId
                    && session.getWorld().tick() == lastBreakTick;
            Color color = colorForJuiceElement(e.element());
            if (!dupBreak && e.baseAmount() > 0) {
                juiceManager.spawnDamagePopup(
                        enemy.x(), enemy.y() - enemy.radius() - 14.0,
                        "-" + e.baseAmount(), color, e.fromMelee() && e.baseAmount() >= 45);
            }
            if (e.fromMelee()) {
                int slashDir = session.getWorld().lower().active()
                        ? session.getWorld().lower().facing()
                        : 1;
                juiceManager.spawnHitSparks(enemy.x(), enemy.y(), slashDir, color, 10);
                if (!dupBreak) {
                    juiceManager.spawnHitCrossFlash(enemy.x(), enemy.y(), 42.0, color, false);
                }
            } else {
                // 信标自动炮 (UpperAutoTurret) 统一从塔尖水晶发射点射出结晶能量射线
                BattleWorld w = session.getWorld();
                PlatformAnchor anchor = resolvePlatformAnchor(
                        resolveVisualLevelId(session.getLevelId(), w.isEndlessMode(), w.currentWave()));
                juiceManager.spawnTurretLaser(
                        SpriteRenderer.resolveBeaconTipX(anchor.beaconX()),
                        SpriteRenderer.resolveBeaconTipY(anchor.beaconY()),
                        enemy.x(), enemy.y(), e.element());
            }
        });
        bus.subscribe(GameEvent.AreaEffectRequest.class, e -> {
            if (e.baseAmount() <= 0) {
                return;
            }
            Color color = colorForJuiceElement(e.element());
            List<EnemyView> enemies = session.getWorld().enemies();
            for (int i = 0; i < enemies.size(); i++) {
                EnemyView enemy = enemies.get(i);
                if (enemy == null || enemy.hp() <= 0) {
                    continue;
                }
                double dx = enemy.x() - e.centerX();
                double dy = enemy.y() - e.centerY();
                double hitR = Math.max(0.0, e.radius()) + enemy.radius();
                if (dx * dx + dy * dy <= hitR * hitR) {
                    juiceManager.triggerEnemySquash(enemy.id());
                    juiceManager.registerComboHit();
                    juiceManager.spawnDamagePopup(
                            enemy.x(), enemy.y() - enemy.radius() - 14.0,
                            "-" + e.baseAmount(), color, false);
                }
            }
        });
    }

    private static EnemyView findEnemyView(List<EnemyView> enemies, int enemyId) {
        if (enemies == null) {
            return null;
        }
        for (int i = 0; i < enemies.size(); i++) {
            EnemyView e = enemies.get(i);
            if (e != null && e.id() == enemyId) {
                return e;
            }
        }
        return null;
    }

    private static Color colorForJuiceElement(Element element) {
        if (element == null) {
            return TEXT_MAIN;
        }
        return switch (element) {
            case PURIFY_HEAT -> ACCENT_PURIFY;
            case SPORE_SLOW -> ACCENT_SYMBIOSIS;
            case SONIC_STUN -> ACCENT_SONIC;
            case GALE_KNOCKBACK -> ACCENT_GOLD;
        };
    }

    private static int parseIntCfg(ConfigRepository config, String key, int def) {
        if (config == null) {
            return def;
        }
        try {
            return Integer.parseInt(config.getConfigValue(key, String.valueOf(def)).trim());
        } catch (Exception ignored) {
            return def;
        }
    }

    private static double parseDoubleCfg(ConfigRepository config, String key, double def) {
        if (config == null) {
            return def;
        }
        try {
            double v = Double.parseDouble(config.getConfigValue(key, String.valueOf(def)).trim());
            return Double.isFinite(v) && v > 0.0 ? v : def;
        } catch (Exception ignored) {
            return def;
        }
    }

    private static BattleSession buildDefaultSession(List<GameSystem> systems, WorldView worldView) {
        ConfigRepository config = new InMemoryConfigRepository();
        EventBus bus = new SimpleEventBus();
        BattleWorld world = new BattleWorld(config, bus, 1, worldView.mode());
        world.bindEnemies(worldView::enemies);
        world.bindLowerPlayer(worldView::lower);
        world.bindHandCards(worldView::handCards);
        world.bindBlueDust(worldView::blueDust);
        world.bindAshMark(worldView::ashMark);
        world.bindUltimatePoints(worldView::ultimatePoints);
        world.bindSuppressorCount(worldView::suppressorCount);
        world.bindBeaconHp(worldView::beaconHp);
        world.bindCurrentWave(worldView::currentWave);
        return new BattleSession(1, 20261222L, worldView.mode(), false,
                config, bus, world, systems, (w, t) -> List.of());
    }

    private void installMouseHandlers() {
        canvas.setOnScroll((ScrollEvent e) -> {
            if (session.isReplaying() || localInput == null || guideOverlay.isVisible()
                    || (storyOverlay != null && storyOverlay.isVisible())) {
                return;
            }
            double delta = e.getDeltaY();
            if (Math.abs(delta) > 0.01) {
                int dir = delta > 0.0 ? -1 : 1;
                localInput.scrollSelectedSlot(session.getWorld().handCards(), dir, System.nanoTime());
                e.consume();
            }
        });

        canvas.setOnMouseMoved(e -> {
            lastMouseX = clamp(e.getX() - worldOffsetX, 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(mapMouseY(e.getY()), 0.0, LOGICAL_HEIGHT);
        });

        canvas.setOnMousePressed(e -> {
            double rawX = e.getX();
            double rawY = e.getY();
            lastMouseX = clamp(rawX - worldOffsetX, 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(mapMouseY(rawY), 0.0, LOGICAL_HEIGHT);

            // Boss 终结处决 0.85s 后才允许鼠标点击跳过，防止收尾连点误触
            if (impactFrameOverlay.isBossExecutionActive()) {
                if (impactFrameOverlay.canUserSkip()) {
                    impactFrameOverlay.skipExecution();
                }
                e.consume();
                return;
            }

            // 最优先：点击任意位置关闭静态剧情框
            if (storyOverlay != null && storyOverlay.isVisible()) {
                storyOverlay.dismiss();
                canvas.requestFocus();
                return;
            }
            // 次优先：战术百科指南浮层开启时，仅响应指南内部页签/关闭点击，关闭后强制交回画布焦点
            if (guideOverlay.isVisible()) {
                if (e.getButton() == MouseButton.PRIMARY) {
                    guideOverlay.handleClick(lastMouseX, lastMouseY);
                    if (!guideOverlay.isVisible()) {
                        canvas.requestFocus();
                    }
                }
                return;
            }
            // 顶栏右上 [H] 指南徽标点击（使用顶栏真实 Y，微扩 4-6px 命中容差）
            double guideBtnX = tacticalHudRenderer.resolveGuideButtonX();
            double topMouseY = rawY;
            if (e.getButton() == MouseButton.PRIMARY
                    && hitRect(lastMouseX, topMouseY,
                    guideBtnX - 4.0, TacticalHudRenderer.GUIDE_BTN_Y - 6.0,
                    TacticalHudRenderer.GUIDE_BTN_W + 8.0, TacticalHudRenderer.GUIDE_BTN_H + 12.0)) {
                if (localInput != null) {
                    localInput.releaseHeldKeys();
                }
                guideOverlay.toggle();
                canvas.requestFocus();
                return;
            }
            // 0-0 互动新手教学：优先处理通关弹框按钮与右上角 [跳过教学] 命中检测
            if (tutorialController != null && e.getButton() == MouseButton.PRIMARY) {
                if (tutorialController.isCompletionModalVisible()) {
                    if (tutorialController.hitTestCompleteStartLevel1(lastMouseX, lastMouseY)) {
                        if (onTutorialStartLevel1 != null) {
                            onTutorialStartLevel1.run();
                        }
                    } else if (tutorialController.hitTestCompleteBackToSelect(lastMouseX, lastMouseY)) {
                        if (onTutorialBackToSelect != null) {
                            onTutorialBackToSelect.run();
                        }
                    }
                    e.consume();
                    return;
                }
                if (tutorialController.hitTestSkipButton(lastMouseX, lastMouseY)) {
                    tutorialController.skip();
                    if (onTutorialSkip != null) {
                        onTutorialSkip.run();
                    }
                    e.consume();
                    return;
                }
            }
            if (session.isReplaying() || localInput == null) {
                return;
            }

            if (e.getButton() == MouseButton.MIDDLE) {
                canvas.requestFocus();
                triggerSmartMerge();
                return;
            }

            if (e.getButton() == MouseButton.PRIMARY) {
                canvas.requestFocus();
                handleLeftPress(lastMouseX, lastMouseY);
            } else if (e.getButton() == MouseButton.SECONDARY) {
                canvas.requestFocus();
                if (leftDraggingCard || aimCastingCard) {
                    // 右键取消正在拖拽或瞄准施法的手牌
                    leftDraggingCard = false;
                    draggingSlotIndex = -1;
                    draggingCardView = null;
                    aimCastingCard = false;
                    aimCastingSlotIndex = -1;
                    aimCastingCardView = null;
                    localInput.endCardDrag(false, false);
                    session.setDragSlowMotion(false);
                } else if (findPendingBranchCard(session.getWorld()) == null && !hasPendingWaveAugment()) {
                    int slot = findHandSlotAt(lastMouseX, lastMouseY);
                    if (slot >= 0) {
                        // 右键点击手牌槽位：免拖速发最近存活敌人
                        if (localInput.enqueueQuickCastToNearest(session.getWorld(), slot)) {
                            if (audioEngine != null) {
                                audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
                            }
                        }
                    } else if (lastMouseY < BATTLEFIELD_DROP_MAX_Y) {
                        // 右键单击战场：零拖拽直接将当前选中牌附魔给阿锈！
                        CardView selected = localInput.resolveSelectedCard(session.getWorld().handCards());
                        PlayerView lower = session.getWorld().lower();
                        if (selected != null) {
                            if (session.isTacticalPaused()) {
                                session.setTacticalPaused(false);
                            }
                            double tx = (lower != null && lower.active()) ? lower.x() : lastMouseX;
                            double ty = (lower != null && lower.active()) ? lower.y() : lastMouseY;
                            localInput.enqueue(new Command.CastCard(selected.slotIndex(), tx, ty, true));
                            if (audioEngine != null) {
                                audioEngine.playSfx(AssetKeys.SFX_CARD_MERGE);
                            }
                        } else {
                            session.getWorld().showToast("手牌为空，按 [Q] 抽卡后再右键附魔", 1.2);
                        }
                    }
                }
            }
        });

        canvas.setOnMouseDragged(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);
            if ((leftDraggingCard || aimCastingCard || rightDragging) && localInput != null) {
                localInput.updateCardDrag(lastMouseX, lastMouseY);
            }
        });

        canvas.setOnMouseReleased(e -> {
            lastMouseX = clamp(e.getX(), 0.0, LOGICAL_WIDTH);
            lastMouseY = clamp(e.getY(), 0.0, LOGICAL_HEIGHT);

            if (e.getButton() == MouseButton.PRIMARY && aimCastingCard) {
                finishAimCastRelease(lastMouseX, lastMouseY);
            } else if (e.getButton() == MouseButton.PRIMARY && leftDraggingCard) {
                finishLeftCardDrag(lastMouseX, lastMouseY);
            } else if (e.getButton() == MouseButton.SECONDARY && rightDragging) {
                rightDragging = false;
                if (localInput != null) {
                    localInput.updateCardDrag(lastMouseX, lastMouseY);
                    boolean enchantLower = isEnchantingLower(lastMouseX, lastMouseY);
                    localInput.endCardDrag(true, enchantLower);
                }
                session.setDragSlowMotion(false);
            }
        });
    }

    private void finishAimCastRelease(double mx, double my) {
        int slot = aimCastingSlotIndex;
        aimCastingCard = false;
        aimCastingSlotIndex = -1;
        aimCastingCardView = null;
        if (localInput == null || slot < 0) {
            return;
        }
        if (my < BATTLEFIELD_DROP_MAX_Y) {
            boolean enchantLower = isEnchantingLower(mx, my);
            localInput.enqueue(new Command.CastCard(slot, mx, my, enchantLower));
            if (audioEngine != null) {
                audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
            }
        }
    }

    private void handleLeftPress(double mx, double my) {
        BattleWorld world = session.getWorld();

        // 0. 若存在波间战地增幅三选一弹窗，优先处理换牌按钮与强化卡点击
        if (hasPendingWaveAugment()) {
            if (hitRect(mx, my, AUG_REROLL_BTN_X, AUG_REROLL_BTN_Y, AUG_REROLL_BTN_W, AUG_REROLL_BTN_H)) {
                rerollWaveAugment();
                return;
            }
            for (int i = 0; i < 3; i++) {
                double ax = AUG_START_X + i * (AUG_CARD_W + AUG_CARD_GAP);
                if (hitRect(mx, my, ax, AUG_CARD_Y, AUG_CARD_W, AUG_CARD_H)) {
                    selectWaveAugment(i);
                    return;
                }
            }
            return;
        }

        // 1. 若存在 3 级二选一分支弹窗，优先处理分支点击
        CardView pending = findPendingBranchCard(world);
        if (pending != null) {
            if (hitRect(mx, my, BRANCH_OPT0_X, BRANCH_OPT_Y, BRANCH_OPT_W, BRANCH_OPT_H)) {
                localInput.enqueue(new Command.SelectBranch(pending.slotIndex(), 0));
                canvas.requestFocus();
            } else if (hitRect(mx, my, BRANCH_OPT1_X, BRANCH_OPT_Y, BRANCH_OPT_W, BRANCH_OPT_H)) {
                localInput.enqueue(new Command.SelectBranch(pending.slotIndex(), 1));
                canvas.requestFocus();
            }
            return;
        }

        // 2. 左下战术按钮：抽卡 / 抑制剂 / 共鸣大招
        if (hitRect(mx, my, DRAW_BTN_X, DRAW_BTN_Y, DRAW_BTN_W, DRAW_BTN_H)) {
            localInput.enqueue(new Command.DrawCard());
            if (audioEngine != null) {
                audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
            }
            return;
        }
        if (hitRect(mx, my, SUPP_BTN_X, SUPP_BTN_Y, SUPP_BTN_W, SUPP_BTN_H)) {
            localInput.enqueue(new Command.UseSuppressor());
            return;
        }
        if (hitRect(mx, my, ULT_BTN_X, ULT_BTN_Y, ULT_BTN_W, ULT_BTN_H)) {
            localInput.enqueue(new Command.CastUltimate());
            return;
        }

        // 3. 右下 Boss 固定 12s 声波打断按钮（仅 1-3 或 Boss 现身解锁后响应点击）
        boolean sonicAvailable = fixedSonicSkill != null && fixedSonicSkill.isAvailableForBattle(session.getLevelId(), world);
        if (sonicAvailable && hitRect(mx, my, SONIC_BTN_X, SONIC_BTN_Y, SONIC_BTN_W, SONIC_BTN_H)) {
            triggerFixedSonicSkill();
            return;
        }

        // 4. 手牌槽位左键选中 + 拖拽兼容（放牌 / 同名合成）
        int slot = findHandSlotAt(mx, my);
        if (slot >= 0) {
            localInput.setSelectedCardSlot(slot);
            CardView card = findCardBySlot(world, slot);
            if (card != null && !card.awaitingBranchChoice()) {
                leftDraggingCard = true;
                draggingSlotIndex = slot;
                draggingCardView = card;
                localInput.beginCardDrag(slot, mx, my);
                if (!session.isTacticalPaused()) {
                    session.setDragSlowMotion(true);
                }
            }
            return;
        }

        // 5. 战场区域左键按住：预览选中牌范围圈，松开直接施放（Tab 暂停下点击自动恢复）
        if (my < BATTLEFIELD_DROP_MAX_Y) {
            CardView selected = localInput.resolveSelectedCard(world.handCards());
            if (selected != null) {
                if (session.isTacticalPaused()) {
                    session.setTacticalPaused(false);
                }
                aimCastingCard = true;
                aimCastingSlotIndex = selected.slotIndex();
                aimCastingCardView = selected;
            } else {
                world.showToast("手牌为空，按 [Q] 抽取战术卡牌", 1.2);
            }
        }
    }

    private void finishLeftCardDrag(double mx, double my) {
        int fromSlot = draggingSlotIndex;
        leftDraggingCard = false;
        draggingSlotIndex = -1;
        draggingCardView = null;
        session.setDragSlowMotion(false);

        if (localInput == null || fromSlot < 0) {
            return;
        }
        int targetSlot = findHandSlotAt(mx, my);
        if (targetSlot >= 0 && targetSlot != fromSlot) {
            // 拖到另一手牌槽 -> 取消施法拖拽，改发合成指令
            localInput.endCardDrag(false, false);
            localInput.enqueue(new Command.MergeCard(fromSlot, targetSlot));
            if (audioEngine != null) {
                audioEngine.playSfx(AssetKeys.SFX_CARD_MERGE);
            }
        } else if (my < BATTLEFIELD_DROP_MAX_Y) {
            localInput.updateCardDrag(mx, my);
            localInput.endCardDrag(true, isEnchantingLower(mx, my));
        } else {
            localInput.endCardDrag(false, false);
        }
    }

    /** 供画布按钮与键盘 [T] 共用的 Boss 固定冷却声波打断触发入口。 */
    public boolean triggerFixedSonicSkill() {
        if (fixedSonicSkill == null || session.isReplaying()) {
            return false;
        }
        BattleWorld world = session.getWorld();
        if (!fixedSonicSkill.isAvailableForBattle(session.getLevelId(), world)) {
            world.showToast("声波打断技能将在 1-3 Boss 关或 Boss 现身后解锁", 1.8);
            return false;
        }
        boolean fired = fixedSonicSkill.trigger(session.getEventBus(), world);
        if (fired && audioEngine != null) {
            audioEngine.playSfx(AssetKeys.SFX_SONIC_INTERRUPT);
        } else if (!fired) {
            world.showToast(String.format(Locale.ROOT, "声波打断冷却中（剩余 %.1fs）",
                    fixedSonicSkill.getCooldownRemaining()), 1.4);
        }
        return fired;
    }

    /**
     * 供键盘 [F] 或鼠标中键调用的一键智能合成入口：
     * 激战中优先且仅合成不弹分支窗的 1→2 级对子；Tab 暂停或波间无敌时允许 2→3 级分支合成。
     */
    public boolean triggerSmartMerge() {
        if (localInput == null || session.isReplaying()) {
            return false;
        }
        BattleWorld world = session.getWorld();
        if (findPendingBranchCard(world) != null) {
            world.showToast("请先完成三级卡牌二选一分支（按 [1]/[2] 或点击）", 1.8);
            return false;
        }
        boolean allowL2To3 = session.isTacticalPaused() || hasPendingWaveAugment() || world.enemies().isEmpty();
        Optional<Command.MergeCard> cmdOpt = localInput.enqueueSmartMerge(world, allowL2To3);
        if (cmdOpt.isPresent()) {
            Command.MergeCard merge = cmdOpt.get();
            CardView card = findCardBySlot(world, merge.fromSlot());
            if (audioEngine != null) {
                audioEngine.playSfx(AssetKeys.SFX_CARD_MERGE);
            }
            if (card != null) {
                world.showToast("智能合成：" + card.name() + " → L" + (card.level() + 1), 1.4);
            } else {
                world.showToast("已触发智能合成", 1.2);
            }
            return true;
        }
        if (!allowL2To3 && LocalInputCommandSource.hasLevel2MergePair(world.handCards())) {
            world.showToast("存在 2→3 级分支合成，按 [Tab] 冻结后按 [F] 触发", 1.8);
        } else {
            world.showToast("暂无可合成的同名同级卡牌", 1.2);
        }
        return false;
    }

    /** 绑定下层阿锈自动走砍辅助 AI 开关状态查询源（供 HUD 提示条实时渲染）。 */
    public void setLowerAutoAssistSupplier(BooleanSupplier supplier) {
        this.lowerAutoAssistSupplier = supplier != null ? supplier : () -> false;
    }

    /** 供顶栏或 [H] 键切换战术百科与操作指南浮层（切换后确保画布焦点稳定）。 */
    public boolean toggleGuideOverlay() {
        boolean visible = guideOverlay.toggle();
        canvas.requestFocus();
        return visible;
    }

    public TacticalGuideOverlay getGuideOverlay() {
        return guideOverlay;
    }

    /** 同步进阶大招门槛至战术 HUD（例如 3 共鸣点 / 20 蓝尘）。 */
    public void syncUltimateRequirements(int pointsRequired, int dustCost) {
        tacticalHudRenderer.setUltimateRequirements(pointsRequired, dustCost);
    }

    /** 触发阿锈主动技能 1：【电弧剑气】（走保留负槽位指令，保障 100% 确定性回放）。 */
    public boolean triggerLowerArcWave(double targetX, double targetY) {
        if (combatSystem == null || session.isReplaying()) {
            return false;
        }
        PlayerView lower = session.getWorld().lower();
        if (lower == null || !lower.active() || lower.downed()) {
            return false;
        }
        double cd = combatSystem.snapshotLowerHudStatus().arcWaveCd();
        if (cd > 0.01) {
            session.getWorld().showToast(String.format(Locale.ROOT, "电弧剑气冷却中（%.1fs）", cd), 1.0);
            return false;
        }
        if (localInput != null) {
            localInput.enqueue(new Command.CastCard(LowerPlayerController.SLOT_RESERVED_ARC_WAVE, targetX, targetY, false));
        } else {
            combatSystem.triggerArcWave(targetX, targetY);
        }
        if (audioEngine != null) {
            audioEngine.playSfx(AssetKeys.SFX_MELEE_SLASH);
        }
        return true;
    }

    /** 左手键盘 [E]/[U]：沿阿锈面朝方向发射电弧剑气（优先微瞄前方空中闪蛾）。 */
    public boolean triggerLowerArcWaveForward() {
        PlayerView lower = session.getWorld().lower();
        if (lower == null || !lower.active() || lower.downed()) {
            return false;
        }
        double tx = lower.x() + lower.facing() * 260.0;
        double ty = lower.y() - 12.0;
        List<EnemyView> enemies = session.getWorld().enemies();
        for (int i = 0; i < enemies.size(); i++) {
            EnemyView e = enemies.get(i);
            if (e != null && e.hp() > 0 && e.airborne() && (e.x() - lower.x()) * lower.facing() > 20.0) {
                tx = e.x();
                ty = e.y();
                break;
            }
        }
        return triggerLowerArcWave(tx, ty);
    }

    /** 触发阿锈主动技能 2：【铁壁弹反】（走保留负槽位指令，保障 100% 确定性回放）。 */
    public boolean triggerLowerParry() {
        if (combatSystem == null || session.isReplaying()) {
            return false;
        }
        PlayerView lower = session.getWorld().lower();
        if (lower == null || !lower.active() || lower.downed()) {
            return false;
        }
        double cd = combatSystem.snapshotLowerHudStatus().parryCd();
        if (cd > 0.01) {
            session.getWorld().showToast(String.format(Locale.ROOT, "铁壁弹反冷却中（%.1fs）", cd), 1.0);
            return false;
        }
        if (localInput != null) {
            localInput.enqueue(new Command.CastCard(LowerPlayerController.SLOT_RESERVED_PARRY, lower.x(), lower.y(), false));
        } else {
            combatSystem.triggerParryGuard();
        }
        session.getWorld().showToast("铁壁弹反架势（115px）！", 0.6);
        return true;
    }

    /** 消耗 35 蓝尘紧急拉起倒地阿锈（[G]）。 */
    public boolean triggerEmergencyRevive() {
        if (combatSystem == null || strategySystem == null || session.isReplaying()) {
            return false;
        }
        if (!session.getWorld().lower().downed()) {
            return false;
        }
        int cost = LowerPlayerController.EMERGENCY_REVIVE_DUST_COST;
        boolean revived = combatSystem.tryEmergencyRevive(() -> strategySystem.spendBlueDust(cost));
        if (revived) {
            session.getWorld().showToast("消耗 " + cost + " 蓝尘紧急拉起阿锈！", 1.8);
            if (audioEngine != null) {
                audioEngine.playSfx(AssetKeys.SFX_CARD_MERGE);
            }
        } else {
            session.getWorld().showToast("蓝尘不足（紧急拉起需要 " + cost + " 蓝尘）", 1.5);
        }
        return revived;
    }

    public boolean hasPendingWaveAugment() {
        return combatSystem != null && combatSystem.hasPendingAugmentChoice();
    }

    /** 弹窗开启后 0.50s 内屏蔽 [1][2][3] 防误触，超时后返回 true。 */
    public boolean isAugmentHotkeyReady() {
        return hasPendingWaveAugment() && augmentInputGuardRemaining <= 1e-6;
    }

    /** 仅供无头测试推进增幅防误触锁倒计时。 */
    public void advanceAugmentGuardForTest(double dt) {
        if (dt > 0.0 && augmentInputGuardRemaining > 0.0) {
            augmentInputGuardRemaining = Math.max(0.0, augmentInputGuardRemaining - dt);
        }
    }

    public boolean selectWaveAugment(int index) {
        if (combatSystem == null || session.isReplaying()) {
            return false;
        }
        List<TacticalAugmentSystem.Augment> pendingOpts = combatSystem.getPendingAugmentOptions();
        if (index < 0 || index >= pendingOpts.size()) {
            return false;
        }
        TacticalAugmentSystem.Augment expected = pendingOpts.get(index);
        if (localInput != null) {
            // 走预留负槽位 -50 记入 ReplayRecorder，并立即冲洗生效
            localInput.enqueue(new Command.CastCard(
                    CombatArenaSystem.SLOT_RESERVED_SELECT_AUGMENT, index, 0.0, false));
            session.flushTacticalPauseCommands();
        }
        TacticalAugmentSystem.Augment chosen = combatSystem.hasPendingAugmentChoice()
                ? combatSystem.selectAugment(index)
                : expected;
        if (chosen == null) {
            return false;
        }
        augmentInputGuardRemaining = 0.0;
        session.setAugmentChoiceSlowMotion(false);
        session.setModalChoicePaused(findPendingBranchCard(session.getWorld()) != null);
        session.getWorld().showToast("获得战地增幅：【" + chosen.title + "】" + chosen.description, 2.4);
        if (audioEngine != null) {
            audioEngine.playUiAugmentPickSfx();
        }
        requestCanvasFocus();
        return true;
    }

    /**
     * 消耗本次三选一唯一一次“换一批”机会：通过预留仲裁槽位进入确定性回放，并重置翻牌动画。
     */
    public boolean rerollWaveAugment() {
        if (combatSystem == null || session.isReplaying() || !combatSystem.canRerollAugment()) {
            return false;
        }
        if (localInput != null) {
            localInput.enqueue(new Command.CastCard(
                    CombatArenaSystem.SLOT_RESERVED_REROLL_AUGMENT, 0, 0.0, false));
            session.flushTacticalPauseCommands();
        }
        if (combatSystem.canRerollAugment()) {
            combatSystem.rerollAugment();
        }
        if (!combatSystem.isAugmentRerollUsed()) {
            return false;
        }
        augmentRevealElapsed = 0.0;
        augmentInputGuardRemaining = AUG_HOTKEY_GUARD_SECONDS;
        if (audioEngine != null) {
            audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
        }
        session.getWorld().showToast("已更换一批战地增幅（每次弹窗仅一次机会）", 1.8);
        requestCanvasFocus();
        return true;
    }

    public boolean canRerollWaveAugment() {
        return combatSystem != null && combatSystem.canRerollAugment();
    }

    /** 获取当前等待选择 3 级分支的手牌槽位（无则返回 -1）。 */
    public int getPendingBranchSlot() {
        CardView pending = findPendingBranchCard(session.getWorld());
        return pending == null ? -1 : pending.slotIndex();
    }

    public StoryOverlay getStoryOverlay() {
        return storyOverlay;
    }

    public FixedSonicSkill getFixedSonicSkill() {
        return fixedSonicSkill;
    }

    private boolean isEnchantingLower(double mx, double my) {
        PlayerView lower = session.getWorld().lower();
        return lower.active() && my >= 455.0 && Math.abs(mx - lower.x()) <= 65.0;
    }

    private static int findHandSlotAt(double mx, double my) {
        if (my < CARD_Y || my > CARD_Y + CARD_HEIGHT) {
            return -1;
        }
        for (int slot = 0; slot < MAX_HAND_SLOTS; slot++) {
            double x = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP);
            if (mx >= x && mx <= x + CARD_WIDTH) {
                return slot;
            }
        }
        return -1;
    }

    private static CardView findCardBySlot(WorldView world, int slot) {
        for (CardView card : world.handCards()) {
            if (card.slotIndex() == slot) {
                return card;
            }
        }
        return null;
    }

    private static CardView findPendingBranchCard(WorldView world) {
        for (CardView card : world.handCards()) {
            if (card.awaitingBranchChoice()) {
                return card;
            }
        }
        return null;
    }

    private double mapMouseY(double rawY) {
        if (bottomHudOffsetY > 0.5 && rawY >= bottomHudOffsetY + 558.0) {
            return rawY - bottomHudOffsetY;
        }
        return rawY - worldOffsetY;
    }

    private void layoutCanvas() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (w >= LOGICAL_WIDTH - 1.0 && h >= LOGICAL_HEIGHT - 1.0) {
            viewW = w;
            viewH = h;
            cachedScale = 1.0;
            worldOffsetX = (w - LOGICAL_WIDTH) * 0.5;
            worldOffsetY = (h - LOGICAL_HEIGHT) * 0.5;
            bottomHudOffsetY = h - LOGICAL_HEIGHT;
            canvas.setWidth(w);
            canvas.setHeight(h);
            canvas.setScaleX(1.0);
            canvas.setScaleY(1.0);
            canvas.setLayoutX(0.0);
            canvas.setLayoutY(0.0);
            return;
        }
        double scale = Math.min(w / LOGICAL_WIDTH, h / LOGICAL_HEIGHT);
        viewW = LOGICAL_WIDTH;
        viewH = LOGICAL_HEIGHT;
        worldOffsetX = 0.0;
        worldOffsetY = 0.0;
        bottomHudOffsetY = 0.0;
        cachedScale = scale;
        canvas.setWidth(LOGICAL_WIDTH);
        canvas.setHeight(LOGICAL_HEIGHT);
        canvas.setScaleX(scale);
        canvas.setScaleY(scale);
        canvas.setLayoutX((w - LOGICAL_WIDTH) / 2.0);
        canvas.setLayoutY((h - LOGICAL_HEIGHT) / 2.0);
    }

    public void start() {
        if (timer != null) {
            return;
        }
        lastNs = 0L;
        timer = new AnimationTimer() {
            @Override
            public void handle(long nowNs) {
                if (lastNs == 0L) {
                    lastNs = nowNs;
                    return;
                }
                double rawDt = (nowNs - lastNs) / 1_000_000_000.0;
                lastNs = nowNs;
                double clampedDt = Math.min(rawDt, 0.25);
                lastRenderDt = Math.max(0.0, Math.min(clampedDt, 0.05));

                boolean overlayBlocking = (storyOverlay != null && storyOverlay.isVisible())
                        || guideOverlay.isVisible();
                long logicStart = System.nanoTime();
                if (audioEngine != null) {
                    audioEngine.updateAudioDucking(clampedDt);
                }
                if (storyOverlay != null) {
                    storyOverlay.update(clampedDt);
                }
                // 战败电影期间冻结世界、只推进失败演出，播放完毕经回调进入结算页
                if (defeatCinematicOverlay.isActive()) {
                    defeatCinematicOverlay.update(clampedDt);
                    lastLogicMs = (System.nanoTime() - logicStart) / 1_000_000.0;
                    long defeatRenderStart = System.nanoTime();
                    renderFrame();
                    lastRenderMs = (System.nanoTime() - defeatRenderStart) / 1_000_000.0;
                    hud.recordFrame(nowNs, lastLogicMs + lastRenderMs);
                    return;
                }
                // 计算平滑鼠标水平速度，驱动拖拽真实塔罗卡 ±12° 物理惯性倾斜
                double instVx = lastRenderDt > 1e-4 ? ((lastMouseX - prevFrameMouseX) / lastRenderDt) : 0.0;
                double vxBlend = 1.0 - Math.exp(-18.0 * lastRenderDt);
                smoothedMouseVx += (instVx - smoothedMouseVx) * vxBlend;
                prevFrameMouseX = lastMouseX;
                if (captainCastAnimRemaining > 0.0) {
                    captainCastAnimRemaining = Math.max(0.0, captainCastAnimRemaining - clampedDt);
                }
                if (!activeBannerTitle.isEmpty()) {
                    activeBannerElapsed += clampedDt;
                    if (activeBannerElapsed >= BANNER_DURATION_SECONDS) {
                        activeBannerTitle = "";
                        activeBannerElapsed = 0.0;
                    }
                }
                if (impactFrameOverlay.isBossExecutionActive()) {
                    // Boss 终结处决：0.20s 强定帧(0.0x) + 1.60s 戏剧性极慢动作(0.15x)，让爆裂火花悬浮拉满张力
                    impactFrameOverlay.update(clampedDt);
                    double slowScale = impactFrameOverlay.getExecutionWorldTimeScale();
                    juiceManager.update(clampedDt * slowScale);
                    parallaxRenderer.update(clampedDt * slowScale, 0.0);
                    lastLogicMs = (System.nanoTime() - logicStart) / 1_000_000.0;
                    long renderStart = System.nanoTime();
                    renderFrame();
                    lastRenderMs = (System.nanoTime() - renderStart) / 1_000_000.0;
                    hud.recordFrame(nowNs, lastLogicMs + lastRenderMs);
                    return;
                }
                if (!overlayBlocking && !session.isReplaying()) {
                    boolean augmentOpen = hasPendingWaveAugment();
                    if (augmentOpen && !prevWaveAugmentOpen) {
                        augmentInputGuardRemaining = AUG_HOTKEY_GUARD_SECONDS;
                        augmentRevealElapsed = 0.0;
                        if (audioEngine != null) {
                            audioEngine.playUiAugmentOpenSfx();
                        }
                    } else if (augmentOpen) {
                        augmentRevealElapsed = Math.min(1.2, augmentRevealElapsed + clampedDt);
                        if (augmentInputGuardRemaining > 0.0) {
                            augmentInputGuardRemaining = Math.max(0.0, augmentInputGuardRemaining - clampedDt);
                        }
                    } else {
                        augmentInputGuardRemaining = 0.0;
                        augmentRevealElapsed = 0.0;
                    }
                    prevWaveAugmentOpen = augmentOpen;
                    if (!augmentOpen) {
                        lastAugmentHoverIndex = -1;
                    }
                    boolean modalChoiceOpen = augmentOpen
                            || findPendingBranchCard(session.getWorld()) != null;
                    session.setModalChoicePaused(modalChoiceOpen);
                    if (modalChoiceOpen) {
                        session.setBranchChoiceSlowMotion(false);
                        session.setAugmentChoiceSlowMotion(false);
                    }
                }
                updatePresentationAnims(clampedDt);
                if (session.isAnyTacticalFreezeActive() && !overlayBlocking && !session.isReplaying()) {
                    session.flushTacticalPauseCommands();
                    detectHandMergeBurst(session.getWorld());
                    if (combatSystem != null) {
                        combatSystem.drainVisualCues(juiceManager, impactFrameOverlay);
                        if (combatSystem.drainParryClangCueCount() > 0 && audioEngine != null) {
                            audioEngine.playParryClangSfx();
                        }
                    }
                    impactFrameOverlay.update(clampedDt);
                    juiceManager.update(clampedDt);
                    juiceManager.updateHandHover(findHandSlotAt(lastMouseX, lastMouseY), clampedDt);
                    if (tutorialController != null) {
                        boolean cinematicActive = cutInOverlay.isActive()
                                || impactFrameOverlay.isFullScreenOverlayActive()
                                || impactFrameOverlay.isBlockingWorldLogic();
                        tutorialController.updateRealtime(clampedDt, session.getWorld(), cinematicActive);
                    }
                } else if (!session.getLoop().isPaused() && !overlayBlocking) {
                    cutInOverlay.update(clampedDt);
                    impactFrameOverlay.update(clampedDt);
                    juiceManager.update(clampedDt);
                    juiceManager.updateHandHover(findHandSlotAt(lastMouseX, lastMouseY), clampedDt);
                    if (tutorialController != null) {
                        boolean cinematicActive = cutInOverlay.isActive()
                                || impactFrameOverlay.isFullScreenOverlayActive()
                                || impactFrameOverlay.isBlockingWorldLogic();
                        tutorialController.updateRealtime(clampedDt, session.getWorld(), cinematicActive);
                    }

                    boolean freezeWorld = cutInOverlay.isWorldFrozen()
                            || juiceManager.isHitstopActive()
                            || impactFrameOverlay.isBlockingWorldLogic();
                    if (!freezeWorld) {
                        double scaledDt = clampedDt * session.getLoop().getTimeScale();
                        elapsedSeconds += scaledDt;
                        parallaxRenderer.update(scaledDt, 0.0);
                        stressRunner.update(scaledDt);
                        if (fixedSonicSkill != null) {
                            fixedSonicSkill.update(scaledDt);
                        }
                        updateAshOverloadWarning(scaledDt);
                        trackLiveBoss(session.getWorld());
                        session.advance(rawDt);
                        trackLiveBoss(session.getWorld());
                        detectHandMergeBurst(session.getWorld());
                        boolean triggeredSlash = false;
                        if (combatSystem != null) {
                            int slashesBefore = juiceManager.getActiveSlashCount();
                            combatSystem.drainVisualCues(juiceManager, impactFrameOverlay);
                            if (combatSystem.drainParryClangCueCount() > 0 && audioEngine != null) {
                                audioEngine.playParryClangSfx();
                            }
                            if (juiceManager.getActiveSlashCount() > slashesBefore) {
                                triggeredSlash = true;
                                boolean isHeavy = combatSystem.getLowerActiveAttackComboStep() == 3
                                        || combatSystem.getLowerActiveAttackType() == LowerPlayerController.AttackType.COMBO_3;
                                if (audioEngine != null) {
                                    if (isHeavy) {
                                        audioEngine.playHeavySlashSfx();
                                    } else {
                                        audioEngine.playSfx(AssetKeys.SFX_MELEE_SLASH);
                                    }
                                }
                            }
                            for (LowerPlayerController.HitImpactCue hitCue : combatSystem.drainLowerHitImpactCues()) {
                                if (hitCue.heavyFinisher()) {
                                    juiceManager.triggerHitstop(0.055);
                                    juiceManager.addTrauma(0.28);
                                    VfxFlipbookEngine fb = juiceManager.getVfxFlipbookEngine();
                                    if (fb != null) {
                                        fb.spawn(VfxFlipbookEngine.VFX_HIT_IMPACT, hitCue.x(), hitCue.y(),
                                                168.0, 20.0, -14.0, javafx.scene.effect.BlendMode.SRC_OVER);
                                    }
                                } else {
                                    juiceManager.triggerHitstop(0.025);
                                }
                            }
                            for (String cue : combatSystem.drainBannerCues()) {
                                showCompactBanner(cue);
                            }
                            int blasts = combatSystem.getBossCompletedBlastCount();
                            if (blasts > lastBossBlastCount) {
                                lastBossBlastCount = blasts;
                                juiceManager.triggerBossUltBeam(lastBossX - 36.0, SpriteRenderer.BOSS_FOOT_Y - 165.0);
                                if (audioEngine != null) {
                                    audioEngine.playBossUltSfx();
                                }
                            }
                        } else if (targetBridge != null) {
                            int slashesBefore = juiceManager.getActiveSlashCount();
                            targetBridge.drainVisualCues(juiceManager, audioEngine);
                            triggeredSlash = juiceManager.getActiveSlashCount() > slashesBefore;
                        }
                        if (triggeredSlash) {
                            lowerAttackAnimRemaining = 0.30;
                            lowerAttackAnimElapsed = 0.0;
                            lowerAttackPopRemaining = 0.09;
                        } else if (lowerAttackAnimRemaining > 0.0) {
                            lowerAttackAnimRemaining = Math.max(0.0, lowerAttackAnimRemaining - scaledDt);
                            lowerAttackAnimElapsed += scaledDt;
                        }
                        if (lowerAttackPopRemaining > 0.0) {
                            lowerAttackPopRemaining = Math.max(0.0, lowerAttackPopRemaining - scaledDt);
                        }
                        if (lowerLandingSquashRemaining > 0.0) {
                            lowerLandingSquashRemaining = Math.max(0.0, lowerLandingSquashRemaining - scaledDt);
                        }
                        PlayerView lowerSnap = session.getWorld().lower();
                        if (lowerSnap != null && lowerSnap.active()) {
                            if (lastLowerHp >= 0 && lowerSnap.hp() < lastLowerHp) {
                                juiceManager.triggerPlayerHurtFeedback();
                            }
                            lastLowerHp = lowerSnap.hp();
                        } else {
                            lastLowerHp = -1;
                        }
                        if (lowerSnap != null && lowerSnap.active() && !lowerSnap.downed()) {
                            double dxMove = Double.isNaN(prevLowerVisualX) ? 0.0 : Math.abs(lowerSnap.x() - prevLowerVisualX);
                            if (dxMove > 0.35) {
                                lowerRunAnimHold = 0.035;
                                lowerRunPhase += Math.max(11.5 * scaledDt, dxMove / 26.0);
                            } else if (lowerRunAnimHold > 0.0) {
                                lowerRunAnimHold = Math.max(0.0, lowerRunAnimHold - scaledDt);
                                if (lowerRunAnimHold <= 0.0) {
                                    lowerRunPhase = 0.0;
                                }
                            } else {
                                lowerRunPhase = 0.0;
                            }
                            if (combatSystem != null) {
                                lowerVisualVy = combatSystem.getLowerVerticalVelocity();
                            } else if (!Double.isNaN(prevLowerVisualY)) {
                                lowerVisualVy = (scaledDt > 1e-4) ? ((lowerSnap.y() - prevLowerVisualY) / scaledDt) : 0.0;
                            } else {
                                lowerVisualVy = 0.0;
                            }
                            if (!Double.isNaN(prevLowerVisualY) && prevLowerVisualY < 504.0 && lowerSnap.y() >= 507.5) {
                                lowerLandingSquashRemaining = 0.13;
                            }
                            if (lowerSnap.y() >= 502.0) {
                                lowerJumpRising = true;
                            } else if (lowerVisualVy < -85.0) {
                                lowerJumpRising = true;
                            } else if (lowerVisualVy >= -45.0) {
                                lowerJumpRising = false;
                            }
                            prevLowerVisualX = lowerSnap.x();
                            prevLowerVisualY = lowerSnap.y();
                        } else {
                            lowerRunAnimHold = 0.0;
                            lowerRunPhase = 0.0;
                            lowerVisualVy = 0.0;
                            lowerJumpRising = true;
                            prevLowerVisualX = Double.NaN;
                            prevLowerVisualY = Double.NaN;
                        }
                        if (lowerSnap != null && lowerSnap.active() && lowerSnap.enchant() != null) {
                            double rem = lowerSnap.enchantRemainingSeconds();
                            if (rem < 2.0 && rem > 0.0 && !enchantLowWarnPlayed) {
                                enchantLowWarnPlayed = true;
                                if (audioEngine != null) {
                                    audioEngine.playSfx(AudioEngine.SFX_ENCHANT_LOW_WARN);
                                }
                            } else if (rem >= 2.2) {
                                enchantLowWarnPlayed = false;
                            }
                        }
                    }
                }
                lastLogicMs = (System.nanoTime() - logicStart) / 1_000_000.0;

                long renderStart = System.nanoTime();
                renderFrame();
                lastRenderMs = (System.nanoTime() - renderStart) / 1_000_000.0;

                hud.recordFrame(nowNs, lastLogicMs + lastRenderMs);
            }
        };
        timer.start();
    }

    private void updateAshOverloadWarning(double dt) {
        int ash = session.getWorld().ashMark();
        if (ash >= 100) {
            if (overloadVisualRemaining <= 0.0) {
                overloadVisualRemaining = ashOverloadLockSeconds;
                session.getWorld().showToast("灰纹暴走过载！请立即用抑制剂 [X] 或白垩牌降温", 3.0);
            }
        } else if (overloadVisualRemaining > 0.0) {
            overloadVisualRemaining = Math.max(0.0, overloadVisualRemaining - dt);
        }
    }

    public void stop() {
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        impactFrameOverlay.cancelAndRestoreAudio();
        if (audioEngine != null) {
            audioEngine.restoreBgmVolume();
        }
        if (rightDragging || leftDraggingCard || aimCastingCard) {
            rightDragging = false;
            leftDraggingCard = false;
            aimCastingCard = false;
            aimCastingSlotIndex = -1;
            aimCastingCardView = null;
            draggingSlotIndex = -1;
            draggingCardView = null;
            session.setDragSlowMotion(false);
        }
        session.setTacticalPaused(false);
        session.setModalChoicePaused(false);
        session.setTacticalSlowMotion(false);
        session.setBranchChoiceSlowMotion(false);
        session.setAugmentChoiceSlowMotion(false);
    }

    public void togglePause() {
        session.toggleUserPaused();
    }

    public void togglePerformanceHud() {
        if (playtestMode) {
            return;
        }
        hud.toggle();
    }

    /** 设置外部试玩模式：隐藏 F3 性能监控按钮与面板，并同步至 HUD 与指南浮层（引擎层不反向依赖 system 包）。 */
    public void setPlaytestMode(boolean playtestMode) {
        this.playtestMode = playtestMode;
        this.tacticalHudRenderer.setPlaytestMode(playtestMode);
        this.guideOverlay.setPlaytestMode(playtestMode);
        if (playtestMode && hud.isVisible()) {
            hud.toggle();
        }
    }

    public boolean isPlaytestMode() {
        return playtestMode;
    }

    /** 挂载 0-0 前哨战术演练控制器（同步切换顶栏标题与实时计时器驱动）。 */
    public void setTutorialController(TutorialStageController controller) {
        this.tutorialController = controller;
        this.tacticalHudRenderer.setTutorialMode(controller != null);
        if (controller != null) {
            controller.setRealtimeDriven(true);
        }
    }

    public TutorialStageController getTutorialController() {
        return tutorialController;
    }

    /** 绑定 0-0 演练跳过及通关结算弹框的两个按钮回调。 */
    public void setTutorialCallbacks(Runnable onSkip, Runnable onStartLevel1, Runnable onBackToSelect) {
        this.onTutorialSkip = onSkip;
        this.onTutorialStartLevel1 = onStartLevel1;
        this.onTutorialBackToSelect = onBackToSelect;
    }

    public TacticalHudRenderer getTacticalHudRenderer() {
        return tacticalHudRenderer;
    }

    public FixedStepLoop getLoop() {
        return session.getLoop();
    }

    public BattleSession getSession() {
        return session;
    }

    public StressBenchmarkRunner getStressRunner() {
        return stressRunner;
    }

    /**
     * 检测手牌是否刚完成一次 1→2 / 2→3 合成（含 [F] 快捷键与拖牌合成），在升级槽位中心触发金色炼金星环爆花。
     */
    private void detectHandMergeBurst(BattleWorld world) {
        if (world == null) {
            return;
        }
        int curUltPts = world.ultimatePoints();
        List<CardView> hand = world.handCards();
        int mergedSlot = -1;
        int[] currentLevels = new int[MAX_HAND_SLOTS];
        for (int i = 0; i < hand.size(); i++) {
            CardView c = hand.get(i);
            int s = c.slotIndex();
            if (s >= 0 && s < MAX_HAND_SLOTS) {
                currentLevels[s] = c.level();
                if (curUltPts > lastKnownUltimatePoints && c.level() > prevSlotCardLevels[s]) {
                    mergedSlot = s;
                }
            }
        }
        if (curUltPts > lastKnownUltimatePoints) {
            if (mergedSlot < 0) {
                for (int i = 0; i < hand.size(); i++) {
                    CardView c = hand.get(i);
                    if (c.level() >= 2 && c.slotIndex() >= 0 && c.slotIndex() < MAX_HAND_SLOTS) {
                        mergedSlot = c.slotIndex();
                        break;
                    }
                }
            }
            if (mergedSlot >= 0) {
                juiceManager.triggerHandMergeBurst(mergedSlot);
            }
        }
        lastKnownUltimatePoints = curUltPts;
        System.arraycopy(currentLevels, 0, prevSlotCardLevels, 0, MAX_HAND_SLOTS);
    }

    /** 根据鼠标水平拖拽速度映射平滑 ±12° 物理惯性倾斜角。 */
    public static double computeDragTiltDeg(double horizontalMouseVelocity) {
        if (!Double.isFinite(horizontalMouseVelocity)) {
            return 0.0;
        }
        return clamp(horizontalMouseVelocity * 0.018, -12.0, 12.0);
    }

    /**
     * 连续平滑的滞空目标倾角映射（{@code clamp(vy * 0.012, -5°, +5°)}），彻底消除旧版 {@code vy = -10} 处 9° 跳变抽搐。
     */
    public static double computeTargetAirTiltDeg(double verticalVelocity) {
        if (!Double.isFinite(verticalVelocity)) {
            return 0.0;
        }
        return Math.max(-5.0, Math.min(5.0, verticalVelocity * 0.012));
    }

    public double getLastMouseX() {
        return lastMouseX;
    }

    public double getLastMouseY() {
        return lastMouseY;
    }

    public double getCachedScale() {
        return cachedScale;
    }

    public P5CutInOverlay getCutInOverlay() {
        return cutInOverlay;
    }

    public ImpactFrameOverlay getImpactFrameOverlay() {
        return impactFrameOverlay;
    }

    public boolean isImpactFrameEnabled() {
        return impactFrameOverlay.isEnabled();
    }

    /** 运行期一键热开关：随时回退至无冲击帧基准表现，零重启。 */
    public void setImpactFrameEnabled(boolean enabled) {
        impactFrameOverlay.setEnabled(enabled);
        hud.setImpactFrameEnabled(enabled);
    }

    public boolean toggleImpactFrameEnabled() {
        boolean next = impactFrameOverlay.toggleEnabled();
        hud.setImpactFrameEnabled(next);
        session.getWorld().showToast(
                next ? "F1 闪黑冲击帧与 Boss 处决演出: 已开启" : "F1 闪黑冲击帧与 Boss 处决演出: 已关闭（回退基准）", 1.8);
        return next;
    }

    public PerformanceHud getPerformanceHud() {
        return hud;
    }

    public GameJuiceManager getJuiceManager() {
        return juiceManager;
    }

    private ImpactFrameOverlay.EffectCallbacks buildImpactCallbacks() {
        return new ImpactFrameOverlay.EffectCallbacks() {
            @Override
            public void onSpawnFlipbook(String vfxKey, double x, double y, double size, double fps, double rotDeg) {
                VfxFlipbookEngine fb = juiceManager.getVfxFlipbookEngine();
                if (fb != null) {
                    fb.spawn(vfxKey, x, y, size, fps, rotDeg, javafx.scene.effect.BlendMode.SRC_OVER);
                }
            }

            @Override
            public void onAddTrauma(double trauma) {
                juiceManager.addTrauma(trauma);
            }

            @Override
            public void onTriggerHitstop(double seconds) {
                juiceManager.triggerHitstop(seconds);
            }

            @Override
            public void onSpawnShockwave(double x, double y, double maxRadius, Color color) {
                juiceManager.spawnShockwave(x, y, maxRadius, color);
            }

            @Override
            public void onSpawnBreakStamp(double x, double y, boolean cyanAccent) {
                juiceManager.spawnBreakStamp(x, y, cyanAccent);
            }

            @Override
            public void onDuckBgm(double targetVolume, double durationSec) {
                if (audioEngine != null) {
                    audioEngine.duckBgm(targetVolume, durationSec);
                }
            }

            @Override
            public void onRestoreBgm() {
                if (audioEngine != null) {
                    audioEngine.restoreBgmVolume();
                }
            }

            @Override
            public void onPlayImpactBoom() {
                if (audioEngine != null) {
                    audioEngine.playImpactBoomSfx();
                }
            }

            @Override
            public void onPlaySwordSheathe() {
                if (audioEngine != null) {
                    audioEngine.playSwordSheatheSfx();
                }
            }

            @Override
            public void onPlayBreakCrack() {
                if (audioEngine != null) {
                    audioEngine.playSfx(AssetKeys.SFX_BREAK_STRIKE);
                }
            }
        };
    }

    private void trackLiveBoss(BattleWorld world) {
        if (world == null) {
            return;
        }
        List<EnemyView> enemies = world.enemies();
        for (int i = 0; i < enemies.size(); i++) {
            EnemyView enemy = enemies.get(i);
            if (enemy != null && enemy.boss() && enemy.hp() > 0) {
                lastBossEnemyId = enemy.id();
                lastBossX = enemy.x();
                lastBossY = enemy.y();
                lastBossPhase = Math.max(1, enemy.bossPhase());
                return;
            }
        }
    }

    private void triggerUltimateImpactFrame(PlatformAnchor anchor) {
        BattleWorld world = session.getWorld();
        List<EnemyView> enemies = world.enemies();
        double tx = 760.0;
        double ty = 468.0;
        for (int i = 0; i < enemies.size(); i++) {
            EnemyView enemy = enemies.get(i);
            if (enemy != null && enemy.hp() > 0) {
                tx = enemy.x();
                ty = enemy.y();
                if (enemy.boss()) {
                    break;
                }
            }
        }
        PlayerView lv = world.lower();
        if (lv != null && lv.active() && !lv.downed()) {
            impactFrameOverlay.triggerDualUltimateResonance(
                    anchor.captainX(), anchor.captainY(),
                    lv.x(), lv.y(), tx, ty, enemies);
        } else {
            impactFrameOverlay.triggerSoloCaptainBeam(
                    anchor.captainX(), anchor.captainY(), tx, ty, enemies);
        }
    }

    /** 触发战败电影：水晶崩解、巨塔坍塌、双角色吐血飞天，播放完毕后由外部回调进入结算。 */
    public void playDefeatCinematic() {
        if (session.isReplaying() || defeatCinematicOverlay.isActive()) {
            return;
        }
        BattleWorld world = session.getWorld();
        PlatformAnchor anchor = resolvePlatformAnchor(
                resolveVisualLevelId(session.getLevelId(), world.isEndlessMode(), world.currentWave()));
        PlayerView lower = world.lower();
        boolean lowerPresent = lower != null && lower.active();
        double lx = lowerPresent ? lower.x() : Math.max(anchor.captainX() + 260.0, 520.0);
        double ly = lowerPresent ? lower.y() : 508.0;
        defeatCinematicOverlay.trigger(anchor.beaconX(), anchor.beaconY(),
                anchor.captainX(), anchor.captainY(), lx, ly);
        if (audioEngine != null) {
            audioEngine.playBgm(AudioEngine.BGM_DEFEAT_ENDING);
            audioEngine.playImpactBoomSfx();
        }
    }

    public DefeatCinematicOverlay getDefeatCinematicOverlay() {
        return defeatCinematicOverlay;
    }

    private void renderFrame() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        BattleWorld world = session.getWorld();

        // 世界层：统一应用冲击帧镜头微推缩放（绕 Boss/目标中心）+ Trauma² 相机震屏偏移
        g.save();
        double camZoom = impactFrameOverlay.getCameraZoom();
        if (Math.abs(camZoom - 1.0) > 0.0005) {
            double fx = impactFrameOverlay.getCameraFocusX();
            double fy = impactFrameOverlay.getCameraFocusY();
            g.translate(fx, fy);
            g.scale(camZoom, camZoom);
            g.translate(-fx, -fy);
        }
        g.translate(juiceManager.getShakeOffsetX(), juiceManager.getShakeOffsetY());

        // Layer 0: 全屏无黑条铺满背景（按关卡抬升真实路面，16:10 / 21:9 零顶部黑条）
        parallaxRenderer.render(g, world, elapsedSeconds, viewW, viewH, worldOffsetY);

        // 世界层平移居中至 (worldOffsetX, worldOffsetY)
        g.save();
        g.translate(worldOffsetX, worldOffsetY);

        // Layer 0.5: 地面环境区域与落点预警圈（必须画在阿锈与敌人之前，避免红圈盖腿！）
        if (combatSystem != null) {
            combatSystem.renderGroundPass(g);
        }

        // Boss 蓄力 / 爆发深猩红压迫暗幕（#180408 alpha 0.30，结束后 0.30s 平滑退幕）
        if (bossUltScrimAlpha > 0.004) {
            g.save();
            g.setGlobalAlpha(bossUltScrimAlpha);
            g.setFill(BOSS_ULT_SCRIM_COLOR);
            g.fillRect(-worldOffsetX, -worldOffsetY, viewW, viewH);
            g.restore();
        }

        // Layer 1: 落地贯通巨塔（376px 塔尖高于 07）+ 高台对齐 07 + 全状态统一身高阿锈 + Boss
        PlatformAnchor anchor = resolvePlatformAnchor(
                resolveVisualLevelId(session.getLevelId(), world.isEndlessMode(), world.currentWave()));
        boolean beaconShieldReady = combatSystem != null && combatSystem.hasBeaconProjectileShield();
        double beaconShieldCd = combatSystem != null ? combatSystem.getBeaconProjectileShieldCooldown() : 0.0;
        spriteRenderer.renderBeaconTower(g, anchor.beaconX(), anchor.beaconY(),
                world.beaconHp(), world.beaconMaxHp(), world.isBeaconInvincible(),
                beaconShieldReady, beaconRedFlashRemaining > 0.0, elapsedSeconds);
        double captainCastProgress = captainCastAnimRemaining > 0.0
                ? clamp(1.0 - captainCastAnimRemaining / CAPTAIN_CAST_DURATION, 0.0, 1.0)
                : 0.0;
        spriteRenderer.renderUpperCaptain(g, anchor.captainX(), anchor.captainY(),
                captainCastProgress, captainCastElement, elapsedSeconds);
        PlayerView lv = world.lower();
        boolean lowerAirborne = lv != null && lv.active() && !lv.downed() && lv.y() < 502.0;
        boolean lowerParrying = combatSystem != null && combatSystem.isLowerParrying();
        double lowerParryElapsed = lowerParrying ? combatSystem.getLowerParryElapsed() : 0.0;
        LowerPlayerController.AttackPhase lowerPhase = combatSystem != null
                ? combatSystem.getLowerAttackPhase()
                : LowerPlayerController.AttackPhase.NONE;
        boolean logicSwinging = lowerPhase != LowerPlayerController.AttackPhase.NONE;
        // 动作优先级：铁壁弹反(3帧) > 攻击连斩(逻辑相位驱动) > 跳跃(2帧) > 疾跑(6帧) > 待机
        SpriteRenderer.VanguardAnimState vanguardAnim = lowerParrying
                ? SpriteRenderer.VanguardAnimState.PARRY
                : ((logicSwinging || lowerAttackAnimRemaining > 0.0)
                ? SpriteRenderer.VanguardAnimState.ATTACK
                : (lowerAirborne
                ? SpriteRenderer.VanguardAnimState.JUMP
                : (lowerRunAnimHold > 0.0 ? SpriteRenderer.VanguardAnimState.RUN : SpriteRenderer.VanguardAnimState.IDLE)));
        double targetTiltDeg = 0.0;
        double lowerScaleX = 1.0;
        double lowerScaleY = 1.0;
        if (lv != null && lv.active() && !lv.downed()) {
            if (lowerAirborne) {
                targetTiltDeg = computeTargetAirTiltDeg(lowerVisualVy);
            } else if (vanguardAnim == SpriteRenderer.VanguardAnimState.ATTACK) {
                targetTiltDeg = lowerAttackPopRemaining > 0.0 ? 5.5 : 1.5;
            }
            // RUN 态取消额外 +4.5° 前倾，交给重切 4 相位锁轴精灵表自然呈现
            if (lowerLandingSquashRemaining > 0.0) {
                double sq = lowerLandingSquashRemaining / 0.13;
                lowerScaleX = 1.0 + 0.14 * sq;
                lowerScaleY = 1.0 - 0.13 * sq;
            } else if (lowerAttackPopRemaining > 0.0) {
                double pk = lowerAttackPopRemaining / 0.09;
                lowerScaleX = 1.0 + 0.08 * pk;
                lowerScaleY = 1.0 - 0.05 * pk;
            }
            smoothedAirTiltDeg += (targetTiltDeg - smoothedAirTiltDeg) * Math.min(1.0, lastRenderDt * 10.0);
        } else {
            smoothedAirTiltDeg = 0.0;
        }
        if (!impactFrameOverlay.isTakingOverVanguard()) {
            double stateElapsed = vanguardAnim == SpriteRenderer.VanguardAnimState.PARRY
                    ? lowerParryElapsed
                    : (logicSwinging ? combatSystem.getLowerAttackStepElapsed() : lowerAttackAnimElapsed);
            double stableJumpVy = lowerAirborne ? (lowerJumpRising ? -100.0 : 0.0) : 0.0;
            boolean lowerDashing = combatSystem != null && combatSystem.isLowerDashing();
            int comboStep = (logicSwinging && combatSystem != null)
                    ? combatSystem.getLowerActiveAttackComboStep() : 0;
            double windup = comboStep == 1 ? LowerPlayerController.COMBO_1_WINDUP
                    : (comboStep == 2 ? LowerPlayerController.COMBO_2_WINDUP
                    : (comboStep == 3 ? LowerPlayerController.COMBO_3_WINDUP : 0.0));
            double active = comboStep == 1 ? LowerPlayerController.COMBO_1_ACTIVE
                    : (comboStep == 2 ? LowerPlayerController.COMBO_2_ACTIVE
                    : (comboStep == 3 ? LowerPlayerController.COMBO_3_ACTIVE : 0.08));
            double recovery = comboStep == 1 ? LowerPlayerController.COMBO_1_RECOVERY
                    : (comboStep == 2 ? LowerPlayerController.COMBO_2_RECOVERY
                    : (comboStep == 3 ? LowerPlayerController.COMBO_3_RECOVERY : 0.18));
            spriteRenderer.renderLowerVanguard(g, lv, vanguardAnim, stateElapsed, lowerRunPhase,
                    stableJumpVy, juiceManager.isPlayerHitWhiteFlashing(), lowerDashing,
                    comboStep, lowerPhase, windup, active, recovery,
                    smoothedAirTiltDeg, lowerScaleX, lowerScaleY, elapsedSeconds);
        }
        // 第 5 项：已阵亡小怪解体变黑淡出层（置于存活怪物下方）
        for (int i = 0; i < activeDeathCorpses.size(); i++) {
            DeathCorpseAnim dc = activeDeathCorpses.get(i);
            spriteRenderer.renderEnemyDeathCorpse(g, dc.snapshot, dc.age, dc.duration);
        }
        // 怪物底层预警红环必须在 renderEnemy 之前绘制，确保红环永远垫在怪物本体背后
        if (combatSystem != null) {
            combatSystem.renderEnemyUnderlayPass(g, world);
        }
        boolean enemyFlash = targetBridge != null && targetBridge.getLastHitFlashRemaining() > 0.0;
        boolean bossCharging = combatSystem != null && combatSystem.isBossCharging();
        double bossChargeProgress = combatSystem != null ? combatSystem.getBossChargeProgress() : 0.0;
        boolean bossAttacking = combatSystem != null && combatSystem.isBossAttackAnimating();
        double bossAttackProgress = combatSystem != null ? combatSystem.getBossAttackAnimProgress() : 0.0;
        boolean hideBossEntity = impactFrameOverlay.isHidingBossEntity();
        for (EnemyView enemy : world.enemies()) {
            if (hideBossEntity && enemy != null && enemy.boss()) {
                continue;
            }
            boolean flash = enemyFlash || juiceManager.isEnemyHitFlashing(enemy.id());
            double sx = juiceManager.getEnemyScaleX(enemy.id());
            double sy = juiceManager.getEnemyScaleY(enemy.id());
            // Boss 蓄力期使用 0.42x 局部视觉时钟，实现“剑势缓慢牵引”的连续慢动作而不拖慢玩家操作
            double enemyRenderTime = (enemy.boss() && bossCharging) ? bossChargeVisualTime : elapsedSeconds;
            spriteRenderer.renderEnemy(g, enemy, flash, sx, sy,
                    bossCharging, bossChargeProgress, bossAttacking, bossAttackProgress, enemyRenderTime);
        }

        // 世界层特效统一裁剪在底部 HUD 底座（y < h - 156）以上，严禁绿雾/粒子冲淡手牌对比度
        double shakeY = juiceManager.getShakeOffsetY();
        g.save();
        g.beginPath();
        g.rect(-80.0, -80.0, LOGICAL_WIDTH + 160.0, (LOGICAL_HEIGHT - 156.0) + 80.0 - shakeY);
        g.clip();

        // Layer 2: 各业务子系统前景叠加层（跳过旧版 UpperStrategySystem，CombatArenaSystem 仅绘制前景层）
        for (GameSystem system : session.getSystems()) {
            if (system instanceof UpperStrategySystem) {
                continue;
            }
            if (system instanceof CombatArenaSystem arena) {
                arena.renderForegroundPass(g, world);
            } else {
                system.render(g, world);
            }
        }

        // Layer 2.4: 冲击帧世界舞台底层（Boss 处决压暗黑幕、阿锈穿身 4 青白残影与 gc.clip() 斜切 Boss 两半）
        impactFrameOverlay.renderWorldStage(g);

        // Layer 2.5: 世界空间 Game Juice（刀光、残影、冲击波、四元素/殉爆序列帧、抛物线飘字、「破！」印章）
        juiceManager.renderWorldEffects(g);

        // Layer 2.6: 冲击帧世界前景层（对角双层白斩、极性冲击帧与 20 条集中线、三色装甲碎块、档位 1 局部微闪）
        impactFrameOverlay.renderWorldForeground(g);

        // Layer 4: F4 压测实体群与脉冲粒子批绘制
        stressRunner.render(g);
        g.restore();

        g.restore();

        // 关闭 worldOffset 平移
        g.restore();

        // Layer 2.7: 冲击帧屏幕空间层（居中对齐世界带）
        g.save();
        g.translate(worldOffsetX, worldOffsetY);
        impactFrameOverlay.renderScreenPass(g);
        g.restore();

        // HUD 压暗联动：全屏冲击帧/Boss 处决期间自动压暗至 0.20~0.25，平时 1.0
        double hudDimAlpha = impactFrameOverlay.getHudDimAlpha();
        tacticalHudRenderer.setHudAlphaScale(hudDimAlpha);

        // Layer 2.8: UiKit 全屏分区暗幕（铺满 viewW×viewH，压紧底部露出清晰战斗路面）
        UiKit.scrims(g, viewW, viewH, session.getLevelId() == 2 ? 1.0 : 0.7);

        // Layer 3: 底部金属手牌托盘 + 左右斜切装甲战术操作坞（贴齐屏幕最底边）
        g.save();
        g.translate(worldOffsetX, bottomHudOffsetY);
        if (strategySystem != null) {
            double supplyProg = strategySystem.getAutoSupplyInterval() > 0.0
                    ? strategySystem.getAutoSupplyElapsed() / strategySystem.getAutoSupplyInterval() : 0.0;
            tacticalHudRenderer.syncStrategyHudState(
                    strategySystem.getEmergencySupplyCooldownRemaining(),
                    strategySystem.getEmergencySupplyCooldownSeconds(),
                    strategySystem.getUltimateCooldownRemaining(),
                    supplyProg,
                    strategySystem.isAutoSupplyPaused(),
                    strategySystem.snapshotSlotInstanceIds(),
                    hiddenInFlightIds);
        }
        int selectedSlot = (localInput != null && !session.isReplaying())
                ? (localInput.resolveSelectedCard(world.handCards()) != null
                ? localInput.getSelectedCardSlot() : -1)
                : -1;
        tacticalHudRenderer.renderHandTray(
                g, world, juiceManager,
                leftDraggingCard ? draggingSlotIndex : -1,
                selectedSlot,
                session.isReplaying(),
                elapsedSeconds
        );
        renderFlyingCardsAndLandPulses(g, world);
        boolean useSkillBar = combatSystem != null && !session.isReplaying()
                && world.lower() != null && world.lower().active();
        tacticalHudRenderer.renderLeftActionDock(g, world, session.isReplaying(),
                lowerAutoAssistSupplier.getAsBoolean(), !useSkillBar, lastMouseX, lastMouseY, elapsedSeconds);
        if (useSkillBar) {
            tacticalHudRenderer.renderLowerSkillBar(g, combatSystem.snapshotLowerHudStatus(),
                    lowerAutoAssistSupplier.getAsBoolean(), world.blueDust());
        }
        tacticalHudRenderer.renderRightStatusDock(g, world, fixedSonicSkill, session.getLevelId(),
                session.isReplaying(), bossCharging, lastMouseX, lastMouseY, elapsedSeconds);
        g.restore();

        // 交互拖牌/准星/模态弹窗居中对齐世界坐标
        g.save();
        g.translate(worldOffsetX, worldOffsetY);
        if (!impactFrameOverlay.isBossExecutionActive()) {
            if (leftDraggingCard && draggingCardView != null) {
                renderLeftCardDragFeedback(g, world, draggingCardView, lastMouseX, lastMouseY);
            } else if (aimCastingCard && aimCastingCardView != null) {
                renderLeftCardDragFeedback(g, world, aimCastingCardView, lastMouseX, lastMouseY);
            } else if (rightDragging) {
                renderAimReticle(g, lastMouseX, lastMouseY);
            } else if (!session.isReplaying() && !session.isTacticalPaused()
                    && !hasPendingWaveAugment() && findPendingBranchCard(world) == null) {
                CardView selectedCard = localInput != null ? localInput.resolveSelectedCard(world.handCards()) : null;
                boolean hasSafeMerge = LocalInputCommandSource.hasSafeLevel1MergePair(world.handCards());
                tacticalHudRenderer.renderCursorMicroRing(g, lastMouseX, lastMouseY,
                        selectedCard, hasSafeMerge, elapsedSeconds);
            }
        }
        if (session.isTacticalPaused() && !session.isReplaying()) {
            boolean hasL2Pair = LocalInputCommandSource.hasLevel2MergePair(world.handCards());
            tacticalHudRenderer.renderTacticalPauseOverlay(g, world, selectedSlot, hasL2Pair, elapsedSeconds);
        }
        CardView pendingBranch = findPendingBranchCard(world);
        if (pendingBranch != null) {
            renderInteractiveBranchModal(g, pendingBranch);
        }
        if (hasPendingWaveAugment()) {
            renderWaveAugmentModal(g);
        }

        // Layer 4.5: 屏幕空间磁吸贝塞尔蓝尘光球（不受相机震屏影响）
        juiceManager.renderScreenEffects(g);
        g.restore();

        // Layer 5: 灰纹警示、信标左缘 60px 猩红警报（贴齐真实视口边缘）、苔庭暗角、慢放暗角
        renderBeaconLeftEdgeAlert(g, world);
        g.save();
        g.translate(worldOffsetX, 0.0);
        tacticalHudRenderer.renderMossSymbiosisCorners(g, world.ashMark(), elapsedSeconds);
        renderAshEdgeWarning(g, world.ashMark());
        if (session.isSlowMotionActive()) {
            tacticalHudRenderer.renderSlowMotionVignette(g, session.getLoop().getTimeScale(), elapsedSeconds);
        }
        double nextWaveCountdown = (combatSystem != null && !session.isReplaying())
                ? combatSystem.getSecondsUntilNextWave() : -1.0;
        tacticalHudRenderer.renderTopFloatingHud(
                g, world, session.isReplaying(), hud.isVisible(),
                juiceManager.getBlueDustHudScale(), beaconShieldReady, beaconShieldCd,
                elapsedSeconds, nextWaveCountdown
        );
        EnemyView activeBoss = null;
        if (!hideBossEntity) {
            for (EnemyView enemy : world.enemies()) {
                if (enemy != null && enemy.boss() && enemy.hp() > 0) {
                    activeBoss = enemy;
                    break;
                }
            }
        }
        if (activeBoss != null) {
            tacticalHudRenderer.renderBossSoulBar(g, activeBoss, bossCharging, bossChargeProgress, elapsedSeconds);
        }
        if (!activeBannerTitle.isEmpty()) {
            tacticalHudRenderer.renderWaveAlertBanner(g, activeBannerTitle,
                    Math.min(1.0, activeBannerElapsed / BANNER_DURATION_SECONDS),
                    activeBoss != null ? 96.0 : 76.0);
        }
        if (combatSystem != null) {
            tacticalHudRenderer.renderAcquiredAugmentsBar(g, combatSystem.getAcquiredAugments());
        }
        tacticalHudRenderer.setHudAlphaScale(1.0);
        if (session.isReplaying()) {
            renderReplayProgressBar(g, world);
        }
        if (!world.getToastMessage().isEmpty()
                && !cutInOverlay.isActive()
                && !impactFrameOverlay.isFullScreenOverlayActive()
                && !impactFrameOverlay.isBossExecutionActive()) {
            renderToastBanner(g, world.getToastMessage());
        }
        if (session.isUserPaused()) {
            renderPausedBadge(g);
        }

        // Layer 6: F3 实时性能与压测监控面板（默认隐藏，位于顶栏下方 y=69；试玩模式下完全关闭）
        if (!playtestMode) {
            PerformanceHud.HudMetrics metrics = new PerformanceHud.HudMetrics(
                    world.enemies().size(),
                    stressRunner.getEntityCount(),
                    world.tick(),
                    lastLogicMs,
                    lastRenderMs,
                    stressRunner.isSpatialHashEnabled(),
                    stressRunner.getLastTickCandidatesChecked(),
                    stressRunner.isObjectPoolEnabled(),
                    stressRunner.getPoolReuseRate(),
                    stressRunner.getPoolCreatedCount(),
                    session.getLoop().getTimeScale(),
                    session.isReplaying(),
                    recordingMode,
                    world.isBeaconInvincible(),
                    world.getBossPhase(),
                    assetManager.getLoadedAssetCount()
            );
            hud.render(g, metrics);
        }

        // Layer 6.5: 0-0 演练顶部居中暗黑鎏金引导胶囊与右上角 [跳过教学] 按钮（置于 Cut-in 之下避免遮挡特写）
        if (tutorialController != null) {
            tutorialController.renderCapsuleAndSkip(g, lastMouseX, lastMouseY, elapsedSeconds);
        }

        // Layer 7: P5 式大招特写 Cut-in（当全屏冲击帧激活时让位避免覆盖黑白极性帧）
        if (!impactFrameOverlay.isFullScreenOverlayActive()) {
            cutInOverlay.render(g);
        }

        // Layer 7.5: 0-0 演练通关结算弹框（位于 Cut-in 之上、[H] 指南之下）
        if (tutorialController != null) {
            tutorialController.renderCompletionModal(g, lastMouseX, lastMouseY);
        }

        // Layer 8: 静态剧情弹窗 & 随时可查战术百科指南（最顶层）
        if (storyOverlay != null) {
            storyOverlay.render(g);
        }
        guideOverlay.render(g);
        g.restore();

        // Layer 9: 前哨失守失败电影（塔晶崩解 → 巨塔坍塌 → 07/阿锈吐血飞天），最高层覆盖
        defeatCinematicOverlay.render(g);
    }

    /**
     * 解析当前「破！」特效应使用的赋能元素：优先读正在结算的上层卡牌元素，
     * 其次读阿锈武器当前附魔；均无则回落到声波天蓝（不修改冻结 api 事件契约）。
     */
    private Element resolveCurrentBreakElement() {
        if (strategySystem != null) {
            Element casting = strategySystem.getActiveCastCardElement();
            if (casting != null) {
                return casting;
            }
        }
        PlayerView lower = session.getWorld().lower();
        return lower != null ? lower.enchant() : null;
    }

    private void updatePresentationAnims(double realDt) {
        double dt = Math.max(0.0, Math.min(realDt, 0.1));
        BattleWorld world = session.getWorld();

        // 0. Boss 蓄力全过程局部慢动作：只放慢 Boss 自身动画时钟，玩家输入/弹幕/倒计时仍保持原速
        if (combatSystem != null && combatSystem.isBossCharging()) {
            if (!bossChargeVisualActive) {
                bossChargeVisualActive = true;
                bossChargeVisualTime = elapsedSeconds;
            }
            bossChargeVisualTime += dt * BOSS_CHARGE_VISUAL_TIME_SCALE;
        } else {
            bossChargeVisualActive = false;
            bossChargeVisualTime = elapsedSeconds;
        }

        // 0.1 Boss 蓄力 / 爆发深猩红暗幕（0.30 alpha 平滑升起与 0.30s 退幕）
        boolean bossUltTense = (combatSystem != null && combatSystem.isBossCharging())
                || juiceManager.isBossUltBeamActive();
        double targetScrim = bossUltTense ? 0.30 : 0.0;
        if (bossUltScrimAlpha < targetScrim) {
            bossUltScrimAlpha = Math.min(targetScrim, bossUltScrimAlpha + dt * (0.30 / 0.25));
        } else if (bossUltScrimAlpha > targetScrim) {
            bossUltScrimAlpha = Math.max(targetScrim, bossUltScrimAlpha - dt * (0.30 / 0.30));
        }

        // 1. 第 6 项：信标受击红闪 (0.15s) 与左缘 60px 警报 (0.35s, CD >= 1.0s)
        beaconRedFlashRemaining = Math.max(0.0, beaconRedFlashRemaining - dt);
        beaconEdgeAlertRemaining = Math.max(0.0, beaconEdgeAlertRemaining - dt);
        beaconAlertCooldown = Math.max(0.0, beaconAlertCooldown - dt);
        int curBeaconHp = world.beaconHp();
        if (lastBeaconHp >= 0 && curBeaconHp < lastBeaconHp && !world.isBeaconInvincible()) {
            beaconRedFlashRemaining = 0.15;
            if (beaconAlertCooldown <= 1e-6) {
                beaconEdgeAlertRemaining = 0.35;
                beaconAlertCooldown = 1.0;
                if (audioEngine != null) {
                    audioEngine.playBeaconAlertSfx();
                }
            }
        }
        lastBeaconHp = curBeaconHp;

        // 2. 第 5 项：检测消失敌人并触发 0.34s 黑影化炭黑灰烟消散
        boolean hidingBoss = impactFrameOverlay.isHidingBossEntity() || impactFrameOverlay.isBossExecutionActive();
        java.util.Set<Integer> aliveNow = new java.util.HashSet<>();
        List<EnemyView> curEnemies = world.enemies();
        for (int i = 0; i < curEnemies.size(); i++) {
            EnemyView e = curEnemies.get(i);
            if (e != null && e.hp() > 0) {
                aliveNow.add(e.id());
                prevFrameEnemies.put(e.id(), e);
            }
        }
        java.util.Iterator<java.util.Map.Entry<Integer, EnemyView>> eit = prevFrameEnemies.entrySet().iterator();
        while (eit.hasNext()) {
            java.util.Map.Entry<Integer, EnemyView> entry = eit.next();
            if (!aliveNow.contains(entry.getKey())) {
                EnemyView dead = entry.getValue();
                eit.remove();
                if (dead != null && !(dead.boss() && hidingBoss)) {
                    activeDeathCorpses.add(new DeathCorpseAnim(dead));
                    VfxFlipbookEngine fb = juiceManager.getVfxFlipbookEngine();
                    if (fb != null) {
                        double sz = Math.min(220.0, SpriteRenderer.resolveEnemyDrawSize(dead.enemyDefId()) * 1.45);
                        double smokeY = dead.airborne() ? dead.y() : (SpriteRenderer.GROUND_Y - 34.0);
                        fb.spawn(VfxFlipbookEngine.VFX_ENEMY_DEATH_DISSOLVE,
                                dead.x(), smokeY, sz, 18.0, 0.0, 0.74, 82.0, -14.0);
                    }
                }
            }
        }
        for (int i = activeDeathCorpses.size() - 1; i >= 0; i--) {
            DeathCorpseAnim dc = activeDeathCorpses.get(i);
            dc.age += dt;
            if (dc.age >= dc.duration) {
                activeDeathCorpses.remove(i);
            }
        }

        // 3. 第 7 项：按卡牌实例 ID 驱动飞牌（07 掌心 0.38s / 精英阵亡弹起 0.15s + 飞入 0.33s）与落地脉冲
        if (strategySystem != null) {
            PlatformAnchor anchor = resolvePlatformAnchor(
                    resolveVisualLevelId(session.getLevelId(), world.isEndlessMode(), world.currentWave()));
            for (UpperStrategySystem.CardArrivalInfo arr : strategySystem.drainCardArrivals()) {
                if (arr.origin() == UpperStrategySystem.CardOrigin.ELITE_DROP) {
                    activeFlyingCards.add(new FlyingCardAnim(
                            arr.instanceId(), arr.cardDefId(), arr.origin(),
                            arr.originX(), arr.originY(), 0.15, 0.33));
                } else {
                    activeFlyingCards.add(new FlyingCardAnim(
                            arr.instanceId(), arr.cardDefId(), arr.origin(),
                            anchor.captainX() + 18.0, anchor.captainY() - 58.0, 0.0, 0.38));
                }
                hiddenInFlightIds.add(arr.instanceId());
            }
            for (UpperStrategySystem.DustFallbackCue cue : strategySystem.drainDustFallbackCues()) {
                juiceManager.spawnDamagePopup(cue.x(), cue.y() - 28.0, cue.label(), ACCENT_GOLD, false);
            }
            java.util.Map<Integer, Long> curIds = strategySystem.snapshotSlotInstanceIds();
            for (int i = activeFlyingCards.size() - 1; i >= 0; i--) {
                FlyingCardAnim fc = activeFlyingCards.get(i);
                fc.age += dt;
                if (fc.age >= fc.totalDuration) {
                    activeFlyingCards.remove(i);
                    hiddenInFlightIds.remove(fc.instanceId);
                    int landedSlot = findSlotByInstanceId(curIds, fc.instanceId);
                    if (landedSlot >= 0) {
                        activeLandPulses.add(new SlotLandPulse(landedSlot));
                    }
                    if (audioEngine != null) {
                        audioEngine.playSfx(AssetKeys.SFX_CARD_DRAW);
                    }
                }
            }
        }
        for (int i = activeLandPulses.size() - 1; i >= 0; i--) {
            SlotLandPulse lp = activeLandPulses.get(i);
            lp.age += dt;
            if (lp.age >= lp.duration) {
                activeLandPulses.remove(i);
            }
        }
    }

    private static int findSlotByInstanceId(java.util.Map<Integer, Long> slotIds, long targetId) {
        for (java.util.Map.Entry<Integer, Long> e : slotIds.entrySet()) {
            if (e.getValue() == targetId) {
                return e.getKey();
            }
        }
        return -1;
    }

    private void renderFlyingCardsAndLandPulses(GraphicsContext g, BattleWorld world) {
        if (strategySystem != null && !activeFlyingCards.isEmpty()) {
            java.util.Map<Integer, Long> slotIds = strategySystem.snapshotSlotInstanceIds();
            List<CardView> hand = world.handCards();
            for (int i = 0; i < activeFlyingCards.size(); i++) {
                FlyingCardAnim fc = activeFlyingCards.get(i);
                int slot = findSlotByInstanceId(slotIds, fc.instanceId);
                if (slot < 0) {
                    slot = Math.max(0, Math.min(MAX_HAND_SLOTS - 1, hand.size() - 1));
                }
                double destX = CARD_START_X + slot * (CARD_WIDTH + CARD_GAP) + CARD_WIDTH * 0.5;
                double destY = CARD_Y + CARD_HEIGHT * 0.5;
                double startScale = fc.origin == UpperStrategySystem.CardOrigin.ELITE_DROP ? 0.35 : 0.25;
                double cx;
                double cy;
                double scale;
                double flightT;
                if (fc.age < fc.pauseDuration) {
                    double pt = fc.pauseDuration > 1e-4 ? fc.age / fc.pauseDuration : 1.0;
                    cx = fc.startX;
                    cy = fc.startY - Math.sin(pt * Math.PI) * 34.0;
                    scale = startScale * (1.0 + 0.35 * pt);
                    flightT = 0.0;
                } else {
                    flightT = clamp((fc.age - fc.pauseDuration) / Math.max(0.01, fc.flightDuration), 0.0, 1.0);
                    double ease = 1.0 - (1.0 - flightT) * (1.0 - flightT);
                    double ctrlX = (fc.startX + destX) * 0.5;
                    double ctrlY = Math.min(fc.startY, destY) - 110.0;
                    double inv = 1.0 - ease;
                    double launchY = fc.origin == UpperStrategySystem.CardOrigin.ELITE_DROP
                            ? fc.startY - 12.0 : fc.startY;
                    cx = inv * inv * fc.startX + 2.0 * inv * ease * ctrlX + ease * ease * destX;
                    cy = inv * inv * launchY + 2.0 * inv * ease * ctrlY + ease * ease * destY;
                    scale = startScale + (1.0 - startScale) * ease;
                }
                // 翻转动画：前 50% 展示牌背 card_back_dome，后 50% 翻出正面塔罗卡
                boolean showBack = flightT < 0.50;
                double flipWidth = Math.max(0.08, Math.abs(Math.cos(flightT * Math.PI)));
                double tilt = (1.0 - flightT) * -18.0;
                CardView card = findCardBySlot(world, slot);
                tacticalHudRenderer.renderFlyingCardVisual(
                        g, card, showBack, cx, cy, scale * flipWidth, scale, tilt);
            }
        }
        if (!activeLandPulses.isEmpty()) {
            javafx.scene.image.Image[] pulseFrames = assetManager
                    .getSpriteSheetFrames(VfxFlipbookEngine.VFX_CARD_LAND_PULSE_SHEET, 6)
                    .orElse(null);
            for (int i = 0; i < activeLandPulses.size(); i++) {
                SlotLandPulse lp = activeLandPulses.get(i);
                double t = clamp(lp.age / lp.duration, 0.0, 1.0);
                double sx = CARD_START_X + lp.slotIndex * (CARD_WIDTH + CARD_GAP);
                double cx = sx + CARD_WIDTH * 0.5;
                double cy = CARD_Y + CARD_HEIGHT * 0.5;
                g.save();
                g.setGlobalBlendMode(javafx.scene.effect.BlendMode.SRC_OVER);
                if (pulseFrames != null && pulseFrames.length > 0) {
                    int idx = Math.min(pulseFrames.length - 1, Math.max(0, (int) Math.floor(t * pulseFrames.length)));
                    double sc = 1.0 + 0.14 * t;
                    double pw = (CARD_WIDTH + 22.0) * sc;
                    double ph = (CARD_HEIGHT + 28.0) * sc;
                    g.setGlobalAlpha(0.92 * (1.0 - t * 0.55));
                    g.drawImage(pulseFrames[idx], cx - pw * 0.5, cy - ph * 0.5, pw, ph);
                } else {
                    g.setGlobalAlpha(1.0 - t);
                    g.setStroke(ACCENT_GOLD);
                    g.setLineWidth(3.0 * (1.0 - t * 0.5));
                    double grow = 12.0 * t;
                    g.strokeRoundRect(sx - grow, CARD_Y - grow, CARD_WIDTH + grow * 2.0, CARD_HEIGHT + grow * 2.0, 8, 8);
                }
                g.restore();
            }
        }
    }

    private void renderBeaconLeftEdgeAlert(GraphicsContext g, BattleWorld world) {
        if (world.isBeaconInvincible()) {
            return;
        }
        double hpRatio = (double) Math.max(0, world.beaconHp()) / Math.max(1, world.beaconMaxHp());
        boolean lowHp = hpRatio <= 0.30;
        double alpha = 0.0;
        if (beaconEdgeAlertRemaining > 0.0) {
            alpha = Math.min(1.0, beaconEdgeAlertRemaining / 0.35);
        } else if (lowHp) {
            alpha = 0.24 + 0.20 * (0.5 + 0.5 * Math.sin(elapsedSeconds * 4.6));
        }
        if (alpha <= 0.01) {
            return;
        }
        g.save();
        g.setGlobalAlpha(alpha);
        g.setFill(BEACON_LEFT_ALERT_GRAD);
        g.fillRect(0.0, 0.0, 60.0, viewH);
        g.restore();
    }

    private void renderWaveAugmentModal(GraphicsContext g) {
        List<TacticalAugmentSystem.Augment> options = combatSystem.getPendingAugmentOptions();
        if (options.isEmpty()) {
            return;
        }
        g.save();
        g.setFill(AUG_BACKDROP);
        g.fillRect(-worldOffsetX, -worldOffsetY, viewW, viewH);

        // 顶部标题与华丽分隔线
        g.setTextAlign(javafx.scene.text.TextAlignment.CENTER);
        UiKit.text(g, combatSystem.getAugmentTriggerTitle() + "  ·  战术时停",
                LOGICAL_WIDTH * 0.5, 138.0, FONT_AUG_HEADER, UiKit.BONE);
        javafx.scene.image.Image dividerImg = assetManager.getImage(AssetManager.UI_ORNATE_DIVIDER).orElse(null);
        if (dividerImg != null) {
            g.drawImage(dividerImg, (LOGICAL_WIDTH - 460.0) * 0.5, 148.0, 460.0, 26.0);
        }
        String guardHint = augmentInputGuardRemaining > 0.01
                ? "翻牌中……请浏览三项战地增幅"
                : "点击卡片或按 [1] / [2] / [3] 选取；本次可 [4] / 点击按钮换牌一次";
        UiKit.text(g, guardHint, LOGICAL_WIDTH * 0.5, 190.0, FONT_AUG_DESC, UiKit.MUTED);

        javafx.scene.image.Image vertNormal = assetManager
                .getImage(AssetManager.UI_AUGMENT_CARD_FRAME_VERTICAL).orElse(null);
        javafx.scene.image.Image vertHover = assetManager
                .getImage(AssetManager.UI_AUGMENT_CARD_FRAME_VERTICAL_HOVER).orElse(null);
        javafx.scene.image.Image cardBack = assetManager
                .getImage(AssetManager.UI_CARD_BACK_DOME).orElse(null);

        int currentHovered = -1;
        for (int i = 0; i < Math.min(3, options.size()); i++) {
            TacticalAugmentSystem.Augment aug = options.get(i);
            double ax = AUG_START_X + i * (AUG_CARD_W + AUG_CARD_GAP);
            double acx = ax + AUG_CARD_W * 0.5;
            double reveal = clamp((augmentRevealElapsed - i * AUG_CARD_FLIP_STAGGER)
                    / AUG_CARD_FLIP_SECONDS, 0.0, 1.0);
            double flipScaleX = Math.max(0.035, Math.abs(Math.cos(Math.PI * reveal)));

            // 翻牌前半段显示牌背，越过 90° 后翻出正面；翻正后才响应悬停/选取
            if (reveal < 0.5) {
                g.save();
                g.translate(acx, AUG_CARD_Y + AUG_CARD_H * 0.5);
                g.scale(flipScaleX, 1.0);
                g.translate(-acx, -(AUG_CARD_Y + AUG_CARD_H * 0.5));
                if (cardBack != null) {
                    g.setGlobalAlpha(0.96);
                    g.drawImage(cardBack, ax, AUG_CARD_Y, AUG_CARD_W, AUG_CARD_H);
                } else {
                    drawGothicCutPanel(g, ax, AUG_CARD_Y, AUG_CARD_W, AUG_CARD_H, 12.0,
                            AUG_CARD_FILL, AUG_CARD_IDLE_BORDER, 1.5);
                    g.setStroke(UiKit.GOLD);
                    g.setLineWidth(2.0);
                    g.strokeOval(acx - 34.0, AUG_CARD_Y + AUG_CARD_H * 0.5 - 34.0, 68.0, 68.0);
                    g.strokeOval(acx - 22.0, AUG_CARD_Y + AUG_CARD_H * 0.5 - 22.0, 44.0, 44.0);
                }
                g.restore();
                continue;
            }

            boolean hovered = hitRect(lastMouseX, lastMouseY, ax, AUG_CARD_Y, AUG_CARD_W, AUG_CARD_H);
            if (hovered) {
                currentHovered = i;
            }
            double ay = hovered ? (AUG_CARD_Y - 8.0) : AUG_CARD_Y;

            // 翻牌后半段：围绕卡片中心水平缩放，正面从刃线展开
            g.save();
            g.translate(acx, AUG_CARD_Y + AUG_CARD_H * 0.5);
            g.scale(flipScaleX, 1.0);
            g.translate(-acx, -(AUG_CARD_Y + AUG_CARD_H * 0.5));

            javafx.scene.image.Image frame = hovered && vertHover != null ? vertHover : vertNormal;
            if (frame != null) {
                // 使用双态并集不透明框裁剪，确保哥特金框铺满整张 240×340 且悬停态 1:1 像素对齐零跳动
                g.drawImage(frame, 58.0, 0.0, 364.0, 576.0, ax, ay, AUG_CARD_W, AUG_CARD_H);
            } else {
                drawGothicCutPanel(g, ax, ay, AUG_CARD_W, AUG_CARD_H, 12.0,
                        hovered ? Color.web("#142934") : AUG_CARD_FILL,
                        hovered ? UiKit.GOLD : AUG_CARD_IDLE_BORDER,
                        hovered ? 2.4 : 1.5);
                drawGothicCutPanel(g, ax + 6.0, ay + 6.0, AUG_CARD_W - 12.0, AUG_CARD_H - 12.0, 9.0,
                        Color.TRANSPARENT, hovered ? UiKit.alpha(UiKit.CREAM, 0.24) : AUG_INNER_HIGHLIGHT, 1.0);
            }

            // 顶部菱形托座内的流派/类别徽章
            double badgeCy = ay + 34.0;
            String badgeKey = resolveAugmentBadgeKey(aug);
            javafx.scene.image.Image badgeImg = assetManager.getImage(badgeKey).orElse(null);
            if (badgeImg != null) {
                g.drawImage(badgeImg, acx - 21.0, badgeCy - 21.0, 42.0, 42.0);
            } else {
                drawVectorAugmentBadge(g, acx, badgeCy, aug, hovered);
            }

            // 键帽 [1]/[2]/[3] 置于右上内侧
            UiKit.keycap(g, String.valueOf(i + 1), ax + AUG_CARD_W - 46.0, ay + 32.0, FONT_AUG_KEY, hovered);

            // 衬线标题
            g.setTextAlign(javafx.scene.text.TextAlignment.CENTER);
            UiKit.text(g, aug.title, acx, ay + 96.0, FONT_AUG_TITLE, hovered ? UiKit.GOLD : UiKit.BONE);

            // 晶尘青核心数值高亮带（无逗号长句自动折行进内部安全区，绝不溢出金框）
            String[] split = splitAugmentHighlight(aug.description);
            String[] headLines = wrapAugmentToWidth(split[0], 11);
            double boxH = headLines.length > 1 ? 48.0 : 32.0;
            double boxY = ay + 118.0;
            g.setFill(AUG_VALUE_BG);
            g.fillRect(ax + 24.0, boxY, AUG_CARD_W - 48.0, boxH);
            g.setStroke(UiKit.alpha(UiKit.CYAN, hovered ? 0.72 : 0.40));
            g.setLineWidth(1.0);
            g.strokeRect(ax + 24.0, boxY, AUG_CARD_W - 48.0, boxH);
            for (int hl = 0; hl < headLines.length; hl++) {
                UiKit.text(g, headLines[hl], acx, boxY + 21.0 + hl * 19.0, FONT_AUG_VALUE, UiKit.CYAN);
            }

            // 说明文字（居中自动换行）
            if (!split[1].isEmpty()) {
                String[] wrapped = wrapAugmentDescription(split[1]);
                double descY = boxY + boxH + 26.0;
                for (int li = 0; li < wrapped.length; li++) {
                    UiKit.text(g, wrapped[li], acx, descY + li * 20.0, FONT_AUG_DESC, UiKit.BONE);
                }
            }

            // 类别微标 + 底部内框深墨底托上的「受益对象」标签（常态/悬停均清晰可读）
            UiKit.text(g, augmentTagFor(aug), acx, ay + 242.0, FONT_AUG_DESC, UiKit.alpha(UiKit.MUTED, 0.88));
            String benefitLabel = resolveAugmentBeneficiary(aug);
            double pillW = 136.0;
            double pillH = 24.0;
            double pillX = acx - pillW * 0.5;
            double pillY = ay + 258.0;
            g.setFill(Color.rgb(10, 22, 29, 0.88));
            g.fillRoundRect(pillX, pillY, pillW, pillH, 10.0, 10.0);
            g.setStroke(UiKit.alpha(hovered ? UiKit.GOLD : UiKit.CYAN, hovered ? 0.85 : 0.42));
            g.setLineWidth(1.0);
            g.strokeRoundRect(pillX, pillY, pillW, pillH, 10.0, 10.0);
            UiKit.text(g, hovered ? "▸ " + benefitLabel : benefitLabel,
                    acx, pillY + 16.5, FONT_AUG_BENEFIT,
                    hovered ? UiKit.GOLD : UiKit.BONE);
            g.restore();
        }
        // 唯一一次“换一批”按钮：未使用时鎏金可点，使用后转为灰烬禁用态
        boolean rerollAvailable = combatSystem.canRerollAugment();
        boolean rerollHovered = rerollAvailable
                && hitRect(lastMouseX, lastMouseY, AUG_REROLL_BTN_X, AUG_REROLL_BTN_Y,
                AUG_REROLL_BTN_W, AUG_REROLL_BTN_H);
        drawGothicCutPanel(g, AUG_REROLL_BTN_X, AUG_REROLL_BTN_Y, AUG_REROLL_BTN_W, AUG_REROLL_BTN_H,
                10.0,
                rerollHovered ? Color.web("#1A3340") : Color.rgb(10, 22, 29, 0.94),
                rerollAvailable ? (rerollHovered ? UiKit.GOLD : UiKit.CYAN) : UiKit.alpha(UiKit.MUTED, 0.30),
                rerollHovered ? 2.0 : 1.2);
        UiKit.keycap(g, "4", AUG_REROLL_BTN_X + 14.0, AUG_REROLL_BTN_Y + 9.0, FONT_AUG_KEY, rerollAvailable);
        g.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
        UiKit.text(g, rerollAvailable ? "换一批战地增幅  ·  剩余 1 次" : "换牌机会已用  ·  请三选一",
                AUG_REROLL_BTN_X + 48.0, AUG_REROLL_BTN_Y + 26.0, FONT_AUG_BENEFIT,
                rerollAvailable ? (rerollHovered ? UiKit.GOLD : UiKit.BONE)
                        : UiKit.alpha(UiKit.MUTED, 0.62));

        if (currentHovered != lastAugmentHoverIndex) {
            lastAugmentHoverIndex = currentHovered;
            if (currentHovered >= 0 && audioEngine != null) {
                audioEngine.playUiHoverSfx();
            }
        }
        g.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
        g.restore();
    }

    private static String resolveAugmentBeneficiary(TacticalAugmentSystem.Augment aug) {
        return switch (aug) {
            case OVERCLOCK_DRILL, ARC_FINISHER, BREAK_MASTER, DODGE_SURGE, EMBER_AEGIS -> "受益：阿锈";
            case TWIN_BEACON, TACTICAL_SUPPLY -> "受益：07 指挥";
            case IRON_BASTION -> "受益：阿锈 + 信标";
        };
    }

    private static String resolveAugmentBadgeKey(TacticalAugmentSystem.Augment aug) {
        return switch (aug) {
            case OVERCLOCK_DRILL, ARC_FINISHER, BREAK_MASTER -> AssetManager.UI_BADGE_AUGMENT_MELEE;
            case DODGE_SURGE, IRON_BASTION, EMBER_AEGIS -> AssetManager.UI_BADGE_AUGMENT_MOBILITY;
            case TWIN_BEACON, TACTICAL_SUPPLY -> AssetManager.UI_BADGE_AUGMENT_STRATEGY;
        };
    }

    private static void drawGothicCutPanel(GraphicsContext g, double x, double y, double w, double h,
                                           double cut, Color fill, Color stroke, double lineWidth) {
        double[] xs = {x + cut, x + w - cut, x + w, x + w, x + w - cut, x + cut, x, x};
        double[] ys = {y, y, y + cut, y + h - cut, y + h, y + h, y + h - cut, y + cut};
        if (fill != Color.TRANSPARENT) {
            g.setFill(fill);
            g.fillPolygon(xs, ys, 8);
        }
        g.setStroke(stroke);
        g.setLineWidth(lineWidth);
        g.strokePolygon(xs, ys, 8);
    }

    private static void drawVectorAugmentBadge(GraphicsContext g, double cx, double cy,
                                               TacticalAugmentSystem.Augment aug, boolean hovered) {
        Color accent = switch (aug) {
            case OVERCLOCK_DRILL, ARC_FINISHER, BREAK_MASTER -> UiKit.AMBER;
            case DODGE_SURGE, IRON_BASTION, EMBER_AEGIS -> UiKit.HP;
            case TWIN_BEACON, TACTICAL_SUPPLY -> UiKit.CYAN;
        };
        g.setFill(UiKit.INK);
        g.fillPolygon(new double[]{cx, cx + 18.0, cx, cx - 18.0},
                new double[]{cy - 18.0, cy, cy + 18.0, cy}, 4);
        g.setStroke(hovered ? UiKit.GOLD : accent);
        g.setLineWidth(1.6);
        g.strokePolygon(new double[]{cx, cx + 18.0, cx, cx - 18.0},
                new double[]{cy - 18.0, cy, cy + 18.0, cy}, 4);
        g.setStroke(accent);
        g.setLineWidth(2.0);
        switch (aug) {
            case OVERCLOCK_DRILL, ARC_FINISHER, BREAK_MASTER -> {
                g.strokeLine(cx - 7.0, cy + 7.0, cx + 7.0, cy - 7.0);
                g.strokeLine(cx + 7.0, cy + 7.0, cx - 7.0, cy - 7.0);
            }
            case DODGE_SURGE, IRON_BASTION, EMBER_AEGIS -> {
                g.strokePolygon(new double[]{cx, cx + 7.0, cx + 5.0, cx, cx - 5.0, cx - 7.0},
                        new double[]{cy - 8.0, cy - 4.0, cy + 4.0, cy + 9.0, cy + 4.0, cy - 4.0}, 6);
            }
            case TWIN_BEACON, TACTICAL_SUPPLY -> {
                g.strokeOval(cx - 7.0, cy - 7.0, 14.0, 14.0);
                g.setFill(UiKit.CREAM);
                g.fillOval(cx - 2.5, cy - 2.5, 5.0, 5.0);
            }
        }
    }

    private static String augmentTagFor(TacticalAugmentSystem.Augment aug) {
        return switch (aug) {
            case OVERCLOCK_DRILL, ARC_FINISHER, BREAK_MASTER -> "近战强化";
            case DODGE_SURGE, IRON_BASTION, EMBER_AEGIS -> "机动生存";
            case TWIN_BEACON, TACTICAL_SUPPLY -> "策略支援";
        };
    }

    private static String[] wrapAugmentToWidth(String text, int maxChars) {
        if (text == null || text.isBlank()) {
            return new String[]{""};
        }
        String trimmed = text.trim();
        if (trimmed.length() <= maxChars) {
            return new String[]{trimmed};
        }
        int sp = trimmed.indexOf("自动");
        if (sp < 4 || sp > maxChars) {
            sp = trimmed.indexOf("命中");
            if (sp >= 4 && sp <= maxChars) {
                sp += 2;
            } else {
                sp = Math.min(maxChars - 1, trimmed.length() / 2 + 1);
            }
        }
        return new String[]{trimmed.substring(0, sp).trim(), trimmed.substring(sp).trim()};
    }

    private static String[] splitAugmentHighlight(String desc) {
        if (desc == null || desc.isBlank()) {
            return new String[]{"", ""};
        }
        String trimmed = desc.trim();
        int idx = trimmed.indexOf('，');
        if (idx > 0 && idx < trimmed.length() - 1) {
            return new String[]{trimmed.substring(0, idx).trim(), trimmed.substring(idx + 1).trim()};
        }
        return new String[]{trimmed, ""};
    }

    private static String[] wrapAugmentDescription(String desc) {
        if (desc == null || desc.isBlank()) {
            return new String[]{""};
        }
        String trimmed = desc.trim();
        if (trimmed.length() <= 13) {
            return new String[]{trimmed};
        }
        // 优先在中文标点处自然分行，避免拆开“电弧 / 极闪”等完整词
        int bestSplit = -1;
        for (int i = 6; i <= Math.min(14, trimmed.length() - 2); i++) {
            char ch = trimmed.charAt(i);
            if (ch == '，' || ch == '、' || ch == ',' || ch == '；' || ch == '·') {
                bestSplit = i + 1;
            }
        }
        if (bestSplit < 0) {
            // 无标点时按词边界语义微调（避免在“电弧”中间折断）
            bestSplit = trimmed.indexOf("自动") > 0 ? trimmed.indexOf("自动") : Math.min(11, trimmed.length() - 2);
        }
        String line1 = trimmed.substring(0, bestSplit).trim();
        String line2 = trimmed.substring(bestSplit).trim();
        return line2.isEmpty() ? new String[]{line1} : new String[]{line1, line2};
    }

    private void renderLeftCardDragFeedback(GraphicsContext g,
                                            BattleWorld world,
                                            CardView card,
                                            double mx,
                                            double my) {
        int hoverSlot = findHandSlotAt(mx, my);
        boolean enchantHighlight = false;
        if (hoverSlot >= 0 && hoverSlot != card.slotIndex()) {
            CardView target = findCardBySlot(world, hoverSlot);
            double tx = CARD_START_X + hoverSlot * (CARD_WIDTH + CARD_GAP);
            boolean canMerge = target != null
                    && !target.awaitingBranchChoice()
                    && target.cardDefId() == card.cardDefId()
                    && target.level() < 3;
            g.setFill(canMerge ? MERGE_OK_FILL : MERGE_BAD_FILL);
            g.fillRoundRect(tx, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 9, 9);
            g.setStroke(canMerge ? ACCENT_GOLD : ACCENT_DANGER);
            g.setLineWidth(2.4);
            g.strokeRoundRect(tx, CARD_Y, CARD_WIDTH, CARD_HEIGHT, 9, 9);
            g.setLineWidth(1.0);
            g.setFont(FONT_HUD_SMALL);
            g.setFill(canMerge ? ACCENT_GOLD : ACCENT_DANGER);
            g.fillText(canMerge ? ("松手合成→L" + (card.level() + 1)) : "不可合成", tx + 6, CARD_Y - 8);
        } else if (my < BATTLEFIELD_DROP_MAX_Y) {
            boolean enhancedCards = strategySystem != null && strategySystem.isEnhancedCombatMode();
            double r = CardEffectDispatcher.resolveEffectiveRadius(card.element(), card.level(), enhancedCards);
            PlatformAnchor anchor = resolvePlatformAnchor(
                    resolveVisualLevelId(session.getLevelId(), world.isEndlessMode(), world.currentWave()));
            // 从高台拓荒者 07 掌心 (captainX + 18, captainY - 58) 到鼠标瞄准圈绘制流光贝塞尔施法弧线
            double startX = anchor.captainX() + 18.0;
            double startY = anchor.captainY() - 58.0;
            juiceManager.renderCardDragAimArc(g, startX, startY, mx, my, r, card.element(), world.enemies(), elapsedSeconds);
            enchantHighlight = isEnchantingLower(mx, my);
        }

        // 拎起真实塔罗卡面本体（0.92× 缩放 + ±12° 物理惯性倾斜 + 附魔吸附鎏金提示）
        tacticalHudRenderer.renderDragTarotCard(
                g, card, mx, my, computeDragTiltDeg(smoothedMouseVx), enchantHighlight, elapsedSeconds);
    }

    private void renderInteractiveBranchModal(GraphicsContext g, CardView pending) {
        List<ConfigRepository.CardDef> options = strategySystem != null
                ? strategySystem.branchOptions(pending.slotIndex())
                : List.of();
        tacticalHudRenderer.renderBranchChoicePopup(
                g, pending, options, lastMouseX, lastMouseY, elapsedSeconds);
    }

    private void renderAshEdgeWarning(GraphicsContext g, int ashMark) {
        double pulse = 0.55 + 0.45 * Math.sin(elapsedSeconds * 5.0);
        if (ashMark >= 100 || overloadVisualRemaining > 0.0) {
            g.setFill(WARN_RED_FILL);
            g.fillRect(0, 0, LOGICAL_WIDTH, 18);
            g.fillRect(0, LOGICAL_HEIGHT - 18, LOGICAL_WIDTH, 18);
            g.setStroke(WARN_RED_BORDER);
            g.setLineWidth(6.0 + pulse * 3.0);
            g.strokeRect(3, 3, LOGICAL_WIDTH - 6, LOGICAL_HEIGHT - 6);
            g.setLineWidth(1.0);
        } else if (ashMark >= ashCriticalThreshold) {
            g.setStroke(WARN_AMBER_BORDER);
            g.setLineWidth(4.0 + pulse * 2.0);
            g.strokeRect(2, 2, LOGICAL_WIDTH - 4, LOGICAL_HEIGHT - 4);
            // 四角闪烁警戒括号
            g.setStroke(WARN_RED_BORDER);
            g.setLineWidth(3.0);
            g.strokeLine(10, 68, 42, 68);
            g.strokeLine(10, 68, 10, 100);
            g.strokeLine(LOGICAL_WIDTH - 10, 68, LOGICAL_WIDTH - 42, 68);
            g.strokeLine(LOGICAL_WIDTH - 10, 68, LOGICAL_WIDTH - 10, 100);
            g.setLineWidth(1.0);
        } else if (ashMark >= ashResonanceThreshold) {
            g.setStroke(WARN_TEAL_BORDER);
            g.setLineWidth(2.5 + pulse * 1.2);
            g.strokeRect(1.5, 1.5, LOGICAL_WIDTH - 3, LOGICAL_HEIGHT - 3);
            g.setLineWidth(1.0);
        }
    }

    private void renderAimReticle(GraphicsContext g, double x, double y) {
        double r = 56.0;
        g.setFill(AIM_RING_FILL);
        g.fillOval(x - r, y - r, r * 2, r * 2);
        g.setStroke(AIM_RING_STROKE);
        g.setLineWidth(2.0);
        g.strokeOval(x - r, y - r, r * 2, r * 2);
        g.strokeLine(x - 10, y, x + 10, y);
        g.strokeLine(x, y - 10, x, y + 10);
        g.setLineWidth(1.0);
        g.setFont(FONT_HUD_SMALL);
        g.setFill(ACCENT_SYMBIOSIS);
        g.fillText("松开右键释放战术牌", x - 52, y - r - 8);
    }

    private void renderReplayProgressBar(GraphicsContext g, BattleWorld world) {
        if (!(session.getCommandSource() instanceof ReplayCommandSource replaySrc)) {
            return;
        }
        double progress = replaySrc.getProgress(world.tick());
        boolean done = replaySrc.isFinished(world.tick());
        double x = 580;
        double y = 66;
        double w = 684;
        double h = 18;
        g.setFill(REPLAY_BAR_BG);
        g.fillRoundRect(x, y, w, h, 6, 6);
        g.setFill(done ? ACCENT_HP : ACCENT_PURIFY);
        g.fillRoundRect(x + 2, y + 2, (w - 4) * clamp(progress, 0.0, 1.0), h - 4, 4, 4);

        g.setFont(FONT_HUD_SMALL);
        g.setFill(TEXT_MAIN);
        long expectedHash = replaySrc.getReplayLog().getExpectedStateHash();
        long currentHash = world.computeDeterministicHash();
        String status = done
                ? (expectedHash != 0L && currentHash == expectedHash
                ? "回放完成 · 哈希校验一致 ✓"
                : String.format(Locale.ROOT, "回放完成 · 哈希 0x%08X", currentHash & 0xFFFFFFFFL))
                : String.format(Locale.ROOT, "回放中 %.0f%%  (Tick %d / %d)",
                progress * 100.0, world.tick(), replaySrc.getReplayLog().getFinalTick());
        g.fillText(status, x + 12, y + 13);
    }

    private void renderToastBanner(GraphicsContext g, String message) {
        double w = Math.max(280, Math.min(720, message.length() * 14.0 + 48.0));
        double x = (LOGICAL_WIDTH - w) / 2.0;
        double y = (tutorialController != null || session.isTacticalPaused()) ? 156.0 : 112.0;
        g.setFill(TOAST_BG);
        g.fillRoundRect(x, y, w, 34, 8, 8);
        g.setStroke(ACCENT_GOLD);
        g.strokeRoundRect(x, y, w, 34, 8, 8);
        g.setFont(FONT_HUD_BODY);
        g.setFill(ACCENT_GOLD);
        g.fillText(message, x + 22, y + 22);
    }

    private void renderPausedBadge(GraphicsContext g) {
        g.setFill(TOAST_BG);
        g.fillRoundRect(570, 320, 140, 44, 10, 10);
        g.setStroke(ACCENT_DANGER);
        g.strokeRoundRect(570, 320, 140, 44, 10, 10);
        g.setFont(FONT_HUD_TITLE);
        g.setFill(TEXT_MAIN);
        g.fillText("已暂停 [P]", 602, 347);
    }

    private static boolean hitRect(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
